package com.example.ui.pegel.sound

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.data.pegel.PegelSettings
import com.example.playback.pegel.ReverbRoom
import com.example.ui.pegel.LocalPegelStrings
import com.example.ui.pegel.PegelSectionCard
import com.example.ui.pegel.PegelWrapRow
import com.example.ui.pegel.pegelTabular
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Independent SONVA Master Volume (`0%..180%`) card wired directly to [SonvaMasterVolumeAudioProcessor],
 * surfacing a safety warning banner whenever boosted above 100%.
 */
@Composable
fun PegelMasterVolumeCard(
  percent: Int,
  index: Int,
  onPercentChange: (Int) -> Unit,
) {
  val strings = LocalPegelStrings.current
  val cleanPercent = percent.coerceIn(
    PegelSettings.MASTER_VOLUME_MIN_PERCENT,
    PegelSettings.MASTER_VOLUME_MAX_PERCENT,
  )
  val over100 = cleanPercent > PegelSettings.MASTER_VOLUME_DEFAULT_PERCENT

  PegelSectionCard(
    title = strings.masterVolumeTitle,
    icon = Icons.AutoMirrored.Rounded.VolumeUp,
    index = index,
    modifier = Modifier.testTag("pegel_master_volume_card"),
    trailing = {
      if (cleanPercent != PegelSettings.MASTER_VOLUME_DEFAULT_PERCENT) {
        TextButton(
          onClick = { onPercentChange(PegelSettings.MASTER_VOLUME_DEFAULT_PERCENT) },
          modifier = Modifier.testTag("pegel_master_volume_reset"),
        ) {
          Text(strings.masterVolumeReset)
        }
      }
    },
  ) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Slider(
        value = cleanPercent.toFloat(),
        onValueChange = { raw ->
          val snapped = if (abs(raw - 100f) <= 2f) 100 else raw.roundToInt()
          onPercentChange(
            snapped.coerceIn(
              PegelSettings.MASTER_VOLUME_MIN_PERCENT,
              PegelSettings.MASTER_VOLUME_MAX_PERCENT,
            )
          )
        },
        valueRange = PegelSettings.MASTER_VOLUME_MIN_PERCENT.toFloat()..PegelSettings.MASTER_VOLUME_MAX_PERCENT.toFloat(),
        colors = SliderDefaults.colors(
          thumbColor = if (over100) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
          activeTrackColor = if (over100) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
        ),
        modifier = Modifier
          .weight(1f)
          .semantics { contentDescription = strings.masterVolumeTitle }
          .testTag("pegel_master_volume_slider"),
      )
      Text(
        text = strings.percentValue(cleanPercent),
        style = MaterialTheme.typography.labelLarge.pegelTabular,
        fontWeight = if (over100) FontWeight.Bold else FontWeight.Medium,
        color = if (over100) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface,
        textAlign = TextAlign.End,
        modifier = Modifier
          .widthIn(min = 56.dp)
          .testTag("pegel_master_volume_value"),
      )
    }
    Text(
      text = strings.masterVolumeHint,
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (over100) {
      Surface(
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
          .fillMaxWidth()
          .testTag("pegel_master_volume_warning"),
      ) {
        Row(
          modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Icon(
            Icons.Rounded.WarningAmber,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
          )
          Spacer(Modifier.width(8.dp))
          Text(
            text = strings.masterVolumeOver100Warning,
            style = MaterialTheme.typography.bodySmall,
          )
        }
      }
    }
  }
}

/** A switch and one strength slider — Bass Boost, Loudness, Virtualizer. */
@Composable
fun PegelStrengthCard(
  title: String,
  icon: ImageVector,
  index: Int,
  on: Boolean,
  strength: Float,
  available: Boolean = true,
  note: String? = null,
  switchTestTag: String,
  sliderTestTag: String,
  onToggle: (Boolean) -> Unit,
  onStrength: (Float) -> Unit,
) {
  val strings = LocalPegelStrings.current
  PegelSectionCard(
    title = title,
    icon = icon,
    index = index,
    trailing = {
      Switch(
        checked = on && available,
        onCheckedChange = onToggle,
        enabled = available,
        modifier = Modifier
          .semantics { contentDescription = title }
          .testTag(switchTestTag),
      )
    },
  ) {
    if (!available) {
      Text(
        text = strings.effectUnavailable,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      return@PegelSectionCard
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
      Slider(
        value = strength.coerceIn(0f, 1f),
        onValueChange = { onStrength(it.coerceIn(0f, 1f)) },
        enabled = on,
        modifier = Modifier
          .weight(1f)
          .semantics { contentDescription = title }
          .testTag(sliderTestTag),
      )
      Text(
        text = strings.percentValue((strength.coerceIn(0f, 1f) * 100f).roundToInt()),
        style = MaterialTheme.typography.labelLarge.pegelTabular,
        textAlign = TextAlign.End,
        modifier = Modifier.widthIn(min = 52.dp),
      )
    }
    if (note != null) {
      Text(
        text = note,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}

@Composable
fun PegelReverbCard(
  icon: ImageVector,
  index: Int,
  room: ReverbRoom,
  available: Boolean = true,
  onRoom: (ReverbRoom) -> Unit,
) {
  val strings = LocalPegelStrings.current
  PegelSectionCard(
    title = strings.cardReverb,
    icon = icon,
    index = index,
    modifier = Modifier.testTag("pegel_reverb_card"),
  ) {
    if (!available) {
      Text(
        text = strings.reverbGlobalHint,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.testTag("pegel_reverb_status_text"),
      )
      return@PegelSectionCard
    }
    PegelWrapRow(horizontalSpacing = 8.dp, verticalSpacing = 4.dp) {
      ReverbRoom.entries.forEach { r ->
        FilterChip(
          selected = r == room,
          onClick = { onRoom(r) },
          label = { Text(strings.reverbName(r)) },
          modifier = Modifier.testTag("pegel_reverb_${r.name.lowercase()}"),
        )
      }
    }
  }
}

/** `-1 .. +1`; each side shows how much of it is left. Snaps to the centre near 0. */
@Composable
fun PegelBalanceCard(
  icon: ImageVector,
  index: Int,
  balance: Float,
  onBalance: (Float) -> Unit,
) {
  val strings = LocalPegelStrings.current
  val title = strings.cardBalance
  PegelSectionCard(
    title = title,
    icon = icon,
    index = index,
    modifier = Modifier.testTag("pegel_balance_card"),
    trailing = {
      if (balance != 0f) {
        TextButton(
          onClick = { onBalance(0f) },
          modifier = Modifier.testTag("pegel_balance_reset"),
        ) {
          Text(strings.eqReset)
        }
      }
    },
  ) {
    Slider(
      value = balance.coerceIn(-1f, 1f),
      onValueChange = { raw ->
        val snapped = if (abs(raw) < 0.04f) 0f else (raw * 20f).roundToInt() / 20f
        onBalance(snapped.coerceIn(-1f, 1f))
      },
      valueRange = -1f..1f,
      modifier = Modifier
        .fillMaxWidth()
        .semantics { contentDescription = title }
        .testTag("pegel_balance_slider"),
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
      val left = ((1f - balance.coerceAtLeast(0f)) * 100f).roundToInt()
      val right = ((1f + balance.coerceAtMost(0f)) * 100f).roundToInt()
      Text(strings.balanceLeft(left), style = MaterialTheme.typography.labelLarge.pegelTabular)
      if (balance == 0f) {
        Text(
          text = strings.balanceCenter,
          style = MaterialTheme.typography.labelLarge,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      Text(strings.balanceRight(right), style = MaterialTheme.typography.labelLarge.pegelTabular)
    }
  }
}
