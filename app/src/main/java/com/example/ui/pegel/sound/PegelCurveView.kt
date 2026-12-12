package com.example.ui.pegel.sound

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.example.playback.pegel.GAIN_LIMIT_DB
import com.example.playback.pegel.curveSamples
import com.example.ui.pegel.PegelMotion
import com.example.ui.pegel.rememberPegelReducedMotion

private const val CURVE_SAMPLES = 96

/**
 * Smooth frequency-response curve drawn above the 10 EQ sliders using Pegel's Catmull-Rom
 * [curveSamples], aligned horizontally via [sideInsetFraction] so every control bend sits directly
 * above its slider column.
 */
@Composable
fun PegelCurveView(
  gainsDb: List<Float>,
  active: Boolean,
  sideInsetFraction: Float,
  modifier: Modifier = Modifier,
) {
  val reduce = rememberPegelReducedMotion()
  val animated = gainsDb.map { target ->
    val v by animateFloatAsState(
      targetValue = target,
      animationSpec = if (reduce) snap() else PegelMotion.effects(),
      label = "pegel_curve_gain",
    )
    v
  }
  val lineColor = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
  val zeroColor = MaterialTheme.colorScheme.outlineVariant

  Canvas(modifier.clearAndSetSemantics { }) {
    val inset = size.width * sideInsetFraction
    val w = size.width - 2f * inset
    val mid = size.height / 2f
    val pad = 4.dp.toPx()
    val scale = (mid - pad) / GAIN_LIMIT_DB
    drawLine(zeroColor, Offset(0f, mid), Offset(size.width, mid), strokeWidth = 1.dp.toPx())

    val samples = curveSamples(animated, CURVE_SAMPLES)
    fun x(i: Int) = inset + w * i / (CURVE_SAMPLES - 1)
    fun y(db: Float) = mid - db * scale

    val path = Path().apply {
      moveTo(0f, y(samples.first()))
      samples.forEachIndexed { i, db -> lineTo(x(i), y(db)) }
      lineTo(size.width, y(samples.last()))
    }
    val fill = Path().apply {
      addPath(path)
      lineTo(size.width, mid)
      lineTo(0f, mid)
      close()
    }
    drawPath(fill, lineColor.copy(alpha = 0.16f))
    drawPath(path, lineColor, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))
  }
}
