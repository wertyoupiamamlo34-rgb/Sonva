package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.PlaybackSnapshot
import com.example.ui.theme.LocalSonvaGlass

@Composable
fun MiniPlayer(
  playbackState: PlaybackSnapshot,
  onOpenPlayer: () -> Unit,
  onPlayPause: () -> Unit,
  onNext: () -> Unit,
  onPrevious: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val track = playbackState.currentTrack ?: return
  val glass = LocalSonvaGlass.current
  val accent = MaterialTheme.colorScheme.primary
  val morphState = LocalMiniPlayerMorphState.current
  val progress = if (playbackState.durationMs > 0L) {
    (playbackState.positionMs.toFloat() / playbackState.durationMs.toFloat()).coerceIn(0f, 1f)
  } else 0f

  val shape = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp, bottomStart = 10.dp, bottomEnd = 10.dp)
  val glassStyle = rememberSonvaBevelGlassStyle(glass)
  val morphAlpha = if (morphState != null && !morphState.isHandoffCollapsing) {
    (1f - morphState.progress * 5f).coerceIn(0f, 1f)
  } else {
    1f
  }

  CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
    Surface(
      shape = shape,
      color = glassStyle.baseFill,
      border = BorderStroke(1.dp, glassStyle.borderBrush),
      shadowElevation = 8.dp * morphAlpha,
      tonalElevation = 0.dp,
      modifier = modifier
        .fillMaxWidth()
        .onGloballyPositioned { coords ->
          morphState?.updateMiniBarBounds(coords)
        }
        .graphicsLayer {
          alpha = morphAlpha
        }
        .clip(shape)
        .pointerInput(track.id, morphState) {
          if (morphState != null) {
            detectVerticalDragGestures(
              onDragStart = { morphState.onDragStart() },
              onDragEnd = { morphState.onDragEnd() },
              onDragCancel = { morphState.onDragCancel() },
              onVerticalDrag = { change, dragAmount ->
                change.consume()
                morphState.onDragDelta(dragAmount)
              },
            )
          } else {
            detectVerticalDragGestures { _, dragAmount ->
              if (dragAmount < -18f) onOpenPlayer()
            }
          }
        }
        .clickable(
          enabled = morphState == null || !morphState.isActive,
          onClick = {
            if (morphState != null) {
              morphState.expand()
            } else {
              onOpenPlayer()
            }
          },
        )
        .testTag("mini_player_bar"),
    ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .background(glassStyle.bevelBrush),
    ) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        AlbumArtImage(
          artUri = track.albumArtUri,
          size = 42.dp,
          cornerRadius = 8.dp,
          modifier = Modifier.onGloballyPositioned { coords ->
            morphState?.updateMiniArtBounds(coords)
          },
        )
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = track.displayTitle,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            color = glass.textPrimary,
            maxLines = 1,
            modifier = Modifier.basicMarquee(),
          )
          Text(
            text = track.displayArtist,
            style = MaterialTheme.typography.labelMedium,
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }

        IconButton(
          onClick = onPrevious,
          modifier = Modifier
            .size(38.dp)
            .testTag("mini_prev_button"),
        ) {
          Icon(
            imageVector = Icons.Rounded.SkipPrevious,
            contentDescription = stringResource(R.string.cd_previous),
            tint = glass.textPrimary,
            modifier = Modifier.size(22.dp),
          )
        }

        SonvaConcavePlayPauseButton(
          playing = playbackState.playing,
          onClick = onPlayPause,
          size = 46.dp,
          iconSize = 24.dp,
          accent = accent,
          testTag = "mini_play_pause_button",
        )

        IconButton(
          onClick = onNext,
          modifier = Modifier
            .size(38.dp)
            .testTag("mini_next_button"),
        ) {
          Icon(
            imageVector = Icons.Rounded.SkipNext,
            contentDescription = stringResource(R.string.cd_next),
            tint = glass.textPrimary,
            modifier = Modifier.size(22.dp),
          )
        }
      }

      LinearProgressIndicator(
        progress = { progress },
        modifier = Modifier
          .fillMaxWidth()
          .height(2.dp),
        color = accent,
        trackColor = Color.Transparent,
      )
    }
  }
  }
}
