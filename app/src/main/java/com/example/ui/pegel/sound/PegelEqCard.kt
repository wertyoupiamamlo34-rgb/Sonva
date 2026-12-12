package com.example.ui.pegel.sound

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.playback.pegel.BAND_CENTERS_HZ
import com.example.playback.pegel.BAND_COUNT
import com.example.playback.pegel.GAIN_LIMIT_DB
import com.example.playback.pegel.GAIN_STEP_DB
import com.example.playback.pegel.Preset
import com.example.playback.pegel.SoundState
import com.example.ui.pegel.LocalPegelStrings
import com.example.ui.pegel.PegelSectionCard
import com.example.ui.pegel.bandLabel
import com.example.ui.pegel.gainLabel
import com.example.ui.pegel.pegelTabular

private val MIN_SLOT_WIDTH = 48.dp
private val SLIDER_HEIGHT = 180.dp
private val THUMB_HEIGHT = 14.dp

@Composable
fun PegelEqCard(
  state: SoundState,
  presets: List<Preset>,
  onToggle: (Boolean) -> Unit,
  onGain: (Int, Float) -> Unit,
  onOpenPresets: () -> Unit,
  onSavePreset: () -> Unit,
  onReset: () -> Unit,
  index: Int = 0,
) {
  val strings = LocalPegelStrings.current
  PegelSectionCard(
    title = strings.cardEqualizer,
    icon = Icons.Rounded.Equalizer,
    index = index,
    trailing = {
      Switch(
        checked = state.eqOn,
        onCheckedChange = onToggle,
        modifier = Modifier
          .semantics { contentDescription = strings.cardEqualizer }
          .testTag("pegel_eq_switch"),
      )
    },
  ) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
      val scrolls = maxWidth < MIN_SLOT_WIDTH * BAND_COUNT
      val slot = if (scrolls) MIN_SLOT_WIDTH else maxWidth / BAND_COUNT
      val content: @Composable () -> Unit = {
        Column(
          Modifier
            .width(slot * BAND_COUNT)
            .alpha(if (state.eqOn) 1f else 0.5f),
        ) {
          PegelCurveView(
            gainsDb = state.gainsDb,
            active = state.eqOn,
            sideInsetFraction = 0.5f / BAND_COUNT,
            modifier = Modifier
              .fillMaxWidth()
              .height(72.dp),
          )
          Spacer(Modifier.height(4.dp))
          Row {
            for (band in 0 until BAND_COUNT) {
              PegelBandColumn(
                bandIndex = band,
                width = slot,
                hz = BAND_CENTERS_HZ[band],
                db = state.gainsDb.getOrElse(band) { 0f },
                enabled = state.eqOn,
                onChange = { onGain(band, it) },
              )
            }
          }
        }
      }
      if (scrolls) {
        Row(Modifier.horizontalScroll(rememberScrollState())) { content() }
      } else {
        content()
      }
    }

    val current = presets.firstOrNull { it.id == state.presetId }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      FilledTonalButton(
        onClick = onOpenPresets,
        modifier = Modifier
          .weight(1f)
          .testTag("pegel_preset_picker_btn"),
      ) {
        Text(
          text = current?.let { strings.presetName(it) } ?: strings.eqPresetCustom,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f, fill = false),
        )
        Icon(Icons.Rounded.ExpandMore, contentDescription = null)
      }
      if (current == null) {
        TextButton(
          onClick = onSavePreset,
          modifier = Modifier.testTag("pegel_save_preset_btn"),
        ) {
          Icon(Icons.Rounded.Add, contentDescription = null)
          Text(strings.eqSavePreset, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
      } else if (current.id != "flat") {
        TextButton(
          onClick = onReset,
          modifier = Modifier.testTag("pegel_eq_reset_btn"),
        ) {
          Text(strings.eqReset)
        }
      }
    }
  }
}

@Composable
private fun PegelBandColumn(
  bandIndex: Int,
  width: Dp,
  hz: Float,
  db: Float,
  enabled: Boolean,
  onChange: (Float) -> Unit,
) {
  Column(Modifier.width(width), horizontalAlignment = Alignment.CenterHorizontally) {
    Text(
      text = gainLabel(db),
      style = MaterialTheme.typography.labelSmall.pegelTabular,
      maxLines = 1,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      textAlign = TextAlign.Center,
    )
    PegelVerticalGainSlider(
      db = db,
      enabled = enabled,
      label = bandLabel(hz),
      onChange = onChange,
      modifier = Modifier
        .width(width)
        .height(SLIDER_HEIGHT)
        .testTag("pegel_eq_band_$bandIndex"),
    )
    Text(
      text = bandLabel(hz),
      style = MaterialTheme.typography.labelSmall.pegelTabular,
      maxLines = 1,
      textAlign = TextAlign.Center,
    )
  }
}

@Composable
private fun PegelVerticalGainSlider(
  db: Float,
  enabled: Boolean,
  label: String,
  onChange: (Float) -> Unit,
  modifier: Modifier,
) {
  val strings = LocalPegelStrings.current
  val onChangeNow by rememberUpdatedState(onChange)
  val track = MaterialTheme.colorScheme.surfaceContainerHighest
  val fill = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
  val thumb = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
  val description = strings.eqBandDescription(label)
  val stateText = strings.eqGainState(gainLabel(db))
  val steps = (2 * GAIN_LIMIT_DB / GAIN_STEP_DB).toInt() - 1

  Canvas(
    modifier
      .semantics {
        contentDescription = description
        stateDescription = stateText
        progressBarRangeInfo = ProgressBarRangeInfo(db, -GAIN_LIMIT_DB..GAIN_LIMIT_DB, steps)
        if (enabled) setProgress { target -> onChangeNow(target); true } else disabled()
      }
      .then(
        if (!enabled) Modifier
        else Modifier
          .pointerInput(Unit) {
            val pad = THUMB_HEIGHT.toPx() / 2f
            fun at(y: Float): Float {
              val usable = (size.height - 2f * pad).coerceAtLeast(1f)
              val t = 1f - ((y - pad) / usable).coerceIn(0f, 1f)
              return SoundState.snapGain(-GAIN_LIMIT_DB + t * 2f * GAIN_LIMIT_DB)
            }
            detectVerticalDragGestures(
              onDragStart = { onChangeNow(at(it.y)) },
            ) { change, _ ->
              change.consume()
              onChangeNow(at(change.position.y))
            }
          }
          .pointerInput(Unit) {
            val pad = THUMB_HEIGHT.toPx() / 2f
            detectTapGestures { o ->
              val usable = (size.height - 2f * pad).coerceAtLeast(1f)
              val t = 1f - ((o.y - pad) / usable).coerceIn(0f, 1f)
              onChangeNow(SoundState.snapGain(-GAIN_LIMIT_DB + t * 2f * GAIN_LIMIT_DB))
            }
          },
      ),
  ) {
    val pad = THUMB_HEIGHT.toPx() / 2f
    val usable = (size.height - 2f * pad).coerceAtLeast(1f)
    val cx = size.width / 2f
    val trackW = 8.dp.toPx()
    val zeroY = pad + usable / 2f
    val thumbY = pad + usable * (1f - (db + GAIN_LIMIT_DB) / (2f * GAIN_LIMIT_DB))
    drawRoundRect(track, Offset(cx - trackW / 2f, pad), Size(trackW, usable), CornerRadius(trackW / 2f))
    val top = minOf(zeroY, thumbY)
    drawRoundRect(
      fill,
      Offset(cx - trackW / 2f, top),
      Size(trackW, kotlin.math.abs(thumbY - zeroY)),
      CornerRadius(trackW / 2f),
    )
    drawLine(track, Offset(cx - trackW * 1.5f, zeroY), Offset(cx + trackW * 1.5f, zeroY), strokeWidth = 2.dp.toPx())
    val tw = minOf(size.width - 8.dp.toPx(), 26.dp.toPx())
    val th = THUMB_HEIGHT.toPx()
    drawRoundRect(thumb, Offset(cx - tw / 2f, thumbY - th / 2f), Size(tw, th), CornerRadius(th / 2f))
  }
}
