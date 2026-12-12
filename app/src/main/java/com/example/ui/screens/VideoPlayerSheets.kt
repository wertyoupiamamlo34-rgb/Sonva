package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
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
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.ClosedCaptionDisabled
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import com.example.R
import com.example.data.model.VideoItem
import com.example.playback.VideoPlaybackSnapshot
import com.example.ui.components.formatDurationMs
import com.example.ui.i18n.SonvaStrings

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VideoTracksBottomSheet(
  videoState: VideoPlaybackSnapshot,
  strings: SonvaStrings,
  chrome: VideoChromePalette,
  accent: Color,
  onSelectAudio: (groupIndex: Int, trackIndex: Int) -> Unit,
  onSelectSubtitle: (groupIndex: Int, trackIndex: Int) -> Unit,
  onDisableSubtitles: () -> Unit,
  onPickExternalSubtitle: () -> Unit,
  onDismiss: () -> Unit,
) {
  ModalBottomSheet(
    onDismissRequest = onDismiss,
    containerColor = chrome.menuFill,
    contentColor = chrome.textPrimary,
    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .verticalScroll(rememberScrollState())
        .navigationBarsPadding()
        .padding(horizontal = 20.dp)
        .padding(bottom = 26.dp)
        .testTag("video_tracks_sheet"),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Text(
        text = strings.videoAudioSubtitlesTitle,
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold,
        color = chrome.textPrimary,
      )

      SectionHeader(
        icon = Icons.Rounded.Audiotrack,
        title = strings.videoAudioTracksLabel,
        chrome = chrome,
        accent = accent,
      )

      if (videoState.audioTracks.isEmpty()) {
        Text(
          text = strings.videoNoTracksDetected,
          style = MaterialTheme.typography.bodyMedium,
          color = chrome.textSecondary,
          modifier = Modifier.padding(horizontal = 6.dp),
        )
      } else {
        videoState.audioTracks.forEachIndexed { idx, opt ->
          SelectableTrackRow(
            label = opt.label,
            selected = opt.selected,
            chrome = chrome,
            accent = accent,
            modifier = Modifier.testTag("video_audio_track_$idx"),
            onClick = {
              onSelectAudio(opt.groupIndex, opt.trackIndex)
              onDismiss()
            },
          )
        }
      }

      HorizontalDivider(color = chrome.border)

      SectionHeader(
        icon = Icons.Rounded.ClosedCaption,
        title = strings.videoSubtitlesLabel,
        chrome = chrome,
        accent = accent,
      )

      SelectableTrackRow(
        label = strings.videoSubtitlesOff,
        leadingIcon = Icons.Rounded.ClosedCaptionDisabled,
        selected = videoState.subtitlesDisabled || videoState.subtitleTracks.none { it.selected },
        chrome = chrome,
        accent = accent,
        modifier = Modifier.testTag("video_subtitles_off"),
        onClick = {
          onDisableSubtitles()
          onDismiss()
        },
      )

      videoState.subtitleTracks.forEachIndexed { idx, opt ->
        SelectableTrackRow(
          label = opt.label,
          selected = !videoState.subtitlesDisabled && opt.selected,
          chrome = chrome,
          accent = accent,
          modifier = Modifier.testTag("video_subtitle_track_$idx"),
          onClick = {
            onSelectSubtitle(opt.groupIndex, opt.trackIndex)
            onDismiss()
          },
        )
      }

      OutlinedButton(
        onClick = {
          onDismiss()
          onPickExternalSubtitle()
        },
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.5f)),
        modifier = Modifier
          .fillMaxWidth()
          .height(48.dp)
          .testTag("video_load_external_sub_button"),
      ) {
        Icon(Icons.Rounded.FileOpen, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(
          text = strings.videoLoadExternalSub,
          color = accent,
          fontWeight = FontWeight.SemiBold,
        )
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VideoProToolsBottomSheet(
  video: VideoItem,
  videoState: VideoPlaybackSnapshot,
  nightModeEnabled: Boolean,
  mirrorEnabled: Boolean,
  strings: SonvaStrings,
  chrome: VideoChromePalette,
  accent: Color,
  onSetAudioBoostPercent: (Int) -> Unit,
  onToggleNightMode: () -> Unit,
  onToggleMirror: () -> Unit,
  onToggleAutoPlayNext: () -> Unit,
  onSetPointA: () -> Unit,
  onSetPointB: () -> Unit,
  onClearAbLoop: () -> Unit,
  onStartSleepTimer: (Int) -> Unit,
  onCancelSleepTimer: () -> Unit,
  onDismiss: () -> Unit,
) {
  ModalBottomSheet(
    onDismissRequest = onDismiss,
    containerColor = chrome.menuFill,
    contentColor = chrome.textPrimary,
    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .verticalScroll(rememberScrollState())
        .navigationBarsPadding()
        .padding(horizontal = 20.dp)
        .padding(bottom = 28.dp)
        .testTag("video_pro_tools_sheet"),
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      Text(
        text = strings.videoProToolsTitle,
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold,
        color = chrome.textPrimary,
      )

      // 1. Software Volume Boost (100% -> 200%)
      Surface(
        shape = RoundedCornerShape(18.dp),
        color = chrome.pillFill,
        border = BorderStroke(1.dp, chrome.border),
      ) {
        Column(modifier = Modifier.padding(14.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              Icon(Icons.AutoMirrored.Rounded.VolumeUp, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
              Text(strings.videoAudioBoostLabel, fontWeight = FontWeight.SemiBold, color = chrome.textPrimary)
            }
            Text(
              text = "${100 + videoState.audioBoostPercent}%",
              fontWeight = FontWeight.Bold,
              color = if (videoState.audioBoostPercent > 0) accent else chrome.textSecondary,
            )
          }
          Slider(
            value = videoState.audioBoostPercent.toFloat(),
            onValueChange = { onSetAudioBoostPercent(it.toInt()) },
            valueRange = 0f..100f,
            colors = SliderDefaults.colors(
              thumbColor = accent,
              activeTrackColor = accent,
              inactiveTrackColor = chrome.textSecondary.copy(alpha = 0.25f),
            ),
            modifier = Modifier.testTag("video_boost_slider"),
          )
        }
      }

      // 2. Quick Toggles: Night Eye-Care, Mirror Flip, Auto-Play Next
      Surface(
        shape = RoundedCornerShape(18.dp),
        color = chrome.pillFill,
        border = BorderStroke(1.dp, chrome.border),
      ) {
        Column {
          ToggleToolRow(
            icon = Icons.Rounded.Bedtime,
            label = strings.videoNightModeLabel,
            checked = nightModeEnabled,
            onToggle = onToggleNightMode,
            chrome = chrome,
            accent = accent,
            testTag = "video_night_mode_toggle",
          )
          HorizontalDivider(color = chrome.border)
          ToggleToolRow(
            icon = Icons.Rounded.Flip,
            label = strings.videoMirrorLabel,
            checked = mirrorEnabled,
            onToggle = onToggleMirror,
            chrome = chrome,
            accent = accent,
            testTag = "video_mirror_toggle",
          )
          HorizontalDivider(color = chrome.border)
          ToggleToolRow(
            icon = Icons.Rounded.SkipNext,
            label = strings.videoAutoPlayNextLabel,
            checked = videoState.autoPlayNext,
            onToggle = onToggleAutoPlayNext,
            chrome = chrome,
            accent = accent,
            testTag = "video_autoplay_next_toggle",
          )
        }
      }

      // 3. A-B Loop
      Surface(
        shape = RoundedCornerShape(18.dp),
        color = chrome.pillFill,
        border = BorderStroke(1.dp, chrome.border),
      ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Rounded.Repeat, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
            Text(strings.videoAbLoopLabel, fontWeight = FontWeight.SemiBold, color = chrome.textPrimary)
          }
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            OutlinedButton(
              onClick = onSetPointA,
              modifier = Modifier
                .weight(1f)
                .height(48.dp)
                .testTag("video_ab_set_a"),
              border = BorderStroke(1.dp, if (videoState.abLoopStartMs != null) accent else chrome.border),
            ) {
              Text(
                text = videoState.abLoopStartMs?.let { "A: ${formatDurationMs(it)}" } ?: strings.videoAbSetA,
                color = if (videoState.abLoopStartMs != null) accent else chrome.textPrimary,
                maxLines = 1,
              )
            }
            OutlinedButton(
              onClick = onSetPointB,
              modifier = Modifier
                .weight(1f)
                .height(48.dp)
                .testTag("video_ab_set_b"),
              border = BorderStroke(1.dp, if (videoState.abLoopEndMs != null) accent else chrome.border),
            ) {
              Text(
                text = videoState.abLoopEndMs?.let { "B: ${formatDurationMs(it)}" } ?: strings.videoAbSetB,
                color = if (videoState.abLoopEndMs != null) accent else chrome.textPrimary,
                maxLines = 1,
              )
            }
            TextButton(
              onClick = onClearAbLoop,
              modifier = Modifier
                .height(48.dp)
                .testTag("video_ab_clear"),
            ) {
              Text(strings.videoAbClear, color = chrome.textSecondary)
            }
          }
        }
      }

      // 4. Sleep Timer
      Surface(
        shape = RoundedCornerShape(18.dp),
        color = chrome.pillFill,
        border = BorderStroke(1.dp, chrome.border),
      ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              Icon(Icons.Rounded.Timer, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
              Text(strings.sleepTimerTitle, fontWeight = FontWeight.SemiBold, color = chrome.textPrimary)
            }
            if (videoState.sleepTimerRemainingMs > 0L) {
              Text(
                text = formatDurationMs(videoState.sleepTimerRemainingMs),
                color = accent,
                fontWeight = FontWeight.Bold,
              )
            }
          }
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              FilterChip(
                selected = videoState.sleepTimerRemainingMs <= 0L,
                onClick = onCancelSleepTimer,
                label = { Text(strings.sleepTimerOff, maxLines = 1) },
                colors = FilterChipDefaults.filterChipColors(
                  selectedContainerColor = accent.copy(alpha = 0.22f),
                  selectedLabelColor = accent,
                  labelColor = chrome.textPrimary,
                ),
                modifier = Modifier
                  .weight(1f)
                  .heightIn(min = 48.dp)
                  .testTag("video_sleep_off"),
              )
              listOf(15, 30).forEach { mins ->
                FilterChip(
                  selected = false,
                  onClick = { onStartSleepTimer(mins) },
                  label = { Text(String.format(strings.sleepTimerMinutesFmt, mins), maxLines = 1) },
                  colors = FilterChipDefaults.filterChipColors(labelColor = chrome.textPrimary),
                  modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("video_sleep_${mins}m"),
                )
              }
            }
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              listOf(45, 60).forEach { mins ->
                FilterChip(
                  selected = false,
                  onClick = { onStartSleepTimer(mins) },
                  label = { Text(String.format(strings.sleepTimerMinutesFmt, mins), maxLines = 1) },
                  colors = FilterChipDefaults.filterChipColors(labelColor = chrome.textPrimary),
                  modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("video_sleep_${mins}m"),
                )
              }
            }
          }
        }
      }

      // 5. Real Media Details
      Surface(
        shape = RoundedCornerShape(18.dp),
        color = chrome.pillFill,
        border = BorderStroke(1.dp, chrome.border),
      ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Rounded.Info, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
            Text(strings.videoMediaInfoLabel, fontWeight = FontWeight.SemiBold, color = chrome.textPrimary)
          }
          val details = videoState.mediaDetails
          val res = if ((details?.width ?: 0) > 0 && (details?.height ?: 0) > 0) {
            "${details!!.width}x${details.height}"
          } else video.resolutionLabel
          val fps = details?.frameRate?.takeIf { it > 1f }?.let { " • ${it.toInt()} fps" }.orEmpty()
          if (res.isNotBlank()) {
            Text(
              text = "$res$fps",
              style = MaterialTheme.typography.bodySmall,
              color = chrome.textSecondary,
            )
          }
          val codecs = listOfNotNull(details?.videoCodec, details?.audioCodec).joinToString(" / ")
          if (codecs.isNotBlank()) {
            Text(
              text = codecs,
              style = MaterialTheme.typography.bodySmall,
              color = chrome.textSecondary,
            )
          }
          if (!video.path.isNullOrBlank()) {
            Text(
              text = video.path,
              style = MaterialTheme.typography.labelSmall,
              color = chrome.textSecondary,
              maxLines = 2,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VideoQueueBottomSheet(
  queue: List<VideoItem>,
  currentIndex: Int,
  strings: SonvaStrings,
  chrome: VideoChromePalette,
  accent: Color,
  onSelectIndex: (Int) -> Unit,
  onDismiss: () -> Unit,
) {
  val context = LocalContext.current
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  val listState = rememberLazyListState()
  LaunchedEffect(currentIndex, queue.size) {
    if (currentIndex in queue.indices) {
      listState.scrollToItem((currentIndex - 1).coerceAtLeast(0))
    }
  }

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
    containerColor = chrome.menuFill,
    contentColor = chrome.textPrimary,
    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .navigationBarsPadding()
        .padding(horizontal = 20.dp)
        .padding(bottom = 24.dp)
        .testTag("video_queue_sheet"),
    ) {
      Text(
        text = "${strings.videoQueueTitle} (${queue.size})",
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold,
        color = chrome.textPrimary,
      )
      Spacer(Modifier.height(12.dp))
      LazyColumn(
        state = listState,
        modifier = Modifier
          .fillMaxWidth()
          .heightIn(max = 360.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        itemsIndexed(queue, key = { idx, v -> "${v.id}_$idx" }) { idx, item ->
          val isCurrent = idx == currentIndex
          val resolvedThumbModel = rememberVideoThumbnailData(item)

          val density = LocalDensity.current
          val thumbW = remember(density.density) { with(density) { 80.dp.roundToPx().coerceIn(64, 320) } }
          val thumbH = remember(density.density) { with(density) { 46.dp.roundToPx().coerceIn(48, 240) } }
          val thumbRequest = remember(resolvedThumbModel, thumbW, thumbH, context, item.id, item.sizeBytes, item.dateModifiedSec) {
            resolvedThumbModel?.let { data ->
              ImageRequest.Builder(context)
                .data(data)
                .size(thumbW, thumbH)
                .precision(Precision.INEXACT)
                .memoryCacheKey("vqueue:${item.id}:${item.sizeBytes}:${item.dateModifiedSec}:${thumbW}x$thumbH")
                .build()
            }
          }

          Surface(
            shape = RoundedCornerShape(14.dp),
            color = if (isCurrent) accent.copy(alpha = 0.16f) else chrome.pillFill,
            border = BorderStroke(1.dp, if (isCurrent) accent else chrome.border),
            onClick = {
              onSelectIndex(idx)
              onDismiss()
            },
            modifier = Modifier
              .fillMaxWidth()
              .heightIn(min = 58.dp)
              .testTag("video_queue_item_$idx"),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              Box(
                modifier = Modifier
                  .size(width = 80.dp, height = 46.dp)
                  .clip(RoundedCornerShape(10.dp))
                  .background(Color.Black.copy(alpha = 0.55f))
                  .border(
                    width = 1.dp,
                    color = if (isCurrent) accent.copy(alpha = 0.75f) else chrome.border,
                    shape = RoundedCornerShape(10.dp),
                  )
                  .testTag("video_queue_item_thumb_$idx"),
                contentAlignment = Alignment.Center,
              ) {
                if (thumbRequest != null) {
                  SubcomposeAsyncImage(
                    model = thumbRequest,
                    contentDescription = stringResource(R.string.cd_video_thumbnail),
                    contentScale = ContentScale.Crop,
                    loading = {
                      Icon(
                        imageVector = Icons.Rounded.Videocam,
                        contentDescription = null,
                        tint = chrome.textSecondary,
                        modifier = Modifier.size(22.dp),
                      )
                    },
                    error = {
                      Icon(
                        imageVector = Icons.Rounded.Videocam,
                        contentDescription = null,
                        tint = chrome.textSecondary,
                        modifier = Modifier.size(22.dp),
                      )
                    },
                    modifier = Modifier.fillMaxSize(),
                  )
                } else {
                  Icon(
                    imageVector = Icons.Rounded.Videocam,
                    contentDescription = stringResource(R.string.cd_video_thumbnail),
                    tint = chrome.textSecondary,
                    modifier = Modifier.size(22.dp),
                  )
                }

                if (isCurrent) {
                  Box(
                    modifier = Modifier
                      .fillMaxSize()
                      .background(Color.Black.copy(alpha = 0.35f)),
                    contentAlignment = Alignment.Center,
                  ) {
                    Box(
                      modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(accent),
                      contentAlignment = Alignment.Center,
                    ) {
                      Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(16.dp),
                      )
                    }
                  }
                }

                if (item.durationMs > 0L) {
                  Surface(
                    shape = RoundedCornerShape(5.dp),
                    color = Color.Black.copy(alpha = 0.72f),
                    modifier = Modifier
                      .align(Alignment.BottomEnd)
                      .padding(3.dp),
                  ) {
                    Text(
                      text = formatDurationMs(item.durationMs),
                      style = MaterialTheme.typography.labelSmall,
                      color = Color.White,
                      modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                    )
                  }
                }
              }

              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = item.displayTitle,
                  style = MaterialTheme.typography.titleSmall,
                  fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                  color = if (isCurrent) accent else chrome.textPrimary,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
                val meta = listOfNotNull(
                  item.resolutionLabel.takeIf { it.isNotBlank() },
                  formatDurationMs(item.durationMs).takeIf { item.durationMs > 0L },
                ).joinToString(" • ")
                if (meta.isNotBlank()) {
                  Text(text = meta, style = MaterialTheme.typography.labelSmall, color = chrome.textSecondary)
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
private fun SectionHeader(
  icon: ImageVector,
  title: String,
  chrome: VideoChromePalette,
  accent: Color,
) {
  Row(
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
    Text(
      text = title,
      style = MaterialTheme.typography.titleSmall,
      fontWeight = FontWeight.Bold,
      color = chrome.textPrimary,
    )
  }
}

@Composable
private fun SelectableTrackRow(
  label: String,
  selected: Boolean,
  chrome: VideoChromePalette,
  accent: Color,
  modifier: Modifier = Modifier,
  leadingIcon: ImageVector? = null,
  onClick: () -> Unit,
) {
  Surface(
    shape = RoundedCornerShape(14.dp),
    color = if (selected) accent.copy(alpha = 0.16f) else chrome.pillFill,
    border = BorderStroke(1.dp, if (selected) accent else chrome.border),
    onClick = onClick,
    modifier = modifier
      .fillMaxWidth()
      .heightIn(min = 48.dp),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Row(
        modifier = Modifier.weight(1f),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        if (leadingIcon != null) {
          Icon(leadingIcon, contentDescription = null, tint = chrome.textSecondary, modifier = Modifier.size(18.dp))
        }
        Text(
          text = label,
          style = MaterialTheme.typography.bodyMedium,
          fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
          color = if (selected) accent else chrome.textPrimary,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      if (selected) {
        Icon(Icons.Rounded.Check, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
      }
    }
  }
}

@Composable
private fun ToggleToolRow(
  icon: ImageVector,
  label: String,
  checked: Boolean,
  onToggle: () -> Unit,
  chrome: VideoChromePalette,
  accent: Color,
  testTag: String,
) {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .heightIn(min = 52.dp)
      .clip(RoundedCornerShape(14.dp))
      .clickable(onClick = onToggle)
      .padding(horizontal = 14.dp, vertical = 8.dp)
      .testTag(testTag),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Row(
      modifier = Modifier.weight(1f),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Icon(icon, contentDescription = null, tint = if (checked) accent else chrome.textSecondary, modifier = Modifier.size(20.dp))
      Text(label, style = MaterialTheme.typography.bodyMedium, color = chrome.textPrimary)
    }
    Switch(checked = checked, onCheckedChange = { onToggle() })
  }
}
