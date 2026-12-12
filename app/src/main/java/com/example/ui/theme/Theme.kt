package com.example.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.example.data.model.AppLanguage
import com.example.data.model.SonvaThemeMode
import com.example.ui.i18n.LocalSonvaStrings
import com.example.ui.i18n.stringsFor

@Immutable
data class SonvaGlassTokens(
  val themeMode: SonvaThemeMode,
  val isLight: Boolean,
  val cardFill: Color,
  val cardElevatedFill: Color,
  val cardBorder: Color,
  val pillFill: Color,
  val textPrimary: Color,
  val textSecondary: Color,
  val textMuted: Color,
  val scrimOverlay: Color,
)

val LocalSonvaGlass = staticCompositionLocalOf {
  SonvaGlassTokens(
    themeMode = SonvaThemeMode.DARK,
    isLight = false,
    cardFill = Color(0xFF0B0B0D),
    cardElevatedFill = Color(0xFF151518),
    cardBorder = Color.White.copy(alpha = 0.12f),
    pillFill = Color.White.copy(alpha = 0.08f),
    textPrimary = Color(0xFFF6F8FC),
    textSecondary = Color(0xFFB5C0D2),
    textMuted = Color(0xFF7D899E),
    scrimOverlay = Color.Black.copy(alpha = 0.72f),
  )
}

private val SonvaShapes = Shapes(
  extraSmall = RoundedCornerShape(8.dp),
  small = RoundedCornerShape(12.dp),
  medium = RoundedCornerShape(18.dp),
  large = RoundedCornerShape(24.dp),
  extraLarge = RoundedCornerShape(30.dp),
)

private tailrec fun Context.findActivity(): Activity? = when (this) {
  is Activity -> this
  is ContextWrapper -> baseContext.findActivity()
  else -> null
}

@Composable
fun SonvaTheme(
  themeMode: SonvaThemeMode = SonvaThemeMode.DARK,
  accentColorArgb: Long = 0xFFFF9D2EL,
  language: AppLanguage = AppLanguage.AR,
  content: @Composable () -> Unit,
) {
  val accent = Color(accentColorArgb.toInt())
  val onAccent = if (accent.luminance() > 0.45f) Color(0xFF0A0D14) else Color.White
  val isLight = themeMode == SonvaThemeMode.LIGHT
  val view = LocalView.current

  if (!view.isInEditMode) {
    SideEffect {
      val window = view.context.findActivity()?.window ?: return@SideEffect
      val controller = WindowCompat.getInsetsController(window, view)
      controller.isAppearanceLightStatusBars = isLight
      controller.isAppearanceLightNavigationBars = isLight
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        window.isNavigationBarContrastEnforced = true
      }
      @Suppress("DEPRECATION")
      if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
          android.graphics.Color.TRANSPARENT
        } else if (isLight) {
          0xE6F8FAFF.toInt()
        } else {
          0xCC060911.toInt()
        }
      }
    }
  }

  val colorScheme = if (isLight) {
    lightColorScheme(
      primary = accent,
      onPrimary = onAccent,
      secondary = SonvaAccentTeal,
      onSecondary = Color(0xFF061316),
      tertiary = SonvaAccentViolet,
      background = SonvaLightBgStart,
      onBackground = Color(0xFF0F172A),
      surface = Color(0xFFFFFFFF),
      onSurface = Color(0xFF0F172A),
      surfaceVariant = Color(0xFFE7EEF8),
      onSurfaceVariant = Color(0xFF475569),
      outline = Color(0x260F172A),
      error = Color(0xFFDC2626),
    )
  } else {
    darkColorScheme(
      primary = accent,
      onPrimary = onAccent,
      secondary = SonvaAccentTeal,
      onSecondary = Color(0xFF041417),
      tertiary = SonvaAccentViolet,
      background = if (themeMode == SonvaThemeMode.DARK) Color.Black else Color(0xFF070A10),
      onBackground = Color(0xFFF4F7FB),
      surface = if (themeMode == SonvaThemeMode.DARK) Color(0xFF0B0B0D) else Color(0xFF101624),
      onSurface = Color(0xFFF4F7FB),
      surfaceVariant = if (themeMode == SonvaThemeMode.DARK) Color(0xFF141418) else Color(0xFF1A2233),
      onSurfaceVariant = Color(0xFFA9B4C7),
      outline = Color(0x33FFFFFF),
      error = Color(0xFFFF5C77),
    )
  }

  val glass = when (themeMode) {
    SonvaThemeMode.LIGHT -> SonvaGlassTokens(
      themeMode = themeMode,
      isLight = true,
      cardFill = Color(0xFFFFFFFF),
      cardElevatedFill = Color(0xFFFFFFFF),
      cardBorder = Color(0xFF0F172A).copy(alpha = 0.10f),
      pillFill = Color(0xFF0F172A).copy(alpha = 0.06f),
      textPrimary = Color(0xFF0F172A),
      textSecondary = Color(0xFF475569),
      textMuted = Color(0xFF64748B),
      scrimOverlay = Color.White.copy(alpha = 0.55f),
    )
    SonvaThemeMode.DARK -> SonvaGlassTokens(
      themeMode = themeMode,
      isLight = false,
      cardFill = Color(0xFF0B0B0D),
      cardElevatedFill = Color(0xFF151518),
      cardBorder = Color.White.copy(alpha = 0.12f),
      pillFill = Color.White.copy(alpha = 0.08f),
      textPrimary = Color(0xFFF6F8FC),
      textSecondary = Color(0xFFB5C0D2),
      textMuted = Color(0xFF7D899E),
      scrimOverlay = Color.Black.copy(alpha = 0.72f),
    )
    SonvaThemeMode.COLORFUL -> SonvaGlassTokens(
      themeMode = themeMode,
      isLight = false,
      cardFill = Color.White.copy(alpha = 0.12f),
      cardElevatedFill = Color(0xFF101725).copy(alpha = 0.62f),
      cardBorder = Color.White.copy(alpha = 0.22f),
      pillFill = Color.White.copy(alpha = 0.16f),
      textPrimary = Color(0xFFFFFFFF),
      textSecondary = Color(0xFFDDE5F4),
      textMuted = Color(0xFFAEBBD1),
      scrimOverlay = Color.Black.copy(alpha = 0.36f),
    )
  }

  val layoutDir = if (language == AppLanguage.AR) LayoutDirection.Rtl else LayoutDirection.Ltr
  val strings = stringsFor(language)

  CompositionLocalProvider(
    LocalLayoutDirection provides layoutDir,
    LocalSonvaStrings provides strings,
    LocalSonvaGlass provides glass,
  ) {
    MaterialTheme(
      colorScheme = colorScheme,
      typography = sonvaTypography(language == AppLanguage.AR),
      shapes = SonvaShapes,
      content = content,
    )
  }
}
