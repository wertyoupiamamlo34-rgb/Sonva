package com.example

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.data.model.AppLanguage
import com.example.data.model.LibraryPreparationState
import com.example.ui.screens.SplashScreen
import com.example.ui.screens.flutterElasticOut
import com.example.ui.screens.generateSplashParticles
import com.example.ui.screens.intervalProgress
import com.example.ui.screens.splashParticleOpacity
import com.example.ui.screens.splashWaveBarFraction
import com.example.ui.theme.SonvaTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SplashScreenRobolectricTest {

  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun `particle generator is deterministic with seed 42 and matches size and opacity bounds`() {
    val first = generateSplashParticles(count = 20, seed = 42)
    val second = generateSplashParticles(count = 20, seed = 42)

    assertEquals(20, first.size)
    assertEquals(first, second)

    first.forEach { p ->
      assertTrue(p.xFraction in 0f..1f)
      assertTrue(p.yFraction in 0f..1f)
      assertTrue("particle size ${p.sizeDp} out of [1, 4]", p.sizeDp in 1f..4f)
      assertTrue(p.delay in 0f..1f)

      for (step in 0..10) {
        val pulse = step / 10f
        val expectedProgress = (pulse + p.delay) % 1.0f
        val expectedOpacity = (sin(expectedProgress * PI).toFloat() * 0.6f).coerceIn(0f, 1f)
        val actualOpacity = splashParticleOpacity(pulse, p.delay)
        assertEquals(expectedOpacity, actualOpacity, 1e-5f)
        assertTrue(actualOpacity in 0f..0.6f)
      }
    }
  }

  @Test
  fun `animation curves and wave bar math match Flutter formulas`() {
    assertEquals(0f, intervalProgress(0f, 0.35f, 1.0f), 1e-6f)
    assertEquals(1f, intervalProgress(1f, 0.35f, 1.0f), 1e-6f)
    assertEquals(0f, flutterElasticOut(0f), 1e-6f)
    assertEquals(1f, flutterElasticOut(1f), 1e-6f)
    // Elastic overshoot peaks above 1.0 around t=0.2
    assertTrue(flutterElasticOut(0.2f) > 1.0f)

    for (waveStep in 0..20) {
      val waveValue = waveStep / 20f
      for (index in 0 until 5) {
        val frac = splashWaveBarFraction(waveValue, index)
        val expected = abs(sin((waveValue + index * 0.15f) * 2.0 * PI).toFloat())
        assertEquals(expected, frac, 1e-5f)
        val heightDp = 8f + frac * 18f
        val alpha = 0.7f + frac * 0.3f
        assertTrue(heightDp in 8f..26f)
        assertTrue(alpha in 0.7f..1.0f)
      }
    }
  }

  @Test
  @Config(qualifiers = "w412dp-h915dp")
  fun `portrait splash matches exact dimensions, order, dynamic year, and zero overlap`() {
    val currentYear = Calendar.getInstance().get(Calendar.YEAR)
    var navigatedGoToWelcome: Boolean? = null

    composeRule.mainClock.autoAdvance = false
    composeRule.setContent {
      SonvaTheme(language = AppLanguage.EN) {
        SplashScreen(
          hasMediaPermission = true,
          welcomeShown = false,
          prepState = LibraryPreparationState(),
          onPermissionResult = {},
          onNavigateNext = { navigatedGoToWelcome = it },
        )
      }
    }

    composeRule.mainClock.advanceTimeByFrame()
    composeRule.mainClock.advanceTimeBy(1900L, ignoreFrameDuration = true)
    composeRule.mainClock.advanceTimeByFrame()
    composeRule.waitForIdle()

    val rootBounds = composeRule.onNodeWithTag("splash_root").getUnclippedBoundsInRoot()
    val circle = composeRule.onNodeWithTag("splash_circle_logo").assertIsDisplayed()
    val wordmark = composeRule.onNodeWithTag("splash_wordmark_logo").assertIsDisplayed()
    val tagline = composeRule.onNodeWithTag("splash_tagline").assertIsDisplayed()
    val waveLoader = composeRule.onNodeWithTag("splash_wave_loader").assertIsDisplayed()
    val preparing = composeRule.onNodeWithTag("splash_preparing").assertIsDisplayed()
    val copyright = composeRule.onNodeWithTag("splash_copyright").assertIsDisplayed()

    composeRule.onNodeWithText("Where Sound Meets Vision").assertIsDisplayed()
    composeRule.onNodeWithText("Preparing your experience...").assertIsDisplayed()
    composeRule.onNodeWithText("© $currentYear SONVA").assertIsDisplayed()

    val circleBounds = circle.getUnclippedBoundsInRoot()
    val wordmarkBounds = wordmark.getUnclippedBoundsInRoot()
    val taglineBounds = tagline.getUnclippedBoundsInRoot()
    val waveBounds = waveLoader.getUnclippedBoundsInRoot()
    val preparingBounds = preparing.getUnclippedBoundsInRoot()
    val copyrightBounds = copyright.getUnclippedBoundsInRoot()

    // Exact logo sizes (110dp circle_logo, 120x~24.9dp sonva_w)
    assertDpClose(110.dp, circleBounds.right - circleBounds.left, 1.dp)
    assertDpClose(110.1.dp, circleBounds.bottom - circleBounds.top, 1.5.dp)
    assertDpClose(120.dp, wordmarkBounds.right - wordmarkBounds.left, 1.dp)
    assertDpClose(24.9.dp, wordmarkBounds.bottom - wordmarkBounds.top, 1.dp)

    // Wave loader 60x30dp and 5 bars 4dp wide
    assertDpClose(60.dp, waveBounds.right - waveBounds.left, 1.dp)
    assertDpClose(30.dp, waveBounds.bottom - waveBounds.top, 1.dp)
    for (i in 0 until 5) {
      val barBounds = composeRule.onNodeWithTag("splash_wave_bar_$i").assertIsDisplayed().getUnclippedBoundsInRoot()
      assertDpClose(4.dp, barBounds.right - barBounds.left, 0.5.dp)
      val barH = (barBounds.bottom - barBounds.top).value
      assertTrue("bar $i height $barH not in [8, 26]", barH in 7.5f..26.5f)
    }

    // Strict non-overlapping top-to-bottom vertical order inside root bounds
    assertTrue(circleBounds.top >= rootBounds.top)
    assertTrue(circleBounds.bottom <= wordmarkBounds.top)
    assertTrue(wordmarkBounds.bottom <= taglineBounds.top)
    assertTrue(taglineBounds.bottom <= waveBounds.top)
    assertTrue(waveBounds.bottom <= preparingBounds.top)
    assertTrue(preparingBounds.bottom <= copyrightBounds.top)
    assertTrue(copyrightBounds.bottom <= rootBounds.bottom)

    // Navigation callback triggered
    assertEquals(true, navigatedGoToWelcome)
  }

  @Test
  @Config(qualifiers = "w360dp-h340dp")
  fun `very short screen enables scrolling without overlapping or clipping`() {
    assertShortOrLandscapeLayoutClean()
  }

  @Test
  @Config(qualifiers = "w800dp-h360dp-land")
  fun `landscape screen enables scrolling without overlapping or clipping`() {
    assertShortOrLandscapeLayoutClean()
  }

  @Test
  @Config(qualifiers = "w412dp-h915dp")
  fun `arabic rtl keeps wave bars left to right and renders splash texts`() {
    composeRule.mainClock.autoAdvance = false
    composeRule.setContent {
      SonvaTheme(language = AppLanguage.AR) {
        SplashScreen(
          hasMediaPermission = true,
          welcomeShown = true,
          prepState = LibraryPreparationState(),
          onPermissionResult = {},
          onNavigateNext = {},
        )
      }
    }

    composeRule.mainClock.advanceTimeBy(1900L)
    composeRule.waitForIdle()

    composeRule.onNodeWithTag("splash_tagline").assertIsDisplayed()
    composeRule.onNodeWithTag("splash_preparing").assertIsDisplayed()
    composeRule.onNodeWithTag("splash_copyright").assertIsDisplayed()

    val barLefts = (0 until 5).map { i ->
      composeRule.onNodeWithTag("splash_wave_bar_$i").assertIsDisplayed().getUnclippedBoundsInRoot().left
    }
    for (i in 0 until 4) {
      assertTrue("bar $i should be left of bar ${i + 1}", barLefts[i] < barLefts[i + 1])
    }
  }

  private fun assertShortOrLandscapeLayoutClean() {
    composeRule.mainClock.autoAdvance = false
    composeRule.setContent {
      SonvaTheme(language = AppLanguage.EN) {
        SplashScreen(
          hasMediaPermission = true,
          welcomeShown = false,
          prepState = LibraryPreparationState(),
          onPermissionResult = {},
          onNavigateNext = {},
        )
      }
    }

    composeRule.mainClock.advanceTimeByFrame()
    composeRule.mainClock.advanceTimeBy(1900L, ignoreFrameDuration = true)
    composeRule.mainClock.advanceTimeByFrame()
    composeRule.waitForIdle()

    val scrollColumn = composeRule.onNodeWithTag("splash_content_column")
    val scrollNode = scrollColumn.fetchSemanticsNode()
    val scrollAxis = scrollNode.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)
    assertTrue(
      "Expected splash_content_column to be vertically scrollable on short/landscape screen",
      scrollAxis != null && scrollAxis.maxValue() > 0f,
    )

    val tags = listOf(
      "splash_circle_logo",
      "splash_wordmark_logo",
      "splash_tagline",
      "splash_wave_loader",
      "splash_preparing",
      "splash_copyright",
    )

    val unclippedBounds = tags.map { tag ->
      composeRule.onNodeWithTag(tag).getUnclippedBoundsInRoot()
    }

    for (i in 0 until unclippedBounds.size - 1) {
      assertTrue(
        "Element ${tags[i]} bottom (${unclippedBounds[i].bottom}) overlaps ${tags[i + 1]} top (${unclippedBounds[i + 1].top})",
        unclippedBounds[i].bottom <= unclippedBounds[i + 1].top,
      )
    }

    tags.forEach { tag ->
      val node: SemanticsNodeInteraction = composeRule.onNodeWithTag(tag)
      var attempts = 0
      while (attempts < 5) {
        val viewportNode = scrollColumn.fetchSemanticsNode()
        val viewportTop = viewportNode.positionInRoot.y
        val viewportBottom = viewportTop + viewportNode.size.height
        val targetNode = node.fetchSemanticsNode()
        val targetTop = targetNode.positionInRoot.y
        val targetBottom = targetTop + targetNode.size.height
        val dy = when {
          targetBottom > viewportBottom -> (targetBottom - viewportBottom) + 8f
          targetTop < viewportTop -> (targetTop - viewportTop) - 8f
          else -> 0f
        }
        if (abs(dy) < 1f) break
        scrollColumn.performSemanticsAction(SemanticsActions.ScrollBy) { action ->
          action(0f, dy)
        }
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.mainClock.advanceTimeBy(1000L, ignoreFrameDuration = true)
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.waitForIdle()
        attempts++
      }
      node.assertIsDisplayed()
      val displayedBounds = node.getUnclippedBoundsInRoot()
      assertTrue(
        "Element $tag has non-positive dimensions: $displayedBounds",
        displayedBounds.right > displayedBounds.left && displayedBounds.bottom > displayedBounds.top,
      )
    }
  }

  private fun assertDpClose(expected: Dp, actual: Dp, tolerance: Dp) {
    val diff = abs(expected.value - actual.value)
    assertTrue(
      "Expected $expected ± $tolerance, got $actual (diff=$diff)",
      diff <= tolerance.value,
    )
  }
}
