package com.example

import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.example.data.model.AppLanguage
import com.example.data.model.LibraryPreparationState
import com.example.data.model.SonvaThemeMode
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.WelcomeScreen
import com.example.ui.theme.SonvaAccentPalette
import com.example.ui.theme.SonvaTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WelcomeAndSettingsColorSwatchRobolectricTest {

  @get:Rule
  val composeRule = createComposeRule()

  @Test
  @Config(qualifiers = "w320dp-h640dp")
  fun `welcome screen removes step numbers and keeps all color swatches unclipped on narrow phone`() {
    var selectedAccent = 0xFFFF9D2EL

    composeRule.setContent {
      SonvaTheme(language = AppLanguage.AR, accentColorArgb = selectedAccent) {
        WelcomeScreen(
          initialLanguage = AppLanguage.AR,
          initialName = "",
          initialAccentArgb = selectedAccent,
          prepState = LibraryPreparationState(),
          onLanguagePreviewChange = {},
          onAccentPreviewChange = { selectedAccent = it },
          onComplete = { _, _, _ -> },
        )
      }
    }

    composeRule.waitForIdle()

    // Step numbers should not exist anywhere on the Welcome screen
    composeRule.onNodeWithText("1").assertDoesNotExist()
    composeRule.onNodeWithText("2").assertDoesNotExist()
    composeRule.onNodeWithText("3").assertDoesNotExist()

    val colorsCard = composeRule.onNodeWithTag("welcome_colors_card").performScrollTo()
    colorsCard.assertIsDisplayed()
    val cardBounds = colorsCard.getUnclippedBoundsInRoot()

    val firstBounds = composeRule.onNodeWithTag("accent_swatch_${SonvaAccentPalette.first().toArgb()}")
      .getUnclippedBoundsInRoot()

    SonvaAccentPalette.forEach { color ->
      val node = composeRule.onNodeWithTag("accent_swatch_${color.toArgb()}")
      node.assertIsDisplayed()
      val bounds = node.getUnclippedBoundsInRoot()
      assertTrue(
        "Swatch ${color.toArgb()} should stay on a single row (top=${bounds.top} vs firstTop=${firstBounds.top})",
        abs((bounds.top - firstBounds.top).value) < 1f,
      )
      assertTrue(
        "Swatch ${color.toArgb()} left (${bounds.left}) should stay inside card left (${cardBounds.left})",
        bounds.left >= cardBounds.left - 1.dp,
      )
      assertTrue(
        "Swatch ${color.toArgb()} right (${bounds.right}) should stay inside card right (${cardBounds.right})",
        bounds.right <= cardBounds.right + 1.dp,
      )
    }

    // Tapping a swatch updates the selected accent color
    val tealColor = SonvaAccentPalette[2]
    val tealExpected = tealColor.toArgb().toLong() and 0xFFFFFFFFL
    composeRule.onNodeWithTag("accent_swatch_${tealColor.toArgb()}").performClick()
    assertEquals(tealExpected, selectedAccent)
  }

  @Test
  @Config(qualifiers = "w320dp-h640dp")
  fun `settings accent colors fit on one row unclipped on narrow 320dp phone`() {
    var selectedAccent = 0xFFFF9D2EL

    composeRule.setContent {
      SonvaTheme(themeMode = SonvaThemeMode.DARK, language = AppLanguage.AR, accentColorArgb = selectedAccent) {
        SettingsScreen(
          userName = "Tariq",
          language = AppLanguage.AR,
          themeMode = SonvaThemeMode.DARK,
          onSetUserName = {},
          onSetLanguage = {},
          onSetThemeMode = {},
          onOpenBackgroundEditor = {},
          onOpenNotificationSettings = {},
          onBack = {},
          accentColorArgb = selectedAccent,
          onSelectAccentColor = { selectedAccent = it },
        )
      }
    }

    composeRule.waitForIdle()
    val colorsCard = composeRule.onNodeWithTag("settings_colors_card").performScrollTo()
    colorsCard.assertIsDisplayed()
    val cardBounds = colorsCard.getUnclippedBoundsInRoot()

    val firstArgb = SonvaAccentPalette.first().toArgb().toLong() and 0xFFFFFFFFL
    val firstBounds = composeRule.onNodeWithTag("settings_accent_$firstArgb").getUnclippedBoundsInRoot()

    SonvaAccentPalette.forEach { color ->
      val argb = color.toArgb().toLong() and 0xFFFFFFFFL
      val node = composeRule.onNodeWithTag("settings_accent_$argb")
      node.assertIsDisplayed()
      val bounds = node.getUnclippedBoundsInRoot()
      assertTrue(
        "Settings swatch $argb should stay on a single row",
        abs((bounds.top - firstBounds.top).value) < 1f,
      )
      assertTrue(
        "Settings swatch $argb left (${bounds.left}) should stay inside card left (${cardBounds.left})",
        bounds.left >= cardBounds.left - 1.dp,
      )
      assertTrue(
        "Settings swatch $argb right (${bounds.right}) should stay inside card right (${cardBounds.right})",
        bounds.right <= cardBounds.right + 1.dp,
      )
    }
  }

  @Test
  @Config(qualifiers = "w220dp-h640dp")
  fun `settings accent colors stay single-row and horizontally scrollable on ultra-narrow screen`() {
    var selectedAccent = 0xFFFF9D2EL

    composeRule.setContent {
      SonvaTheme(themeMode = SonvaThemeMode.COLORFUL, language = AppLanguage.EN, accentColorArgb = selectedAccent) {
        SettingsScreen(
          userName = "Tariq",
          language = AppLanguage.EN,
          themeMode = SonvaThemeMode.COLORFUL,
          onSetUserName = {},
          onSetLanguage = {},
          onSetThemeMode = {},
          onOpenBackgroundEditor = {},
          onOpenNotificationSettings = {},
          onBack = {},
          accentColorArgb = selectedAccent,
          onSelectAccentColor = { selectedAccent = it },
        )
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("settings_colors_card").performScrollTo().assertIsDisplayed()

    val firstArgb = SonvaAccentPalette.first().toArgb().toLong() and 0xFFFFFFFFL
    val firstBounds = composeRule.onNodeWithTag("settings_accent_$firstArgb").getUnclippedBoundsInRoot()

    // Verify all swatches remain on the same single row and last swatch is reachable via horizontal scroll
    SonvaAccentPalette.forEach { color ->
      val argb = color.toArgb().toLong() and 0xFFFFFFFFL
      val bounds = composeRule.onNodeWithTag("settings_accent_$argb").getUnclippedBoundsInRoot()
      assertTrue(
        "Ultra-narrow swatch $argb should stay on a single row",
        abs((bounds.top - firstBounds.top).value) < 1f,
      )
    }

    val lastArgb = SonvaAccentPalette.last().toArgb().toLong() and 0xFFFFFFFFL
    composeRule.onNodeWithTag("settings_accent_$lastArgb").performScrollTo().performClick()
    assertEquals(lastArgb, selectedAccent)
  }

  @Test
  fun `welcome screen follows default dark theme and adapts cleanly to light theme`() {
    val mode = androidx.compose.runtime.mutableStateOf(SonvaThemeMode.DARK)
    var observedGlassTheme: SonvaThemeMode? = null

    composeRule.setContent {
      SonvaTheme(themeMode = mode.value, language = AppLanguage.AR) {
        WelcomeScreen(
          initialLanguage = AppLanguage.AR,
          initialName = "",
          initialAccentArgb = 0xFFFF9D2EL,
          prepState = LibraryPreparationState(),
          onLanguagePreviewChange = {},
          onAccentPreviewChange = {},
          onComplete = { _, _, _ -> },
        )
        observedGlassTheme = com.example.ui.theme.LocalSonvaGlass.current.themeMode
      }
    }

    composeRule.waitForIdle()
    assertEquals(SonvaThemeMode.DARK, observedGlassTheme)
    composeRule.onNodeWithTag("welcome_screen_root").assertIsDisplayed()
    composeRule.onNodeWithTag("welcome_wordmark_logo").assertIsDisplayed()

    mode.value = SonvaThemeMode.LIGHT
    composeRule.waitForIdle()
    assertEquals(SonvaThemeMode.LIGHT, observedGlassTheme)
    composeRule.onNodeWithTag("welcome_screen_root").assertIsDisplayed()
    composeRule.onNodeWithTag("welcome_wordmark_logo").assertIsDisplayed()
  }
}
