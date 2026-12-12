package com.example.ui.viewmodel

import android.app.Application
import android.net.Uri
import androidx.annotation.VisibleForTesting
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.lyrics.LyricsRepository
import com.example.data.media.AudioScanResult
import com.example.data.media.MediaStoreRepository
import com.example.data.model.AmbiguousVideoMatch
import com.example.data.model.AppLanguage
import com.example.data.model.AudioTrack
import com.example.data.model.BackgroundSettings
import com.example.data.model.CacheStorageStats
import com.example.data.model.HiddenVaultLockState
import com.example.data.model.LibraryPreparationState
import com.example.data.model.NotificationSettings
import com.example.data.model.PlaybackBehaviorSettings
import com.example.data.model.PlaylistSummary
import com.example.data.model.SonvaThemeMode
import com.example.data.model.TrackSortOrder
import com.example.data.model.VideoAccessState
import com.example.data.model.VideoItem
import com.example.data.model.VideoSortField
import com.example.data.model.VideoSortSpec
import com.example.data.model.VideoViewMode
import com.example.data.preferences.StartupDecision
import com.example.data.preferences.UserPreferencesRepository
import com.example.playback.MediaEngineHolder
import com.example.playback.NewAudioMonitorScheduler
import com.example.playback.NewAudioNotificationHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

private data class TrackDisplayRequest(
  val tracks: List<AudioTrack>,
  val query: String,
  val sort: TrackSortOrder,
  val savedOrder: List<String>,
  val optimisticOrder: List<String>?,
)

@OptIn(FlowPreview::class)
class SonvaLibraryViewModel(application: Application) : AndroidViewModel(application) {

  private val ctx = application.applicationContext
  val prefs = UserPreferencesRepository.getInstance(ctx)

  val videoController = VideoLibraryController(
    context = ctx,
    prefs = prefs,
    scope = viewModelScope,
    computeDispatcher = Dispatchers.Default,
  )

  private val _rawAudioTracks = MutableStateFlow<List<AudioTrack>>(emptyList())

  private val audioScanSeq = AtomicLong(0L)
  private var activeAudioScanJob: Job? = null
  private var activeAllMediaScanJob: Job? = null
  private var activeLyricsScanJob: Job? = null

  @VisibleForTesting
  internal var audioScanOverrideForTesting: (suspend () -> List<AudioTrack>)? = null

  val minAudioDurationSec: StateFlow<Int> = prefs.minAudioDurationSecFlow
    .stateIn(viewModelScope, SharingStarted.Eagerly, 0)

  val profileAvatarPath: StateFlow<String?> = prefs.profileAvatarPathFlow
    .stateIn(viewModelScope, SharingStarted.Eagerly, null)

  val playbackBehaviorLoaded: StateFlow<PlaybackBehaviorSettings?> = prefs.playbackBehaviorFlow
    .map<PlaybackBehaviorSettings, PlaybackBehaviorSettings?> { it }
    .stateIn(viewModelScope, SharingStarted.Eagerly, null)

  val playbackBehavior: StateFlow<PlaybackBehaviorSettings> = playbackBehaviorLoaded
    .map { it ?: PlaybackBehaviorSettings() }
    .stateIn(viewModelScope, SharingStarted.Eagerly, PlaybackBehaviorSettings())

  private val _cacheStats = MutableStateFlow(CacheStorageStats())
  val cacheStats: StateFlow<CacheStorageStats> = _cacheStats.asStateFlow()

  val audioTracks: StateFlow<List<AudioTrack>> = combine(
    _rawAudioTracks,
    minAudioDurationSec,
  ) { tracks, minSec ->
    if (minSec <= 0) tracks else tracks.filter { it.durationMs >= minSec * 1000L }
  }
    .flowOn(Dispatchers.Default)
    .distinctUntilChanged()
    .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

  private val _prepState = MutableStateFlow(LibraryPreparationState(isPreparing = true))
  val prepState: StateFlow<LibraryPreparationState> = _prepState.asStateFlow()

  private val _hasMediaPermissions = MutableStateFlow(
    MediaStoreRepository.hasAudioPermission(ctx)
  )
  val hasMediaPermissions: StateFlow<Boolean> = _hasMediaPermissions.asStateFlow()

  val videoAccessState: StateFlow<VideoAccessState> = videoController.videoAccessState

  private val _audioQuery = MutableStateFlow("")
  val audioQuery: StateFlow<String> = _audioQuery.asStateFlow()

  val videoQuery: StateFlow<String> = videoController.videoQuery

  private val _sortOrder = MutableStateFlow(TrackSortOrder.DEFAULT)
  val sortOrder: StateFlow<TrackSortOrder> = _sortOrder.asStateFlow()

  private val _startupDecision = MutableStateFlow<StartupDecision?>(null)
  val startupDecision: StateFlow<StartupDecision?> = _startupDecision.asStateFlow()

  val welcomeShown = prefs.welcomeShownFlow
    .stateIn(viewModelScope, SharingStarted.Eagerly, false)

  val userName = prefs.userNameFlow
    .stateIn(viewModelScope, SharingStarted.Eagerly, "")

  val language = prefs.languageFlow
    .stateIn(viewModelScope, SharingStarted.Eagerly, AppLanguage.AR)

  val themeMode = prefs.themeModeFlow
    .stateIn(viewModelScope, SharingStarted.Eagerly, SonvaThemeMode.DARK)

  val backgroundSettings = prefs.backgroundSettingsFlow
    .stateIn(viewModelScope, SharingStarted.Eagerly, BackgroundSettings())

  val notificationSettings = prefs.notificationSettingsFlow
    .stateIn(viewModelScope, SharingStarted.Eagerly, NotificationSettings())

  val favoriteIds = prefs.favoriteIdsFlow
    .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

  val lyricsAvailableTrackIds: StateFlow<Set<String>> = prefs.lyricsAvailableTrackIdsFlow
    .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

  val playCounts = prefs.playCountsFlow
    .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

  val lastPlayedAt = prefs.lastPlayedAtFlow
    .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

  val customPlaylistsMap = prefs.customPlaylistsMapFlow
    .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

  val reorderHintShown: StateFlow<Boolean> = prefs.reorderHintShownFlow
    .stateIn(viewModelScope, SharingStarted.Eagerly, false)

  private val savedTracksOrder: StateFlow<List<String>> = prefs.allTracksCustomOrderFlow
    .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

  private val orderCoordinator = LibraryOrderCoordinator { orderedIds ->
    prefs.saveAllTracksOrder(orderedIds)
  }

  val filteredSortedTracks: StateFlow<List<AudioTrack>> = combine(
    audioTracks,
    _audioQuery,
    _sortOrder,
    savedTracksOrder,
    orderCoordinator.optimisticOrderIds,
  ) { tracks, query, sort, savedOrder, optimisticOrder ->
    orderCoordinator.onSavedOrderObserved(savedOrder)
    TrackDisplayRequest(
      tracks = tracks,
      query = query,
      sort = sort,
      savedOrder = savedOrder,
      optimisticOrder = optimisticOrder,
    )
  }
    .distinctUntilChanged { old, new ->
      if (old.tracks !== new.tracks) return@distinctUntilChanged false
      if (old.query != new.query || old.sort != new.sort) return@distinctUntilChanged false
      if (new.sort == TrackSortOrder.DEFAULT && new.query.isBlank()) {
        old.savedOrder == new.savedOrder && old.optimisticOrder == new.optimisticOrder
      } else {
        true
      }
    }
    .map { req ->
      orderCoordinator.computeDisplayedTracks(
        tracks = req.tracks,
        query = req.query,
        sortOrder = req.sort,
        savedOrder = req.savedOrder,
        optimisticOrder = req.optimisticOrder,
        filterAndSort = ::filterAndSortTracks,
      )
    }
    .flowOn(Dispatchers.Default)
    .distinctUntilChanged()
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

  val filteredVideos: StateFlow<List<VideoItem>> = videoController.displayedVideos
  val hiddenVideos: StateFlow<List<VideoItem>> = videoController.hiddenVideos
  val hiddenVideoQuery: StateFlow<String> = videoController.hiddenQuery
  val hiddenVideoViewMode: StateFlow<VideoViewMode> = videoController.hiddenViewMode
  val hiddenVideoSortSpec: StateFlow<VideoSortSpec> = videoController.hiddenSortSpec
  val hiddenVideoReorderHintShown: StateFlow<Boolean> = videoController.hiddenReorderHintShown
  val ambiguousVideoMatches: StateFlow<List<AmbiguousVideoMatch>> = videoController.ambiguousMatches
  val videoViewMode: StateFlow<VideoViewMode> = videoController.videoViewMode
  val videoSortSpec: StateFlow<VideoSortSpec> = videoController.videoSortSpec
  val videoReorderHintShown: StateFlow<Boolean> = videoController.videoReorderHintShown
  val videoSelectionMode: StateFlow<Boolean> = videoController.selectionMode
  val selectedVideoUris: StateFlow<Set<String>> = videoController.selectedVideoUris
  val hiddenSelectionMode: StateFlow<Boolean> = videoController.hiddenSelectionMode
  val selectedHiddenUris: StateFlow<Set<String>> = videoController.selectedHiddenUris
  val vaultLockState: StateFlow<HiddenVaultLockState> = videoController.vaultLockState

  val artistsGrouped: StateFlow<List<Pair<String, List<AudioTrack>>>> = audioTracks
    .map { list ->
      if (list.isEmpty()) return@map emptyList()
      list.groupBy { it.displayArtist }
        .toList()
        .sortedByDescending { it.second.size }
    }
    .flowOn(Dispatchers.Default)
    .distinctUntilChanged()
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

  val customPlaylists: StateFlow<List<PlaylistSummary>> = combine(
    _rawAudioTracks,
    customPlaylistsMap,
  ) { tracks, map ->
    if (map.isEmpty()) return@combine emptyList()
    val byId = HashMap<String, AudioTrack>(tracks.size * 2)
    for (i in tracks.indices) {
      val t = tracks[i]
      byId[t.id] = t
    }
    map.entries.map { (name, ids) ->
      PlaylistSummary(
        name = name,
        tracks = ids.mapNotNull { byId[it] },
        isSmart = false,
      )
    }
  }
    .flowOn(Dispatchers.Default)
    .distinctUntilChanged()
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

  val favoriteTracksState: StateFlow<List<AudioTrack>> = combine(
    _rawAudioTracks,
    favoriteIds,
  ) { tracks, favs ->
    computeFavoriteTracks(tracks, favs)
  }
    .flowOn(Dispatchers.Default)
    .distinctUntilChanged()
    .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

  val mostPlayedTracksState: StateFlow<List<AudioTrack>> = combine(
    _rawAudioTracks,
    playCounts,
  ) { tracks, counts ->
    computeMostPlayedTracks(tracks, counts)
  }
    .flowOn(Dispatchers.Default)
    .distinctUntilChanged()
    .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

  val recentlyPlayedTracksState: StateFlow<List<AudioTrack>> = combine(
    _rawAudioTracks,
    lastPlayedAt,
  ) { tracks, recent ->
    computeRecentlyPlayedTracks(tracks, recent)
  }
    .flowOn(Dispatchers.Default)
    .distinctUntilChanged()
    .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

  init {
    viewModelScope.launch {
      _startupDecision.value = prefs.resolveAndMarkStartupState()
      MediaEngineHolder.prepareForAppLaunch(ctx)
      val cachedAudio = MediaStoreRepository.loadCachedAudio(ctx)
      if (cachedAudio.isNotEmpty()) {
        _rawAudioTracks.value = cachedAudio
        triggerAvailableLyricsScan(cachedAudio)
      }
      videoController.loadCachedAndReconcile()
      refreshMediaPermissionStatus()
      if (_hasMediaPermissions.value || MediaStoreRepository.hasVideoPermission(ctx)) {
        scanAllMedia()
      } else {
        _prepState.value = LibraryPreparationState(
          isPreparing = false,
          audioCount = cachedAudio.size,
          videoCount = videoController.displayedVideos.value.size,
        )
      }
      refreshCacheStats()
    }

    viewModelScope.launch {
      MediaStoreRepository.observeAudioMediaChanges(ctx)
        .debounce(700L)
        .collect {
          if (MediaStoreRepository.hasAudioPermission(ctx)) {
            triggerAudioOnlyScan()
          }
        }
    }

    viewModelScope.launch {
      MediaStoreRepository.observeVideoMediaChanges(ctx)
        .debounce(700L)
        .collect {
          if (MediaStoreRepository.hasVideoPermission(ctx)) {
            videoController.syncVideos(markExistingNeedsVerification = true)
          }
        }
    }

    viewModelScope.launch {
      prefs.notificationSettingsFlow.collect { settings ->
        runCatching { NewAudioMonitorScheduler.syncSchedule(ctx, settings.enabled) }
      }
    }

    viewModelScope.launch {
      prefs.playbackBehaviorFlow.collect { behavior ->
        MediaEngineHolder.applyPlaybackBehavior(behavior)
      }
    }

    viewModelScope.launch {
      savedTracksOrder.collect { saved ->
        orderCoordinator.onSavedOrderObserved(saved)
      }
    }
  }

  fun refreshMediaPermissionStatus() {
    val granted = MediaStoreRepository.hasAudioPermission(ctx)
    _hasMediaPermissions.value = granted
    videoController.refreshVideoPermissionStatus()
  }

  private suspend fun executeAudioScan(forceFullScan: Boolean = false): AudioScanResult {
    val override = audioScanOverrideForTesting
    if (override != null) {
      val tracks = override.invoke()
      val changed = tracks != _rawAudioTracks.value
      return AudioScanResult(
        tracks = tracks,
        skippedByGeneration = false,
        tracksChanged = changed,
      )
    }
    return MediaStoreRepository.scanAudioWithResult(ctx, forceFullScan = forceFullScan)
  }

  @VisibleForTesting
  internal fun triggerAudioOnlyScan(forceFullScan: Boolean = false): Job {
    activeAudioScanJob?.cancel()
    activeAllMediaScanJob?.cancel()
    val scanToken = audioScanSeq.incrementAndGet()
    val job = viewModelScope.launch {
      try {
        if (audioScanOverrideForTesting == null && !MediaStoreRepository.hasAudioPermission(ctx)) {
          return@launch
        }
        val scanResult = executeAudioScan(forceFullScan = forceFullScan)
        if (audioScanSeq.get() != scanToken) return@launch
        val scannedAudio = scanResult.tracks
        val listChanged = scannedAudio != _rawAudioTracks.value
        if (listChanged) {
          _rawAudioTracks.value = scannedAudio
        }
        val prep = _prepState.value
        if (prep.isPreparing || prep.audioCount != scannedAudio.size) {
          _prepState.value = prep.copy(
            isPreparing = false,
            audioCount = scannedAudio.size,
          )
        }
        if (listChanged || scanResult.tracksChanged) {
          _cacheStats.value = prefs.computeCacheStats()
          if (audioScanSeq.get() != scanToken) return@launch
          NewAudioNotificationHelper.syncAndNotifyIfNeeded(ctx, scannedAudio)
          com.example.playback.events.SonvaEventBus.emit(
            com.example.playback.events.SonvaDomainEvent.MediaLibrarySynced(
              audioCount = scannedAudio.size,
              videoCount = videoController.displayedVideos.value.size,
            )
          )
        }
        triggerAvailableLyricsScan(scannedAudio)
      } catch (e: CancellationException) {
        throw e
      }
    }
    activeAudioScanJob = job
    return job
  }

  fun scanAllMedia() {
    activeAudioScanJob?.cancel()
    activeAllMediaScanJob?.cancel()
    val scanToken = audioScanSeq.incrementAndGet()
    activeAllMediaScanJob = viewModelScope.launch {
      try {
        val hasAudio = MediaStoreRepository.hasAudioPermission(ctx)
        val hasVideo = MediaStoreRepository.hasVideoPermission(ctx)
        _hasMediaPermissions.value = hasAudio
        videoController.refreshVideoPermissionStatus()
        if (!hasAudio && !hasVideo) {
          _prepState.value = _prepState.value.copy(isPreparing = false)
          return@launch
        }
        _prepState.value = _prepState.value.copy(isPreparing = true)
        val scanResult = if (hasAudio) executeAudioScan() else null
        if (audioScanSeq.get() != scanToken) return@launch
        val scannedAudio = scanResult?.tracks ?: _rawAudioTracks.value
        val audioChanged = hasAudio && scannedAudio != _rawAudioTracks.value
        if (hasAudio) {
          if (audioChanged) {
            _rawAudioTracks.value = scannedAudio
          }
          if (audioChanged || scanResult?.tracksChanged == true) {
            NewAudioNotificationHelper.syncAndNotifyIfNeeded(ctx, scannedAudio)
          }
        }
        if (hasVideo) {
          videoController.syncVideos()
        }
        if (audioScanSeq.get() != scanToken) return@launch
        val visibleVideos = videoController.displayedVideos.value.size
        _prepState.value = LibraryPreparationState(
          isPreparing = false,
          audioCount = scannedAudio.size,
          videoCount = visibleVideos + videoController.rawHiddenVideos.value.size,
        )
        _cacheStats.value = prefs.computeCacheStats()
        com.example.playback.events.SonvaEventBus.emit(
          com.example.playback.events.SonvaDomainEvent.MediaLibrarySynced(
            audioCount = scannedAudio.size,
            videoCount = visibleVideos,
          )
        )
        if (hasAudio) {
          triggerAvailableLyricsScan(scannedAudio)
        }
      } catch (e: CancellationException) {
        throw e
      }
    }
  }

  @VisibleForTesting
  internal fun triggerAvailableLyricsScan(tracks: List<AudioTrack>): Job? {
    activeLyricsScanJob?.cancel()
    if (tracks.isEmpty()) return null
    val job = viewModelScope.launch(Dispatchers.IO) {
      runCatching {
        LyricsRepository.scanAvailableLocalLyrics(ctx, tracks, prefs)
      }
    }
    activeLyricsScanJob = job
    return job
  }

  fun syncVideos(forceFullReconcile: Boolean = false) {
    viewModelScope.launch {
      videoController.syncVideos(forceFullReconcile = forceFullReconcile)
    }
  }

  fun setAudioQuery(query: String) {
    _audioQuery.value = query
    if (query.isNotBlank()) {
      orderCoordinator.cancelOptimisticOrder()
    }
  }

  fun setVideoQuery(query: String) {
    videoController.setVideoQuery(query)
  }

  fun cycleVideoViewMode() = videoController.cycleViewMode()

  fun setVideoViewMode(mode: VideoViewMode) = videoController.setViewMode(mode)

  fun selectVideoSortField(field: VideoSortField) = videoController.selectSortField(field)

  fun toggleVideoSortDirection() = videoController.toggleSortDirection()

  fun markVideoReorderHintShown() = videoController.markVideoReorderHintShown()

  fun moveVideoOptimistically(fromIndex: Int, toIndex: Int): List<String>? =
    videoController.moveVideoOptimistically(fromIndex, toIndex)

  fun cancelVideoReorder() = videoController.cancelVideoReorder()

  suspend fun commitVideoManualOrder(finalOrderedKeys: List<String>): VideoOrderCommitResult =
    videoController.commitVideoManualOrder(finalOrderedKeys)

  fun enterVideoSelectionMode() = videoController.enterSelectionMode()

  fun exitVideoSelectionMode() = videoController.exitSelectionMode()

  fun toggleVideoSelection(uri: String) = videoController.toggleVideoSelection(uri)

  fun selectAllVisibleVideos() = videoController.selectAllVisibleVideos()

  fun hideSelectedVideos() {
    val selected = videoController.selectedVideoUris.value
    if (selected.isEmpty()) return
    viewModelScope.launch { videoController.hideVideos(selected) }
  }

  fun excludeSelectedVideosFromApp() {
    val selected = videoController.selectedVideoUris.value
    if (selected.isEmpty()) return
    viewModelScope.launch { videoController.excludeVideosFromApp(selected) }
  }

  fun setHiddenVideoQuery(query: String) = videoController.setHiddenQuery(query)

  fun cycleHiddenVideoViewMode() = videoController.cycleHiddenViewMode()

  fun setHiddenVideoViewMode(mode: VideoViewMode) = videoController.setHiddenViewMode(mode)

  fun selectHiddenVideoSortField(field: VideoSortField) = videoController.selectHiddenSortField(field)

  fun markHiddenVideoReorderHintShown() = videoController.markHiddenReorderHintShown()

  fun moveHiddenVideoOptimistically(fromIndex: Int, toIndex: Int): List<String>? =
    videoController.moveHiddenVideoOptimistically(fromIndex, toIndex)

  fun cancelHiddenVideoReorder() = videoController.cancelHiddenVideoReorder()

  suspend fun commitHiddenVideoManualOrder(finalOrderedKeys: List<String>): VideoOrderCommitResult =
    videoController.commitHiddenVideoManualOrder(finalOrderedKeys)

  fun selectAllHiddenVideos() = videoController.selectAllHiddenVideos()

  fun resolveAmbiguousVideoMatch(recordId: String, chosenCandidateUri: String) {
    viewModelScope.launch {
      videoController.resolveAmbiguousMatch(recordId, chosenCandidateUri)
    }
  }

  fun setSortOrder(order: TrackSortOrder) {
    _sortOrder.value = order
    if (order != TrackSortOrder.DEFAULT) {
      orderCoordinator.cancelOptimisticOrder()
    }
  }

  fun updateOptimisticOrder(orderedIds: List<String>): Boolean =
    orderCoordinator.updateOptimisticOrder(
      orderedIds = orderedIds,
      tracks = audioTracks.value,
      sortOrder = _sortOrder.value,
      query = _audioQuery.value,
    )

  fun moveTrackOptimistically(fromIndex: Int, toIndex: Int): List<String>? =
    orderCoordinator.moveOptimistically(
      fromIndex = fromIndex,
      toIndex = toIndex,
      currentDisplayedTracks = filteredSortedTracks.value,
      allTracks = audioTracks.value,
      sortOrder = _sortOrder.value,
      query = _audioQuery.value,
    )

  fun cancelOptimisticReorder() {
    orderCoordinator.cancelOptimisticOrder()
  }

  suspend fun commitCustomOrder(finalOrderedIds: List<String>): CustomOrderCommitResult =
    orderCoordinator.commitCustomOrder(
      finalOrderedIds = finalOrderedIds,
      tracksProvider = { audioTracks.value },
      sortOrderProvider = { _sortOrder.value },
      queryProvider = { _audioQuery.value },
      savedOrderProvider = { savedTracksOrder.value },
    )

  fun moveTrackInDefaultOrder(fromIndex: Int, toIndex: Int) {
    val updatedIds = moveTrackOptimistically(fromIndex, toIndex) ?: return
    viewModelScope.launch {
      commitCustomOrder(updatedIds)
    }
  }

  fun markReorderHintShown() {
    viewModelScope.launch {
      prefs.markReorderHintShown()
    }
  }

  fun refreshCacheStats() {
    viewModelScope.launch {
      _cacheStats.value = prefs.computeCacheStats()
    }
  }

  fun clearAppCache(onCompleted: () -> Unit = {}) {
    viewModelScope.launch {
      _cacheStats.value = prefs.clearAppCache()
      MediaStoreRepository.resetRuntimeCachesForTesting(ctx)
      onCompleted()
    }
  }

  fun setMinAudioDurationSec(seconds: Int) {
    viewModelScope.launch {
      prefs.setMinAudioDurationSec(seconds)
    }
  }

  fun saveProfileAvatar(uri: Uri?) {
    viewModelScope.launch {
      prefs.saveProfileAvatar(uri)
    }
  }

  fun removeProfileAvatar() {
    viewModelScope.launch {
      prefs.removeProfileAvatar()
    }
  }

  fun savePlaybackBehavior(settings: PlaybackBehaviorSettings) {
    MediaEngineHolder.applyPlaybackBehavior(settings)
    viewModelScope.launch {
      prefs.savePlaybackBehavior(settings)
    }
  }

  suspend fun exportFullAppBackupJson(): String = prefs.exportFullAppBackupJson()

  suspend fun importFullAppBackupJson(rawJson: String): Boolean = prefs.importFullAppBackupJson(rawJson)

  fun findTrackById(trackId: String): AudioTrack? {
    return _rawAudioTracks.value.firstOrNull { it.id == trackId }
      ?: MediaEngineHolder.playbackState.value.queue.firstOrNull { it.id == trackId }
  }

  fun findVideoById(videoId: String): VideoItem? = videoController.findVideoByIdOrUri(videoId)

  override fun onCleared() {
    super.onCleared()
    activeAudioScanJob?.cancel()
    activeAllMediaScanJob?.cancel()
    activeLyricsScanJob?.cancel()
    videoController.clearAllTasks()
  }

  fun favoriteTracks(): List<AudioTrack> =
    computeFavoriteTracks(_rawAudioTracks.value, favoriteIds.value)

  fun mostPlayedTracks(): List<AudioTrack> =
    computeMostPlayedTracks(_rawAudioTracks.value, playCounts.value)

  fun recentlyPlayedTracks(): List<AudioTrack> =
    computeRecentlyPlayedTracks(_rawAudioTracks.value, lastPlayedAt.value)

  fun createPlaylist(name: String) {
    val clean = name.trim()
    if (clean.isNotBlank()) {
      com.example.playback.events.SonvaEventBus.emit(
        com.example.playback.events.SonvaDomainEvent.PlaylistInteraction(
          playlistName = clean,
          isSmart = false,
          action = "create",
          trackCount = 0,
        )
      )
    }
    viewModelScope.launch { prefs.createPlaylist(name) }
  }

  fun createPlaylistWithTrack(name: String, trackId: String) {
    val clean = name.trim()
    if (clean.isNotBlank()) {
      com.example.playback.events.SonvaEventBus.emit(
        com.example.playback.events.SonvaDomainEvent.PlaylistInteraction(
          playlistName = clean,
          isSmart = false,
          action = if (trackId.isNotBlank()) "add" else "create",
          trackCount = if (trackId.isNotBlank()) 1 else 0,
        )
      )
    }
    viewModelScope.launch {
      if (trackId.isNotBlank()) {
        prefs.addTracksToPlaylist(name, listOf(trackId))
      } else {
        prefs.createPlaylist(name)
      }
    }
  }

  fun renamePlaylist(oldName: String, newName: String) {
    viewModelScope.launch { prefs.renamePlaylist(oldName, newName) }
  }

  fun deletePlaylist(name: String) {
    viewModelScope.launch { prefs.deletePlaylist(name) }
  }

  fun addTrackToPlaylist(playlistName: String, trackId: String) {
    val clean = playlistName.trim()
    if (clean.isNotBlank() && trackId.isNotBlank()) {
      com.example.playback.events.SonvaEventBus.emit(
        com.example.playback.events.SonvaDomainEvent.PlaylistInteraction(
          playlistName = clean,
          isSmart = false,
          action = "add",
          trackCount = 1,
        )
      )
    }
    viewModelScope.launch { prefs.addTracksToPlaylist(playlistName, listOf(trackId)) }
  }

  fun addTracksToPlaylist(playlistName: String, trackIds: List<String>) {
    val clean = playlistName.trim()
    if (clean.isNotBlank() && trackIds.isNotEmpty()) {
      com.example.playback.events.SonvaEventBus.emit(
        com.example.playback.events.SonvaDomainEvent.PlaylistInteraction(
          playlistName = clean,
          isSmart = false,
          action = "add",
          trackCount = trackIds.size,
        )
      )
    }
    viewModelScope.launch { prefs.addTracksToPlaylist(playlistName, trackIds) }
  }

  fun removeTrackFromPlaylist(playlistName: String, trackId: String) {
    viewModelScope.launch { prefs.removeTrackFromPlaylist(playlistName, trackId) }
  }

  companion object {
    internal fun computeFavoriteTracks(
      tracks: List<AudioTrack>,
      favs: Set<String>,
    ): List<AudioTrack> {
      if (favs.isEmpty() || tracks.isEmpty()) return emptyList()
      return tracks.filter { favs.contains(it.id) }
    }

    internal fun computeMostPlayedTracks(
      tracks: List<AudioTrack>,
      counts: Map<String, Int>,
    ): List<AudioTrack> {
      if (counts.isEmpty() || tracks.isEmpty()) return emptyList()
      val filtered = ArrayList<AudioTrack>()
      for (i in tracks.indices) {
        val t = tracks[i]
        if ((counts[t.id] ?: 0) > 0) filtered.add(t)
      }
      if (filtered.size <= 1) return filtered
      val scoreArr = IntArray(filtered.size) { idx -> counts[filtered[idx].id] ?: 0 }
      val indices = Array(filtered.size) { it }
      java.util.Arrays.sort(indices) { a, b -> scoreArr[b].compareTo(scoreArr[a]) }
      return ArrayList<AudioTrack>(filtered.size).apply {
        for (idx in indices) add(filtered[idx])
      }
    }

    internal fun computeRecentlyPlayedTracks(
      tracks: List<AudioTrack>,
      recent: Map<String, Long>,
    ): List<AudioTrack> {
      if (recent.isEmpty() || tracks.isEmpty()) return emptyList()
      val filtered = ArrayList<AudioTrack>()
      for (i in tracks.indices) {
        val t = tracks[i]
        if ((recent[t.id] ?: 0L) > 0L) filtered.add(t)
      }
      if (filtered.size <= 1) return filtered
      val timeArr = LongArray(filtered.size) { idx -> recent[filtered[idx].id] ?: 0L }
      val indices = Array(filtered.size) { it }
      java.util.Arrays.sort(indices) { a, b -> timeArr[b].compareTo(timeArr[a]) }
      return ArrayList<AudioTrack>(filtered.size).apply {
        for (idx in indices) add(filtered[idx])
      }
    }

    fun filterAndSortTracks(
      tracks: List<AudioTrack>,
      query: String,
      sort: TrackSortOrder,
      savedOrder: List<String>,
    ): List<AudioTrack> {
      val cleanQuery = query.trim()
      val filtered = if (cleanQuery.isEmpty()) {
        tracks
      } else {
        tracks.filter {
          it.displayTitle.contains(cleanQuery, ignoreCase = true) ||
            it.displayArtist.contains(cleanQuery, ignoreCase = true) ||
            it.album.contains(cleanQuery, ignoreCase = true)
        }
      }
      val n = filtered.size
      if (n <= 1) return filtered

      return when (sort) {
        TrackSortOrder.TITLE -> {
          val keys = Array(n) { i -> filtered[i].displayTitle.lowercase() }
          val indices = Array(n) { it }
          java.util.Arrays.sort(indices) { a, b -> keys[a].compareTo(keys[b]) }
          ArrayList<AudioTrack>(n).apply {
            for (idx in indices) add(filtered[idx])
          }
        }
        TrackSortOrder.ARTIST -> {
          val keys = Array(n) { i -> filtered[i].displayArtist.lowercase() }
          val indices = Array(n) { it }
          java.util.Arrays.sort(indices) { a, b -> keys[a].compareTo(keys[b]) }
          ArrayList<AudioTrack>(n).apply {
            for (idx in indices) add(filtered[idx])
          }
        }
        TrackSortOrder.DEFAULT -> {
          if (savedOrder.isEmpty()) return filtered
          val rank = HashMap<String, Int>(savedOrder.size * 2)
          for (idx in savedOrder.indices) {
            rank.putIfAbsent(savedOrder[idx], idx)
          }
          val ranks = IntArray(n)
          var alreadyStrictlyOrdered = true
          var prevRank = -1
          for (i in 0 until n) {
            val r = rank[filtered[i].id] ?: Int.MAX_VALUE
            ranks[i] = r
            if (r == Int.MAX_VALUE || r <= prevRank) {
              alreadyStrictlyOrdered = false
            }
            prevRank = r
          }
          if (alreadyStrictlyOrdered) return filtered
          val indices = Array(n) { it }
          java.util.Arrays.sort(indices) { a, b -> ranks[a].compareTo(ranks[b]) }
          ArrayList<AudioTrack>(n).apply {
            for (idx in indices) add(filtered[idx])
          }
        }
      }
    }
  }
}
