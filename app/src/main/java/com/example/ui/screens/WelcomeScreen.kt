package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.SentimentSatisfiedAlt
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.AppLanguage
import com.example.data.model.LibraryPreparationState
import com.example.ui.components.AccentSwatchRow
import com.example.ui.components.GlassCard
import com.example.ui.components.SonvaActionPillShape
import com.example.ui.i18n.LocalSonvaStrings
import com.example.ui.theme.LocalSonvaGlass

@Composable
fun WelcomeScreen(
  initialLanguage: AppLanguage,
  initialName: String,
  initialAccentArgb: Long,
  prepState: LibraryPreparationState,
  onLanguagePreviewChange: (AppLanguage) -> Unit,
  onAccentPreviewChange: (Long) -> Unit,
  onComplete: (name: String, language: AppLanguage, accentArgb: Long) -> Unit,
) {
  val strings = LocalSonvaStrings.current
  val accent = MaterialTheme.colorScheme.primary
  val glass = LocalSonvaGlass.current

  var selectedLang by remember { mutableStateOf(initialLanguage) }
  var userName by remember { mutableStateOf(initialName) }
  var selectedAccentArgb by remember { mutableLongStateOf(initialAccentArgb) }

  Box(
    modifier = Modifier
      .fillMaxSize()
      .testTag("welcome_screen_root"),
  ) {
    BoxWithConstraints(
      modifier = Modifier
        .fillMaxSize()
        .safeDrawingPadding(),
    ) {
      val isWide = maxWidth >= 680.dp

      if (isWide) {
        Row(modifier = Modifier.fillMaxSize()) {
          if (strings.isArabic) {
            WelcomeSetupPane(
              selectedLang = selectedLang,
              selectedAccentArgb = selectedAccentArgb,
              userName = userName,
              accent = accent,
              onSelectLanguage = {
                selectedLang = it
                onLanguagePreviewChange(it)
              },
              onSelectAccent = {
                selectedAccentArgb = it
                onAccentPreviewChange(it)
              },
              onNameChange = { userName = it },
              onContinue = { onComplete(userName, selectedLang, selectedAccentArgb) },
              modifier = Modifier
                .weight(0.62f)
                .fillMaxHeight(),
            )

            Box(
              modifier = Modifier
                .width(1.dp)
                .fillMaxHeight()
                .background(glass.cardBorder)
            )

            WelcomeBrandShowcasePane(
              modifier = Modifier
                .weight(0.38f)
                .fillMaxHeight()
                .padding(horizontal = 24.dp, vertical = 28.dp),
            )
          } else {
            WelcomeBrandShowcasePane(
              modifier = Modifier
                .weight(0.38f)
                .fillMaxHeight()
                .padding(horizontal = 24.dp, vertical = 28.dp),
            )

            Box(
              modifier = Modifier
                .width(1.dp)
                .fillMaxHeight()
                .background(glass.cardBorder)
            )

            WelcomeSetupPane(
              selectedLang = selectedLang,
              selectedAccentArgb = selectedAccentArgb,
              userName = userName,
              accent = accent,
              onSelectLanguage = {
                selectedLang = it
                onLanguagePreviewChange(it)
              },
              onSelectAccent = {
                selectedAccentArgb = it
                onAccentPreviewChange(it)
              },
              onNameChange = { userName = it },
              onContinue = { onComplete(userName, selectedLang, selectedAccentArgb) },
              modifier = Modifier
                .weight(0.62f)
                .fillMaxHeight(),
            )
          }
        }
      } else {
        Column(
          modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 18.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
        ) {
          WelcomeHeroHeaderCompact()
          Spacer(Modifier.height(16.dp))
          WelcomeSetupContent(
            selectedLang = selectedLang,
            selectedAccentArgb = selectedAccentArgb,
            userName = userName,
            accent = accent,
            onSelectLanguage = {
              selectedLang = it
              onLanguagePreviewChange(it)
            },
            onSelectAccent = {
              selectedAccentArgb = it
              onAccentPreviewChange(it)
            },
            onNameChange = { userName = it },
            onContinue = { onComplete(userName, selectedLang, selectedAccentArgb) },
          )
          Spacer(Modifier.height(14.dp))
        }
      }
    }
  }
}

@Composable
private fun WelcomeBrandShowcasePane(
  modifier: Modifier = Modifier,
) {
  val strings = LocalSonvaStrings.current
  val glass = LocalSonvaGlass.current

  Column(
    modifier = modifier.verticalScroll(rememberScrollState()),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.Center,
  ) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
      Surface(
        shape = RoundedCornerShape(24.dp),
        color = glass.cardFill,
        border = BorderStroke(1.dp, glass.cardBorder),
        modifier = Modifier.size(92.dp),
      ) {
        Image(
          painter = painterResource(R.drawable.circle_logo),
          contentDescription = stringResource(R.string.cd_sonva_logo),
          contentScale = ContentScale.Fit,
          modifier = Modifier
            .padding(10.dp)
            .clip(CircleShape)
            .testTag("welcome_circle_logo"),
        )
      }

      Spacer(Modifier.height(16.dp))

      Image(
        painter = painterResource(if (glass.isLight) R.drawable.sonva_b else R.drawable.sonva_w),
        contentDescription = stringResource(R.string.app_name),
        contentScale = ContentScale.Fit,
        modifier = Modifier
          .height(34.dp)
          .testTag("welcome_wordmark_logo"),
      )

      Spacer(Modifier.height(10.dp))

      Text(
        text = strings.welcomeBrandTagline,
        style = MaterialTheme.typography.bodyMedium,
        color = glass.textSecondary,
        textAlign = TextAlign.Center,
      )
    }
  }
}

@Composable
private fun WelcomeHeroHeaderCompact() {
  val strings = LocalSonvaStrings.current
  val glass = LocalSonvaGlass.current

  Column(horizontalAlignment = Alignment.CenterHorizontally) {
    Surface(
      shape = RoundedCornerShape(20.dp),
      color = glass.cardFill,
      border = BorderStroke(1.dp, glass.cardBorder),
      modifier = Modifier.size(72.dp),
    ) {
      Image(
        painter = painterResource(R.drawable.circle_logo),
        contentDescription = stringResource(R.string.cd_sonva_logo),
        contentScale = ContentScale.Fit,
        modifier = Modifier
          .padding(8.dp)
          .clip(CircleShape)
          .testTag("welcome_circle_logo"),
      )
    }
    Spacer(Modifier.height(12.dp))
    Image(
      painter = painterResource(if (glass.isLight) R.drawable.sonva_b else R.drawable.sonva_w),
      contentDescription = stringResource(R.string.app_name),
      contentScale = ContentScale.Fit,
      modifier = Modifier
        .height(26.dp)
        .testTag("welcome_wordmark_logo"),
    )
    Spacer(Modifier.height(6.dp))
    Text(
      text = strings.welcomeBrandTagline,
      style = MaterialTheme.typography.bodySmall,
      color = glass.textSecondary,
      textAlign = TextAlign.Center,
    )
  }
}

@Composable
private fun WelcomeFeaturesCard(accent: Color) {
  val strings = LocalSonvaStrings.current
  val glass = LocalSonvaGlass.current
  val features = listOf(
    Icons.Rounded.MusicNote to strings.welcomeFeature1,
    Icons.Rounded.Lyrics to strings.welcomeFeature2,
    Icons.Rounded.GraphicEq to strings.welcomeFeature3,
    Icons.Rounded.ContentCut to strings.welcomeFeature4,
    Icons.Rounded.FavoriteBorder to strings.welcomeFeature5,
  )

  GlassCard(
    shape = RoundedCornerShape(24.dp),
    modifier = Modifier
      .fillMaxWidth()
      .testTag("welcome_features_card"),
  ) {
    Column(
      modifier = Modifier.padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Text(
        text = strings.welcomeAwaitTitle,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        color = glass.textPrimary,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
      )
      features.forEach { (icon, text) ->
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Box(
            modifier = Modifier
              .size(32.dp)
              .clip(RoundedCornerShape(10.dp))
              .background(glass.pillFill)
              .border(1.dp, glass.cardBorder, RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center,
          ) {
            Icon(
              imageVector = icon,
              contentDescription = null,
              tint = accent,
              modifier = Modifier.size(18.dp),
            )
          }
          Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = glass.textSecondary,
            modifier = Modifier.weight(1f),
          )
        }
      }
    }
  }
}

@Composable
private fun WelcomeSetupPane(
  selectedLang: AppLanguage,
  selectedAccentArgb: Long,
  userName: String,
  accent: Color,
  onSelectLanguage: (AppLanguage) -> Unit,
  onSelectAccent: (Long) -> Unit,
  onNameChange: (String) -> Unit,
  onContinue: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Column(
    modifier = modifier
      .verticalScroll(rememberScrollState())
      .padding(horizontal = 24.dp, vertical = 24.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    WelcomeSetupContent(
      selectedLang = selectedLang,
      selectedAccentArgb = selectedAccentArgb,
      userName = userName,
      accent = accent,
      onSelectLanguage = onSelectLanguage,
      onSelectAccent = onSelectAccent,
      onNameChange = onNameChange,
      onContinue = onContinue,
    )
  }
}

@Composable
private fun WelcomeSetupContent(
  selectedLang: AppLanguage,
  selectedAccentArgb: Long,
  userName: String,
  accent: Color,
  onSelectLanguage: (AppLanguage) -> Unit,
  onSelectAccent: (Long) -> Unit,
  onNameChange: (String) -> Unit,
  onContinue: () -> Unit,
) {
  val strings = LocalSonvaStrings.current
  val glass = LocalSonvaGlass.current

  Column(
    modifier = Modifier.fillMaxWidth(),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.Center,
    ) {
      Text(
        text = strings.welcomeHeroHeadline,
        style = MaterialTheme.typography.headlineMedium,
        fontWeight = FontWeight.Bold,
        color = glass.textPrimary,
      )
      Spacer(Modifier.width(8.dp))
      Text(
        text = "Sonva",
        style = MaterialTheme.typography.headlineMedium,
        fontWeight = FontWeight.ExtraBold,
        color = accent,
      )
      Spacer(Modifier.width(8.dp))
      Icon(
        imageVector = Icons.Rounded.Favorite,
        contentDescription = null,
        tint = accent,
        modifier = Modifier.size(24.dp),
      )
    }

    Spacer(Modifier.height(6.dp))

    Text(
      text = strings.welcomeSetupLead,
      style = MaterialTheme.typography.titleSmall,
      color = glass.textPrimary.copy(alpha = 0.90f),
      textAlign = TextAlign.Center,
    )
    Spacer(Modifier.height(4.dp))
    Text(
      text = strings.welcomeSetupSub,
      style = MaterialTheme.typography.bodySmall,
      color = glass.textSecondary,
      textAlign = TextAlign.Center,
    )
  }

  Spacer(Modifier.height(18.dp))

  Column(
    modifier = Modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    // Language Selection Card
    WelcomeGlassSectionCard(
      title = strings.chooseLanguage,
      leadingIcon = Icons.Rounded.Language,
      accent = accent,
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        AppLanguage.entries.forEach { lang ->
          val isSelected = selectedLang == lang
          Surface(
            shape = SonvaActionPillShape,
            color = if (isSelected) accent.copy(alpha = 0.22f) else glass.pillFill,
            border = BorderStroke(
              width = if (isSelected) 1.5.dp else 1.dp,
              color = if (isSelected) accent else glass.cardBorder,
            ),
            onClick = { onSelectLanguage(lang) },
            modifier = Modifier
              .weight(1f)
              .height(48.dp)
              .testTag("welcome_lang_${lang.code}"),
          ) {
            Row(
              modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.Center,
            ) {
              Text(
                text = lang.displayLabel,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                color = glass.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              if (isSelected) {
                Spacer(Modifier.width(8.dp))
                Box(
                  modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(accent),
                  contentAlignment = Alignment.Center,
                ) {
                  Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(14.dp),
                  )
                }
              }
            }
          }
        }
      }
    }

    // Accent Color Selection Card
    WelcomeGlassSectionCard(
      title = strings.choosePreferredColor,
      leadingIcon = Icons.Rounded.Palette,
      accent = accent,
      modifier = Modifier.testTag("welcome_colors_card"),
    ) {
      AccentSwatchRow(
        selectedAccentArgb = selectedAccentArgb,
        onSelectAccent = onSelectAccent,
        tagPrefix = "accent_swatch_",
        useSignedIntTag = true,
        ringBorderColor = glass.cardBorder,
        modifier = Modifier.testTag("welcome_accent_row"),
      )
      Spacer(Modifier.height(10.dp))
      Text(
        text = strings.welcomeColorNote,
        style = MaterialTheme.typography.bodySmall,
        color = glass.textSecondary,
      )
    }

    // User Name Card
    WelcomeGlassSectionCard(
      title = strings.welcomeNameQuestion,
      leadingIcon = Icons.Rounded.Person,
      accent = accent,
    ) {
      OutlinedTextField(
        value = userName,
        onValueChange = onNameChange,
        singleLine = true,
        placeholder = {
          Text(
            text = strings.welcomeNamePlaceholder,
            color = glass.textMuted,
          )
        },
        trailingIcon = {
          Icon(
            imageVector = Icons.Rounded.SentimentSatisfiedAlt,
            contentDescription = null,
            tint = glass.textSecondary,
          )
        },
        shape = RoundedCornerShape(16.dp),
        colors = OutlinedTextFieldDefaults.colors(
          focusedContainerColor = glass.pillFill,
          unfocusedContainerColor = glass.pillFill,
          focusedTextColor = glass.textPrimary,
          unfocusedTextColor = glass.textPrimary,
          focusedBorderColor = accent,
          unfocusedBorderColor = glass.cardBorder,
          cursorColor = accent,
        ),
        modifier = Modifier
          .fillMaxWidth()
          .testTag("welcome_name_input"),
      )
    }

    WelcomeFeaturesCard(accent = accent)
  }

  Spacer(Modifier.height(16.dp))

  // Final CTA: Continue to Sonva
  Button(
    onClick = onContinue,
    shape = RoundedCornerShape(50),
    colors = ButtonDefaults.buttonColors(
      containerColor = accent,
      contentColor = MaterialTheme.colorScheme.onPrimary,
    ),
    modifier = Modifier
      .fillMaxWidth()
      .height(52.dp)
      .shadow(14.dp, RoundedCornerShape(50), ambientColor = accent, spotColor = accent)
      .testTag("welcome_next_button"),
  ) {
    Text(
      text = strings.welcomeContinueBtn,
      style = MaterialTheme.typography.titleMedium,
      fontWeight = FontWeight.Bold,
    )
    Spacer(Modifier.width(8.dp))
    Icon(
      imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
      contentDescription = null,
      modifier = Modifier.size(20.dp),
    )
  }
}

@Composable
private fun WelcomeGlassSectionCard(
  title: String,
  leadingIcon: ImageVector,
  accent: Color,
  modifier: Modifier = Modifier,
  body: @Composable ColumnScope.() -> Unit,
) {
  val glass = LocalSonvaGlass.current

  GlassCard(
    shape = RoundedCornerShape(24.dp),
    modifier = modifier.fillMaxWidth(),
  ) {
    Column(modifier = Modifier.padding(16.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Icon(
          imageVector = leadingIcon,
          contentDescription = null,
          tint = accent,
          modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(10.dp))
        Text(
          text = title,
          style = MaterialTheme.typography.titleSmall,
          fontWeight = FontWeight.SemiBold,
          color = glass.textPrimary,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f),
        )
      }
      Spacer(Modifier.height(12.dp))
      body()
    }
  }
}
