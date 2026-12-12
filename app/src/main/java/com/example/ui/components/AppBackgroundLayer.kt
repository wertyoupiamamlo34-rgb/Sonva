package com.example.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.model.BackgroundSettings
import com.example.data.model.SonvaThemeMode
import com.example.ui.theme.SonvaDarkBgEnd
import com.example.ui.theme.SonvaDarkBgMid
import com.example.ui.theme.SonvaDarkBgStart
import com.example.ui.theme.SonvaLightBgEnd
import com.example.ui.theme.SonvaLightBgStart
import java.io.File

@Composable
fun AppBackgroundLayer(
  themeMode: SonvaThemeMode,
  backgroundSettings: BackgroundSettings,
  modifier: Modifier = Modifier,
) {
  val accent = MaterialTheme.colorScheme.primary

  Box(modifier = modifier.fillMaxSize()) {
    when (themeMode) {
      SonvaThemeMode.DARK -> {
        Box(
          modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
        )
      }

      SonvaThemeMode.LIGHT -> {
        Box(
          modifier = Modifier
            .fillMaxSize()
            .background(SonvaLightBgStart)
        )
      }

      SonvaThemeMode.COLORFUL -> {
        val imageModifier = Modifier
          .fillMaxSize()
          .let { base ->
            if (backgroundSettings.blur > 0.5f) {
              base.blur(backgroundSettings.blur.dp)
            } else {
              base
            }
          }

        val customFile = backgroundSettings.imagePath
          ?.takeIf { it.isNotBlank() }
          ?.let { File(it) }
          ?.takeIf { it.exists() }

        if (customFile != null) {
          AsyncImage(
            model = customFile,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = imageModifier,
          )
        } else {
          Image(
            painter = painterResource(R.drawable.sonva_background),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = imageModifier,
          )
        }

        // Dynamic scrim opacity + subtle acoustic accent vignette
        Box(
          modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = backgroundSettings.opacity.coerceIn(0.05f, 0.85f)))
        )
        Box(
          modifier = Modifier
            .fillMaxSize()
            .background(
              Brush.verticalGradient(
                listOf(
                  accent.copy(alpha = 0.16f),
                  Color.Transparent,
                  Color.Black.copy(alpha = 0.45f),
                )
              )
            )
        )
      }
    }
  }
}
