package com.example.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.model.LibraryPreparationState
import com.example.ui.i18n.LocalSonvaStrings
import kotlinx.coroutines.delay
import java.util.Calendar
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

internal data class SplashParticle(
  val xFraction: Float,
  val yFraction: Float,
  val sizeDp: Float,
  val delay: Float,
)

private val EaseOutCubic = CubicBezierEasing(0.33f, 1.0f, 0.68f, 1.0f)

internal fun generateSplashParticles(
  count: Int = 20,
  seed: Int = 42,
): List<SplashParticle> {
  val random = Random(seed)
  return List(count) {
    SplashParticle(
      xFraction = random.nextDouble().toFloat(),
      yFraction = random.nextDouble().toFloat(),
      sizeDp = random.nextDouble().toFloat() * 3f + 1f,
      delay = random.nextDouble().toFloat(),
    )
  }
}

internal fun intervalProgress(
  t: Float,
  begin: Float,
  end: Float,
): Float = ((t - begin) / (end - begin)).coerceIn(0f, 1f)

internal fun flutterElasticOut(
  t: Float,
  period: Double = 0.4,
): Float {
  val clamped = t.coerceIn(0f, 1f)
  if (clamped == 0f || clamped == 1f) return clamped
  val s = period / 4.0
  val td = clamped.toDouble()
  return (2.0.pow(-10.0 * td) * sin((td - s) * (2.0 * PI) / period) + 1.0).toFloat()
}

internal fun splashParticleOpacity(
  pulseValue: Float,
  delay: Float,
): Float {
  val progress = (pulseValue + delay) % 1.0f
  return (sin(progress * PI).toFloat() * 0.6f).coerceIn(0f, 1f)
}

internal fun splashWaveBarFraction(
  waveValue: Float,
  index: Int,
): Float {
  val offset = index * 0.15f
  return abs(sin((waveValue + offset) * 2.0 * PI).toFloat())
}

@Composable
fun SplashScreen(
  hasMediaPermission: Boolean,
  welcomeShown: Boolean,
  prepState: LibraryPreparationState,
  onPermissionResult: () -> Unit,
  onNavigateNext: (goToWelcome: Boolean) -> Unit,
) {
  val strings = LocalSonvaStrings.current
  var permissionRequestedOnce by remember { mutableStateOf(false) }
  var navigated by remember { mutableStateOf(false) }

  val requiredPermissions = remember {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      arrayOf(
        Manifest.permission.READ_MEDIA_AUDIO,
        Manifest.permission.READ_MEDIA_VIDEO,
        Manifest.permission.POST_NOTIFICATIONS,
      )
    } else {
      arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }
  }

  val permLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.RequestMultiplePermissions()
  ) {
    permissionRequestedOnce = true
    onPermissionResult()
  }

  LaunchedEffect(Unit) {
    if (!hasMediaPermission && !permissionRequestedOnce) {
      delay(350L)
      permLauncher.launch(requiredPermissions)
    }
  }

  LaunchedEffect(hasMediaPermission, permissionRequestedOnce, prepState.isPreparing) {
    if (!navigated && (hasMediaPermission || permissionRequestedOnce)) {
      delay(if (hasMediaPermission) 1150L else 900L)
      if (!navigated) {
        navigated = true
        onNavigateNext(!welcomeShown)
      }
    }
  }

  // ==========================================================
  // MAIN ANIMATION (1800ms)
  // ==========================================================
  val mainProgress = remember { Animatable(0f) }
  LaunchedEffect(Unit) {
    mainProgress.animateTo(
      targetValue = 1f,
      animationSpec = tween(durationMillis = 1800, easing = LinearEasing),
    )
  }

  val mainValue = mainProgress.value
  val fadeInAlpha = EaseOut.transform(intervalProgress(mainValue, 0.0f, 0.65f))
  val logoScale = 0.65f + (1.0f - 0.65f) * flutterElasticOut(intervalProgress(mainValue, 0.0f, 0.7f))
  val textSlide = EaseOutCubic.transform(intervalProgress(mainValue, 0.35f, 1.0f))

  // ==========================================================
  // PULSE ANIMATION (2000ms reverse) & WAVE ANIMATION (1500ms)
  // ==========================================================
  val infinite = rememberInfiniteTransition(label = "splash_anim")
  val pulseRaw by infinite.animateFloat(
    initialValue = 0f,
    targetValue = 1f,
    animationSpec = infiniteRepeatable(
      animation = tween(durationMillis = 2000, easing = LinearEasing),
      repeatMode = RepeatMode.Reverse,
    ),
    label = "pulse",
  )
  val pulseScale = 0.96f + (1.06f - 0.96f) * EaseInOut.transform(pulseRaw)

  val waveValue by infinite.animateFloat(
    initialValue = 0f,
    targetValue = 1f,
    animationSpec = infiniteRepeatable(
      animation = tween(durationMillis = 1500, easing = LinearEasing),
      repeatMode = RepeatMode.Restart,
    ),
    label = "wave",
  )

  val particles = remember { generateSplashParticles(count = 20, seed = 42) }
  val currentYear = remember { Calendar.getInstance().get(Calendar.YEAR) }

  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(Color.Black)
      .clipToBounds()
      .testTag("splash_root"),
  ) {
    // Background particles + top-right (#E040FB @ 0.15) & bottom-left (#448AFF @ 0.12) glow orbs
    Canvas(modifier = Modifier.fillMaxSize()) {
      particles.forEach { particle ->
        val opacity = splashParticleOpacity(pulseRaw, particle.delay)
        if (opacity > 0f) {
          val radiusPx = particle.sizeDp.dp.toPx() / 2f
          val center = Offset(
            x = particle.xFraction * size.width + radiusPx,
            y = particle.yFraction * size.height + radiusPx,
          )
          val blurRadiusPx = 4.dp.toPx()
          val glowRadiusPx = radiusPx + blurRadiusPx
          val edgeStop = (radiusPx / glowRadiusPx).coerceIn(0.05f, 0.9f)
          val midStop = ((radiusPx + blurRadiusPx * 0.5f) / glowRadiusPx).coerceIn(edgeStop, 0.98f)
          drawCircle(
            brush = Brush.radialGradient(
              colorStops = arrayOf(
                0.0f to Color.White.copy(alpha = 0.5f * opacity),
                edgeStop to Color.White.copy(alpha = 0.5f * opacity),
                midStop to Color.White.copy(alpha = 0.18f * opacity),
                1.0f to Color.Transparent,
              ),
              center = center,
              radius = glowRadiusPx,
            ),
            radius = glowRadiusPx,
            center = center,
          )
          drawCircle(
            color = Color.White.copy(alpha = opacity),
            radius = radiusPx,
            center = center,
          )
        }
      }

      // Top-right glow orb: 250x250dp, top = -100dp, right = -80dp
      val topOrbDiameterPx = 250.dp.toPx()
      val topOrbRadiusPx = topOrbDiameterPx / 2f
      val topOrbCenter = Offset(
        x = size.width + 80.dp.toPx() - topOrbRadiusPx,
        y = (-100).dp.toPx() + topOrbRadiusPx,
      )
      val topOrbColor = Color(0xFFE040FB)
      drawCircle(
        brush = Brush.radialGradient(
          colors = listOf(
            topOrbColor.copy(alpha = 0.15f),
            topOrbColor.copy(alpha = 0f),
          ),
          center = topOrbCenter,
          radius = topOrbRadiusPx,
        ),
        center = topOrbCenter,
        radius = topOrbRadiusPx,
      )

      // Bottom-left glow orb: 300x300dp, bottom = -120dp, left = -100dp
      val bottomOrbDiameterPx = 300.dp.toPx()
      val bottomOrbRadiusPx = bottomOrbDiameterPx / 2f
      val bottomOrbCenter = Offset(
        x = (-100).dp.toPx() + bottomOrbRadiusPx,
        y = size.height + 120.dp.toPx() - bottomOrbRadiusPx,
      )
      val bottomOrbColor = Color(0xFF448AFF)
      drawCircle(
        brush = Brush.radialGradient(
          colors = listOf(
            bottomOrbColor.copy(alpha = 0.12f),
            bottomOrbColor.copy(alpha = 0f),
          ),
          center = bottomOrbCenter,
          radius = bottomOrbRadiusPx,
        ),
        center = bottomOrbCenter,
        radius = bottomOrbRadiusPx,
      )
    }

    // SafeArea + single Column with Spacer(2) and Spacer(3), falling back to verticalScroll on very short/landscape heights
    BoxWithConstraints(
      modifier = Modifier
        .fillMaxSize()
        .safeDrawingPadding()
        .graphicsLayer { alpha = fadeInAlpha },
    ) {
      val minHeightForWeightedLayout = 370.dp
      val useScrollFallback = maxHeight < minHeightForWeightedLayout

      val columnModifier = if (useScrollFallback) {
        Modifier
          .fillMaxSize()
          .verticalScroll(rememberScrollState())
          .padding(horizontal = 24.dp)
          .testTag("splash_content_column")
      } else {
        Modifier
          .fillMaxSize()
          .padding(horizontal = 24.dp)
          .testTag("splash_content_column")
      }

      Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = columnModifier,
      ) {
        SplashContent(
          useScrollFallback = useScrollFallback,
          logoScale = logoScale,
          pulseScale = pulseScale,
          textSlide = textSlide,
          waveValue = waveValue,
          currentYear = currentYear,
          tagline = strings.splashTagline,
          preparingText = strings.splashPreparing,
        )
      }
    }
  }
}

@Composable
private fun ColumnScope.SplashContent(
  useScrollFallback: Boolean,
  logoScale: Float,
  pulseScale: Float,
  textSlide: Float,
  waveValue: Float,
  currentYear: Int,
  tagline: String,
  preparingText: String,
) {
  if (useScrollFallback) {
    Spacer(Modifier.height(16.dp))
  } else {
    Spacer(Modifier.weight(2f))
  }

  // ==================================================
  // CIRCLE LOGO (width 110dp, intrinsic aspect ratio, no CircleShape / Crop)
  // ==================================================
  val circlePainter = painterResource(R.drawable.circle_logo)
  val circleAspectRatio = remember(circlePainter) {
    val intrinsic = circlePainter.intrinsicSize
    if (intrinsic.isSpecified && intrinsic.width > 0f && intrinsic.height > 0f) {
      intrinsic.width / intrinsic.height
    } else {
      1f
    }
  }
  Image(
    painter = circlePainter,
    contentDescription = stringResource(R.string.cd_sonva_logo),
    contentScale = ContentScale.Fit,
    modifier = Modifier
      .width(110.dp)
      .aspectRatio(circleAspectRatio)
      .graphicsLayer {
        val combinedScale = logoScale * pulseScale
        scaleX = combinedScale
        scaleY = combinedScale
      }
      .testTag("splash_circle_logo"),
  )

  Spacer(Modifier.height(20.dp))

  // ==================================================
  // SONVA WORDMARK (width 120dp, auto height ~24.9dp, slide from 20dp)
  // ==================================================
  val wordmarkPainter = painterResource(R.drawable.sonva_w)
  val wordmarkAspectRatio = remember(wordmarkPainter) {
    val intrinsic = wordmarkPainter.intrinsicSize
    if (intrinsic.isSpecified && intrinsic.width > 0f && intrinsic.height > 0f) {
      intrinsic.width / intrinsic.height
    } else {
      1200f / 249f
    }
  }
  Image(
    painter = wordmarkPainter,
    contentDescription = "SONVA",
    contentScale = ContentScale.Fit,
    modifier = Modifier
      .width(120.dp)
      .aspectRatio(wordmarkAspectRatio)
      .graphicsLayer {
        translationY = 20.dp.toPx() * (1f - textSlide)
        alpha = textSlide
      }
      .testTag("splash_wordmark_logo"),
  )

  Spacer(Modifier.height(34.dp))

  // ==================================================
  // TAGLINE
  // ==================================================
  Text(
    text = tagline,
    style = LocalTextStyle.current.copy(
      fontSize = 12.sp,
      fontWeight = FontWeight.Bold,
      letterSpacing = 2.5.sp,
    ),
    color = Color.White.copy(alpha = 0.9f),
    textAlign = TextAlign.Center,
    modifier = Modifier
      .graphicsLayer { alpha = textSlide }
      .testTag("splash_tagline"),
  )

  if (useScrollFallback) {
    Spacer(Modifier.height(24.dp))
  } else {
    Spacer(Modifier.weight(3f))
  }

  // ==================================================
  // WAVE LOADER (60x30dp, 5 bars x 4dp, height 8..26dp, #FF4081, 0.7..1.0, radius 2dp, SpaceBetween)
  // ==================================================
  SplashWaveLoader(
    waveValue = waveValue,
    modifier = Modifier.graphicsLayer { alpha = textSlide },
  )

  Spacer(Modifier.height(24.dp))

  Text(
    text = preparingText,
    style = LocalTextStyle.current.copy(
      fontSize = 11.sp,
      letterSpacing = 1.2.sp,
    ),
    color = Color.White.copy(alpha = 0.55f),
    textAlign = TextAlign.Center,
    modifier = Modifier
      .graphicsLayer { alpha = textSlide }
      .testTag("splash_preparing"),
  )

  Spacer(Modifier.height(30.dp))

  CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
    Text(
      text = "© $currentYear SONVA",
      style = LocalTextStyle.current.copy(
        fontSize = 10.sp,
        letterSpacing = 2.sp,
      ),
      color = Color.White.copy(alpha = 0.30f),
      textAlign = TextAlign.Center,
      modifier = Modifier
        .graphicsLayer { alpha = textSlide }
        .testTag("splash_copyright"),
    )
  }

  Spacer(Modifier.height(20.dp))
}

@Composable
private fun SplashWaveLoader(
  waveValue: Float,
  modifier: Modifier = Modifier,
) {
  CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
    Row(
      modifier = modifier
        .size(width = 60.dp, height = 30.dp)
        .testTag("splash_wave_loader"),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      for (index in 0 until 5) {
        val absValue = splashWaveBarFraction(waveValue, index)
        val barHeight = (8f + absValue * 18f).dp
        val barAlpha = 0.7f + absValue * 0.3f
        Box(
          modifier = Modifier
            .width(4.dp)
            .height(barHeight)
            .clip(RoundedCornerShape(2.dp))
            .background(Color(0xFFFF4081).copy(alpha = barAlpha))
            .testTag("splash_wave_bar_$index"),
        )
      }
    }
  }
}
