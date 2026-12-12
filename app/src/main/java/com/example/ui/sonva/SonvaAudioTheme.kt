package com.example.ui.sonva

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.LocalSonvaGlass

@Immutable
data class SonvaAudioPalette(
  val isLight: Boolean,
  val screenBackground: Color,
  val metalLight: Color,
  val metalMid: Color,
  val metalDark: Color,
  val panelDark: Color,
  val slotTrackDark: Color,
  val accent: Color,
  val accentGlow: Color,
  val accentIce: Color,
  val warningAccent: Color,
  val textPrimary: Color,
  val textSecondary: Color,
  val textOnSteelTop: Color,
  val textOnSteelBottom: Color,
  val drawerTop: Color,
  val drawerMid: Color,
  val drawerBottom: Color,
  val drawerText: Color,
  val borderHighlight: Color,
  val borderLowlight: Color,
  val knobCapHighlight: Color,
) {
  val brushedMetalHorizontal: Brush
    get() = Brush.horizontalGradient(
      colors = listOf(metalDark, metalMid, metalLight, metalMid, metalDark),
    )

  val brushedMetalVertical: Brush
    get() = Brush.verticalGradient(
      colors = listOf(metalLight, metalMid, metalDark),
    )

  val brushedMetalPanel: Brush
    get() = Brush.verticalGradient(
      0.0f to lerp(metalMid, metalLight, 0.45f),
      0.48f to metalMid,
      1.0f to lerp(metalDark, metalMid, 0.35f),
    )

  val brushedMetalDiagonal: Brush
    get() = Brush.linearGradient(
      colors = listOf(metalLight, metalMid, metalDark),
    )

  val onAccent: Color
    get() = if (accentIce.luminance() > 0.52f) Color(0xFF0C141C) else Color.White
}

@Composable
fun rememberSonvaAudioPalette(): SonvaAudioPalette {
  val glass = LocalSonvaGlass.current
  val accent = MaterialTheme.colorScheme.primary
  return remember(glass.isLight, accent) {
    val accentGlow = lerp(accent, Color.Black, 0.28f)
    val accentIce = lerp(accent, Color.White, 0.42f)
    val warning = Color(0xFFFFA726)
    if (glass.isLight) {
      SonvaAudioPalette(
        isLight = true,
        screenBackground = Color(0xFFE5EAF1),
        metalLight = Color(0xFFF2F6FA),
        metalMid = Color(0xFFD7E0EA),
        metalDark = Color(0xFFBCC7D4),
        panelDark = Color(0xFFDDE4ED),
        slotTrackDark = Color(0xFF8C99AA),
        accent = accent,
        accentGlow = accentGlow,
        accentIce = accentIce,
        warningAccent = Color(0xFFE65100),
        textPrimary = Color(0xFF121923),
        textSecondary = Color(0xFF475569),
        textOnSteelTop = Color(0xFF121923),
        textOnSteelBottom = Color(0xFF1E293B),
        drawerTop = Color(0xFFF4F7FA),
        drawerMid = Color(0xFFDCE3EC),
        drawerBottom = Color(0xFFC4CEDB),
        drawerText = Color(0xFF121923),
        borderHighlight = Color(0xFFFFFFFF),
        borderLowlight = Color(0xFF9AA6B6),
        knobCapHighlight = Color(0xFFFFFFFF),
      )
    } else {
      SonvaAudioPalette(
        isLight = false,
        screenBackground = Color(0xFF13171D),
        metalLight = Color(0xFF697480),
        metalMid = Color(0xFF4B5561),
        metalDark = Color(0xFF333B45),
        panelDark = Color(0xFF1B2027),
        slotTrackDark = Color(0xFF0D1115),
        accent = accent,
        accentGlow = accentGlow,
        accentIce = accentIce,
        warningAccent = warning,
        textPrimary = Color(0xFFEDF2F7),
        textSecondary = Color(0xFFC2CCD6),
        textOnSteelTop = Color(0xFFEAF0F6),
        textOnSteelBottom = Color(0xFFD8E1EA),
        drawerTop = Color(0xFFD5DDE5),
        drawerMid = Color(0xFFA7B2BD),
        drawerBottom = Color(0xFF77828E),
        drawerText = Color(0xFF141A20),
        borderHighlight = Color(0xFFA9B6C2),
        borderLowlight = Color(0xFF0E1216),
        knobCapHighlight = Color(0xFFDAE2EA),
      )
    }
  }
}

fun Modifier.sonvaBevelCard(
  palette: SonvaAudioPalette,
  shape: Shape = RoundedCornerShape(16.dp),
  brush: Brush = palette.brushedMetalPanel,
  elevation: Dp = 8.dp,
): Modifier = this
  .shadow(elevation = elevation, shape = shape, ambientColor = Color.Black, spotColor = Color.Black)
  .clip(shape)
  .background(brush)
  .drawWithCache {
    val lineColorLight = Color.White.copy(alpha = if (palette.isLight) 0.14f else 0.045f)
    val lineColorDark = Color.Black.copy(alpha = if (palette.isLight) 0.03f else 0.055f)
    onDrawBehind {
      val step = 3.dp.toPx()
      var y = 0f
      var idx = 0
      while (y < size.height) {
        drawLine(
          color = if (idx % 2 == 0) lineColorLight else lineColorDark,
          start = Offset(0f, y),
          end = Offset(size.width, y),
          strokeWidth = 1f,
        )
        y += step
        idx++
      }
    }
  }
  .border(
    border = BorderStroke(
      width = 1.dp,
      brush = Brush.verticalGradient(
        listOf(
          palette.borderHighlight.copy(alpha = 0.78f),
          palette.metalMid.copy(alpha = 0.35f),
          palette.borderLowlight,
        ),
      ),
    ),
    shape = shape,
  )
