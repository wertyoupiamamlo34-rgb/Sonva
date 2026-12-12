package com.example.ui.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.net.Uri
import android.provider.Settings
import android.util.LruCache
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueuePlayNext
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import com.example.R
import com.example.data.model.AudioTrack
import com.example.data.model.SonvaThemeMode
import com.example.ui.i18n.LocalSonvaStrings
import com.example.ui.theme.LocalSonvaGlass
import com.example.ui.theme.SonvaAccentPalette
import com.example.ui.theme.SonvaGlassTokens
import java.io.File
import java.util.Locale
import java.util.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

val SonvaActionPillCornerRadius = 14.dp
val SonvaActionPillShape = RoundedCornerShape(SonvaActionPillCornerRadius)

@Composable
fun sonvaActionPillFill(glass: SonvaGlassTokens = LocalSonvaGlass.current): Color {
  return when (glass.themeMode) {
    SonvaThemeMode.LIGHT -> Color.White
    SonvaThemeMode.DARK -> Color(0xFF121215)
    SonvaThemeMode.COLORFUL -> Color(0xFF1F2238).copy(alpha = 0.86f)
  }
}

@Composable
fun RowScope.SonvaPlayShuffleButtons(
  onPlayAll: () -> Unit,
  onShuffleAll: () -> Unit,
  playTestTag: String,
  shuffleTestTag: String,
) {
  val strings = LocalSonvaStrings.current
  val glass = LocalSonvaGlass.current
  val accent = MaterialTheme.colorScheme.primary
  val actionPillFill = sonvaActionPillFill(glass)

  GlassCard(
    shape = SonvaActionPillShape,
    fillColor = actionPillFill,
    borderColor = glass.cardBorder,
    onClick = onPlayAll,
    modifier = Modifier
      .weight(1f)
      .heightIn(min = 48.dp)
      .testTag(playTestTag),
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .heightIn(min = 48.dp)
        .padding(horizontal = 12.dp, vertical = 11.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.Center,
    ) {
      Icon(
        imageVector = Icons.Rounded.PlayArrow,
        contentDescription = null,
        tint = accent,
        modifier = Modifier.size(18.dp),
      )
      Spacer(Modifier.width(6.dp))
      Text(
        text = strings.playAll,
        style = MaterialTheme.typography.labelLarge,
        color = accent,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }

  GlassCard(
    shape = SonvaActionPillShape,
    fillColor = actionPillFill,
    borderColor = glass.cardBorder,
    onClick = onShuffleAll,
    modifier = Modifier
      .weight(1f)
      .heightIn(min = 48.dp)
      .testTag(shuffleTestTag),
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .heightIn(min = 48.dp)
        .padding(horizontal = 12.dp, vertical = 11.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.Center,
    ) {
      Icon(
        imageVector = Icons.Rounded.Shuffle,
        contentDescription = null,
        tint = accent,
        modifier = Modifier.size(18.dp),
      )
      Spacer(Modifier.width(6.dp))
      Text(
        text = strings.shuffleAll,
        style = MaterialTheme.typography.labelLarge,
        color = accent,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

@Immutable
data class SonvaBevelGlassStyle(
  val baseFill: Color,
  val bevelBrush: Brush,
  val borderBrush: Brush,
)

@Composable
fun rememberSonvaBevelGlassStyle(
  glass: SonvaGlassTokens = LocalSonvaGlass.current,
): SonvaBevelGlassStyle {
  return remember(glass.isLight) {
    SonvaBevelGlassStyle(
      baseFill = if (glass.isLight) {
        Color(0xFFD9DDE5).copy(alpha = 0.44f)
      } else {
        Color(0xFF282A30).copy(alpha = 0.40f)
      },
      bevelBrush = Brush.verticalGradient(
        colorStops = arrayOf(
          0.00f to Color.White.copy(alpha = if (glass.isLight) 0.40f else 0.18f),
          0.34f to Color.Transparent,
          0.72f to Color.Black.copy(alpha = if (glass.isLight) 0.04f else 0.14f),
          1.00f to Color.Black.copy(alpha = if (glass.isLight) 0.10f else 0.28f),
        ),
      ),
      borderBrush = Brush.verticalGradient(
        listOf(
          Color.White.copy(alpha = if (glass.isLight) 0.72f else 0.34f),
          Color.Black.copy(alpha = if (glass.isLight) 0.16f else 0.32f),
        ),
      ),
    )
  }
}

@Immutable
data class ConcavePlayPauseSemanticsSpec(
  val sizeDp: Float,
  val isRecessedConcave: Boolean,
  val innerShadowAlpha: Float,
  val oppositeHighlightAlpha: Float,
  val playing: Boolean,
)

val ConcavePlayPauseSpecKey =
  SemanticsPropertyKey<ConcavePlayPauseSemanticsSpec>("ConcavePlayPauseSpec")
var SemanticsPropertyReceiver.concavePlayPauseSpec by ConcavePlayPauseSpecKey

@Composable
fun SonvaConcavePlayPauseButton(
  playing: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  size: Dp = 68.dp,
  iconSize: Dp = 32.dp,
  accent: Color = MaterialTheme.colorScheme.primary,
  testTag: String? = null,
  contentDescription: String? = null,
) {
  val interactionSource = remember { MutableInteractionSource() }
  val isPressed by interactionSource.collectIsPressedAsState()
  val pressProgress by animateFloatAsState(
    targetValue = if (isPressed) 1f else 0f,
    animationSpec = tween(durationMillis = 110),
    label = "concave_play_pause_press_progress",
  )
  val pressScale = lerp(1f, 0.94f, pressProgress)

  val innerShadowAlpha = lerp(0.58f, 0.72f, pressProgress)
  val bounceLightAlpha = lerp(0.24f, 0.14f, pressProgress)
  val grainShader = remember { createGrainImageShader(sizePx = 128, alpha = 14) }
  val iconTint = remember(accent) {
    if (lerp(accent, Color.Black, 0.22f).luminance() > 0.54f) {
      Color(0xFF0A0D14)
    } else {
      Color.White
    }
  }

  val baseMod = modifier
    .size(size)
    .graphicsLayer {
      scaleX = pressScale
      scaleY = pressScale
    }
    .drawBehind {
      // 0. الظل الخارجي الناعم أسفل اليمين (Drop Shadow)
      val r = this.size.minDimension / 2f
      if (r > 0f) {
        val cx = this.size.width / 2f
        val cy = this.size.height / 2f
        drawIntoCanvas { canvas ->
          val shadowPaint = Paint().apply {
            color = Color.Black.copy(alpha = lerp(0.55f, 0.35f, pressProgress))
            asFrameworkPaint().maskFilter = BlurMaskFilter(
              (r * lerp(0.16f, 0.08f, pressProgress)).coerceAtLeast(0.5f),
              BlurMaskFilter.Blur.NORMAL,
            )
          }
          val shadowOffset = r * lerp(0.075f, 0.03f, pressProgress)
          canvas.drawCircle(
            center = Offset(cx + shadowOffset, cy + shadowOffset),
            radius = r * 0.98f,
            paint = shadowPaint,
          )
        }
      }
    }
    .clip(CircleShape)
    .clickable(
      interactionSource = interactionSource,
      indication = LocalIndication.current,
      role = Role.Button,
      onClick = onClick,
    )
    .semantics {
      concavePlayPauseSpec = ConcavePlayPauseSemanticsSpec(
        sizeDp = size.value,
        isRecessedConcave = true,
        innerShadowAlpha = innerShadowAlpha,
        oppositeHighlightAlpha = bounceLightAlpha,
        playing = playing,
      )
    }
    .let { if (testTag != null) it.testTag(testTag) else it }

  Box(
    modifier = baseMod,
    contentAlignment = Alignment.Center,
  ) {
    Canvas(modifier = Modifier.matchParentSize()) {
      val radius = this.size.minDimension / 2f
      val center = Offset(this.size.width / 2f, this.size.height / 2f)
      val cx = center.x
      val cy = center.y

      val bezelWidth = radius * 0.135f
      val dishRadius = (radius - bezelWidth).coerceAtLeast(1f)
      val chamferStroke = (radius * 0.014f).coerceAtLeast(0.75.dp.toPx())

      // 1. الحلقة الخارجية باللون المتغير الغامق (Darkened Dynamic Accent Bezel)
      val bezelTopLeft = lerp(accent, Color.Black, 0.48f)
      val bezelMid = lerp(accent, Color.Black, 0.60f)
      val bezelBottomRight = lerp(accent, Color.Black, 0.44f)
      drawCircle(
        radius = radius,
        center = center,
        brush = Brush.linearGradient(
          colorStops = arrayOf(
            0.00f to bezelTopLeft,
            0.52f to bezelMid,
            1.00f to bezelBottomRight,
          ),
          start = Offset(cx - radius, cy - radius),
          end = Offset(cx + radius, cy + radius),
        ),
      )

      // 2. التدرج الرئيسي المقعّر للقرص الداخلي (Concave Dish Base)
      val topLeftSlope = lerp(accent, Color.Black, lerp(0.46f, 0.58f, pressProgress))
      val bowlMid = lerp(accent, Color.Black, lerp(0.22f, 0.32f, pressProgress))
      val bottomRightSlope = lerp(accent, Color.White, lerp(0.14f, 0.07f, pressProgress))
      drawCircle(
        radius = dishRadius,
        center = center,
        brush = Brush.linearGradient(
          colorStops = arrayOf(
            0.00f to topLeftSlope,
            0.48f to bowlMid,
            0.82f to accent,
            1.00f to bottomRightSlope,
          ),
          start = Offset(cx - dishRadius, cy - dishRadius),
          end = Offset(cx + dishRadius, cy + dishRadius),
        ),
      )

      // 3. تدرج الظل الشعاعي الداخلي (أعلى اليسار لإبراز العمق المقعّر)
      drawCircle(
        radius = dishRadius,
        center = center,
        brush = Brush.radialGradient(
          colorStops = arrayOf(
            0.00f to Color.Transparent,
            0.50f to Color.Transparent,
            0.82f to Color.Black.copy(alpha = innerShadowAlpha * 0.52f),
            1.00f to Color.Black.copy(alpha = innerShadowAlpha),
          ),
          center = Offset(cx + dishRadius * 0.24f, cy + dishRadius * 0.24f),
          radius = dishRadius * 1.14f,
        ),
      )

      // 4. تدرج الانعكاس الضوئي المنتشر (أسفل اليمين)
      drawCircle(
        radius = dishRadius,
        center = center,
        brush = Brush.radialGradient(
          colorStops = arrayOf(
            0.00f to lerp(accent, Color.White, 0.32f).copy(alpha = bounceLightAlpha),
            0.60f to lerp(accent, Color.White, 0.18f).copy(alpha = bounceLightAlpha * 0.35f),
            1.00f to Color.Transparent,
          ),
          center = Offset(cx + dishRadius * 0.38f, cy + dishRadius * 0.38f),
          radius = dishRadius * 0.90f,
        ),
      )

      // 5. الحافة اللامعة الفاصلة (Chamfer Highlight)
      drawCircle(
        radius = dishRadius,
        center = center,
        brush = Brush.linearGradient(
          colorStops = arrayOf(
            0.00f to Color.White.copy(alpha = lerp(0.52f, 0.32f, pressProgress)),
            0.35f to lerp(accent, Color.White, 0.38f).copy(alpha = 0.28f),
            0.70f to Color.Black.copy(alpha = 0.35f),
            1.00f to lerp(accent, Color.White, 0.20f).copy(alpha = 0.14f),
          ),
          start = Offset(cx - dishRadius, cy - dishRadius),
          end = Offset(cx + dishRadius, cy + dishRadius),
        ),
        style = Stroke(width = chamferStroke),
      )

      // 6. طبقة الحبيبات الدقيقة (Grain Overlay) لإعطاء الملمس المطفي الواقعي
      drawCircle(
        radius = radius,
        center = center,
        brush = ShaderBrush(grainShader),
        blendMode = BlendMode.Overlay,
      )
    }

    AnimatedContent(
      targetState = playing,
      transitionSpec = {
        (fadeIn(tween(180)) + scaleIn(initialScale = 0.80f, animationSpec = tween(180)))
          .togetherWith(fadeOut(tween(130)) + scaleOut(targetScale = 0.80f, animationSpec = tween(130)))
      },
      label = "concave_play_pause_icon",
    ) { isPlaying ->
      Icon(
        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
        contentDescription = contentDescription ?: stringResource(R.string.cd_play_pause),
        tint = iconTint,
        modifier = Modifier.size(iconSize),
      )
    }
  }
}

@Composable
fun GlassCard(
  modifier: Modifier = Modifier,
  shape: Shape = MaterialTheme.shapes.medium,
  fillColor: Color? = null,
  borderColor: Color? = null,
  onClick: (() -> Unit)? = null,
  content: @Composable ColumnScope.() -> Unit,
) {
  val glass = LocalSonvaGlass.current
  val effectiveFill = fillColor ?: glass.cardFill
  val effectiveBorder = borderColor ?: glass.cardBorder
  val clickMod = if (onClick != null) modifier.clickable(onClick = onClick) else modifier

  Surface(
    modifier = clickMod,
    shape = shape,
    color = effectiveFill,
    border = BorderStroke(1.dp, effectiveBorder),
    tonalElevation = 0.dp,
    shadowElevation = 0.dp,
  ) {
    Column(content = content)
  }
}

@Composable
fun AccentSwatchRow(
  selectedAccentArgb: Long,
  onSelectAccent: (Long) -> Unit,
  modifier: Modifier = Modifier,
  colors: List<Color> = SonvaAccentPalette,
  tagPrefix: String = "accent_swatch_",
  useSignedIntTag: Boolean = false,
  ringBorderColor: Color? = null,
) {
  BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
    val count = colors.size.coerceAtLeast(1)
    val horizontalInset = 4.dp
    val availableWidth = (maxWidth - horizontalInset * 2).coerceAtLeast(0.dp)
    val minGap = 4.dp
    val minFittingSlot = 34.dp
    val maxSlot = 48.dp
    val requiredMinWidth = minFittingSlot * count + minGap * (count - 1).coerceAtLeast(0)
    val fitsInSingleView = availableWidth >= requiredMinWidth

    val slotWidth = if (fitsInSingleView) {
      ((availableWidth - minGap * (count - 1).coerceAtLeast(0)) / count).coerceIn(minFittingSlot, maxSlot)
    } else {
      42.dp
    }
    val selectedCircle = if (fitsInSingleView) {
      (slotWidth - 4.dp).coerceIn(30.dp, 40.dp)
    } else {
      36.dp
    }
    val unselectedCircle = if (fitsInSingleView) {
      (selectedCircle - 4.dp).coerceIn(26.dp, 34.dp)
    } else {
      32.dp
    }
    val scrollGap = 8.dp
    val defaultRingColor = ringBorderColor ?: Color.White.copy(alpha = 0.28f)

    Row(
      modifier = Modifier
        .fillMaxWidth()
        .horizontalScroll(rememberScrollState())
        .then(if (fitsInSingleView) Modifier.width(maxWidth) else Modifier)
        .padding(horizontal = horizontalInset, vertical = 4.dp),
      horizontalArrangement = if (fitsInSingleView) {
        Arrangement.SpaceBetween
      } else {
        Arrangement.spacedBy(scrollGap)
      },
      verticalAlignment = Alignment.CenterVertically,
    ) {
      colors.forEach { color ->
        val argb = color.toArgb().toLong() and 0xFFFFFFFFL
        val selected = (argb and 0xFFFFFFFFL) == (selectedAccentArgb and 0xFFFFFFFFL)
        val checkTint = if (color.luminance() > 0.52f) Color(0xFF0F172A) else Color.White
        val tagId = if (useSignedIntTag) color.toArgb().toString() else argb.toString()

        Box(
          modifier = Modifier
            .width(slotWidth)
            .height(48.dp)
            .clickable(
              role = Role.RadioButton,
              onClick = { onSelectAccent(argb) },
            )
            .testTag("$tagPrefix$tagId"),
          contentAlignment = Alignment.Center,
        ) {
          Box(
            modifier = Modifier
              .size(if (selected) selectedCircle else unselectedCircle)
              .then(
                if (selected) {
                  Modifier.shadow(10.dp, CircleShape, ambientColor = color, spotColor = color)
                } else {
                  Modifier
                }
              )
              .clip(CircleShape)
              .background(color)
              .border(
                width = if (selected) 2.5.dp else 1.dp,
                color = if (selected) checkTint else defaultRingColor,
                shape = CircleShape,
              ),
            contentAlignment = Alignment.Center,
          ) {
            if (selected) {
              Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                tint = checkTint,
                modifier = Modifier.size((selectedCircle.value * 0.48f).dp),
              )
            }
          }
        }
      }
    }
  }
}

@Composable
fun SonvaBrandHeader(
  subtitle: String,
  modifier: Modifier = Modifier,
  greeting: String? = null,
  trailingIcon: ImageVector? = null,
  trailingContentDescription: String? = null,
  trailingTestTag: String? = null,
  onTrailingClick: (() -> Unit)? = null,
  extraTrailingContent: (@Composable RowScope.() -> Unit)? = null,
) {
  val glass = LocalSonvaGlass.current
  val accent = MaterialTheme.colorScheme.primary

  CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
    Row(
      modifier = modifier
        .fillMaxWidth()
        .statusBarsPadding()
        .padding(horizontal = 16.dp, vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Surface(
        shape = RoundedCornerShape(13.dp),
        color = glass.cardFill,
        border = BorderStroke(1.dp, glass.cardBorder),
        modifier = Modifier.size(44.dp),
      ) {
        Image(
          painter = painterResource(R.drawable.circle_logo),
          contentDescription = stringResource(R.string.cd_sonva_logo),
          contentScale = ContentScale.Crop,
          modifier = Modifier
            .padding(5.dp)
            .clip(CircleShape),
        )
      }

      Spacer(Modifier.width(12.dp))

      Column(modifier = Modifier.weight(1f)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Image(
            painter = painterResource(if (glass.isLight) R.drawable.sonva_b else R.drawable.sonva_w),
            contentDescription = stringResource(R.string.app_name),
            contentScale = ContentScale.Fit,
            alignment = Alignment.CenterStart,
            modifier = Modifier.height(21.dp),
          )
          if (!greeting.isNullOrBlank()) {
            Spacer(Modifier.width(8.dp))
            Text(
              text = greeting,
              style = MaterialTheme.typography.labelLarge,
              fontWeight = FontWeight.SemiBold,
              color = glass.textPrimary,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier
                .weight(1f, fill = false)
                .testTag("header_greeting_text"),
            )
          }
        }
        Spacer(Modifier.height(2.dp))
        Text(
          text = subtitle,
          style = MaterialTheme.typography.bodySmall,
          color = accent,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }

      if (extraTrailingContent != null) {
        Spacer(Modifier.width(8.dp))
        Row(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
          content = extraTrailingContent,
        )
      }

      if (trailingIcon != null && onTrailingClick != null) {
        Spacer(Modifier.width(8.dp))
        Surface(
          shape = RoundedCornerShape(14.dp),
          color = glass.cardFill,
          border = BorderStroke(1.dp, glass.cardBorder),
          modifier = Modifier
            .size(48.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onTrailingClick)
            .let { if (trailingTestTag != null) it.testTag(trailingTestTag) else it },
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(
              imageVector = trailingIcon,
              contentDescription = trailingContentDescription,
              tint = glass.textPrimary,
              modifier = Modifier.size(24.dp),
            )
          }
        }
      }
    }
  }
}

@Composable
fun GlassAppBar(
  title: String,
  modifier: Modifier = Modifier,
  subtitle: String? = null,
  showBack: Boolean = false,
  onBackClick: () -> Unit = {},
  actions: @Composable RowScope.() -> Unit = {},
) {
  val glass = LocalSonvaGlass.current
  CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
    Row(
      modifier = modifier
        .fillMaxWidth()
        .statusBarsPadding()
        .padding(horizontal = 12.dp, vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      if (showBack) {
        IconButton(
          onClick = onBackClick,
          modifier = Modifier
            .size(48.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(glass.pillFill)
            .border(1.dp, glass.cardBorder, RoundedCornerShape(14.dp))
            .testTag("appbar_back_button"),
        ) {
          Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
            contentDescription = stringResource(R.string.cd_back),
            tint = glass.textPrimary,
            modifier = Modifier.size(28.dp),
          )
        }
        Spacer(Modifier.width(12.dp))
      }

      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = title,
          style = MaterialTheme.typography.titleLarge,
          color = glass.textPrimary,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        if (!subtitle.isNullOrBlank()) {
          Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = glass.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }

      Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = actions,
      )
    }
  }
}

private const val ALBUM_ART_SIG_CACHE_SIZE = 512
private val albumArtFileSignatureCache = LruCache<String, String>(ALBUM_ART_SIG_CACHE_SIZE)

@androidx.annotation.VisibleForTesting
internal fun clearAlbumArtSignatureCacheForTesting() {
  albumArtFileSignatureCache.evictAll()
}

internal fun extractLocalArtworkFilePath(artUri: String?): String? {
  val clean = artUri?.trim().orEmpty()
  if (clean.isEmpty()) return null
  if (clean.startsWith("/")) return clean
  val parsed = runCatching { Uri.parse(clean) }.getOrNull() ?: return null
  return if (parsed.scheme.equals("file", ignoreCase = true)) {
    parsed.path?.takeIf { it.isNotBlank() }
  } else {
    null
  }
}

internal fun readLocalArtworkFileSignature(filePath: String): String {
  val file = File(filePath)
  return if (file.exists()) {
    "${file.length()}:${file.lastModified()}"
  } else {
    "missing"
  }
}

@Composable
fun AlbumArtImage(
  artUri: String?,
  modifier: Modifier = Modifier,
  size: Dp = 52.dp,
  cornerRadius: Dp = 12.dp,
) {
  val context = LocalContext.current
  val density = LocalDensity.current
  val shape = RoundedCornerShape(cornerRadius)
  val targetPx = remember(size, density.density) {
    with(density) { size.roundToPx().coerceIn(64, 1024) }
  }
  val cleanUri = remember(artUri) { artUri?.trim().orEmpty() }
  val localFilePath = remember(cleanUri) { extractLocalArtworkFilePath(cleanUri) }
  var fileSignature by remember(localFilePath) {
    mutableStateOf(localFilePath?.let { albumArtFileSignatureCache.get(it) })
  }

  LaunchedEffect(localFilePath) {
    if (localFilePath == null) return@LaunchedEffect
    val freshSignature = withContext(Dispatchers.IO) {
      readLocalArtworkFileSignature(localFilePath)
    }
    albumArtFileSignatureCache.put(localFilePath, freshSignature)
    if (fileSignature != freshSignature) {
      fileSignature = freshSignature
    }
  }

  val modelData: ImageRequest? = remember(cleanUri, localFilePath, fileSignature, targetPx, context) {
    if (cleanUri.isEmpty()) {
      null
    } else if (localFilePath != null && fileSignature == null) {
      null
    } else {
      val data: Any = if (localFilePath != null) File(localFilePath) else Uri.parse(cleanUri)
      val cacheKey = if (fileSignature != null) {
        "art:$cleanUri:$targetPx:$fileSignature"
      } else {
        "art:$cleanUri:$targetPx"
      }
      ImageRequest.Builder(context)
        .data(data)
        .size(targetPx, targetPx)
        .precision(Precision.INEXACT)
        .memoryCacheKey(cacheKey)
        .apply {
          if (fileSignature != null) {
            diskCacheKey("art:$cleanUri:$fileSignature")
          }
        }
        .build()
    }
  }

  SubcomposeAsyncImage(
    model = modelData,
    contentDescription = stringResource(R.string.cd_album_art),
    contentScale = ContentScale.Crop,
    modifier = modifier
      .size(size)
      .clip(shape),
    loading = {
      Image(
        painter = painterResource(R.drawable.albume),
        contentDescription = stringResource(R.string.cd_album_art),
        contentScale = ContentScale.Crop,
        modifier = Modifier.matchParentSize(),
      )
    },
    error = {
      Image(
        painter = painterResource(R.drawable.albume),
        contentDescription = stringResource(R.string.cd_album_art),
        contentScale = ContentScale.Crop,
        modifier = Modifier.matchParentSize(),
      )
    },
  )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SongActionsBottomSheet(
  track: AudioTrack,
  isFavorite: Boolean,
  onDismiss: () -> Unit,
  onPlayNow: () -> Unit = {},
  onPlayNext: () -> Unit = {},
  onToggleFavorite: () -> Unit,
  onAddToPlaylist: () -> Unit,
  onOpenLyrics: () -> Unit,
  onOpenEqualizer: () -> Unit,
  onOpenCutter: () -> Unit,
  onShare: () -> Unit,
) {
  val glass = LocalSonvaGlass.current
  val strings = LocalSonvaStrings.current
  val accent = MaterialTheme.colorScheme.primary
  var showTrackInfo by remember { mutableStateOf(false) }

  if (showTrackInfo) {
    AlertDialog(
      onDismissRequest = { showTrackInfo = false },
      title = { Text(strings.trackDetails, fontWeight = FontWeight.Bold) },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Text("${track.displayTitle}", fontWeight = FontWeight.SemiBold)
          Text("${strings.artistLabel}: ${track.displayArtist}")
          if (track.album.isNotBlank()) {
            Text("${strings.albumLabel}: ${track.album}")
          }
          Text("${strings.durationLabel}: ${formatDurationMs(track.durationMs)}")
          if (!track.path.isNullOrBlank()) {
            Text(
              text = "${strings.folderLabel}: ${track.path}",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      },
      confirmButton = {
        TextButton(onClick = { showTrackInfo = false; onDismiss() }) {
          Text(strings.done)
        }
      },
    )
  }

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    containerColor = when (glass.themeMode) {
      SonvaThemeMode.LIGHT -> Color(0xFFFDFEFF)
      SonvaThemeMode.DARK -> Color(0xFF0B0B0D)
      SonvaThemeMode.COLORFUL -> Color(0xFF141B29)
    },
    contentColor = glass.textPrimary,
    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .verticalScroll(rememberScrollState())
        .navigationBarsPadding()
        .padding(horizontal = 20.dp)
        .padding(bottom = 26.dp),
    ) {
      SheetActionRow(
        icon = Icons.Rounded.PlayArrow,
        label = strings.playNow,
        testTag = "sheet_play_now_btn",
        onClick = { onDismiss(); onPlayNow() },
      )
      SheetActionRow(
        icon = Icons.Rounded.QueuePlayNext,
        label = strings.playNext,
        testTag = "sheet_play_next_btn",
        onClick = { onDismiss(); onPlayNext() },
      )
      SheetActionRow(
        icon = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
        label = if (isFavorite) strings.removeFromFavorites else strings.addToFavorites,
        tint = if (isFavorite) accent else glass.textPrimary,
        testTag = "sheet_favorite_btn",
        onClick = { onToggleFavorite(); onDismiss() },
      )
      SheetActionRow(
        icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
        label = strings.addToPlaylist,
        testTag = "sheet_add_playlist_btn",
        onClick = { onDismiss(); onAddToPlaylist() },
      )
      SheetActionRow(
        icon = Icons.Rounded.Share,
        label = strings.shareTrack,
        testTag = "sheet_share_btn",
        onClick = { onDismiss(); onShare() },
      )
      SheetActionRow(
        icon = Icons.Rounded.Info,
        label = strings.trackDetails,
        testTag = "sheet_info_btn",
        onClick = { showTrackInfo = true },
      )
      HorizontalDivider(color = glass.cardBorder.copy(alpha = 0.5f), modifier = Modifier.padding(vertical = 4.dp))
      SheetActionRow(
        icon = Icons.Rounded.Lyrics,
        label = strings.lyrics,
        testTag = "sheet_lyrics_btn",
        onClick = { onDismiss(); onOpenLyrics() },
      )
      SheetActionRow(
        icon = Icons.Rounded.GraphicEq,
        label = strings.equalizer,
        testTag = "sheet_eq_btn",
        onClick = { onDismiss(); onOpenEqualizer() },
      )
      SheetActionRow(
        icon = Icons.Rounded.ContentCut,
        label = strings.audioCutter,
        testTag = "sheet_cutter_btn",
        onClick = { onDismiss(); onOpenCutter() },
      )
    }
  }
}

@Composable
private fun SheetActionRow(
  icon: ImageVector,
  label: String,
  testTag: String,
  tint: Color = LocalSonvaGlass.current.textPrimary,
  onClick: () -> Unit,
) {
  val glass = LocalSonvaGlass.current
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(14.dp))
      .clickable(onClick = onClick)
      .padding(horizontal = 8.dp, vertical = 13.dp)
      .testTag(testTag),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Icon(imageVector = icon, contentDescription = label, tint = tint, modifier = Modifier.size(22.dp))
    Spacer(Modifier.width(16.dp))
    Text(
      text = label,
      style = MaterialTheme.typography.bodyLarge,
      color = glass.textPrimary,
      fontWeight = FontWeight.Medium,
    )
  }
}

@Composable
fun AddToPlaylistDialog(
  playlistNames: List<String>,
  onDismiss: () -> Unit,
  onSelectPlaylist: (String) -> Unit,
  onCreateNewPlaylist: (String) -> Unit,
  playlistCounts: Map<String, Int> = emptyMap(),
  includeFavorites: Boolean = false,
  isFavorite: Boolean = false,
  favoritesCount: Int? = null,
  onSelectFavorites: (() -> Unit)? = null,
  alreadyInPlaylists: Set<String> = emptySet(),
) {
  val strings = LocalSonvaStrings.current
  val glass = LocalSonvaGlass.current
  val accent = MaterialTheme.colorScheme.primary
  var showCreate by remember { mutableStateOf(false) }
  var newPlaylistName by remember { mutableStateOf("") }

  val containerBg = when (glass.themeMode) {
    SonvaThemeMode.LIGHT -> Color(0xFFF7F8FC)
    SonvaThemeMode.DARK -> Color(0xFF0F0F12)
    SonvaThemeMode.COLORFUL -> Color(0xFF141B29)
  }
  val borderCol = when (glass.themeMode) {
    SonvaThemeMode.LIGHT -> glass.cardBorder
    SonvaThemeMode.DARK -> Color.White.copy(alpha = 0.12f)
    SonvaThemeMode.COLORFUL -> Color.White.copy(alpha = 0.20f)
  }

  Dialog(
    onDismissRequest = {
      if (showCreate) showCreate = false else onDismiss()
    },
    properties = DialogProperties(usePlatformDefaultWidth = false),
  ) {
    Surface(
      shape = RoundedCornerShape(26.dp),
      color = containerBg,
      border = BorderStroke(1.dp, borderCol),
      tonalElevation = 0.dp,
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 24.dp)
        .widthIn(max = 420.dp)
        .testTag("add_to_playlist_dialog"),
    ) {
      if (showCreate) {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(22.dp),
        ) {
          Text(
            text = strings.createPlaylist,
            style = MaterialTheme.typography.titleLarge,
            color = glass.textPrimary,
            fontWeight = FontWeight.Bold,
          )
          Spacer(Modifier.height(14.dp))
          OutlinedTextField(
            value = newPlaylistName,
            onValueChange = { newPlaylistName = it },
            singleLine = true,
            label = { Text(strings.playlistNameHint) },
            modifier = Modifier
              .fillMaxWidth()
              .testTag("playlist_name_input"),
          )
          Spacer(Modifier.height(16.dp))
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
          ) {
            TextButton(
              onClick = {
                newPlaylistName = ""
                showCreate = false
              },
            ) {
              Text(strings.cancel, color = glass.textSecondary, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.width(8.dp))
            TextButton(
              onClick = {
                val clean = newPlaylistName.trim()
                if (clean.isNotEmpty()) {
                  showCreate = false
                  newPlaylistName = ""
                  onCreateNewPlaylist(clean)
                  onDismiss()
                }
              },
              modifier = Modifier.testTag("playlist_dialog_confirm"),
            ) {
              Text(strings.save, color = accent, fontWeight = FontWeight.Bold)
            }
          }
        }
      } else {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(22.dp),
        ) {
          Text(
            text = strings.addToPlaylist,
            style = MaterialTheme.typography.titleLarge,
            color = glass.textPrimary,
            fontWeight = FontWeight.Bold,
          )

          Spacer(Modifier.height(14.dp))

          if (!includeFavorites && playlistNames.isEmpty()) {
            Text(
              text = strings.playlistNameHint,
              style = MaterialTheme.typography.bodyMedium,
              color = glass.textSecondary,
              modifier = Modifier.padding(vertical = 8.dp),
            )
          } else {
            LazyColumn(
              modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 280.dp)
                .testTag("add_to_playlist_list"),
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              if (includeFavorites) {
                item(key = "__smart_favorites__") {
                  Row(
                    modifier = Modifier
                      .fillMaxWidth()
                      .heightIn(min = 48.dp)
                      .clip(RoundedCornerShape(14.dp))
                      .clickable {
                        onSelectFavorites?.invoke()
                        onDismiss()
                      }
                      .padding(horizontal = 8.dp, vertical = 10.dp)
                      .testTag("pick_playlist_favorites"),
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    Icon(
                      imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                      contentDescription = null,
                      tint = if (isFavorite) Color(0xFFFF4D6D) else accent,
                      modifier = Modifier.size(26.dp),
                    )
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                      Text(
                        text = strings.favoritesPlaylist,
                        style = MaterialTheme.typography.titleSmall,
                        color = glass.textPrimary,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                      )
                      if (favoritesCount != null) {
                        Text(
                          text = "$favoritesCount ${strings.songCountLabel}",
                          style = MaterialTheme.typography.bodySmall,
                          color = glass.textSecondary,
                        )
                      }
                    }
                    if (isFavorite) {
                      Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier
                          .size(20.dp)
                          .testTag("pick_playlist_favorites_added"),
                      )
                    }
                  }
                }
              }

              items(playlistNames, key = { "custom_$it" }) { name ->
                val itemCount = playlistCounts[name]
                val alreadyAdded = alreadyInPlaylists.contains(name)
                Row(
                  modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable {
                      onSelectPlaylist(name)
                      onDismiss()
                    }
                    .padding(horizontal = 8.dp, vertical = 10.dp)
                    .testTag("pick_playlist_$name"),
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Icon(
                    imageVector = Icons.AutoMirrored.Rounded.PlaylistPlay,
                    contentDescription = null,
                    tint = glass.textSecondary,
                    modifier = Modifier.size(26.dp),
                  )
                  Spacer(Modifier.width(14.dp))
                  Column(modifier = Modifier.weight(1f)) {
                    Text(
                      text = name,
                      style = MaterialTheme.typography.titleSmall.copy(textDirection = TextDirection.Content),
                      color = glass.textPrimary,
                      fontWeight = FontWeight.SemiBold,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                    if (itemCount != null) {
                      Text(
                        text = "$itemCount ${strings.songCountLabel}",
                        style = MaterialTheme.typography.bodySmall,
                        color = glass.textSecondary,
                      )
                    }
                  }
                  if (alreadyAdded) {
                    Icon(
                      imageVector = Icons.Rounded.Check,
                      contentDescription = null,
                      tint = accent,
                      modifier = Modifier
                        .size(20.dp)
                        .testTag("pick_playlist_${name}_added"),
                    )
                  }
                }
              }
            }
          }

          Spacer(Modifier.height(14.dp))

          OutlinedButton(
            onClick = { showCreate = true },
            shape = RoundedCornerShape(50),
            border = BorderStroke(1.dp, glass.cardBorder),
            modifier = Modifier
              .fillMaxWidth()
              .height(48.dp)
              .testTag("dialog_new_playlist_btn"),
          ) {
            Icon(Icons.Rounded.Add, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(
              text = strings.createNewPlaylistBtn,
              color = accent,
              fontWeight = FontWeight.SemiBold,
            )
          }

          Spacer(Modifier.height(10.dp))

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
          ) {
            TextButton(onClick = onDismiss) {
              Text(strings.cancel, color = accent, fontWeight = FontWeight.SemiBold)
            }
          }
        }
      }
    }
  }
}

@Composable
fun PlaylistNameDialog(
  title: String,
  initialValue: String,
  onDismiss: () -> Unit,
  onConfirm: (String) -> Unit,
) {
  val strings = LocalSonvaStrings.current
  var text by remember { mutableStateOf(initialValue) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title, fontWeight = FontWeight.Bold) },
    text = {
      OutlinedTextField(
        value = text,
        onValueChange = { text = it },
        singleLine = true,
        label = { Text(strings.playlistNameHint) },
        modifier = Modifier
          .fillMaxWidth()
          .testTag("playlist_name_input"),
      )
    },
    confirmButton = {
      TextButton(
        onClick = {
          val clean = text.trim()
          if (clean.isNotEmpty()) onConfirm(clean)
        },
        modifier = Modifier.testTag("playlist_dialog_confirm"),
      ) {
        Text(strings.save)
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text(strings.cancel) }
    },
  )
}

@Composable
fun SonvaLrcBadge(
  modifier: Modifier = Modifier,
) {
  val accent = MaterialTheme.colorScheme.primary
  Surface(
    shape = RoundedCornerShape(5.dp),
    color = accent.copy(alpha = 0.14f),
    border = BorderStroke(1.dp, accent.copy(alpha = 0.42f)),
    tonalElevation = 0.dp,
    shadowElevation = 0.dp,
    modifier = modifier,
  ) {
    Text(
      text = "LRC",
      fontSize = 9.sp,
      lineHeight = 11.sp,
      letterSpacing = 0.4.sp,
      fontWeight = FontWeight.Bold,
      color = accent,
      maxLines = 1,
      softWrap = false,
      modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
    )
  }
}

fun Set<String>.hasLyricsForTrack(trackId: String): Boolean {
  val normalized = trackId.trim()
  if (normalized.isEmpty()) return false
  return contains(normalized) || contains(normalized.lowercase(Locale.ROOT))
}

fun formatDurationMs(ms: Long): String {
  val totalSec = (ms.coerceAtLeast(0L) / 1000L)
  val hours = totalSec / 3600L
  val min = (totalSec % 3600L) / 60L
  val sec = totalSec % 60L
  return if (hours > 0L) {
    String.format(Locale.US, "%d:%02d:%02d", hours, min, sec)
  } else {
    String.format(Locale.US, "%02d:%02d", min, sec)
  }
}

fun formatDurationTenthsMs(ms: Long): String {
  val safeMs = ms.coerceAtLeast(0L)
  val tenths = (safeMs % 1000L) / 100L
  return "${formatDurationMs(safeMs)}.$tenths"
}

tailrec fun Context.findActivity(): Activity? = when (this) {
  is Activity -> this
  is ContextWrapper -> baseContext.findActivity()
  else -> null
}

fun Context.openAppDetailsSettings(errorMessage: String? = null): Boolean {
  val ok = runCatching {
    startActivity(
      Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", packageName, null),
      ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )
  }.isSuccess
  if (!ok && !errorMessage.isNullOrBlank()) {
    Toast.makeText(this, errorMessage, Toast.LENGTH_SHORT).show()
  }
  return ok
}

fun shareAudioTrack(
  context: Context,
  track: AudioTrack,
  errorMessage: String? = null,
): Boolean {
  val ok = runCatching {
    val file = track.path?.takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf { it.exists() }
    val shareUri = if (file != null) {
      FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    } else {
      Uri.parse(track.uri)
    }
    val intent = Intent(Intent.ACTION_SEND).apply {
      type = "audio/*"
      putExtra(Intent.EXTRA_STREAM, shareUri)
      putExtra(Intent.EXTRA_SUBJECT, track.displayTitle)
      addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(
      Intent.createChooser(intent, track.displayTitle).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )
  }.isSuccess
  if (!ok && !errorMessage.isNullOrBlank()) {
    Toast.makeText(context, errorMessage, Toast.LENGTH_SHORT).show()
  }
  return ok
}

fun shareVideoItem(
  context: Context,
  uriString: String,
  title: String,
  path: String?,
  errorMessage: String? = null,
): Boolean {
  val ok = runCatching {
    val file = path?.takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf { it.exists() }
    val shareUri = if (file != null) {
      FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    } else {
      Uri.parse(uriString)
    }
    val intent = Intent(Intent.ACTION_SEND).apply {
      type = "video/*"
      putExtra(Intent.EXTRA_STREAM, shareUri)
      putExtra(Intent.EXTRA_SUBJECT, title)
      addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(
      Intent.createChooser(intent, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )
  }.isSuccess
  if (!ok && !errorMessage.isNullOrBlank()) {
    Toast.makeText(context, errorMessage, Toast.LENGTH_SHORT).show()
  }
  return ok
}

private fun createGrainImageShader(sizePx: Int, alpha: Int): Shader {
  val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
  val random = Random(42)
  val pixels = IntArray(sizePx * sizePx)
  for (i in pixels.indices) {
    val v = if (random.nextBoolean()) 255 else 0
    pixels[i] = android.graphics.Color.argb(alpha, v, v, v)
  }
  bitmap.setPixels(pixels, 0, sizePx, 0, 0, sizePx, sizePx)
  return ImageShader(bitmap.asImageBitmap(), TileMode.Repeated, TileMode.Repeated)
}
