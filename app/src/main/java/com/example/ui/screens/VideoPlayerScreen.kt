package com.example.ui.screens

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Context
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.util.Rational
import android.view.LayoutInflater
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.util.Consumer
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import com.example.R
import com.example.data.model.VideoItem
import com.example.playback.VideoPlaybackEngine
import com.example.playback.VideoPlaybackSnapshot
import com.example.ui.components.SonvaConcavePlayPauseButton
import com.example.ui.components.findActivity
import com.example.ui.components.formatDurationMs
import com.example.ui.i18n.LocalSonvaStrings
import com.example.ui.theme.LocalSonvaGlass
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

@OptIn(UnstableApi::class)
@Composable
fun VideoPlayerScreen(
  video: VideoItem?,
  videoState: VideoPlaybackSnapshot,
  onStartVideo: (VideoItem) -> Unit,
  onTogglePlayPause: () -> Unit,
  onSeekTo: (Long) -> Unit,
  onSeekBy: (Long) -> Unit,
  onSetSpeed: (Float) -> Unit,
  onToggleRepeat: () -> Unit,
  onBack: () -> Unit,
  onNextVideo: () -> Unit = {},
  onPreviousVideo: () -> Unit = {},
  onPlayQueueIndex: (Int) -> Unit = {},
  onBeginTempBoost: () -> Unit = {},
  onEndTempBoost: () -> Unit = {},
  onToggleAutoPlayNext: () -> Unit = {},
  onSetBackgroundPlay: (Boolean) -> Unit = {},
  onSetAudioBoostPercent: (Int) -> Unit = {},
  onSelectAudioTrack: (Int, Int) -> Unit = { _, _ -> },
  onSelectSubtitleTrack: (Int, Int) -> Unit = { _, _ -> },
  onDisableSubtitles: () -> Unit = {},
  onAddExternalSubtitle: (Uri) -> Unit = {},
  onSetPointA: () -> Unit = {},
  onSetPointB: () -> Unit = {},
  onClearAbLoop: () -> Unit = {},
  onStartSleepTimer: (Int) -> Unit = {},
  onCancelSleepTimer: () -> Unit = {},
  fromHiddenVault: Boolean = false,
  manageFlagSecureLocally: Boolean = true,
  manageOrientationLocally: Boolean = true,
  isLandscapeOverride: Boolean? = null,
  onLandscapeChanged: ((Boolean) -> Unit)? = null,
  onRetryVideo: ((VideoItem) -> Unit)? = null,
  defaultResizeIndex: Int = 0,
  autoRotateFullscreen: Boolean = false,
) {
  val context = LocalContext.current
  val activity = remember(context) { context.findActivity() }
  val view = LocalView.current
  val strings = LocalSonvaStrings.current
  val glass = LocalSonvaGlass.current
  val accent = MaterialTheme.colorScheme.primary
  val chrome = remember(glass.themeMode, accent) { resolveVideoChromePalette(glass, accent) }
  val activePlayer by VideoPlaybackEngine.playerFlow.collectAsStateWithLifecycle()
  val inPipMode = rememberIsInPipMode(activity)

  if (manageFlagSecureLocally && fromHiddenVault) {
    FlagSecureEffect(enabled = true, manageStandalone = true)
  }

  val subtitlePickerLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.OpenDocument(),
  ) { uri ->
    if (uri != null) {
      onAddExternalSubtitle(uri)
    }
  }

  var showControls by remember { mutableStateOf(true) }
  var isLocked by remember { mutableStateOf(false) }
  var showUnlockPill by remember { mutableStateOf(false) }
  var localLandscape by remember { mutableStateOf(autoRotateFullscreen) }
  LaunchedEffect(autoRotateFullscreen, isLandscapeOverride) {
    if (isLandscapeOverride == null) {
      localLandscape = autoRotateFullscreen
    }
  }
  val isLandscape = if (!manageOrientationLocally && isLandscapeOverride != null) {
    isLandscapeOverride
  } else {
    localLandscape
  }
  var showSpeedMenu by remember { mutableStateOf(false) }
  var showTracksSheet by remember { mutableStateOf(false) }
  var showProToolsSheet by remember { mutableStateOf(false) }
  var showQueueSheet by remember { mutableStateOf(false) }
  var showRemainingTime by remember { mutableStateOf(false) }
  var nightModeEnabled by remember { mutableStateOf(false) }
  var mirrorEnabled by remember { mutableStateOf(false) }
  var zoomScale by remember { mutableFloatStateOf(1f) }

  var resizeOption by remember(defaultResizeIndex) {
    mutableStateOf(VideoResizeOption.entries.getOrElse(defaultResizeIndex) { VideoResizeOption.FIT })
  }
  var isMuted by remember { mutableStateOf(false) }

  // Gesture HUDs
  var doubleTapSide by remember { mutableStateOf<VideoDoubleTapSide?>(null) }
  var doubleTapCounter by remember { mutableIntStateOf(0) }
  var infoBannerLabel by remember { mutableStateOf<String?>(null) }
  var infoBannerCounter by remember { mutableIntStateOf(0) }

  // Horizontal scrub state
  var isHorizontalScrubbing by remember { mutableStateOf(false) }
  var scrubStartMs by remember { mutableLongStateOf(0L) }
  var scrubPreviewMs by remember { mutableLongStateOf(0L) }

  val audioManager = remember(context) {
    context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
  }
  val maxVolume = remember(audioManager) {
    (audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 15).coerceAtLeast(1)
  }
  var gestureVolumeFrac by remember {
    mutableFloatStateOf(
      ((audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: maxVolume).toFloat() / maxVolume.toFloat())
        .coerceIn(0f, 1f) + (videoState.audioBoostPercent / 100f),
    )
  }
  val initialWindowBrightness = remember(activity) {
    val cur = activity?.window?.attributes?.screenBrightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
    if (cur in 0f..1f) cur else 0.55f
  }
  var gestureBrightnessFrac by remember { mutableFloatStateOf(initialWindowBrightness) }
  var activeHudKind by remember { mutableStateOf<VideoVerticalHudKind?>(null) }

  BackHandler {
    when {
      isLocked -> {
        isLocked = false
        showControls = true
      }
      zoomScale > 1.05f -> zoomScale = 1f
      else -> onBack()
    }
  }

  LaunchedEffect(video?.id) {
    if (video != null && (videoState.currentVideo?.id != video.id || activePlayer == null)) {
      onStartVideo(video)
    }
  }

  LaunchedEffect(manageOrientationLocally, autoRotateFullscreen, video?.id) {
    if (manageOrientationLocally && autoRotateFullscreen && video != null) {
      localLandscape = true
      activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    }
  }

  LaunchedEffect(activePlayer, isMuted) {
    activePlayer?.volume = if (isMuted) 0f else 1f
  }

  // Immersive sticky system bars during video playback
  LaunchedEffect(showControls, isLocked, isLandscape, inPipMode) {
    val window = activity?.window ?: return@LaunchedEffect
    val controller = WindowCompat.getInsetsController(window, view)
    controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    if (!showControls || isLocked || isLandscape || inPipMode) {
      controller.hide(WindowInsetsCompat.Type.systemBars())
    } else {
      controller.show(WindowInsetsCompat.Type.systemBars())
    }
  }

  LaunchedEffect(showControls, videoState.playing, showSpeedMenu, showTracksSheet, showProToolsSheet, showQueueSheet, isLocked) {
    if (showControls && videoState.playing && !showSpeedMenu && !showTracksSheet && !showProToolsSheet && !showQueueSheet && !isLocked) {
      delay(4000L)
      showControls = false
    }
  }

  LaunchedEffect(showUnlockPill, isLocked) {
    if (showUnlockPill && isLocked) {
      delay(2400L)
      showUnlockPill = false
    }
  }

  LaunchedEffect(doubleTapCounter) {
    if (doubleTapCounter > 0) {
      delay(750L)
      doubleTapSide = null
    }
  }

  LaunchedEffect(infoBannerCounter) {
    if (infoBannerCounter > 0) {
      delay(1400L)
      infoBannerLabel = null
    }
  }

  DisposableEffect(manageOrientationLocally) {
    val prevBrightness = activity?.window?.attributes?.screenBrightness
    onDispose {
      if (manageOrientationLocally) {
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
      }
      if (activity != null) {
        runCatching {
          val controller = WindowCompat.getInsetsController(activity.window, view)
          controller.show(WindowInsetsCompat.Type.systemBars())
        }
        if (prevBrightness != null) {
          runCatching {
            val lp = activity.window.attributes
            lp.screenBrightness = prevBrightness
            activity.window.attributes = lp
          }
        }
      }
      activePlayer?.volume = 1f
    }
  }

  if (video == null) {
    VideoEmptyStateBox(onBack = onBack, emptyText = strings.noVideosFound)
    return
  }

  val activeVideo = videoState.currentVideo ?: video
  val effectiveScaleX = zoomScale * (if (mirrorEnabled) -1f else 1f)

  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(Color.Black)
      .testTag("video_player_root")
      .playitSurfaceGestures(
        isLocked = isLocked || inPipMode,
        durationMs = videoState.durationMs,
        currentPositionMs = videoState.positionMs,
        onTap = {
          if (isLocked) {
            showUnlockPill = !showUnlockPill
          } else {
            showControls = !showControls
          }
        },
        onDoubleTapSide = { side ->
          when (side) {
            VideoDoubleTapSide.LEFT -> {
              onSeekBy(-10_000L)
              doubleTapSide = VideoDoubleTapSide.LEFT
              doubleTapCounter++
            }
            VideoDoubleTapSide.RIGHT -> {
              onSeekBy(10_000L)
              doubleTapSide = VideoDoubleTapSide.RIGHT
              doubleTapCounter++
            }
            null -> onTogglePlayPause()
          }
        },
        onBeginTempBoost = onBeginTempBoost,
        onEndTempBoost = onEndTempBoost,
        onPinchZoom = { ratio ->
          zoomScale = (zoomScale * ratio).coerceIn(1.0f, 3.0f)
        },
        onBrightnessDelta = { delta ->
          activeHudKind = VideoVerticalHudKind.BRIGHTNESS
          val next = (gestureBrightnessFrac + delta).coerceIn(0.05f, 1f)
          gestureBrightnessFrac = next
          activity?.window?.let { win ->
            val lp = win.attributes
            lp.screenBrightness = next
            win.attributes = lp
          }
        },
        onVolumeDelta = { delta ->
          activeHudKind = VideoVerticalHudKind.VOLUME
          val next = (gestureVolumeFrac + delta).coerceIn(0f, 2f)
          gestureVolumeFrac = next
          if (next <= 1.0f) {
            val targetVol = (next * maxVolume).roundToInt().coerceIn(0, maxVolume)
            runCatching { audioManager?.setStreamVolume(AudioManager.STREAM_MUSIC, targetVol, 0) }
            if (videoState.audioBoostPercent > 0) onSetAudioBoostPercent(0)
            if (targetVol > 0 && isMuted) isMuted = false
          } else {
            runCatching { audioManager?.setStreamVolume(AudioManager.STREAM_MUSIC, maxVolume, 0) }
            if (isMuted) isMuted = false
            val extraPct = ((next - 1.0f) * 100f).roundToInt().coerceIn(0, 100)
            onSetAudioBoostPercent(extraPct)
          }
        },
        onVerticalHudEnd = { activeHudKind = null },
        onHorizontalScrubStart = {
          isHorizontalScrubbing = true
          scrubStartMs = videoState.positionMs.coerceAtLeast(0L)
          scrubPreviewMs = scrubStartMs
        },
        onHorizontalScrubDeltaMs = { deltaMs ->
          val dur = videoState.durationMs.coerceAtLeast(0L)
          scrubPreviewMs = (scrubPreviewMs + deltaMs).coerceIn(0L, if (dur > 0L) dur else Long.MAX_VALUE)
        },
        onHorizontalScrubCommit = {
          if (isHorizontalScrubbing) {
            onSeekTo(scrubPreviewMs)
            isHorizontalScrubbing = false
          }
        },
      ),
  ) {
    AndroidView(
      factory = { ctx ->
        val inflated = runCatching {
          LayoutInflater.from(ctx).inflate(R.layout.view_sonva_player, FrameLayout(ctx), false) as PlayerView
        }.getOrElse {
          PlayerView(ctx)
        }
        inflated.apply {
          useController = false
          keepScreenOn = true
          this.resizeMode = resizeOption.resizeMode
          player = activePlayer
        }
      },
      update = { view ->
        if (view.player !== activePlayer) {
          view.player = activePlayer
        }
        if (view.resizeMode != resizeOption.resizeMode) {
          view.resizeMode = resizeOption.resizeMode
        }
      },
      onRelease = { view ->
        view.player = null
      },
      modifier = Modifier
        .fillMaxSize()
        .graphicsLayer {
          scaleX = effectiveScaleX
          scaleY = zoomScale
        },
    )

    // Night Eye-Care Warm Filter Overlay
    if (nightModeEnabled) {
      Box(
        modifier = Modifier
          .fillMaxSize()
          .background(Color(0xFF281400).copy(alpha = 0.28f)),
      )
    }

    if (videoState.isBuffering && videoState.errorMessage == null && !inPipMode) {
      CircularProgressIndicator(
        color = accent,
        modifier = Modifier
          .align(Alignment.Center)
          .size(46.dp),
      )
    }

    if (!inPipMode) {
      PlayitDoubleTapFeedbackLayer(side = doubleTapSide, chrome = chrome, accent = accent)

      PlayitVerticalMeterHud(
        kind = activeHudKind,
        fraction = if (activeHudKind == VideoVerticalHudKind.BRIGHTNESS) gestureBrightnessFrac else gestureVolumeFrac,
        strings = strings,
        chrome = chrome,
        accent = accent,
        modifier = Modifier.align(Alignment.Center),
      )

      PlayitHorizontalSeekHud(
        visible = isHorizontalScrubbing,
        previewPositionMs = scrubPreviewMs,
        durationMs = videoState.durationMs,
        deltaMs = scrubPreviewMs - scrubStartMs,
        chrome = chrome,
        accent = accent,
        modifier = Modifier.align(Alignment.Center),
      )

      PlayitTempBoostPill(
        visible = videoState.isTemporarySpeedBoost,
        label = strings.videoTempBoostLabel,
        chrome = chrome,
        accent = accent,
        modifier = Modifier.align(Alignment.TopCenter),
      )

      AnimatedVisibility(
        visible = infoBannerLabel != null && activeHudKind == null && !isHorizontalScrubbing,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = Modifier
          .align(Alignment.TopCenter)
          .safeDrawingPadding()
          .padding(top = 74.dp),
      ) {
        Surface(
          shape = RoundedCornerShape(50),
          color = chrome.panelFill,
          border = BorderStroke(1.dp, chrome.border),
        ) {
          Text(
            text = infoBannerLabel.orEmpty(),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = accent,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
          )
        }
      }

      if (zoomScale > 1.05f && !isLocked) {
        PlayitZoomResetChip(
          zoomScale = zoomScale,
          strings = strings,
          chrome = chrome,
          accent = accent,
          onReset = { zoomScale = 1f },
          modifier = Modifier.align(Alignment.TopCenter),
        )
      }

      if (videoState.errorMessage != null) {
        VideoErrorOverlay(
          errorTitle = strings.videoErrorMsg,
          errorDetail = videoState.errorMessage.orEmpty(),
          retryLabel = strings.retryBtn,
          chrome = chrome,
          accent = accent,
          onRetry = { (onRetryVideo ?: onStartVideo)(video) },
          modifier = Modifier.align(Alignment.Center),
        )
      }

      // Locked Screen Unlock Pill
      AnimatedVisibility(
        visible = isLocked && showUnlockPill,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = Modifier
          .align(Alignment.BottomCenter)
          .safeDrawingPadding()
          .padding(bottom = 28.dp),
      ) {
        Surface(
          shape = RoundedCornerShape(50),
          color = chrome.panelFill,
          border = BorderStroke(1.dp, accent.copy(alpha = 0.55f)),
          onClick = {
            isLocked = false
            showUnlockPill = false
            showControls = true
          },
          modifier = Modifier.testTag("video_unlock_button"),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Icon(Icons.Rounded.LockOpen, contentDescription = strings.videoTapToUnlock, tint = accent, modifier = Modifier.size(20.dp))
            Text(
              text = "${strings.videoScreenLocked} • ${strings.videoTapToUnlock}",
              style = MaterialTheme.typography.labelLarge,
              color = chrome.textPrimary,
              fontWeight = FontWeight.SemiBold,
            )
          }
        }
      }

      // Full Interactive PLAYit Overlay Controls
      AnimatedVisibility(
        visible = showControls && !isLocked,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = Modifier.fillMaxSize(),
      ) {
        Box(modifier = Modifier.fillMaxSize()) {
          Box(
            modifier = Modifier
              .fillMaxWidth()
              .height(140.dp)
              .align(Alignment.TopCenter)
              .background(Brush.verticalGradient(listOf(chrome.topScrim, Color.Transparent))),
          )
          Box(
            modifier = Modifier
              .fillMaxWidth()
              .height(180.dp)
              .align(Alignment.BottomCenter)
              .background(Brush.verticalGradient(listOf(Color.Transparent, chrome.bottomScrim))),
          )

          Box(
            modifier = Modifier
              .fillMaxSize()
              .safeDrawingPadding()
              .padding(horizontal = 10.dp, vertical = 8.dp),
          ) {
            // Top Bar: Back, Title + Meta, Audio/CC, Background Play, More Tools
            Surface(
              shape = RoundedCornerShape(20.dp),
              color = chrome.panelFill,
              border = BorderStroke(1.dp, chrome.border),
              modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter),
            ) {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                IconButton(
                  onClick = onBack,
                  modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .testTag("video_back_button"),
                ) {
                  Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                    contentDescription = stringResource(R.string.cd_back),
                    tint = chrome.textPrimary,
                    modifier = Modifier.size(28.dp),
                  )
                }

                Column(
                  modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 4.dp),
                ) {
                  Text(
                    text = activeVideo.displayTitle,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = chrome.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                  val queueMeta = if (videoState.queue.size > 1 && videoState.currentIndex >= 0) {
                    "${videoState.currentIndex + 1}/${videoState.queue.size}"
                  } else null
                  val meta = listOfNotNull(
                    activeVideo.resolutionLabel.takeIf { it.isNotBlank() },
                    queueMeta,
                    if (videoState.abLoopStartMs != null && videoState.abLoopEndMs != null) "A-B" else null,
                    if (videoState.sleepTimerRemainingMs > 0L) formatDurationMs(videoState.sleepTimerRemainingMs) else null,
                  ).joinToString(" • ")
                  if (meta.isNotBlank()) {
                    Text(
                      text = meta,
                      style = MaterialTheme.typography.labelSmall,
                      color = chrome.textSecondary,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                  }
                }

                IconButton(
                  onClick = { showTracksSheet = true },
                  modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .testTag("video_tracks_button"),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.Subtitles,
                    contentDescription = strings.videoAudioSubtitlesTitle,
                    tint = if (videoState.subtitleTracks.any { it.selected }) accent else chrome.textPrimary,
                  )
                }

                if (!fromHiddenVault) {
                  IconButton(
                    onClick = {
                      val nextBg = !videoState.backgroundPlayEnabled
                      onSetBackgroundPlay(nextBg)
                      infoBannerLabel = if (nextBg) strings.videoBackgroundPlayOn else strings.videoBackgroundPlayOff
                      infoBannerCounter++
                    },
                    modifier = Modifier
                      .size(48.dp)
                      .clip(CircleShape)
                      .testTag("video_background_play_button"),
                  ) {
                    Icon(
                      imageVector = Icons.Rounded.Headphones,
                      contentDescription = strings.videoBackgroundPlayLabel,
                      tint = if (videoState.backgroundPlayEnabled) accent else chrome.textPrimary,
                    )
                  }
                }

                IconButton(
                  onClick = { showProToolsSheet = true },
                  modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .testTag("video_more_button"),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = strings.videoProToolsTitle,
                    tint = chrome.textPrimary,
                  )
                }
              }
            }

            // Left Edge Floating Quick Rail (Lock, Repeat, PiP, Queue)
            Surface(
              shape = RoundedCornerShape(24.dp),
              color = chrome.panelFill,
              border = BorderStroke(1.dp, chrome.border),
              modifier = Modifier.align(Alignment.CenterStart),
            ) {
              Column(
                modifier = Modifier.padding(vertical = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
              ) {
                IconButton(
                  onClick = {
                    isLocked = true
                    showControls = false
                    showUnlockPill = true
                  },
                  modifier = Modifier
                    .size(48.dp)
                    .testTag("video_lock_button"),
                ) {
                  Icon(Icons.Rounded.Lock, contentDescription = strings.videoScreenLocked, tint = chrome.textPrimary, modifier = Modifier.size(20.dp))
                }
                IconButton(
                  onClick = onToggleRepeat,
                  modifier = Modifier
                    .size(48.dp)
                    .testTag("video_repeat_button"),
                ) {
                  Icon(
                    imageVector = if (videoState.repeatOne) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                    contentDescription = strings.repeatOne,
                    tint = if (videoState.repeatOne) accent else chrome.textPrimary,
                    modifier = Modifier.size(20.dp),
                  )
                }
                if (!fromHiddenVault && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                  IconButton(
                    onClick = {
                      enterVideoPipMode(
                        activity = activity,
                        width = videoState.mediaDetails?.width ?: activeVideo.width,
                        height = videoState.mediaDetails?.height ?: activeVideo.height,
                      )
                    },
                    modifier = Modifier
                      .size(48.dp)
                      .testTag("video_pip_button"),
                  ) {
                    Icon(Icons.Rounded.PictureInPictureAlt, contentDescription = strings.videoPipLabel, tint = chrome.textPrimary, modifier = Modifier.size(20.dp))
                  }
                }
                if (videoState.queue.size > 1) {
                  IconButton(
                    onClick = { showQueueSheet = true },
                    modifier = Modifier
                      .size(48.dp)
                      .testTag("video_queue_button"),
                  ) {
                    Icon(Icons.AutoMirrored.Rounded.PlaylistPlay, contentDescription = strings.videoQueueTitle, tint = chrome.textPrimary, modifier = Modifier.size(22.dp))
                  }
                }
              }
            }

            // Center Transport Cluster: -10s / Play-Pause / +10s
            if (videoState.errorMessage == null) {
              CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Row(
                  modifier = Modifier.align(Alignment.Center),
                  horizontalArrangement = Arrangement.spacedBy(20.dp),
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Surface(
                    shape = CircleShape,
                    color = chrome.panelFill,
                    border = BorderStroke(1.dp, chrome.border),
                    onClick = { onSeekBy(-10_000L) },
                    modifier = Modifier
                      .size(52.dp)
                      .testTag("video_replay_10"),
                  ) {
                    Box(contentAlignment = Alignment.Center) {
                      Icon(Icons.Rounded.Replay10, contentDescription = "-10s", tint = chrome.textPrimary, modifier = Modifier.size(26.dp))
                    }
                  }

                  SonvaConcavePlayPauseButton(
                    playing = videoState.playing,
                    onClick = onTogglePlayPause,
                    size = 72.dp,
                    iconSize = 34.dp,
                    accent = accent,
                    testTag = "video_play_pause_button",
                  )

                  Surface(
                    shape = CircleShape,
                    color = chrome.panelFill,
                    border = BorderStroke(1.dp, chrome.border),
                    onClick = { onSeekBy(10_000L) },
                    modifier = Modifier
                      .size(52.dp)
                      .testTag("video_forward_10"),
                  ) {
                    Box(contentAlignment = Alignment.Center) {
                      Icon(Icons.Rounded.Forward10, contentDescription = "+10s", tint = chrome.textPrimary, modifier = Modifier.size(26.dp))
                    }
                  }
                }
              }
            }

            // Compact Bottom Timeline & Transport Card
            Surface(
              shape = RoundedCornerShape(20.dp),
              color = chrome.panelFill,
              border = BorderStroke(1.dp, chrome.border),
              modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter),
            ) {
              Column(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
              ) {
                val dur = videoState.durationMs.coerceAtLeast(1L)
                val pos = videoState.positionMs.coerceIn(0L, dur)
                val bufFrac = (videoState.bufferedPositionMs.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
                val aFrac = videoState.abLoopStartMs?.let { (it.toFloat() / dur.toFloat()).coerceIn(0f, 1f) }
                val bFrac = videoState.abLoopEndMs?.let { (it.toFloat() / dur.toFloat()).coerceIn(0f, 1f) }
                val thumbBorderColor = if (glass.themeMode == com.example.data.model.SonvaThemeMode.LIGHT) {
                  Color(0xFF0A0D14).copy(alpha = 0.35f)
                } else {
                  Color.White.copy(alpha = 0.85f)
                }

                // Inline timestamps + Music-player slim gradient seek bar for minimal card height
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                  Row(
                    modifier = Modifier
                      .fillMaxWidth()
                      .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                  ) {
                    Text(
                      text = formatDurationMs(pos),
                      style = MaterialTheme.typography.labelSmall,
                      color = chrome.textPrimary,
                      fontWeight = FontWeight.SemiBold,
                    )
                    VideoBufferedSeekBar(
                      progress = pos.toFloat() / dur.toFloat(),
                      bufferedFraction = bufFrac,
                      abStartFraction = aFrac,
                      abEndFraction = bFrac,
                      accent = accent,
                      inactiveTrackColor = chrome.textSecondary.copy(alpha = 0.24f),
                      thumbBorderColor = thumbBorderColor,
                      onSeekFraction = { frac -> onSeekTo((frac * dur).toLong()) },
                      modifier = Modifier
                        .weight(1f)
                        .testTag("video_seek_slider"),
                    )
                    Text(
                      text = if (showRemainingTime) "-${formatDurationMs((dur - pos).coerceAtLeast(0L))}" else formatDurationMs(dur),
                      style = MaterialTheme.typography.labelSmall,
                      color = chrome.textSecondary,
                      modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { showRemainingTime = !showRemainingTime }
                        .padding(horizontal = 2.dp, vertical = 2.dp),
                    )
                  }
                }

                // Bottom Utility & Prev/Next Row (adapts resize chip cleanly on narrow <=320dp portrait screens)
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                  BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val showResizeLabel = maxWidth >= 316.dp
                    val resizeLabel = when (resizeOption) {
                      VideoResizeOption.FIT -> strings.videoResizeFit
                      VideoResizeOption.FILL -> strings.videoResizeFill
                      VideoResizeOption.ZOOM -> strings.videoResizeZoom
                    }
                    Row(
                      modifier = Modifier.fillMaxWidth(),
                      verticalAlignment = Alignment.CenterVertically,
                      horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                      IconButton(
                        onClick = onPreviousVideo,
                        enabled = videoState.hasPrevious,
                        modifier = Modifier
                          .size(48.dp)
                          .testTag("video_prev_button"),
                      ) {
                        Icon(
                          imageVector = Icons.Rounded.SkipPrevious,
                          contentDescription = stringResource(R.string.cd_previous),
                          tint = if (videoState.hasPrevious) chrome.textPrimary else chrome.textSecondary.copy(alpha = 0.35f),
                          modifier = Modifier.size(24.dp),
                        )
                      }

                      // Speed Pill + Dropdown Menu
                      Box(
                        modifier = Modifier.heightIn(min = 48.dp),
                        contentAlignment = Alignment.Center,
                      ) {
                        Surface(
                          shape = RoundedCornerShape(12.dp),
                          color = chrome.pillFill,
                          border = BorderStroke(1.dp, chrome.border),
                          modifier = Modifier
                            .clickable { showSpeedMenu = true }
                            .testTag("video_speed_button"),
                        ) {
                          Text(
                            text = "${videoState.speed}x",
                            color = if (videoState.speed != 1.0f) accent else chrome.textPrimary,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 7.dp),
                          )
                        }
                        DropdownMenu(
                          expanded = showSpeedMenu,
                          onDismissRequest = { showSpeedMenu = false },
                          containerColor = chrome.menuFill,
                        ) {
                          listOf(0.25f, 0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 2.5f, 3.0f).forEach { spd ->
                            DropdownMenuItem(
                              text = {
                                Text(
                                  "${spd}x",
                                  color = if (spd == videoState.speed) accent else chrome.textPrimary,
                                  fontWeight = if (spd == videoState.speed) FontWeight.Bold else FontWeight.Normal,
                                )
                              },
                              onClick = {
                                onSetSpeed(spd)
                                showSpeedMenu = false
                              },
                            )
                          }
                        }
                      }

                      IconButton(
                        onClick = { isMuted = !isMuted },
                        modifier = Modifier
                          .size(48.dp)
                          .testTag("video_mute_button"),
                      ) {
                        Icon(
                          imageVector = if (isMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                          contentDescription = strings.videoVolumeLabel,
                          tint = if (isMuted) accent else chrome.textPrimary,
                          modifier = Modifier.size(20.dp),
                        )
                      }

                      if (showResizeLabel) {
                        Box(
                          modifier = Modifier.heightIn(min = 48.dp),
                          contentAlignment = Alignment.Center,
                        ) {
                          Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = chrome.pillFill,
                            border = BorderStroke(1.dp, chrome.border),
                            onClick = {
                              resizeOption = resizeOption.next()
                              infoBannerLabel = when (resizeOption) {
                                VideoResizeOption.FIT -> strings.videoResizeFit
                                VideoResizeOption.FILL -> strings.videoResizeFill
                                VideoResizeOption.ZOOM -> strings.videoResizeZoom
                              }
                              infoBannerCounter++
                            },
                            modifier = Modifier.testTag("video_resize_button"),
                          ) {
                            Row(
                              modifier = Modifier.padding(horizontal = 9.dp, vertical = 7.dp),
                              verticalAlignment = Alignment.CenterVertically,
                              horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                              Icon(Icons.Rounded.AspectRatio, contentDescription = resizeLabel, tint = accent, modifier = Modifier.size(16.dp))
                              Text(
                                text = resizeLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = chrome.textPrimary,
                                fontWeight = FontWeight.SemiBold,
                              )
                            }
                          }
                        }
                      } else {
                        IconButton(
                          onClick = {
                            resizeOption = resizeOption.next()
                            infoBannerLabel = when (resizeOption) {
                              VideoResizeOption.FIT -> strings.videoResizeFit
                              VideoResizeOption.FILL -> strings.videoResizeFill
                              VideoResizeOption.ZOOM -> strings.videoResizeZoom
                            }
                            infoBannerCounter++
                          },
                          modifier = Modifier
                            .size(48.dp)
                            .testTag("video_resize_button"),
                        ) {
                          Icon(Icons.Rounded.AspectRatio, contentDescription = resizeLabel, tint = accent, modifier = Modifier.size(20.dp))
                        }
                      }

                      IconButton(
                        onClick = {
                          val nextLandscape = !isLandscape
                          localLandscape = nextLandscape
                          if (manageOrientationLocally) {
                            activity?.requestedOrientation = if (nextLandscape) {
                              ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                            } else {
                              ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                            }
                          } else {
                            onLandscapeChanged?.invoke(nextLandscape)
                          }
                        },
                        modifier = Modifier
                          .size(48.dp)
                          .testTag("video_fullscreen_button"),
                      ) {
                        Icon(
                          imageVector = if (isLandscape) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                          contentDescription = null,
                          tint = if (isLandscape) accent else chrome.textPrimary,
                          modifier = Modifier.size(22.dp),
                        )
                      }

                      IconButton(
                        onClick = onNextVideo,
                        enabled = videoState.hasNext,
                        modifier = Modifier
                          .size(48.dp)
                          .testTag("video_next_button"),
                      ) {
                        Icon(
                          imageVector = Icons.Rounded.SkipNext,
                          contentDescription = stringResource(R.string.cd_next),
                          tint = if (videoState.hasNext) chrome.textPrimary else chrome.textSecondary.copy(alpha = 0.35f),
                          modifier = Modifier.size(24.dp),
                        )
                      }
                    }
                  }
                }
              }
            }
          }
        }
      }
    }
  }

  if (showTracksSheet) {
    VideoTracksBottomSheet(
      videoState = videoState,
      strings = strings,
      chrome = chrome,
      accent = accent,
      onSelectAudio = onSelectAudioTrack,
      onSelectSubtitle = onSelectSubtitleTrack,
      onDisableSubtitles = onDisableSubtitles,
      onPickExternalSubtitle = {
        subtitlePickerLauncher.launch(arrayOf("application/x-subrip", "text/vtt", "text/*", "*/*"))
      },
      onDismiss = { showTracksSheet = false },
    )
  }

  if (showProToolsSheet) {
    VideoProToolsBottomSheet(
      video = activeVideo,
      videoState = videoState,
      nightModeEnabled = nightModeEnabled,
      mirrorEnabled = mirrorEnabled,
      strings = strings,
      chrome = chrome,
      accent = accent,
      onSetAudioBoostPercent = onSetAudioBoostPercent,
      onToggleNightMode = { nightModeEnabled = !nightModeEnabled },
      onToggleMirror = { mirrorEnabled = !mirrorEnabled },
      onToggleAutoPlayNext = onToggleAutoPlayNext,
      onSetPointA = onSetPointA,
      onSetPointB = onSetPointB,
      onClearAbLoop = onClearAbLoop,
      onStartSleepTimer = onStartSleepTimer,
      onCancelSleepTimer = onCancelSleepTimer,
      onDismiss = { showProToolsSheet = false },
    )
  }

  if (showQueueSheet && videoState.queue.isNotEmpty()) {
    VideoQueueBottomSheet(
      queue = videoState.queue,
      currentIndex = videoState.currentIndex,
      strings = strings,
      chrome = chrome,
      accent = accent,
      onSelectIndex = onPlayQueueIndex,
      onDismiss = { showQueueSheet = false },
    )
  }
}

@Composable
private fun VideoEmptyStateBox(
  onBack: () -> Unit,
  emptyText: String,
) {
  val glass = LocalSonvaGlass.current
  Box(
    modifier = Modifier
      .fillMaxSize()
      .safeDrawingPadding()
      .padding(20.dp)
      .testTag("video_empty_state"),
  ) {
    IconButton(
      onClick = onBack,
      modifier = Modifier
        .align(Alignment.TopStart)
        .size(48.dp)
        .clip(RoundedCornerShape(14.dp))
        .background(glass.pillFill)
        .testTag("video_back_button"),
    ) {
      Icon(
        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
        contentDescription = stringResource(R.string.cd_back),
        tint = glass.textPrimary,
        modifier = Modifier.size(28.dp),
      )
    }

    Surface(
      shape = RoundedCornerShape(24.dp),
      color = glass.cardFill,
      border = BorderStroke(1.dp, glass.cardBorder),
      modifier = Modifier
        .align(Alignment.Center)
        .fillMaxWidth(),
    ) {
      Text(
        text = emptyText,
        style = MaterialTheme.typography.titleMedium,
        color = glass.textPrimary,
        textAlign = TextAlign.Center,
        modifier = Modifier.padding(24.dp),
      )
    }
  }
}

@Composable
private fun VideoErrorOverlay(
  errorTitle: String,
  errorDetail: String,
  retryLabel: String,
  chrome: VideoChromePalette,
  accent: Color,
  onRetry: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Surface(
    shape = RoundedCornerShape(22.dp),
    color = chrome.panelFill,
    border = BorderStroke(1.dp, chrome.border),
    modifier = modifier.padding(24.dp),
  ) {
    Column(
      modifier = Modifier.padding(22.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Text(
        text = errorTitle,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        color = chrome.textPrimary,
        textAlign = TextAlign.Center,
      )
      Spacer(Modifier.height(6.dp))
      Text(
        text = errorDetail,
        style = MaterialTheme.typography.bodySmall,
        color = chrome.textSecondary,
        textAlign = TextAlign.Center,
      )
      Spacer(Modifier.height(14.dp))
      Button(
        onClick = onRetry,
        colors = ButtonDefaults.buttonColors(containerColor = accent),
        modifier = Modifier.height(48.dp),
      ) {
        Text(
          retryLabel,
          color = if (accent.luminance() > 0.45f) Color(0xFF0A0D14) else Color.White,
          fontWeight = FontWeight.Bold,
        )
      }
    }
  }
}

@Composable
private fun rememberIsInPipMode(activity: Activity?): Boolean {
  if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || activity !is ComponentActivity) {
    return false
  }
  var pipMode by remember(activity) { mutableStateOf(activity.isInPictureInPictureMode) }
  DisposableEffect(activity) {
    val observer = Consumer<PictureInPictureModeChangedInfo> { info ->
      pipMode = info.isInPictureInPictureMode
    }
    activity.addOnPictureInPictureModeChangedListener(observer)
    onDispose {
      activity.removeOnPictureInPictureModeChangedListener(observer)
    }
  }
  return pipMode
}

private fun enterVideoPipMode(activity: Activity?, width: Int, height: Int) {
  if (activity == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
  val safeW = width.coerceAtLeast(1)
  val safeH = height.coerceAtLeast(1)
  val rawRatio = safeW.toFloat() / safeH.toFloat()
  val clampedRatio = rawRatio.coerceIn(1f / 2.39f, 2.39f)
  val rational = Rational((clampedRatio * 1000).roundToInt(), 1000)
  runCatching {
    val params = PictureInPictureParams.Builder()
      .setAspectRatio(rational)
      .build()
    activity.enterPictureInPictureMode(params)
  }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VideoBufferedSeekBar(
  progress: Float,
  bufferedFraction: Float,
  abStartFraction: Float?,
  abEndFraction: Float?,
  accent: Color,
  inactiveTrackColor: Color,
  thumbBorderColor: Color,
  onSeekFraction: (Float) -> Unit,
  modifier: Modifier = Modifier,
) {
  val interactionSource = remember { MutableInteractionSource() }
  val isDragged by interactionSource.collectIsDraggedAsState()
  val isPressed by interactionSource.collectIsPressedAsState()
  val isInteracting = isDragged || isPressed

  Slider(
    value = progress.coerceIn(0f, 1f),
    onValueChange = onSeekFraction,
    interactionSource = interactionSource,
    colors = SliderDefaults.colors(
      thumbColor = accent,
      activeTrackColor = accent,
      inactiveTrackColor = inactiveTrackColor,
    ),
    thumb = {
      Box(
        modifier = Modifier
          .width(18.dp)
          .height(48.dp),
        contentAlignment = Alignment.Center,
      ) {
        Box(
          modifier = Modifier
            .size(18.dp)
            .testTag("video_seek_thumb"),
          contentAlignment = Alignment.Center,
        ) {
          if (isInteracting) {
            Box(
              modifier = Modifier
                .size(18.dp)
                .clip(CircleShape)
                .background(accent.copy(alpha = 0.28f)),
            )
          }
          Box(
            modifier = Modifier
              .size(if (isInteracting) 12.dp else 10.dp)
              .clip(CircleShape)
              .background(lerp(accent, Color.White, 0.18f))
              .border(0.75.dp, thumbBorderColor, CircleShape),
          )
        }
      }
    },
    track = { sliderState ->
      val rangeSpan = sliderState.valueRange.endInclusive - sliderState.valueRange.start
      val activeFraction = if (rangeSpan > 0f) {
        ((sliderState.value - sliderState.valueRange.start) / rangeSpan).coerceIn(0f, 1f)
      } else 0f

      Canvas(
        modifier = Modifier
          .fillMaxWidth()
          .height(2.8.dp)
          .testTag("video_seek_track"),
      ) {
        val trackH = size.height
        val corner = CornerRadius(trackH / 2f, trackH / 2f)
        drawRoundRect(
          color = inactiveTrackColor,
          topLeft = Offset.Zero,
          size = Size(size.width, trackH),
          cornerRadius = corner,
        )
        val bufW = (size.width * bufferedFraction.coerceIn(0f, 1f))
        if (bufW > 0f) {
          drawRoundRect(
            color = accent.copy(alpha = 0.24f),
            topLeft = Offset.Zero,
            size = Size(bufW, trackH),
            cornerRadius = corner,
          )
        }
        val activeW = (size.width * activeFraction).coerceIn(0f, size.width)
        if (activeW > 0f) {
          drawRoundRect(
            brush = Brush.horizontalGradient(
              colors = listOf(
                accent.copy(alpha = 0.80f),
                accent,
                lerp(accent, Color.White, 0.25f),
              ),
              startX = 0f,
              endX = activeW.coerceAtLeast(1f),
            ),
            topLeft = Offset.Zero,
            size = Size(activeW, trackH),
            cornerRadius = corner,
          )
        }
        if (abStartFraction != null) {
          val ax = (size.width * abStartFraction).coerceIn(0f, size.width - 2.dp.toPx())
          drawRoundRect(
            color = Color(0xFFFFD54F),
            topLeft = Offset(ax, -2.dp.toPx()),
            size = Size(2.5.dp.toPx(), trackH + 4.dp.toPx()),
            cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx()),
          )
        }
        if (abEndFraction != null) {
          val bx = (size.width * abEndFraction).coerceIn(0f, size.width - 2.dp.toPx())
          drawRoundRect(
            color = Color(0xFFFFD54F),
            topLeft = Offset(bx, -2.dp.toPx()),
            size = Size(2.5.dp.toPx(), trackH + 4.dp.toPx()),
            cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx()),
          )
        }
      }
    },
    modifier = modifier.heightIn(min = 48.dp),
  )
}
