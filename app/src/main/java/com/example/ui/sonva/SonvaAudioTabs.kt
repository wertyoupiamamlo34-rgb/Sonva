package com.example.ui.sonva

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.pegel.PegelSettings
import com.example.playback.pegel.BAND_CENTERS_HZ
import com.example.playback.pegel.BAND_COUNT
import com.example.playback.pegel.Preset
import com.example.playback.pegel.ReverbRoom
import com.example.playback.pegel.SoundState
import com.example.ui.pegel.LocalPegelStrings
import com.example.ui.pegel.bandLabel
import com.example.ui.pegel.gainLabel
import com.example.ui.pegel.sound.PegelSoundUi
import kotlin.math.abs
import kotlin.math.roundToInt

private val SONVA_REVERB_ROOMS = listOf(
  ReverbRoom.SMALL_ROOM,
  ReverbRoom.MEDIUM_ROOM,
  ReverbRoom.LARGE_ROOM,
  ReverbRoom.MEDIUM_HALL,
  ReverbRoom.LARGE_HALL,
  ReverbRoom.PLATE,
)

@Composable
fun EqualizerTabContent(
  state: SoundState,
  presets: List<Preset>,
  eqEnabled: Boolean,
  palette: SonvaAudioPalette,
  onToggleEq: (Boolean) -> Unit,
  onBandGainChange: (Int, Float) -> Unit,
  onSelectPreset: (String) -> Unit,
  onOpenAllPresets: () -> Unit,
  onSaveCustomPreset: () -> Unit,
  onResetEqualizer: () -> Unit,
  modifier: Modifier = Modifier,
  sliderHeight: Dp = 178.dp,
) {
  val strings = LocalSonvaAudioStrings.current
  val pegelStrings = LocalPegelStrings.current

  val quickPresets = listOf(
    "flat" to strings.presetFlatShort,
    "bass" to strings.presetBassShort,
    "rock" to strings.presetRockShort,
    "pop" to strings.presetPopShort,
    "vocal" to strings.presetVocalShort,
  )
  val quickPresetIds = quickPresets.map { it.first }.toSet()
  val activePreset = presets.firstOrNull { it.id == state.presetId }
  val isNonQuickPresetSelected = activePreset != null && activePreset.id !in quickPresetIds

  Column(
    modifier = modifier
      .fillMaxWidth()
      .sonvaBevelCard(palette = palette, shape = RoundedCornerShape(18.dp))
      .padding(horizontal = 10.dp, vertical = 12.dp),
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 2.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = strings.equalizerTitle,
          color = palette.textOnSteelTop,
          fontSize = 18.sp,
          fontWeight = FontWeight.SemiBold,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Text(
          text = activePreset?.let { pegelStrings.presetName(it) } ?: pegelStrings.eqPresetCustom,
          color = palette.textOnSteelTop.copy(alpha = 0.72f),
          fontSize = 11.sp,
          fontWeight = FontWeight.Medium,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }

      SonvaMetalSwitch(
        checked = eqEnabled,
        palette = palette,
        contentDescriptionText = strings.equalizerTitle,
        onCheckedChange = onToggleEq,
        modifier = Modifier.testTag("sonva_eq_switch"),
      )
    }

    Spacer(modifier = Modifier.height(10.dp))

    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.Top,
    ) {
      Column(
        modifier = Modifier
          .height(sliderHeight)
          .padding(vertical = 8.dp, horizontal = 2.dp),
        verticalArrangement = Arrangement.SpaceBetween,
        horizontalAlignment = Alignment.End,
      ) {
        Text(
          text = "+12",
          color = palette.textOnSteelBottom,
          fontSize = 10.sp,
          style = TextStyle(fontFeatureSettings = "tnum"),
          maxLines = 1,
        )
        Text(
          text = "0",
          color = palette.textOnSteelBottom,
          fontSize = 10.sp,
          style = TextStyle(fontFeatureSettings = "tnum"),
          maxLines = 1,
        )
        Text(
          text = "-12",
          color = palette.textOnSteelBottom,
          fontSize = 10.sp,
          style = TextStyle(fontFeatureSettings = "tnum"),
          maxLines = 1,
        )
      }

      Spacer(modifier = Modifier.width(3.dp))

      Row(
        modifier = Modifier.weight(1f),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
      ) {
        for (bandIndex in 0 until BAND_COUNT) {
          val freqText = bandLabel(BAND_CENTERS_HZ[bandIndex])
          val db = state.gainsDb.getOrElse(bandIndex) { 0f }
          val gainText = gainLabel(db)
          Column(
            modifier = Modifier.weight(1f),
            horizontalAlignment = Alignment.CenterHorizontally,
          ) {
            VerticalFaderSlider(
              value = db,
              enabled = eqEnabled,
              bandDescription = pegelStrings.eqBandDescription(freqText),
              gainStateText = pegelStrings.eqGainState(gainText),
              palette = palette,
              onValueChange = { newValue -> onBandGainChange(bandIndex, newValue) },
              sliderHeight = sliderHeight,
              modifier = Modifier
                .fillMaxWidth()
                .testTag("sonva_eq_band_$bandIndex"),
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
              text = freqText,
              color = palette.textOnSteelBottom,
              fontSize = 10.sp,
              fontWeight = FontWeight.Medium,
              style = TextStyle(fontFeatureSettings = "tnum"),
              maxLines = 1,
              softWrap = false,
              textAlign = TextAlign.Center,
              modifier = Modifier.testTag("sonva_eq_freq_$bandIndex"),
            )
          }
        }
      }
    }

    Spacer(modifier = Modifier.height(12.dp))

    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      quickPresets.forEach { (presetId, label) ->
        val isSelected = state.presetId == presetId
        SonvaBottomSlotButton(
          palette = palette,
          isSelected = isSelected,
          text = label,
          onClick = { onSelectPreset(presetId) },
          modifier = Modifier
            .weight(1f)
            .testTag("sonva_quick_preset_$presetId"),
        )
      }

      SonvaBottomIconSlotButton(
        palette = palette,
        isSelected = isNonQuickPresetSelected,
        icon = Icons.Rounded.Equalizer,
        contentDescriptionText = strings.presetsOpenAll,
        onClick = onOpenAllPresets,
        modifier = Modifier
          .weight(1f)
          .testTag("sonva_presets_sheet_btn"),
      )

      val canSaveCustom = activePreset == null
      val canReset = activePreset != null && activePreset.id != "flat"
      SonvaBottomIconSlotButton(
        palette = palette,
        isSelected = false,
        enabled = canSaveCustom || canReset,
        icon = if (canSaveCustom) Icons.Rounded.BookmarkAdd else Icons.Rounded.RestartAlt,
        contentDescriptionText = if (canSaveCustom) strings.saveCustomPreset else strings.resetEqualizer,
        onClick = {
          if (canSaveCustom) onSaveCustomPreset() else onResetEqualizer()
        },
        modifier = Modifier
          .weight(1f)
          .testTag("sonva_save_or_reset_btn"),
      )
    }
  }
}

@Composable
private fun SonvaBottomSlotButton(
  palette: SonvaAudioPalette,
  isSelected: Boolean,
  text: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Box(
    modifier = modifier
      .heightIn(min = 48.dp)
      .shadow(if (isSelected) 6.dp else 2.dp, RoundedCornerShape(9.dp), spotColor = if (isSelected) palette.accentIce else Color.Black)
      .clip(RoundedCornerShape(9.dp))
      .background(
        if (isSelected) {
          Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.92f), palette.accentIce, palette.accent))
        } else {
          Brush.verticalGradient(listOf(palette.metalMid, palette.panelDark, palette.slotTrackDark))
        },
      )
      .border(
        width = 1.dp,
        color = if (isSelected) Color.White.copy(alpha = 0.8f) else palette.borderLowlight,
        shape = RoundedCornerShape(9.dp),
      )
      .semantics { selected = isSelected }
      .clickable(role = Role.Button, onClick = onClick),
    contentAlignment = Alignment.Center,
  ) {
    Text(
      text = text,
      color = if (isSelected) Color(0xFF0E161E) else palette.textPrimary,
      fontSize = 10.sp,
      fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
      textAlign = TextAlign.Center,
      modifier = Modifier.padding(horizontal = 2.dp),
    )
  }
}

@Composable
private fun SonvaBottomIconSlotButton(
  palette: SonvaAudioPalette,
  isSelected: Boolean,
  icon: ImageVector,
  contentDescriptionText: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
) {
  Box(
    modifier = modifier
      .heightIn(min = 48.dp)
      .alpha(if (enabled) 1f else 0.45f)
      .shadow(if (isSelected) 6.dp else 2.dp, RoundedCornerShape(9.dp))
      .clip(RoundedCornerShape(9.dp))
      .background(
        if (isSelected) {
          Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.92f), palette.accentIce, palette.accent))
        } else {
          Brush.verticalGradient(listOf(palette.metalMid, palette.panelDark, palette.slotTrackDark))
        },
      )
      .border(
        width = 1.dp,
        color = if (isSelected) Color.White.copy(alpha = 0.8f) else palette.borderLowlight,
        shape = RoundedCornerShape(9.dp),
      )
      .semantics {
        contentDescription = contentDescriptionText
        selected = isSelected
      }
      .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
    contentAlignment = Alignment.Center,
  ) {
    Icon(
      imageVector = icon,
      contentDescription = contentDescriptionText,
      tint = if (isSelected) Color(0xFF0E161E) else palette.textPrimary,
      modifier = Modifier.size(18.dp),
    )
  }
}

@Composable
fun KnobsTabContent(
  soundUi: PegelSoundUi,
  palette: SonvaAudioPalette,
  onBassChange: (Float) -> Unit,
  onLoudnessChange: (Float) -> Unit,
  onVirtualizerChange: (Float) -> Unit,
  onBalanceChange: (Float) -> Unit,
  onMasterVolumeChange: (Int) -> Unit,
  onSelectReverb: (ReverbRoom) -> Unit,
  modifier: Modifier = Modifier,
  availableHeight: Dp = 580.dp,
) {
  val strings = LocalSonvaAudioStrings.current
  val pegelStrings = LocalPegelStrings.current
  val state = soundUi.state

  var lastSelectedRoom by rememberSaveable { mutableStateOf(ReverbRoom.MEDIUM_ROOM) }
  LaunchedEffect(state.reverb) {
    if (state.reverb != ReverbRoom.NONE) {
      lastSelectedRoom = state.reverb
    }
  }

  val extraH = (availableHeight - 580.dp).coerceAtLeast(0.dp)
  val dynamicKnobSize = (72.dp + extraH * 0.12f).coerceIn(72.dp, 86.dp)
  val subCardVerticalPad = (10.dp + extraH * 0.11f).coerceIn(10.dp, 22.dp)
  val balanceVerticalPad = (10.dp + extraH * 0.08f).coerceIn(10.dp, 18.dp)
  val reverbVerticalPad = (12.dp + extraH * 0.09f).coerceIn(12.dp, 22.dp)
  val sectionGap = (10.dp + extraH * 0.06f).coerceIn(10.dp, 18.dp)

  Column(
    modifier = modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(sectionGap),
  ) {
    // Outer metallic frame holding the 2x2 rotary knobs + full-width horizontal Balance bar
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .sonvaBevelCard(palette = palette, shape = RoundedCornerShape(18.dp))
        .padding(8.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      // Row 1: Bass Boost | Loudness
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .height(IntrinsicSize.Max),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top,
      ) {
        val bassPct = if (state.bassOn) (state.bassStrength * 100f).roundToInt() else 0
        SonvaKnobSubCard(
          title = strings.knobBassBoost,
          value = if (state.bassOn) state.bassStrength * 100f else 0f,
          minValue = 0f,
          maxValue = 100f,
          valueLabel = "$bassPct%",
          knobSize = dynamicKnobSize,
          verticalPadding = subCardVerticalPad,
          palette = palette,
          onValueChange = { onBassChange(it.coerceIn(0f, 100f)) },
          onDoubleTapReset = { onBassChange(0f) },
          modifier = Modifier
            .weight(1f)
            .fillMaxHeight(),
          knobTag = "sonva_knob_bass",
        )

        val loudPct = if (state.loudnessOn) (state.loudnessStrength * 100f).roundToInt() else 0
        SonvaKnobSubCard(
          title = strings.knobLoudness,
          value = if (state.loudnessOn) state.loudnessStrength * 100f else 0f,
          minValue = 0f,
          maxValue = 100f,
          valueLabel = "$loudPct%",
          knobSize = dynamicKnobSize,
          verticalPadding = subCardVerticalPad,
          palette = palette,
          onValueChange = { onLoudnessChange(it.coerceIn(0f, 100f)) },
          onDoubleTapReset = { onLoudnessChange(0f) },
          modifier = Modifier
            .weight(1f)
            .fillMaxHeight(),
          knobTag = "sonva_knob_loudness",
        )
      }

      // Row 2: Virtualizer | Master Volume
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .height(IntrinsicSize.Max),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top,
      ) {
        val virtPct = if (state.virtualizerOn) (state.virtualizerStrength * 100f).roundToInt() else 0
        SonvaKnobSubCard(
          title = strings.knobVirtualizer,
          value = if (state.virtualizerOn) state.virtualizerStrength * 100f else 0f,
          minValue = 0f,
          maxValue = 100f,
          valueLabel = if (soundUi.virtualizerAvailable) "$virtPct%" else strings.effectUnavailableShort,
          knobSize = dynamicKnobSize,
          verticalPadding = subCardVerticalPad,
          enabled = soundUi.virtualizerAvailable,
          palette = palette,
          onValueChange = { onVirtualizerChange(it.coerceIn(0f, 100f)) },
          onDoubleTapReset = { onVirtualizerChange(0f) },
          modifier = Modifier
            .weight(1f)
            .fillMaxHeight(),
          knobTag = "sonva_knob_virtualizer",
        )

        val masterPct = soundUi.masterVolumePercent
        val isOver100 = soundUi.isOverMaxSafeVolume
        SonvaKnobSubCard(
          title = strings.knobMasterVolume,
          value = masterPct.toFloat(),
          minValue = PegelSettings.MASTER_VOLUME_MIN_PERCENT.toFloat(),
          maxValue = PegelSettings.MASTER_VOLUME_MAX_PERCENT.toFloat(),
          valueLabel = "$masterPct%",
          knobSize = dynamicKnobSize,
          verticalPadding = subCardVerticalPad,
          valueColor = if (isOver100) palette.warningAccent else palette.textOnSteelBottom,
          indicatorColor = if (isOver100) palette.warningAccent else palette.accentIce,
          arcEndColor = if (isOver100) palette.warningAccent.copy(alpha = 0.72f) else palette.accent,
          badgeText = null,
          palette = palette,
          onDoubleTapReset = {
            onMasterVolumeChange(PegelSettings.MASTER_VOLUME_DEFAULT_PERCENT)
          },
          onValueChange = { raw ->
            val snapped = if (abs(raw - 100f) <= 2f) {
              PegelSettings.MASTER_VOLUME_DEFAULT_PERCENT
            } else {
              raw.roundToInt().coerceIn(
                PegelSettings.MASTER_VOLUME_MIN_PERCENT,
                PegelSettings.MASTER_VOLUME_MAX_PERCENT,
              )
            }
            onMasterVolumeChange(snapped)
          },
          modifier = Modifier
            .weight(1f)
            .fillMaxHeight(),
          knobTag = "sonva_knob_master_volume",
        )
      }

      // Full-width horizontal Balance fader card
      val balancePct = (abs(state.balance) * 100f).roundToInt()
      val balanceText = when {
        abs(state.balance) < 0.04f -> strings.balanceCenter
        state.balance < 0f -> strings.balanceLeftPct(balancePct)
        else -> strings.balanceRightPct(balancePct)
      }
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .sonvaBevelCard(palette = palette, shape = RoundedCornerShape(14.dp), elevation = 4.dp)
          .padding(horizontal = 12.dp, vertical = balanceVerticalPad),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = strings.knobBalance,
            color = palette.textOnSteelTop,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Text(
            text = balanceText,
            color = palette.textOnSteelBottom,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            style = TextStyle(fontFeatureSettings = "tnum"),
            maxLines = 1,
            modifier = Modifier.testTag("sonva_knob_balance_label"),
          )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = strings.balanceLeftShort,
            color = palette.textOnSteelBottom,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
          )
          Spacer(modifier = Modifier.width(6.dp))
          SonvaHorizontalBalanceSlider(
            value = state.balance,
            palette = palette,
            contentDescriptionText = strings.knobBalance,
            stateText = balanceText,
            onDoubleTapReset = { onBalanceChange(0f) },
            onValueChange = { snapped -> onBalanceChange(snapped) },
            modifier = Modifier
              .weight(1f)
              .testTag("sonva_knob_balance"),
          )
          Spacer(modifier = Modifier.width(6.dp))
          Text(
            text = strings.balanceRightShort,
            color = palette.textOnSteelBottom,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
          )
        }
      }
    }

    val reverbOn = state.reverb != ReverbRoom.NONE
    val effectiveRoom = if (reverbOn) state.reverb else lastSelectedRoom

    Column(
      modifier = Modifier
        .fillMaxWidth()
        .sonvaBevelCard(palette = palette, shape = RoundedCornerShape(18.dp))
        .padding(vertical = reverbVerticalPad)
        .testTag("sonva_reverb_card"),
    ) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          modifier = Modifier.weight(1f),
        ) {
          Text(
            text = strings.reverbTitle,
            color = palette.textOnSteelTop,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.6.sp,
            maxLines = 1,
          )
          Spacer(modifier = Modifier.width(12.dp))
          Text(
            text = pegelStrings.reverbName(effectiveRoom),
            color = palette.textOnSteelTop,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.testTag("sonva_reverb_room_label"),
          )
        }

        SonvaMetalSwitch(
          checked = reverbOn,
          palette = palette,
          contentDescriptionText = strings.reverbTitle,
          onCheckedChange = { checked ->
            onSelectReverb(if (checked) lastSelectedRoom else ReverbRoom.NONE)
          },
          modifier = Modifier.testTag("sonva_reverb_switch"),
        )
      }

      Spacer(modifier = Modifier.height(8.dp))
      // Engraved horizontal seam divider
      Box(
        modifier = Modifier
          .fillMaxWidth()
          .height(1.dp)
          .background(palette.borderLowlight.copy(alpha = 0.65f)),
      )
      Box(
        modifier = Modifier
          .fillMaxWidth()
          .height(1.dp)
          .background(palette.borderHighlight.copy(alpha = 0.25f)),
      )
      Spacer(modifier = Modifier.height(10.dp))

      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        SONVA_REVERB_ROOMS.forEachIndexed { idx, room ->
          val number = idx + 1
          val isSelected = reverbOn && state.reverb == room
          val isRemembered = !reverbOn && lastSelectedRoom == room
          val unselectedTop = lerp(palette.metalDark, palette.metalMid, 0.30f)
          val unselectedBottom = lerp(palette.panelDark, palette.metalDark, 0.35f)
          val selectedTop = lerp(palette.metalMid, palette.accentIce, 0.26f)
          val selectedBottom = lerp(palette.panelDark, palette.accent, 0.22f)
          Box(
            modifier = Modifier
              .weight(1f)
              .heightIn(min = 48.dp)
              .shadow(
                elevation = if (isSelected) 3.dp else 1.5.dp,
                shape = RoundedCornerShape(9.dp),
                ambientColor = Color.Black,
                spotColor = Color.Black,
              )
              .clip(RoundedCornerShape(9.dp))
              .background(
                if (isSelected) {
                  Brush.verticalGradient(listOf(selectedTop, selectedBottom))
                } else {
                  Brush.verticalGradient(listOf(unselectedTop, unselectedBottom))
                },
              )
              .border(
                width = if (isSelected) 1.2.dp else 1.dp,
                color = when {
                  isSelected -> palette.accentIce.copy(alpha = 0.78f)
                  isRemembered -> palette.borderHighlight.copy(alpha = 0.45f)
                  else -> palette.borderLowlight.copy(alpha = 0.85f)
                },
                shape = RoundedCornerShape(9.dp),
              )
              .semantics {
                contentDescription = "${strings.reverbTitle} $number: ${pegelStrings.reverbName(room)}"
                selected = isSelected
              }
              .clickable(role = Role.Button) {
                lastSelectedRoom = room
                onSelectReverb(room)
              }
              .testTag("sonva_reverb_btn_$number"),
            contentAlignment = Alignment.Center,
          ) {
            Text(
              text = number.toString(),
              color = if (isSelected) Color.White else palette.textPrimary.copy(alpha = 0.88f),
              fontSize = 15.sp,
              fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
              style = TextStyle(fontFeatureSettings = "tnum"),
            )
          }
        }
      }
    }
  }
}

@Composable
private fun SonvaKnobSubCard(
  title: String,
  value: Float,
  minValue: Float,
  maxValue: Float,
  valueLabel: String,
  knobSize: Dp,
  palette: SonvaAudioPalette,
  onValueChange: (Float) -> Unit,
  onDoubleTapReset: () -> Unit,
  knobTag: String,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
  valueColor: Color = palette.textOnSteelBottom,
  indicatorColor: Color = palette.accentIce,
  arcEndColor: Color = palette.accent,
  badgeText: String? = null,
  verticalPadding: Dp = 10.dp,
) {
  Column(
    modifier = modifier
      .sonvaBevelCard(palette = palette, shape = RoundedCornerShape(14.dp), elevation = 4.dp)
      .padding(horizontal = 8.dp, vertical = verticalPadding),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.Center,
  ) {
    Text(
      text = title,
      color = palette.textOnSteelTop,
      fontSize = 12.sp,
      fontWeight = FontWeight.Medium,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
      textAlign = TextAlign.Center,
    )
    Spacer(modifier = Modifier.height(6.dp))
    SonvaRotaryKnob(
      value = value,
      minValue = minValue,
      maxValue = maxValue,
      palette = palette,
      contentDescriptionText = title,
      valueStateText = valueLabel,
      knobSize = knobSize,
      enabled = enabled,
      indicatorColor = indicatorColor,
      arcEndColor = arcEndColor,
      onDoubleTapReset = onDoubleTapReset,
      onValueChange = onValueChange,
      modifier = Modifier.testTag(knobTag),
    )
    Spacer(modifier = Modifier.height(4.dp))
    Text(
      text = valueLabel,
      color = if (enabled) valueColor else palette.textSecondary,
      fontSize = 12.sp,
      fontWeight = FontWeight.Medium,
      style = TextStyle(fontFeatureSettings = "tnum"),
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
      modifier = Modifier.testTag("${knobTag}_label"),
    )
    if (badgeText != null) {
      Spacer(modifier = Modifier.height(2.dp))
      Text(
        text = badgeText,
        color = palette.warningAccent,
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.testTag("${knobTag}_warning"),
      )
    }
  }
}
