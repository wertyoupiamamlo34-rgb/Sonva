package com.example

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import com.example.data.model.AppLanguage
import com.example.data.model.AudioTrack
import com.example.data.model.LyricLine
import com.example.data.model.PlaybackSnapshot
import com.example.ui.components.LocalMiniPlayerMorphState
import com.example.ui.components.MiniPlayer
import com.example.ui.components.MiniPlayerMorphState
import com.example.ui.components.SonvaMorphPlayerOverlay
import com.example.ui.components.rememberMiniPlayerMorphState
import com.example.ui.screens.MusicPlayerScreen
import com.example.ui.theme.SonvaTheme
import com.example.ui.viewmodel.LyricsUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MiniPlayerMorphRobolectricTest {

  @get:Rule
  val composeRule = createComposeRule()

  private fun sampleTrack() = AudioTrack(
    id = "t1",
    uri = "content://media/external/audio/media/1",
    title = "Aurora Night",
    artist = "Sonva",
    album = "Echoes",
    durationMs = 210_000L,
  )

  private fun sampleSnapshot() = PlaybackSnapshot(
    playing = true,
    positionMs = 42_000L,
    durationMs = 210_000L,
    currentIndex = 0,
    currentTrack = sampleTrack(),
    queue = listOf(sampleTrack()),
  )

  private fun sampleLyrics() = LyricsUiState(
    trackId = "t1",
    lines = listOf(
      LyricLine(0L, "Line one"),
      LyricLine(12_000L, "Line two"),
    ),
  )

  @Test
  @Config(qualifiers = "w411dp-h915dp")
  fun `tapping MiniPlayer morphs continuously into full player and close collapses back`() {
    lateinit var morphState: MiniPlayerMorphState

    composeRule.setContent {
      SonvaTheme(language = AppLanguage.AR) {
        morphState = rememberMiniPlayerMorphState()
        CompositionLocalProvider(LocalMiniPlayerMorphState provides morphState) {
          Box(modifier = Modifier.fillMaxSize()) {
            MiniPlayer(
              playbackState = sampleSnapshot(),
              onOpenPlayer = { morphState.expand() },
              onPlayPause = {},
              onNext = {},
              onPrevious = {},
              modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 8.dp, vertical = 12.dp),
            )
            SonvaMorphPlayerOverlay(
              morphState = morphState,
              playbackState = sampleSnapshot(),
              lyricsState = sampleLyrics(),
              customPlaylistNames = emptyList(),
              customPlaylists = emptyList(),
              favoriteCount = 0,
              onPlayPause = {},
              onNext = {},
              onPrevious = {},
              onSeekTo = {},
              onToggleFavorite = {},
              onToggleShuffle = {},
              onCycleRepeat = {},
              onJumpToQueueIndex = {},
              onAddTrackToPlaylist = { _, _ -> },
              onCreatePlaylist = {},
              onCreatePlaylistWithTrack = { _, _ -> },
              onOpenLyrics = {},
              onOpenEqualizer = {},
              onOpenCutter = {},
              onSetPlaybackSpeed = {},
              onStartSleepTimerMinutes = {},
              onSetSleepTimerEndOfTrack = {},
              onCancelSleepTimer = {},
            )
          }
        }
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("mini_player_bar").assertIsDisplayed()
    composeRule.onNodeWithTag("mini_player_morph_overlay").assertDoesNotExist()

    // Pause clock to inspect mid-expansion shared artwork
    composeRule.mainClock.autoAdvance = false
    composeRule.onNodeWithTag("mini_player_bar").performClick()
    composeRule.mainClock.advanceTimeBy(120L)
    composeRule.waitForIdle()

    assertTrue(morphState.isActive)
    assertTrue("Expected intermediate morph progress (was ${morphState.progress})", morphState.progress in 0.05f..0.99f)
    composeRule.onNodeWithTag("mini_player_morph_overlay").assertIsDisplayed()
    composeRule.onNodeWithTag("morph_shared_artwork").assertIsDisplayed()

    val midArtBounds = composeRule.onNodeWithTag("morph_shared_artwork").fetchSemanticsNode().boundsInRoot
    assertTrue("Shared artwork should remain inside screen horizontally in AR RTL: $midArtBounds", midArtBounds.left >= 0f)

    // Finish expansion animation -> full player settled
    composeRule.mainClock.autoAdvance = true
    composeRule.waitForIdle()
    assertEquals(1f, morphState.progress, 0.01f)
    composeRule.onNodeWithTag("morph_shared_artwork").assertDoesNotExist()
    composeRule.onNodeWithTag("player_portrait_layout").assertIsDisplayed()
    composeRule.onNodeWithTag("player_close_button").assertIsDisplayed()

    // Tap close -> morphs back down to MiniPlayer
    composeRule.onNodeWithTag("player_close_button").performClick()
    composeRule.waitForIdle()
    assertFalse(morphState.isActive)
    assertEquals(0f, morphState.progress, 0.01f)
    composeRule.onNodeWithTag("mini_player_morph_overlay").assertDoesNotExist()
    composeRule.onNodeWithTag("mini_player_bar").assertIsDisplayed()
  }

  @Test
  @Config(qualifiers = "w411dp-h915dp")
  fun `swiping up on MiniPlayer expands and swiping down collapses smoothly`() {
    lateinit var morphState: MiniPlayerMorphState

    composeRule.setContent {
      SonvaTheme(language = AppLanguage.EN) {
        morphState = rememberMiniPlayerMorphState()
        CompositionLocalProvider(LocalMiniPlayerMorphState provides morphState) {
          Box(modifier = Modifier.fillMaxSize()) {
            MiniPlayer(
              playbackState = sampleSnapshot(),
              onOpenPlayer = { morphState.expand() },
              onPlayPause = {},
              onNext = {},
              onPrevious = {},
              modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 8.dp, vertical = 12.dp),
            )
            SonvaMorphPlayerOverlay(
              morphState = morphState,
              playbackState = sampleSnapshot(),
              lyricsState = sampleLyrics(),
              customPlaylistNames = emptyList(),
              customPlaylists = emptyList(),
              favoriteCount = 0,
              onPlayPause = {},
              onNext = {},
              onPrevious = {},
              onSeekTo = {},
              onToggleFavorite = {},
              onToggleShuffle = {},
              onCycleRepeat = {},
              onJumpToQueueIndex = {},
              onAddTrackToPlaylist = { _, _ -> },
              onCreatePlaylist = {},
              onCreatePlaylistWithTrack = { _, _ -> },
              onOpenLyrics = {},
              onOpenEqualizer = {},
              onOpenCutter = {},
              onSetPlaybackSpeed = {},
              onStartSleepTimerMinutes = {},
              onSetSleepTimerEndOfTrack = {},
              onCancelSleepTimer = {},
            )
          }
        }
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("mini_player_bar").performTouchInput {
      swipeUp(startY = centerY, endY = top - 240f, durationMillis = 180L)
    }
    composeRule.waitForIdle()
    assertTrue("Swipe up should expand player (progress=${morphState.progress})", morphState.progress > 0.98f)
    composeRule.onNodeWithTag("music_player_root_dark").assertIsDisplayed()

    // Swiping down on settled full player triggers collapse morph back to MiniPlayer
    composeRule.onNodeWithTag("music_player_root_dark").performTouchInput {
      swipeDown(startY = height * 0.25f, endY = height * 0.85f, durationMillis = 180L)
    }
    composeRule.waitForIdle()
    assertFalse(morphState.isActive)
    assertEquals(0f, morphState.progress, 0.01f)
  }

  @Test
  @Config(qualifiers = "w411dp-h915dp")
  fun `artwork settles cleanly before full player chrome finishes revealing`() {
    var progress by mutableFloatStateOf(0.40f)
    var reportedArtBounds by mutableStateOf<Rect?>(null)

    composeRule.setContent {
      SonvaTheme(language = AppLanguage.EN) {
        MusicPlayerScreen(
          playbackState = sampleSnapshot(),
          lyricsState = sampleLyrics(),
          customPlaylistNames = emptyList(),
          onClose = {},
          onPlayPause = {},
          onNext = {},
          onPrevious = {},
          onSeekTo = {},
          onToggleFavorite = {},
          onToggleShuffle = {},
          onCycleRepeat = {},
          onJumpToQueueIndex = {},
          onAddTrackToPlaylist = { _, _ -> },
          onCreatePlaylist = {},
          onOpenLyrics = {},
          onOpenEqualizer = {},
          onOpenCutter = {},
          morphProgress = progress,
          isMorphControlled = true,
          onArtworkBoundsChanged = { reportedArtBounds = it },
        )
      }
    }

    composeRule.waitForIdle()
    assertTrue("Portrait artwork bounds must be reported for morph landing", (reportedArtBounds?.width ?: 0f) > 200f)

    // At 0.40, chrome is hidden while artwork morphs toward destination; advancing to 1.0 reveals full chrome
    progress = 1.0f
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("player_close_button").assertIsDisplayed()
    composeRule.onNodeWithTag("player_lyric_preview_pill").assertIsDisplayed()
    composeRule.onNodeWithTag("player_play_pause_button").assertIsDisplayed()
  }
}
