package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.lyrics.LyricsParser
import com.example.data.lyrics.LyricsRepository
import com.example.data.lyrics.LyricsSourceType
import com.example.data.model.AudioTrack
import com.example.data.model.CanvasPerformanceSnapshot
import com.example.data.model.CanvasSettings
import com.example.data.model.EqualizerState
import com.example.data.model.LyricLine
import com.example.data.model.PlaybackSnapshot
import com.example.data.model.QueueSource
import com.example.data.model.TrackSortOrder
import com.example.data.model.VideoItem
import com.example.data.model.VerseTrackPreferences
import com.example.data.model.VisualizerFrame
import com.example.data.model.VisualizerStyle
import com.example.data.preferences.UserPreferencesRepository
import com.example.playback.MediaEngineHolder
import com.example.playback.QueueReorderResolver
import com.example.playback.VideoPlaybackEngine
import com.example.playback.VideoPlaybackSnapshot
import com.example.playback.events.SonvaDomainEvent
import com.example.playback.events.SonvaEventBus
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class LyricsUiState(
  val trackId: String? = null,
  val lines: List<LyricLine> = emptyList(),
  val sourceType: LyricsSourceType = LyricsSourceType.NONE,
  val isLoading: Boolean = false,
  val syncOffsetMs: Long = VerseTrackPreferences.DEFAULT_SYNC_OFFSET_MS,
  val fontScaleLevel: Int = VerseTrackPreferences.DEFAULT_FONT_SCALE_LEVEL,
)

private data class PendingVerseOverride(
  val syncOffsetMs: Long? = null,
  val syncGen: Long = 0L,
  val fontScaleLevel: Int? = null,
  val fontGen: Long = 0L,
)

class SonvaPlayerViewModel(application: Application) : AndroidViewModel(application) {

  private val ctx = application.applicationContext
  private val prefs = UserPreferencesRepository.getInstance(ctx)

  val playbackState: StateFlow<PlaybackSnapshot> = MediaEngineHolder.playbackState
  val visualizerFrame: StateFlow<VisualizerFrame> = MediaEngineHolder.visualizerEngine.frame
  val visualizerNeedsMic: StateFlow<Boolean> = MediaEngineHolder.visualizerEngine.permissionRequired
  val canvasTelemetry: StateFlow<CanvasPerformanceSnapshot> = MediaEngineHolder.visualizerEngine.telemetry
  val videoState: StateFlow<VideoPlaybackSnapshot> = VideoPlaybackEngine.state

  val equalizerState: StateFlow<EqualizerState> = prefs.equalizerStateFlow
    .stateIn(viewModelScope, SharingStarted.Eagerly, EqualizerState())

  val visualizerStyle: StateFlow<VisualizerStyle> = prefs.visualizerStyleFlow
    .stateIn(viewModelScope, SharingStarted.Eagerly, VisualizerStyle.LED_MATRIX)

  val canvasSettings: StateFlow<CanvasSettings> = prefs.canvasSettingsFlow
    .stateIn(viewModelScope, SharingStarted.Eagerly, CanvasSettings())

  private val _lyricsState = MutableStateFlow(LyricsUiState())
  val lyricsState: StateFlow<LyricsUiState> = _lyricsState.asStateFlow()

  private var versePendingSeq = 0L
  private val _pendingVersePrefs = MutableStateFlow<Map<String, PendingVerseOverride>>(emptyMap())
  private val persistedVersePrefs: StateFlow<Map<String, VerseTrackPreferences>> =
    prefs.verseTrackPreferencesFlow
      .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

  val verseTrackPreferences: StateFlow<Map<String, VerseTrackPreferences>> = combine(
    persistedVersePrefs,
    _pendingVersePrefs,
  ) { persisted, pending ->
    effectiveVersePreferencesMap(persisted, pending)
  }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

  private var lastLoadedLyricsTrackId: String? = null
  private var lastLoadedLyricsTrackKey: String? = null
  private var lyricsLoadJob: Job? = null
  private var lastCanvasEmitMs: Long = 0L

  init {
    viewModelScope.launch {
      canvasSettings.collect { cfg ->
        MediaEngineHolder.visualizerEngine.updateConfig(cfg)
      }
    }
    viewModelScope.launch {
      verseTrackPreferences.collect { prefsMap ->
        val activeKey = lastLoadedLyricsTrackKey ?: _lyricsState.value.trackId?.takeIf { it.isNotBlank() }
        if (activeKey != null) {
          val trackPrefs = prefsMap[activeKey] ?: VerseTrackPreferences()
          val current = _lyricsState.value
          if (current.syncOffsetMs != trackPrefs.syncOffsetMs ||
            current.fontScaleLevel != trackPrefs.fontScaleLevel
          ) {
            _lyricsState.value = current.copy(
              syncOffsetMs = trackPrefs.syncOffsetMs,
              fontScaleLevel = trackPrefs.fontScaleLevel,
            )
          }
        }
      }
    }
    viewModelScope.launch {
      playbackState.collect { snap ->
        val current = snap.currentTrack
        if (current != null && current.id != lastLoadedLyricsTrackId) {
          loadLyricsForTrack(current, allowOnline = false)
        }
      }
    }
  }

  val currentQueueSource: QueueSource
    get() = MediaEngineHolder.currentQueueSource

  fun playQueue(tracks: List<AudioTrack>, startIndex: Int) {
    playQueue(tracks, startIndex, QueueSource.UNKNOWN)
  }

  fun playQueue(tracks: List<AudioTrack>, startIndex: Int, source: QueueSource) {
    if (tracks.isEmpty()) return
    MediaEngineHolder.ensureServiceStarted(ctx)
    MediaEngineHolder.loadQueue(tracks, source, startIndex, 0L, autoPlay = true)
  }

  fun playAllFromLibrary(tracks: List<AudioTrack>, source: QueueSource) {
    if (tracks.isEmpty()) return
    MediaEngineHolder.ensureServiceStarted(ctx)
    MediaEngineHolder.playAllFromLibrary(tracks, source)
  }

  fun playAllFromLibrary(
    tracks: List<AudioTrack>,
    sortOrder: TrackSortOrder,
    query: String,
  ) {
    val source = QueueReorderResolver.resolveLibraryQueueSource(sortOrder = sortOrder, query = query)
    playAllFromLibrary(tracks = tracks, source = source)
  }

  fun playShuffled(tracks: List<AudioTrack>) {
    playShuffled(tracks, QueueSource.UNKNOWN)
  }

  fun playShuffled(tracks: List<AudioTrack>, source: QueueSource) {
    if (tracks.isEmpty()) return
    MediaEngineHolder.ensureServiceStarted(ctx)
    MediaEngineHolder.setShuffleMode(true)
    val startIdx = (tracks.indices).random()
    MediaEngineHolder.loadQueue(tracks, source, startIdx, 0L, autoPlay = true)
  }

  fun playNext(track: AudioTrack) {
    MediaEngineHolder.ensureServiceStarted(ctx)
    MediaEngineHolder.playNext(track)
  }

  fun syncLibraryTrackMove(
    movedTrackId: String,
    newLibraryOrderIds: List<String>,
    onResult: ((Boolean) -> Unit)? = null,
  ) {
    MediaEngineHolder.syncLibraryTrackMove(movedTrackId, newLibraryOrderIds, onResult)
  }

  fun togglePlayPause() = MediaEngineHolder.togglePlayPause()
  fun next() = MediaEngineHolder.next()
  fun previous() = MediaEngineHolder.previous()
  fun seekTo(posMs: Long) = MediaEngineHolder.seekTo(posMs)
  fun cycleRepeat() = MediaEngineHolder.cycleRepeatMode()
  fun toggleShuffle() = MediaEngineHolder.toggleShuffleMode()
  fun toggleFavoriteCurrent() = MediaEngineHolder.toggleFavoriteForCurrent()
  fun toggleFavoriteById(id: String) = MediaEngineHolder.toggleFavoriteById(id)

  fun jumpToQueueIndex(index: Int) {
    MediaEngineHolder.jumpToQueueIndex(index)
  }

  fun setPlaybackSpeed(speed: Float) = MediaEngineHolder.setPlaybackSpeed(speed)
  fun startSleepTimerMinutes(minutes: Int) = MediaEngineHolder.startSleepTimerMinutes(minutes)
  fun setSleepTimerEndOfTrack(enabled: Boolean) = MediaEngineHolder.setSleepTimerEndOfTrack(enabled)
  fun cancelSleepTimer() = MediaEngineHolder.cancelSleepTimer()

  fun setVisualizerActive(active: Boolean) {
    MediaEngineHolder.setVisualizerActive(active)
  }

  fun setVisualizerStyle(style: VisualizerStyle) {
    val cfg = canvasSettings.value
    SonvaEventBus.emit(
      SonvaDomainEvent.CanvasPreferenceUpdated(
        visualizerStyle = style.wireName,
        smoothing = cfg.smoothing.wireName,
        frequencyTilt = cfg.frequencyTilt.wireName,
        sensitivity = cfg.sensitivity,
        refreshRateMode = cfg.refreshRateMode.wireName,
        trigger = "style_picker",
      )
    )
    viewModelScope.launch {
      prefs.saveVisualizerStyle(style)
    }
  }

  fun updateCanvasSettings(transform: (CanvasSettings) -> CanvasSettings) {
    val prev = canvasSettings.value
    val updated = transform(prev).normalized()
    MediaEngineHolder.visualizerEngine.updateConfig(updated)
    val now = System.currentTimeMillis()
    val discreteChanged = prev.smoothing != updated.smoothing ||
      prev.frequencyTilt != updated.frequencyTilt ||
      prev.refreshRateMode != updated.refreshRateMode
    if (discreteChanged || (now - lastCanvasEmitMs) >= 900L) {
      lastCanvasEmitMs = now
      SonvaEventBus.emit(
        SonvaDomainEvent.CanvasPreferenceUpdated(
          visualizerStyle = visualizerStyle.value.wireName,
          smoothing = updated.smoothing.wireName,
          frequencyTilt = updated.frequencyTilt.wireName,
          sensitivity = updated.sensitivity,
          refreshRateMode = updated.refreshRateMode.wireName,
          trigger = if (discreteChanged) "preset_change" else "sensitivity",
        )
      )
    }
    viewModelScope.launch {
      prefs.saveCanvasSettings(updated)
    }
  }

  fun resetCanvasSettings() {
    updateCanvasSettings { CanvasSettings() }
  }

  fun updateEqualizer(transform: (EqualizerState) -> EqualizerState) {
    val updated = transform(equalizerState.value)
    MediaEngineHolder.applyEqualizerState(updated, persist = true)
  }

  fun selectEqPreset(presetName: String) {
    val current = equalizerState.value
    val bands = if (presetName == "Custom") {
      current.customBandsDb
    } else {
      EqualizerState.Presets[presetName] ?: EqualizerState.Presets["Flat"]!!
    }
    MediaEngineHolder.applyEqualizerState(
      current.copy(
        selectedPreset = presetName,
        bandsDb = bands,
      ),
      persist = true,
    )
  }

  fun updateEqBand(bandIndex: Int, db: Float) {
    if (bandIndex !in 0..9) return
    val current = equalizerState.value
    val updatedBands = current.bandsDb.toMutableList().also {
      it[bandIndex] = db.coerceIn(-12f, 12f)
    }
    MediaEngineHolder.applyEqualizerState(
      current.copy(
        selectedPreset = "Custom",
        hasCustomPreset = true,
        bandsDb = updatedBands,
        customBandsDb = updatedBands,
      ),
      persist = true,
    )
  }

  fun saveCurrentAsCustomPreset() {
    val current = equalizerState.value
    MediaEngineHolder.applyEqualizerState(
      current.copy(
        selectedPreset = "Custom",
        hasCustomPreset = true,
        customBandsDb = current.bandsDb,
      ),
      persist = true,
    )
  }

  fun resetEqualizer() {
    val reset = EqualizerState()
    MediaEngineHolder.applyEqualizerState(reset, persist = true)
  }

  private fun effectiveVersePreferencesMap(
    persisted: Map<String, VerseTrackPreferences>,
    pending: Map<String, PendingVerseOverride>,
  ): Map<String, VerseTrackPreferences> {
    if (pending.isEmpty()) return persisted
    val merged = persisted.toMutableMap()
    pending.forEach { (key, override) ->
      val base = merged[key] ?: VerseTrackPreferences()
      val effective = VerseTrackPreferences(
        syncOffsetMs = override.syncOffsetMs ?: base.syncOffsetMs,
        fontScaleLevel = override.fontScaleLevel ?: base.fontScaleLevel,
        updatedAtMs = base.updatedAtMs,
      ).normalized()
      if (effective.isDefault) {
        merged.remove(key)
      } else {
        merged[key] = effective
      }
    }
    return merged
  }

  fun versePreferencesForTrack(
    track: AudioTrack?,
    prefsMap: Map<String, VerseTrackPreferences>? = null,
  ): VerseTrackPreferences {
    val key = VerseTrackPreferences.resolveTrackKey(track) ?: return VerseTrackPreferences()
    val effectiveMap = prefsMap ?: effectiveVersePreferencesMap(
      persisted = persistedVersePrefs.value,
      pending = _pendingVersePrefs.value,
    )
    return effectiveMap[key] ?: VerseTrackPreferences()
  }

  fun updateVerseSyncOffset(track: AudioTrack?, syncOffsetMs: Long) {
    val trackKey = VerseTrackPreferences.resolveTrackKey(track) ?: return
    val clamped = syncOffsetMs.coerceIn(
      VerseTrackPreferences.MIN_SYNC_OFFSET_MS,
      VerseTrackPreferences.MAX_SYNC_OFFSET_MS,
    )
    if (versePreferencesForTrack(track).syncOffsetMs == clamped) return

    val gen = ++versePendingSeq
    _pendingVersePrefs.update { current ->
      val existing = current[trackKey] ?: PendingVerseOverride()
      current + (trackKey to existing.copy(syncOffsetMs = clamped, syncGen = gen))
    }
    if (lastLoadedLyricsTrackKey == trackKey || (track != null && _lyricsState.value.trackId == track.id)) {
      _lyricsState.value = _lyricsState.value.copy(syncOffsetMs = clamped)
    }
    SonvaEventBus.emit(
      SonvaDomainEvent.VerseActionRecorded(
        trackKey = trackKey,
        action = "sync_offset",
        fontScaleLevel = versePreferencesForTrack(track).fontScaleLevel,
        syncOffsetMs = clamped,
      )
    )
    viewModelScope.launch {
      withContext(NonCancellable) {
        try {
          prefs.saveVerseTrackPreferences(trackKey = trackKey, syncOffsetMs = clamped)
        } finally {
          _pendingVersePrefs.update { current ->
            val entry = current[trackKey] ?: return@update current
            if (entry.syncGen != gen) {
              current
            } else {
              val next = entry.copy(syncOffsetMs = null)
              if (next.syncOffsetMs == null && next.fontScaleLevel == null) {
                current - trackKey
              } else {
                current + (trackKey to next)
              }
            }
          }
        }
      }
    }
  }

  fun updateVerseFontScaleLevel(track: AudioTrack?, fontScaleLevel: Int) {
    val trackKey = VerseTrackPreferences.resolveTrackKey(track) ?: return
    val clamped = fontScaleLevel.coerceIn(
      VerseTrackPreferences.MIN_FONT_SCALE_LEVEL,
      VerseTrackPreferences.MAX_FONT_SCALE_LEVEL,
    )
    if (versePreferencesForTrack(track).fontScaleLevel == clamped) return

    val gen = ++versePendingSeq
    _pendingVersePrefs.update { current ->
      val existing = current[trackKey] ?: PendingVerseOverride()
      current + (trackKey to existing.copy(fontScaleLevel = clamped, fontGen = gen))
    }
    if (lastLoadedLyricsTrackKey == trackKey || (track != null && _lyricsState.value.trackId == track.id)) {
      _lyricsState.value = _lyricsState.value.copy(fontScaleLevel = clamped)
    }
    SonvaEventBus.emit(
      SonvaDomainEvent.VerseActionRecorded(
        trackKey = trackKey,
        action = "font_scale",
        fontScaleLevel = clamped,
        syncOffsetMs = versePreferencesForTrack(track).syncOffsetMs,
      )
    )
    viewModelScope.launch {
      withContext(NonCancellable) {
        try {
          prefs.saveVerseTrackPreferences(trackKey = trackKey, fontScaleLevel = clamped)
        } finally {
          _pendingVersePrefs.update { current ->
            val entry = current[trackKey] ?: return@update current
            if (entry.fontGen != gen) {
              current
            } else {
              val next = entry.copy(fontScaleLevel = null)
              if (next.syncOffsetMs == null && next.fontScaleLevel == null) {
                current - trackKey
              } else {
                current + (trackKey to next)
              }
            }
          }
        }
      }
    }
  }

  fun recordVerseAction(track: AudioTrack?, action: String) {
    val cleanAction = action.trim()
    if (cleanAction.isBlank()) return
    val prefsForTrack = versePreferencesForTrack(track)
    SonvaEventBus.emit(
      SonvaDomainEvent.VerseActionRecorded(
        trackKey = VerseTrackPreferences.resolveTrackKey(track).orEmpty(),
        action = cleanAction,
        fontScaleLevel = prefsForTrack.fontScaleLevel,
        syncOffsetMs = prefsForTrack.syncOffsetMs,
      )
    )
  }

  fun loadLyricsForTrack(track: AudioTrack, allowOnline: Boolean) {
    val trackKey = VerseTrackPreferences.resolveTrackKey(track)
    lastLoadedLyricsTrackId = track.id
    lastLoadedLyricsTrackKey = trackKey
    lyricsLoadJob?.cancel()
    val initialPrefs = versePreferencesForTrack(track)
    lyricsLoadJob = viewModelScope.launch {
      _lyricsState.value = _lyricsState.value.copy(
        trackId = track.id,
        isLoading = true,
        syncOffsetMs = initialPrefs.syncOffsetMs,
        fontScaleLevel = initialPrefs.fontScaleLevel,
      )
      val res = LyricsRepository.loadLyrics(ctx, track, prefs, allowOnlineFallback = allowOnline)
      if (lastLoadedLyricsTrackKey != trackKey) return@launch
      val currentPrefs = versePreferencesForTrack(track)
      _lyricsState.value = LyricsUiState(
        trackId = track.id,
        lines = res.lines,
        sourceType = res.source,
        isLoading = false,
        syncOffsetMs = currentPrefs.syncOffsetMs,
        fontScaleLevel = currentPrefs.fontScaleLevel,
      )
    }
  }

  fun saveCustomLyrics(track: AudioTrack, rawText: String) {
    val parsed = LyricsParser.parseSmart(rawText).filter { it.text.isNotBlank() }
    val trackPrefs = versePreferencesForTrack(track)
    viewModelScope.launch {
      if (parsed.isEmpty()) {
        prefs.clearCustomLyrics(track.id)
        loadLyricsForTrack(track, allowOnline = false)
      } else {
        prefs.saveCustomLyrics(track.id, parsed)
        _lyricsState.value = LyricsUiState(
          trackId = track.id,
          lines = parsed,
          sourceType = LyricsSourceType.CUSTOM,
          isLoading = false,
          syncOffsetMs = trackPrefs.syncOffsetMs,
          fontScaleLevel = trackPrefs.fontScaleLevel,
        )
      }
    }
  }

  fun clearCustomLyrics(track: AudioTrack) {
    viewModelScope.launch {
      prefs.clearCustomLyrics(track.id)
      loadLyricsForTrack(track, allowOnline = false)
    }
  }

  fun openVideo(
    video: VideoItem,
    queue: List<VideoItem> = emptyList(),
    isHiddenVault: Boolean = false,
    forceRestart: Boolean = false,
  ) = VideoPlaybackEngine.openAndPlay(
    context = ctx,
    video = video,
    queue = queue,
    isHiddenVault = isHiddenVault,
    forceRestart = forceRestart,
  )
  fun toggleVideoPlayPause() = VideoPlaybackEngine.togglePlayPause()
  fun nextVideo() = VideoPlaybackEngine.playNextVideo()
  fun previousVideo() = VideoPlaybackEngine.playPreviousVideo()
  fun playVideoAt(index: Int) = VideoPlaybackEngine.playQueueIndex(index)
  fun seekVideoTo(posMs: Long) = VideoPlaybackEngine.seekTo(posMs)
  fun seekVideoBy(deltaMs: Long) = VideoPlaybackEngine.seekBy(deltaMs)
  fun setVideoSpeed(speed: Float) = VideoPlaybackEngine.setSpeed(speed)
  fun beginVideoTempBoost() = VideoPlaybackEngine.beginTemporarySpeedBoost(2.0f)
  fun endVideoTempBoost() = VideoPlaybackEngine.endTemporarySpeedBoost()
  fun toggleVideoRepeat() = VideoPlaybackEngine.toggleRepeatOne()
  fun toggleVideoAutoPlayNext() = VideoPlaybackEngine.toggleAutoPlayNext()
  fun setVideoBackgroundPlay(enabled: Boolean, allowService: Boolean = true) =
    VideoPlaybackEngine.setBackgroundPlayEnabled(enabled, allowService)
  fun setVideoAudioBoost(extraPercent: Int) = VideoPlaybackEngine.setAudioBoostPercent(extraPercent)
  fun selectVideoAudioTrack(groupIndex: Int, trackIndex: Int) =
    VideoPlaybackEngine.selectAudioTrack(groupIndex, trackIndex)
  fun selectVideoSubtitleTrack(groupIndex: Int, trackIndex: Int) =
    VideoPlaybackEngine.selectSubtitleTrack(groupIndex, trackIndex)
  fun disableVideoSubtitles() = VideoPlaybackEngine.disableSubtitles()
  fun addExternalVideoSubtitle(uri: android.net.Uri) =
    VideoPlaybackEngine.addExternalSubtitle(ctx, uri)
  fun setVideoAbPointA() = VideoPlaybackEngine.setAbLoopPointA()
  fun setVideoAbPointB() = VideoPlaybackEngine.setAbLoopPointB()
  fun clearVideoAbLoop() = VideoPlaybackEngine.clearAbLoop()
  fun startVideoSleepTimer(minutes: Int) = VideoPlaybackEngine.startSleepTimer(minutes)
  fun cancelVideoSleepTimer() = VideoPlaybackEngine.cancelSleepTimer()
  fun stopVideoSession() = VideoPlaybackEngine.stopAndReleaseSession(ctx)
}
