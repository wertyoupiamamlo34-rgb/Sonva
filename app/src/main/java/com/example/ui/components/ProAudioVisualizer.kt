package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AlignVerticalCenter
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.BlurCircular
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.model.VisualizerFrame
import com.example.data.model.VisualizerStyle
import com.example.ui.i18n.LocalSonvaStrings
import com.example.ui.theme.ThermalHigh
import com.example.ui.theme.ThermalLow
import com.example.ui.theme.ThermalMid
import com.example.ui.theme.ThermalPeak
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

private val VizNeonCyan = Color(0xFF00D8FF)
private val VizNeonPurple = Color(0xFF9D00FF)
private val VizNeonPink = Color(0xFFFF2E93)
private val VizNeonAmber = Color(0xFFFF9800)

private const val VIZ_BAND_COUNT = 32
private const val VIZ_WAVE_COUNT = 64

private val CachedSpectrumColors = Array(VIZ_BAND_COUNT) { i ->
  val frac = i.toFloat() / (VIZ_BAND_COUNT - 1).coerceAtLeast(1).toFloat()
  computeStudioSpectrumColor(frac)
}

private class WavePathCache {
  val envTop = Path()
  val envBot = Path()
  val envFill = Path()
  val wave = Path()
}

private data class VisualizerStyleOption(
  val style: VisualizerStyle,
  val icon: ImageVector,
  val label: String,
)

@Composable
fun ProAudioVisualizer(
  frame: VisualizerFrame,
  style: VisualizerStyle,
  enabled: Boolean,
  isPlaying: Boolean,
  micGranted: Boolean,
  visualizerNeedsMic: Boolean,
  onSelectStyle: (VisualizerStyle) -> Unit,
  onRequestMicPermission: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val strings = LocalSonvaStrings.current
  val latestFrame by rememberUpdatedState(frame)
  val latestPlaying by rememberUpdatedState(isPlaying)
  val hasSignalAccess = micGranted || !visualizerNeedsMic

  val bandCount = VIZ_BAND_COUNT
  val waveCount = VIZ_WAVE_COUNT
  val animBins = remember { FloatArray(bandCount) }
  val animPeaks = remember { FloatArray(bandCount) }
  val animWave = remember { FloatArray(waveCount) }
  val wavePathCache = remember { WavePathCache() }
  val animState = remember {
    object {
      var beatPulse: Float = 0f
      var peakLevel: Float = 0f
      var bass: Float = 0f
      var mid: Float = 0f
      var high: Float = 0f
      var phase: Float = 0f
    }
  }
  var renderTick by remember { mutableIntStateOf(0) }
  val lifecycleOwner = LocalLifecycleOwner.current
  var isStarted by remember(lifecycleOwner) {
    mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
  }
  DisposableEffect(lifecycleOwner) {
    val observer = LifecycleEventObserver { _, event ->
      when (event) {
        Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME -> isStarted = true
        Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> isStarted = false
        else -> Unit
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }

  LaunchedEffect(enabled, isPlaying, hasSignalAccess, isStarted) {
    if (!isStarted) return@LaunchedEffect
    if (!enabled || !hasSignalAccess) {
      animBins.fill(0f)
      animPeaks.fill(0f)
      animWave.fill(0f)
      animState.beatPulse = 0f
      animState.peakLevel = 0f
      animState.bass = 0f
      animState.mid = 0f
      animState.high = 0f
      renderTick++
      return@LaunchedEffect
    }

    val wakeSignal = Channel<Unit>(Channel.CONFLATED)
    launch {
      snapshotFlow { Pair(latestFrame, latestPlaying) }
        .collect { wakeSignal.trySend(Unit) }
    }
    while (isActive) {
      var lastNanos = 0L
      while (isActive) {
        var settled = false
        withFrameNanos { now ->
          val dtSec = if (lastNanos == 0L) 0.016f else ((now - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
          lastNanos = now

          val target = latestFrame
          val activeSignal = latestPlaying
          val binSmooth = (dtSec * 22f).coerceIn(0.12f, 0.78f)
          val releaseSmooth = (dtSec * 11f).coerceIn(0.06f, 0.45f)
          val waveSmooth = (dtSec * 26f).coerceIn(0.18f, 0.85f)

          var maxEnergy = 0f
          var maxDelta = 0f
          for (i in 0 until bandCount) {
            val tgtBin = if (activeSignal) target.bins.getOrElse(i) { 0f }.coerceIn(0f, 1f) else 0f
            val curBin = animBins[i]
            val k = if (tgtBin >= curBin) binSmooth else releaseSmooth
            val nextBin = (curBin + (tgtBin - curBin) * k).coerceIn(0f, 1f)
            animBins[i] = nextBin
            maxDelta = max(maxDelta, abs(tgtBin - nextBin))
            if (nextBin > maxEnergy) maxEnergy = nextBin

            val tgtPeak = if (activeSignal) target.peaks.getOrElse(i) { 0f }.coerceIn(0f, 1f) else 0f
            val curPeak = animPeaks[i]
            val nextPeak = if (tgtPeak >= curPeak) {
              tgtPeak
            } else {
              max(nextBin, (curPeak - dtSec * 0.55f).coerceAtLeast(0f))
            }
            animPeaks[i] = nextPeak
            maxDelta = max(maxDelta, abs(max(tgtPeak, nextBin) - nextPeak))
            if (nextPeak > maxEnergy) maxEnergy = nextPeak
          }

          for (i in 0 until waveCount) {
            val tgtW = if (activeSignal) target.waveform.getOrElse(i) { 0f }.coerceIn(-1f, 1f) else 0f
            val nextW = animWave[i] + (tgtW - animWave[i]) * waveSmooth
            animWave[i] = nextW
            maxDelta = max(maxDelta, abs(tgtW - nextW))
            val absW = abs(nextW)
            if (absW > maxEnergy) maxEnergy = absW
          }

          val tgtBeat = if (activeSignal) target.beatPulse.coerceIn(0f, 1f) else 0f
          val beatK = if (tgtBeat >= animState.beatPulse) 0.72f else (dtSec * 10f).coerceIn(0.08f, 0.35f)
          animState.beatPulse = (animState.beatPulse + (tgtBeat - animState.beatPulse) * beatK).coerceIn(0f, 1f)
          maxDelta = max(maxDelta, abs(tgtBeat - animState.beatPulse))

          val tgtPeakMeter = if (activeSignal) target.peakLevel.coerceIn(0f, 1f) else 0f
          val pkK = if (tgtPeakMeter >= animState.peakLevel) 0.75f else (dtSec * 9f).coerceIn(0.06f, 0.30f)
          animState.peakLevel = (animState.peakLevel + (tgtPeakMeter - animState.peakLevel) * pkK).coerceIn(0f, 1f)
          maxDelta = max(maxDelta, abs(tgtPeakMeter - animState.peakLevel))

          val tgtBass = if (activeSignal) target.bassEnergy.coerceIn(0f, 1f) else 0f
          val tgtMid = if (activeSignal) target.midEnergy.coerceIn(0f, 1f) else 0f
          val tgtHigh = if (activeSignal) target.highEnergy.coerceIn(0f, 1f) else 0f
          animState.bass += (tgtBass - animState.bass) * binSmooth
          animState.mid += (tgtMid - animState.mid) * binSmooth
          animState.high += (tgtHigh - animState.high) * binSmooth
          animState.phase += dtSec * (1.8f + animState.beatPulse * 2.6f)
          if (animState.phase > (PI * 2f).toFloat()) animState.phase -= (PI * 2f).toFloat()

          if (!activeSignal && maxEnergy < 0.002f && animState.beatPulse < 0.002f && animState.peakLevel < 0.002f) {
            animBins.fill(0f)
            animPeaks.fill(0f)
            animWave.fill(0f)
            animState.beatPulse = 0f
            animState.peakLevel = 0f
            animState.bass = 0f
            animState.mid = 0f
            animState.high = 0f
            settled = true
          } else {
            settled = maxDelta < 0.003f
          }

          renderTick++
        }
        if (settled) break
      }
      if (!isActive) break
      wakeSignal.receive()
    }
  }

  val styleOptions = remember(strings) {
    listOf(
      VisualizerStyleOption(VisualizerStyle.LED_MATRIX, Icons.Rounded.GridView, strings.vizStyleMatrix),
      VisualizerStyleOption(VisualizerStyle.SPECTRUM_BARS, Icons.Rounded.BarChart, strings.vizStyleBars),
      VisualizerStyleOption(VisualizerStyle.AUDIO_WAVE, Icons.Rounded.Waves, strings.vizStyleWave),
      VisualizerStyleOption(VisualizerStyle.RADIAL_PULSE, Icons.Rounded.BlurCircular, strings.vizStyleRadial),
      VisualizerStyleOption(VisualizerStyle.MIRROR_SYMMETRY, Icons.Rounded.AlignVerticalCenter, strings.vizStyleMirror),
    )
  }

  val borderColor = if (enabled) {
    val pulseGlow = (animState.beatPulse * 0.45f).coerceIn(0f, 0.45f)
    lerp(VizNeonCyan.copy(alpha = 0.32f), VizNeonCyan.copy(alpha = 0.85f), pulseGlow)
  } else {
    Color.White.copy(alpha = 0.12f)
  }

  Surface(
    shape = RoundedCornerShape(20.dp),
    color = Color(0xFF060911),
    border = BorderStroke(1.dp, borderColor),
    modifier = modifier
      .fillMaxWidth()
      .testTag("eq_visualizer_card"),
  ) {
    Column(modifier = Modifier.padding(10.dp)) {
      // Top control strip: live beat status + peak/headroom meter + switchable visualizer styles
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        val beatActive = enabled && hasSignalAccess && isPlaying
        val dotColor = when {
          !enabled -> Color.White.copy(alpha = 0.25f)
          beatActive -> lerp(VizNeonCyan, VizNeonPink, animState.beatPulse)
          else -> VizNeonCyan.copy(alpha = 0.55f)
        }
        Row(
          verticalAlignment = Alignment.CenterVertically,
          modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White.copy(alpha = if (enabled) 0.06f else 0.03f))
            .border(1.dp, dotColor.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
            .padding(horizontal = 8.dp, vertical = 5.dp),
        ) {
          Box(
            modifier = Modifier
              .size(if (beatActive) (7f + animState.beatPulse * 3f).dp else 7.dp)
              .clip(CircleShape)
              .background(dotColor),
          )
          Spacer(Modifier.width(5.dp))
          Text(
            text = if (enabled) strings.vizBeatReactive else strings.vizStandbyOff,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = if (enabled) Color.White.copy(alpha = 0.88f) else Color.White.copy(alpha = 0.42f),
            maxLines = 1,
          )
          if (enabled) {
            Spacer(Modifier.width(6.dp))
            // Compact 6-LED peak/headroom meter
            Canvas(
              modifier = Modifier
                .width(34.dp)
                .height(8.dp),
            ) {
              @Suppress("UNUSED_EXPRESSION")
              renderTick
              val segs = 6
              val gap = 1.5.dp.toPx()
              val segW = (size.width - (segs - 1) * gap) / segs
              val activeSegs = (animState.peakLevel.coerceIn(0f, 1f) * segs).roundToInt()
              for (s in 0 until segs) {
                val segColor = when {
                  s >= 5 -> ThermalPeak
                  s >= 4 -> ThermalHigh
                  s >= 2 -> VizNeonCyan
                  else -> ThermalLow
                }
                val lit = isPlaying && s < activeSegs
                drawRoundRect(
                  color = if (lit) segColor else Color.White.copy(alpha = 0.14f),
                  topLeft = Offset(s * (segW + gap), 0f),
                  size = Size(segW, size.height),
                  cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx()),
                )
              }
            }
          }
        }

        // Scrollable style selector chips
        Row(
          modifier = Modifier
            .weight(1f)
            .horizontalScroll(rememberScrollState())
            .alpha(if (enabled) 1f else 0.45f),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          styleOptions.forEach { option ->
            val selected = style == option.style
            val chipShape = RoundedCornerShape(10.dp)
            Row(
              verticalAlignment = Alignment.CenterVertically,
              modifier = Modifier
                .clip(chipShape)
                .then(
                  if (selected && enabled) {
                    Modifier
                      .background(Brush.horizontalGradient(listOf(VizNeonPurple.copy(alpha = 0.42f), VizNeonCyan.copy(alpha = 0.32f))))
                      .border(1.dp, VizNeonCyan.copy(alpha = 0.75f), chipShape)
                  } else {
                    Modifier
                      .background(Color.White.copy(alpha = 0.05f))
                      .border(1.dp, Color.White.copy(alpha = if (selected) 0.25f else 0.10f), chipShape)
                  }
                )
                .clickable(enabled = enabled) { onSelectStyle(option.style) }
                .padding(horizontal = 9.dp, vertical = 6.dp)
                .testTag("eq_viz_style_${option.style.wireName}"),
            ) {
              Icon(
                imageVector = option.icon,
                contentDescription = option.label,
                tint = if (selected && enabled) VizNeonCyan else Color.White.copy(alpha = 0.65f),
                modifier = Modifier.size(14.dp),
              )
              Spacer(Modifier.width(4.dp))
              Text(
                text = option.label,
                fontSize = 10.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected && enabled) Color.White else Color.White.copy(alpha = 0.72f),
                maxLines = 1,
              )
            }
          }
        }
      }

      Spacer(Modifier.height(10.dp))

      // Stage Canvas with smooth crossfade across visualizer styles
      Box(
        modifier = Modifier
          .fillMaxWidth()
          .height(128.dp)
          .clip(RoundedCornerShape(14.dp))
          .background(Color(0xFF04060C)),
        contentAlignment = Alignment.Center,
      ) {
        Crossfade(
          targetState = style,
          animationSpec = tween(durationMillis = 220),
          label = "viz_style_crossfade",
          modifier = Modifier.fillMaxSize(),
        ) { targetStyle ->
          Canvas(modifier = Modifier.fillMaxSize()) {
            // Consume renderTick inside Canvas draw scope for zero-recomposition 60fps updates
            @Suppress("UNUSED_EXPRESSION")
            renderTick

            // Beat-reactive ambient stage glow
            if (enabled && (animState.beatPulse > 0.02f || animState.bass > 0.02f)) {
              val glowAlpha = (0.04f + animState.beatPulse * 0.20f + animState.bass * 0.08f).coerceIn(0f, 0.30f)
              drawRect(
                brush = Brush.radialGradient(
                  colors = listOf(
                    lerp(VizNeonCyan, VizNeonPurple, animState.beatPulse).copy(alpha = glowAlpha),
                    Color.Transparent,
                  ),
                  center = Offset(size.width / 2f, size.height * 0.55f),
                  radius = size.maxDimension * (0.55f + animState.beatPulse * 0.22f),
                ),
              )
            }

            when (targetStyle) {
              VisualizerStyle.LED_MATRIX -> drawLedMatrixStyle(
                bins = animBins,
                peaks = animPeaks,
                beatPulse = animState.beatPulse,
                enabled = enabled,
              )
              VisualizerStyle.SPECTRUM_BARS -> drawSpectrumBarsStyle(
                bins = animBins,
                peaks = animPeaks,
                beatPulse = animState.beatPulse,
                enabled = enabled,
              )
              VisualizerStyle.AUDIO_WAVE -> drawAudioWaveStyle(
                bins = animBins,
                waveform = animWave,
                beatPulse = animState.beatPulse,
                bass = animState.bass,
                mid = animState.mid,
                phase = animState.phase,
                enabled = enabled,
                paths = wavePathCache,
              )
              VisualizerStyle.RADIAL_PULSE -> drawRadialPulseStyle(
                bins = animBins,
                peaks = animPeaks,
                beatPulse = animState.beatPulse,
                bass = animState.bass,
                mid = animState.mid,
                phase = animState.phase,
                enabled = enabled,
              )
              VisualizerStyle.MIRROR_SYMMETRY -> drawMirrorSymmetryStyle(
                bins = animBins,
                peaks = animPeaks,
                beatPulse = animState.beatPulse,
                enabled = enabled,
              )
            }
          }
        }

        if (!enabled) {
          Surface(
            shape = RoundedCornerShape(12.dp),
            color = Color(0xFF0C111E).copy(alpha = 0.88f),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Icon(
                imageVector = Icons.Rounded.PowerSettingsNew,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.55f),
                modifier = Modifier.size(15.dp),
              )
              Text(
                text = strings.vizStandbyOff,
                style = MaterialTheme.typography.labelMedium,
                color = Color.White.copy(alpha = 0.65f),
                fontWeight = FontWeight.SemiBold,
              )
            }
          }
        }
      }

      AnimatedVisibility(visible = enabled && visualizerNeedsMic && !micGranted) {
        Column {
          Spacer(Modifier.height(8.dp))
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Text(
              text = strings.visualizerMicNotice,
              style = MaterialTheme.typography.bodySmall,
              color = Color.White.copy(alpha = 0.72f),
              modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Button(
              onClick = onRequestMicPermission,
              colors = ButtonDefaults.buttonColors(containerColor = VizNeonCyan, contentColor = Color.Black),
              modifier = Modifier.height(38.dp).testTag("eq_grant_mic_button"),
            ) {
              Text(strings.grantPermission, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            }
          }
        }
      }
    }
  }
}

private fun DrawScope.drawLedMatrixStyle(
  bins: FloatArray,
  peaks: FloatArray,
  beatPulse: Float,
  enabled: Boolean,
) {
  val cols = bins.size
  val rows = 12
  val padX = 6.dp.toPx()
  val padY = 6.dp.toPx()
  val usableW = (size.width - padX * 2f).coerceAtLeast(1f)
  val usableH = (size.height - padY * 2f).coerceAtLeast(1f)
  val colGap = 3.2.dp.toPx()
  val rowGap = 2.6.dp.toPx()
  val colW = (usableW - (cols - 1) * colGap) / cols
  val rowH = (usableH - (rows - 1) * rowGap) / rows
  val corner = CornerRadius(2.5.dp.toPx(), 2.5.dp.toPx())
  val segSize = Size(colW, rowH)

  for (c in 0 until cols) {
    val level = if (enabled) bins[c].coerceIn(0f, 1f) else 0f
    val peak = if (enabled) peaks[c].coerceIn(0f, 1f) else 0f
    val litRows = (level * rows).roundToInt()
    val peakRow = (peak * rows).roundToInt().coerceIn(0, rows - 1)
    val x = padX + c * (colW + colGap)

    for (r in 0 until rows) {
      val segColor = when {
        r >= 10 -> ThermalPeak
        r >= 7 -> ThermalHigh
        r >= 4 -> ThermalMid
        else -> ThermalLow
      }
      val isLit = enabled && (r < litRows || (r == peakRow && peak > 0.04f))
      val y = size.height - padY - ((r + 1) * rowH + r * rowGap)

      if (isLit) {
        val isPeakCap = r == peakRow && r >= litRows
        val alphaBoost = if (isPeakCap) 1f else (0.85f + beatPulse * 0.15f).coerceAtMost(1f)
        drawRoundRect(
          color = segColor.copy(alpha = alphaBoost),
          topLeft = Offset(x, y),
          size = segSize,
          cornerRadius = corner,
        )
      } else {
        val bassIdleGlow = if (enabled && r <= 1) beatPulse * 0.08f else 0f
        drawRoundRect(
          color = Color.White.copy(alpha = (if (enabled) 0.08f else 0.04f) + bassIdleGlow),
          topLeft = Offset(x, y),
          size = segSize,
          cornerRadius = corner,
        )
      }
    }
  }
}

private fun DrawScope.drawSpectrumBarsStyle(
  bins: FloatArray,
  peaks: FloatArray,
  beatPulse: Float,
  enabled: Boolean,
) {
  val cols = bins.size
  val padX = 8.dp.toPx()
  val topPad = 8.dp.toPx()
  val baselineY = size.height * 0.78f
  val maxBarH = (baselineY - topPad).coerceAtLeast(1f)
  val reflectionMaxH = (size.height - baselineY - 6.dp.toPx()).coerceAtLeast(1f)
  val gap = 3.5.dp.toPx()
  val usableW = (size.width - padX * 2f).coerceAtLeast(1f)
  val barW = ((usableW - (cols - 1) * gap) / cols).coerceAtLeast(2f)
  val barCorner = CornerRadius(barW / 2f, barW / 2f)

  drawLine(
    color = if (enabled) VizNeonCyan.copy(alpha = 0.22f + beatPulse * 0.35f) else Color.White.copy(alpha = 0.08f),
    start = Offset(padX, baselineY),
    end = Offset(size.width - padX, baselineY),
    strokeWidth = 1.dp.toPx(),
  )

  for (c in 0 until cols) {
    val baseColor = CachedSpectrumColors[c.coerceIn(0, CachedSpectrumColors.lastIndex)]
    val level = if (enabled) bins[c].coerceIn(0f, 1f) else 0f
    val peak = if (enabled) peaks[c].coerceIn(0f, 1f) else 0f

    val x = padX + c * (barW + gap)
    val barH = max(3.dp.toPx(), level * maxBarH)
    val barTop = baselineY - barH

    if (enabled && level > 0.02f) {
      drawRoundRect(
        brush = Brush.verticalGradient(
          colors = listOf(lerp(baseColor, Color.White, 0.25f + beatPulse * 0.18f), baseColor.copy(alpha = 0.72f)),
          startY = barTop,
          endY = baselineY,
        ),
        topLeft = Offset(x, barTop),
        size = Size(barW, barH),
        cornerRadius = barCorner,
      )

      val refH = (barH * 0.34f).coerceAtMost(reflectionMaxH)
      drawRoundRect(
        brush = Brush.verticalGradient(
          colors = listOf(baseColor.copy(alpha = 0.28f), Color.Transparent),
          startY = baselineY + 1.5.dp.toPx(),
          endY = baselineY + 1.5.dp.toPx() + refH,
        ),
        topLeft = Offset(x, baselineY + 1.5.dp.toPx()),
        size = Size(barW, refH),
        cornerRadius = barCorner,
      )
    } else {
      drawRoundRect(
        color = Color.White.copy(alpha = if (enabled) 0.09f else 0.04f),
        topLeft = Offset(x, baselineY - 3.dp.toPx()),
        size = Size(barW, 3.dp.toPx()),
        cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx()),
      )
    }

    if (enabled && peak > 0.03f) {
      val peakY = (baselineY - peak * maxBarH - 3.dp.toPx()).coerceIn(topPad, baselineY - 4.dp.toPx())
      drawRoundRect(
        color = Color.White.copy(alpha = 0.92f),
        topLeft = Offset(x, peakY),
        size = Size(barW, 2.5.dp.toPx()),
        cornerRadius = CornerRadius(1.25.dp.toPx(), 1.25.dp.toPx()),
      )
    }
  }
}

private fun DrawScope.drawAudioWaveStyle(
  bins: FloatArray,
  waveform: FloatArray,
  beatPulse: Float,
  bass: Float,
  mid: Float,
  phase: Float,
  enabled: Boolean,
  paths: WavePathCache,
) {
  val padX = 8.dp.toPx()
  val usableW = (size.width - padX * 2f).coerceAtLeast(1f)
  val midY = size.height / 2f
  val maxAmp = (size.height * 0.42f).coerceAtLeast(4f)

  drawLine(
    color = Color.White.copy(alpha = if (enabled) 0.14f + beatPulse * 0.22f else 0.06f),
    start = Offset(padX, midY),
    end = Offset(size.width - padX, midY),
    strokeWidth = 1.dp.toPx(),
  )

  if (!enabled) return

  val envTopPath = paths.envTop.apply { reset() }
  val envBotPath = paths.envBot.apply { reset() }
  val envFillPath = paths.envFill.apply { reset() }
  val cols = bins.size
  for (i in 0 until cols) {
    val t = i.toFloat() / (cols - 1).coerceAtLeast(1).toFloat()
    val x = padX + t * usableW
    val envAmp = (bins[i] * maxAmp * (0.72f + beatPulse * 0.28f)).coerceAtMost(maxAmp)
    if (i == 0) {
      envTopPath.moveTo(x, midY - envAmp)
      envBotPath.moveTo(x, midY + envAmp)
      envFillPath.moveTo(x, midY - envAmp)
    } else {
      val prevT = (i - 1).toFloat() / (cols - 1).coerceAtLeast(1).toFloat()
      val prevX = padX + prevT * usableW
      val prevAmp = (bins[i - 1] * maxAmp * (0.72f + beatPulse * 0.28f)).coerceAtMost(maxAmp)
      val cx = (prevX + x) / 2f
      envTopPath.cubicTo(cx, midY - prevAmp, cx, midY - envAmp, x, midY - envAmp)
      envBotPath.cubicTo(cx, midY + prevAmp, cx, midY + envAmp, x, midY + envAmp)
      envFillPath.cubicTo(cx, midY - prevAmp, cx, midY - envAmp, x, midY - envAmp)
    }
  }
  for (i in cols - 1 downTo 0) {
    val t = i.toFloat() / (cols - 1).coerceAtLeast(1).toFloat()
    val x = padX + t * usableW
    val envAmp = (bins[i] * maxAmp * (0.72f + beatPulse * 0.28f)).coerceAtMost(maxAmp)
    if (i == cols - 1) {
      envFillPath.lineTo(x, midY + envAmp)
    } else {
      val nextT = (i + 1).toFloat() / (cols - 1).coerceAtLeast(1).toFloat()
      val nextX = padX + nextT * usableW
      val nextAmp = (bins[i + 1] * maxAmp * (0.72f + beatPulse * 0.28f)).coerceAtMost(maxAmp)
      val cx = (nextX + x) / 2f
      envFillPath.cubicTo(cx, midY + nextAmp, cx, midY + envAmp, x, midY + envAmp)
    }
  }
  envFillPath.close()

  drawPath(
    path = envFillPath,
    brush = Brush.horizontalGradient(
      colors = listOf(
        VizNeonPink.copy(alpha = 0.14f + beatPulse * 0.14f),
        VizNeonPurple.copy(alpha = 0.16f + beatPulse * 0.16f),
        VizNeonCyan.copy(alpha = 0.16f + beatPulse * 0.16f),
      ),
    ),
  )
  drawPath(
    path = envTopPath,
    brush = Brush.horizontalGradient(listOf(VizNeonPink.copy(alpha = 0.55f), VizNeonCyan.copy(alpha = 0.55f))),
    style = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round),
  )
  drawPath(
    path = envBotPath,
    brush = Brush.horizontalGradient(listOf(VizNeonPink.copy(alpha = 0.45f), VizNeonCyan.copy(alpha = 0.45f))),
    style = Stroke(width = 1.2.dp.toPx(), cap = StrokeCap.Round),
  )

  val wavePath = paths.wave.apply { reset() }
  val wCount = waveform.size
  var maxWaveSample = 0f
  for (s in waveform) {
    val absS = abs(s)
    if (absS > maxWaveSample) maxWaveSample = absS
  }
  val hasLivePcm = maxWaveSample > 0.015f

  for (i in 0 until wCount) {
    val t = i.toFloat() / (wCount - 1).coerceAtLeast(1).toFloat()
    val x = padX + t * usableW
    val pcm = if (hasLivePcm) {
      waveform[i]
    } else {
      val binIdx = (t * (cols - 1)).roundToInt().coerceIn(0, cols - 1)
      val env = bins[binIdx]
      (sin(t * PI * 6.0 + phase) * 0.65 + cos(t * PI * 13.0 - phase * 1.4) * 0.35).toFloat() *
        (env * 0.7f + bass * 0.2f + mid * 0.1f)
    }
    val window = sin(t * PI).toFloat().coerceIn(0.15f, 1f)
    val y = midY + (pcm * maxAmp * (0.85f + beatPulse * 0.25f) * window).coerceIn(-maxAmp, maxAmp)
    if (i == 0) {
      wavePath.moveTo(x, y)
    } else {
      val prevT = (i - 1).toFloat() / (wCount - 1).coerceAtLeast(1).toFloat()
      val prevX = padX + prevT * usableW
      val prevPcm = if (hasLivePcm) waveform[i - 1] else 0f
      val prevWin = sin(prevT * PI).toFloat().coerceIn(0.15f, 1f)
      val prevY = if (hasLivePcm) {
        midY + (prevPcm * maxAmp * (0.85f + beatPulse * 0.25f) * prevWin).coerceIn(-maxAmp, maxAmp)
      } else {
        y
      }
      wavePath.quadraticTo(prevX, prevY, (prevX + x) / 2f, (prevY + y) / 2f)
    }
  }

  drawPath(
    path = wavePath,
    brush = Brush.horizontalGradient(listOf(VizNeonCyan, VizNeonPurple, VizNeonPink)),
    alpha = 0.32f + beatPulse * 0.25f,
    style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
  )
  drawPath(
    path = wavePath,
    brush = Brush.horizontalGradient(listOf(Color.White, VizNeonCyan, Color.White)),
    style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
  )
}

private fun DrawScope.drawRadialPulseStyle(
  bins: FloatArray,
  peaks: FloatArray,
  beatPulse: Float,
  bass: Float,
  mid: Float,
  phase: Float,
  enabled: Boolean,
) {
  val cx = size.width / 2f
  val cy = size.height / 2f
  val center = Offset(cx, cy)
  val maxR = (size.minDimension * 0.46f).coerceAtLeast(12f)
  val baseRingR = maxR * (0.42f + (if (enabled) beatPulse * 0.14f + bass * 0.08f else 0f))
  val maxRayLen = (maxR - baseRingR).coerceAtLeast(6f)

  // Outer rhythmic shockwave ring on beats
  if (enabled && beatPulse > 0.08f) {
    val shockR = baseRingR + maxRayLen * (0.45f + beatPulse * 0.65f)
    drawCircle(
      color = lerp(VizNeonCyan, VizNeonPink, beatPulse).copy(alpha = beatPulse * 0.28f),
      radius = shockR.coerceAtMost(size.minDimension * 0.49f),
      center = center,
      style = Stroke(width = 2.dp.toPx()),
    )
  }

  // Central beat-reactive orb
  val orbColor = if (enabled) lerp(VizNeonCyan, VizNeonPink, beatPulse * 0.7f) else Color.White.copy(alpha = 0.15f)
  drawCircle(
    brush = Brush.radialGradient(
      colors = listOf(
        orbColor.copy(alpha = if (enabled) 0.45f + beatPulse * 0.35f else 0.08f),
        VizNeonPurple.copy(alpha = if (enabled) 0.18f + mid * 0.16f else 0.03f),
        Color.Transparent,
      ),
      center = center,
      radius = baseRingR * 1.15f,
    ),
    radius = baseRingR * 1.15f,
    center = center,
  )

  drawCircle(
    color = orbColor.copy(alpha = if (enabled) 0.55f + beatPulse * 0.4f else 0.14f),
    radius = baseRingR,
    center = center,
    style = Stroke(width = 1.8.dp.toPx()),
  )

  // 32 radiating spectrum rays around 360 degrees
  val cols = bins.size
  val rayStroke = 2.6.dp.toPx()
  for (i in 0 until cols) {
    val frac = i.toFloat() / cols.toFloat()
    val angle = -PI / 2.0 + frac * 2.0 * PI + (if (enabled) phase * 0.18 else 0.0)
    val cosA = cos(angle).toFloat()
    val sinA = sin(angle).toFloat()

    val level = if (enabled) bins[i].coerceIn(0f, 1f) else 0f
    val peak = if (enabled) peaks[i].coerceIn(0f, 1f) else 0f
    val rayLen = max(2.dp.toPx(), level * maxRayLen)
    val rayColor = if (enabled) CachedSpectrumColors[i.coerceIn(0, CachedSpectrumColors.lastIndex)] else Color.White.copy(alpha = 0.10f)

    val start = Offset(cx + cosA * (baseRingR + 2.dp.toPx()), cy + sinA * (baseRingR + 2.dp.toPx()))
    val end = Offset(cx + cosA * (baseRingR + 2.dp.toPx() + rayLen), cy + sinA * (baseRingR + 2.dp.toPx() + rayLen))
    drawLine(
      color = rayColor,
      start = start,
      end = end,
      strokeWidth = rayStroke,
      cap = StrokeCap.Round,
    )

    if (enabled && peak > 0.05f) {
      val peakPos = Offset(
        x = cx + cosA * (baseRingR + 4.dp.toPx() + peak * maxRayLen),
        y = cy + sinA * (baseRingR + 4.dp.toPx() + peak * maxRayLen),
      )
      drawCircle(
        color = Color.White.copy(alpha = 0.85f),
        radius = 1.4.dp.toPx(),
        center = peakPos,
      )
    }
  }
}

private fun DrawScope.drawMirrorSymmetryStyle(
  bins: FloatArray,
  peaks: FloatArray,
  beatPulse: Float,
  enabled: Boolean,
) {
  val cols = bins.size
  val padX = 8.dp.toPx()
  val midY = size.height / 2f
  val halfMaxH = (size.height * 0.44f).coerceAtLeast(4f)
  val gap = 3.5.dp.toPx()
  val usableW = (size.width - padX * 2f).coerceAtLeast(1f)
  val barW = ((usableW - (cols - 1) * gap) / cols).coerceAtLeast(2f)

  // Glowing rhythm center spine
  drawLine(
    brush = Brush.horizontalGradient(
      colors = listOf(
        VizNeonPink.copy(alpha = if (enabled) 0.45f + beatPulse * 0.50f else 0.10f),
        Color.White.copy(alpha = if (enabled) 0.65f + beatPulse * 0.35f else 0.12f),
        VizNeonCyan.copy(alpha = if (enabled) 0.45f + beatPulse * 0.50f else 0.10f),
      ),
    ),
    start = Offset(padX, midY),
    end = Offset(size.width - padX, midY),
    strokeWidth = (1.5f + if (enabled) beatPulse * 1.5f else 0f).dp.toPx(),
    cap = StrokeCap.Round,
  )

  for (c in 0 until cols) {
    val outerColor = CachedSpectrumColors[c.coerceIn(0, CachedSpectrumColors.lastIndex)]
    val level = if (enabled) bins[c].coerceIn(0f, 1f) else 0f
    val peak = if (enabled) peaks[c].coerceIn(0f, 1f) else 0f

    val x = padX + c * (barW + gap)
    val halfBar = max(2.dp.toPx(), level * halfMaxH)

    if (enabled && level > 0.02f) {
      // Upper mirror bar
      drawRoundRect(
        brush = Brush.verticalGradient(
          colors = listOf(outerColor, VizNeonCyan.copy(alpha = 0.82f)),
          startY = midY - halfBar,
          endY = midY,
        ),
        topLeft = Offset(x, midY - halfBar),
        size = Size(barW, halfBar),
        cornerRadius = CornerRadius(barW / 2f, barW / 2f),
      )
      // Lower mirror bar
      drawRoundRect(
        brush = Brush.verticalGradient(
          colors = listOf(VizNeonCyan.copy(alpha = 0.82f), outerColor),
          startY = midY,
          endY = midY + halfBar,
        ),
        topLeft = Offset(x, midY),
        size = Size(barW, halfBar),
        cornerRadius = CornerRadius(barW / 2f, barW / 2f),
      )
    } else {
      drawRoundRect(
        color = Color.White.copy(alpha = if (enabled) 0.08f else 0.04f),
        topLeft = Offset(x, midY - 2.dp.toPx()),
        size = Size(barW, 4.dp.toPx()),
        cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
      )
    }

    if (enabled && peak > 0.04f) {
      val peakOffset = peak * halfMaxH
      drawRoundRect(
        color = Color.White.copy(alpha = 0.88f),
        topLeft = Offset(x, (midY - peakOffset - 2.dp.toPx()).coerceAtLeast(2.dp.toPx())),
        size = Size(barW, 2.dp.toPx()),
        cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx()),
      )
      drawRoundRect(
        color = Color.White.copy(alpha = 0.88f),
        topLeft = Offset(x, (midY + peakOffset).coerceAtMost(size.height - 4.dp.toPx())),
        size = Size(barW, 2.dp.toPx()),
        cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx()),
      )
    }
  }
}

private fun computeStudioSpectrumColor(frac: Float): Color {
  val clamped = frac.coerceIn(0f, 1f)
  return when {
    clamped < 0.33f -> lerp(VizNeonCyan, VizNeonPurple, clamped / 0.33f)
    clamped < 0.66f -> lerp(VizNeonPurple, VizNeonPink, (clamped - 0.33f) / 0.33f)
    else -> lerp(VizNeonPink, VizNeonAmber, (clamped - 0.66f) / 0.34f)
  }
}
