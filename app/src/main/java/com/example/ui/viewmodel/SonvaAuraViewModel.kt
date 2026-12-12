package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.aura.AuraCanvasRecommendation
import com.example.data.aura.AuraEventEntity
import com.example.data.aura.AuraFeedbackEntity
import com.example.data.aura.AuraFeedbackOutcome
import com.example.data.aura.AuraHabitStateEntity
import com.example.data.aura.AuraPreferenceEngine
import com.example.data.aura.AuraRepository
import com.example.data.aura.AuraSoundRecommendation
import com.example.data.aura.AuraStatsSnapshot
import com.example.data.aura.AuraSuggestion
import com.example.data.aura.AuraSuggestionKind
import com.example.data.aura.AuraUnifiedInsights
import com.example.data.model.AudioTrack
import com.example.data.model.CanvasSettings
import com.example.data.model.QueueSource
import com.example.data.model.VideoItem
import com.example.data.model.VisualizerStyle
import com.example.data.pegel.PegelProfile
import com.example.data.pegel.PegelSavedDevice
import com.example.data.pegel.PegelStoredSnapshot
import com.example.data.preferences.UserPreferencesRepository
import com.example.playback.EchoAdaptivePrefs
import com.example.playback.MediaEngineHolder
import com.example.playback.device.OutputDevice
import com.example.playback.pegel.ReverbRoom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private data class AuraDomainContext(
  val visibleVideos: List<VideoItem> = emptyList(),
  val hiddenVideoIds: Set<String> = emptySet(),
  val visualizerStyle: VisualizerStyle = VisualizerStyle.LED_MATRIX,
  val canvasSettings: CanvasSettings = CanvasSettings(),
  val verseFontScale: Int? = null,
)

/**
 * Exposes Aura's shared on-device behavioral brain across all SONVA modules:
 * statistics, evolving taste anchors, behavioral shifts, and explicit-consent recommendations.
 * Never silently mutates audio DSP, playback queue, or user settings.
 */
class SonvaAuraViewModel(application: Application) : AndroidViewModel(application) {

  private val ctx = application.applicationContext
  private val auraRepo = AuraRepository.getInstance(ctx)
  private val prefs = UserPreferencesRepository.getInstance(ctx)
  private val pegelRepo = MediaEngineHolder.ensurePegelRepository(ctx)

  private val _libraryTracks = MutableStateFlow<List<AudioTrack>>(emptyList())
  private val _domainContext = MutableStateFlow(AuraDomainContext())

  val learningEnabled: StateFlow<Boolean> = auraRepo.learningEnabledFlow
    .stateIn(viewModelScope, SharingStarted.Eagerly, true)

  val dismissedSuggestionKeys: StateFlow<Set<String>> = auraRepo.dismissedSuggestionKeysFlow
    .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

  val statsSnapshot: StateFlow<AuraStatsSnapshot> = combine(
    auraRepo.recentEventsFlow,
    auraRepo.recentSessionsFlow,
    prefs.favoriteIdsFlow,
    _libraryTracks,
    auraRepo.habitStatesFlow,
  ) { events, sessions, favs, tracks, habits ->
    auraRepo.computeStats(
      events = events,
      sessions = sessions,
      favoriteIds = favs,
      allTracks = tracks,
      habitStates = habits,
    )
  }
    .flowOn(Dispatchers.Default)
    .stateIn(viewModelScope, SharingStarted.Eagerly, AuraStatsSnapshot())

  val suggestions: StateFlow<List<AuraSuggestion>> = combine(
    auraRepo.recentEventsFlow,
    prefs.favoriteIdsFlow,
    _libraryTracks,
    pegelRepo.profilesFlow,
    pegelRepo.devicesFlow,
    MediaEngineHolder.activeOutputDevice,
    pegelRepo.snapshotFlow,
    dismissedSuggestionKeys,
    learningEnabled,
    auraRepo.recentFeedbackFlow,
  ) { values ->
    @Suppress("UNCHECKED_CAST")
    val events = values[0] as List<AuraEventEntity>
    @Suppress("UNCHECKED_CAST")
    val favs = values[1] as Set<String>
    @Suppress("UNCHECKED_CAST")
    val tracks = values[2] as List<AudioTrack>
    @Suppress("UNCHECKED_CAST")
    val profiles = values[3] as List<PegelProfile>
    @Suppress("UNCHECKED_CAST")
    val devices = values[4] as List<PegelSavedDevice>
    val activeDevice = values[5] as OutputDevice?
    val snap = values[6] as PegelStoredSnapshot
    @Suppress("UNCHECKED_CAST")
    val dismissed = values[7] as Set<String>
    val enabled = values[8] as Boolean
    @Suppress("UNCHECKED_CAST")
    val feedback = values[9] as List<AuraFeedbackEntity>

    AuraPreferenceEngine.generateSuggestions(
      events = events,
      favoriteIds = favs,
      allTracks = tracks,
      profiles = profiles,
      savedDevices = devices,
      activeDevice = activeDevice,
      activeProfileId = snap.activeProfileId,
      dismissedKeys = dismissed,
      learningEnabled = enabled,
      feedback = feedback,
    )
  }
    .flowOn(Dispatchers.Default)
    .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

  val unifiedInsights: StateFlow<AuraUnifiedInsights> = combine(
    auraRepo.recentEventsFlow,
    statsSnapshot,
    suggestions,
    _domainContext,
    MediaEngineHolder.activeOutputDevice,
    pegelRepo.devicesFlow,
    pegelRepo.snapshotFlow,
    dismissedSuggestionKeys,
    learningEnabled,
  ) { values ->
    @Suppress("UNCHECKED_CAST")
    val events = values[0] as List<AuraEventEntity>
    val stats = values[1] as AuraStatsSnapshot
    @Suppress("UNCHECKED_CAST")
    val curSuggestions = values[2] as List<AuraSuggestion>
    val domCtx = values[3] as AuraDomainContext
    val activeDevice = values[4] as OutputDevice?
    @Suppress("UNCHECKED_CAST")
    val savedDevices = values[5] as List<PegelSavedDevice>
    val pegelSnap = values[6] as PegelStoredSnapshot
    @Suppress("UNCHECKED_CAST")
    val dismissed = values[7] as Set<String>
    val enabled = values[8] as Boolean

    AuraPreferenceEngine.synthesizeUnifiedInsights(
      events = events,
      stats = stats,
      suggestions = curSuggestions,
      visibleVideos = domCtx.visibleVideos,
      hiddenVideoIds = domCtx.hiddenVideoIds,
      activeDevice = activeDevice,
      savedDevices = savedDevices,
      currentSoundState = pegelSnap.working,
      activeProfileId = pegelSnap.activeProfileId,
      currentVisualizerStyle = domCtx.visualizerStyle,
      currentCanvasSettings = domCtx.canvasSettings,
      currentVerseFontScale = domCtx.verseFontScale,
      dismissedKeys = dismissed,
      learningEnabled = enabled,
    )
  }
    .flowOn(Dispatchers.Default)
    .stateIn(viewModelScope, SharingStarted.Eagerly, AuraUnifiedInsights())

  private val _lastFeedbackKey = MutableStateFlow<String?>(null)
  val lastFeedbackKey: StateFlow<String?> = _lastFeedbackKey.asStateFlow()

  fun ensureCollectorStarted() {
    auraRepo.startCollectorIfNeeded()
  }

  fun updateLibraryTracks(tracks: List<AudioTrack>) {
    if (_libraryTracks.value !== tracks) {
      _libraryTracks.value = tracks
    }
  }

  fun updateVideoContext(visibleVideos: List<VideoItem>, hiddenVideoIds: Set<String>) {
    val cur = _domainContext.value
    if (cur.visibleVideos !== visibleVideos || cur.hiddenVideoIds != hiddenVideoIds) {
      _domainContext.value = cur.copy(
        visibleVideos = visibleVideos,
        hiddenVideoIds = hiddenVideoIds,
      )
    }
  }

  fun updateCanvasContext(style: VisualizerStyle, settings: CanvasSettings) {
    val cur = _domainContext.value
    if (cur.visualizerStyle != style || cur.canvasSettings != settings) {
      _domainContext.value = cur.copy(
        visualizerStyle = style,
        canvasSettings = settings,
      )
    }
  }

  fun updateVerseFontScale(fontScaleLevel: Int?) {
    val cur = _domainContext.value
    if (cur.verseFontScale != fontScaleLevel) {
      _domainContext.value = cur.copy(verseFontScale = fontScaleLevel)
    }
  }

  fun setLearningEnabled(enabled: Boolean) {
    viewModelScope.launch {
      auraRepo.setLearningEnabled(enabled)
    }
  }

  fun dismissSuggestion(key: String, kind: String = "SUGGESTION") {
    viewModelScope.launch {
      auraRepo.dismissSuggestion(key, kind)
    }
  }

  fun clearAllAuraData() {
    viewModelScope.launch {
      EchoAdaptivePrefs.reset(ctx)
      auraRepo.clearAllAuraData()
      _lastFeedbackKey.value = "cleared"
    }
  }

  fun consumeFeedbackKey() {
    _lastFeedbackKey.value = null
  }

  /**
   * Explicitly applies an Aura suggestion ONLY when directly triggered by the user.
   */
  fun acceptSuggestion(
    suggestion: AuraSuggestion,
    onOpenArtist: ((String) -> Unit)? = null,
  ) {
    viewModelScope.launch {
      auraRepo.recordSuggestionFeedback(
        suggestionKey = suggestion.key,
        kind = suggestion.kind.name,
        outcome = AuraFeedbackOutcome.ACCEPTED,
      )
    }
    when (suggestion.kind) {
      AuraSuggestionKind.CONTEXTUAL_TIME_MIX,
      AuraSuggestionKind.EMERGING_TASTE_MIX -> {
        val byId = _libraryTracks.value.associateBy { it.id }
        val queueTracks = suggestion.targetTrackIds.mapNotNull { byId[it] }
        if (queueTracks.isNotEmpty()) {
          MediaEngineHolder.ensureServiceStarted(ctx)
          MediaEngineHolder.loadQueue(queueTracks, QueueSource.SMART_PLAYLIST, 0, 0L, autoPlay = true)
          _lastFeedbackKey.value = "applied_mix"
        }
      }

      AuraSuggestionKind.SOUND_PROFILE_MATCH -> {
        val profileId = suggestion.targetProfileId ?: return
        viewModelScope.launch {
          val loaded = pegelRepo.loadProfile(profileId)
          if (loaded != null) {
            val snap = pegelRepo.store.readSnapshot()
            MediaEngineHolder.syncFromRepositorySnapshot(snap)
            _lastFeedbackKey.value = "applied_profile"
          }
        }
      }

      AuraSuggestionKind.ARTIST_FOCUS -> {
        val artist = suggestion.targetArtist
        if (!artist.isNullOrBlank() && onOpenArtist != null) {
          onOpenArtist(artist)
        } else {
          val byId = _libraryTracks.value.associateBy { it.id }
          val queueTracks = suggestion.targetTrackIds.mapNotNull { byId[it] }
          if (queueTracks.isNotEmpty()) {
            MediaEngineHolder.ensureServiceStarted(ctx)
            MediaEngineHolder.loadQueue(queueTracks, QueueSource.ARTIST, 0, 0L, autoPlay = true)
            _lastFeedbackKey.value = "applied_mix"
          }
        }
      }
    }
  }

  /**
   * Applies an explicit user-approved Resonance DSP or profile recommendation.
   */
  fun acceptSoundRecommendation(rec: AuraSoundRecommendation) {
    viewModelScope.launch {
      auraRepo.recordSuggestionFeedback(
        suggestionKey = rec.key,
        kind = "RESONANCE_SOUND",
        outcome = AuraFeedbackOutcome.ACCEPTED,
      )
      if (rec.profileId != null) {
        val loaded = pegelRepo.loadProfile(rec.profileId)
        if (loaded != null) {
          val snap = pegelRepo.store.readSnapshot()
          MediaEngineHolder.syncFromRepositorySnapshot(snap)
          _lastFeedbackKey.value = "applied_profile"
        }
      } else {
        pegelRepo.updateSettings { it.copy(enabled = true) }
        val updated = pegelRepo.updateWorkingState { working ->
          working.copy(
            bassOn = rec.bassStrength > 0.05f || working.bassOn,
            bassStrength = if (rec.bassStrength > 0.05f) rec.bassStrength else working.bassStrength,
            loudnessOn = rec.loudnessStrength > 0.05f || working.loudnessOn,
            loudnessStrength = if (rec.loudnessStrength > 0.05f) rec.loudnessStrength else working.loudnessStrength,
            virtualizerOn = rec.virtualizerStrength > 0.05f || working.virtualizerOn,
            virtualizerStrength = if (rec.virtualizerStrength > 0.05f) rec.virtualizerStrength else working.virtualizerStrength,
            reverb = if (rec.reverbRoom != ReverbRoom.NONE) rec.reverbRoom else working.reverb,
          )
        }
        MediaEngineHolder.applySoundState(updated)
        _lastFeedbackKey.value = "applied_profile"
      }
    }
  }

  /**
   * Applies an explicit user-approved Canvas visualizer preset recommendation.
   */
  fun acceptCanvasRecommendation(rec: AuraCanvasRecommendation) {
    viewModelScope.launch {
      auraRepo.recordSuggestionFeedback(
        suggestionKey = rec.key,
        kind = "CANVAS_STYLE",
        outcome = AuraFeedbackOutcome.ACCEPTED,
      )
      rec.targetStyle?.let { prefs.saveVisualizerStyle(it) }
      rec.targetSettings?.let { cfg ->
        val clean = cfg.normalized()
        MediaEngineHolder.visualizerEngine.updateConfig(clean)
        prefs.saveCanvasSettings(clean)
      }
      _lastFeedbackKey.value = "applied_canvas"
    }
  }

  /**
   * Records acceptance when the user applies a Verse typography or video recommendation.
   */
  fun recordDomainRecommendationAccepted(key: String, kind: String) {
    viewModelScope.launch {
      auraRepo.recordSuggestionFeedback(
        suggestionKey = key,
        kind = kind,
        outcome = AuraFeedbackOutcome.ACCEPTED,
      )
    }
  }
}
