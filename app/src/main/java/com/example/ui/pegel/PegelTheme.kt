package com.example.ui.pegel

import android.os.Build
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.example.data.pegel.PegelThemeMode
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

// Brand: a level meter — signal green, amber where it peaks, on dark graphite.
val PegelSignal = Color(0xFFA0D57B)
val PegelPeak = Color(0xFFF5BF48)
val PegelGraphite = Color(0xFF11140E)

private val PegelDarkColors = darkColorScheme(
  primary = Color(0xFFA0D57B),
  onPrimary = Color(0xFF153800),
  primaryContainer = Color(0xFF245103),
  onPrimaryContainer = Color(0xFFBBF294),
  inversePrimary = Color(0xFF3B6A1C),
  secondary = Color(0xFFBDCBAF),
  onSecondary = Color(0xFF283420),
  secondaryContainer = Color(0xFF3E4A35),
  onSecondaryContainer = Color(0xFFD9E7CA),
  tertiary = Color(0xFFF5BF48),
  onTertiary = Color(0xFF412D00),
  tertiaryContainer = Color(0xFF5E4200),
  onTertiaryContainer = Color(0xFFFFDEA6),
  error = Color(0xFFFFB4AB),
  onError = Color(0xFF690005),
  errorContainer = Color(0xFF93000A),
  onErrorContainer = Color(0xFFFFDAD6),
  background = PegelGraphite,
  onBackground = Color(0xFFE1E4D9),
  surface = PegelGraphite,
  onSurface = Color(0xFFE1E4D9),
  surfaceVariant = Color(0xFF43483E),
  onSurfaceVariant = Color(0xFFC3C8BB),
  surfaceContainerLowest = Color(0xFF0B0F09),
  surfaceContainerLow = Color(0xFF191D16),
  surfaceContainer = Color(0xFF1D211A),
  surfaceContainerHigh = Color(0xFF272B24),
  surfaceContainerHighest = Color(0xFF32362E),
  outline = Color(0xFF8D9387),
  outlineVariant = Color(0xFF43483E),
  inverseSurface = Color(0xFFE1E4D9),
  inverseOnSurface = Color(0xFF2E322A),
  scrim = Color.Black,
)

private val PegelLightColors = lightColorScheme(
  primary = Color(0xFF3B6A1C),
  onPrimary = Color(0xFFFFFFFF),
  primaryContainer = Color(0xFFBBF294),
  onPrimaryContainer = Color(0xFF0B2000),
  inversePrimary = Color(0xFFA0D57B),
  secondary = Color(0xFF56624B),
  onSecondary = Color(0xFFFFFFFF),
  secondaryContainer = Color(0xFFD9E7CA),
  onSecondaryContainer = Color(0xFF141E0C),
  tertiary = Color(0xFF7C5800),
  onTertiary = Color(0xFFFFFFFF),
  tertiaryContainer = Color(0xFFFFDEA6),
  onTertiaryContainer = Color(0xFF271900),
  error = Color(0xFFBA1A1A),
  onError = Color(0xFFFFFFFF),
  errorContainer = Color(0xFFFFDAD6),
  onErrorContainer = Color(0xFF410002),
  background = Color(0xFFF8FAF0),
  onBackground = Color(0xFF191D16),
  surface = Color(0xFFF8FAF0),
  onSurface = Color(0xFF191D16),
  surfaceVariant = Color(0xFFDFE4D6),
  onSurfaceVariant = Color(0xFF43483E),
  surfaceContainerLowest = Color(0xFFFFFFFF),
  surfaceContainerLow = Color(0xFFF2F5EA),
  surfaceContainer = Color(0xFFECEFE4),
  surfaceContainerHigh = Color(0xFFE6E9DF),
  surfaceContainerHighest = Color(0xFFE1E4D9),
  outline = Color(0xFF73796D),
  outlineVariant = Color(0xFFC3C8BB),
  inverseSurface = Color(0xFF2E322A),
  inverseOnSurface = Color(0xFFF0F2E7),
)

val PegelExpressiveShapes = Shapes(
  extraSmall = RoundedCornerShape(8.dp),
  small = RoundedCornerShape(12.dp),
  medium = RoundedCornerShape(16.dp),
  large = RoundedCornerShape(24.dp),
  extraLarge = RoundedCornerShape(32.dp),
)

object PegelMotion {
  fun <T> spatial(): FiniteAnimationSpec<T> = spring(
    dampingRatio = 0.78f,
    stiffness = Spring.StiffnessMedium,
  )

  fun <T> spatialFast(): FiniteAnimationSpec<T> = spring(
    dampingRatio = 0.8f,
    stiffness = Spring.StiffnessMediumLow,
  )

  fun <T> effects(): FiniteAnimationSpec<T> = spring(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = Spring.StiffnessMedium,
  )

  fun <T> effectsFast(): FiniteAnimationSpec<T> = spring(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = Spring.StiffnessHigh,
  )
}

object PegelScreenMotion {
  const val RISE_FRACTION = 0.10f
  const val PARENT_SCALE = 0.98f
  const val ENTER_SCALE = 0.94f
  const val STAGGER_MS = 40L
  const val STAGGER_CAP = 8

  fun riseOffset(height: Int): Int = (height * RISE_FRACTION).roundToInt()
  fun staggerDelay(index: Int): Long = index.coerceIn(0, STAGGER_CAP) * STAGGER_MS
}

@Composable
fun rememberPegelReducedMotion(): Boolean {
  val context = LocalContext.current
  val state by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
  return remember(state.isAtLeast(Lifecycle.State.RESUMED)) {
    runCatching {
      Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }.getOrDefault(false)
  }
}

@Composable
fun Modifier.pegelSpringPressed(interactionSource: InteractionSource, scaleTo: Float = 0.94f): Modifier {
  val reduce = rememberPegelReducedMotion()
  val pressed by interactionSource.collectIsPressedAsState()
  val spec = PegelMotion.spatialFast<Float>()
  val scale = remember { Animatable(1f) }
  LaunchedEffect(pressed, reduce) {
    val target = if (pressed) scaleTo else 1f
    if (reduce) scale.snapTo(target) else scale.animateTo(target, spec)
  }
  return graphicsLayer { scaleX = scale.value; scaleY = scale.value }
}

fun Modifier.pegelSpringEntrance(index: Int = 0): Modifier = composed {
  if (rememberPegelReducedMotion()) return@composed this
  val spec = PegelMotion.spatial<Float>()
  val progress = remember { Animatable(0f) }
  LaunchedEffect(Unit) {
    delay(PegelScreenMotion.staggerDelay(index))
    progress.animateTo(1f, spec)
  }
  val p = progress.value.coerceIn(0f, 1f)
  alpha(p).graphicsLayer {
    translationY = (1f - p) * 24.dp.toPx()
    val s = PegelScreenMotion.ENTER_SCALE + (1f - PegelScreenMotion.ENTER_SCALE) * p
    scaleX = s
    scaleY = s
  }
}

@Composable
fun PegelTheme(
  mode: PegelThemeMode = PegelThemeMode.SYSTEM,
  dynamicColor: Boolean = false,
  content: @Composable () -> Unit,
) {
  val darkTheme = when (mode) {
    PegelThemeMode.LIGHT -> false
    PegelThemeMode.DARK -> true
    PegelThemeMode.SYSTEM -> isSystemInDarkTheme()
  }
  val context = LocalContext.current
  val colors = when {
    dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
      if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    darkTheme -> PegelDarkColors
    else -> PegelLightColors
  }
  MaterialTheme(
    colorScheme = colors,
    shapes = PegelExpressiveShapes,
    content = content,
  )
}
