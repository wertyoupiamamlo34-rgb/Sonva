package com.example.ui.components

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp as lerpRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp as lerpDp
import com.example.data.model.PlaybackSnapshot
import com.example.data.model.PlaylistSummary
import com.example.data.model.SonvaThemeMode
import com.example.ui.screens.MusicPlayerScreen
import com.example.ui.theme.LocalSonvaGlass
import com.example.ui.viewmodel.LyricsUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt

@Stable
class MiniPlayerMorphState(
  private val scope: CoroutineScope,
) {
  private val animatable = Animatable(0f)
  private val handoffAlphaAnimatable = Animatable(1f)
  private var animationJob: Job? = null
  private var animationSeq: Long = 0L
  private var snappedCollapsedSync by mutableStateOf(false)

  private var handoffDestinationSettled by mutableStateOf(false)

  var isHandoffCollapsing by mutableStateOf(false)
    private set

  val handoffAlpha: Float
    get() = if (isHandoffCollapsing) handoffAlphaAnimatable.value else 1f

  val progress: Float
    get() = if (snappedCollapsedSync) 0f else animatable.value

  var targetExpanded by mutableStateOf(false)
    private set

  var isDragging by mutableStateOf(false)
    private set

  var containerWidthPx by mutableFloatStateOf(0f)
  var containerHeightPx by mutableFloatStateOf(0f)

  var miniBarBounds by mutableStateOf<Rect?>(null)
    private set

  var miniArtBounds by mutableStateOf<Rect?>(null)
    private set

  var fullArtBounds by mutableStateOf<Rect?>(null)
    private set

  private var lastDragDeltaY = 0f
  private var dragStartedExpanded = false
  private var pendingDragProgress: Float? = null

  val isActive: Boolean
    get() = !snappedCollapsedSync &&
      (animatable.value > 0.001f || isDragging || targetExpanded || isHandoffCollapsing)

  fun updateMiniBarBounds(coords: LayoutCoordinates) {
    if (!coords.isAttached) return
    if (isActive && miniBarBounds != null) return
    val rect = coords.boundsInRoot()
    if (rect.width > 0f && rect.height > 0f) {
      miniBarBounds = rect
    }
  }

  fun updateMiniArtBounds(coords: LayoutCoordinates) {
    if (!coords.isAttached) return
    if (isActive && miniArtBounds != null) return
    val rect = coords.boundsInRoot()
    if (rect.width > 0f && rect.height > 0f) {
      miniArtBounds = rect
    }
  }

  fun updateFullArtBounds(rect: Rect) {
    if (rect.width > 0f && rect.height > 0f) {
      fullArtBounds = rect
    }
  }

  fun expand() {
    val seq = ++animationSeq
    animationJob?.cancel()
    pendingDragProgress = null
    snappedCollapsedSync = false
    isHandoffCollapsing = false
    handoffDestinationSettled = false
    isDragging = false
    targetExpanded = true
    animationJob = scope.launch {
      handoffAlphaAnimatable.snapTo(1f)
      if (seq != animationSeq) return@launch
      animatable.animateTo(
        targetValue = 1f,
        animationSpec = spring(
          dampingRatio = 0.88f,
          stiffness = 300f,
        ),
      )
    }
  }

  fun collapse() {
    val seq = ++animationSeq
    animationJob?.cancel()
    pendingDragProgress = null
    snappedCollapsedSync = false
    isHandoffCollapsing = false
    handoffDestinationSettled = false
    isDragging = false
    targetExpanded = false
    animationJob = scope.launch {
      handoffAlphaAnimatable.snapTo(1f)
      if (seq != animationSeq) return@launch
      animatable.animateTo(
        targetValue = 0f,
        animationSpec = spring(
          dampingRatio = 0.90f,
          stiffness = 330f,
        ),
      )
    }
  }

  fun markHandoffDestinationSettled() {
    if (isHandoffCollapsing) {
      handoffDestinationSettled = true
    }
  }

  fun handoffToRoute() {
    if (!isActive || isHandoffCollapsing) return
    val seq = ++animationSeq
    animationJob?.cancel()
    pendingDragProgress = null
    snappedCollapsedSync = false
    isDragging = false
    targetExpanded = false
    handoffDestinationSettled = false
    isHandoffCollapsing = true
    animationJob = scope.launch {
      handoffAlphaAnimatable.snapTo(1f)
      if (seq != animationSeq) return@launch
      withTimeoutOrNull(180L) {
        snapshotFlow { handoffDestinationSettled }.first { it }
      }
      if (seq != animationSeq) return@launch
      withFrameNanos {}
      if (seq != animationSeq) return@launch
      handoffAlphaAnimatable.animateTo(
        targetValue = 0f,
        animationSpec = tween(durationMillis = 150),
      )
      if (seq == animationSeq) {
        snapCollapsed()
      }
    }
  }

  fun snapCollapsed() {
    val seq = ++animationSeq
    animationJob?.cancel()
    pendingDragProgress = null
    snappedCollapsedSync = true
    isHandoffCollapsing = false
    handoffDestinationSettled = false
    isDragging = false
    targetExpanded = false
    animationJob = scope.launch {
      animatable.snapTo(0f)
      handoffAlphaAnimatable.snapTo(1f)
      if (seq == animationSeq) {
        snappedCollapsedSync = false
      }
    }
  }

  fun onDragStart() {
    val seq = ++animationSeq
    animationJob?.cancel()
    dragStartedExpanded = progress >= 0.5f
    snappedCollapsedSync = false
    isHandoffCollapsing = false
    handoffDestinationSettled = false
    lastDragDeltaY = 0f
    pendingDragProgress = progress
    isDragging = true
    animationJob = scope.launch {
      handoffAlphaAnimatable.snapTo(1f)
      if (seq == animationSeq) {
        animatable.stop()
      }
    }
  }

  fun onDragDelta(dragAmountY: Float) {
    if (snappedCollapsedSync || !isDragging) return
    val seq = ++animationSeq
    animationJob?.cancel()
    lastDragDeltaY = dragAmountY
    val miniH = miniBarBounds?.height ?: 180f
    val travel = (containerHeightPx - miniH).coerceAtLeast(360f)
    val base = pendingDragProgress ?: animatable.value
    val next = (base - (dragAmountY / travel)).coerceIn(0f, 1f)
    pendingDragProgress = next
    animationJob = scope.launch {
      if (seq == animationSeq) {
        animatable.snapTo(next)
      }
    }
  }

  fun onDragEnd() {
    if (snappedCollapsedSync || !isDragging) return
    val current = pendingDragProgress ?: progress
    pendingDragProgress = null
    isDragging = false
    val shouldExpand = when {
      lastDragDeltaY < -8f -> true
      lastDragDeltaY > 8f -> false
      !dragStartedExpanded -> current > 0.16f
      else -> current > 0.84f
    }
    if (shouldExpand) {
      expand()
    } else {
      collapse()
    }
  }

  fun onDragCancel() {
    if (snappedCollapsedSync || !isDragging) return
    val current = pendingDragProgress ?: progress
    pendingDragProgress = null
    isDragging = false
    if (current >= 0.5f) {
      expand()
    } else {
      collapse()
    }
  }
}

val LocalMiniPlayerMorphState = staticCompositionLocalOf<MiniPlayerMorphState?> { null }

@Composable
fun rememberMiniPlayerMorphState(): MiniPlayerMorphState {
  val scope = rememberCoroutineScope()
  return remember(scope) { MiniPlayerMorphState(scope) }
}

@Composable
fun SonvaMorphPlayerOverlay(
  morphState: MiniPlayerMorphState,
  playbackState: PlaybackSnapshot,
  lyricsState: LyricsUiState,
  customPlaylistNames: List<String>,
  customPlaylists: List<PlaylistSummary>,
  favoriteCount: Int,
  onPlayPause: () -> Unit,
  onNext: () -> Unit,
  onPrevious: () -> Unit,
  onSeekTo: (Long) -> Unit,
  onToggleFavorite: () -> Unit,
  onToggleShuffle: () -> Unit,
  onCycleRepeat: () -> Unit,
  onJumpToQueueIndex: (Int) -> Unit,
  onAddTrackToPlaylist: (String, String) -> Unit,
  onCreatePlaylist: (String) -> Unit,
  onCreatePlaylistWithTrack: (String, String) -> Unit,
  onOpenLyrics: (String) -> Unit,
  onOpenEqualizer: () -> Unit,
  onOpenCutter: (String) -> Unit,
  onSetPlaybackSpeed: (Float) -> Unit,
  onStartSleepTimerMinutes: (Int) -> Unit,
  onSetSleepTimerEndOfTrack: (Boolean) -> Unit,
  onCancelSleepTimer: () -> Unit,
  lyricsAvailableIds: Set<String> = emptySet(),
) {
  if (!morphState.isActive) return

  val track = playbackState.currentTrack
  LaunchedEffect(track == null, morphState.isActive, morphState.isHandoffCollapsing) {
    if (track == null && morphState.isActive && !morphState.isHandoffCollapsing) {
      morphState.snapCollapsed()
    }
  }
  if (track == null && !morphState.targetExpanded && !morphState.isHandoffCollapsing && morphState.progress <= 0.001f) {
    return
  }

  BackHandler(enabled = morphState.isActive && !morphState.isHandoffCollapsing) {
    morphState.collapse()
  }

  val density = LocalDensity.current
  val glass = LocalSonvaGlass.current
  val glassStyle = rememberSonvaBevelGlassStyle(glass)

  val sheetBaseColor = when (glass.themeMode) {
    SonvaThemeMode.LIGHT -> Color(0xFFF8FAFF)
    SonvaThemeMode.DARK -> Color(0xFF070709)
    SonvaThemeMode.COLORFUL -> Color(0xFF101624)
  }

  BoxWithConstraints(
    modifier = Modifier
      .fillMaxSize()
      .graphicsLayer { alpha = morphState.handoffAlpha }
      .testTag("mini_player_morph_overlay"),
  ) {
    val fullW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
    val fullH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
    val fullWdp = maxWidth
    val fullHdp = maxHeight

    morphState.containerWidthPx = fullW
    morphState.containerHeightPx = fullH

    val p = if (morphState.isHandoffCollapsing) 1f else morphState.progress.coerceIn(0f, 1f)
    val sheetFraction = (p / 0.62f).coerceIn(0f, 1f)
    val artFraction = (p / 0.68f).coerceIn(0f, 1f)

    val fallbackBarRect = remember(fullW, fullH, density) {
      with(density) {
        val h = 64.dp.toPx()
        val padH = 8.dp.toPx()
        val padBottom = 12.dp.toPx()
        Rect(padH, fullH - padBottom - h, fullW - padH, fullH - padBottom)
      }
    }
    val startBarRect = morphState.miniBarBounds ?: fallbackBarRect

    val fallbackMiniArtRect = remember(startBarRect, density) {
      with(density) {
        val artPx = 42.dp.toPx()
        val padX = 10.dp.toPx()
        val top = startBarRect.top + ((startBarRect.height - artPx) / 2f).coerceAtLeast(0f)
        Rect(startBarRect.left + padX, top, startBarRect.left + padX + artPx, top + artPx)
      }
    }
    val startArtRect = morphState.miniArtBounds ?: fallbackMiniArtRect

    val fallbackFullArtRect = remember(fullW, fullH, density) {
      with(density) {
        val artPx = 286.dp.toPx().coerceAtMost(fullW * 0.82f)
        val left = (fullW - artPx) / 2f
        val top = (fullH * 0.16f).coerceAtLeast(88.dp.toPx())
        Rect(left, top, left + artPx, top + artPx)
      }
    }
    val endArtRect = morphState.fullArtBounds ?: fallbackFullArtRect

    val endBarRect = Rect(0f, 0f, fullW, fullH)
    val currentSheetRect = lerpRect(startBarRect, endBarRect, sheetFraction)
    val currentArtRect = lerpRect(startArtRect, endArtRect, artFraction)

    val sheetCornerDp = lerpDp(12.dp, 0.dp, sheetFraction)
    val sheetWidthDp = with(density) { currentSheetRect.width.toDp() }
    val sheetHeightDp = with(density) { currentSheetRect.height.toDp() }

    // Intercept background touches while overlay is active (except while fading out to a new route)
    if (!morphState.isHandoffCollapsing) {
      Box(
        modifier = Modifier
          .fillMaxSize()
          .pointerInput(Unit) {},
      )
    }

    // Sheet backing blends smoothly from MiniPlayer glass fill -> opaque/frosted shield while Home fades ->
    // transparent once Home has faded out and MusicPlayerScreen's own atmospheric wash is 100% present.
    val miniGlassBlend = (1f - (sheetFraction / 0.35f)).coerceIn(0f, 1f)
    val rampInAlpha = glassStyle.baseFill.alpha.coerceAtLeast(0.86f) +
      (1f - glassStyle.baseFill.alpha.coerceAtLeast(0.86f)) * (p / 0.25f).coerceIn(0f, 1f)
    val handoffFadeOut = (1f - ((p - 0.50f) / 0.35f).coerceIn(0f, 1f))
    val backingAlpha = (rampInAlpha * handoffFadeOut).coerceIn(0f, 1f)

    val interpolatedSheetBg = Color(
      red = sheetBaseColor.red * (1f - miniGlassBlend) + glassStyle.baseFill.red * miniGlassBlend,
      green = sheetBaseColor.green * (1f - miniGlassBlend) + glassStyle.baseFill.green * miniGlassBlend,
      blue = sheetBaseColor.blue * (1f - miniGlassBlend) + glassStyle.baseFill.blue * miniGlassBlend,
      alpha = backingAlpha,
    )

    val sheetShape = RoundedCornerShape(sheetCornerDp)
    Box(
      contentAlignment = AbsoluteAlignment.TopLeft,
      modifier = Modifier
        .align(AbsoluteAlignment.TopLeft)
        .absoluteOffset { IntOffset(currentSheetRect.left.roundToInt(), currentSheetRect.top.roundToInt()) }
        .size(sheetWidthDp, sheetHeightDp)
        .clip(sheetShape)
        .background(interpolatedSheetBg)
        .then(
          if (miniGlassBlend > 0.01f) {
            Modifier.border(
              BorderStroke(1.dp, glassStyle.borderBrush),
              sheetShape,
            )
          } else {
            Modifier
          }
        ),
    ) {
      if (miniGlassBlend > 0.01f) {
        Box(
          modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = miniGlassBlend }
            .background(glassStyle.bevelBrush),
        )
      }

      Box(
        contentAlignment = AbsoluteAlignment.TopLeft,
        modifier = Modifier
          .requiredSize(fullWdp, fullHdp)
          .absoluteOffset { IntOffset(-currentSheetRect.left.roundToInt(), -currentSheetRect.top.roundToInt()) },
      ) {
        MusicPlayerScreen(
          playbackState = playbackState,
          lyricsState = lyricsState,
          customPlaylistNames = customPlaylistNames,
          customPlaylists = customPlaylists,
          favoriteCount = favoriteCount,
          lyricsAvailableIds = lyricsAvailableIds,
          onClose = { morphState.collapse() },
          onPlayPause = onPlayPause,
          onNext = onNext,
          onPrevious = onPrevious,
          onSeekTo = onSeekTo,
          onToggleFavorite = onToggleFavorite,
          onToggleShuffle = onToggleShuffle,
          onCycleRepeat = onCycleRepeat,
          onJumpToQueueIndex = onJumpToQueueIndex,
          onAddTrackToPlaylist = onAddTrackToPlaylist,
          onCreatePlaylist = onCreatePlaylist,
          onCreatePlaylistWithTrack = onCreatePlaylistWithTrack,
          onOpenLyrics = { id ->
            morphState.handoffToRoute()
            onOpenLyrics(id)
          },
          onOpenEqualizer = {
            morphState.handoffToRoute()
            onOpenEqualizer()
          },
          onOpenCutter = { id ->
            morphState.handoffToRoute()
            onOpenCutter(id)
          },
          onSetPlaybackSpeed = onSetPlaybackSpeed,
          onStartSleepTimerMinutes = onStartSleepTimerMinutes,
          onSetSleepTimerEndOfTrack = onSetSleepTimerEndOfTrack,
          onCancelSleepTimer = onCancelSleepTimer,
          morphProgress = p,
          isMorphControlled = true,
          onMorphDragStart = { morphState.onDragStart() },
          onMorphDragDelta = { deltaY -> morphState.onDragDelta(deltaY) },
          onMorphDragEnd = { morphState.onDragEnd() },
          onMorphDragCancel = { morphState.onDragCancel() },
          onArtworkBoundsChanged = { rect -> morphState.updateFullArtBounds(rect) },
        )
      }
    }

    // Persistent shared artwork that glides & scales continuously until MusicPlayerScreen takes over
    if (track != null && p < 0.995f) {
      val targetW = endArtRect.width.coerceAtLeast(1f)
      val targetH = endArtRect.height.coerceAtLeast(1f)
      val scaleX = (currentArtRect.width / targetW).coerceIn(0.05f, 1.5f)
      val scaleY = (currentArtRect.height / targetH).coerceIn(0.05f, 1.5f)
      val minScale = minOf(scaleX, scaleY).coerceAtLeast(0.05f)
      val visualCornerDp = lerpDp(8.dp, 24.dp, artFraction)
      val unscaledCornerDp = (visualCornerDp.value / minScale).dp
      val targetWdp = with(density) { targetW.toDp() }
      val targetHdp = with(density) { targetH.toDp() }
      val elevationPx = with(density) { lerpDp(2.dp, 18.dp, artFraction).toPx() }

      Box(
        modifier = Modifier
          .align(AbsoluteAlignment.TopLeft)
          .size(targetWdp, targetHdp)
          .graphicsLayer {
            transformOrigin = TransformOrigin(0f, 0f)
            translationX = currentArtRect.left
            translationY = currentArtRect.top
            this.scaleX = scaleX
            this.scaleY = scaleY
            shadowElevation = elevationPx
            shape = RoundedCornerShape(unscaledCornerDp)
            clip = true
          }
          .testTag("morph_shared_artwork"),
      ) {
        AlbumArtImage(
          artUri = track.albumArtUri,
          size = targetWdp,
          cornerRadius = 0.dp,
        )
      }
    }
  }
}
