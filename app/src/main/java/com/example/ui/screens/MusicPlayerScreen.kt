package com.example.ui.screens

import android.net.Uri
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import coil.compose.SubcomposeAsyncImage
import com.example.R
import com.example.data.lyrics.LyricsParser
import com.example.data.model.PlaybackSnapshot
import com.example.data.model.PlaylistSummary
import com.example.data.model.SonvaThemeMode
import com.example.ui.components.AddToPlaylistDialog
import com.example.ui.components.AlbumArtImage
import com.example.ui.components.SonvaConcavePlayPauseButton
import com.example.ui.components.SonvaLrcBadge
import com.example.ui.components.formatDurationMs
import com.example.ui.components.hasLyricsForTrack
import com.example.ui.components.shareAudioTrack
import com.example.ui.i18n.LocalSonvaStrings
import com.example.ui.theme.LocalSonvaGlass
import com.example.ui.theme.SonvaGlassTokens
import com.example.ui.viewmodel.LyricsUiState
import java.io.File
import kotlin.math.abs

private data class MusicPlayerPalette(
  val sheetContainer: Color,
  val cardSurface: Color,
  val cardElevated: Color,
  val border: Color,
  val pillSurface: Color,
  val textPrimary: Color,
  val textSecondary: Color,
  val textMuted: Color,
  val inactiveTrack: Color,
  val thumbBorder: Color,
)

private fun resolveMusicPlayerPalette(glass: SonvaGlassTokens): MusicPlayerPalette =
  when (glass.themeMode) {
    SonvaThemeMode.LIGHT -> MusicPlayerPalette(
      sheetContainer = Color(0xFFFDFEFF),
      cardSurface = Color.White.copy(alpha = 0.86f),
      cardElevated = Color.White.copy(alpha = 0.94f),
      border = glass.cardBorder,
      pillSurface = Color(0xFF0F172A).copy(alpha = 0.06f),
      textPrimary = glass.textPrimary,
      textSecondary = glass.textSecondary,
      textMuted = glass.textMuted,
      inactiveTrack = Color(0xFF0F172A).copy(alpha = 0.16f),
      thumbBorder = Color(0xFF0F172A).copy(alpha = 0.25f),
    )
    SonvaThemeMode.DARK -> MusicPlayerPalette(
      sheetContainer = Color(0xFF0B0B0D),
      cardSurface = Color(0xFF0E0E12).copy(alpha = 0.88f),
      cardElevated = Color(0xFF16161C).copy(alpha = 0.92f),
      border = Color.White.copy(alpha = 0.13f),
      pillSurface = Color.White.copy(alpha = 0.08f),
      textPrimary = Color(0xFFF6F8FC),
      textSecondary = Color(0xFFB5C0D2),
      textMuted = Color(0xFF7D899E),
      inactiveTrack = Color.White.copy(alpha = 0.16f),
      thumbBorder = Color.White.copy(alpha = 0.45f),
    )
    SonvaThemeMode.COLORFUL -> MusicPlayerPalette(
      sheetContainer = Color(0xFF141B29),
      cardSurface = Color.White.copy(alpha = 0.12f),
      cardElevated = Color(0xFF101725).copy(alpha = 0.62f),
      border = Color.White.copy(alpha = 0.22f),
      pillSurface = Color.White.copy(alpha = 0.14f),
      textPrimary = Color.White,
      textSecondary = Color(0xFFDDE5F4),
      textMuted = Color(0xFFAEBBD1),
      inactiveTrack = Color.White.copy(alpha = 0.20f),
      thumbBorder = Color.White.copy(alpha = 0.50f),
    )
  }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MusicPlayerScreen(
  playbackState: PlaybackSnapshot,
  lyricsState: LyricsUiState,
  customPlaylistNames: List<String>,
  onClose: () -> Unit,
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
  onOpenLyrics: (String) -> Unit,
  onOpenEqualizer: () -> Unit,
  onOpenCutter: (String) -> Unit,
  customPlaylists: List<PlaylistSummary> = emptyList(),
  favoriteCount: Int = if (playbackState.isFavorite) 1 else 0,
  onCreatePlaylistWithTrack: ((String, String) -> Unit)? = null,
  onSetPlaybackSpeed: (Float) -> Unit = {},
  onStartSleepTimerMinutes: (Int) -> Unit = {},
  onSetSleepTimerEndOfTrack: (Boolean) -> Unit = {},
  onCancelSleepTimer: () -> Unit = {},
  morphProgress: Float = 1f,
  isMorphControlled: Boolean = false,
  onMorphDragStart: () -> Unit = {},
  onMorphDragDelta: (Float) -> Unit = {},
  onMorphDragEnd: () -> Unit = {},
  onMorphDragCancel: () -> Unit = {},
  onArtworkBoundsChanged: ((Rect) -> Unit)? = null,
  lyricsAvailableIds: Set<String> = emptySet(),
) {
  val track = playbackState.currentTrack
  val strings = LocalSonvaStrings.current
  val glass = LocalSonvaGlass.current
  val palette = remember(glass) { resolveMusicPlayerPalette(glass) }
  val accent = MaterialTheme.colorScheme.primary
  val context = LocalContext.current

  var showQueueSheet by remember { mutableStateOf(false) }
  var showAddToPlaylist by remember { mutableStateOf(false) }
  var showOptionsSheet by remember { mutableStateOf(false) }

  if (track != null && showAddToPlaylist) {
    val resolvedNames = remember(customPlaylists, customPlaylistNames) {
      if (customPlaylists.isNotEmpty()) customPlaylists.map { it.name } else customPlaylistNames
    }
    val resolvedCounts = remember(customPlaylists) {
      customPlaylists.associate { it.name to it.tracks.size }
    }
    val alreadyInPlaylists = remember(customPlaylists, track.id) {
      customPlaylists
        .filter { pl -> pl.tracks.any { it.id == track.id } }
        .map { it.name }
        .toSet()
    }
    AddToPlaylistDialog(
      playlistNames = resolvedNames,
      playlistCounts = resolvedCounts,
      includeFavorites = true,
      isFavorite = playbackState.isFavorite,
      favoritesCount = favoriteCount,
      onSelectFavorites = {
        if (!playbackState.isFavorite) {
          onToggleFavorite()
        }
      },
      alreadyInPlaylists = alreadyInPlaylists,
      onDismiss = { showAddToPlaylist = false },
      onSelectPlaylist = { pl -> onAddTrackToPlaylist(pl, track.id) },
      onCreateNewPlaylist = { name ->
        if (onCreatePlaylistWithTrack != null) {
          onCreatePlaylistWithTrack(name, track.id)
        } else {
          onCreatePlaylist(name)
          onAddTrackToPlaylist(name, track.id)
        }
      },
    )
  }

  if (track != null && showOptionsSheet) {
    ModalBottomSheet(
      onDismissRequest = { showOptionsSheet = false },
      containerColor = palette.sheetContainer,
      contentColor = palette.textPrimary,
      shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .verticalScroll(rememberScrollState())
          .navigationBarsPadding()
          .padding(horizontal = 20.dp)
          .padding(bottom = 28.dp)
          .testTag("player_options_sheet"),
        verticalArrangement = Arrangement.spacedBy(14.dp),
      ) {
        Text(
          text = strings.audioOptionsTitle,
          style = MaterialTheme.typography.titleLarge,
          fontWeight = FontWeight.Bold,
          color = palette.textPrimary,
        )

        // Speed section
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Icon(Icons.Rounded.Speed, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
          Text(
            text = "${strings.playbackSpeed} • ${playbackState.playbackSpeed}x",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = palette.textPrimary,
          )
        }
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f).forEach { spd ->
            val selected = abs(playbackState.playbackSpeed - spd) < 0.02f
            FilterChip(
              selected = selected,
              onClick = { onSetPlaybackSpeed(spd) },
              label = { Text("${spd}x", fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium) },
              colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = accent.copy(alpha = 0.22f),
                selectedLabelColor = accent,
                containerColor = palette.pillSurface,
                labelColor = palette.textPrimary,
              ),
              border = FilterChipDefaults.filterChipBorder(
                enabled = true,
                selected = selected,
                borderColor = palette.border,
                selectedBorderColor = accent,
              ),
              modifier = Modifier.testTag("player_speed_chip_${spd}"),
            )
          }
        }

        HorizontalDivider(color = palette.border)

        // Sleep Timer section
        val sleepActiveLabel = when {
          playbackState.sleepTimerEndOfTrack -> strings.sleepTimerEndOfTrack
          playbackState.sleepTimerRemainingMs > 0L -> formatDurationMs(playbackState.sleepTimerRemainingMs)
          else -> strings.sleepTimerOff
        }
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Icon(Icons.Rounded.Bedtime, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
          Text(
            text = "${strings.sleepTimerTitle} • $sleepActiveLabel",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = palette.textPrimary,
          )
        }
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          val isOff = !playbackState.sleepTimerEndOfTrack && playbackState.sleepTimerRemainingMs <= 0L
          FilterChip(
            selected = isOff,
            onClick = onCancelSleepTimer,
            label = { Text(strings.sleepTimerOff) },
            colors = FilterChipDefaults.filterChipColors(
              selectedContainerColor = accent.copy(alpha = 0.22f),
              selectedLabelColor = accent,
              containerColor = palette.pillSurface,
              labelColor = palette.textPrimary,
            ),
            modifier = Modifier.testTag("player_sleep_off_chip"),
          )
          listOf(15, 30, 45, 60).forEach { mins ->
            FilterChip(
              selected = false,
              onClick = { onStartSleepTimerMinutes(mins) },
              label = { Text(String.format(strings.sleepTimerMinutesFmt, mins)) },
              colors = FilterChipDefaults.filterChipColors(
                containerColor = palette.pillSurface,
                labelColor = palette.textPrimary,
              ),
              modifier = Modifier.testTag("player_sleep_${mins}m_chip"),
            )
          }
          FilterChip(
            selected = playbackState.sleepTimerEndOfTrack,
            onClick = { onSetSleepTimerEndOfTrack(!playbackState.sleepTimerEndOfTrack) },
            label = { Text(strings.sleepTimerEndOfTrack) },
            colors = FilterChipDefaults.filterChipColors(
              selectedContainerColor = accent.copy(alpha = 0.22f),
              selectedLabelColor = accent,
              containerColor = palette.pillSurface,
              labelColor = palette.textPrimary,
            ),
            modifier = Modifier.testTag("player_sleep_eot_chip"),
          )
        }

        HorizontalDivider(color = palette.border)

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          OutlinedButton(
            onClick = {
              showOptionsSheet = false
              onOpenLyrics(track.id)
            },
            border = BorderStroke(1.dp, palette.border),
            modifier = Modifier
              .weight(1f)
              .height(48.dp)
              .testTag("player_options_lyrics_btn"),
          ) {
            Icon(Icons.Rounded.Lyrics, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(strings.lyrics, color = palette.textPrimary)
          }
          OutlinedButton(
            onClick = {
              showOptionsSheet = false
              shareAudioTrack(context, track, strings.shareFailedMsg)
            },
            border = BorderStroke(1.dp, palette.border),
            modifier = Modifier
              .weight(1f)
              .height(48.dp)
              .testTag("player_share_button"),
          ) {
            Icon(Icons.Rounded.Share, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(strings.shareTrack, color = palette.textPrimary)
          }
        }
      }
    }
  }

  if (showQueueSheet) {
    val sheetQueueListState = rememberLazyListState()
    LaunchedEffect(showQueueSheet, playbackState.currentIndex) {
      if (playbackState.currentIndex in playbackState.queue.indices) {
        sheetQueueListState.scrollToItem((playbackState.currentIndex - 1).coerceAtLeast(0))
      }
    }
    ModalBottomSheet(
      onDismissRequest = { showQueueSheet = false },
      containerColor = palette.sheetContainer,
      contentColor = palette.textPrimary,
      shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .navigationBarsPadding()
          .padding(horizontal = 20.dp)
          .padding(bottom = 26.dp),
      ) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 14.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = strings.queueSheetTitle,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = palette.textPrimary,
          )
          Text(
            text = "${playbackState.queue.size} ${strings.songCountLabel}",
            style = MaterialTheme.typography.titleMedium,
            color = palette.textSecondary,
          )
        }

        LazyColumn(
          state = sheetQueueListState,
          modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 360.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          itemsIndexed(playbackState.queue) { idx, qTrack ->
            val isCur = idx == playbackState.currentIndex
            Surface(
              shape = RoundedCornerShape(16.dp),
              color = if (isCur) accent.copy(alpha = 0.16f) else palette.pillSurface.copy(alpha = 0.55f),
              border = BorderStroke(
                width = 1.dp,
                color = if (isCur) accent else palette.border.copy(alpha = 0.5f),
              ),
              onClick = {
                onJumpToQueueIndex(idx)
                showQueueSheet = false
              },
              modifier = Modifier
                .fillMaxWidth()
                .testTag("queue_item_$idx"),
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                AlbumArtImage(artUri = qTrack.albumArtUri, size = 48.dp, cornerRadius = 12.dp)
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text = qTrack.displayTitle,
                    style = MaterialTheme.typography.titleSmall.copy(textDirection = TextDirection.Content),
                    fontWeight = if (isCur) FontWeight.Bold else FontWeight.SemiBold,
                    color = if (isCur) accent else palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                  Spacer(Modifier.height(2.dp))
                  val qHasLyrics = lyricsAvailableIds.hasLyricsForTrack(qTrack.id)
                  Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                      text = qTrack.displayArtist,
                      style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Content),
                      color = palette.textSecondary,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                      modifier = Modifier.weight(1f, fill = false),
                    )
                    if (qHasLyrics) {
                      Spacer(Modifier.width(6.dp))
                      SonvaLrcBadge(modifier = Modifier.testTag("queue_lrc_badge_${qTrack.id}"))
                    }
                  }
                }
                Spacer(Modifier.width(8.dp))
                if (isCur) {
                  Icon(
                    imageVector = Icons.Rounded.GraphicEq,
                    contentDescription = strings.nowPlaying,
                    tint = accent,
                    modifier = Modifier.size(20.dp),
                  )
                } else {
                  Text(
                    text = formatDurationMs(qTrack.durationMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textMuted,
                  )
                }
              }
            }
          }
        }
      }
    }
  }

  val activeLyricPair = remember(lyricsState.lines, playbackState.positionMs, lyricsState.syncOffsetMs) {
    val lines = lyricsState.lines
    if (lines.isEmpty()) {
      null to null
    } else {
      val idx = LyricsParser.findActiveLineIndex(
        lines,
        (playbackState.positionMs + lyricsState.syncOffsetMs).coerceAtLeast(0L),
      )
      if (idx in lines.indices) {
        lines[idx].text to lines.getOrNull(idx + 1)?.text
      } else {
        lines.firstOrNull()?.text to lines.getOrNull(1)?.text
      }
    }
  }

  val density = LocalDensity.current
  val closeThresholdPx = with(density) { 88.dp.toPx() }
  val topBarSlidePx = with(density) { 14.dp.toPx() }
  val lowerChromeSlidePx = with(density) { 20.dp.toPx() }
  var dragOffsetY by remember { mutableFloatStateOf(0f) }
  var isDraggingDown by remember { mutableStateOf(false) }
  var closeTriggered by remember { mutableStateOf(false) }
  val animatedOffsetY by animateFloatAsState(
    targetValue = dragOffsetY,
    animationSpec = if (isDraggingDown) snap() else spring(),
    label = "player_swipe_down_offset",
  )

  val latestMorphProgress by rememberUpdatedState(morphProgress)
  val effectiveProgress = if (isMorphControlled) morphProgress.coerceIn(0f, 1f) else 1f
  val backgroundAlpha = if (isMorphControlled) (effectiveProgress / 0.50f).coerceIn(0f, 1f) else 1f
  val haloReveal = if (isMorphControlled) ((effectiveProgress - 0.55f) / 0.35f).coerceIn(0f, 1f) else 1f
  val chromeReveal = if (isMorphControlled) ((effectiveProgress - 0.64f) / 0.36f).coerceIn(0f, 1f) else 1f
  val staticArtworkAlpha = if (isMorphControlled && effectiveProgress < 0.995f) 0f else 1f

  // Responsive root container: honors LIGHT, DARK, COLORFUL without hiding AppBackgroundLayer!
  Box(
    modifier = Modifier
      .fillMaxSize()
      .graphicsLayer {
        if (!isMorphControlled) {
          translationY = animatedOffsetY
          alpha = (1f - (animatedOffsetY / 1200f)).coerceIn(0.60f, 1f)
        }
      }
      .testTag("music_player_root_${glass.themeMode.wireName}")
      .pointerInput(isMorphControlled) {
        var draggingMorph = false
        var cumulativeUp = 0f
        detectVerticalDragGestures(
          onDragStart = {
            isDraggingDown = false
            draggingMorph = false
            cumulativeUp = 0f
          },
          onDragEnd = {
            if (isMorphControlled) {
              if (draggingMorph) {
                onMorphDragEnd()
              }
              draggingMorph = false
            } else {
              isDraggingDown = false
              if (dragOffsetY >= closeThresholdPx && !closeTriggered) {
                closeTriggered = true
                onClose()
              } else {
                dragOffsetY = 0f
              }
            }
            cumulativeUp = 0f
          },
          onDragCancel = {
            if (isMorphControlled) {
              if (draggingMorph) {
                onMorphDragCancel()
              }
              draggingMorph = false
            } else {
              isDraggingDown = false
              dragOffsetY = 0f
            }
            cumulativeUp = 0f
          },
          onVerticalDrag = { change, dragAmount ->
            if (isMorphControlled) {
              if (draggingMorph || dragAmount > 0f || latestMorphProgress < 0.995f) {
                change.consume()
                if (!draggingMorph) {
                  draggingMorph = true
                  onMorphDragStart()
                }
                onMorphDragDelta(dragAmount)
                cumulativeUp = 0f
              } else {
                cumulativeUp += dragAmount
                if (cumulativeUp < -56f) {
                  showQueueSheet = true
                  cumulativeUp = 0f
                }
              }
            } else {
              if (dragOffsetY > 0f || dragAmount > 0f) {
                isDraggingDown = true
                dragOffsetY = (dragOffsetY + dragAmount).coerceAtLeast(0f)
                cumulativeUp = 0f
              } else {
                cumulativeUp += dragAmount
                if (cumulativeUp < -56f) {
                  showQueueSheet = true
                  cumulativeUp = 0f
                }
              }
            }
          },
        )
      },
  ) {
    val artModel: Any? = remember(track?.albumArtUri) {
      val clean = track?.albumArtUri?.trim().orEmpty()
      when {
        clean.isEmpty() -> null
        clean.startsWith("/") -> File(clean)
        else -> Uri.parse(clean)
      }
    }

    // Subtle album-art ambient layer scaled per ThemeMode so LIGHT stays bright,
    // DARK stays true OLED black, and COLORFUL lets wallpaper + accent glass shine!
    val artBlurAlpha = when (glass.themeMode) {
      SonvaThemeMode.LIGHT -> 0.16f
      SonvaThemeMode.DARK -> 0.24f
      SonvaThemeMode.COLORFUL -> 0.28f
    }
    Box(
      modifier = Modifier
        .fillMaxSize()
        .graphicsLayer { alpha = backgroundAlpha },
    ) {
      if (artModel != null) {
        SubcomposeAsyncImage(
          model = artModel,
          contentDescription = null,
          contentScale = ContentScale.Crop,
          modifier = Modifier
            .fillMaxSize()
            .blur(46.dp)
            .alpha(artBlurAlpha),
        )
      } else if (glass.themeMode != SonvaThemeMode.DARK) {
        Image(
          painter = painterResource(R.drawable.sonva_background),
          contentDescription = null,
          contentScale = ContentScale.Crop,
          modifier = Modifier
            .fillMaxSize()
            .blur(36.dp)
            .alpha(if (glass.themeMode == SonvaThemeMode.LIGHT) 0.10f else 0.18f),
        )
      }

      // Theme-aware atmospheric gradient wash
      val washColors = when (glass.themeMode) {
        SonvaThemeMode.LIGHT -> listOf(
          Color(0xFFF8FAFF).copy(alpha = 0.80f),
          accent.copy(alpha = 0.06f),
          Color(0xFFF1F5FB).copy(alpha = 0.90f),
        )
        SonvaThemeMode.DARK -> listOf(
          Color.Black.copy(alpha = 0.72f),
          Color(0xFF0A0A0D).copy(alpha = 0.84f),
          Color.Black.copy(alpha = 0.94f),
        )
        SonvaThemeMode.COLORFUL -> listOf(
          accent.copy(alpha = 0.18f),
          Color(0xFF0B101C).copy(alpha = 0.34f),
          Color(0xFF070A12).copy(alpha = 0.56f),
        )
      }
      Box(
        modifier = Modifier
          .fillMaxSize()
          .background(Brush.verticalGradient(washColors)),
      )
    }

    if (track == null) {
      Column(
        modifier = Modifier
          .fillMaxSize()
          .safeDrawingPadding()
          .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
      ) {
        Text(strings.noTracksFound, color = palette.textPrimary, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(16.dp))
        IconButton(onClick = onClose, modifier = Modifier.size(48.dp)) {
          Icon(
            Icons.Rounded.KeyboardArrowDown,
            contentDescription = stringResource(R.string.cd_back),
            tint = palette.textPrimary,
          )
        }
      }
      return@Box
    }

    BoxWithConstraints(
      modifier = Modifier
        .fillMaxSize()
        .safeDrawingPadding()
        .padding(horizontal = 20.dp, vertical = 10.dp),
    ) {
      val isWideLandscape = maxWidth >= 640.dp || maxWidth > maxHeight
      val activeBadgeText = when {
        playbackState.sleepTimerEndOfTrack -> strings.sleepTimerEndOfTrack
        playbackState.sleepTimerRemainingMs > 0L -> formatDurationMs(playbackState.sleepTimerRemainingMs)
        abs(playbackState.playbackSpeed - 1.0f) >= 0.02f -> "${playbackState.playbackSpeed}x"
        else -> strings.nowPlaying
      }
      val hasActiveTimerOrSpeed = playbackState.sleepTimerEndOfTrack ||
        playbackState.sleepTimerRemainingMs > 0L ||
        abs(playbackState.playbackSpeed - 1.0f) >= 0.02f

      if (!isWideLandscape) {
        // PORTRAIT FULL PLAYER (structural LTR lock preserving bounds tests + responsive 3-mode tokens)
        var artDragX by remember { mutableFloatStateOf(0f) }
        val animatedArtX by animateFloatAsState(targetValue = artDragX, label = "art_swipe_x")

        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
          Column(
            modifier = Modifier
              .fillMaxSize()
              .testTag("player_portrait_layout"),
            horizontalAlignment = Alignment.CenterHorizontally,
          ) {
            Box(
              modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                  alpha = chromeReveal
                  translationY = (1f - chromeReveal) * -topBarSlidePx
                },
            ) {
              PlayerTopBar(
                isFavorite = playbackState.isFavorite,
                centerBadgeText = activeBadgeText,
                hasActiveTimerOrSpeed = hasActiveTimerOrSpeed,
                accent = accent,
                palette = palette,
                onClose = onClose,
                onOpenOptions = { showOptionsSheet = true },
                onToggleFavorite = onToggleFavorite,
                onAddToPlaylist = { showAddToPlaylist = true },
              )
            }

            Spacer(Modifier.weight(0.35f))

            // Ambient radial halo + Swipeable Album Art Card (swipe left/right to skip track)
            Box(
              contentAlignment = Alignment.Center,
              modifier = Modifier.pointerInput(track.id) {
                detectHorizontalDragGestures(
                  onDragEnd = {
                    if (artDragX < -90f) onNext() else if (artDragX > 90f) onPrevious()
                    artDragX = 0f
                  },
                  onDragCancel = { artDragX = 0f },
                  onHorizontalDrag = { change, dragAmount ->
                    change.consume()
                    artDragX = (artDragX + dragAmount).coerceIn(-160f, 160f)
                  },
                )
              },
            ) {
              Canvas(
                modifier = Modifier
                  .size(318.dp)
                  .graphicsLayer { alpha = haloReveal },
              ) {
                drawCircle(
                  brush = Brush.radialGradient(
                    colors = listOf(
                      accent.copy(alpha = if (playbackState.playing) 0.24f else 0.12f),
                      Color.Transparent,
                    ),
                  ),
                )
              }

              Surface(
                shape = RoundedCornerShape(24.dp),
                color = palette.cardSurface,
                border = BorderStroke(1.dp, palette.border),
                shadowElevation = if (glass.isLight) 14.dp else 18.dp,
                modifier = Modifier
                  .size(286.dp)
                  .onGloballyPositioned { coords ->
                    if (coords.isAttached) {
                      onArtworkBoundsChanged?.invoke(coords.boundsInRoot())
                    }
                  }
                  .graphicsLayer {
                    translationX = animatedArtX * 0.45f
                    rotationZ = animatedArtX * 0.025f
                    alpha = staticArtworkAlpha
                  },
              ) {
                AlbumArtImage(
                  artUri = track.albumArtUri,
                  size = 286.dp,
                  cornerRadius = 24.dp,
                )
              }
            }

            Spacer(Modifier.height(20.dp))

            Column(
              modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                  alpha = chromeReveal
                  translationY = (1f - chromeReveal) * lowerChromeSlidePx
                },
              horizontalAlignment = Alignment.CenterHorizontally,
            ) {
              Text(
                text = track.displayTitle,
                style = MaterialTheme.typography.headlineSmall.copy(textDirection = TextDirection.Content),
                color = palette.textPrimary,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 1,
                modifier = Modifier
                  .fillMaxWidth()
                  .basicMarquee(),
              )
              Spacer(Modifier.height(6.dp))
              Text(
                text = if (track.album.isNotBlank()) "${track.displayArtist} • ${track.album}" else track.displayArtist,
                style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Content),
                color = palette.textSecondary,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )

              Spacer(Modifier.height(6.dp))

              PlayerInlineSeekRow(
                positionMs = playbackState.positionMs,
                durationMs = playbackState.durationMs,
                accent = accent,
                palette = palette,
                onSeekTo = onSeekTo,
              )

              Spacer(Modifier.height(6.dp))

              // 2-line centered synced lyrics preview directly beneath the slider (borderless in portrait)
              Box(
                modifier = Modifier
                  .fillMaxWidth()
                  .heightIn(min = 48.dp)
                  .clip(RoundedCornerShape(14.dp))
                  .clickable(onClick = { onOpenLyrics(track.id) })
                  .testTag("player_lyric_preview_pill"),
                contentAlignment = Alignment.Center,
              ) {
                Column(
                  horizontalAlignment = Alignment.CenterHorizontally,
                  modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                  val firstLine = activeLyricPair.first
                  val secondLine = activeLyricPair.second
                  if (!firstLine.isNullOrBlank()) {
                    Text(
                      text = firstLine,
                      style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Content),
                      color = palette.textPrimary,
                      fontWeight = FontWeight.Medium,
                      textAlign = TextAlign.Center,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                    if (!secondLine.isNullOrBlank()) {
                      Spacer(Modifier.height(3.dp))
                      Text(
                        text = secondLine,
                        style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Content),
                        color = palette.textSecondary,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                      )
                    }
                  } else {
                    Text(
                      text = strings.lyrics,
                      style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Content),
                      color = palette.textMuted,
                      textAlign = TextAlign.Center,
                    )
                  }
                }
              }
            }

            Spacer(Modifier.weight(0.55f))

            Column(
              modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                  alpha = chromeReveal
                  translationY = (1f - chromeReveal) * lowerChromeSlidePx
                },
              horizontalAlignment = Alignment.CenterHorizontally,
            ) {
              PlayerTransportControls(
                playing = playbackState.playing,
                shuffleMode = playbackState.shuffleMode,
                repeatMode = playbackState.repeatMode,
                accent = accent,
                palette = palette,
                onToggleShuffle = onToggleShuffle,
                onPrevious = onPrevious,
                onPlayPause = onPlayPause,
                onNext = onNext,
                onCycleRepeat = onCycleRepeat,
              )

              Spacer(Modifier.height(14.dp))

              // Clean 3-icon Bottom Dock Card (Queue | Equalizer | Audio Cutter)
              Surface(
                shape = RoundedCornerShape(20.dp),
                color = palette.cardSurface,
                border = BorderStroke(1.dp, palette.border),
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(bottom = 6.dp),
              ) {
                Row(
                  modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                  horizontalArrangement = Arrangement.SpaceEvenly,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  DockIcon(
                    icon = Icons.AutoMirrored.Rounded.QueueMusic,
                    cd = stringResource(R.string.cd_queue),
                    tag = "player_queue_button",
                    tint = palette.textSecondary,
                    onClick = { showQueueSheet = true },
                  )
                  DockIcon(
                    icon = Icons.Rounded.GraphicEq,
                    cd = stringResource(R.string.cd_equalizer),
                    tag = "player_eq_button",
                    tint = accent,
                    onClick = onOpenEqualizer,
                  )
                  DockIcon(
                    icon = Icons.Rounded.ContentCut,
                    cd = stringResource(R.string.cd_cutter),
                    tag = "player_cutter_button",
                    tint = palette.textSecondary,
                    onClick = { onOpenCutter(track.id) },
                  )
                }
              }
            }
          }
        }
      } else {
        // LANDSCAPE 3-COLUMN PLAYER (theme-adaptive across LIGHT / DARK / COLORFUL)
        val queueListState = rememberLazyListState()
        val lyricsListState = rememberLazyListState()
        val activeLyricIdx = remember(lyricsState.lines, playbackState.positionMs, lyricsState.syncOffsetMs) {
          if (lyricsState.lines.isEmpty()) -1
          else LyricsParser.findActiveLineIndex(
            lyricsState.lines,
            (playbackState.positionMs + lyricsState.syncOffsetMs).coerceAtLeast(0L),
          )
        }

        LaunchedEffect(playbackState.currentIndex, playbackState.queue.size) {
          if (playbackState.currentIndex in playbackState.queue.indices) {
            queueListState.animateScrollToItem(
              index = (playbackState.currentIndex - 1).coerceAtLeast(0),
            )
          }
        }

        LaunchedEffect(activeLyricIdx) {
          if (activeLyricIdx >= 0 && activeLyricIdx < lyricsState.lines.size) {
            lyricsListState.animateScrollToItem(
              index = (activeLyricIdx - 1).coerceAtLeast(0),
            )
          }
        }

        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
          Column(
            modifier = Modifier
              .fillMaxSize()
              .graphicsLayer { alpha = chromeReveal }
              .testTag("player_landscape_layout"),
          ) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 6.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                IconButton(
                  onClick = onClose,
                  modifier = Modifier
                    .size(48.dp)
                    .testTag("player_close_button"),
                ) {
                  Icon(
                    Icons.Rounded.KeyboardArrowDown,
                    contentDescription = stringResource(R.string.cd_back),
                    tint = palette.textPrimary,
                    modifier = Modifier.size(28.dp),
                  )
                }

                Surface(
                  shape = RoundedCornerShape(50),
                  color = if (hasActiveTimerOrSpeed) accent.copy(alpha = 0.18f) else palette.pillSurface,
                  border = BorderStroke(1.dp, if (hasActiveTimerOrSpeed) accent else palette.border),
                  onClick = { showOptionsSheet = true },
                  modifier = Modifier
                    .heightIn(min = 40.dp)
                    .testTag("player_options_pill"),
                ) {
                  Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                  ) {
                    Icon(
                      imageVector = Icons.Rounded.Tune,
                      contentDescription = null,
                      tint = if (hasActiveTimerOrSpeed) accent else palette.textSecondary,
                      modifier = Modifier.size(16.dp),
                    )
                    Text(
                      text = activeBadgeText,
                      style = MaterialTheme.typography.labelLarge,
                      fontWeight = FontWeight.SemiBold,
                      color = if (hasActiveTimerOrSpeed) accent else palette.textPrimary,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                  }
                }
              }

              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
              ) {
                IconButton(
                  onClick = { showAddToPlaylist = true },
                  modifier = Modifier
                    .size(48.dp)
                    .testTag("player_playlist_add_button"),
                ) {
                  Icon(
                    imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                    contentDescription = stringResource(R.string.cd_add_to_playlist),
                    tint = palette.textPrimary,
                    modifier = Modifier.size(24.dp),
                  )
                }
                IconButton(
                  onClick = onOpenEqualizer,
                  modifier = Modifier
                    .size(48.dp)
                    .testTag("player_dock_eq_button"),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.GraphicEq,
                    contentDescription = strings.equalizer,
                    tint = palette.textPrimary,
                    modifier = Modifier.size(24.dp),
                  )
                }
                IconButton(
                  onClick = { onOpenCutter(track.id) },
                  modifier = Modifier
                    .size(48.dp)
                    .testTag("player_dock_cutter_button"),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.ContentCut,
                    contentDescription = strings.audioCutter,
                    tint = palette.textPrimary,
                    modifier = Modifier.size(24.dp),
                  )
                }
              }
            }

            Row(
              modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(14.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
            // LEFT PANE: Rounded Album Art + Pill Transport Card + Artist & Title
            Column(
              modifier = Modifier
                .weight(0.29f)
                .fillMaxHeight()
                .testTag("player_art_controls_pane"),
              horizontalAlignment = Alignment.CenterHorizontally,
              verticalArrangement = Arrangement.Center,
            ) {
              BoxWithConstraints(
                modifier = Modifier
                  .weight(1f, fill = false)
                  .fillMaxWidth(),
                contentAlignment = Alignment.Center,
              ) {
                val artSize = minOf(maxWidth, maxHeight).coerceAtLeast(96.dp)
                Surface(
                  shape = RoundedCornerShape(22.dp),
                  color = palette.cardSurface,
                  border = BorderStroke(1.dp, palette.border),
                  shadowElevation = 12.dp,
                  modifier = Modifier.size(artSize),
                ) {
                  AlbumArtImage(
                    artUri = track.albumArtUri,
                    size = artSize,
                    cornerRadius = 22.dp,
                  )
                }
              }

              Spacer(Modifier.height(10.dp))

              Surface(
                shape = RoundedCornerShape(20.dp),
                color = palette.cardSurface,
                border = BorderStroke(1.dp, palette.border),
                modifier = Modifier.fillMaxWidth(),
              ) {
                Row(
                  modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 7.dp),
                  horizontalArrangement = Arrangement.SpaceEvenly,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  IconButton(
                    onClick = onPrevious,
                    modifier = Modifier
                      .size(48.dp)
                      .testTag("player_prev_button"),
                  ) {
                    Icon(
                      imageVector = Icons.Rounded.SkipPrevious,
                      contentDescription = stringResource(R.string.cd_previous),
                      tint = palette.textPrimary,
                      modifier = Modifier.size(26.dp),
                    )
                  }

                  SonvaConcavePlayPauseButton(
                    playing = playbackState.playing,
                    onClick = onPlayPause,
                    size = 50.dp,
                    iconSize = 26.dp,
                    accent = accent,
                    testTag = "player_play_pause_button",
                  )

                  IconButton(
                    onClick = onNext,
                    modifier = Modifier
                      .size(48.dp)
                      .testTag("player_next_button"),
                  ) {
                    Icon(
                      imageVector = Icons.Rounded.SkipNext,
                      contentDescription = stringResource(R.string.cd_next),
                      tint = palette.textPrimary,
                      modifier = Modifier.size(26.dp),
                    )
                  }
                }
              }

              Spacer(Modifier.height(10.dp))

              Text(
                text = track.displayArtist,
                style = MaterialTheme.typography.titleMedium.copy(textDirection = TextDirection.Content),
                fontWeight = FontWeight.Bold,
                color = accent,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
              )
              Spacer(Modifier.height(3.dp))
              Text(
                text = track.displayTitle,
                style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Content),
                color = palette.textSecondary,
                textAlign = TextAlign.Center,
                maxLines = 1,
                modifier = Modifier
                  .fillMaxWidth()
                  .basicMarquee(),
              )
            }

            // CENTER PANE: Scrollable Curved Queue List + Luminous Gold Curved Divider
            Box(
              modifier = Modifier
                .weight(0.37f)
                .fillMaxHeight()
                .testTag("player_queue_pane"),
            ) {
              LazyColumn(
                state = queueListState,
                modifier = Modifier
                  .fillMaxSize()
                  .padding(end = 18.dp),
                contentPadding = PaddingValues(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                itemsIndexed(playbackState.queue) { idx, qTrack ->
                  val isCur = idx == playbackState.currentIndex
                  val curveEndIndent = when (abs(idx - playbackState.currentIndex)) {
                    0 -> 0.dp
                    1 -> 5.dp
                    else -> 10.dp
                  }
                  Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (isCur) accent.copy(alpha = 0.16f) else palette.cardSurface,
                    border = BorderStroke(
                      1.dp,
                      if (isCur) accent else palette.border,
                    ),
                    onClick = { onJumpToQueueIndex(idx) },
                    modifier = Modifier
                      .fillMaxWidth()
                      .padding(end = curveEndIndent)
                      .testTag("queue_item_$idx"),
                  ) {
                    Row(
                      modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                      verticalAlignment = Alignment.CenterVertically,
                    ) {
                      AlbumArtImage(
                        artUri = qTrack.albumArtUri,
                        size = 38.dp,
                        cornerRadius = 8.dp,
                      )
                      Spacer(Modifier.width(10.dp))
                      Column(modifier = Modifier.weight(1f)) {
                        Text(
                          text = qTrack.displayTitle,
                          style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Content),
                          fontWeight = if (isCur) FontWeight.Bold else FontWeight.Medium,
                          color = if (isCur) accent else palette.textPrimary,
                          maxLines = 1,
                          overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                          text = formatDurationMs(qTrack.durationMs),
                          style = MaterialTheme.typography.labelSmall,
                          color = palette.textMuted,
                        )
                      }
                    }
                  }
                }
              }

              // Luminous metallic Gold curved divider bowing toward Region 1
              Canvas(
                modifier = Modifier
                  .align(Alignment.CenterEnd)
                  .width(18.dp)
                  .fillMaxHeight()
                  .padding(vertical = 8.dp)
                  .testTag("landscape_gold_curved_divider"),
              ) {
                val geom = computeGoldDividerGeometry(
                  widthPx = size.width,
                  heightPx = size.height,
                  startInsetPx = 3.dp.toPx(),
                  endInsetPx = 2.dp.toPx(),
                )
                val arcPath = Path().apply {
                  moveTo(geom.startX, 0f)
                  quadraticTo(geom.ctrlX, geom.midY, geom.startX, size.height)
                }

                drawPath(
                  path = arcPath,
                  brush = Brush.verticalGradient(
                    colorStops = arrayOf(
                      0.00f to Color.Transparent,
                      0.25f to Color(0xFFF6C453).copy(alpha = 0.08f),
                      0.50f to Color(0xFFFFD875).copy(alpha = 0.16f),
                      0.75f to Color(0xFFF6C453).copy(alpha = 0.08f),
                      1.00f to Color.Transparent,
                    ),
                  ),
                  style = Stroke(width = 8.dp.toPx(), cap = StrokeCap.Round),
                )

                drawPath(
                  path = arcPath,
                  brush = Brush.verticalGradient(
                    colorStops = arrayOf(
                      0.00f to Color.Transparent,
                      0.20f to Color(0xFFF6C453).copy(alpha = 0.22f),
                      0.50f to Color(0xFFFFDF8E).copy(alpha = 0.34f),
                      0.80f to Color(0xFFF6C453).copy(alpha = 0.22f),
                      1.00f to Color.Transparent,
                    ),
                  ),
                  style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round),
                )

                drawPath(
                  path = arcPath,
                  brush = Brush.verticalGradient(
                    colorStops = arrayOf(
                      0.00f to Color(0xFFC88A2B).copy(alpha = 0.18f),
                      0.18f to Color(0xFFE5B14B).copy(alpha = 0.80f),
                      0.50f to Color(0xFFFFE6A1),
                      0.82f to Color(0xFFE5B14B).copy(alpha = 0.80f),
                      1.00f to Color(0xFFC88A2B).copy(alpha = 0.18f),
                    ),
                  ),
                  style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round),
                )

                val dotCenter = Offset(geom.apexX, geom.midY)
                drawCircle(
                  brush = Brush.radialGradient(
                    colors = listOf(
                      Color(0xFFFFE6A1).copy(alpha = 0.45f),
                      Color(0xFFF6C453).copy(alpha = 0.16f),
                      Color.Transparent,
                    ),
                    center = dotCenter,
                    radius = 8.dp.toPx(),
                  ),
                  radius = 8.dp.toPx(),
                  center = dotCenter,
                )
                drawCircle(
                  brush = Brush.radialGradient(
                    colors = listOf(Color(0xFFFFF5CC), Color(0xFFE7B348), Color(0xFFC88A2B)),
                    center = Offset(geom.apexX - 0.6.dp.toPx(), geom.midY - 0.6.dp.toPx()),
                    radius = 3.6.dp.toPx(),
                  ),
                  radius = 3.2.dp.toPx(),
                  center = dotCenter,
                )
              }
            }

            // RIGHT PANE (Region 1): Theme-aware Lyrics Card + Slim Seek Bar & Times + Repeat/Heart/Shuffle Row
            Column(
              modifier = Modifier
                .weight(0.34f)
                .fillMaxHeight()
                .testTag("player_lyrics_seek_pane"),
              verticalArrangement = Arrangement.SpaceBetween,
            ) {
              Surface(
                shape = RoundedCornerShape(22.dp),
                color = palette.cardSurface,
                border = BorderStroke(1.dp, palette.border),
                onClick = { onOpenLyrics(track.id) },
                modifier = Modifier
                  .weight(1f)
                  .fillMaxWidth()
                  .testTag("player_lyric_preview_pill"),
              ) {
                if (lyricsState.lines.isNotEmpty()) {
                  LazyColumn(
                    state = lyricsListState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                  ) {
                    itemsIndexed(lyricsState.lines) { idx, line ->
                      val isActive = idx == activeLyricIdx
                      Text(
                        text = line.text,
                        style = (if (isActive) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium)
                          .copy(textDirection = TextDirection.Content),
                        fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                        color = if (isActive) palette.textPrimary else palette.textMuted,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                      )
                    }
                  }
                } else {
                  Box(
                    modifier = Modifier
                      .fillMaxSize()
                      .padding(16.dp),
                    contentAlignment = Alignment.Center,
                  ) {
                    Text(
                      text = strings.lyrics,
                      style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Content),
                      color = palette.textMuted,
                      textAlign = TextAlign.Center,
                    )
                  }
                }
              }

              Spacer(Modifier.height(2.dp))

              val dur = playbackState.durationMs.coerceAtLeast(1L)
              val pos = playbackState.positionMs.coerceIn(0L, dur)
              SonvaSlimSeekBar(
                positionMs = pos,
                durationMs = dur,
                accent = accent,
                palette = palette,
                onSeekTo = onSeekTo,
                modifier = Modifier.fillMaxWidth(),
              )

              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Text(
                  text = formatDurationMs(pos),
                  style = MaterialTheme.typography.labelMedium,
                  color = palette.textSecondary,
                  modifier = Modifier.testTag("player_elapsed_time"),
                )
                Text(
                  text = formatDurationMs(dur),
                  style = MaterialTheme.typography.labelMedium,
                  color = palette.textSecondary,
                  modifier = Modifier.testTag("player_total_time"),
                )
              }

              Spacer(Modifier.height(6.dp))

              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                IconButton(
                  onClick = onCycleRepeat,
                  modifier = Modifier
                    .size(48.dp)
                    .testTag("player_repeat_button"),
                ) {
                  Icon(
                    imageVector = if (playbackState.repeatMode == 1) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                    contentDescription = stringResource(R.string.cd_repeat),
                    tint = if (playbackState.repeatMode > 0) accent else palette.textPrimary,
                    modifier = Modifier.size(26.dp),
                  )
                }

                IconButton(
                  onClick = onToggleFavorite,
                  modifier = Modifier
                    .size(48.dp)
                    .testTag("player_favorite_button"),
                ) {
                  Icon(
                    imageVector = if (playbackState.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    contentDescription = stringResource(R.string.cd_favorite),
                    tint = if (playbackState.isFavorite) Color(0xFFFF4D6D) else palette.textPrimary,
                    modifier = Modifier.size(26.dp),
                  )
                }

                IconButton(
                  onClick = onToggleShuffle,
                  modifier = Modifier
                    .size(48.dp)
                    .testTag("player_shuffle_button"),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.Shuffle,
                    contentDescription = stringResource(R.string.cd_shuffle),
                    tint = if (playbackState.shuffleMode) accent else palette.textPrimary,
                    modifier = Modifier.size(26.dp),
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

@Composable
private fun PlayerTopBar(
  isFavorite: Boolean,
  centerBadgeText: String,
  hasActiveTimerOrSpeed: Boolean,
  accent: Color,
  palette: MusicPlayerPalette,
  onClose: () -> Unit,
  onOpenOptions: () -> Unit,
  onToggleFavorite: () -> Unit,
  onAddToPlaylist: () -> Unit,
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    IconButton(
      onClick = onClose,
      modifier = Modifier
        .size(48.dp)
        .testTag("player_close_button"),
    ) {
      Icon(
        Icons.Rounded.KeyboardArrowDown,
        contentDescription = stringResource(R.string.cd_back),
        tint = palette.textPrimary,
        modifier = Modifier.size(30.dp),
      )
    }

    // Center clickable Playback Options Pill (Speed + Sleep Timer + Share)
    Surface(
      shape = RoundedCornerShape(50),
      color = if (hasActiveTimerOrSpeed) accent.copy(alpha = 0.18f) else palette.pillSurface,
      border = BorderStroke(1.dp, if (hasActiveTimerOrSpeed) accent else palette.border),
      onClick = onOpenOptions,
      modifier = Modifier
        .heightIn(min = 38.dp)
        .testTag("player_options_pill"),
    ) {
      Row(
        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Icon(
          imageVector = Icons.Rounded.Tune,
          contentDescription = null,
          tint = if (hasActiveTimerOrSpeed) accent else palette.textSecondary,
          modifier = Modifier.size(16.dp),
        )
        Text(
          text = centerBadgeText,
          style = MaterialTheme.typography.labelLarge,
          fontWeight = FontWeight.SemiBold,
          color = if (hasActiveTimerOrSpeed) accent else palette.textPrimary,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }

    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
      IconButton(
        onClick = onToggleFavorite,
        modifier = Modifier
          .size(48.dp)
          .testTag("player_favorite_button"),
      ) {
        Icon(
          imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
          contentDescription = stringResource(R.string.cd_favorite),
          tint = if (isFavorite) Color(0xFFFF4D6D) else palette.textPrimary,
          modifier = Modifier.size(26.dp),
        )
      }
      IconButton(
        onClick = onAddToPlaylist,
        modifier = Modifier
          .size(48.dp)
          .testTag("player_playlist_add_button"),
      ) {
        Icon(
          imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
          contentDescription = stringResource(R.string.cd_add_to_playlist),
          tint = palette.textPrimary,
          modifier = Modifier.size(26.dp),
        )
      }
    }
  }
}

@Composable
private fun PlayerInlineSeekRow(
  positionMs: Long,
  durationMs: Long,
  accent: Color,
  palette: MusicPlayerPalette,
  onSeekTo: (Long) -> Unit,
) {
  val dur = durationMs.coerceAtLeast(1L)
  val pos = positionMs.coerceIn(0L, dur)
  CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .testTag("player_seek_row"),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text = formatDurationMs(pos),
        style = MaterialTheme.typography.labelMedium,
        color = palette.textSecondary,
        modifier = Modifier.testTag("player_elapsed_time"),
      )
      SonvaSlimSeekBar(
        positionMs = pos,
        durationMs = dur,
        accent = accent,
        palette = palette,
        onSeekTo = onSeekTo,
        modifier = Modifier
          .weight(1f)
          .padding(horizontal = 12.dp),
      )
      Text(
        text = formatDurationMs(dur),
        style = MaterialTheme.typography.labelMedium,
        color = palette.textSecondary,
        modifier = Modifier.testTag("player_total_time"),
      )
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SonvaSlimSeekBar(
  positionMs: Long,
  durationMs: Long,
  accent: Color,
  palette: MusicPlayerPalette,
  onSeekTo: (Long) -> Unit,
  modifier: Modifier = Modifier,
) {
  val dur = durationMs.coerceAtLeast(1L)
  val pos = positionMs.coerceIn(0L, dur)
  val interactionSource = remember { MutableInteractionSource() }
  val isDragged by interactionSource.collectIsDraggedAsState()
  val isPressed by interactionSource.collectIsPressedAsState()
  val isInteracting = isDragged || isPressed

  CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
    Slider(
      value = pos.toFloat() / dur.toFloat(),
      onValueChange = { frac -> onSeekTo((frac * dur).toLong()) },
      interactionSource = interactionSource,
      colors = SliderDefaults.colors(
        thumbColor = accent,
        activeTrackColor = accent,
        inactiveTrackColor = palette.inactiveTrack,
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
              .testTag("player_seek_thumb"),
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
                .border(0.75.dp, palette.thumbBorder, CircleShape),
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
            .testTag("player_seek_track"),
        ) {
          val trackH = size.height
          val corner = CornerRadius(trackH / 2f, trackH / 2f)
          drawRoundRect(
            color = palette.inactiveTrack,
            topLeft = Offset.Zero,
            size = Size(size.width, trackH),
            cornerRadius = corner,
          )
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
        }
      },
      modifier = modifier
        .heightIn(min = 48.dp)
        .testTag("player_seek_slider"),
    )
  }
}

@Composable
private fun PlayerTransportControls(
  playing: Boolean,
  shuffleMode: Boolean,
  repeatMode: Int,
  accent: Color,
  palette: MusicPlayerPalette,
  onToggleShuffle: () -> Unit,
  onPrevious: () -> Unit,
  onPlayPause: () -> Unit,
  onNext: () -> Unit,
  onCycleRepeat: () -> Unit,
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceEvenly,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    IconButton(
      onClick = onToggleShuffle,
      modifier = Modifier
        .size(48.dp)
        .testTag("player_shuffle_button"),
    ) {
      Icon(
        Icons.Rounded.Shuffle,
        contentDescription = stringResource(R.string.cd_shuffle),
        tint = if (shuffleMode) accent else palette.textSecondary,
      )
    }
    IconButton(
      onClick = onPrevious,
      modifier = Modifier
        .size(54.dp)
        .testTag("player_prev_button"),
    ) {
      Icon(
        Icons.Rounded.SkipPrevious,
        contentDescription = stringResource(R.string.cd_previous),
        tint = palette.textPrimary,
        modifier = Modifier.size(34.dp),
      )
    }
    SonvaConcavePlayPauseButton(
      playing = playing,
      onClick = onPlayPause,
      size = 68.dp,
      iconSize = 34.dp,
      accent = accent,
      testTag = "player_play_pause_button",
    )
    IconButton(
      onClick = onNext,
      modifier = Modifier
        .size(54.dp)
        .testTag("player_next_button"),
    ) {
      Icon(
        Icons.Rounded.SkipNext,
        contentDescription = stringResource(R.string.cd_next),
        tint = palette.textPrimary,
        modifier = Modifier.size(34.dp),
      )
    }
    IconButton(
      onClick = onCycleRepeat,
      modifier = Modifier
        .size(48.dp)
        .testTag("player_repeat_button"),
    ) {
      Icon(
        imageVector = if (repeatMode == 1) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
        contentDescription = stringResource(R.string.cd_repeat),
        tint = if (repeatMode > 0) accent else palette.textSecondary,
      )
    }
  }
}

@Composable
private fun DockIcon(
  icon: ImageVector,
  cd: String,
  tag: String,
  tint: Color,
  onClick: () -> Unit,
) {
  IconButton(
    onClick = onClick,
    modifier = Modifier
      .size(52.dp)
      .testTag(tag),
  ) {
    Icon(icon, contentDescription = cd, tint = tint, modifier = Modifier.size(26.dp))
  }
}

internal data class GoldDividerGeometry(
  val startX: Float,
  val ctrlX: Float,
  val apexX: Float,
  val midY: Float,
)

internal fun computeGoldDividerGeometry(
  widthPx: Float,
  heightPx: Float,
  startInsetPx: Float,
  endInsetPx: Float,
): GoldDividerGeometry {
  val startX = startInsetPx.coerceAtMost(widthPx * 0.4f)
  val ctrlX = (widthPx - endInsetPx).coerceAtLeast(startX + 1f)
  val apexX = (startX + ctrlX) / 2f
  val midY = heightPx / 2f
  return GoldDividerGeometry(
    startX = startX,
    ctrlX = ctrlX,
    apexX = apexX,
    midY = midY,
  )
}
