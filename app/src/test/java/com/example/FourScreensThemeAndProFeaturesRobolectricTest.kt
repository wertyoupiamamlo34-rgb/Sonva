package com.example

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.example.data.media.AudioTrimmer
import com.example.data.model.AppLanguage
import com.example.data.model.AudioTrack
import com.example.data.model.LyricLine
import com.example.data.model.PlaybackSnapshot
import com.example.data.model.SonvaThemeMode
import com.example.data.model.VideoItem
import com.example.playback.VideoPlaybackSnapshot
import com.example.ui.screens.AudioCutterScreen
import com.example.ui.screens.EditLyricsScreen
import com.example.ui.screens.LyricsScreen
import com.example.ui.screens.MusicPlayerScreen
import com.example.ui.screens.VideoPlayerScreen
import com.example.ui.theme.SonvaTheme
import com.example.ui.viewmodel.LyricsUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.ByteBuffer
import java.nio.ByteOrder

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FourScreensThemeAndProFeaturesRobolectricTest {

  @get:Rule
  val composeRule = createComposeRule()

  private val sampleAudio = AudioTrack(
    id = "track_pro_1",
    uri = "content://media/external/audio/media/99",
    title = "Golden Horizon",
    artist = "Sonva Ensemble",
    album = "Glass Sessions",
    durationMs = 180_000L,
  )

  private val sampleVideo = VideoItem(
    id = "vid_pro_1",
    uri = "content://media/external/video/media/42",
    title = "Concert Reel",
    displayName = "concert_reel.mp4",
    durationMs = 120_000L,
    width = 1920,
    height = 1080,
  )

  @Test
  fun `video player responds to all three theme modes and pro lock speed resize mute controls work`() {
    var themeMode by mutableStateOf(SonvaThemeMode.LIGHT)
    var selectedSpeed by mutableFloatStateOf(1.0f)

    composeRule.setContent {
      SonvaTheme(themeMode = themeMode, language = AppLanguage.EN) {
        VideoPlayerScreen(
          video = sampleVideo,
          videoState = VideoPlaybackSnapshot(
            currentVideo = sampleVideo,
            playing = true,
            positionMs = 30_000L,
            durationMs = 120_000L,
            bufferedPositionMs = 60_000L,
            speed = selectedSpeed,
          ),
          onStartVideo = {},
          onTogglePlayPause = {},
          onSeekTo = {},
          onSeekBy = {},
          onSetSpeed = { selectedSpeed = it },
          onToggleRepeat = {},
          onBack = {},
        )
      }
    }

    for (mode in SonvaThemeMode.entries) {
      themeMode = mode
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("video_player_root").assertIsDisplayed()
      composeRule.onNodeWithTag("video_play_pause_button").assertIsDisplayed()
    }

    // Cycle resize mode Fit -> Fill -> Zoom and toggle mute
    composeRule.onNodeWithTag("video_resize_button").assertIsDisplayed().performClick()
    composeRule.onNodeWithTag("video_mute_button").assertIsDisplayed().performClick()

    // Open speed menu and pick 1.5x
    composeRule.onNodeWithTag("video_speed_button").performClick()
    composeRule.onNodeWithText("1.5x").performClick()
    assertEquals(1.5f, selectedSpeed, 0.01f)

    // Lock screen then unlock via revealed pill
    composeRule.onNodeWithTag("video_lock_button").performClick()
    composeRule.onNodeWithTag("video_unlock_button").assertIsDisplayed().performClick()
    composeRule.onNodeWithTag("video_play_pause_button").assertIsDisplayed()
  }

  @Test
  fun `music player responds to all three theme modes and top options sheet controls speed and sleep timer`() {
    var themeMode by mutableStateOf(SonvaThemeMode.LIGHT)
    var speedSet = 1.0f
    var sleepMinutesSet = 0

    composeRule.setContent {
      SonvaTheme(themeMode = themeMode, language = AppLanguage.EN) {
        MusicPlayerScreen(
          playbackState = PlaybackSnapshot(
            playing = true,
            positionMs = 20_000L,
            durationMs = 180_000L,
            currentIndex = 0,
            currentTrack = sampleAudio,
            queue = listOf(sampleAudio),
            playbackSpeed = 1.0f,
          ),
          lyricsState = LyricsUiState(trackId = sampleAudio.id),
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
          onSetPlaybackSpeed = { speedSet = it },
          onStartSleepTimerMinutes = { sleepMinutesSet = it },
        )
      }
    }

    for (mode in SonvaThemeMode.entries) {
      themeMode = mode
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("music_player_root_${mode.wireName}").assertIsDisplayed()
    }

    composeRule.onNodeWithTag("player_options_pill").performClick()
    composeRule.onNodeWithTag("player_options_sheet").assertIsDisplayed()
    composeRule.onNodeWithTag("player_speed_chip_1.5").performClick()
    assertEquals(1.5f, speedSet, 0.01f)
    composeRule.onNodeWithTag("player_sleep_30m_chip").performClick()
    assertEquals(30, sleepMinutesSet)
  }

  @Test
  fun `lyrics screen adapts across all three theme modes with sync offset and font toggle`() {
    var themeMode by mutableStateOf(SonvaThemeMode.LIGHT)
    val syncedLyrics = LyricsUiState(
      trackId = sampleAudio.id,
      lines = listOf(
        LyricLine(2_000L, "Line one"),
        LyricLine(8_000L, "Line two"),
      ),
    )

    composeRule.setContent {
      SonvaTheme(themeMode = themeMode, language = AppLanguage.EN) {
        LyricsScreen(
          track = sampleAudio,
          playbackState = PlaybackSnapshot(
            playing = true,
            positionMs = 3_000L,
            durationMs = 180_000L,
            currentIndex = 0,
            currentTrack = sampleAudio,
          ),
          lyricsState = syncedLyrics,
          onFetchOnline = {},
          onSeekTo = {},
          onOpenEdit = {},
          onBack = {},
        )
      }
    }

    for (mode in SonvaThemeMode.entries) {
      themeMode = mode
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("lyrics_screen_root_${mode.wireName}").assertIsDisplayed()
    }

    composeRule.onNodeWithTag("lyrics_format_badge").assertIsDisplayed()
    composeRule.onNodeWithTag("lyrics_offset_plus_btn").performClick()
    composeRule.onNodeWithText("+0.5s").assertIsDisplayed()
    composeRule.onNodeWithTag("lyrics_font_size_btn").performClick()
    composeRule.onNodeWithText("L").assertIsDisplayed()
  }

  @Test
  fun `edit lyrics inserts LRC timestamp and requires clear confirmation`() {
    var savedText = ""
    var cleared = false

    composeRule.setContent {
      SonvaTheme(themeMode = SonvaThemeMode.COLORFUL, language = AppLanguage.EN) {
        EditLyricsScreen(
          track = sampleAudio,
          initialRawText = "Hello skyline",
          onSave = { _, txt -> savedText = txt },
          onClear = { cleared = true },
          onBack = {},
          currentPositionMs = 12_340L,
        )
      }
    }

    composeRule.onNodeWithTag("edit_lyrics_insert_ts_btn").performClick()
    composeRule.onNodeWithTag("edit_lyrics_save_btn").performClick()
    assertTrue("Expected inserted [00:12.34] timestamp in '$savedText'", savedText.startsWith("[00:12.34] "))

    composeRule.onNodeWithTag("edit_lyrics_clear_btn").performClick()
    composeRule.onNodeWithTag("confirm_clear_lyrics_btn").assertIsDisplayed().performClick()
    assertTrue("Expected clear callback after confirmation", cleared)
  }

  @Test
  fun `audio cutter adapts across all three theme modes and supports zoom fade loop and boundary steppers`() {
    var themeMode by mutableStateOf(SonvaThemeMode.LIGHT)

    composeRule.setContent {
      SonvaTheme(themeMode = themeMode, language = AppLanguage.EN) {
        AudioCutterScreen(
          track = sampleAudio,
          onBack = {},
        )
      }
    }

    for (mode in SonvaThemeMode.entries) {
      themeMode = mode
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("cutter_screen_root_${mode.wireName}").assertIsDisplayed()
    }

    composeRule.onNodeWithTag("cutter_zoom_btn").performClick()
    composeRule.onNodeWithText("2x").assertIsDisplayed()

    composeRule.onNodeWithTag("cutter_start_plus_btn").performClick()
    composeRule.onNodeWithTag("cutter_end_minus_btn").performClick()

    composeRule.onNodeWithTag("cutter_loop_btn").performScrollTo().performClick()
    composeRule.onNodeWithTag("cutter_fade_in_btn").performScrollTo().performClick()
    composeRule.onNodeWithTag("cutter_fade_out_btn").performScrollTo().performClick()
    composeRule.onNodeWithTag("cutter_preset_30s_btn").performScrollTo().performClick()
    composeRule.onNodeWithTag("cutter_reset_btn").performScrollTo().performClick()

    // Full duration restored after reset
    composeRule.onNodeWithText("00:00.0 - 03:00.0").assertIsDisplayed()
  }

  @Test
  fun `AudioTrimmer applyPcm16Fade shapes fade-in middle unity and fade-out envelope accurately`() {
    val sampleRate = 10_000
    val totalFrames = 10_000L // 1.0s mono clip
    val pcm = ByteArray(totalFrames.toInt() * 2)
    val bb = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN)
    for (i in 0 until totalFrames.toInt()) {
      bb.putShort(10_000.toShort())
    }

    AudioTrimmer.applyPcm16Fade(
      pcm = pcm,
      channels = 1,
      sampleRate = sampleRate,
      priorFrames = 0L,
      totalClipFrames = totalFrames,
      fadeInMs = 200L, // first 2000 frames
      fadeOutMs = 200L, // last 2000 frames
    )

    val out = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN)
    val firstSample = out.getShort(0).toInt()
    val midSample = out.getShort(5000 * 2).toInt()
    val lastSample = out.getShort((totalFrames.toInt() - 1) * 2).toInt()

    assertEquals(0, firstSample)
    assertEquals(10_000, midSample)
    assertEquals(0, lastSample)
  }
}
