package com.example.ui.sonva

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.model.CanvasRefreshRateMode
import com.example.data.model.CanvasSettings
import com.example.data.model.CanvasSmoothingPreset
import com.example.data.model.VisualizerFrame
import com.example.data.model.VisualizerStyle
import com.example.playback.pegel.GAIN_LIMIT_DB
import com.example.playback.pegel.GAIN_STEP_DB
import com.example.playback.pegel.SoundState
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun SonvaTopBar(
  palette: SonvaAudioPalette,
  onBackClick: () -> Unit,
  onMenuClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val strings = LocalSonvaAudioStrings.current
  Row(
    modifier = modifier
      .fillMaxWidth()
      .background(palette.brushedMetalHorizontal)
      .border(BorderStroke(1.dp, palette.borderLowlight))
      .statusBarsPadding()
      .padding(horizontal = 8.dp, vertical = 6.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      IconButton(
        onClick = onBackClick,
        modifier = Modifier
          .size(48.dp)
          .testTag("sonva_audio_back_button"),
      ) {
        Icon(
          imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
          contentDescription = strings.backContentDescription,
          tint = palette.textPrimary.copy(alpha = 0.9f),
          modifier = Modifier.size(28.dp),
        )
      }
      Spacer(modifier = Modifier.width(2.dp))
      SonvaLogoBadge(palette = palette, size = 36.dp)
      Spacer(modifier = Modifier.width(10.dp))
      Image(
        painter = painterResource(if (palette.isLight) R.drawable.sonva_b else R.drawable.sonva_w),
        contentDescription = strings.appBrandTitle,
        contentScale = ContentScale.Fit,
        alignment = Alignment.CenterStart,
        modifier = Modifier
          .height(19.dp)
          .testTag("sonva_topbar_wordmark"),
      )
    }

    IconButton(
      onClick = onMenuClick,
      modifier = Modifier.testTag("sonva_drawer_menu_button"),
    ) {
      Icon(
        imageVector = Icons.Rounded.Tune,
        contentDescription = strings.menuContentDescription,
        tint = palette.textPrimary.copy(alpha = 0.92f),
        modifier = Modifier.size(24.dp),
      )
    }
  }
}

@Composable
fun SonvaLogoBadge(
  @Suppress("UNUSED_PARAMETER")
  palette: SonvaAudioPalette,
  size: Dp,
  modifier: Modifier = Modifier,
  lightEmboss: Boolean = false,
) {
  Image(
    painter = painterResource(R.drawable.circle_logo),
    contentDescription = null,
    contentScale = ContentScale.Crop,
    modifier = modifier
      .size(size)
      .shadow(if (lightEmboss) 5.dp else 3.dp, CircleShape, clip = false)
      .clip(CircleShape)
      .testTag("sonva_circle_logo"),
  )
}

@Composable
fun SonvaMainTabs(
  activeTab: SonvaMainTab,
  palette: SonvaAudioPalette,
  onTabSelected: (SonvaMainTab) -> Unit,
  modifier: Modifier = Modifier,
) {
  val strings = LocalSonvaAudioStrings.current
  Box(
    modifier = modifier
      .fillMaxWidth()
      .background(palette.screenBackground)
      .padding(horizontal = 12.dp, vertical = 8.dp),
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .clip(RoundedCornerShape(14.dp))
        .background(palette.slotTrackDark)
        .border(1.dp, palette.metalDark.copy(alpha = 0.75f), RoundedCornerShape(14.dp))
        .padding(3.dp),
      horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
      SonvaMainTab.entries.forEach { tab ->
        val isSelected = tab == activeTab
        val label = if (tab == SonvaMainTab.EQUALIZER) strings.tabEqualizer else strings.tabKnobs
        val tag = if (tab == SonvaMainTab.EQUALIZER) "sonva_tab_equalizer" else "sonva_tab_knobs"
        Box(
          modifier = Modifier
            .weight(1f)
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(
              if (isSelected) {
                Brush.verticalGradient(
                  listOf(palette.metalMid, palette.metalDark, palette.panelDark),
                )
              } else {
                Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent))
              },
            )
            .border(
              width = if (isSelected) 1.dp else 0.dp,
              color = if (isSelected) palette.borderHighlight.copy(alpha = 0.45f) else Color.Transparent,
              shape = RoundedCornerShape(11.dp),
            )
            .semantics {
              selected = isSelected
            }
            .clickable(role = Role.Tab) { onTabSelected(tab) }
            .testTag(tag),
          contentAlignment = Alignment.Center,
        ) {
          Text(
            text = label,
            color = if (isSelected) palette.accentIce else palette.textSecondary.copy(alpha = 0.75f),
            fontSize = 15.sp,
            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          if (isSelected) {
            Box(
              modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth(0.76f)
                .height(2.5.dp)
                .background(
                  Brush.horizontalGradient(
                    listOf(Color.Transparent, palette.accentIce, palette.accentIce, Color.Transparent),
                  ),
                ),
            )
          }
        }
      }
    }
  }
}

@Composable
fun SonvaMetalSwitch(
  checked: Boolean,
  palette: SonvaAudioPalette,
  contentDescriptionText: String,
  onCheckedChange: (Boolean) -> Unit,
  modifier: Modifier = Modifier,
) {
  val strings = LocalSonvaAudioStrings.current
  val outerW = 70.dp
  val outerH = 34.dp

  Box(
    modifier = modifier
      .minimumInteractiveComponentSize()
      .clickable(role = Role.Switch) { onCheckedChange(!checked) }
      .semantics {
        contentDescription = contentDescriptionText
        toggleableState = if (checked) ToggleableState.On else ToggleableState.Off
      },
    contentAlignment = Alignment.Center,
  ) {
    // Outer chamfered recessed oval bezel (Image 4)
    Box(
      modifier = Modifier
        .width(outerW)
        .height(outerH)
        .clip(RoundedCornerShape(50))
        .background(
          Brush.verticalGradient(
            0.0f to Color(0xFF1D232A),
            0.5f to Color(0xFF4B5560),
            1.0f to Color(0xFFA8B4C0).copy(alpha = 0.72f),
          ),
        )
        .padding(3.dp),
    ) {
      // Inner recessed capsule cavity
      Box(
        modifier = Modifier
          .fillMaxSize()
          .clip(RoundedCornerShape(50))
          .background(
            if (checked) {
              Brush.verticalGradient(
                0.0f to lerp(palette.accent, Color.Black, 0.35f),
                0.35f to palette.accent,
                1.0f to palette.accentIce,
              )
            } else {
              Brush.verticalGradient(
                0.0f to Color(0xFF0E1217),
                0.45f to Color(0xFF1F262E),
                1.0f to Color(0xFF2D353F),
              )
            },
          )
          .border(
            width = 0.8.dp,
            brush = Brush.verticalGradient(
              listOf(
                Color.Black.copy(alpha = 0.75f),
                Color.White.copy(alpha = if (checked) 0.45f else 0.18f),
              ),
            ),
            shape = RoundedCornerShape(50),
          )
          .padding(horizontal = 2.dp),
      ) {
        if (checked) {
          Text(
            text = strings.switchOn,
            color = if (palette.accent.luminance() > 0.58f) Color(0xFF161D24) else Color.White.copy(alpha = 0.92f),
            fontSize = 10.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 0.4.sp,
            modifier = Modifier
              .align(Alignment.CenterStart)
              .padding(start = 9.dp),
          )
        } else {
          Text(
            text = strings.switchOff,
            color = Color(0xFF9AA5B1),
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.3.sp,
            modifier = Modifier
              .align(Alignment.CenterEnd)
              .padding(end = 8.dp),
          )
        }

        // 3D domed spherical thumb cap with inner track shadow & top-left specular catchlight
        Canvas(
          modifier = Modifier
            .align(if (checked) Alignment.CenterEnd else Alignment.CenterStart)
            .size(24.dp),
        ) {
          val r = size.minDimension / 2f
          val center = Offset(size.width / 2f, size.height / 2f)
          // Cast shadow inside track
          drawCircle(
            color = Color.Black.copy(alpha = 0.52f),
            radius = r,
            center = Offset(center.x + if (checked) -2.dp.toPx() else 2.dp.toPx(), center.y + 1.5.dp.toPx()),
          )
          // Spherical ceramic-metal body
          drawCircle(
            brush = Brush.radialGradient(
              colorStops = arrayOf(
                0.0f to Color.White,
                0.28f to Color(0xFFEFF4F8),
                0.68f to Color(0xFFBAC4CE),
                1.0f to Color(0xFF707B86),
              ),
              center = Offset(center.x - r * 0.28f, center.y - r * 0.28f),
              radius = r * 1.45f,
            ),
            radius = r - 0.5.dp.toPx(),
            center = center,
          )
          // Rim specular edge
          drawCircle(
            brush = Brush.verticalGradient(
              listOf(Color.White.copy(alpha = 0.92f), Color(0xFF454E58)),
            ),
            radius = r - 0.5.dp.toPx(),
            center = center,
            style = Stroke(width = 0.9.dp.toPx()),
          )
        }
      }
    }
  }
}

@Composable
fun SonvaSpectrumCard(
  frame: VisualizerFrame,
  style: VisualizerStyle,
  dspEnabled: Boolean,
  isPlaying: Boolean,
  micGranted: Boolean,
  visualizerNeedsMic: Boolean,
  palette: SonvaAudioPalette,
  onSelectStyle: (VisualizerStyle) -> Unit,
  onRequestMicPermission: () -> Unit,
  modifier: Modifier = Modifier,
  canvasHeight: Dp = 74.dp,
  isUiVisible: Boolean = true,
  canvasSettings: CanvasSettings = CanvasSettings(),
  onOpenCanvasTuning: (() -> Unit)? = null,
) {
  val strings = LocalSonvaAudioStrings.current
  val latestFrame by rememberUpdatedState(frame)
  val latestPlaying by rememberUpdatedState(isPlaying)
  val latestSettings by rememberUpdatedState(canvasSettings)
  val hasSignalAccess = micGranted || !visualizerNeedsMic

  val bandCount = 26
  val waveCount = 48
  val animBins = remember { FloatArray(bandCount) }
  val animPeaks = remember { FloatArray(bandCount) }
  val animWave = remember { FloatArray(waveCount) }
  val wavePath = remember { Path() }
  var renderTick by remember { mutableIntStateOf(0) }

  LaunchedEffect(dspEnabled, isPlaying, hasSignalAccess, isUiVisible) {
    if (!isUiVisible) {
      return@LaunchedEffect
    }
    if (!dspEnabled || !hasSignalAccess) {
      animBins.fill(0f)
      animPeaks.fill(0f)
      animWave.fill(0f)
      renderTick++
      return@LaunchedEffect
    }
    val wakeSignal = Channel<Unit>(Channel.CONFLATED)
    launch {
      snapshotFlow { Triple(latestFrame, latestSettings, latestPlaying) }
        .collect { wakeSignal.trySend(Unit) }
    }
    var lastDrawNanos = 0L
    while (isActive) {
      var lastNanos = 0L
      while (isActive) {
        var settled = false
        withFrameNanos { now ->
          val cfg = latestSettings
          val minDrawStepNs = if (cfg.refreshRateMode == CanvasRefreshRateMode.ECO_30HZ) {
            31_000_000L
          } else {
            0L
          }
          if (lastDrawNanos != 0L && minDrawStepNs > 0L && (now - lastDrawNanos) < minDrawStepNs) {
            return@withFrameNanos
          }
          lastDrawNanos = now

          val dtSec = if (lastNanos == 0L) 0.016f else ((now - lastNanos) / 1_000_000_000f).coerceIn(0.004f, 0.05f)
          lastNanos = now
          val f = latestFrame
          val (attackSpeed, decayRateScale) = when (cfg.smoothing) {
            CanvasSmoothingPreset.SNAPPY -> 38f to 5.2f
            CanvasSmoothingPreset.BALANCED -> 28f to 3.8f
            CanvasSmoothingPreset.SILKY -> 16f to 2.1f
          }
          val decayRate = dtSec * decayRateScale
          val peakDrop = dtSec * 0.7f
          var maxDelta = 0f

          for (i in 0 until bandCount) {
            val target = if (latestPlaying && f.bins.isNotEmpty()) {
              val srcIdx = ((i.toFloat() / bandCount) * f.bins.size).toInt().coerceIn(0, f.bins.lastIndex)
              f.bins[srcIdx].coerceIn(0f, 1f)
            } else {
              0f
            }
            val cur = animBins[i]
            val next = if (target >= cur) {
              cur + (target - cur) * minOf(1f, dtSec * attackSpeed)
            } else {
              (cur - decayRate).coerceAtLeast(target)
            }
            animBins[i] = next
            maxDelta = max(maxDelta, abs(target - next))

            val prevPeak = animPeaks[i]
            val nextPeak = if (next > prevPeak) {
              next
            } else {
              max(next, (prevPeak - peakDrop).coerceAtLeast(0f))
            }
            animPeaks[i] = nextPeak
            maxDelta = max(maxDelta, abs(nextPeak - next))
          }
          for (i in 0 until waveCount) {
            val target = if (latestPlaying && f.waveform.isNotEmpty()) {
              val srcIdx = ((i.toFloat() / waveCount) * f.waveform.size).toInt().coerceIn(0, f.waveform.lastIndex)
              f.waveform[srcIdx].coerceIn(-1f, 1f)
            } else {
              0f
            }
            val nextW = animWave[i] + (target - animWave[i]) * minOf(1f, dtSec * 22f)
            animWave[i] = nextW
            maxDelta = max(maxDelta, abs(target - nextW))
          }
          renderTick++
          settled = maxDelta < 0.003f
        }
        if (settled) break
      }
      if (!isActive) break
      wakeSignal.receive()
    }
  }

  Column(
    modifier = modifier
      .fillMaxWidth()
      .sonvaBevelCard(palette = palette, shape = RoundedCornerShape(18.dp))
      .padding(horizontal = 10.dp, vertical = 10.dp)
      .testTag("sonva_spectrum_card"),
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .clip(RoundedCornerShape(12.dp))
        .background(palette.slotTrackDark)
        .border(1.dp, palette.borderLowlight, RoundedCornerShape(12.dp))
        .padding(3.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      VisualizerStyle.entries.forEachIndexed { index, option ->
        val isSelected = option == style
        Box(
          modifier = Modifier
            .weight(1f)
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(
              if (isSelected) {
                Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.92f), palette.accentIce, palette.accent))
              } else {
                Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent))
              },
            )
            .border(
              width = if (isSelected) 1.dp else 0.dp,
              color = if (isSelected) Color.White.copy(alpha = 0.7f) else Color.Transparent,
              shape = RoundedCornerShape(9.dp),
            )
            .semantics { selected = isSelected }
            .clickable { onSelectStyle(option) }
            .testTag("sonva_viz_style_${option.name.lowercase()}"),
          contentAlignment = Alignment.Center,
        ) {
          Text(
            text = strings.vizStyleLabel(option),
            color = if (isSelected) Color(0xFF101820) else palette.textSecondary,
            fontSize = 11.sp,
            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
        if (index < VisualizerStyle.entries.lastIndex) {
          Box(
            modifier = Modifier
              .padding(horizontal = 2.dp)
              .width(1.dp)
              .height(18.dp)
              .background(palette.borderHighlight.copy(alpha = 0.25f)),
          )
        }
      }
    }

    Spacer(modifier = Modifier.height(10.dp))

    if (visualizerNeedsMic && !micGranted && dspEnabled) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .height(canvasHeight)
          .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text(
          text = strings.vizMicHint,
          color = palette.textOnSteelBottom,
          fontSize = 12.sp,
          modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        Button(
          onClick = onRequestMicPermission,
          colors = ButtonDefaults.buttonColors(containerColor = palette.accentIce, contentColor = palette.onAccent),
          modifier = Modifier.testTag("sonva_viz_grant_mic"),
        ) {
          Text(strings.vizGrantMic, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
      }
    } else {
      val vizBayShape = RoundedCornerShape(12.dp)
      Box(
        modifier = Modifier
          .fillMaxWidth()
          .height(canvasHeight)
          .clip(vizBayShape)
          .background(
            Brush.verticalGradient(
              0.0f to Color(0xFF0B1016),
              0.48f to Color(0xFF141B24),
              1.0f to Color(0xFF1B2430),
            ),
          )
          .border(
            BorderStroke(
              1.dp,
              Brush.verticalGradient(
                listOf(
                  Color.Black.copy(alpha = 0.80f),
                  Color.White.copy(alpha = if (palette.isLight) 0.55f else 0.22f),
                ),
              ),
            ),
            shape = vizBayShape,
          )
          .padding(horizontal = 8.dp, vertical = 4.dp)
          .testTag("sonva_viz_display_bay"),
      ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
          @Suppress("UNUSED_VARIABLE")
          val tick = renderTick
          val baselineY = size.height - 4.dp.toPx()
          val maxBarHeight = (baselineY - 4.dp.toPx()).coerceAtLeast(4f)

          when (style) {
            VisualizerStyle.SPECTRUM_BARS,
            VisualizerStyle.LED_MATRIX,
            -> {
              val gap = 3.5.dp.toPx()
              val barWidth = ((size.width - gap * (bandCount - 1)) / bandCount).coerceAtLeast(2.5.dp.toPx())
              for (i in 0 until bandCount) {
                val x = i * (barWidth + gap)
                val v = animBins[i].coerceIn(0f, 1f)
                val barH = max(3.dp.toPx(), v * maxBarHeight)
                if (style == VisualizerStyle.LED_MATRIX) {
                  val segments = 9
                  val segGap = 1.8.dp.toPx()
                  val segH = ((maxBarHeight - segGap * (segments - 1)) / segments).coerceAtLeast(2f)
                  val activeSegs = max(1, (v * segments).roundToInt())
                  for (s in 0 until segments) {
                    val sy = baselineY - (s + 1) * segH - s * segGap
                    val lit = if (latestPlaying && dspEnabled) s < activeSegs else s == 0
                    drawRoundRect(
                      color = if (lit) {
                        if (s >= segments - 3) palette.accentIce else Color(0xFFD5DEE6).copy(alpha = 0.88f)
                      } else {
                        Color(0xFF222B36).copy(alpha = 0.55f)
                      },
                      topLeft = Offset(x, sy),
                      size = Size(barWidth, segH),
                      cornerRadius = CornerRadius(1.dp.toPx()),
                    )
                  }
                } else {
                  drawRoundRect(
                    brush = Brush.verticalGradient(
                      colors = listOf(palette.accentIce, Color(0xFFDCE4EC), palette.metalDark),
                      startY = baselineY - barH,
                      endY = baselineY,
                    ),
                    topLeft = Offset(x, baselineY - barH),
                    size = Size(barWidth, barH),
                    cornerRadius = CornerRadius(1.5.dp.toPx()),
                  )
                  val peakY = (baselineY - animPeaks[i] * maxBarHeight).coerceIn(2f, baselineY - 2f)
                  if (animPeaks[i] > 0.04f) {
                    drawRoundRect(
                      color = palette.accentIce,
                      topLeft = Offset(x, peakY - 2.dp.toPx()),
                      size = Size(barWidth, 2.dp.toPx()),
                      cornerRadius = CornerRadius(1.dp.toPx()),
                    )
                  }
                }
              }
            }

            VisualizerStyle.MIRROR_SYMMETRY -> {
              val gap = 3.5.dp.toPx()
              val barWidth = ((size.width - gap * (bandCount - 1)) / bandCount).coerceAtLeast(2.5.dp.toPx())
              val centerY = size.height / 2f
              for (i in 0 until bandCount) {
                val x = i * (barWidth + gap)
                val halfH = max(2.dp.toPx(), animBins[i] * (centerY - 4.dp.toPx()))
                drawRoundRect(
                  brush = Brush.verticalGradient(
                    colors = listOf(palette.accentIce, Color.White.copy(alpha = 0.9f), palette.accentIce),
                  ),
                  topLeft = Offset(x, centerY - halfH),
                  size = Size(barWidth, halfH * 2f),
                  cornerRadius = CornerRadius(1.5.dp.toPx()),
                )
              }
            }

            VisualizerStyle.AUDIO_WAVE -> {
              val midY = size.height / 2f
              val amp = size.height * 0.42f
              wavePath.reset()
              for (i in 0 until waveCount) {
                val x = (i.toFloat() / (waveCount - 1)) * size.width
                val y = midY + animWave[i] * amp
                if (i == 0) wavePath.moveTo(x, y) else wavePath.lineTo(x, y)
              }
              drawPath(
                path = wavePath,
                color = palette.accentIce,
                style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
              )
            }

            VisualizerStyle.RADIAL_PULSE -> {
              val cx = size.width / 2f
              val cy = size.height / 2f
              val maxR = minOf(size.width, size.height) * 0.46f
              drawCircle(
                color = palette.slotTrackDark,
                radius = maxR * 0.45f,
                center = Offset(cx, cy),
                style = Stroke(width = 2.dp.toPx()),
              )
              val rays = 24
              for (r in 0 until rays) {
                val angle = (r.toFloat() / rays) * (2f * PI.toFloat())
                val len = animBins[r % bandCount] * maxR * 0.55f
                val r0 = maxR * 0.42f
                val r1 = r0 + max(2.dp.toPx(), len)
                drawLine(
                  color = if (r % 2 == 0) palette.accentIce else Color.White.copy(alpha = 0.85f),
                  start = Offset(cx + cos(angle) * r0, cy + sin(angle) * r0),
                  end = Offset(cx + cos(angle) * r1, cy + sin(angle) * r1),
                  strokeWidth = 2.5.dp.toPx(),
                  cap = StrokeCap.Round,
                )
              }
            }
          }
        }

        if (onOpenCanvasTuning != null) {
          IconButton(
            onClick = onOpenCanvasTuning,
            modifier = Modifier
              .align(Alignment.TopStart)
              .size(48.dp)
              .testTag("sonva_canvas_tune_btn"),
          ) {
            Icon(
              imageVector = Icons.Rounded.Tune,
              contentDescription = strings.canvasTuningTitle,
              tint = Color(0xFFD5DEE6).copy(alpha = 0.72f),
              modifier = Modifier.size(16.dp),
            )
          }
        }

        if (!dspEnabled || !isPlaying) {
          Text(
            text = if (!dspEnabled) strings.vizStandbyDspOff else strings.vizStandbyPaused,
            color = Color(0xFFD5DEE6).copy(alpha = 0.84f),
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier
              .align(Alignment.TopEnd)
              .padding(top = 2.dp, end = 4.dp)
              .testTag("sonva_viz_standby_label"),
          )
        }
      }
    }
  }
}

@Composable
fun VerticalFaderSlider(
  value: Float,
  minValue: Float = -GAIN_LIMIT_DB,
  maxValue: Float = GAIN_LIMIT_DB,
  enabled: Boolean,
  bandDescription: String,
  gainStateText: String,
  palette: SonvaAudioPalette,
  onValueChange: (Float) -> Unit,
  modifier: Modifier = Modifier,
  sliderHeight: Dp = 178.dp,
) {
  val onChangeNow by rememberUpdatedState(onValueChange)
  var trackHeightPx by remember { mutableFloatStateOf(1f) }
  val normalized = ((value - minValue) / (maxValue - minValue)).coerceIn(0f, 1f)
  val steps = ((maxValue - minValue) / GAIN_STEP_DB).toInt() - 1

  fun updateFromOffsetY(y: Float) {
    if (!enabled || trackHeightPx <= 1f) return
    val clampedY = y.coerceIn(0f, trackHeightPx)
    val newNorm = 1f - (clampedY / trackHeightPx)
    val raw = minValue + newNorm * (maxValue - minValue)
    onChangeNow(SoundState.snapGain(raw.coerceIn(minValue, maxValue)))
  }

  Box(
    modifier = modifier
      .widthIn(min = 28.dp)
      .height(sliderHeight)
      .alpha(if (enabled) 1f else 0.52f)
      .semantics {
        contentDescription = bandDescription
        stateDescription = gainStateText
        progressBarRangeInfo = ProgressBarRangeInfo(value, minValue..maxValue, steps)
        if (enabled) {
          setProgress { target ->
            onChangeNow(SoundState.snapGain(target.coerceIn(minValue, maxValue)))
            true
          }
        } else {
          disabled()
        }
      }
      .pointerInput(enabled) {
        if (!enabled) return@pointerInput
        detectTapGestures { offset -> updateFromOffsetY(offset.y - 12.dp.toPx()) }
      }
      .pointerInput(enabled) {
        if (!enabled) return@pointerInput
        detectVerticalDragGestures(
          onDragStart = { offset -> updateFromOffsetY(offset.y - 12.dp.toPx()) },
        ) { change, _ ->
          change.consume()
          updateFromOffsetY(change.position.y - 12.dp.toPx())
        }
      },
    contentAlignment = Alignment.Center,
  ) {
    Canvas(modifier = Modifier.fillMaxSize()) {
      val topPad = 14.dp.toPx()
      trackHeightPx = (size.height - 2f * topPad).coerceAtLeast(1f)
      val trackW = 5.5.dp.toPx()
      val centerX = size.width / 2f
      val bottomY = topPad + trackHeightPx
      val thumbY = topPad + (1f - normalized) * trackHeightPx

      // Recessed calibration tick marks flanking the fader channel (Images 3 & 5)
      val tickCount = 16
      for (t in 0..tickCount) {
        val ty = topPad + (t.toFloat() / tickCount) * trackHeightPx
        val isMajor = t == 0 || t == tickCount / 2 || t == tickCount
        val innerX = trackW / 2f + 2.dp.toPx()
        val outerX = innerX + if (isMajor) 6.5.dp.toPx() else 3.8.dp.toPx()
        val darkColor = Color.Black.copy(alpha = if (isMajor) 0.45f else 0.25f)
        val lightColor = Color.White.copy(alpha = if (isMajor) 0.22f else 0.10f)
        val strokeW = if (isMajor) 1.dp.toPx() else 0.7.dp.toPx()
        drawLine(darkColor, Offset(centerX - outerX, ty), Offset(centerX - innerX, ty), strokeW)
        drawLine(lightColor, Offset(centerX - outerX, ty + 0.8.dp.toPx()), Offset(centerX - innerX, ty + 0.8.dp.toPx()), 0.5.dp.toPx())
        drawLine(darkColor, Offset(centerX + innerX, ty), Offset(centerX + outerX, ty), strokeW)
        drawLine(lightColor, Offset(centerX + innerX, ty + 0.8.dp.toPx()), Offset(centerX + outerX, ty + 0.8.dp.toPx()), 0.5.dp.toPx())
      }

      // Deep machined vertical fader slot (Image 3 & 5)
      drawRoundRect(
        brush = Brush.horizontalGradient(
          0.0f to Color(0xFF06080B),
          0.5f to Color(0xFF14181D),
          1.0f to Color(0xFF090C10),
          startX = centerX - trackW / 2f,
          endX = centerX + trackW / 2f,
        ),
        topLeft = Offset(centerX - trackW / 2f, topPad),
        size = Size(trackW, trackHeightPx),
        cornerRadius = CornerRadius(trackW / 2f),
      )

      // Slot bevel rim
      drawRoundRect(
        brush = Brush.verticalGradient(
          listOf(Color.Black.copy(alpha = 0.7f), Color.White.copy(alpha = 0.22f)),
        ),
        topLeft = Offset(centerX - trackW / 2f, topPad),
        size = Size(trackW, trackHeightPx),
        style = Stroke(width = 0.8.dp.toPx()),
        cornerRadius = CornerRadius(trackW / 2f),
      )

      // Glowing illuminated lower slot + soft bloom bleeding onto steel (Image 5)
      val glowH = (bottomY - thumbY).coerceAtLeast(0f)
      if (glowH > 1.5f) {
        drawRoundRect(
          color = palette.accent.copy(alpha = 0.22f),
          topLeft = Offset(centerX - trackW * 1.15f, thumbY),
          size = Size(trackW * 2.3f, glowH + 1.5.dp.toPx()),
          cornerRadius = CornerRadius(trackW),
        )
        drawRoundRect(
          color = palette.accentIce.copy(alpha = 0.42f),
          topLeft = Offset(centerX - trackW * 0.65f, thumbY),
          size = Size(trackW * 1.3f, glowH),
          cornerRadius = CornerRadius(trackW * 0.65f),
        )
        drawRoundRect(
          brush = Brush.verticalGradient(
            colors = listOf(Color.White, palette.accentIce, palette.accent),
            startY = thumbY,
            endY = bottomY,
          ),
          topLeft = Offset(centerX - trackW * 0.38f, thumbY),
          size = Size(trackW * 0.76f, glowH),
          cornerRadius = CornerRadius(trackW * 0.4f),
        )
      }

      // 3D Sculpted Machined Fader Saddle Cap (Images 3 & 5)
      val capW = 22.dp.toPx()
      val capH = 26.dp.toPx()
      val capLeft = centerX - capW / 2f
      val capTop = thumbY - capH / 2f
      val capCorner = CornerRadius(2.5.dp.toPx())

      // Soft directional cast shadow to bottom-right onto steel
      drawRoundRect(
        color = Color.Black.copy(alpha = 0.34f),
        topLeft = Offset(capLeft + 3.dp.toPx(), capTop + 4.dp.toPx()),
        size = Size(capW, capH),
        cornerRadius = CornerRadius(3.5.dp.toPx()),
      )
      drawRoundRect(
        color = Color.Black.copy(alpha = 0.56f),
        topLeft = Offset(capLeft + 1.4.dp.toPx(), capTop + 2.dp.toPx()),
        size = Size(capW, capH),
        cornerRadius = capCorner,
      )

      // Concave metallic saddle profile (top bright chamfer -> ribbed concave grip -> bottom bevel)
      drawRoundRect(
        brush = Brush.verticalGradient(
          0.00f to Color(0xFFFAFDFE),
          0.14f to Color(0xFFD0D9E2),
          0.22f to Color(0xFF5D6670),
          0.32f to Color(0xFFA7B1BC),
          0.42f to Color(0xFF4C555F),
          0.50f to Color(0xFF1F252C),
          0.58f to Color(0xFF5D6670),
          0.70f to Color(0xFFB3BDC8),
          0.84f to Color(0xFFE7EEF4),
          0.93f to Color(0xFF8C96A1),
          1.00f to Color(0xFF394048),
          startY = capTop,
          endY = capTop + capH,
        ),
        topLeft = Offset(capLeft, capTop),
        size = Size(capW, capH),
        cornerRadius = capCorner,
      )

      // Crisp left/top light bevel and bottom/right dark edge
      drawRoundRect(
        brush = Brush.linearGradient(
          colors = listOf(Color.White.copy(alpha = 0.92f), Color(0xFF282F36)),
          start = Offset(capLeft, capTop),
          end = Offset(capLeft + capW, capTop + capH),
        ),
        topLeft = Offset(capLeft, capTop),
        size = Size(capW, capH),
        style = Stroke(width = 0.9.dp.toPx()),
        cornerRadius = capCorner,
      )

      // Machined horizontal grip grooves + razor-sharp center index line (Image 3)
      val grooveOffsets = listOf(-6.5f, -3.5f, 3.5f, 6.5f)
      grooveOffsets.forEach { offsetDp ->
        val gy = thumbY + offsetDp.dp.toPx()
        drawLine(
          color = Color(0xFF2A3139),
          start = Offset(capLeft + 1.5.dp.toPx(), gy),
          end = Offset(capLeft + capW - 1.5.dp.toPx(), gy),
          strokeWidth = 0.9.dp.toPx(),
        )
        drawLine(
          color = Color.White.copy(alpha = 0.38f),
          start = Offset(capLeft + 1.5.dp.toPx(), gy + 0.8.dp.toPx()),
          end = Offset(capLeft + capW - 1.5.dp.toPx(), gy + 0.8.dp.toPx()),
          strokeWidth = 0.6.dp.toPx(),
        )
      }
      // Crisp center index line across the saddle
      drawLine(
        color = Color(0xFF14181E),
        start = Offset(capLeft + 0.8.dp.toPx(), thumbY - 0.5.dp.toPx()),
        end = Offset(capLeft + capW - 0.8.dp.toPx(), thumbY - 0.5.dp.toPx()),
        strokeWidth = 1.6.dp.toPx(),
      )
      drawLine(
        color = Color.White.copy(alpha = 0.55f),
        start = Offset(capLeft + 0.8.dp.toPx(), thumbY + 0.9.dp.toPx()),
        end = Offset(capLeft + capW - 0.8.dp.toPx(), thumbY + 0.9.dp.toPx()),
        strokeWidth = 0.7.dp.toPx(),
      )
    }
  }
}

@Composable
fun SonvaRotaryKnob(
  value: Float,
  minValue: Float,
  maxValue: Float,
  palette: SonvaAudioPalette,
  contentDescriptionText: String,
  valueStateText: String,
  onValueChange: (Float) -> Unit,
  modifier: Modifier = Modifier,
  knobSize: Dp = 74.dp,
  startAngleDeg: Float = 135f,
  sweepAngleDeg: Float = 270f,
  bipolarFromCenter: Boolean = false,
  enabled: Boolean = true,
  indicatorColor: Color = palette.accentIce,
  arcEndColor: Color = palette.accent,
  onDoubleTapReset: (() -> Unit)? = null,
) {
  val onChangeNow by rememberUpdatedState(onValueChange)
  val latestValue by rememberUpdatedState(value)
  val externalFraction = ((value - minValue) / (maxValue - minValue)).coerceIn(0f, 1f)
  var isDragging by remember { mutableStateOf(false) }
  var dragFraction by remember { mutableFloatStateOf(externalFraction) }
  val fraction = if (isDragging) dragFraction else externalFraction
  val currentAngle = startAngleDeg + fraction * sweepAngleDeg

  Box(
    modifier = modifier
      .size(knobSize + 24.dp)
      .alpha(if (enabled) 1f else 0.45f)
      .semantics {
        contentDescription = contentDescriptionText
        stateDescription = valueStateText
        progressBarRangeInfo = ProgressBarRangeInfo(value.coerceIn(minValue, maxValue), minValue..maxValue)
        if (enabled) {
          setProgress { target ->
            onChangeNow(target.coerceIn(minValue, maxValue))
            true
          }
        } else {
          disabled()
        }
      }
      .pointerInput(enabled, minValue, maxValue, sweepAngleDeg) {
        if (!enabled) return@pointerInput
        val travelPx = 200.dp.toPx().coerceAtLeast(120f)
        val minRadiusPx = 24.dp.toPx().coerceAtLeast(24f)
        val blendLowPx = 8.dp.toPx()
        val blendSpanPx = 12.dp.toPx().coerceAtLeast(1f)
        val sweepRad = Math.toRadians(sweepAngleDeg.toDouble()).toFloat().coerceAtLeast(0.5f)
        val center = Offset(size.width / 2f, size.height / 2f)
        val captureSlop = viewConfiguration.touchSlop * 0.35f
        awaitEachGesture {
          val down = awaitFirstDown(requireUnconsumed = false)
          val startFrac = ((latestValue - minValue) / (maxValue - minValue)).coerceIn(0f, 1f)
          var localFrac = startFrac
          var activeDrag = false
          var accumDx = 0f
          var accumDy = 0f

          try {
            while (true) {
              val event = awaitPointerEvent(PointerEventPass.Initial)
              val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull() ?: break
              if (!change.pressed) {
                if (activeDrag) {
                  change.consume()
                }
                break
              }
              val delta = change.position - change.previousPosition
              accumDx += delta.x
              accumDy += delta.y
              if (!activeDrag && hypot(accumDx, accumDy) > captureSlop) {
                activeDrag = true
                isDragging = true
                dragFraction = startFrac
              }
              if (activeDrag && (delta.x != 0f || delta.y != 0f)) {
                change.consume()
                val relX = change.position.x - center.x
                val relY = change.position.y - center.y
                val r = hypot(relX, relY)
                val effectiveR = max(r, minRadiusPx)

                // Incremental signed angular delta via 2D cross-product (zero wrap-around jump)
                val dThetaRad = (relX * delta.y - relY * delta.x) / (effectiveR * effectiveR)
                val circularDeltaFrac = dThetaRad / sweepRad

                // Smooth linear fallback only if finger sits inside the tiny center deadzone
                val linearStepPx = if (abs(delta.y) >= abs(delta.x)) -delta.y else delta.x
                val linearDeltaFrac = linearStepPx / travelPx

                val circularWeight = ((r - blendLowPx) / blendSpanPx).coerceIn(0f, 1f)
                val deltaFrac = (
                  circularDeltaFrac * circularWeight +
                    linearDeltaFrac * (1f - circularWeight)
                  ).coerceIn(-0.12f, 0.12f)

                if (deltaFrac != 0f) {
                  localFrac = (localFrac + deltaFrac).coerceIn(0f, 1f)
                  dragFraction = localFrac
                  onChangeNow(minValue + localFrac * (maxValue - minValue))
                }
              }
            }
          } finally {
            isDragging = false
          }
        }
      }
      .pointerInput(enabled, onDoubleTapReset) {
        if (!enabled || onDoubleTapReset == null) return@pointerInput
        detectTapGestures(
          onDoubleTap = {
            isDragging = false
            onDoubleTapReset.invoke()
          },
        )
      },
    contentAlignment = Alignment.Center,
  ) {
    Canvas(modifier = Modifier.fillMaxSize()) {
      val radius = knobSize.toPx() / 2f
      val center = Offset(size.width / 2f, size.height / 2f)

      // 1. Segmented radial LED meter ticks around the knob (Image 2)
      val totalTicks = if (bipolarFromCenter) 15 else 28
      val tickInnerR = radius + 6.5.dp.toPx()
      val tickOuterR = radius + 11.dp.toPx()
      val tickStroke = if (knobSize < 64.dp) 2.2.dp.toPx() else 2.6.dp.toPx()

      for (i in 0 until totalTicks) {
        val segFrac = i.toFloat() / (totalTicks - 1).coerceAtLeast(1)
        val angleRad = Math.toRadians((startAngleDeg + segFrac * sweepAngleDeg).toDouble())
        val cosA = cos(angleRad).toFloat()
        val sinA = sin(angleRad).toFloat()
        val p0 = Offset(center.x + cosA * tickInnerR, center.y + sinA * tickInnerR)
        val p1 = Offset(center.x + cosA * tickOuterR, center.y + sinA * tickOuterR)

        val isLit = if (bipolarFromCenter) {
          val minF = minOf(0.5f, fraction)
          val maxF = maxOf(0.5f, fraction)
          val isCenterSeg = i == totalTicks / 2
          isCenterSeg || (segFrac in minF..maxF && abs(fraction - 0.5f) > 0.02f)
        } else {
          fraction > 0.01f && segFrac <= fraction + 0.015f
        }

        if (isLit) {
          // Soft LED bloom halo
          drawLine(
            color = indicatorColor.copy(alpha = 0.32f),
            start = p0,
            end = p1,
            strokeWidth = tickStroke * 2.0f,
            cap = StrokeCap.Butt,
          )
          // Bright electric LED segment
          drawLine(
            color = lerp(arcEndColor, indicatorColor, segFrac),
            start = p0,
            end = p1,
            strokeWidth = tickStroke,
            cap = StrokeCap.Butt,
          )
        } else {
          // Recessed unlit dark notch + subtle bottom edge highlight
          drawLine(
            color = Color(0xFF0E1216),
            start = p0,
            end = p1,
            strokeWidth = tickStroke,
            cap = StrokeCap.Butt,
          )
          drawLine(
            color = Color.White.copy(alpha = 0.08f),
            start = Offset(p0.x, p0.y + 0.7.dp.toPx()),
            end = Offset(p1.x, p1.y + 0.7.dp.toPx()),
            strokeWidth = 0.6.dp.toPx(),
          )
        }
      }

      // Start & end small calibration dots (Image 2)
      listOf(startAngleDeg - 7f to (fraction > 0.01f || bipolarFromCenter), startAngleDeg + sweepAngleDeg + 7f to (fraction > 0.98f)).forEach { (dotDeg, lit) ->
        val dotRad = Math.toRadians(dotDeg.toDouble())
        val dotCenter = Offset(
          center.x + cos(dotRad).toFloat() * (tickInnerR + 2.dp.toPx()),
          center.y + sin(dotRad).toFloat() * (tickInnerR + 2.dp.toPx()),
        )
        drawCircle(
          color = if (lit) indicatorColor else Color(0xFF101419),
          radius = 1.6.dp.toPx(),
          center = dotCenter,
        )
      }

      // 2. Deep sunken circular well & cast shadow (Image 2)
      drawCircle(
        brush = Brush.radialGradient(
          colors = listOf(Color(0xFF06080B), Color(0xFF151A20), Color(0xFF252C34)),
          center = center,
          radius = radius + 5.dp.toPx(),
        ),
        radius = radius + 4.8.dp.toPx(),
        center = center,
      )
      drawCircle(
        color = Color.Black.copy(alpha = 0.65f),
        radius = radius + 2.dp.toPx(),
        center = Offset(center.x + 2.dp.toPx(), center.y + 3.dp.toPx()),
      )

      // 3. Glowing cyan/accent rim halo hugging the knob circumference (Image 2)
      val haloActive = if (bipolarFromCenter) abs(fraction - 0.5f) > 0.02f else fraction > 0.01f
      val rimAlpha = if (haloActive) 0.92f else 0.34f
      drawCircle(
        color = indicatorColor.copy(alpha = if (haloActive) 0.28f else 0.10f),
        radius = radius + 1.4.dp.toPx(),
        center = center,
        style = Stroke(width = 4.2.dp.toPx()),
      )
      drawCircle(
        color = indicatorColor.copy(alpha = rimAlpha),
        radius = radius + 0.5.dp.toPx(),
        center = center,
        style = Stroke(width = 1.5.dp.toPx()),
      )

      // 4. Conical spun-metal brushed aluminum dial face (Image 1 & Image 2)
      drawCircle(
        brush = Brush.sweepGradient(
          colorStops = arrayOf(
            0.00f to Color(0xFF606871),
            0.09f to Color(0xFFC3CBD3),
            0.15f to Color(0xFFFAFDFE),
            0.23f to Color(0xFF9EA7B1),
            0.36f to Color(0xFF4D545D),
            0.50f to Color(0xFF6C747E),
            0.60f to Color(0xFFC0C8D0),
            0.66f to Color(0xFFFAFDFE),
            0.75f to Color(0xFF8F98A2),
            0.88f to Color(0xFF485058),
            1.00f to Color(0xFF606871),
          ),
          center = center,
        ),
        radius = radius,
        center = center,
      )

      // Concentric lathe-turned spun-metal micro-grooves (Image 1)
      var ringR = 3.dp.toPx()
      var ringIdx = 0
      val ringStep = 1.7.dp.toPx()
      while (ringR < radius - 1.5.dp.toPx()) {
        drawCircle(
          color = if (ringIdx % 2 == 0) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.09f),
          radius = ringR,
          center = center,
          style = Stroke(width = 0.65.dp.toPx()),
        )
        ringR += ringStep
        ringIdx++
      }

      // Machined beveled outer aluminum rim
      drawCircle(
        brush = Brush.linearGradient(
          colors = listOf(Color.White.copy(alpha = 0.95f), Color(0xFF39414A)),
          start = Offset(center.x - radius, center.y - radius),
          end = Offset(center.x + radius, center.y + radius),
        ),
        radius = radius - 0.6.dp.toPx(),
        center = center,
        style = Stroke(width = 1.3.dp.toPx()),
      )

      // 5. Recessed CNC-engraved dark pointer slot near the rim (Image 2)
      rotate(degrees = currentAngle, pivot = center) {
        val start = Offset(center.x + radius * 0.44f, center.y)
        val end = Offset(center.x + radius * 0.95f, center.y)
        drawLine(
          color = Color.White.copy(alpha = 0.45f),
          start = Offset(start.x, start.y + 0.9.dp.toPx()),
          end = Offset(end.x, end.y + 0.9.dp.toPx()),
          strokeWidth = 1.2.dp.toPx(),
          cap = StrokeCap.Butt,
        )
        drawLine(
          color = Color(0xFF151A20),
          start = start,
          end = end,
          strokeWidth = 2.6.dp.toPx(),
          cap = StrokeCap.Butt,
        )
      }
    }
  }
}

@Composable
fun SonvaHorizontalBalanceSlider(
  value: Float,
  palette: SonvaAudioPalette,
  contentDescriptionText: String,
  stateText: String,
  onValueChange: (Float) -> Unit,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
  onDoubleTapReset: (() -> Unit)? = null,
) {
  val onChangeNow by rememberUpdatedState(onValueChange)
  val externalFrac = ((value + 1f) / 2f).coerceIn(0f, 1f)
  var isDragging by remember { mutableStateOf(false) }
  var dragFrac by remember { mutableFloatStateOf(externalFrac) }
  val normalized = if (isDragging) dragFrac else externalFrac
  var trackWidthPx by remember { mutableFloatStateOf(1f) }
  var trackLeftPx by remember { mutableFloatStateOf(14f) }

  fun emitBalance(rawFrac: Float) {
    val clamped = rawFrac.coerceIn(0f, 1f)
    val rawBalance = clamped * 2f - 1f
    val snapped = if (abs(rawBalance) < 0.04f) 0f else rawBalance.coerceIn(-1f, 1f)
    onChangeNow(snapped)
  }

  Box(
    modifier = modifier
      .fillMaxWidth()
      .height(44.dp)
      .alpha(if (enabled) 1f else 0.45f)
      .semantics {
        contentDescription = contentDescriptionText
        stateDescription = stateText
        progressBarRangeInfo = ProgressBarRangeInfo(value.coerceIn(-1f, 1f), -1f..1f)
        if (enabled) {
          setProgress { target ->
            val clamped = target.coerceIn(-1f, 1f)
            onChangeNow(if (abs(clamped) < 0.04f) 0f else clamped)
            true
          }
        } else {
          disabled()
        }
      }
      .pointerInput(enabled) {
        if (!enabled) return@pointerInput
        val captureSlop = viewConfiguration.touchSlop * 0.35f
        awaitEachGesture {
          val down = awaitFirstDown(requireUnconsumed = false)
          var activeDrag = false
          var accumDx = 0f
          var accumDy = 0f

          while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull() ?: break
            if (!change.pressed) {
              if (activeDrag) {
                change.consume()
                isDragging = false
              }
              break
            }
            val delta = change.position - change.previousPosition
            accumDx += delta.x
            accumDy += delta.y
            if (!activeDrag && hypot(accumDx, accumDy) > captureSlop && abs(accumDx) >= abs(accumDy) * 0.6f) {
              activeDrag = true
              isDragging = true
            }
            if (activeDrag && trackWidthPx > 1f) {
              change.consume()
              val nextFrac = ((change.position.x - trackLeftPx) / trackWidthPx).coerceIn(0f, 1f)
              dragFrac = nextFrac
              emitBalance(nextFrac)
            }
          }
        }
      }
      .pointerInput(enabled, onDoubleTapReset) {
        if (!enabled) return@pointerInput
        detectTapGestures(
          onDoubleTap = {
            isDragging = false
            onDoubleTapReset?.invoke()
          },
          onTap = { offset ->
            if (trackWidthPx > 1f) {
              val tappedFrac = ((offset.x - trackLeftPx) / trackWidthPx).coerceIn(0f, 1f)
              emitBalance(tappedFrac)
            }
          },
        )
      },
    contentAlignment = Alignment.Center,
  ) {
    Canvas(modifier = Modifier.fillMaxSize()) {
      val sidePad = 14.dp.toPx()
      trackLeftPx = sidePad
      trackWidthPx = (size.width - 2f * sidePad).coerceAtLeast(1f)
      val trackH = 5.5.dp.toPx()
      val centerY = size.height / 2f
      val centerX = sidePad + trackWidthPx * 0.5f
      val thumbX = sidePad + normalized * trackWidthPx

      // Calibration tick marks above & below horizontal slot
      val tickCount = 16
      for (t in 0..tickCount) {
        val tx = sidePad + (t.toFloat() / tickCount) * trackWidthPx
        val isMajor = t == 0 || t == tickCount / 2 || t == tickCount
        val innerY = trackH / 2f + 2.5.dp.toPx()
        val outerY = innerY + if (isMajor) 6.dp.toPx() else 3.5.dp.toPx()
        val darkColor = Color.Black.copy(alpha = if (isMajor) 0.45f else 0.24f)
        val lightColor = Color.White.copy(alpha = if (isMajor) 0.22f else 0.10f)
        val strokeW = if (isMajor) 1.dp.toPx() else 0.7.dp.toPx()
        drawLine(darkColor, Offset(tx, centerY - outerY), Offset(tx, centerY - innerY), strokeW)
        drawLine(lightColor, Offset(tx + 0.7.dp.toPx(), centerY - outerY), Offset(tx + 0.7.dp.toPx(), centerY - innerY), 0.5.dp.toPx())
        drawLine(darkColor, Offset(tx, centerY + innerY), Offset(tx, centerY + outerY), strokeW)
        drawLine(lightColor, Offset(tx + 0.7.dp.toPx(), centerY + innerY), Offset(tx + 0.7.dp.toPx(), centerY + outerY), 0.5.dp.toPx())
      }

      // Recessed horizontal slot
      drawRoundRect(
        brush = Brush.verticalGradient(
          0.0f to Color(0xFF06080B),
          0.5f to Color(0xFF14181D),
          1.0f to Color(0xFF090C10),
          startY = centerY - trackH / 2f,
          endY = centerY + trackH / 2f,
        ),
        topLeft = Offset(sidePad, centerY - trackH / 2f),
        size = Size(trackWidthPx, trackH),
        cornerRadius = CornerRadius(trackH / 2f),
      )

      drawRoundRect(
        brush = Brush.horizontalGradient(
          listOf(Color.Black.copy(alpha = 0.7f), Color.White.copy(alpha = 0.22f)),
        ),
        topLeft = Offset(sidePad, centerY - trackH / 2f),
        size = Size(trackWidthPx, trackH),
        style = Stroke(width = 0.8.dp.toPx()),
        cornerRadius = CornerRadius(trackH / 2f),
      )

      // Glowing bar from center (0) to active thumb
      val spanStart = minOf(centerX, thumbX)
      val spanW = abs(thumbX - centerX)
      if (spanW > 1.5f) {
        drawRoundRect(
          color = palette.accent.copy(alpha = 0.22f),
          topLeft = Offset(spanStart, centerY - trackH * 1.15f),
          size = Size(spanW, trackH * 2.3f),
          cornerRadius = CornerRadius(trackH),
        )
        drawRoundRect(
          brush = Brush.horizontalGradient(
            colors = listOf(palette.accent, palette.accentIce, Color.White),
            startX = centerX,
            endX = thumbX,
          ),
          topLeft = Offset(spanStart, centerY - trackH * 0.38f),
          size = Size(spanW, trackH * 0.76f),
          cornerRadius = CornerRadius(trackH * 0.4f),
        )
      }

      // 3D Machined horizontal saddle cap
      val capW = 24.dp.toPx()
      val capH = 22.dp.toPx()
      val capLeft = thumbX - capW / 2f
      val capTop = centerY - capH / 2f
      val capCorner = CornerRadius(2.5.dp.toPx())

      drawRoundRect(
        color = Color.Black.copy(alpha = 0.36f),
        topLeft = Offset(capLeft + 2.5.dp.toPx(), capTop + 3.5.dp.toPx()),
        size = Size(capW, capH),
        cornerRadius = CornerRadius(3.dp.toPx()),
      )
      drawRoundRect(
        brush = Brush.horizontalGradient(
          0.00f to Color(0xFFFAFDFE),
          0.16f to Color(0xFFD0D9E2),
          0.26f to Color(0xFF5D6670),
          0.36f to Color(0xFFA7B1BC),
          0.50f to Color(0xFF1F252C),
          0.64f to Color(0xFFA7B1BC),
          0.74f to Color(0xFF5D6670),
          0.86f to Color(0xFFE7EEF4),
          1.00f to Color(0xFF424952),
          startX = capLeft,
          endX = capLeft + capW,
        ),
        topLeft = Offset(capLeft, capTop),
        size = Size(capW, capH),
        cornerRadius = capCorner,
      )
      drawRoundRect(
        brush = Brush.linearGradient(
          colors = listOf(Color.White.copy(alpha = 0.9f), Color(0xFF282F36)),
          start = Offset(capLeft, capTop),
          end = Offset(capLeft + capW, capTop + capH),
        ),
        topLeft = Offset(capLeft, capTop),
        size = Size(capW, capH),
        style = Stroke(width = 0.9.dp.toPx()),
        cornerRadius = capCorner,
      )
      // Vertical center calibration line
      drawLine(
        color = if (abs(normalized - 0.5f) < 0.02f) palette.accentIce else Color(0xFF14181E),
        start = Offset(thumbX, capTop + 1.dp.toPx()),
        end = Offset(thumbX, capTop + capH - 1.dp.toPx()),
        strokeWidth = 1.8.dp.toPx(),
      )
    }
  }
}

@Composable
fun SonvaSlideDrawerOverlay(
  isOpen: Boolean,
  selectedItem: SonvaDrawerItem,
  palette: SonvaAudioPalette,
  onDismiss: () -> Unit,
  onItemSelected: (SonvaDrawerItem) -> Unit,
  modifier: Modifier = Modifier,
) {
  val strings = LocalSonvaAudioStrings.current
  val drawerShape = RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp)

  Box(modifier = modifier.fillMaxSize()) {
    if (isOpen) {
      Box(
        modifier = Modifier
          .fillMaxSize()
          .background(Color.Black.copy(alpha = 0.56f))
          .clickable(onClick = onDismiss)
          .testTag("sonva_drawer_backdrop"),
      )
    }

    AnimatedVisibility(
      visible = isOpen,
      enter = slideInHorizontally(
        initialOffsetX = { fullWidth -> fullWidth },
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
      ),
      exit = slideOutHorizontally(
        targetOffsetX = { fullWidth -> fullWidth },
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
      ),
      modifier = Modifier
        .align(Alignment.CenterEnd)
        .fillMaxHeight()
        .fillMaxWidth(0.78f),
    ) {
      Column(
        modifier = Modifier
          .fillMaxSize()
          .shadow(20.dp, drawerShape)
          .clip(drawerShape)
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
            shape = drawerShape,
          )
          .navigationBarsPadding()
          .testTag("sonva_drawer_panel"),
      ) {
        Box(
          modifier = Modifier
            .fillMaxWidth()
            .then(
              if (!palette.isLight) {
                Modifier.background(palette.brushedMetalHorizontal)
              } else {
                Modifier
              },
            )
            .statusBarsPadding(),
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(top = 26.dp, bottom = 26.dp, start = 16.dp, end = 16.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            SonvaLogoBadge(palette = palette, size = 46.dp, lightEmboss = palette.isLight)
            Spacer(modifier = Modifier.width(12.dp))
            Image(
              painter = painterResource(if (palette.isLight) R.drawable.sonva_b else R.drawable.sonva_w),
              contentDescription = strings.appBrandTitle,
              contentScale = ContentScale.Fit,
              alignment = Alignment.CenterStart,
              modifier = Modifier
                .height(24.dp)
                .testTag("sonva_drawer_wordmark"),
            )
          }
        }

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
            .background(Color.White.copy(alpha = 0.45f)),
        )

        SonvaDrawerItem.entries.forEach { item ->
          val isSelected = item == selectedItem
          val icon: ImageVector = when (item) {
            SonvaDrawerItem.PROFILES -> Icons.Outlined.AccountCircle
            SonvaDrawerItem.PEGEL_AUDIO_SETTINGS -> Icons.Outlined.Tune
            SonvaDrawerItem.BACKUP_RESTORE -> Icons.Outlined.Storage
            SonvaDrawerItem.HELP_ABOUT -> Icons.Outlined.Info
          }
          val label = strings.drawerLabel(item)

          Row(
            modifier = Modifier
              .fillMaxWidth()
              .heightIn(min = 62.dp)
              .background(
                if (isSelected) {
                  Brush.horizontalGradient(
                    listOf(
                      palette.accentIce.copy(alpha = 0.28f),
                      Color.White.copy(alpha = 0.42f),
                      palette.accentIce.copy(alpha = 0.22f),
                    ),
                  )
                } else {
                  Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent))
                },
              )
              .then(
                if (isSelected) {
                  Modifier.border(
                    BorderStroke(1.dp, Color.White.copy(alpha = 0.68f)),
                  )
                } else {
                  Modifier
                },
              )
              .clickable { onItemSelected(item) }
              .padding(horizontal = 20.dp)
              .testTag("sonva_drawer_${item.tagSuffix}"),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Box(
              modifier = Modifier
                .size(34.dp)
                .shadow(2.dp, CircleShape)
                .clip(CircleShape)
                .background(
                  Brush.radialGradient(
                    listOf(Color(0xFFF6F9FC), Color(0xFFB7C2CD), Color(0xFF7D8894)),
                  ),
                )
                .border(0.8.dp, Color.White.copy(alpha = 0.85f), CircleShape),
              contentAlignment = Alignment.Center,
            ) {
              Icon(
                imageVector = icon,
                contentDescription = label,
                tint = Color(0xFF2B343E),
                modifier = Modifier.size(19.dp),
              )
            }
            Spacer(modifier = Modifier.width(16.dp))
            Text(
              text = label,
              color = palette.drawerText,
              fontSize = 16.sp,
              fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }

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
      }
    }
  }
}
