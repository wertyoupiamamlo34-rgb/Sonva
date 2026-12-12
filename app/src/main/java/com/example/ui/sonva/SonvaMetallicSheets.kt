package com.example.ui.sonva

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.TextButton
import com.example.data.aura.AuraCanvasRecommendation
import com.example.data.model.CanvasFrequencyTilt
import com.example.data.model.CanvasPerformanceSnapshot
import com.example.data.model.CanvasRefreshRateMode
import com.example.data.model.CanvasSettings
import com.example.data.model.CanvasSmoothingPreset
import com.example.playback.pegel.Preset
import com.example.playback.pegel.presetGroup
import com.example.ui.pegel.LocalPegelStrings
import com.example.ui.pegel.PegelMetallicStyle
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SonvaMetallicPresetSheet(
  presets: List<Preset>,
  selectedId: String?,
  palette: SonvaAudioPalette,
  onSelect: (String) -> Unit,
  onDelete: (String) -> Unit,
  onDismiss: () -> Unit,
) {
  val strings = LocalPegelStrings.current
  val sheetShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
  val groupLabelColor = lerp(palette.accent, Color(0xFF0E1822), 0.42f)

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    shape = sheetShape,
    containerColor = Color.Transparent,
    scrimColor = Color.Black.copy(alpha = 0.56f),
    dragHandle = null,
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .heightIn(max = 580.dp)
        .shadow(20.dp, sheetShape)
        .clip(sheetShape)
        .background(
          Brush.verticalGradient(
            0.0f to palette.drawerTop,
            0.42f to palette.drawerMid,
            1.0f to palette.drawerBottom,
          ),
        )
        .drawWithCache {
          val l1 = Color.White.copy(alpha = 0.07f)
          val l2 = Color.Black.copy(alpha = 0.04f)
          onDrawBehind {
            val step = 2.5.dp.toPx()
            var y = 0f
            var i = 0
            while (y < size.height) {
              drawLine(if (i % 2 == 0) l1 else l2, Offset(0f, y), Offset(size.width, y), 1f)
              y += step
              i++
            }
          }
        }
        .border(
          BorderStroke(
            1.5.dp,
            Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.92f), Color(0xFF535D67))),
          ),
          shape = sheetShape,
        )
        .navigationBarsPadding()
        .testTag("sonva_metallic_preset_sheet"),
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(top = 12.dp, bottom = 14.dp, start = 20.dp, end = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        // Machined recessed drag handle pill
        Box(
          modifier = Modifier
            .width(44.dp)
            .height(5.dp)
            .clip(RoundedCornerShape(50))
            .background(
              Brush.verticalGradient(
                listOf(Color(0xFF424B54), Color(0xFF7B8692)),
              ),
            )
            .border(0.6.dp, Color.White.copy(alpha = 0.55f), RoundedCornerShape(50)),
        )
        Spacer(modifier = Modifier.height(12.dp))
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.Start,
        ) {
          Text(
            text = strings.presetsTitle,
            color = palette.drawerText,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }

      SonvaMetallicEngravedDivider()

      LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(bottom = 28.dp),
      ) {
        presets.groupBy { presetGroup(it) }.toSortedMap().forEach { (group, inGroup) ->
          item(key = "group:$group") {
            Box(
              modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF28323C).copy(alpha = 0.10f))
                .padding(horizontal = 20.dp, vertical = 8.dp),
            ) {
              Text(
                text = strings.presetGroupName(group),
                color = groupLabelColor,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
            SonvaMetallicEngravedDivider()
          }

          items(inGroup, key = { it.id }) { preset ->
            val label = strings.presetName(preset)
            val isSelected = preset.id == selectedId
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 54.dp)
                .background(
                  if (isSelected) {
                    Brush.horizontalGradient(
                      listOf(
                        palette.accentIce.copy(alpha = 0.28f),
                        Color.White.copy(alpha = 0.44f),
                        palette.accentIce.copy(alpha = 0.22f),
                      ),
                    )
                  } else {
                    Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent))
                  },
                )
                .then(
                  if (isSelected) {
                    Modifier.border(BorderStroke(1.dp, Color.White.copy(alpha = 0.72f)))
                  } else {
                    Modifier
                  },
                )
                .semantics { selected = isSelected }
                .clickable(role = Role.Button) { onSelect(preset.id) }
                .padding(horizontal = 20.dp, vertical = 6.dp)
                .testTag("pegel_preset_item_${preset.id}"),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Box(
                modifier = Modifier
                  .size(30.dp)
                  .shadow(2.dp, CircleShape)
                  .clip(CircleShape)
                  .background(
                    if (isSelected) {
                      Brush.radialGradient(
                        listOf(Color.White, palette.accentIce, palette.accent),
                      )
                    } else {
                      Brush.radialGradient(
                        listOf(Color(0xFFF6F9FC), Color(0xFFB7C2CD), Color(0xFF7D8894)),
                      )
                    },
                  )
                  .border(0.8.dp, Color.White.copy(alpha = 0.85f), CircleShape),
                contentAlignment = Alignment.Center,
              ) {
                Icon(
                  imageVector = if (isSelected) Icons.Rounded.Check else Icons.Rounded.GraphicEq,
                  contentDescription = null,
                  tint = if (isSelected) Color(0xFF0C141C) else Color(0xFF3E4852),
                  modifier = Modifier.size(16.dp),
                )
              }

              Spacer(modifier = Modifier.width(14.dp))

              Text(
                text = label,
                color = palette.drawerText,
                fontSize = 15.sp,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
              )

              if (!preset.builtIn) {
                IconButton(
                  onClick = { onDelete(preset.id) },
                  modifier = Modifier.testTag("pegel_delete_preset_${preset.id}"),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = strings.presetsDelete(label),
                    tint = Color(0xFF2B343E),
                  )
                }
              }
            }

            SonvaMetallicEngravedDivider()
          }
        }
      }
    }
  }
}

@Composable
internal fun SonvaMetallicEngravedDivider() {
  Box(
    modifier = Modifier
      .fillMaxWidth()
      .height(1.dp)
      .background(Color(0xFF5D6772).copy(alpha = 0.55f)),
  )
  Box(
    modifier = Modifier
      .fillMaxWidth()
      .height(1.dp)
      .background(Color.White.copy(alpha = 0.42f)),
  )
}

internal fun Modifier.sonvaBrushedSilverSurface(palette: SonvaAudioPalette): Modifier = this
  .background(
    Brush.verticalGradient(
      0.0f to palette.drawerTop,
      0.42f to palette.drawerMid,
      1.0f to palette.drawerBottom,
    ),
  )
  .drawWithCache {
    val l1 = Color.White.copy(alpha = 0.07f)
    val l2 = Color.Black.copy(alpha = 0.04f)
    onDrawBehind {
      val step = 2.5.dp.toPx()
      var y = 0f
      var i = 0
      while (y < size.height) {
        drawLine(if (i % 2 == 0) l1 else l2, Offset(0f, y), Offset(size.width, y), 1f)
        y += step
        i++
      }
    }
  }

internal fun sonvaMetallicSubPanelStyle(palette: SonvaAudioPalette): PegelMetallicStyle =
  PegelMetallicStyle(
    cardTop = lerp(palette.drawerTop, Color.White, 0.36f),
    cardMid = lerp(palette.drawerMid, palette.drawerTop, 0.48f),
    cardBottom = lerp(palette.drawerBottom, palette.drawerMid, 0.52f),
    highlight = Color.White.copy(alpha = 0.92f),
    lowlight = Color(0xFF535D67),
  )

internal fun sonvaMetallicSubPanelColorScheme(palette: SonvaAudioPalette): ColorScheme {
  val deepAccent = lerp(palette.accent, Color(0xFF0B2239), 0.34f)
  return lightColorScheme(
    primary = deepAccent,
    onPrimary = Color.White,
    primaryContainer = lerp(palette.accentIce, Color.White, 0.25f),
    onPrimaryContainer = Color(0xFF0A1724),
    inversePrimary = palette.accentIce,
    secondary = Color(0xFF3E4A56),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD9E3ED),
    onSecondaryContainer = palette.drawerText,
    tertiary = Color(0xFF8A4F00),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFE0B2),
    onTertiaryContainer = Color(0xFF3A2000),
    background = Color.Transparent,
    onBackground = palette.drawerText,
    surface = Color(0xFFD5DDE5),
    onSurface = palette.drawerText,
    surfaceVariant = Color(0xFFC0CAD4),
    onSurfaceVariant = Color(0xFF313B46),
    surfaceContainerLowest = Color(0xFFF0F4F8),
    surfaceContainerLow = Color(0xFFE0E7EE),
    surfaceContainer = Color(0xFFD3DCE5),
    surfaceContainerHigh = Color(0xFFC4CED8),
    surfaceContainerHighest = Color(0xFF98A4B1),
    outline = Color(0xFF49535E),
    outlineVariant = Color(0xFF5D6772).copy(alpha = 0.42f),
    inverseSurface = Color(0xFF20272F),
    inverseOnSurface = Color(0xFFEDF2F7),
  )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SonvaCanvasTuningSheet(
  settings: CanvasSettings,
  telemetry: CanvasPerformanceSnapshot,
  palette: SonvaAudioPalette,
  onUpdate: ((CanvasSettings) -> CanvasSettings) -> Unit,
  onReset: () -> Unit,
  onDismiss: () -> Unit,
  auraCanvasRecommendation: AuraCanvasRecommendation? = null,
  onAcceptAuraCanvas: (AuraCanvasRecommendation) -> Unit = {},
  onDismissAuraCanvas: (String) -> Unit = {},
) {
  val strings = LocalSonvaAudioStrings.current
  val sheetShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)

  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
    shape = sheetShape,
    containerColor = Color.Transparent,
    scrimColor = Color.Black.copy(alpha = 0.56f),
    dragHandle = null,
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .heightIn(max = 620.dp)
        .shadow(20.dp, sheetShape)
        .clip(sheetShape)
        .sonvaBrushedSilverSurface(palette)
        .border(
          BorderStroke(
            1.5.dp,
            Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.92f), Color(0xFF535D67))),
          ),
          shape = sheetShape,
        )
        .navigationBarsPadding()
        .testTag("sonva_canvas_tuning_sheet"),
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(top = 12.dp, bottom = 12.dp, start = 20.dp, end = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        Box(
          modifier = Modifier
            .width(44.dp)
            .height(5.dp)
            .clip(RoundedCornerShape(50))
            .background(Brush.verticalGradient(listOf(Color(0xFF424B54), Color(0xFF7B8692))))
            .border(0.6.dp, Color.White.copy(alpha = 0.55f), RoundedCornerShape(50)),
        )
        Spacer(modifier = Modifier.height(10.dp))
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Text(
            text = strings.canvasTuningTitle,
            color = palette.drawerText,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
          )
          TextButton(
            onClick = onReset,
            modifier = Modifier.testTag("sonva_canvas_reset_btn"),
          ) {
            Icon(
              imageVector = Icons.Rounded.RestartAlt,
              contentDescription = strings.canvasResetDefaults,
              tint = palette.drawerText,
              modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text(
              text = strings.canvasResetDefaults,
              color = palette.drawerText,
              fontSize = 12.sp,
              fontWeight = FontWeight.SemiBold,
            )
          }
        }
      }

      SonvaMetallicEngravedDivider()

      Column(
        modifier = Modifier
          .fillMaxWidth()
          .verticalScroll(rememberScrollState())
          .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
      ) {
        if (auraCanvasRecommendation != null) {
          val recStyleLabel = auraCanvasRecommendation.targetStyle?.let { strings.vizStyleLabel(it) }
            ?: strings.canvasTuningTitle
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .clip(RoundedCornerShape(14.dp))
              .background(palette.accent.copy(alpha = 0.14f))
              .border(1.dp, palette.accent.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
              .padding(horizontal = 12.dp, vertical = 8.dp)
              .testTag("canvas_aura_suggestion_pill"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Icon(
              imageVector = Icons.Rounded.AutoAwesome,
              contentDescription = null,
              tint = palette.accent,
              modifier = Modifier.size(18.dp),
            )
            Text(
              text = strings.auraCanvasSuggestFmt(recStyleLabel, auraCanvasRecommendation.confidencePercent),
              color = palette.drawerText,
              fontSize = 12.sp,
              fontWeight = FontWeight.SemiBold,
              modifier = Modifier.weight(1f),
            )
            TextButton(
              onClick = { onAcceptAuraCanvas(auraCanvasRecommendation) },
              colors = ButtonDefaults.textButtonColors(contentColor = palette.accent),
              modifier = Modifier
                .heightIn(min = 40.dp)
                .testTag("canvas_aura_apply_btn"),
            ) {
              Text(strings.auraApplyAction, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            IconButton(
              onClick = { onDismissAuraCanvas(auraCanvasRecommendation.key) },
              modifier = Modifier
                .size(36.dp)
                .testTag("canvas_aura_dismiss_btn"),
            ) {
              Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = strings.auraDismissAction,
                tint = palette.drawerText,
                modifier = Modifier.size(16.dp),
              )
            }
          }
        }

        Text(
          text = strings.canvasSmoothingLabel,
          color = palette.drawerText,
          fontSize = 13.sp,
          fontWeight = FontWeight.Bold,
        )
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          CanvasSmoothingPreset.entries.forEach { preset ->
            val selected = settings.smoothing == preset
            val label = when (preset) {
              CanvasSmoothingPreset.SNAPPY -> strings.canvasSmoothingSnappy
              CanvasSmoothingPreset.BALANCED -> strings.canvasSmoothingBalanced
              CanvasSmoothingPreset.SILKY -> strings.canvasSmoothingSilky
            }
            CanvasChoiceChip(
              label = label,
              isSelected = selected,
              palette = palette,
              onClick = { onUpdate { it.copy(smoothing = preset) } },
              modifier = Modifier
                .weight(1f)
                .testTag("canvas_smoothing_${preset.wireName}"),
            )
          }
        }

        Text(
          text = strings.canvasTiltLabel,
          color = palette.drawerText,
          fontSize = 13.sp,
          fontWeight = FontWeight.Bold,
        )
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          CanvasFrequencyTilt.entries.forEach { tilt ->
            val selected = settings.frequencyTilt == tilt
            val label = when (tilt) {
              CanvasFrequencyTilt.NEUTRAL -> strings.canvasTiltNeutral
              CanvasFrequencyTilt.BASS_FOCUS -> strings.canvasTiltBass
              CanvasFrequencyTilt.VOCAL_CLEAR -> strings.canvasTiltVocal
              CanvasFrequencyTilt.AIRY_TREBLE -> strings.canvasTiltTreble
            }
            CanvasChoiceChip(
              label = label,
              isSelected = selected,
              palette = palette,
              onClick = { onUpdate { it.copy(frequencyTilt = tilt) } },
              modifier = Modifier
                .weight(1f)
                .testTag("canvas_tilt_${tilt.wireName}"),
            )
          }
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = strings.canvasSensitivityLabel,
            color = palette.drawerText,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
          )
          Text(
            text = "${(settings.sensitivity * 100f).roundToInt()}%",
            color = palette.drawerText,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
          )
        }
        Slider(
          value = settings.sensitivity,
          onValueChange = { value -> onUpdate { it.copy(sensitivity = value) } },
          valueRange = 0.5f..1.8f,
          colors = SliderDefaults.colors(
            thumbColor = palette.accent,
            activeTrackColor = palette.accent,
            inactiveTrackColor = Color(0xFF5D6772).copy(alpha = 0.35f),
          ),
          modifier = Modifier
            .fillMaxWidth()
            .testTag("canvas_sensitivity_slider"),
        )

        Text(
          text = strings.canvasRefreshLabel,
          color = palette.drawerText,
          fontSize = 13.sp,
          fontWeight = FontWeight.Bold,
        )
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          CanvasRefreshRateMode.entries.forEach { mode ->
            val selected = settings.refreshRateMode == mode
            val label = when (mode) {
              CanvasRefreshRateMode.STANDARD_60HZ -> strings.canvasRefreshStandard
              CanvasRefreshRateMode.ECO_30HZ -> strings.canvasRefreshEco
            }
            CanvasChoiceChip(
              label = label,
              isSelected = selected,
              palette = palette,
              onClick = { onUpdate { it.copy(refreshRateMode = mode) } },
              modifier = Modifier
                .weight(1f)
                .testTag("canvas_refresh_${mode.wireName}"),
            )
          }
        }

        Box(
          modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF1F2730).copy(alpha = 0.12f))
            .border(1.dp, Color.White.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag("canvas_telemetry_badge"),
        ) {
          Text(
            text = strings.canvasStatsFormat(
              telemetry.usingDirectPcm,
              telemetry.framesProcessed,
              telemetry.framesSkippedThrottle,
              telemetry.lastComputeMicros,
            ),
            color = palette.drawerText,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
          )
        }
      }
    }
  }
}

@Composable
private fun CanvasChoiceChip(
  label: String,
  isSelected: Boolean,
  palette: SonvaAudioPalette,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val chipShape = RoundedCornerShape(10.dp)
  Box(
    modifier = modifier
      .heightIn(min = 48.dp)
      .clip(chipShape)
      .background(
        if (isSelected) {
          Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.92f), palette.accentIce, palette.accent))
        } else {
          Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.45f), Color(0xFFB5C0CA).copy(alpha = 0.65f)))
        },
      )
      .border(
        width = 1.dp,
        color = if (isSelected) Color.White else Color(0xFF5D6772).copy(alpha = 0.5f),
        shape = chipShape,
      )
      .semantics { selected = isSelected }
      .clickable(role = Role.Button, onClick = onClick)
      .padding(horizontal = 6.dp),
    contentAlignment = Alignment.Center,
  ) {
    Text(
      text = label,
      color = if (isSelected) Color(0xFF0E161E) else palette.drawerText,
      fontSize = 11.sp,
      fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
    )
  }
}
