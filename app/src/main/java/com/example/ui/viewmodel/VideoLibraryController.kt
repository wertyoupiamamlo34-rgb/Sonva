package com.example.ui.viewmodel

import android.content.Context
import android.os.Build
import androidx.biometric.BiometricManager
import com.example.data.media.HashPriority
import com.example.data.media.MediaStoreRepository
import com.example.data.media.VideoHashPipeline
import com.example.data.media.VideoIdentityEngine
import com.example.data.media.VideoSyncScanResult
import com.example.data.model.AmbiguousVideoMatch
import com.example.data.model.HiddenVaultLockState
import com.example.data.model.SortDirection
import com.example.data.model.VideoAccessState
import com.example.data.model.VideoIdentityRecord
import com.example.data.model.VideoItem
import com.example.data.model.VideoSortField
import com.example.data.model.VideoSortSpec
import com.example.data.model.VideoViewMode
import com.example.data.preferences.UserPreferencesRepository
import com.example.security.AndroidKeystoreSealer
import com.example.security.HiddenVaultCrypto
import com.example.security.KeystoreSealer
import com.example.security.PinHashRecord
import com.example.security.UnsealResult
import com.example.security.VaultLockoutRecord
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

private data class VideoDisplayRequest(
  val videos: List<VideoItem>,
  val query: String,
  val sortSpec: VideoSortSpec,
  val savedOrder: List<String>,
  val optimisticOrder: List<String>?,
)

sealed interface PinVerifyResult {
  data object Success : PinVerifyResult
  data class Invalid(val failedAttempts: Int, val lockoutSec: Long) : PinVerifyResult
  data class LockedOut(val remainingSec: Long) : PinVerifyResult
  data object KeystoreCorrupted : PinVerifyResult
  data object InvalidFormat : PinVerifyResult
}

sealed interface PinChangeResult {
  data object Success : PinChangeResult
  data class CurrentPinInvalid(val lockoutSec: Long) : PinChangeResult
  data class LockedOut(val remainingSec: Long) : PinChangeResult
  data object InvalidNewPinFormat : PinChangeResult
  data object KeystoreError : PinChangeResult
}

/**
 * Isolated controller for Videos Tab, Video Identity/Sync/Hashing, Multi-Select,
 * "Remove from App Only", and Hidden Vault Lock/Crypto/Auth.
 * Completely independent from Music tab state and `LibraryOrderCoordinator`.
 */
class VideoLibraryController(
  private val context: Context,
  private val prefs: UserPreferencesRepository,
  private val scope: CoroutineScope,
  private val sealer: KeystoreSealer = defaultSealerForTesting ?: AndroidKeystoreSealer(),
  private val elapsedMsProvider: () -> Long = { HiddenVaultCrypto.currentElapsedMs() },
  private val bootCountProvider: () -> Int = { HiddenVaultCrypto.currentBootCount(context) },
  private val biometricAvailableProvider: () -> Boolean = { checkBiometricAvailable(context) },
  private val hashCalculator: suspend (String) -> String? = { uri ->
    VideoIdentityEngine.computeContentSha256(context.contentResolver, uri)
  },
  private val uriAccessibilityChecker: (VideoIdentityRecord) -> Boolean = { rec ->
    MediaStoreRepository.canReadVideoUri(context, rec.lastKnownUri)
  },
  private val computeDispatcher: CoroutineDispatcher? = null,
) {
  private val stateMutex = Mutex()
  private val videoSyncSeq = AtomicLong(0L)
  private var lockoutTickerJob: Job? = null

  @androidx.annotation.VisibleForTesting
  internal var videoSyncScanOverrideForTesting: (suspend (Boolean) -> VideoSyncScanResult)? = null

  @androidx.annotation.VisibleForTesting
  internal var onAfterReconcileBeforeCommitForTesting: (() -> Unit)? = null

  private val _videoAccessState = MutableStateFlow(MediaStoreRepository.getVideoAccessState(context))
  val videoAccessState: StateFlow<VideoAccessState> = _videoAccessState.asStateFlow()

  private val _scannedVideos = MutableStateFlow<List<VideoItem>>(emptyList())
  private val _visibleVideosRaw = MutableStateFlow<List<VideoItem>>(emptyList())
  private val _hiddenVideosRaw = MutableStateFlow<List<VideoItem>>(emptyList())
  val rawHiddenVideos: StateFlow<List<VideoItem>> = _hiddenVideosRaw.asStateFlow()

  private val _ambiguousMatches = MutableStateFlow<List<AmbiguousVideoMatch>>(emptyList())
  val ambiguousMatches: StateFlow<List<AmbiguousVideoMatch>> = _ambiguousMatches.asStateFlow()

  private val _videoQuery = MutableStateFlow("")
  val videoQuery: StateFlow<String> = _videoQuery.asStateFlow()

  private val _hiddenQuery = MutableStateFlow("")
  val hiddenQuery: StateFlow<String> = _hiddenQuery.asStateFlow()

  private val _selectionMode = MutableStateFlow(false)
  val selectionMode: StateFlow<Boolean> = _selectionMode.asStateFlow()

  private val _selectedVideoUris = MutableStateFlow<Set<String>>(emptySet())
  val selectedVideoUris: StateFlow<Set<String>> = _selectedVideoUris.asStateFlow()

  private val _hiddenSelectionMode = MutableStateFlow(false)
  val hiddenSelectionMode: StateFlow<Boolean> = _hiddenSelectionMode.asStateFlow()

  private val _selectedHiddenUris = MutableStateFlow<Set<String>>(emptySet())
  val selectedHiddenUris: StateFlow<Set<String>> = _selectedHiddenUris.asStateFlow()

  private val _videoViewMode = MutableStateFlow(VideoViewMode.LIST)
  val videoViewMode: StateFlow<VideoViewMode> = _videoViewMode.asStateFlow()

  private val _videoSortSpec = MutableStateFlow(VideoSortSpec())
  val videoSortSpec: StateFlow<VideoSortSpec> = _videoSortSpec.asStateFlow()

  val videoReorderHintShown: StateFlow<Boolean> = prefs.videoReorderHintShownFlow
    .stateIn(scope, SharingStarted.Eagerly, false)

  private val savedManualOrder: StateFlow<List<String>> = prefs.videoManualOrderFlow
    .stateIn(scope, SharingStarted.Eagerly, emptyList())

  val orderCoordinator = VideoOrderCoordinator { orderedKeys ->
    prefs.saveVideoManualOrder(orderedKeys)
  }

  val displayedVideos: StateFlow<List<VideoItem>> = combine(
    _visibleVideosRaw,
    _videoQuery,
    videoSortSpec,
    savedManualOrder,
    orderCoordinator.optimisticOrderKeys,
  ) { videos, query, sortSpec, savedOrder, optimisticOrder ->
    orderCoordinator.onSavedOrderObserved(savedOrder)
    VideoDisplayRequest(
      videos = videos,
      query = query,
      sortSpec = sortSpec,
      savedOrder = savedOrder,
      optimisticOrder = optimisticOrder,
    )
  }
    .distinctUntilChanged { old, new ->
      if (old.videos !== new.videos) return@distinctUntilChanged false
      if (old.query != new.query || old.sortSpec != new.sortSpec) return@distinctUntilChanged false
      if (new.sortSpec.field == VideoSortField.MANUAL_DEFAULT && new.query.isBlank()) {
        old.savedOrder == new.savedOrder && old.optimisticOrder == new.optimisticOrder
      } else {
        true
      }
    }
    .map { req ->
      orderCoordinator.computeDisplayedVideos(
        videos = req.videos,
        query = req.query,
        sortSpec = req.sortSpec,
        savedOrder = req.savedOrder,
        optimisticOrder = req.optimisticOrder,
      )
    }
    .let { flow -> if (computeDispatcher != null) flow.flowOn(computeDispatcher) else flow }
    .distinctUntilChanged()
    .stateIn(scope, SharingStarted.Eagerly, emptyList())

  // Independent Hidden Videos state & ordering coordinator
  private val _hiddenViewMode = MutableStateFlow(VideoViewMode.LIST)
  val hiddenViewMode: StateFlow<VideoViewMode> = _hiddenViewMode.asStateFlow()

  private val _hiddenSortSpec = MutableStateFlow(VideoSortSpec())
  val hiddenSortSpec: StateFlow<VideoSortSpec> = _hiddenSortSpec.asStateFlow()

  val hiddenReorderHintShown: StateFlow<Boolean> = prefs.hiddenVideoReorderHintShownFlow
    .stateIn(scope, SharingStarted.Eagerly, false)

  private val savedHiddenManualOrder: StateFlow<List<String>> = prefs.hiddenVideoManualOrderFlow
    .stateIn(scope, SharingStarted.Eagerly, emptyList())

  val hiddenOrderCoordinator = VideoOrderCoordinator { orderedKeys ->
    prefs.saveHiddenVideoManualOrder(orderedKeys)
  }

  val displayedHiddenVideos: StateFlow<List<VideoItem>> = combine(
    _hiddenVideosRaw,
    _hiddenQuery,
    hiddenSortSpec,
    savedHiddenManualOrder,
    hiddenOrderCoordinator.optimisticOrderKeys,
  ) { videos, query, sortSpec, savedOrder, optimisticOrder ->
    hiddenOrderCoordinator.onSavedOrderObserved(savedOrder)
    VideoDisplayRequest(
      videos = videos,
      query = query,
      sortSpec = sortSpec,
      savedOrder = savedOrder,
      optimisticOrder = optimisticOrder,
    )
  }
    .distinctUntilChanged { old, new ->
      if (old.videos !== new.videos) return@distinctUntilChanged false
      if (old.query != new.query || old.sortSpec != new.sortSpec) return@distinctUntilChanged false
      if (new.sortSpec.field == VideoSortField.MANUAL_DEFAULT && new.query.isBlank()) {
        old.savedOrder == new.savedOrder && old.optimisticOrder == new.optimisticOrder
      } else {
        true
      }
    }
    .map { req ->
      hiddenOrderCoordinator.computeDisplayedVideos(
        videos = req.videos,
        query = req.query,
        sortSpec = req.sortSpec,
        savedOrder = req.savedOrder,
        optimisticOrder = req.optimisticOrder,
      )
    }
    .let { flow -> if (computeDispatcher != null) flow.flowOn(computeDispatcher) else flow }
    .distinctUntilChanged()
    .stateIn(scope, SharingStarted.Eagerly, emptyList())

  val hiddenVideos: StateFlow<List<VideoItem>> = displayedHiddenVideos

  private val _vaultLockState = MutableStateFlow(HiddenVaultLockState())
  val vaultLockState: StateFlow<HiddenVaultLockState> = _vaultLockState.asStateFlow()

  @Volatile
  private var isAuthenticatingPrompt = false

  @Volatile
  private var isNavigatingToHiddenPlayer = false

  private val hashPipeline = VideoHashPipeline(
    hashCalculator = hashCalculator,
    onHashComputed = { uri, sha256 ->
      onBackgroundHashComputed(uri, sha256)
    },
    scope = scope,
  )

  private var lastConnectedVolumes: Set<String> = emptySet()
  private var lastFullReconciledVolumes: Set<String> = emptySet()

  init {
    scope.launch {
      prefs.videoViewModeFlow.collect { saved ->
        _videoViewMode.value = saved
      }
    }
    scope.launch {
      prefs.videoSortSpecFlow.collect { saved ->
        _videoSortSpec.value = saved
      }
    }
    scope.launch {
      savedManualOrder.collect { saved ->
        orderCoordinator.onSavedOrderObserved(saved)
      }
    }
    scope.launch {
      prefs.hiddenVideoViewModeFlow.collect { saved ->
        _hiddenViewMode.value = saved
      }
    }
    scope.launch {
      prefs.hiddenVideoSortSpecFlow.collect { saved ->
        _hiddenSortSpec.value = saved
      }
    }
    scope.launch {
      savedHiddenManualOrder.collect { saved ->
        hiddenOrderCoordinator.onSavedOrderObserved(saved)
      }
    }
    scope.launch {
      combine(
        prefs.hiddenVaultPinEnvelopeFlow,
        prefs.hiddenVaultBiometricEnabledFlow,
        prefs.hiddenVaultLockoutFlow,
      ) { envelope, bioEnabled, lockout ->
        Triple(envelope, bioEnabled, lockout)
      }.collect { (envelope, bioEnabled, lockout) ->
        refreshLockStateFromStorage(envelope, bioEnabled, lockout)
      }
    }
  }

  suspend fun loadCachedAndReconcile() {
    val seqAtStart = videoSyncSeq.get()
    val access = MediaStoreRepository.getVideoAccessState(context)
    if (videoSyncSeq.get() != seqAtStart) return
    val cached = MediaStoreRepository.loadCachedVideos(context)
    if (videoSyncSeq.get() != seqAtStart) return
    val records = prefs.getVideoIdentityRecordsSnapshot()
    if (videoSyncSeq.get() != seqAtStart) return
    if (records.isNotEmpty() || cached.isNotEmpty()) {
      applyReconciliation(
        existingRecords = records,
        scannedVideos = cached,
        connectedVolumes = emptySet(),
        fullReconciledVolumes = emptySet(),
        accessState = access,
        markNeedsVerification = false,
        expectedSyncToken = seqAtStart,
        onBeforeCommit = {
          _videoAccessState.value = access
          _scannedVideos.value = cached
        },
      )
    } else {
      _videoAccessState.value = access
    }
  }

  fun refreshVideoPermissionStatus() {
    val newAccess = MediaStoreRepository.getVideoAccessState(context)
    val previous = _videoAccessState.value
    _videoAccessState.value = newAccess
    if (previous != newAccess) {
      scope.launch {
        val records = prefs.getVideoIdentityRecordsSnapshot()
        applyReconciliation(
          existingRecords = records,
          scannedVideos = _scannedVideos.value,
          connectedVolumes = lastConnectedVolumes,
          fullReconciledVolumes = if (newAccess == VideoAccessState.FULL) lastFullReconciledVolumes else emptySet(),
          accessState = newAccess,
          markNeedsVerification = false,
        )
      }
    } else {
      // Re-evaluate hidden accessibility on resume in case system revoked a single selected URI
      scope.launch {
        val currentHidden = _hiddenVideosRaw.value
        if (currentHidden.isNotEmpty()) {
          val records = prefs.getVideoIdentityRecordsSnapshot()
          applyReconciliation(
            existingRecords = records,
            scannedVideos = _scannedVideos.value,
            connectedVolumes = lastConnectedVolumes,
            fullReconciledVolumes = lastFullReconciledVolumes,
            accessState = newAccess,
            markNeedsVerification = false,
          )
        }
      }
    }
  }

  suspend fun syncVideos(
    forceFullReconcile: Boolean = false,
    markExistingNeedsVerification: Boolean = false,
  ) {
    val syncToken = videoSyncSeq.incrementAndGet()
    val scanOverride = videoSyncScanOverrideForTesting
    if (scanOverride == null) {
      val access = MediaStoreRepository.getVideoAccessState(context)
      if (videoSyncSeq.get() != syncToken) return
      if (access == VideoAccessState.DENIED) {
        val records = prefs.getVideoIdentityRecordsSnapshot()
        if (videoSyncSeq.get() != syncToken) return
        applyReconciliation(
          existingRecords = records,
          scannedVideos = emptyList(),
          connectedVolumes = emptySet(),
          fullReconciledVolumes = emptySet(),
          accessState = access,
          markNeedsVerification = markExistingNeedsVerification,
          expectedSyncToken = syncToken,
          onBeforeCommit = {
            _videoAccessState.value = access
            if (_scannedVideos.value.isNotEmpty()) {
              _scannedVideos.value = emptyList()
            }
            lastConnectedVolumes = emptySet()
            lastFullReconciledVolumes = emptySet()
          },
        )
        return
      }
    }

    val savedVolStates = prefs.getVideoVolumeSyncStatesSnapshot()
    if (videoSyncSeq.get() != syncToken) return
    val scanResult: VideoSyncScanResult = if (scanOverride != null) {
      scanOverride(forceFullReconcile)
    } else {
      MediaStoreRepository.scanVideosWithSync(
        context = context,
        savedVolumeStates = savedVolStates,
        existingVideos = _scannedVideos.value,
        forceFullReconcile = forceFullReconcile,
      )
    }
    if (videoSyncSeq.get() != syncToken) return

    val existingRecords = prefs.getVideoIdentityRecordsSnapshot()
    if (videoSyncSeq.get() != syncToken) return
    val shouldMarkVerify = markExistingNeedsVerification || scanResult.versionChanged
    val committed = applyReconciliation(
      existingRecords = existingRecords,
      scannedVideos = scanResult.videos,
      connectedVolumes = scanResult.connectedVolumes,
      fullReconciledVolumes = scanResult.fullReconciledVolumes,
      accessState = scanResult.accessState,
      markNeedsVerification = shouldMarkVerify,
      expectedSyncToken = syncToken,
      onBeforeCommit = {
        _videoAccessState.value = scanResult.accessState
        if (_scannedVideos.value != scanResult.videos) {
          _scannedVideos.value = scanResult.videos
        }
        lastConnectedVolumes = scanResult.connectedVolumes
        lastFullReconciledVolumes = scanResult.fullReconciledVolumes
        if (scanResult.updatedVolumeStates != savedVolStates) {
          prefs.saveVideoVolumeSyncStates(scanResult.updatedVolumeStates)
        }
      },
    )

    if (!committed || videoSyncSeq.get() != syncToken) return
    // Queue background SHA-256 verification cleanly without blocking UI or manual drag-and-drop
    val updatedRecords = prefs.getVideoIdentityRecordsSnapshot()
    if (videoSyncSeq.get() != syncToken) return
    val toHash = updatedRecords
      .filter { rec ->
        rec.needsHashVerification || rec.contentSha256.isNullOrBlank()
      }
      .map { it.lastKnownUri }
      .distinct()
    if (toHash.isNotEmpty()) {
      hashPipeline.enqueue(toHash, HashPriority.NORMAL)
    }
  }

  suspend fun applyExternalScanForTesting(
    scannedVideos: List<VideoItem>,
    connectedVolumes: Set<String>,
    fullReconciledVolumes: Set<String>,
    accessState: VideoAccessState,
    markNeedsVerification: Boolean = false,
  ) {
    _videoAccessState.value = accessState
    _scannedVideos.value = scannedVideos
    lastConnectedVolumes = connectedVolumes
    lastFullReconciledVolumes = fullReconciledVolumes
    val records = prefs.getVideoIdentityRecordsSnapshot()
    applyReconciliation(
      existingRecords = records,
      scannedVideos = scannedVideos,
      connectedVolumes = connectedVolumes,
      fullReconciledVolumes = fullReconciledVolumes,
      accessState = accessState,
      markNeedsVerification = markNeedsVerification,
    )
  }

  private suspend fun applyReconciliation(
    existingRecords: List<VideoIdentityRecord>,
    scannedVideos: List<VideoItem>,
    connectedVolumes: Set<String>,
    fullReconciledVolumes: Set<String>,
    accessState: VideoAccessState,
    markNeedsVerification: Boolean,
    expectedSyncToken: Long? = null,
    onBeforeCommit: (suspend () -> Unit)? = null,
  ): Boolean {
    return stateMutex.withLock {
      if (expectedSyncToken != null && videoSyncSeq.get() != expectedSyncToken) {
        return@withLock false
      }
      val currentManual = savedManualOrder.value
      val currentHiddenManual = savedHiddenManualOrder.value
      val result = if (computeDispatcher != null) {
        withContext(computeDispatcher) {
          VideoIdentityEngine.reconcileLibrary(
            existingRecords = existingRecords,
            scannedVideos = scannedVideos,
            connectedVolumes = connectedVolumes,
            fullReconciledVolumes = fullReconciledVolumes,
            accessState = accessState,
            manualOrderKeys = currentManual,
            hiddenManualOrderKeys = currentHiddenManual,
            markExistingNeedsVerification = markNeedsVerification,
            uriAccessibilityChecker = uriAccessibilityChecker,
          )
        }
      } else {
        VideoIdentityEngine.reconcileLibrary(
          existingRecords = existingRecords,
          scannedVideos = scannedVideos,
          connectedVolumes = connectedVolumes,
          fullReconciledVolumes = fullReconciledVolumes,
          accessState = accessState,
          manualOrderKeys = currentManual,
          hiddenManualOrderKeys = currentHiddenManual,
          markExistingNeedsVerification = markNeedsVerification,
          uriAccessibilityChecker = uriAccessibilityChecker,
        )
      }
      onAfterReconcileBeforeCommitForTesting?.invoke()
      if (expectedSyncToken != null && videoSyncSeq.get() != expectedSyncToken) {
        return@withLock false
      }
      onBeforeCommit?.invoke()
      if (result.records != existingRecords) {
        prefs.saveVideoIdentityRecords(result.records)
      }
      if (result.manualOrderKeys != currentManual && result.manualOrderKeys.isNotEmpty()) {
        prefs.saveVideoManualOrder(result.manualOrderKeys)
      }
      if (result.hiddenManualOrderKeys != currentHiddenManual && result.hiddenManualOrderKeys.isNotEmpty()) {
        prefs.saveHiddenVideoManualOrder(result.hiddenManualOrderKeys)
      }
      if (_visibleVideosRaw.value != result.visibleVideos) {
        _visibleVideosRaw.value = result.visibleVideos
      }
      if (_hiddenVideosRaw.value != result.hiddenVideos) {
        _hiddenVideosRaw.value = result.hiddenVideos
      }
      if (_ambiguousMatches.value != result.ambiguousMatches) {
        _ambiguousMatches.value = result.ambiguousMatches
      }
      true
    }
  }

  private suspend fun onBackgroundHashComputed(uri: String, sha256: String) {
    var updatedAny = false
    stateMutex.withLock {
      val records = prefs.getVideoIdentityRecordsSnapshot()
      val scannedByUri = _scannedVideos.value.associateBy { it.uri }
      val nextScanned = _scannedVideos.value.map { item ->
        if (item.uri == uri) item.copy(contentSha256 = sha256) else item
      }
      if (nextScanned != _scannedVideos.value) {
        _scannedVideos.value = nextScanned
      }
      val updatedRecords = records.map { rec ->
        if (rec.lastKnownUri == uri) {
          updatedAny = true
          val live = scannedByUri[uri]
          rec.copy(
            contentSha256 = sha256,
            needsHashVerification = false,
            sizeBytes = live?.sizeBytes ?: rec.sizeBytes,
            dateModifiedSec = live?.dateModifiedSec ?: rec.dateModifiedSec,
            generationModified = live?.generationModified ?: rec.generationModified,
          )
        } else {
          rec
        }
      }
      if (updatedAny) {
        val result = VideoIdentityEngine.reconcileLibrary(
          existingRecords = updatedRecords,
          scannedVideos = _scannedVideos.value,
          connectedVolumes = lastConnectedVolumes,
          fullReconciledVolumes = lastFullReconciledVolumes,
          accessState = _videoAccessState.value,
          manualOrderKeys = savedManualOrder.value,
          hiddenManualOrderKeys = savedHiddenManualOrder.value,
          markExistingNeedsVerification = false,
          uriAccessibilityChecker = uriAccessibilityChecker,
        )
        prefs.saveVideoIdentityRecords(result.records)
        _visibleVideosRaw.value = result.visibleVideos
        _hiddenVideosRaw.value = result.hiddenVideos
        _ambiguousMatches.value = result.ambiguousMatches
      }
    }
  }

  fun cancelBackgroundHashing() {
    hashPipeline.cancelPendingBackground()
  }

  fun clearAllTasks() {
    lockoutTickerJob?.cancel()
    hashPipeline.cancelAll()
  }

  fun setVideoQuery(query: String) {
    _videoQuery.value = query
    if (query.isNotBlank()) {
      orderCoordinator.cancelOptimisticOrder()
    }
  }

  fun cycleViewMode() {
    val next = _videoViewMode.value.next()
    _videoViewMode.value = next
    scope.launch { prefs.saveVideoViewMode(next) }
  }

  fun setViewMode(mode: VideoViewMode) {
    _videoViewMode.value = mode
    scope.launch { prefs.saveVideoViewMode(mode) }
  }

  fun selectSortField(field: VideoSortField) {
    val current = _videoSortSpec.value
    val next = if (current.field == field) {
      if (field.supportsDirectionToggle) {
        current.copy(direction = current.direction.toggled())
      } else {
        current
      }
    } else {
      VideoSortSpec(field = field, direction = field.defaultDirection())
    }
    if (next.field != VideoSortField.MANUAL_DEFAULT) {
      orderCoordinator.cancelOptimisticOrder()
    }
    _videoSortSpec.value = next
    scope.launch { prefs.saveVideoSortSpec(next) }
  }

  fun toggleSortDirection() {
    val current = _videoSortSpec.value
    if (!current.field.supportsDirectionToggle) return
    val next = current.copy(direction = current.direction.toggled())
    _videoSortSpec.value = next
    scope.launch { prefs.saveVideoSortSpec(next) }
  }

  fun markVideoReorderHintShown() {
    scope.launch { prefs.markVideoReorderHintShown() }
  }

  fun moveVideoOptimistically(fromIndex: Int, toIndex: Int): List<String>? {
    val currentDisplayed = displayedVideos.value.ifEmpty {
      if (_visibleVideosRaw.value.isNotEmpty()) {
        orderCoordinator.computeDisplayedVideos(
          videos = _visibleVideosRaw.value,
          query = _videoQuery.value,
          sortSpec = videoSortSpec.value,
          savedOrder = savedManualOrder.value,
          optimisticOrder = orderCoordinator.optimisticOrderKeys.value,
        )
      } else {
        emptyList()
      }
    }
    return orderCoordinator.moveOptimistically(
      fromIndex = fromIndex,
      toIndex = toIndex,
      currentDisplayedVideos = currentDisplayed,
      allVisibleVideos = _visibleVideosRaw.value,
      sortSpec = videoSortSpec.value,
      query = _videoQuery.value,
      selectionMode = _selectionMode.value,
    )
  }

  fun cancelVideoReorder() {
    orderCoordinator.cancelOptimisticOrder()
  }

  suspend fun commitVideoManualOrder(finalOrderedKeys: List<String>): VideoOrderCommitResult =
    orderCoordinator.commitManualOrder(
      finalOrderedKeys = finalOrderedKeys,
      videosProvider = { _visibleVideosRaw.value },
      sortSpecProvider = { videoSortSpec.value },
      queryProvider = { _videoQuery.value },
      selectionModeProvider = { _selectionMode.value },
      savedOrderProvider = { savedManualOrder.value },
    )

  fun enterSelectionMode() {
    orderCoordinator.cancelOptimisticOrder()
    _selectionMode.value = true
  }

  fun exitSelectionMode() {
    _selectionMode.value = false
    _selectedVideoUris.value = emptySet()
  }

  fun toggleVideoSelection(uri: String) {
    if (!_selectionMode.value) return
    val next = _selectedVideoUris.value.toMutableSet()
    if (!next.add(uri)) next.remove(uri)
    _selectedVideoUris.value = next
  }

  fun selectAllVisibleVideos() {
    if (!_selectionMode.value) return
    _selectedVideoUris.value = displayedVideos.value.map { it.uri }.toSet()
  }

  fun clearVideoSelection() {
    _selectedVideoUris.value = emptySet()
  }

  fun setHiddenQuery(query: String) {
    _hiddenQuery.value = query
    if (query.isNotBlank()) {
      hiddenOrderCoordinator.cancelOptimisticOrder()
    }
  }

  fun cycleHiddenViewMode() {
    val next = _hiddenViewMode.value.next()
    _hiddenViewMode.value = next
    scope.launch { prefs.saveHiddenVideoViewMode(next) }
  }

  fun setHiddenViewMode(mode: VideoViewMode) {
    _hiddenViewMode.value = mode
    scope.launch { prefs.saveHiddenVideoViewMode(mode) }
  }

  fun selectHiddenSortField(field: VideoSortField) {
    val current = _hiddenSortSpec.value
    val next = if (current.field == field) {
      if (field.supportsDirectionToggle) {
        current.copy(direction = current.direction.toggled())
      } else {
        current
      }
    } else {
      VideoSortSpec(field = field, direction = field.defaultDirection())
    }
    if (next.field != VideoSortField.MANUAL_DEFAULT) {
      hiddenOrderCoordinator.cancelOptimisticOrder()
    }
    _hiddenSortSpec.value = next
    scope.launch { prefs.saveHiddenVideoSortSpec(next) }
  }

  fun markHiddenReorderHintShown() {
    scope.launch { prefs.markHiddenVideoReorderHintShown() }
  }

  fun moveHiddenVideoOptimistically(fromIndex: Int, toIndex: Int): List<String>? {
    val currentDisplayed = displayedHiddenVideos.value.ifEmpty {
      if (_hiddenVideosRaw.value.isNotEmpty()) {
        hiddenOrderCoordinator.computeDisplayedVideos(
          videos = _hiddenVideosRaw.value,
          query = _hiddenQuery.value,
          sortSpec = hiddenSortSpec.value,
          savedOrder = savedHiddenManualOrder.value,
          optimisticOrder = hiddenOrderCoordinator.optimisticOrderKeys.value,
        )
      } else {
        emptyList()
      }
    }
    return hiddenOrderCoordinator.moveOptimistically(
      fromIndex = fromIndex,
      toIndex = toIndex,
      currentDisplayedVideos = currentDisplayed,
      allVisibleVideos = _hiddenVideosRaw.value,
      sortSpec = hiddenSortSpec.value,
      query = _hiddenQuery.value,
      selectionMode = _hiddenSelectionMode.value,
    )
  }

  fun cancelHiddenVideoReorder() {
    hiddenOrderCoordinator.cancelOptimisticOrder()
  }

  suspend fun commitHiddenVideoManualOrder(finalOrderedKeys: List<String>): VideoOrderCommitResult =
    hiddenOrderCoordinator.commitManualOrder(
      finalOrderedKeys = finalOrderedKeys,
      videosProvider = { _hiddenVideosRaw.value },
      sortSpecProvider = { hiddenSortSpec.value },
      queryProvider = { _hiddenQuery.value },
      selectionModeProvider = { _hiddenSelectionMode.value },
      savedOrderProvider = { savedHiddenManualOrder.value },
    )

  fun enterHiddenSelectionMode() {
    hiddenOrderCoordinator.cancelOptimisticOrder()
    _hiddenSelectionMode.value = true
  }

  fun exitHiddenSelectionMode() {
    _hiddenSelectionMode.value = false
    _selectedHiddenUris.value = emptySet()
  }

  fun toggleHiddenVideoSelection(uri: String) {
    if (!_hiddenSelectionMode.value) return
    val next = _selectedHiddenUris.value.toMutableSet()
    if (!next.add(uri)) next.remove(uri)
    _selectedHiddenUris.value = next
  }

  fun selectAllHiddenVideos() {
    if (!_hiddenSelectionMode.value) return
    _selectedHiddenUris.value = displayedHiddenVideos.value.map { it.uri }.toSet()
  }

  suspend fun hideVideos(targetUris: Set<String>) {
    if (targetUris.isEmpty()) return
    // Compute priority SHA-256 hashes immediately (with HIGH priority, cancellable)
    val priorityHashes = try {
      hashPipeline.computePriorityHashes(targetUris)
    } catch (e: CancellationException) {
      throw e
    } catch (_: Throwable) {
      emptyMap()
    }

    stateMutex.withLock {
      val records = prefs.getVideoIdentityRecordsSnapshot().toMutableList()
      val scannedByUri = _scannedVideos.value.associateBy { it.uri }
      val updatedRecords = records.map { rec ->
        if (rec.lastKnownUri in targetUris) {
          val sha = priorityHashes[rec.lastKnownUri] ?: rec.contentSha256
          rec.copy(
            isHidden = true,
            isExcluded = false,
            contentSha256 = sha,
            needsHashVerification = sha.isNullOrBlank(),
          )
        } else {
          rec
        }
      }.toMutableList()

      // Ensure any target URI without an existing record yet also gets recorded
      val knownUris = updatedRecords.map { it.lastKnownUri }.toSet()
      for (uri in targetUris) {
        if (uri !in knownUris) {
          val live = scannedByUri[uri]
          val sha = priorityHashes[uri] ?: live?.contentSha256
          updatedRecords.add(
            VideoIdentityRecord(
              recordId = live?.id ?: uri,
              lastKnownUri = uri,
              volumeName = live?.volumeName ?: VideoIdentityEngine.DEFAULT_VOLUME,
              relativePath = live?.relativePath.orEmpty(),
              displayName = live?.displayName.orEmpty(),
              title = live?.title.orEmpty(),
              durationMs = live?.durationMs ?: 0L,
              sizeBytes = live?.sizeBytes ?: 0L,
              dateAddedSec = live?.dateAddedSec ?: 0L,
              dateModifiedSec = live?.dateModifiedSec ?: 0L,
              generationModified = live?.generationModified ?: 0L,
              contentSha256 = sha,
              needsHashVerification = sha.isNullOrBlank(),
              width = live?.width ?: 0,
              height = live?.height ?: 0,
              mimeType = live?.mimeType.orEmpty(),
              bucketName = live?.bucketName.orEmpty(),
              thumbnailUri = live?.thumbnailUri.orEmpty(),
              isHidden = true,
              isExcluded = false,
            )
          )
        }
      }

      val result = VideoIdentityEngine.reconcileLibrary(
        existingRecords = updatedRecords,
        scannedVideos = _scannedVideos.value,
        connectedVolumes = lastConnectedVolumes,
        fullReconciledVolumes = lastFullReconciledVolumes,
        accessState = _videoAccessState.value,
        manualOrderKeys = savedManualOrder.value,
        hiddenManualOrderKeys = savedHiddenManualOrder.value,
        uriAccessibilityChecker = uriAccessibilityChecker,
      )
      prefs.saveVideoIdentityRecords(result.records)
      _visibleVideosRaw.value = result.visibleVideos
      _hiddenVideosRaw.value = result.hiddenVideos
      _ambiguousMatches.value = result.ambiguousMatches
    }
    exitSelectionMode()
  }

  suspend fun unhideVideos(targetUris: Set<String>) {
    if (targetUris.isEmpty()) return
    stateMutex.withLock {
      val records = prefs.getVideoIdentityRecordsSnapshot()
      val updated = records.map { rec ->
        if (rec.lastKnownUri in targetUris && rec.isHidden) {
          rec.copy(isHidden = false, isExcluded = false)
        } else {
          rec
        }
      }
      val result = VideoIdentityEngine.reconcileLibrary(
        existingRecords = updated,
        scannedVideos = _scannedVideos.value,
        connectedVolumes = lastConnectedVolumes,
        fullReconciledVolumes = lastFullReconciledVolumes,
        accessState = _videoAccessState.value,
        manualOrderKeys = savedManualOrder.value,
        hiddenManualOrderKeys = savedHiddenManualOrder.value,
        uriAccessibilityChecker = uriAccessibilityChecker,
      )
      prefs.saveVideoIdentityRecords(result.records)
      _visibleVideosRaw.value = result.visibleVideos
      _hiddenVideosRaw.value = result.hiddenVideos
      _ambiguousMatches.value = result.ambiguousMatches
    }
    exitHiddenSelectionMode()
  }

  /**
   * "Remove from App Only": permanently excludes videos from SONVA (from either main Videos tab
   * or Hidden Videos screen) without deleting any file on device and without moving items between
   * Hidden and Normal libraries.
   */
  suspend fun excludeVideosFromApp(targetUris: Set<String>) {
    if (targetUris.isEmpty()) return
    val priorityHashes = try {
      hashPipeline.computePriorityHashes(targetUris)
    } catch (e: CancellationException) {
      throw e
    } catch (_: Throwable) {
      emptyMap()
    }

    stateMutex.withLock {
      val records = prefs.getVideoIdentityRecordsSnapshot().toMutableList()
      val scannedByUri = _scannedVideos.value.associateBy { it.uri }
      val updatedRecords = records.map { rec ->
        if (rec.lastKnownUri in targetUris) {
          val sha = priorityHashes[rec.lastKnownUri] ?: rec.contentSha256
          rec.copy(
            isHidden = false,
            isExcluded = true,
            contentSha256 = sha,
            needsHashVerification = sha.isNullOrBlank(),
          )
        } else {
          rec
        }
      }.toMutableList()

      val knownUris = updatedRecords.map { it.lastKnownUri }.toSet()
      for (uri in targetUris) {
        if (uri !in knownUris) {
          val live = scannedByUri[uri]
          val sha = priorityHashes[uri] ?: live?.contentSha256
          updatedRecords.add(
            VideoIdentityRecord(
              recordId = live?.id ?: uri,
              lastKnownUri = uri,
              volumeName = live?.volumeName ?: VideoIdentityEngine.DEFAULT_VOLUME,
              relativePath = live?.relativePath.orEmpty(),
              displayName = live?.displayName.orEmpty(),
              title = live?.title.orEmpty(),
              durationMs = live?.durationMs ?: 0L,
              sizeBytes = live?.sizeBytes ?: 0L,
              dateAddedSec = live?.dateAddedSec ?: 0L,
              dateModifiedSec = live?.dateModifiedSec ?: 0L,
              generationModified = live?.generationModified ?: 0L,
              contentSha256 = sha,
              needsHashVerification = sha.isNullOrBlank(),
              width = live?.width ?: 0,
              height = live?.height ?: 0,
              mimeType = live?.mimeType.orEmpty(),
              bucketName = live?.bucketName.orEmpty(),
              thumbnailUri = live?.thumbnailUri.orEmpty(),
              isHidden = false,
              isExcluded = true,
            )
          )
        }
      }

      val result = VideoIdentityEngine.reconcileLibrary(
        existingRecords = updatedRecords,
        scannedVideos = _scannedVideos.value,
        connectedVolumes = lastConnectedVolumes,
        fullReconciledVolumes = lastFullReconciledVolumes,
        accessState = _videoAccessState.value,
        manualOrderKeys = savedManualOrder.value,
        hiddenManualOrderKeys = savedHiddenManualOrder.value,
        uriAccessibilityChecker = uriAccessibilityChecker,
      )
      prefs.saveVideoIdentityRecords(result.records)
      _visibleVideosRaw.value = result.visibleVideos
      _hiddenVideosRaw.value = result.hiddenVideos
      _ambiguousMatches.value = result.ambiguousMatches
    }
    exitSelectionMode()
    exitHiddenSelectionMode()
  }

  suspend fun resolveAmbiguousMatch(recordId: String, chosenCandidateUri: String) {
    stateMutex.withLock {
      val records = prefs.getVideoIdentityRecordsSnapshot()
      val scannedByUri = _scannedVideos.value.associateBy { it.uri }
      val resolved = VideoIdentityEngine.resolveAmbiguousMatch(
        records = records,
        recordId = recordId,
        chosenCandidateUri = chosenCandidateUri,
        scannedByUri = scannedByUri,
      )
      val result = VideoIdentityEngine.reconcileLibrary(
        existingRecords = resolved,
        scannedVideos = _scannedVideos.value,
        connectedVolumes = lastConnectedVolumes,
        fullReconciledVolumes = lastFullReconciledVolumes,
        accessState = _videoAccessState.value,
        manualOrderKeys = savedManualOrder.value,
        hiddenManualOrderKeys = savedHiddenManualOrder.value,
        uriAccessibilityChecker = uriAccessibilityChecker,
      )
      prefs.saveVideoIdentityRecords(result.records)
      _visibleVideosRaw.value = result.visibleVideos
      _hiddenVideosRaw.value = result.hiddenVideos
      _ambiguousMatches.value = result.ambiguousMatches
    }
  }

  fun findVideoByIdOrUri(videoIdOrUri: String): VideoItem? {
    return _visibleVideosRaw.value.firstOrNull { it.id == videoIdOrUri || it.uri == videoIdOrUri }
      ?: _hiddenVideosRaw.value.firstOrNull { it.id == videoIdOrUri || it.uri == videoIdOrUri }
  }

  fun canPlayHiddenVideo(video: VideoItem): Boolean {
    if (!video.isAccessible) return false
    return uriAccessibilityChecker(
      VideoIdentityRecord(
        recordId = video.id,
        lastKnownUri = video.uri,
        isHidden = true,
      )
    )
  }

  // ==================== Hidden Vault Auth & Lockout ====================

  private fun refreshLockStateFromStorage(
    envelope: String?,
    biometricEnabled: Boolean,
    rawLockout: VaultLockoutRecord,
  ) {
    val nowElapsed = elapsedMsProvider()
    val bootCount = bootCountProvider()
    val reanchored = HiddenVaultCrypto.reanchorLockoutOnRebootIfNeeded(rawLockout, nowElapsed, bootCount)
    if (reanchored != rawLockout) {
      scope.launch { prefs.saveHiddenVaultLockout(reanchored) }
    }
    val remainingSec = HiddenVaultCrypto.computeRemainingLockoutSec(reanchored, nowElapsed, bootCount)

    val unsealResult = HiddenVaultCrypto.unsealPinRecord(envelope, sealer)
    val configured = unsealResult !is UnsealResult.NotConfigured
    val corrupted = unsealResult is UnsealResult.CorruptedOrUnavailable
    val bioAvail = biometricAvailableProvider()

    val current = _vaultLockState.value
    _vaultLockState.value = current.copy(
      isPinConfigured = configured,
      biometricEnabled = biometricEnabled && bioAvail,
      biometricAvailable = bioAvail,
      failedAttempts = reanchored.failedAttempts,
      lockoutRemainingSec = remainingSec,
      isUnlocked = if (!configured || corrupted || remainingSec > 0L) false else current.isUnlocked,
      requiresKeystoreRecovery = corrupted,
    )

    if (remainingSec > 0L) {
      startLockoutTicker(reanchored)
    } else {
      lockoutTickerJob?.cancel()
    }
  }

  private fun startLockoutTicker(lockout: VaultLockoutRecord) {
    lockoutTickerJob?.cancel()
    lockoutTickerJob = scope.launch {
      while (true) {
        val rem = HiddenVaultCrypto.computeRemainingLockoutSec(
          record = lockout,
          nowElapsedMs = elapsedMsProvider(),
          currentBootCount = bootCountProvider(),
        )
        _vaultLockState.value = _vaultLockState.value.copy(
          lockoutRemainingSec = rem,
          isUnlocked = if (rem > 0L) false else _vaultLockState.value.isUnlocked,
        )
        if (rem <= 0L) break
        delay(500L)
      }
    }
  }

  suspend fun setupPin(pin: String): Boolean {
    if (!HiddenVaultCrypto.isValidPinFormat(pin)) return false
    val record = HiddenVaultCrypto.createPinHashRecord(pin)
    val sealed = runCatching { HiddenVaultCrypto.sealPinRecord(record, sealer) }.getOrNull()
      ?: return false
    prefs.saveHiddenVaultPinEnvelope(sealed)
    prefs.saveHiddenVaultLockout(VaultLockoutRecord())
    _vaultLockState.value = _vaultLockState.value.copy(
      isPinConfigured = true,
      failedAttempts = 0,
      lockoutRemainingSec = 0L,
      isUnlocked = true,
      requiresKeystoreRecovery = false,
    )
    return true
  }

  suspend fun verifyPin(pin: String): PinVerifyResult {
    if (!HiddenVaultCrypto.isValidPinFormat(pin)) return PinVerifyResult.InvalidFormat
    val nowElapsed = elapsedMsProvider()
    val bootCount = bootCountProvider()
    val currentLockout = prefs.getHiddenVaultLockoutSnapshot()
    val remSec = HiddenVaultCrypto.computeRemainingLockoutSec(currentLockout, nowElapsed, bootCount)
    if (remSec > 0L) {
      startLockoutTicker(currentLockout)
      return PinVerifyResult.LockedOut(remSec)
    }

    val envelope = prefs.getHiddenVaultPinEnvelopeSnapshot()
    val unsealResult = HiddenVaultCrypto.unsealPinRecord(envelope, sealer)
    val pinRecord: PinHashRecord = when (unsealResult) {
      is UnsealResult.Success -> unsealResult.record
      is UnsealResult.NotConfigured -> return PinVerifyResult.InvalidFormat
      is UnsealResult.CorruptedOrUnavailable -> {
        _vaultLockState.value = _vaultLockState.value.copy(
          isUnlocked = false,
          requiresKeystoreRecovery = true,
        )
        return PinVerifyResult.KeystoreCorrupted
      }
    }

    return if (HiddenVaultCrypto.verifyPin(pin, pinRecord)) {
      prefs.saveHiddenVaultLockout(VaultLockoutRecord())
      lockoutTickerJob?.cancel()
      _vaultLockState.value = _vaultLockState.value.copy(
        failedAttempts = 0,
        lockoutRemainingSec = 0L,
        isUnlocked = true,
        requiresKeystoreRecovery = false,
      )
      PinVerifyResult.Success
    } else {
      val nextLockout = HiddenVaultCrypto.recordFailedAttempt(currentLockout, nowElapsed, bootCount)
      prefs.saveHiddenVaultLockout(nextLockout)
      val nextRemSec = HiddenVaultCrypto.computeRemainingLockoutSec(nextLockout, nowElapsed, bootCount)
      _vaultLockState.value = _vaultLockState.value.copy(
        failedAttempts = nextLockout.failedAttempts,
        lockoutRemainingSec = nextRemSec,
        isUnlocked = false,
      )
      if (nextRemSec > 0L) {
        startLockoutTicker(nextLockout)
      }
      PinVerifyResult.Invalid(nextLockout.failedAttempts, nextRemSec)
    }
  }

  suspend fun changePin(currentPin: String, newPin: String): PinChangeResult {
    if (!HiddenVaultCrypto.isValidPinFormat(newPin)) {
      return PinChangeResult.InvalidNewPinFormat
    }
    return when (val verifyRes = verifyPin(currentPin)) {
      is PinVerifyResult.Success -> {
        val ok = setupPin(newPin)
        if (ok) PinChangeResult.Success else PinChangeResult.KeystoreError
      }
      is PinVerifyResult.Invalid -> PinChangeResult.CurrentPinInvalid(verifyRes.lockoutSec)
      is PinVerifyResult.LockedOut -> PinChangeResult.LockedOut(verifyRes.remainingSec)
      is PinVerifyResult.KeystoreCorrupted -> PinChangeResult.KeystoreError
      is PinVerifyResult.InvalidFormat -> PinChangeResult.CurrentPinInvalid(0L)
    }
  }

  /**
   * Restores PIN access after verified OS DEVICE_CREDENTIAL authentication without erasing
   * any hidden or excluded video records.
   */
  suspend fun recoverPinAfterDeviceCredential(newPin: String): Boolean {
    if (!HiddenVaultCrypto.isValidPinFormat(newPin)) return false
    sealer.deleteKey()
    return setupPin(newPin)
  }

  suspend fun onBiometricAuthSucceeded() {
    val state = _vaultLockState.value
    if (!state.isPinConfigured || state.requiresKeystoreRecovery || state.lockoutRemainingSec > 0L) {
      return
    }
    prefs.saveHiddenVaultLockout(VaultLockoutRecord())
    _vaultLockState.value = state.copy(
      failedAttempts = 0,
      lockoutRemainingSec = 0L,
      isUnlocked = true,
    )
  }

  fun setBiometricEnabled(enabled: Boolean) {
    scope.launch {
      prefs.setHiddenVaultBiometricEnabled(enabled)
    }
  }

  fun setAuthenticatingPromptActive(active: Boolean) {
    isAuthenticatingPrompt = active
  }

  fun markNavigatingToHiddenPlayer() {
    isNavigatingToHiddenPlayer = true
  }

  fun onReturnedFromHiddenPlayer() {
    isNavigatingToHiddenPlayer = false
  }

  fun onLeftHiddenVideosRoute() {
    if (!isNavigatingToHiddenPlayer) {
      lockVault()
    }
  }

  fun onActivityStopped() {
    if (!isAuthenticatingPrompt) {
      isNavigatingToHiddenPlayer = false
      lockVault()
    }
  }

  fun lockVault() {
    hiddenOrderCoordinator.cancelOptimisticOrder()
    _hiddenQuery.value = ""
    exitHiddenSelectionMode()
    _vaultLockState.value = _vaultLockState.value.copy(isUnlocked = false)
  }

  companion object {
    @androidx.annotation.VisibleForTesting
    @Volatile
    internal var defaultSealerForTesting: KeystoreSealer? = null

    fun checkBiometricAvailable(context: Context): Boolean {
      val manager = BiometricManager.from(context)
      val authenticators = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK
      } else {
        BiometricManager.Authenticators.BIOMETRIC_WEAK
      }
      return manager.canAuthenticate(authenticators) == BiometricManager.BIOMETRIC_SUCCESS
    }
  }
}
