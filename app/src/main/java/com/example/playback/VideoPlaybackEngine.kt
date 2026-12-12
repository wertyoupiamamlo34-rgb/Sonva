package com.example.playback

import android.content.Context
import android.content.Intent
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.OpenableColumns
import androidx.compose.runtime.Immutable
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import com.example.data.model.VideoItem
import com.example.data.model.VideoPlaybackPositionEntry
import com.example.data.preferences.UserPreferencesRepository
import com.example.playback.events.SonvaDomainEvent
import com.example.playback.events.SonvaEventBus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

@Immutable
data class VideoAudioTrackOption(
  val groupIndex: Int,
  val trackIndex: Int,
  val label: String,
  val language: String?,
  val channelCount: Int,
  val sampleRateHz: Int,
  val selected: Boolean,
)

@Immutable
data class VideoSubtitleTrackOption(
  val groupIndex: Int,
  val trackIndex: Int,
  val label: String,
  val language: String?,
  val selected: Boolean,
)

@Immutable
data class VideoMediaDetails(
  val width: Int = 0,
  val height: Int = 0,
  val frameRate: Float = 0f,
  val videoCodec: String? = null,
  val audioCodec: String? = null,
  val bitrateBps: Int = 0,
)

@Immutable
data class VideoPlaybackSnapshot(
  val currentVideo: VideoItem? = null,
  val playing: Boolean = false,
  val positionMs: Long = 0L,
  val durationMs: Long = 0L,
  val bufferedPositionMs: Long = 0L,
  val speed: Float = 1.0f,
  val isTemporarySpeedBoost: Boolean = false,
  val repeatOne: Boolean = false,
  val autoPlayNext: Boolean = true,
  val backgroundPlayEnabled: Boolean = false,
  val queue: List<VideoItem> = emptyList(),
  val currentIndex: Int = -1,
  val audioBoostPercent: Int = 0, // 0..100 extra boost -> 100%..200% total display
  val audioTracks: List<VideoAudioTrackOption> = emptyList(),
  val subtitleTracks: List<VideoSubtitleTrackOption> = emptyList(),
  val subtitlesDisabled: Boolean = false,
  val mediaDetails: VideoMediaDetails? = null,
  val abLoopStartMs: Long? = null,
  val abLoopEndMs: Long? = null,
  val sleepTimerRemainingMs: Long = 0L,
  val isEnded: Boolean = false,
  val isBuffering: Boolean = false,
  val errorMessage: String? = null,
) {
  val hasNext: Boolean get() = currentIndex >= 0 && currentIndex < queue.lastIndex
  val hasPrevious: Boolean get() = currentIndex > 0 && queue.isNotEmpty()
}

/**
 * Dedicated Media3 ExoPlayer holder for video playback, coordinated with VideoPlaybackService
 * so video sessions support PLAYit-style playlists, track/subtitle switching, software loudness
 * boost, A-B looping, sleep timer, 2x temporary speed hold, and background audio mode.
 */
object VideoPlaybackEngine {

  private val mainHandler = Handler(Looper.getMainLooper())

  @Volatile var player: ExoPlayer? = null
    private set
  @Volatile var mediaSession: MediaSession? = null
    private set

  private val _playerFlow = MutableStateFlow<ExoPlayer?>(null)
  val playerFlow: StateFlow<ExoPlayer?> = _playerFlow.asStateFlow()

  private var appContext: Context? = null
  private var currentVideoItem: VideoItem? = null
  private var videoQueue: List<VideoItem> = emptyList()
  private var currentIndex: Int = -1
  private var currentSpeed = 1.0f
  private var speedBeforeTemporaryBoost: Float? = null
  private var repeatOne = false
  private var autoPlayNext = true
  private var backgroundPlayEnabled = false
  private var audioBoostPercent = 0
  private var loudnessEnhancer: LoudnessEnhancer? = null
  private var loudnessSessionId: Int = C.AUDIO_SESSION_ID_UNSET
  private var externalSubtitleConfigs: List<MediaItem.SubtitleConfiguration> = emptyList()

  private var cachedAudioTracks: List<VideoAudioTrackOption> = emptyList()
  private var cachedSubtitleTracks: List<VideoSubtitleTrackOption> = emptyList()
  private var subtitlesDisabled = false
  private var cachedMediaDetails: VideoMediaDetails? = null

  private const val CHECKPOINT_INTERVAL_MS = 5_000L
  private const val SEEK_PERSIST_DEBOUNCE_MS = 350L
  private const val MIN_TRACKABLE_DURATION_MS = 2_501L
  private const val NEAR_END_THRESHOLD_MS = 2_500L

  private val persistenceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
  private val stateLock = Any()
  private val sessionLock = Any()
  private val persistenceMutex = Mutex()

  private var abLoopStartMs: Long? = null
  private var abLoopEndMs: Long? = null
  private var sleepTimerDeadlineMs: Long = 0L
  private val lastPositionsMs = mutableMapOf<String, Long>()
  private val positionDurationsMs = mutableMapOf<String, Long>()
  private val positionUpdatedAtMs = mutableMapOf<String, Long>()
  private val sessionDirtyIds = mutableSetOf<String>()
  private val hiddenSessionVideoIds = mutableSetOf<String>()
  @Volatile private var knownHiddenVideoIds: Set<String> = emptySet()
  @Volatile private var currentSessionHiddenVault: Boolean = false
  @Volatile private var rememberPositions = true
  @Volatile private var hydrated = false

  private var hydrationJob: Job? = null
  private var hydrationGeneration: Long = 0L
  private var persistenceGeneration: Long = 0L
  private var preparationGeneration: Long = 0L
  private var pendingPlaybackPrepareJob: Job? = null
  @Volatile private var pendingDeferredPositionRestore: Boolean = false
  private var pendingPersistJob: Job? = null
  private var lastPersistedPositions: Map<String, Long> = emptyMap()
  private var lastCheckpointElapsedMs: Long = 0L
  @Volatile private var activeVideoWatchId: String? = null
  @Volatile private var activeVideoWatchStartWallMs: Long = 0L
  @Volatile private var activeVideoWatchAccumMs: Long = 0L

  private var lastErrorMessage: String? = null
  private var triedFileFallback = false

  private val _state = MutableStateFlow(VideoPlaybackSnapshot())
  val state: StateFlow<VideoPlaybackSnapshot> = _state.asStateFlow()

  private val ticker = object : Runnable {
    override fun run() {
      val p = player
      var shouldPersistCheckpoint = false
      if (p != null) {
        val pos = p.currentPosition.coerceAtLeast(0L)
        currentVideoItem?.let { v ->
          val recorded = synchronized(stateLock) {
            captureCurrentPositionLocked(
              p = p,
              v = v,
              forcePositionMs = null,
              allowZeroOnUnknownDuration = false,
            )
          }
          if (recorded && !isHiddenVideoId(v.id)) {
            val nowElapsed = SystemClock.elapsedRealtime()
            if (nowElapsed - lastCheckpointElapsedMs >= CHECKPOINT_INTERVAL_MS) {
              lastCheckpointElapsedMs = nowElapsed
              shouldPersistCheckpoint = true
            }
          }
        }
        val a = abLoopStartMs
        val b = abLoopEndMs
        if (a != null && b != null && b > a + 300L && pos >= b && p.isPlaying) {
          p.seekTo(a)
        }
        if (sleepTimerDeadlineMs > 0L && System.currentTimeMillis() >= sleepTimerDeadlineMs) {
          sleepTimerDeadlineMs = 0L
          p.pause()
          currentVideoItem?.let { v ->
            synchronized(stateLock) {
              captureCurrentPositionLocked(p = p, v = v, allowZeroOnUnknownDuration = true)
            }
            shouldPersistCheckpoint = true
          }
        }
      }
      if (shouldPersistCheckpoint) {
        appContext?.let { schedulePersistPositions(it, immediate = true) }
      }
      emitState()
      if (player?.isPlaying == true || sleepTimerDeadlineMs > 0L) {
        mainHandler.postDelayed(this, 250L)
      }
    }
  }

  fun ensureHydrated(context: Context): Job? {
    val ctx = context.applicationContext
    appContext = ctx
    synchronized(stateLock) {
      if (hydrated) return null
      hydrationJob?.takeIf { it.isActive }?.let { return it }
      val gen = hydrationGeneration
      val job = persistenceScope.launch {
        val bootstrap = runCatching {
          UserPreferencesRepository.getInstance(ctx).getVideoResumeBootstrapSnapshot()
        }.getOrNull()
        synchronized(stateLock) {
          if (gen != hydrationGeneration) return@synchronized
          if (bootstrap != null) {
            knownHiddenVideoIds = knownHiddenVideoIds + bootstrap.hiddenVideoIds
            if (!bootstrap.rememberPlaybackPosition) {
              rememberPositions = false
              lastPositionsMs.clear()
              positionDurationsMs.clear()
              positionUpdatedAtMs.clear()
              sessionDirtyIds.clear()
              lastPersistedPositions = emptyMap()
            } else {
              bootstrap.positions.forEach { (id, entry) ->
                if (id !in hiddenSessionVideoIds && id !in knownHiddenVideoIds && id !in sessionDirtyIds) {
                  lastPositionsMs[id] = entry.positionMs.coerceAtLeast(0L)
                  positionDurationsMs[id] = entry.durationMs.coerceAtLeast(0L)
                  positionUpdatedAtMs[id] = entry.updatedAtMs.coerceAtLeast(0L)
                }
              }
              lastPersistedPositions = bootstrap.positions.mapValues { it.value.positionMs }
            }
          }
          hydrated = true
        }
      }
      hydrationJob = job
      return job
    }
  }

  @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
  fun getOrCreatePlayer(context: Context): ExoPlayer {
    val ctx = context.applicationContext
    appContext = ctx
    ensureHydrated(ctx)
    player?.let { return it }

    val audioAttrs = AudioAttributes.Builder()
      .setUsage(C.USAGE_MEDIA)
      .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
      .build()

    val created = ExoPlayer.Builder(ctx)
      .setAudioAttributes(audioAttrs, true)
      .setHandleAudioBecomingNoisy(true)
      .build()

    created.repeatMode = if (repeatOne) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
    created.setPlaybackSpeed(currentSpeed)

    created.addListener(object : Player.Listener {
      override fun onIsPlayingChanged(isPlaying: Boolean) {
        if (isPlaying) {
          MediaEngineHolder.pause(isForcedExternal = true)
          lastCheckpointElapsedMs = SystemClock.elapsedRealtime()
          startTickerIfNeeded()
          beginVideoWatchIfNonHidden(currentVideoItem)
        } else {
          val v = currentVideoItem
          if (v != null && created.playbackState != Player.STATE_ENDED) {
            val captured = synchronized(stateLock) {
              captureCurrentPositionLocked(p = created, v = v, allowZeroOnUnknownDuration = true)
            }
            if (captured && !isHiddenVideoId(v.id)) {
              appContext?.let { schedulePersistPositions(it, immediate = true) }
            }
            flushVideoWatchEvent(v = v, p = created, completed = false)
          }
        }
        emitState()
      }

      override fun onPlaybackStateChanged(playbackState: Int) {
        if (playbackState == Player.STATE_READY) {
          lastErrorMessage = null
          syncTracksFromPlayer(created)
          attachOrUpdateLoudnessEnhancer(created.audioSessionId)
        } else if (playbackState == Player.STATE_ENDED) {
          pendingDeferredPositionRestore = false
          val endedVideo = currentVideoItem
          if (endedVideo != null) {
            synchronized(stateLock) {
              sessionDirtyIds.add(endedVideo.id)
              lastPositionsMs[endedVideo.id] = 0L
              positionDurationsMs[endedVideo.id] = created.duration.takeIf { it > 0L } ?: endedVideo.durationMs
              positionUpdatedAtMs[endedVideo.id] = System.currentTimeMillis()
            }
            if (!isHiddenVideoId(endedVideo.id)) {
              appContext?.let { schedulePersistPositions(it, immediate = true) }
            }
            flushVideoWatchEvent(v = endedVideo, p = created, completed = true)
          }
          if (!repeatOne && autoPlayNext && currentIndex >= 0 && currentIndex < videoQueue.lastIndex) {
            playNextVideo()
            return
          }
        }
        emitState()
      }

      override fun onTracksChanged(tracks: Tracks) {
        syncTracksFromPlayer(created)
        emitState()
      }

      override fun onAudioSessionIdChanged(audioSessionId: Int) {
        attachOrUpdateLoudnessEnhancer(audioSessionId)
      }

      override fun onPlayerError(error: PlaybackException) {
        val video = currentVideoItem
        val fallbackPath = video?.path?.takeIf { it.isNotBlank() && File(it).exists() }
        if (!triedFileFallback && fallbackPath != null && video.uri.startsWith("content://")) {
          triedFileFallback = true
          lastErrorMessage = null
          val fileUri = Uri.fromFile(File(fallbackPath))
          val retryItem = MediaItem.Builder()
            .setMediaId(video.id)
            .setUri(fileUri)
            .setMediaMetadata(buildVideoMetadata(video))
            .setSubtitleConfigurations(externalSubtitleConfigs)
            .build()
          val resumePosMs = synchronized(stateLock) { computeRestoredStartPositionLocked(video) }
          created.setMediaItem(retryItem, resumePosMs)
          created.prepare()
          created.playWhenReady = true
          emitState()
          return
        }
        lastErrorMessage = error.localizedMessage ?: error.errorCodeName
        emitState()
      }
    })

    player = created
    _playerFlow.value = created
    emitState()
    return created
  }

  private fun startTickerIfNeeded() {
    mainHandler.removeCallbacks(ticker)
    mainHandler.post(ticker)
  }

  fun ensureServiceStarted(context: Context) {
    val ctx = context.applicationContext
    appContext = ctx
    synchronized(sessionLock) {
      if (currentSessionHiddenVault || mediaSession != null) return
    }
    val intent = Intent(ctx, VideoPlaybackService::class.java)
    runCatching {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        ctx.startForegroundService(intent)
      } else {
        ctx.startService(intent)
      }
    }
  }

  fun stopBackgroundServiceAndSession(context: Context) {
    val sessionToRelease = synchronized(sessionLock) {
      backgroundPlayEnabled = false
      val current = mediaSession
      mediaSession = null
      current
    }
    runCatching { context.applicationContext.stopService(Intent(context.applicationContext, VideoPlaybackService::class.java)) }
    runCatching { sessionToRelease?.release() }
  }

  fun attachSession(session: MediaSession) {
    synchronized(sessionLock) {
      mediaSession = session
    }
  }

  fun detachSession(session: MediaSession? = null) {
    synchronized(sessionLock) {
      if (session == null || mediaSession === session) {
        mediaSession = null
      }
    }
  }

  fun isCurrentSessionHiddenVault(): Boolean {
    if (currentSessionHiddenVault) return true
    val v = currentVideoItem ?: return false
    return isHiddenVideoId(v.id)
  }

  fun hasActiveSessionOrPlayer(): Boolean {
    return currentVideoItem != null || player != null || pendingPlaybackPrepareJob?.isActive == true
  }

  fun findVideoById(videoId: String): VideoItem? =
    currentVideoItem?.takeIf { it.id == videoId }
      ?: videoQueue.firstOrNull { it.id == videoId }

  fun setRememberPositions(remember: Boolean, context: Context? = null) {
    val ctx = (context ?: appContext)?.applicationContext
    if (ctx != null) appContext = ctx
    val shouldClearDisk = synchronized(stateLock) {
      rememberPositions = remember
      if (!remember) {
        hydrated = true
        hydrationGeneration++
        persistenceGeneration++
        pendingPersistJob?.cancel()
        pendingPersistJob = null
        lastPositionsMs.clear()
        positionDurationsMs.clear()
        positionUpdatedAtMs.clear()
        sessionDirtyIds.clear()
        lastPersistedPositions = emptyMap()
        true
      } else {
        if (hydrationJob?.isActive != true) {
          hydrated = true
        }
        false
      }
    }
    if (shouldClearDisk && ctx != null) {
      persistenceScope.launch {
        withContext(NonCancellable) {
          persistenceMutex.withLock {
            UserPreferencesRepository.getInstance(ctx).clearVideoPlaybackPositions()
          }
        }
      }
    }
  }

  fun markKnownHiddenVideos(hiddenIds: Set<String>, context: Context? = null) {
    val ctx = (context ?: appContext)?.applicationContext
    if (ctx != null) appContext = ctx
    val toPruneFromDisk = synchronized(stateLock) {
      knownHiddenVideoIds = hiddenIds
      hiddenIds.forEach { id ->
        lastPositionsMs.remove(id)
        positionDurationsMs.remove(id)
        positionUpdatedAtMs.remove(id)
        sessionDirtyIds.remove(id)
      }
      hiddenIds.filter { it in lastPersistedPositions }.toSet()
    }
    if (toPruneFromDisk.isNotEmpty() && ctx != null) {
      persistenceScope.launch {
        withContext(NonCancellable) {
          persistenceMutex.withLock {
            UserPreferencesRepository.getInstance(ctx).removeVideoPlaybackPositions(toPruneFromDisk)
            synchronized(stateLock) {
              lastPersistedPositions = lastPersistedPositions.filterKeys { it !in toPruneFromDisk }
            }
          }
        }
      }
    }
  }

  fun flushPlaybackPosition(context: Context? = null) {
    val ctx = (context ?: appContext)?.applicationContext ?: return
    appContext = ctx
    val p = player
    val v = currentVideoItem
    val captured = if (p != null && v != null) {
      synchronized(stateLock) {
        captureCurrentPositionLocked(p = p, v = v, allowZeroOnUnknownDuration = true)
      }
    } else false
    if (v != null && isHiddenVideoId(v.id)) return
    if (captured || hasPendingPersistChanges()) {
      schedulePersistPositions(ctx, immediate = true)
    }
  }

  @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
  private fun buildVideoMetadata(video: VideoItem): MediaMetadata {
    val artworkUri = SonvaMediaBitmapLoader.videoArtworkUri(
      videoId = video.id,
      thumbnailUri = video.thumbnailUri,
    )
    return MediaMetadata.Builder()
      .setTitle(video.displayTitle)
      .setDisplayTitle(video.displayTitle)
      .setSubtitle(video.resolutionLabel.takeIf { it.isNotBlank() })
      .setArtworkUri(artworkUri)
      .setMediaType(MediaMetadata.MEDIA_TYPE_VIDEO)
      .build()
  }

  fun openAndPlay(context: Context, video: VideoItem) {
    openAndPlay(context = context, video = video, queue = emptyList(), isHiddenVault = false)
  }

  fun openAndPlay(
    context: Context,
    video: VideoItem,
    queue: List<VideoItem>,
    isHiddenVault: Boolean = false,
    forceRestart: Boolean = false,
  ) {
    val ctx = context.applicationContext
    appContext = ctx

    val resolvedQueue = when {
      queue.isNotEmpty() -> queue
      videoQueue.any { it.id == video.id } -> videoQueue
      else -> listOf(video)
    }
    if (isHiddenVault) {
      synchronized(stateLock) {
        hiddenSessionVideoIds.add(video.id)
        resolvedQueue.forEach { hiddenSessionVideoIds.add(it.id) }
      }
    }
    val resolvedHiddenVault = isHiddenVault || synchronized(stateLock) {
      video.id in knownHiddenVideoIds || video.id in hiddenSessionVideoIds
    }
    val resolvedIndex = resolvedQueue.indexOfFirst { it.id == video.id }.let { idx ->
      if (idx >= 0) idx else 0
    }
    val targetVideo = resolvedQueue.getOrElse(resolvedIndex) { video }

    val activePlayer = player
    if (!forceRestart &&
      activePlayer != null &&
      currentVideoItem?.id == targetVideo.id &&
      currentSessionHiddenVault == resolvedHiddenVault &&
      lastErrorMessage == null &&
      activePlayer.playbackState != Player.STATE_ENDED &&
      (pendingPlaybackPrepareJob?.isActive == true || !pendingDeferredPositionRestore)
    ) {
      videoQueue = resolvedQueue
      currentIndex = resolvedIndex
      MediaEngineHolder.pause(isForcedExternal = true)
      if (pendingPlaybackPrepareJob?.isActive != true) {
        if (activePlayer.playbackState == Player.STATE_IDLE) {
          activePlayer.prepare()
        }
        if (!activePlayer.isPlaying && !activePlayer.playWhenReady) {
          activePlayer.play()
        }
      }
      if (resolvedHiddenVault) {
        stopBackgroundServiceAndSession(ctx)
      } else if (backgroundPlayEnabled) {
        ensureServiceStarted(ctx)
      }
      emitState()
      return
    }

    val outgoingVideo = currentVideoItem
    val outgoingPlayer = player
    if (outgoingVideo != null && outgoingPlayer != null) {
      val captured = synchronized(stateLock) {
        captureCurrentPositionLocked(p = outgoingPlayer, v = outgoingVideo, allowZeroOnUnknownDuration = true)
      }
      if (captured && !isHiddenVideoId(outgoingVideo.id)) {
        schedulePersistPositions(ctx, immediate = true)
      }
      flushVideoWatchEvent(v = outgoingVideo, p = outgoingPlayer, completed = false)
    }

    currentSessionHiddenVault = resolvedHiddenVault
    videoQueue = resolvedQueue
    currentIndex = resolvedIndex
    prepareVideoInternal(
      ctx = ctx,
      video = targetVideo,
      preservePosition = false,
      explicitSeekMs = null,
      isHiddenVault = resolvedHiddenVault,
    )
  }

  private fun prepareVideoInternal(
    ctx: Context,
    video: VideoItem,
    preservePosition: Boolean,
    explicitSeekMs: Long? = null,
    isHiddenVault: Boolean = isHiddenVideoId(video.id),
  ) {
    pendingPlaybackPrepareJob?.cancel()
    pendingPlaybackPrepareJob = null
    val prepGen = ++preparationGeneration

    currentVideoItem = video
    currentSessionHiddenVault = isHiddenVault
    if (isHiddenVault) {
      synchronized(stateLock) { hiddenSessionVideoIds.add(video.id) }
      stopBackgroundServiceAndSession(ctx)
    }
    lastErrorMessage = null
    triedFileFallback = false
    if (!preservePosition) {
      externalSubtitleConfigs = emptyList()
      cachedAudioTracks = emptyList()
      cachedSubtitleTracks = emptyList()
      cachedMediaDetails = null
      abLoopStartMs = null
      abLoopEndMs = null
      speedBeforeTemporaryBoost = null
    }
    MediaEngineHolder.pause(isForcedExternal = true)

    val p = getOrCreatePlayer(ctx)
    val uri = when {
      video.uri.isNotBlank() -> Uri.parse(video.uri)
      !video.path.isNullOrBlank() && File(video.path).exists() -> {
        triedFileFallback = true
        Uri.fromFile(File(video.path))
      }
      else -> {
        lastErrorMessage = "Missing video URI"
        emitState()
        return
      }
    }

    val mediaItem = MediaItem.Builder()
      .setMediaId(video.id)
      .setUri(uri)
      .setMediaMetadata(buildVideoMetadata(video))
      .setSubtitleConfigurations(externalSubtitleConfigs)
      .build()

    val pendingHydration = if (explicitSeekMs == null && !isHiddenVault) ensureHydrated(ctx) else null
    val isReadyForSyncRestore = explicitSeekMs != null || isHiddenVault || synchronized(stateLock) { hydrated }

    if (isReadyForSyncRestore || pendingHydration == null) {
      pendingDeferredPositionRestore = false
      val startPosMs = explicitSeekMs ?: synchronized(stateLock) { computeRestoredStartPositionLocked(video) }
      p.setMediaItem(mediaItem, startPosMs)
      p.setPlaybackSpeed(currentSpeed)
      p.repeatMode = if (repeatOne) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
      p.prepare()
      p.playWhenReady = true
      if (backgroundPlayEnabled && !isHiddenVault) {
        ensureServiceStarted(ctx)
      }
      emitState()
      return
    }

    // Avoid runBlocking on main thread while also guaranteeing remembered settings/positions load
    // before resuming an older timestamp. Attach MediaItem immediately for MediaSession callers.
    pendingDeferredPositionRestore = true
    p.setMediaItem(mediaItem, 0L)
    p.setPlaybackSpeed(currentSpeed)
    p.repeatMode = if (repeatOne) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
    p.playWhenReady = false
    p.prepare()
    emitState()

    pendingPlaybackPrepareJob = mainScope.launch {
      try {
        pendingHydration.join()
      } catch (e: CancellationException) {
        throw e
      } catch (_: Throwable) {
        // Proceed cleanly at 0L if hydration failed.
      }
      if (prepGen != preparationGeneration || currentVideoItem?.id != video.id || player !== p) {
        return@launch
      }
      pendingDeferredPositionRestore = false
      val restoredPosMs = synchronized(stateLock) { computeRestoredStartPositionLocked(video) }
      if (restoredPosMs > 0L) {
        p.seekTo(restoredPosMs)
      }
      p.playWhenReady = true
      if (backgroundPlayEnabled && !isHiddenVault) {
        ensureServiceStarted(ctx)
      }
      emitState()
    }
  }

  fun playNextVideo(): Boolean {
    val ctx = appContext ?: return false
    if (currentIndex < 0 || currentIndex >= videoQueue.lastIndex) return false
    flushOutgoingBeforeQueueSwitch(ctx)
    currentIndex++
    val nextVideo = videoQueue[currentIndex]
    val nextHidden = isHiddenVideoId(nextVideo.id, currentSessionHiddenVault)
    prepareVideoInternal(ctx, nextVideo, preservePosition = false, explicitSeekMs = 0L, isHiddenVault = nextHidden)
    return true
  }

  fun playPreviousVideo(): Boolean {
    val ctx = appContext ?: return false
    if (currentIndex <= 0 || videoQueue.isEmpty()) return false
    flushOutgoingBeforeQueueSwitch(ctx)
    currentIndex--
    val prevVideo = videoQueue[currentIndex]
    val prevHidden = isHiddenVideoId(prevVideo.id, currentSessionHiddenVault)
    prepareVideoInternal(ctx, prevVideo, preservePosition = false, explicitSeekMs = 0L, isHiddenVault = prevHidden)
    return true
  }

  fun playQueueIndex(index: Int): Boolean {
    val ctx = appContext ?: return false
    if (index !in videoQueue.indices) return false
    flushOutgoingBeforeQueueSwitch(ctx)
    currentIndex = index
    val target = videoQueue[index]
    val targetHidden = isHiddenVideoId(target.id, currentSessionHiddenVault)
    prepareVideoInternal(ctx, target, preservePosition = false, explicitSeekMs = 0L, isHiddenVault = targetHidden)
    return true
  }

  fun togglePlayPause() {
    val p = player ?: return
    if (p.isPlaying) {
      p.pause()
      val v = currentVideoItem
      if (v != null) {
        val captured = synchronized(stateLock) {
          captureCurrentPositionLocked(p = p, v = v, allowZeroOnUnknownDuration = true)
        }
        if (captured && !isHiddenVideoId(v.id)) {
          appContext?.let { schedulePersistPositions(it, immediate = true) }
        }
      }
    } else {
      val v = currentVideoItem
      if (pendingDeferredPositionRestore && v != null && synchronized(stateLock) { hydrated }) {
        pendingDeferredPositionRestore = false
        val restoredPosMs = synchronized(stateLock) { computeRestoredStartPositionLocked(v) }
        if (restoredPosMs > 0L) {
          p.seekTo(restoredPosMs)
        }
      }
      if (p.playbackState == Player.STATE_ENDED) p.seekTo(0L)
      if (p.playbackState == Player.STATE_IDLE) p.prepare()
      MediaEngineHolder.pause(isForcedExternal = true)
      p.play()
    }
    emitState()
  }

  fun pauseIfPlaying() {
    val hadPendingPrepare = pendingPlaybackPrepareJob?.isActive == true
    pendingPlaybackPrepareJob?.cancel()
    pendingPlaybackPrepareJob = null
    if (hadPendingPrepare) {
      preparationGeneration++
    }
    val p = player ?: run {
      if (hadPendingPrepare) emitState()
      return
    }
    if (p.isPlaying || p.playWhenReady) {
      p.pause()
      val v = currentVideoItem
      if (v != null) {
        val captured = synchronized(stateLock) {
          captureCurrentPositionLocked(p = p, v = v, allowZeroOnUnknownDuration = true)
        }
        if (captured && !isHiddenVideoId(v.id)) {
          appContext?.let { schedulePersistPositions(it, immediate = true) }
        }
      }
      emitState()
    } else if (hadPendingPrepare) {
      emitState()
    }
  }

  fun seekTo(positionMs: Long) {
    pendingDeferredPositionRestore = false
    val p = player
    val v = currentVideoItem
    val rawDur = p?.duration ?: C.TIME_UNSET
    val effectiveDur = if (rawDur != C.TIME_UNSET && rawDur > 0L) rawDur else (v?.durationMs ?: 0L).coerceAtLeast(0L)
    val target = if (effectiveDur > 0L) {
      positionMs.coerceIn(0L, effectiveDur)
    } else {
      positionMs.coerceAtLeast(0L)
    }
    p?.seekTo(target)
    if (v != null && p != null) {
      val recorded = synchronized(stateLock) {
        captureCurrentPositionLocked(
          p = p,
          v = v,
          forcePositionMs = target,
          allowZeroOnUnknownDuration = true,
        )
      }
      if (recorded && !isHiddenVideoId(v.id)) {
        appContext?.let { schedulePersistPositions(it, immediate = false) }
      }
    } else if (v != null) {
      val recorded = synchronized(stateLock) {
        if (!rememberPositions || v.id.isBlank()) false
        else {
          val normalized = normalizePositionForStorage(target, effectiveDur, allowZeroOnUnknownDuration = true)
          if (normalized == null) false
          else {
            sessionDirtyIds.add(v.id)
            lastPositionsMs[v.id] = normalized
            positionDurationsMs[v.id] = effectiveDur
            positionUpdatedAtMs[v.id] = System.currentTimeMillis()
            true
          }
        }
      }
      if (recorded && !isHiddenVideoId(v.id)) {
        appContext?.let { schedulePersistPositions(it, immediate = false) }
      }
    }
    emitState()
  }

  fun seekBy(deltaMs: Long) {
    pendingDeferredPositionRestore = false
    val p = player ?: return
    val v = currentVideoItem
    val rawDur = p.duration
    val effectiveDur = if (rawDur != C.TIME_UNSET && rawDur > 0L) rawDur else (v?.durationMs ?: 0L).coerceAtLeast(0L)
    val target = (p.currentPosition + deltaMs).coerceIn(0L, if (effectiveDur > 0L) effectiveDur else Long.MAX_VALUE)
    p.seekTo(target)
    if (v != null) {
      val recorded = synchronized(stateLock) {
        captureCurrentPositionLocked(
          p = p,
          v = v,
          forcePositionMs = target,
          allowZeroOnUnknownDuration = true,
        )
      }
      if (recorded && !isHiddenVideoId(v.id)) {
        appContext?.let { schedulePersistPositions(it, immediate = false) }
      }
    }
    emitState()
  }

  fun setSpeed(speed: Float) {
    speedBeforeTemporaryBoost = null
    currentSpeed = speed.coerceIn(0.25f, 3.0f)
    player?.setPlaybackSpeed(currentSpeed)
    emitState()
  }

  fun beginTemporarySpeedBoost(boostSpeed: Float = 2.0f) {
    if (speedBeforeTemporaryBoost != null) return
    speedBeforeTemporaryBoost = currentSpeed
    currentSpeed = boostSpeed.coerceIn(0.25f, 3.0f)
    player?.setPlaybackSpeed(currentSpeed)
    emitState()
  }

  fun endTemporarySpeedBoost() {
    val prev = speedBeforeTemporaryBoost ?: return
    speedBeforeTemporaryBoost = null
    currentSpeed = prev
    player?.setPlaybackSpeed(currentSpeed)
    emitState()
  }

  fun toggleRepeatOne() {
    repeatOne = !repeatOne
    player?.repeatMode = if (repeatOne) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
    emitState()
  }

  fun toggleAutoPlayNext() {
    autoPlayNext = !autoPlayNext
    emitState()
  }

  fun setBackgroundPlayEnabled(enabled: Boolean, allowService: Boolean = true) {
    val effectiveAllow = allowService && !currentSessionHiddenVault
    backgroundPlayEnabled = enabled && effectiveAllow
    if (backgroundPlayEnabled) {
      appContext?.let { ensureServiceStarted(it) }
    } else {
      appContext?.let { stopBackgroundServiceAndSession(it) }
    }
    emitState()
  }

  fun setAudioBoostPercent(extraPercent: Int) {
    val clamped = extraPercent.coerceIn(0, 100)
    audioBoostPercent = clamped
    player?.let { attachOrUpdateLoudnessEnhancer(it.audioSessionId) }
    emitState()
  }

  fun selectAudioTrack(groupIndex: Int, trackIndex: Int) {
    val p = player ?: return
    val groups = p.currentTracks.groups
    val target = groups.getOrNull(groupIndex) ?: return
    if (target.type != C.TRACK_TYPE_AUDIO) return
    p.trackSelectionParameters = p.trackSelectionParameters
      .buildUpon()
      .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
      .setOverrideForType(TrackSelectionOverride(target.mediaTrackGroup, trackIndex))
      .build()
    syncTracksFromPlayer(p)
    emitState()
  }

  fun selectSubtitleTrack(groupIndex: Int, trackIndex: Int) {
    val p = player ?: return
    val groups = p.currentTracks.groups
    val target = groups.getOrNull(groupIndex) ?: return
    if (target.type != C.TRACK_TYPE_TEXT) return
    subtitlesDisabled = false
    p.trackSelectionParameters = p.trackSelectionParameters
      .buildUpon()
      .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
      .setOverrideForType(TrackSelectionOverride(target.mediaTrackGroup, trackIndex))
      .build()
    syncTracksFromPlayer(p)
    emitState()
  }

  fun disableSubtitles() {
    subtitlesDisabled = true
    val p = player
    if (p != null) {
      p.trackSelectionParameters = p.trackSelectionParameters
        .buildUpon()
        .clearOverridesOfType(C.TRACK_TYPE_TEXT)
        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        .build()
      syncTracksFromPlayer(p)
    }
    emitState()
  }

  fun addExternalSubtitle(context: Context, subtitleUri: Uri) {
    val ctx = context.applicationContext
    val video = currentVideoItem ?: return
    val p = player ?: return
    val fileName = resolveSubtitleDisplayName(ctx, subtitleUri)
    val mime = resolveSubtitleMimeType(fileName, ctx.contentResolver.getType(subtitleUri))
    val subConfig = MediaItem.SubtitleConfiguration.Builder(subtitleUri)
      .setMimeType(mime)
      .setLanguage("und")
      .setLabel(fileName)
      .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
      .build()

    externalSubtitleConfigs = externalSubtitleConfigs + subConfig
    subtitlesDisabled = false
    p.trackSelectionParameters = p.trackSelectionParameters
      .buildUpon()
      .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
      .build()
    val resumePos = p.currentPosition.coerceAtLeast(0L)
    val wasPlaying = p.isPlaying || p.playWhenReady
    prepareVideoInternal(ctx, video, preservePosition = true, explicitSeekMs = resumePos)
    player?.playWhenReady = wasPlaying
    emitState()
  }

  fun setAbLoopPointA(posMs: Long = (player?.currentPosition ?: 0L)) {
    val safeA = posMs.coerceAtLeast(0L)
    abLoopStartMs = safeA
    val b = abLoopEndMs
    if (b != null && b <= safeA + 300L) {
      abLoopEndMs = null
    }
    emitState()
  }

  fun setAbLoopPointB(posMs: Long = (player?.currentPosition ?: 0L)) {
    val safeB = posMs.coerceAtLeast(0L)
    val a = abLoopStartMs
    if (a == null) {
      abLoopStartMs = 0L
      abLoopEndMs = safeB.coerceAtLeast(500L)
    } else if (safeB > a + 300L) {
      abLoopEndMs = safeB
      player?.seekTo(a)
    }
    emitState()
  }

  fun clearAbLoop() {
    abLoopStartMs = null
    abLoopEndMs = null
    emitState()
  }

  fun startSleepTimer(minutes: Int) {
    if (minutes <= 0) {
      cancelSleepTimer()
      return
    }
    sleepTimerDeadlineMs = System.currentTimeMillis() + minutes * 60_000L
    startTickerIfNeeded()
    emitState()
  }

  fun cancelSleepTimer() {
    sleepTimerDeadlineMs = 0L
    emitState()
  }

  fun stopAndReleaseSession(context: Context) {
    val ctx = context.applicationContext
    appContext = ctx
    pendingPlaybackPrepareJob?.cancel()
    pendingPlaybackPrepareJob = null
    pendingDeferredPositionRestore = false
    preparationGeneration++

    val p = player
    val v = currentVideoItem
    val captured = if (p != null && v != null) {
      synchronized(stateLock) {
        captureCurrentPositionLocked(p = p, v = v, allowZeroOnUnknownDuration = true)
      }
    } else false
    if ((captured && v != null && !isHiddenVideoId(v.id)) || hasPendingPersistChanges()) {
      schedulePersistPositions(ctx, immediate = true)
    }
    flushVideoWatchEvent(v = v, p = p, completed = false)

    mainHandler.removeCallbacks(ticker)
    sleepTimerDeadlineMs = 0L
    speedBeforeTemporaryBoost = null
    backgroundPlayEnabled = false
    currentSessionHiddenVault = false
    abLoopStartMs = null
    abLoopEndMs = null
    externalSubtitleConfigs = emptyList()
    cachedAudioTracks = emptyList()
    cachedSubtitleTracks = emptyList()
    cachedMediaDetails = null
    audioBoostPercent = 0
    releaseLoudnessEnhancer()
    val sessionToRelease = synchronized(sessionLock) {
      val current = mediaSession
      mediaSession = null
      current
    }
    runCatching { ctx.stopService(Intent(ctx, VideoPlaybackService::class.java)) }
    runCatching { sessionToRelease?.release() }
    runCatching {
      player?.stop()
      player?.clearMediaItems()
      player?.release()
    }
    player = null
    _playerFlow.value = null
    currentVideoItem = null
    videoQueue = emptyList()
    currentIndex = -1
    lastErrorMessage = null
    triedFileFallback = false
    emitState()
  }

  internal suspend fun flushAndAwaitForTesting(context: Context? = null) {
    val ctx = (context ?: appContext)?.applicationContext
    if (ctx != null) {
      flushPlaybackPosition(ctx)
    }
    hydrationJob?.join()
    pendingPersistJob?.join()
  }

  internal suspend fun hydrateAndAwaitForTesting(context: Context) {
    ensureHydrated(context)?.join()
  }

  internal fun simulateProcessDeathResetForTesting() {
    mainHandler.removeCallbacks(ticker)
    pendingPlaybackPrepareJob?.cancel()
    pendingPlaybackPrepareJob = null
    pendingDeferredPositionRestore = false
    pendingPersistJob?.cancel()
    pendingPersistJob = null
    hydrationJob?.cancel()
    hydrationJob = null
    hydrationGeneration++
    persistenceGeneration++
    preparationGeneration++
    sleepTimerDeadlineMs = 0L
    speedBeforeTemporaryBoost = null
    backgroundPlayEnabled = false
    abLoopStartMs = null
    abLoopEndMs = null
    externalSubtitleConfigs = emptyList()
    cachedAudioTracks = emptyList()
    cachedSubtitleTracks = emptyList()
    cachedMediaDetails = null
    audioBoostPercent = 0
    releaseLoudnessEnhancer()
    val sessionToRelease = synchronized(sessionLock) {
      val current = mediaSession
      mediaSession = null
      current
    }
    runCatching { sessionToRelease?.release() }
    runCatching {
      player?.stop()
      player?.clearMediaItems()
      player?.release()
    }
    player = null
    _playerFlow.value = null
    currentVideoItem = null
    videoQueue = emptyList()
    currentIndex = -1
    lastErrorMessage = null
    triedFileFallback = false
    synchronized(stateLock) {
      lastPositionsMs.clear()
      positionDurationsMs.clear()
      positionUpdatedAtMs.clear()
      sessionDirtyIds.clear()
      hiddenSessionVideoIds.clear()
      knownHiddenVideoIds = emptySet()
      currentSessionHiddenVault = false
      rememberPositions = true
      hydrated = false
      lastPersistedPositions = emptyMap()
      lastCheckpointElapsedMs = 0L
    }
    emitState()
  }

  private fun isHiddenVideoId(
    videoId: String,
    explicitHidden: Boolean = currentSessionHiddenVault,
  ): Boolean {
    if (explicitHidden) return true
    return synchronized(stateLock) {
      videoId in hiddenSessionVideoIds || videoId in knownHiddenVideoIds
    }
  }

  private fun beginVideoWatchIfNonHidden(v: VideoItem?) {
    if (v == null || isHiddenVideoId(v.id)) {
      activeVideoWatchId = null
      activeVideoWatchStartWallMs = 0L
      activeVideoWatchAccumMs = 0L
      return
    }
    val now = System.currentTimeMillis()
    if (activeVideoWatchId != v.id) {
      activeVideoWatchId = v.id
      activeVideoWatchAccumMs = 0L
      activeVideoWatchStartWallMs = now
    } else if (activeVideoWatchStartWallMs == 0L) {
      activeVideoWatchStartWallMs = now
    }
  }

  private fun flushVideoWatchEvent(v: VideoItem?, p: ExoPlayer?, completed: Boolean) {
    if (v == null || isHiddenVideoId(v.id) || currentSessionHiddenVault) {
      activeVideoWatchId = null
      activeVideoWatchStartWallMs = 0L
      activeVideoWatchAccumMs = 0L
      return
    }
    val now = System.currentTimeMillis()
    val slice = if (activeVideoWatchId == v.id && activeVideoWatchStartWallMs > 0L) {
      (now - activeVideoWatchStartWallMs).coerceAtLeast(0L)
    } else 0L
    val watchedMs = (activeVideoWatchAccumMs + slice).coerceAtLeast(0L)
    activeVideoWatchId = null
    activeVideoWatchStartWallMs = 0L
    activeVideoWatchAccumMs = 0L
    if (watchedMs >= 3000L || completed) {
      val rawDur = p?.duration ?: C.TIME_UNSET
      val durMs = if (rawDur != C.TIME_UNSET && rawDur > 0L) rawDur else v.durationMs.coerceAtLeast(0L)
      SonvaEventBus.emit(
        SonvaDomainEvent.VideoSessionRecorded(
          videoId = v.id,
          title = v.displayTitle,
          watchedMs = watchedMs,
          durationMs = durMs,
          completed = completed,
          bucketName = v.bucketName,
          timestampMs = now,
        )
      )
    }
  }

  private fun flushOutgoingBeforeQueueSwitch(ctx: Context) {
    val p = player ?: return
    val v = currentVideoItem ?: return
    val captured = synchronized(stateLock) {
      captureCurrentPositionLocked(p = p, v = v, allowZeroOnUnknownDuration = true)
    }
    if (captured && !isHiddenVideoId(v.id)) {
      schedulePersistPositions(ctx, immediate = true)
    }
    flushVideoWatchEvent(v = v, p = p, completed = false)
  }

  private fun normalizePositionForStorage(
    posMs: Long,
    durationMs: Long,
    allowZeroOnUnknownDuration: Boolean,
  ): Long? {
    val safePos = posMs.coerceAtLeast(0L)
    if (durationMs <= 0L) {
      return when {
        safePos > 0L -> safePos
        allowZeroOnUnknownDuration -> 0L
        else -> null
      }
    }
    if (durationMs < MIN_TRACKABLE_DURATION_MS) {
      return 0L
    }
    val nearEndMs = if (durationMs >= 10_000L) {
      NEAR_END_THRESHOLD_MS
    } else {
      (durationMs / 10L).coerceAtLeast(500L)
    }
    return if (safePos >= durationMs - nearEndMs) {
      0L
    } else {
      safePos.coerceIn(0L, durationMs)
    }
  }

  private fun computeRestoredStartPositionLocked(video: VideoItem): Long {
    if (!rememberPositions || video.id.isBlank()) return 0L
    val raw = lastPositionsMs[video.id]?.coerceAtLeast(0L) ?: 0L
    if (raw <= 0L) return 0L
    val dur = video.durationMs.coerceAtLeast(0L)
    if (dur <= 0L) return raw
    if (dur < MIN_TRACKABLE_DURATION_MS) return 0L
    val nearEndMs = if (dur >= 10_000L) {
      NEAR_END_THRESHOLD_MS
    } else {
      (dur / 10L).coerceAtLeast(500L)
    }
    return if (raw >= dur - nearEndMs) 0L else raw.coerceIn(0L, dur)
  }

  private fun captureCurrentPositionLocked(
    p: ExoPlayer,
    v: VideoItem,
    forcePositionMs: Long? = null,
    allowZeroOnUnknownDuration: Boolean = false,
  ): Boolean {
    if (!rememberPositions || v.id.isBlank()) return false
    val rawPos = forcePositionMs ?: p.currentPosition.coerceAtLeast(0L)
    val rawDur = p.duration
    val effectiveDur = if (rawDur != C.TIME_UNSET && rawDur > 0L) rawDur else v.durationMs.coerceAtLeast(0L)

    if (forcePositionMs == null && rawPos == 0L && p.playbackState != Player.STATE_ENDED) {
      if (pendingDeferredPositionRestore) {
        return false
      }
      val hasExisting = (lastPositionsMs[v.id] ?: 0L) > 0L
      if (hasExisting && (lastErrorMessage != null || p.playbackState == Player.STATE_IDLE || p.playbackState == Player.STATE_BUFFERING)) {
        return false
      }
    }

    val normalized = if (p.playbackState == Player.STATE_ENDED && forcePositionMs == null) {
      0L
    } else {
      normalizePositionForStorage(
        posMs = rawPos,
        durationMs = effectiveDur,
        allowZeroOnUnknownDuration = allowZeroOnUnknownDuration,
      )
    } ?: return false

    sessionDirtyIds.add(v.id)
    lastPositionsMs[v.id] = normalized
    positionDurationsMs[v.id] = effectiveDur
    positionUpdatedAtMs[v.id] = System.currentTimeMillis()
    return true
  }

  private fun buildPersistableSnapshotLocked(): Map<String, VideoPlaybackPositionEntry> {
    if (!rememberPositions) return emptyMap()
    val result = LinkedHashMap<String, VideoPlaybackPositionEntry>()
    lastPositionsMs.forEach { (id, pos) ->
      if (id.isNotBlank() && id !in hiddenSessionVideoIds && id !in knownHiddenVideoIds && pos > 0L) {
        result[id] = VideoPlaybackPositionEntry(
          positionMs = pos,
          durationMs = (positionDurationsMs[id] ?: 0L).coerceAtLeast(0L),
          updatedAtMs = (positionUpdatedAtMs[id] ?: 0L).coerceAtLeast(0L),
        )
      }
    }
    return result
  }

  private fun hasPendingPersistChanges(): Boolean {
    return synchronized(stateLock) {
      if (!rememberPositions) false
      else {
        val currentMap = buildPersistableSnapshotLocked().mapValues { it.value.positionMs }
        currentMap != lastPersistedPositions
      }
    }
  }

  private fun schedulePersistPositions(context: Context, immediate: Boolean) {
    val ctx = context.applicationContext
    val shouldSchedule = synchronized(stateLock) {
      rememberPositions
    }
    if (!shouldSchedule) return

    val gen = synchronized(stateLock) { persistenceGeneration }
    pendingPersistJob?.cancel()
    val delayMs = if (immediate) 0L else SEEK_PERSIST_DEBOUNCE_MS
    pendingPersistJob = persistenceScope.launch {
      if (delayMs > 0L) {
        delay(delayMs)
      }
      withContext(NonCancellable) {
        persistenceMutex.withLock {
          val snapshotToWrite = synchronized(stateLock) {
            if (gen != persistenceGeneration || !rememberPositions) null
            else buildPersistableSnapshotLocked()
          } ?: return@withLock

          val compactPositions = snapshotToWrite.mapValues { it.value.positionMs }
          val changed = synchronized(stateLock) {
            compactPositions != lastPersistedPositions
          }
          if (!changed) return@withLock

          UserPreferencesRepository.getInstance(ctx).saveVideoPlaybackPositionsSnapshot(snapshotToWrite)
          synchronized(stateLock) {
            if (gen == persistenceGeneration && rememberPositions) {
              lastPersistedPositions = compactPositions
            }
          }
        }
      }
    }
  }

  @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
  private fun attachOrUpdateLoudnessEnhancer(sessionId: Int) {
    if (sessionId == C.AUDIO_SESSION_ID_UNSET || sessionId <= 0) return
    if (audioBoostPercent <= 0) {
      runCatching {
        loudnessEnhancer?.enabled = false
      }
      return
    }
    runCatching {
      if (loudnessEnhancer == null || loudnessSessionId != sessionId) {
        loudnessEnhancer?.release()
        loudnessEnhancer = LoudnessEnhancer(sessionId)
        loudnessSessionId = sessionId
      }
      // Map extra 0..100% boost to 0..1200 millibels (+12 dB smooth ceiling)
      val gainMb = (audioBoostPercent.coerceIn(0, 100) * 12)
      loudnessEnhancer?.setTargetGain(gainMb)
      loudnessEnhancer?.enabled = true
    }
  }

  private fun releaseLoudnessEnhancer() {
    runCatching { loudnessEnhancer?.release() }
    loudnessEnhancer = null
    loudnessSessionId = C.AUDIO_SESSION_ID_UNSET
  }

  @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
  private fun syncTracksFromPlayer(p: ExoPlayer) {
    val groups = p.currentTracks.groups
    val audios = mutableListOf<VideoAudioTrackOption>()
    val subs = mutableListOf<VideoSubtitleTrackOption>()
    var videoWidth = currentVideoItem?.width ?: 0
    var videoHeight = currentVideoItem?.height ?: 0
    var videoFps = 0f
    var videoCodec: String? = null
    var audioCodec: String? = null
    var bitrateBps = 0

    groups.forEachIndexed { groupIdx, group ->
      when (group.type) {
        C.TRACK_TYPE_VIDEO -> {
          for (i in 0 until group.length) {
            if (group.isTrackSelected(i) || videoCodec == null) {
              val fmt = group.getTrackFormat(i)
              if (fmt.width > 0) videoWidth = fmt.width
              if (fmt.height > 0) videoHeight = fmt.height
              if (fmt.frameRate > 0f) videoFps = fmt.frameRate
              videoCodec = fmt.codecs ?: fmt.sampleMimeType
              if (fmt.bitrate > 0) bitrateBps = fmt.bitrate
            }
          }
        }
        C.TRACK_TYPE_AUDIO -> {
          for (i in 0 until group.length) {
            val fmt = group.getTrackFormat(i)
            val isSel = group.isTrackSelected(i)
            if (isSel && audioCodec == null) {
              audioCodec = fmt.codecs ?: fmt.sampleMimeType
            }
            val langName = fmt.language?.let { code ->
              val locale = Locale.forLanguageTag(code)
              locale.displayLanguage.takeIf { it.isNotBlank() && it != code } ?: code.uppercase(Locale.US)
            }
            val chLabel = when (fmt.channelCount) {
              1 -> "Mono"
              2 -> "Stereo"
              6 -> "5.1"
              8 -> "7.1"
              else -> if (fmt.channelCount > 0) "${fmt.channelCount}ch" else ""
            }
            val baseLabel = listOfNotNull(
              fmt.label?.takeIf { it.isNotBlank() },
              langName,
              chLabel.takeIf { it.isNotBlank() },
            ).distinct().joinToString(" • ").ifBlank { "Track ${audios.size + 1}" }

            audios += VideoAudioTrackOption(
              groupIndex = groupIdx,
              trackIndex = i,
              label = baseLabel,
              language = fmt.language,
              channelCount = fmt.channelCount,
              sampleRateHz = fmt.sampleRate,
              selected = isSel,
            )
          }
        }
        C.TRACK_TYPE_TEXT -> {
          for (i in 0 until group.length) {
            val fmt = group.getTrackFormat(i)
            val langName = fmt.language?.let { code ->
              if (code == "und") null
              else Locale.forLanguageTag(code).displayLanguage.takeIf { it.isNotBlank() } ?: code.uppercase(Locale.US)
            }
            val label = listOfNotNull(
              fmt.label?.takeIf { it.isNotBlank() },
              langName,
            ).distinct().joinToString(" • ").ifBlank { "Subtitle ${subs.size + 1}" }
            subs += VideoSubtitleTrackOption(
              groupIndex = groupIdx,
              trackIndex = i,
              label = label,
              language = fmt.language,
              selected = !subtitlesDisabled && group.isTrackSelected(i),
            )
          }
        }
      }
    }

    cachedAudioTracks = audios
    cachedSubtitleTracks = subs
    cachedMediaDetails = if (videoWidth > 0 || videoCodec != null || audioCodec != null) {
      VideoMediaDetails(
        width = videoWidth,
        height = videoHeight,
        frameRate = videoFps,
        videoCodec = videoCodec,
        audioCodec = audioCodec,
        bitrateBps = bitrateBps,
      )
    } else null
  }

  private fun resolveSubtitleDisplayName(context: Context, uri: Uri): String {
    runCatching {
      context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) {
          val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
          if (idx >= 0) {
            val name = c.getString(idx)
            if (!name.isNullOrBlank()) return name
          }
        }
      }
    }
    return uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { "External Subtitle" } ?: "External Subtitle"
  }

  private fun resolveSubtitleMimeType(fileName: String, contentMime: String?): String {
    val lower = fileName.lowercase(Locale.US)
    return when {
      lower.endsWith(".vtt") || contentMime == MimeTypes.TEXT_VTT -> MimeTypes.TEXT_VTT
      lower.endsWith(".ssa") || lower.endsWith(".ass") || contentMime == MimeTypes.TEXT_SSA -> MimeTypes.TEXT_SSA
      lower.endsWith(".ttml") || lower.endsWith(".xml") || contentMime == MimeTypes.APPLICATION_TTML -> MimeTypes.APPLICATION_TTML
      else -> MimeTypes.APPLICATION_SUBRIP
    }
  }

  fun emitState() {
    val p = player
    val rawDur = p?.duration ?: C.TIME_UNSET
    val duration = if (rawDur == C.TIME_UNSET || rawDur < 0L) {
      currentVideoItem?.durationMs ?: 0L
    } else {
      rawDur
    }
    val remainingSleep = if (sleepTimerDeadlineMs > 0L) {
      (sleepTimerDeadlineMs - System.currentTimeMillis()).coerceAtLeast(0L)
    } else 0L

    _state.value = VideoPlaybackSnapshot(
      currentVideo = currentVideoItem,
      playing = p?.isPlaying ?: false,
      positionMs = (p?.currentPosition ?: 0L).coerceAtLeast(0L),
      durationMs = duration.coerceAtLeast(0L),
      bufferedPositionMs = (p?.bufferedPosition ?: 0L).coerceAtLeast(0L),
      speed = currentSpeed,
      isTemporarySpeedBoost = speedBeforeTemporaryBoost != null,
      repeatOne = repeatOne,
      autoPlayNext = autoPlayNext,
      backgroundPlayEnabled = backgroundPlayEnabled,
      queue = videoQueue,
      currentIndex = currentIndex,
      audioBoostPercent = audioBoostPercent,
      audioTracks = cachedAudioTracks,
      subtitleTracks = cachedSubtitleTracks,
      subtitlesDisabled = subtitlesDisabled,
      mediaDetails = cachedMediaDetails,
      abLoopStartMs = abLoopStartMs,
      abLoopEndMs = abLoopEndMs,
      sleepTimerRemainingMs = remainingSleep,
      isEnded = p?.playbackState == Player.STATE_ENDED,
      isBuffering = p?.playbackState == Player.STATE_BUFFERING,
      errorMessage = lastErrorMessage,
    )
  }
}
