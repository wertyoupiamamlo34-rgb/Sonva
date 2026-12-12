package com.example.data.aura

import com.example.data.model.AudioTrack
import com.example.data.model.CanvasFrequencyTilt
import com.example.data.model.CanvasRefreshRateMode
import com.example.data.model.CanvasSettings
import com.example.data.model.CanvasSmoothingPreset
import com.example.data.model.VideoItem
import com.example.data.model.VisualizerStyle
import com.example.data.pegel.PegelProfile
import com.example.data.pegel.PegelSavedDevice
import com.example.playback.device.OutputDevice
import com.example.playback.events.PauseOrigin
import com.example.playback.events.TransitionReason
import com.example.playback.pegel.ReverbRoom
import com.example.playback.pegel.SoundState
import kotlin.math.min
import kotlin.math.roundToInt

data class TrackAffinityResult(
  val trackId: String,
  val score: Float,
  val completedCount: Int,
  val bucketCompletedCount: Int,
  val deliberateSkipCount: Int,
  val suppressed: Boolean,
  val replayCount: Int = 0,
  val recencyWeightedScore: Float = 0f,
)

/**
 * Pure, explainable local adaptive intelligence engine shared across SONVA.
 *
 * Guarantees:
 * - Zero cloud/remote calls; operates deterministically on local Room telemetry + user state.
 * - Ignores forced/external interruptions (sleep timer, video handoff) and brief (<10s) pauses.
 * - Separates long-term vs emerging taste with exponential recency decay & replay signals.
 * - Adapts confidence weights from explicit user feedback (Accept / Dismiss).
 * - Respects explicit user favorites and explicit Pegel device-profile bindings.
 * - Produces user-approvable suggestions & contextual guidance; never mutates playback or DSP silently.
 */
object AuraPreferenceEngine {

  const val MIN_COMPLETION_RATIO = 0.85f
  const val MAX_SKIP_RATIO = 0.25f
  const val MIN_POSITIVE_EVIDENCE = 2
  const val MIN_SKIP_EVIDENCE = 2
  const val MIN_ARTIST_FOCUS_COMPLETIONS = 3
  const val MIN_PROFILE_MATCH_EVIDENCE = 2
  const val MIN_SOUND_ADAPT_EVIDENCE = 3
  const val MIN_CANVAS_ADAPT_EVIDENCE = 2
  const val MIN_VERSE_ADAPT_EVIDENCE = 2

  fun scoreTracks(
    events: List<AuraEventEntity>,
    favoriteIds: Set<String>,
    currentBucket: AuraTimeBucket,
    nowMs: Long = System.currentTimeMillis(),
  ): Map<String, TrackAffinityResult> {
    data class MutableAccum(
      var completes: Int = 0,
      var bucketCompletes: Int = 0,
      var deliberateSkips: Int = 0,
      var replays: Int = 0,
      var weightedCompletes: Float = 0f,
    )

    val latestTs = events.maxOfOrNull { it.timestampMs } ?: nowMs
    val effectiveNow = maxOf(nowMs, latestTs)

    val byTrack = linkedMapOf<String, MutableAccum>()
    events.asSequence()
      .filter { it.eventType == AuraEventTypes.TRACK_SESSION && it.mediaId.isNotBlank() }
      .forEach { ev ->
        if (ev.pauseOrigin == PauseOrigin.FORCED_EXTERNAL.name) return@forEach
        if (ev.reasonOrDetail == TransitionReason.PAUSED.name &&
          ev.listenedMs < AuraRepository.MIN_PAUSE_RECORD_MS
        ) {
          return@forEach
        }

        val acc = byTrack.getOrPut(ev.mediaId) { MutableAccum() }
        val isComplete = ev.reasonOrDetail == TransitionReason.COMPLETED.name ||
          ev.completionRatio >= MIN_COMPLETION_RATIO
        val isDeliberateSkip = ev.reasonOrDetail == TransitionReason.MANUAL_SKIP.name &&
          ev.completionRatio < MAX_SKIP_RATIO
        val isReplay = ev.deviceKey == "REPLAY"
        val w = AuraTimeAnalyzer.recencyWeight(ev.timestampMs, effectiveNow)

        if (isComplete) {
          acc.completes++
          acc.weightedCompletes += w * (if (isReplay) 1.35f else 1.0f)
          if (AuraTimeAnalyzer.bucketForHour(ev.hourOfDay) == currentBucket) {
            acc.bucketCompletes++
          }
        } else if (isDeliberateSkip) {
          acc.deliberateSkips++
        }
        if (isReplay) {
          acc.replays++
        }
      }

    val allIds = (byTrack.keys + favoriteIds).toSet()
    val results = linkedMapOf<String, TrackAffinityResult>()
    allIds.forEach { id ->
      val acc = byTrack[id] ?: MutableAccum()
      val isFav = id in favoriteIds

      val positiveScore = when {
        acc.completes >= MIN_POSITIVE_EVIDENCE ->
          (acc.completes * 2.0f) + (acc.bucketCompletes * 1.25f) + (acc.replays * 1.0f)
        else -> 0f
      }
      val favBaseline = if (isFav) 3.0f else 0f

      val suppress = !isFav &&
        acc.deliberateSkips >= MIN_SKIP_EVIDENCE &&
        acc.completes == 0

      val negativePenalty = when {
        isFav -> 0f
        acc.deliberateSkips >= MIN_SKIP_EVIDENCE -> acc.deliberateSkips * 1.75f
        else -> 0f
      }

      val rawScore = positiveScore + favBaseline - negativePenalty
      val finalScore = if (isFav) rawScore.coerceAtLeast(1.5f) else rawScore

      results[id] = TrackAffinityResult(
        trackId = id,
        score = finalScore,
        completedCount = acc.completes,
        bucketCompletedCount = acc.bucketCompletes,
        deliberateSkipCount = acc.deliberateSkips,
        suppressed = suppress,
        replayCount = acc.replays,
        recencyWeightedScore = (acc.weightedCompletes * 2.0f + favBaseline - negativePenalty),
      )
    }
    return results
  }

  private fun feedbackConfidenceDelta(
    kindName: String,
    feedback: List<AuraFeedbackEntity>,
  ): Int {
    if (feedback.isEmpty()) return 0
    val matching = feedback.filter { it.suggestionKind == kindName }
    if (matching.isEmpty()) return 0
    val accepted = matching.count { it.outcome == AuraFeedbackOutcome.ACCEPTED.name }
    val dismissed = matching.count { it.outcome == AuraFeedbackOutcome.DISMISSED.name }
    return (accepted * 4 - dismissed * 6).coerceIn(-15, 10)
  }

  fun generateSuggestions(
    events: List<AuraEventEntity>,
    favoriteIds: Set<String>,
    allTracks: List<AudioTrack>,
    profiles: List<PegelProfile> = emptyList(),
    savedDevices: List<PegelSavedDevice> = emptyList(),
    activeDevice: OutputDevice? = null,
    activeProfileId: Long? = null,
    currentBucket: AuraTimeBucket = AuraTimeAnalyzer.currentBucket(),
    dismissedKeys: Set<String> = emptySet(),
    learningEnabled: Boolean = true,
    feedback: List<AuraFeedbackEntity> = emptyList(),
    nowMs: Long = System.currentTimeMillis(),
  ): List<AuraSuggestion> {
    if (!learningEnabled || allTracks.isEmpty() || events.isEmpty()) {
      return emptyList()
    }

    val trackById = allTracks.associateBy { it.id }
    val affinities = scoreTracks(events, favoriteIds, currentBucket, nowMs)
    val suggestions = mutableListOf<AuraSuggestion>()

    val latestTs = events.maxOfOrNull { it.timestampMs } ?: nowMs
    val effectiveNow = maxOf(nowMs, latestTs)
    val recentCutoffMs = effectiveNow - AuraTimeAnalyzer.SEVEN_DAYS_MS

    // 1. Contextual Time-of-Day Mix suggestion
    val timeMixKey = "time_mix_${currentBucket.name}"
    if (timeMixKey !in dismissedKeys) {
      val rankedTracks = affinities.values
        .asSequence()
        .filter { !it.suppressed && it.trackId in trackById }
        .filter { it.completedCount >= MIN_POSITIVE_EVIDENCE || (it.trackId in favoriteIds && it.bucketCompletedCount >= 1) }
        .sortedWith(
          compareByDescending<TrackAffinityResult> { it.bucketCompletedCount }
            .thenByDescending { it.recencyWeightedScore }
            .thenByDescending { it.score }
            .thenByDescending { it.completedCount }
        )
        .toList()

      val totalEvidence = rankedTracks.sumOf { it.completedCount }.coerceAtLeast(rankedTracks.size)
      if (rankedTracks.isNotEmpty() && totalEvidence >= MIN_POSITIVE_EVIDENCE) {
        val bucketFocusedCount = rankedTracks.count { it.bucketCompletedCount > 0 }
        val mixIds = rankedTracks.take(15).map { it.trackId }
        val delta = feedbackConfidenceDelta(AuraSuggestionKind.CONTEXTUAL_TIME_MIX.name, feedback)
        suggestions += AuraSuggestion(
          key = timeMixKey,
          kind = AuraSuggestionKind.CONTEXTUAL_TIME_MIX,
          timeBucket = currentBucket,
          targetTrackIds = mixIds,
          evidenceCount = if (bucketFocusedCount > 0) rankedTracks.sumOf { it.bucketCompletedCount }.coerceAtLeast(totalEvidence) else totalEvidence,
          confidencePercent = (58 + min(totalEvidence * 5, 36) + delta).coerceIn(50, 96),
        )
      }
    }

    // 2. Contextual Sound Profile Match (respects explicit Pegel device bindings)
    val explicitBoundProfileId = activeDevice?.key?.let { key ->
      savedDevices.firstOrNull { it.key == key }?.profileId
    }
    if (explicitBoundProfileId == null && profiles.isNotEmpty()) {
      val profilesById = profiles.associateBy { it.id }
      val contextProfileEvents = events.filter { ev ->
        ev.eventType == AuraEventTypes.PROFILE_APPLIED &&
          ev.profileId != null &&
          ev.profileId != activeProfileId &&
          ev.profileId in profilesById &&
          (AuraTimeAnalyzer.bucketForHour(ev.hourOfDay) == currentBucket ||
            (activeDevice != null && ev.deviceKey == activeDevice.key))
      }
      val topProfileMatch = contextProfileEvents
        .groupingBy { it.profileId!! }
        .eachCount()
        .entries
        .maxByOrNull { it.value }

      if (topProfileMatch != null && topProfileMatch.value >= MIN_PROFILE_MATCH_EVIDENCE) {
        val targetProfile = profilesById[topProfileMatch.key]
        if (targetProfile != null) {
          val profileKey = "sound_profile_${targetProfile.id}_${currentBucket.name}"
          if (profileKey !in dismissedKeys) {
            val delta = feedbackConfidenceDelta(AuraSuggestionKind.SOUND_PROFILE_MATCH.name, feedback)
            suggestions += AuraSuggestion(
              key = profileKey,
              kind = AuraSuggestionKind.SOUND_PROFILE_MATCH,
              timeBucket = currentBucket,
              targetProfileId = targetProfile.id,
              targetProfileName = targetProfile.name,
              targetDeviceLabel = activeDevice?.label,
              evidenceCount = topProfileMatch.value,
              confidencePercent = (62 + min(topProfileMatch.value * 8, 33) + delta).coerceIn(50, 96),
            )
          }
        }
      }
    }

    // 3. Artist Focus + Emerging Taste detection
    val artistCompletions = linkedMapOf<String, Int>()
    val artistRecentCompletes = linkedMapOf<String, Int>()
    val artistOlderCompletes = linkedMapOf<String, Int>()
    val artistSkips = linkedMapOf<String, Int>()

    events.asSequence()
      .filter {
        it.eventType == AuraEventTypes.TRACK_SESSION &&
          it.pauseOrigin != PauseOrigin.FORCED_EXTERNAL.name
      }
      .forEach { ev ->
        val rawArtist = trackById[ev.mediaId]?.artist ?: ev.artist
        val artist = rawArtist.trim()
        if (artist.isBlank() || artist.equals("Unknown", ignoreCase = true) ||
          artist.equals("<unknown>", ignoreCase = true)
        ) {
          return@forEach
        }
        val isComplete = ev.reasonOrDetail == TransitionReason.COMPLETED.name ||
          ev.completionRatio >= MIN_COMPLETION_RATIO
        val isSkip = ev.reasonOrDetail == TransitionReason.MANUAL_SKIP.name &&
          ev.completionRatio < MAX_SKIP_RATIO
        if (isComplete) {
          artistCompletions[artist] = (artistCompletions[artist] ?: 0) + 1
          if (ev.timestampMs >= recentCutoffMs) {
            artistRecentCompletes[artist] = (artistRecentCompletes[artist] ?: 0) + 1
          } else {
            artistOlderCompletes[artist] = (artistOlderCompletes[artist] ?: 0) + 1
          }
        } else if (isSkip) {
          artistSkips[artist] = (artistSkips[artist] ?: 0) + 1
        }
      }

    val bestArtistEntry = artistCompletions.entries
      .filter { (artist, count) ->
        val skips = artistSkips[artist] ?: 0
        count >= MIN_ARTIST_FOCUS_COMPLETIONS && count > skips * 2
      }
      .maxByOrNull { it.value }

    if (bestArtistEntry != null) {
      val artistName = bestArtistEntry.key
      val artistKey = "artist_focus_${artistName.lowercase()}"
      if (artistKey !in dismissedKeys) {
        val artistTrackIds = allTracks
          .filter { it.artist.equals(artistName, ignoreCase = true) }
          .map { it.id }
        if (artistTrackIds.isNotEmpty()) {
          val delta = feedbackConfidenceDelta(AuraSuggestionKind.ARTIST_FOCUS.name, feedback)
          suggestions += AuraSuggestion(
            key = artistKey,
            kind = AuraSuggestionKind.ARTIST_FOCUS,
            targetTrackIds = artistTrackIds,
            targetArtist = artistName,
            evidenceCount = bestArtistEntry.value,
            confidencePercent = (60 + min(bestArtistEntry.value * 6, 35) + delta).coerceIn(50, 96),
          )
        }
      }
    }

    // 4. Emerging Taste Shift Mix (if a newer artist surges in the last 7d & differs from top focus)
    val emergingEntry = artistRecentCompletes.entries
      .filter { (artist, recentCount) ->
        val older = artistOlderCompletes[artist] ?: 0
        val skips = artistSkips[artist] ?: 0
        recentCount >= MIN_POSITIVE_EVIDENCE &&
          recentCount > older * 2 &&
          recentCount > skips * 2 &&
          !artist.equals(bestArtistEntry?.key, ignoreCase = true)
      }
      .maxByOrNull { it.value }

    if (emergingEntry != null && suggestions.size < 3) {
      val artistName = emergingEntry.key
      val emergingKey = "emerging_taste_${artistName.lowercase()}"
      if (emergingKey !in dismissedKeys) {
        val trackIds = allTracks
          .filter { it.artist.equals(artistName, ignoreCase = true) }
          .map { it.id }
        if (trackIds.isNotEmpty()) {
          suggestions += AuraSuggestion(
            key = emergingKey,
            kind = AuraSuggestionKind.EMERGING_TASTE_MIX,
            targetTrackIds = trackIds,
            targetArtist = artistName,
            evidenceCount = emergingEntry.value,
            confidencePercent = (58 + min(emergingEntry.value * 8, 32)).coerceIn(54, 92),
            isEmergingSignal = true,
          )
        }
      }
    }

    return suggestions.take(3)
  }

  /**
   * Produces domain-specific adaptive guidance consumed by Home, Video Core, Resonance,
   * Canvas, Verse, and Echo. All recommendations are non-mutating and require user consent
   * (except Echo alert quieting which stays inside user-enabled NotificationSettings).
   */
  fun synthesizeUnifiedInsights(
    events: List<AuraEventEntity>,
    stats: AuraStatsSnapshot,
    suggestions: List<AuraSuggestion>,
    visibleVideos: List<VideoItem>,
    hiddenVideoIds: Set<String>,
    activeDevice: OutputDevice?,
    savedDevices: List<PegelSavedDevice>,
    currentSoundState: SoundState,
    activeProfileId: Long?,
    currentVisualizerStyle: VisualizerStyle,
    currentCanvasSettings: CanvasSettings,
    currentVerseFontScale: Int?,
    dismissedKeys: Set<String>,
    learningEnabled: Boolean,
    currentBucket: AuraTimeBucket = AuraTimeAnalyzer.currentBucket(),
  ): AuraUnifiedInsights {
    if (!learningEnabled) return AuraUnifiedInsights()

    // 1. Home Insight (frequent destination + shift + top suggestion)
    val destCounts = linkedMapOf<AuraQuickDestination, Int>()
    events.asSequence()
      .filter { it.eventType == AuraEventTypes.SCREEN_VISIT }
      .forEach { ev ->
        val dest = when (ev.reasonOrDetail) {
          "home_videos", "video" -> AuraQuickDestination.VIDEOS
          "home_songs", "player" -> AuraQuickDestination.SONGS
          "home_artists", "artist_detail" -> AuraQuickDestination.ARTISTS
          "home_playlists", "playlist_detail" -> AuraQuickDestination.PLAYLISTS
          "equalizer" -> AuraQuickDestination.RESONANCE
          else -> null
        }
        if (dest != null) {
          destCounts[dest] = (destCounts[dest] ?: 0) + 1
        }
      }
    val rankedDests = destCounts.entries
      .filter { it.value >= 2 }
      .sortedByDescending { it.value }
      .map { it.key }
    val primaryDest = rankedDests.firstOrNull()
    val secondaryDest = rankedDests.getOrNull(1)
    val highlightedShift = stats.behavioralShifts.firstOrNull()
    val topSuggestion = suggestions.firstOrNull()
    val homeHasSignal = primaryDest != null || topSuggestion != null || highlightedShift != null

    val homeInsight = AuraHomeInsight(
      hasMeaningfulSignal = homeHasSignal,
      currentBucket = currentBucket,
      preferredDestination = primaryDest,
      secondaryDestination = secondaryDest,
      highlightedShift = highlightedShift,
      topSuggestion = topSuggestion,
    )

    // 2. Video Core Recommendations (strictly excludes hidden vault IDs)
    val visibleById = visibleVideos
      .filter { it.id !in hiddenVideoIds && it.isAccessible }
      .associateBy { it.id }

    val videoRecs = stats.topVideos
      .asSequence()
      .filter { stat ->
        stat.videoId !in hiddenVideoIds &&
          stat.videoId in visibleById &&
          (stat.watchCount >= 2 || stat.rewatchCount >= 1)
      }
      .mapNotNull { stat ->
        val key = "video_rec_${stat.videoId}"
        if (key in dismissedKeys) return@mapNotNull null
        val evidence = stat.watchCount + stat.rewatchCount
        AuraVideoRecommendation(
          key = key,
          videoId = stat.videoId,
          title = visibleById[stat.videoId]?.displayTitle ?: stat.title,
          evidenceCount = evidence,
          confidencePercent = (58 + min(evidence * 9, 36)).coerceIn(58, 94),
          isRewatchPattern = stat.rewatchCount > 0 || stat.completedCount >= 2,
        )
      }
      .take(2)
      .toList()

    // 3. Resonance Sound Recommendation (explicit consent, respects device binding)
    val explicitBound = activeDevice?.key?.let { key -> savedDevices.firstOrNull { it.key == key }?.profileId } != null
    val profileSuggestion = suggestions.firstOrNull { it.kind == AuraSuggestionKind.SOUND_PROFILE_MATCH }
    val soundRec = when {
      explicitBound -> null
      profileSuggestion != null && profileSuggestion.key !in dismissedKeys -> {
        AuraSoundRecommendation(
          key = profileSuggestion.key,
          profileId = profileSuggestion.targetProfileId,
          profileName = profileSuggestion.targetProfileName,
          deviceLabel = activeDevice?.label ?: profileSuggestion.targetDeviceLabel,
          evidenceCount = profileSuggestion.evidenceCount,
          confidencePercent = profileSuggestion.confidencePercent,
        )
      }
      stats.soundInsight != null &&
        stats.soundInsight.sampleCount >= MIN_SOUND_ADAPT_EVIDENCE &&
        activeProfileId == null -> {
        val si = stats.soundInsight
        val differsSignificantly =
          (si.dominantReverb != ReverbRoom.NONE && currentSoundState.reverb != si.dominantReverb) ||
            (si.avgBassStrength >= 0.35f && currentSoundState.bassStrength < 0.15f)
        val soundKey = "sound_adapt_${si.dominantReverb.name}_${(si.avgBassStrength * 10).roundToInt()}"
        if (differsSignificantly && soundKey !in dismissedKeys) {
          AuraSoundRecommendation(
            key = soundKey,
            profileId = null,
            profileName = null,
            deviceLabel = activeDevice?.label ?: si.preferredDeviceLabel,
            reverbRoom = si.dominantReverb,
            bassStrength = si.avgBassStrength,
            loudnessStrength = si.avgLoudnessStrength,
            virtualizerStrength = si.avgVirtualizerStrength,
            evidenceCount = si.sampleCount,
            confidencePercent = si.confidencePercent,
          )
        } else null
      }
      else -> null
    }

    // 4. Canvas Visual Recommendation
    val canvasRec = stats.canvasInsight?.takeIf { it.sampleCount >= MIN_CANVAS_ADAPT_EVIDENCE }?.let { ci ->
      val differs = currentVisualizerStyle != ci.preferredStyle ||
        currentCanvasSettings.refreshRateMode != ci.preferredRefreshMode ||
        currentCanvasSettings.smoothing != ci.preferredSmoothing ||
        currentCanvasSettings.frequencyTilt != ci.preferredTilt
      val canvasKey = "canvas_adapt_${ci.preferredStyle.wireName}_${ci.preferredRefreshMode.wireName}"
      if (differs && canvasKey !in dismissedKeys) {
        AuraCanvasRecommendation(
          key = canvasKey,
          targetStyle = ci.preferredStyle,
          targetSettings = currentCanvasSettings.copy(
            smoothing = ci.preferredSmoothing,
            frequencyTilt = ci.preferredTilt,
            refreshRateMode = ci.preferredRefreshMode,
          ).normalized(),
          evidenceCount = ci.sampleCount,
          confidencePercent = ci.confidencePercent,
        )
      } else null
    }

    // 5. Verse Typography / Reading Habit Recommendation
    val verseRec = stats.verseInsight?.let { vi ->
      val fontEventsCount = events.count { ev ->
        ev.eventType == AuraEventTypes.VERSE_ACTION && ev.reasonOrDetail.startsWith("font_scale|")
      }
      val verseKey = "verse_font_${vi.preferredFontScaleLevel}"
      if (fontEventsCount >= MIN_VERSE_ADAPT_EVIDENCE &&
        currentVerseFontScale != null &&
        currentVerseFontScale != vi.preferredFontScaleLevel &&
        verseKey !in dismissedKeys
      ) {
        AuraVerseRecommendation(
          key = verseKey,
          targetFontScaleLevel = vi.preferredFontScaleLevel,
          evidenceCount = fontEventsCount,
          confidencePercent = vi.confidencePercent,
        )
      } else null
    }

    return AuraUnifiedInsights(
      homeInsight = homeInsight,
      videoRecommendations = videoRecs,
      soundRecommendation = soundRec,
      canvasRecommendation = canvasRec,
      verseRecommendation = verseRec,
      echoAdaptivity = stats.echoAdaptivity,
    )
  }
}
