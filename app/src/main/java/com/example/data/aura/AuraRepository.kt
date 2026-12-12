package com.example.data.aura

import android.content.Context
import com.example.data.model.AudioTrack
import com.example.data.preferences.UserPreferencesRepository
import com.example.playback.events.PauseOrigin
import com.example.playback.events.SonvaDomainEvent
import com.example.playback.events.SonvaEventBus
import com.example.playback.events.TransitionReason
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Locale

/**
 * Local-only Aura Behavioral Intelligence repository responsible for:
 * 1. Observing [SonvaEventBus] across all SONVA modules when the privacy learning toggle is active.
 * 2. Filtering transient noise (<10s accidental pauses, duplicate slider ticks) & strictly excluding Hidden Vault.
 * 3. Persisting bounded events (`MAX_EVENTS = 800`), sessions (`MAX_SESSIONS = 150`), feedback (`MAX_FEEDBACK = 200`),
 *    and evolving habit anchors (`MAX_HABIT_STATES = 250`).
 * 4. Providing atomic pause & full reset controls.
 */
class AuraRepository internal constructor(
  private val db: AuraDatabase,
  private val prefs: UserPreferencesRepository,
  dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
  private val scope = CoroutineScope(SupervisorJob() + dispatcher)
  private val writeLock = Mutex()

  private var collectorJob: Job? = null
  private var activeSession: AuraSessionEntity? = null

  // Lightweight replay & rewatch memory within active process window + event coalescing
  private val recentCompletedTrackAt = HashMap<String, Long>()
  private val recentWatchedVideoIds = HashSet<String>()
  private var lastSoundSignature: String? = null
  private var lastSoundEventMs: Long = 0L
  private var lastCanvasSignature: String? = null
  private var lastCanvasEventMs: Long = 0L
  private var lastScreenRoute: String? = null
  private var lastScreenVisitMs: Long = 0L

  private val _isCollecting = MutableStateFlow(false)
  val isCollecting: StateFlow<Boolean> = _isCollecting.asStateFlow()

  val learningEnabledFlow: Flow<Boolean> = prefs.auraLearningEnabledFlow.distinctUntilChanged()
  val dismissedSuggestionKeysFlow: Flow<Set<String>> = prefs.dismissedAuraSuggestionKeysFlow

  val recentEventsFlow: Flow<List<AuraEventEntity>> = db.eventDao().observeRecent(AuraDatabase.MAX_EVENTS)
  val recentSessionsFlow: Flow<List<AuraSessionEntity>> = db.sessionDao().observeRecent(AuraDatabase.MAX_SESSIONS)
  val recentFeedbackFlow: Flow<List<AuraFeedbackEntity>> = db.feedbackDao().observeRecent(AuraDatabase.MAX_FEEDBACK)
  val habitStatesFlow: Flow<List<AuraHabitStateEntity>> = db.habitStateDao().observeAll(AuraDatabase.MAX_HABIT_STATES)

  val statsSnapshotFlow: StateFlow<AuraStatsSnapshot> = combine(
    recentEventsFlow,
    recentSessionsFlow,
    prefs.favoriteIdsFlow,
    habitStatesFlow,
  ) { events, sessions, favs, habits ->
    AuraTimeAnalyzer.analyzeStats(
      events = events,
      sessions = sessions,
      favoriteIds = favs,
      allTracks = emptyList(),
      habitStates = habits,
    )
  }.stateIn(scope, SharingStarted.WhileSubscribed(5_000L), AuraStatsSnapshot())

  fun startCollectorIfNeeded() {
    synchronized(this) {
      if (collectorJob?.isActive == true) return
      _isCollecting.value = true
      collectorJob = scope.launch {
        SonvaEventBus.events.collect { event ->
          handleIncomingEvent(event)
        }
      }
    }
  }

  suspend fun handleIncomingEvent(event: SonvaDomainEvent) {
    val enabled = runCatching { prefs.auraLearningEnabledFlow.first() }.getOrDefault(true)
    if (!enabled) return

    writeLock.withLock {
      val stillEnabled = runCatching { prefs.auraLearningEnabledFlow.first() }.getOrDefault(true)
      if (!stillEnabled) return@withLock

      val (hour, dayOfWeek, isWeekend) = AuraTimeAnalyzer.timeFieldsFor(event.timestampMs)

      when (event) {
        is SonvaDomainEvent.TrackEndedOrTransitioned -> {
          val isBriefPause = event.reason == TransitionReason.PAUSED &&
            event.listenedMs < MIN_PAUSE_RECORD_MS
          if (isBriefPause || event.trackId.isBlank()) {
            return@withLock
          }
          val isComplete = event.reason == TransitionReason.COMPLETED ||
            event.completionRatio >= AuraPreferenceEngine.MIN_COMPLETION_RATIO
          val prevCompleteAt = recentCompletedTrackAt[event.trackId]
          val detectedReplay = event.isReplay ||
            (isComplete && prevCompleteAt != null && (event.timestampMs - prevCompleteAt) in 1L..REPLAY_WINDOW_MS)
          if (isComplete) {
            recentCompletedTrackAt[event.trackId] = event.timestampMs
          }

          val entity = AuraEventEntity(
            eventType = AuraEventTypes.TRACK_SESSION,
            mediaId = event.trackId,
            artist = event.artist,
            title = event.title,
            reasonOrDetail = event.reason.name,
            pauseOrigin = event.pauseOrigin.name,
            listenedMs = event.listenedMs.coerceAtLeast(0L),
            durationMs = event.durationMs.coerceAtLeast(0L),
            completionRatio = event.completionRatio.coerceIn(0f, 1f),
            timestampMs = event.timestampMs,
            hourOfDay = hour,
            dayOfWeek = dayOfWeek,
            isWeekend = isWeekend,
            deviceKey = if (detectedReplay) "REPLAY" else "",
          )
          db.eventDao().insert(entity)
          db.eventDao().pruneOldest(AuraDatabase.MAX_EVENTS)
          updateListeningSessionLocked(entity)

          if (event.pauseOrigin != PauseOrigin.FORCED_EXTERNAL && event.artist.isNotBlank()) {
            val delta = when {
              isComplete && detectedReplay -> 1.5f
              isComplete -> 1.0f
              event.reason == TransitionReason.MANUAL_SKIP && event.completionRatio < 0.25f -> -0.6f
              else -> 0f
            }
            if (delta != 0f) {
              updateHabitAnchorLocked(
                domain = "artist",
                habitKey = event.artist.trim(),
                deltaScore = delta,
                nowMs = event.timestampMs,
              )
            }
          }
        }

        is SonvaDomainEvent.FavoriteToggled -> {
          if (event.trackId.isBlank()) return@withLock
          db.eventDao().insert(
            AuraEventEntity(
              eventType = AuraEventTypes.FAVORITE_TOGGLE,
              mediaId = event.trackId,
              reasonOrDetail = if (event.isFavorite) "FAV_ON" else "FAV_OFF",
              timestampMs = event.timestampMs,
              hourOfDay = hour,
              dayOfWeek = dayOfWeek,
              isWeekend = isWeekend,
            )
          )
          db.eventDao().pruneOldest(AuraDatabase.MAX_EVENTS)
        }

        is SonvaDomainEvent.PlaylistInteraction -> {
          if (event.playlistName.isBlank()) return@withLock
          db.eventDao().insert(
            AuraEventEntity(
              eventType = AuraEventTypes.PLAYLIST_ACTION,
              mediaId = event.playlistName,
              title = event.playlistName,
              reasonOrDetail = "${event.action}|${event.isSmart}|${event.trackCount}",
              timestampMs = event.timestampMs,
              hourOfDay = hour,
              dayOfWeek = dayOfWeek,
              isWeekend = isWeekend,
            )
          )
          db.eventDao().pruneOldest(AuraDatabase.MAX_EVENTS)
        }

        is SonvaDomainEvent.AudioProfileApplied -> {
          if (event.profileId == null) return@withLock
          db.eventDao().insert(
            AuraEventEntity(
              eventType = AuraEventTypes.PROFILE_APPLIED,
              reasonOrDetail = event.profileName.orEmpty(),
              deviceKey = event.outputDeviceKey.orEmpty(),
              profileId = event.profileId,
              timestampMs = event.timestampMs,
              hourOfDay = hour,
              dayOfWeek = dayOfWeek,
              isWeekend = isWeekend,
            )
          )
          db.eventDao().pruneOldest(AuraDatabase.MAX_EVENTS)
        }

        is SonvaDomainEvent.SoundEffectAdjusted -> {
          val packed = String.format(
            Locale.US,
            "%s|%.2f|%.2f|%.2f|%.2f|%d|%s|%s",
            event.presetId ?: "none",
            event.bassStrength,
            event.loudnessStrength,
            event.virtualizerStrength,
            event.balance,
            event.masterVolumePercent,
            event.reverbRoom,
            event.source,
          )
          // Coalesce identical consecutive slider adjustments within 1.5s to keep DB clean
          if (packed == lastSoundSignature && (event.timestampMs - lastSoundEventMs) in 0L..1_500L) {
            return@withLock
          }
          lastSoundSignature = packed
          lastSoundEventMs = event.timestampMs
          db.eventDao().insert(
            AuraEventEntity(
              eventType = AuraEventTypes.SOUND_ADJUSTED,
              reasonOrDetail = packed,
              deviceKey = event.deviceKey,
              timestampMs = event.timestampMs,
              hourOfDay = hour,
              dayOfWeek = dayOfWeek,
              isWeekend = isWeekend,
            )
          )
          db.eventDao().pruneOldest(AuraDatabase.MAX_EVENTS)
        }

        is SonvaDomainEvent.OutputDeviceChanged -> {
          if (event.deviceKey.isBlank()) return@withLock
          db.eventDao().insert(
            AuraEventEntity(
              eventType = AuraEventTypes.DEVICE_CHANGED,
              title = event.label,
              reasonOrDetail = event.deviceType,
              deviceKey = event.deviceKey,
              timestampMs = event.timestampMs,
              hourOfDay = hour,
              dayOfWeek = dayOfWeek,
              isWeekend = isWeekend,
            )
          )
          db.eventDao().pruneOldest(AuraDatabase.MAX_EVENTS)
        }

        is SonvaDomainEvent.VideoSessionRecorded -> {
          if (event.videoId.isBlank() || (event.watchedMs < MIN_VIDEO_RECORD_MS && !event.completed)) {
            return@withLock
          }
          val isRewatch = event.isRewatch || recentWatchedVideoIds.contains(event.videoId)
          recentWatchedVideoIds.add(event.videoId)

          db.eventDao().insert(
            AuraEventEntity(
              eventType = AuraEventTypes.VIDEO_SESSION,
              mediaId = event.videoId,
              title = event.title,
              reasonOrDetail = if (event.completed) "COMPLETED" else "PARTIAL",
              pauseOrigin = if (isRewatch) "REWATCH" else "USER",
              listenedMs = event.watchedMs.coerceAtLeast(0L),
              durationMs = event.durationMs.coerceAtLeast(0L),
              completionRatio = if (event.durationMs > 0L) {
                (event.watchedMs.toFloat() / event.durationMs.toFloat()).coerceIn(0f, 1f)
              } else 0f,
              timestampMs = event.timestampMs,
              hourOfDay = hour,
              dayOfWeek = dayOfWeek,
              isWeekend = isWeekend,
              deviceKey = event.bucketName,
            )
          )
          db.eventDao().pruneOldest(AuraDatabase.MAX_EVENTS)
          updateHabitAnchorLocked(
            domain = "video",
            habitKey = event.videoId,
            deltaScore = if (event.completed || isRewatch) 1.2f else 0.5f,
            nowMs = event.timestampMs,
            metadata = event.title,
          )
        }

        is SonvaDomainEvent.ScreenVisited -> {
          val route = event.routeName.trim()
          if (route.isBlank() || route == "private" || route.contains("hidden", ignoreCase = true)) {
            return@withLock
          }
          if (route == lastScreenRoute && (event.timestampMs - lastScreenVisitMs) in 0L..1_500L) {
            return@withLock
          }
          lastScreenRoute = route
          lastScreenVisitMs = event.timestampMs
          db.eventDao().insert(
            AuraEventEntity(
              eventType = AuraEventTypes.SCREEN_VISIT,
              reasonOrDetail = route,
              title = event.featureCategory,
              listenedMs = event.dwellMs.coerceAtLeast(0L),
              timestampMs = event.timestampMs,
              hourOfDay = hour,
              dayOfWeek = dayOfWeek,
              isWeekend = isWeekend,
            )
          )
          db.eventDao().pruneOldest(AuraDatabase.MAX_EVENTS)
        }

        is SonvaDomainEvent.CanvasPreferenceUpdated -> {
          val packed = String.format(
            Locale.US,
            "%s|%s|%s|%.2f|%s|%s",
            event.visualizerStyle,
            event.smoothing,
            event.frequencyTilt,
            event.sensitivity,
            event.refreshRateMode,
            event.trigger,
          )
          if (packed == lastCanvasSignature && (event.timestampMs - lastCanvasEventMs) in 0L..1_000L) {
            return@withLock
          }
          lastCanvasSignature = packed
          lastCanvasEventMs = event.timestampMs
          db.eventDao().insert(
            AuraEventEntity(
              eventType = AuraEventTypes.CANVAS_UPDATED,
              reasonOrDetail = packed,
              timestampMs = event.timestampMs,
              hourOfDay = hour,
              dayOfWeek = dayOfWeek,
              isWeekend = isWeekend,
            )
          )
          db.eventDao().pruneOldest(AuraDatabase.MAX_EVENTS)
        }

        is SonvaDomainEvent.VerseActionRecorded -> {
          if (event.action.isBlank()) return@withLock
          db.eventDao().insert(
            AuraEventEntity(
              eventType = AuraEventTypes.VERSE_ACTION,
              mediaId = event.trackKey,
              reasonOrDetail = "${event.action}|${event.fontScaleLevel}|${event.syncOffsetMs}",
              timestampMs = event.timestampMs,
              hourOfDay = hour,
              dayOfWeek = dayOfWeek,
              isWeekend = isWeekend,
            )
          )
          db.eventDao().pruneOldest(AuraDatabase.MAX_EVENTS)
        }

        is SonvaDomainEvent.EchoNotificationInteraction -> {
          db.eventDao().insert(
            AuraEventEntity(
              eventType = AuraEventTypes.ECHO_INTERACTION,
              reasonOrDetail = event.outcome,
              listenedMs = event.trackCount.toLong().coerceAtLeast(0L),
              timestampMs = event.timestampMs,
              hourOfDay = hour,
              dayOfWeek = dayOfWeek,
              isWeekend = isWeekend,
            )
          )
          db.eventDao().pruneOldest(AuraDatabase.MAX_EVENTS)
        }

        is SonvaDomainEvent.AuraSuggestionFeedback -> {
          db.feedbackDao().insert(
            AuraFeedbackEntity(
              suggestionKey = event.suggestionKey,
              suggestionKind = event.kind,
              outcome = event.outcome,
              timestampMs = event.timestampMs,
            )
          )
          db.feedbackDao().pruneOldest(AuraDatabase.MAX_FEEDBACK)
        }

        is SonvaDomainEvent.MediaLibrarySynced -> {
          db.eventDao().insert(
            AuraEventEntity(
              eventType = AuraEventTypes.LIBRARY_SYNC,
              reasonOrDetail = "${event.audioCount}:${event.videoCount}",
              timestampMs = event.timestampMs,
              hourOfDay = hour,
              dayOfWeek = dayOfWeek,
              isWeekend = isWeekend,
            )
          )
          db.eventDao().pruneOldest(AuraDatabase.MAX_EVENTS)
        }

        is SonvaDomainEvent.TrackStarted -> Unit
      }
    }
  }

  private suspend fun updateHabitAnchorLocked(
    domain: String,
    habitKey: String,
    deltaScore: Float,
    nowMs: Long,
    metadata: String = "",
  ) {
    val existing = db.habitStateDao().find(domain, habitKey)
    val updated = if (existing == null) {
      AuraHabitStateEntity(
        domain = domain,
        habitKey = habitKey,
        longTermScore = deltaScore.coerceAtLeast(0f),
        recentScore = deltaScore.coerceAtLeast(0f),
        sampleCount = 1,
        lastUpdatedMs = nowMs,
        metadata = metadata,
      )
    } else {
      val decayedRecent = if ((nowMs - existing.lastUpdatedMs) > AuraTimeAnalyzer.SEVEN_DAYS_MS) {
        existing.recentScore * 0.5f
      } else {
        existing.recentScore
      }
      existing.copy(
        longTermScore = (existing.longTermScore + deltaScore * 0.65f).coerceAtLeast(0f),
        recentScore = (decayedRecent + deltaScore).coerceAtLeast(0f),
        sampleCount = existing.sampleCount + 1,
        lastUpdatedMs = nowMs,
        metadata = metadata.ifBlank { existing.metadata },
      )
    }
    db.habitStateDao().upsert(updated)
    db.habitStateDao().pruneOldest(AuraDatabase.MAX_HABIT_STATES)
  }

  private suspend fun updateListeningSessionLocked(ev: AuraEventEntity) {
    val isComplete = ev.reasonOrDetail == TransitionReason.COMPLETED.name || ev.completionRatio >= 0.85f
    val isSkip = ev.reasonOrDetail == TransitionReason.MANUAL_SKIP.name && ev.completionRatio < 0.25f

    val latest = activeSession ?: db.sessionDao().latest()
    val withinGap = latest != null && (ev.timestampMs - latest.endedAtMs) in 0L..SESSION_GAP_MS

    if (withinGap) {
      val updated = latest.copy(
        endedAtMs = ev.timestampMs.coerceAtLeast(latest.endedAtMs),
        totalListenedMs = latest.totalListenedMs + ev.listenedMs.coerceAtLeast(0L),
        tracksPlayed = latest.tracksPlayed + 1,
        tracksCompleted = latest.tracksCompleted + if (isComplete) 1 else 0,
        tracksSkipped = latest.tracksSkipped + if (isSkip) 1 else 0,
      )
      db.sessionDao().update(updated)
      activeSession = updated
    } else {
      val created = AuraSessionEntity(
        startedAtMs = (ev.timestampMs - ev.listenedMs).coerceAtLeast(0L),
        endedAtMs = ev.timestampMs,
        totalListenedMs = ev.listenedMs.coerceAtLeast(0L),
        tracksPlayed = 1,
        tracksCompleted = if (isComplete) 1 else 0,
        tracksSkipped = if (isSkip) 1 else 0,
        hourOfDay = ev.hourOfDay,
        isWeekend = ev.isWeekend,
      )
      val id = db.sessionDao().insert(created)
      activeSession = created.copy(id = id)
      db.sessionDao().pruneOldest(AuraDatabase.MAX_SESSIONS)
    }
  }

  suspend fun recordSuggestionFeedback(
    suggestionKey: String,
    kind: String,
    outcome: AuraFeedbackOutcome,
    timestampMs: Long = System.currentTimeMillis(),
  ) {
    val enabled = runCatching { prefs.auraLearningEnabledFlow.first() }.getOrDefault(true)
    if (!enabled) return
    writeLock.withLock {
      db.feedbackDao().insert(
        AuraFeedbackEntity(
          suggestionKey = suggestionKey,
          suggestionKind = kind,
          outcome = outcome.name,
          timestampMs = timestampMs,
        )
      )
      db.feedbackDao().pruneOldest(AuraDatabase.MAX_FEEDBACK)
    }
  }

  suspend fun setLearningEnabled(enabled: Boolean) {
    prefs.setAuraLearningEnabled(enabled)
  }

  suspend fun dismissSuggestion(key: String, kind: String = "DOMAIN_HINT") {
    prefs.dismissAuraSuggestion(key)
    recordSuggestionFeedback(key, kind, AuraFeedbackOutcome.DISMISSED)
  }

  suspend fun clearAllAuraData() {
    writeLock.withLock {
      activeSession = null
      recentCompletedTrackAt.clear()
      recentWatchedVideoIds.clear()
      lastSoundSignature = null
      lastCanvasSignature = null
      lastScreenRoute = null
      db.eventDao().clearAll()
      db.sessionDao().clearAll()
      db.feedbackDao().clearAll()
      db.habitStateDao().clearAll()
      prefs.clearAuraPreferences()
    }
  }

  fun computeStats(
    events: List<AuraEventEntity>,
    sessions: List<AuraSessionEntity>,
    favoriteIds: Set<String>,
    allTracks: List<AudioTrack>,
    habitStates: List<AuraHabitStateEntity> = emptyList(),
  ): AuraStatsSnapshot = AuraTimeAnalyzer.analyzeStats(events, sessions, favoriteIds, allTracks, habitStates)

  companion object {
    const val MIN_PAUSE_RECORD_MS = 10_000L
    const val MIN_VIDEO_RECORD_MS = 3_000L
    const val SESSION_GAP_MS = 15 * 60_000L
    const val REPLAY_WINDOW_MS = 15 * 60_000L

    @Volatile
    private var INSTANCE: AuraRepository? = null

    fun getInstance(context: Context): AuraRepository {
      return INSTANCE ?: synchronized(this) {
        INSTANCE ?: AuraRepository(
          db = AuraDatabase.getInstance(context.applicationContext),
          prefs = UserPreferencesRepository.getInstance(context.applicationContext),
        ).also { INSTANCE = it }
      }
    }
  }
}
