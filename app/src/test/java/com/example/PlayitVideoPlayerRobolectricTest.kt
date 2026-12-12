package com.example

import android.content.Context
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.AppLanguage
import com.example.data.model.SonvaThemeMode
import com.example.data.model.VideoItem
import com.example.playback.VideoAudioTrackOption
import com.example.playback.VideoMediaDetails
import com.example.playback.VideoPlaybackEngine
import com.example.playback.VideoPlaybackSnapshot
import com.example.playback.VideoSubtitleTrackOption
import com.example.ui.screens.VideoPlayerScreen
import com.example.ui.theme.SonvaTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PlayitVideoPlayerRobolectricTest {

  @get:Rule
  val composeRule = createComposeRule()

  private lateinit var context: Context

  private val queue = listOf(
    VideoItem(
      id = "vid_1",
      uri = "content://media/external/video/media/101",
      title = "Ocean Intro",
      displayName = "ocean.mp4",
      durationMs = 90_000L,
      width = 1920,
      height = 1080,
    ),
    VideoItem(
      id = "vid_2",
      uri = "content://media/external/video/media/102",
      title = "City Timelapse",
      displayName = "city.mp4",
      durationMs = 150_000L,
      width = 3840,
      height = 2160,
    ),
    VideoItem(
      id = "vid_3",
      uri = "content://media/external/video/media/103",
      title = "Sunset Finale",
      displayName = "sunset.mp4",
      durationMs = 60_000L,
      width = 1280,
      height = 720,
    ),
  )

  @Before
  fun setUp() {
    context = ApplicationProvider.getApplicationContext()
    VideoPlaybackEngine.stopAndReleaseSession(context)
  }

  @After
  fun tearDown() {
    VideoPlaybackEngine.stopAndReleaseSession(context)
  }

  @Test
  fun `VideoPlaybackEngine supports queue navigation, temp 2x boost, A-B loop, and sleep timer`() {
    VideoPlaybackEngine.openAndPlay(context, queue[0], queue)
    var snap = VideoPlaybackEngine.state.value
    assertEquals("vid_1", snap.currentVideo?.id)
    assertEquals(0, snap.currentIndex)
    assertFalse(snap.hasPrevious)
    assertTrue(snap.hasNext)

    assertTrue(VideoPlaybackEngine.playNextVideo())
    snap = VideoPlaybackEngine.state.value
    assertEquals("vid_2", snap.currentVideo?.id)
    assertEquals(1, snap.currentIndex)
    assertTrue(snap.hasPrevious)
    assertTrue(snap.hasNext)

    assertTrue(VideoPlaybackEngine.playQueueIndex(2))
    snap = VideoPlaybackEngine.state.value
    assertEquals("vid_3", snap.currentVideo?.id)
    assertFalse(snap.hasNext)

    assertTrue(VideoPlaybackEngine.playPreviousVideo())
    assertEquals("vid_2", VideoPlaybackEngine.state.value.currentVideo?.id)

    // Speed & Temporary 2x hold
    VideoPlaybackEngine.setSpeed(1.25f)
    assertEquals(1.25f, VideoPlaybackEngine.state.value.speed, 0.01f)
    assertFalse(VideoPlaybackEngine.state.value.isTemporarySpeedBoost)

    VideoPlaybackEngine.beginTemporarySpeedBoost(2.0f)
    assertEquals(2.0f, VideoPlaybackEngine.state.value.speed, 0.01f)
    assertTrue(VideoPlaybackEngine.state.value.isTemporarySpeedBoost)

    VideoPlaybackEngine.endTemporarySpeedBoost()
    assertEquals(1.25f, VideoPlaybackEngine.state.value.speed, 0.01f)
    assertFalse(VideoPlaybackEngine.state.value.isTemporarySpeedBoost)

    // A-B loop & Sleep Timer & Boost
    VideoPlaybackEngine.setAbLoopPointA(10_000L)
    VideoPlaybackEngine.setAbLoopPointB(25_000L)
    assertEquals(10_000L, VideoPlaybackEngine.state.value.abLoopStartMs)
    assertEquals(25_000L, VideoPlaybackEngine.state.value.abLoopEndMs)
    VideoPlaybackEngine.clearAbLoop()
    assertEquals(null, VideoPlaybackEngine.state.value.abLoopStartMs)

    VideoPlaybackEngine.startSleepTimer(15)
    assertTrue(VideoPlaybackEngine.state.value.sleepTimerRemainingMs > 0L)
    VideoPlaybackEngine.cancelSleepTimer()
    assertEquals(0L, VideoPlaybackEngine.state.value.sleepTimerRemainingMs)

    VideoPlaybackEngine.setAudioBoostPercent(65)
    assertEquals(65, VideoPlaybackEngine.state.value.audioBoostPercent)
  }

  @Test
  fun `VideoPlayerScreen renders PLAYit pro sheets, queue navigation, tracks, and tools`() {
    var nextClicked = false
    var prevClicked = false
    var pickedQueueIndex = -1
    var selectedAudioGroup = -1
    var disabledSubs = false
    var pointASet = false
    var sleepMins = -1

    val richSnapshot = VideoPlaybackSnapshot(
      currentVideo = queue[1],
      playing = true,
      positionMs = 35_000L,
      durationMs = 150_000L,
      bufferedPositionMs = 90_000L,
      speed = 1.0f,
      isTemporarySpeedBoost = true,
      queue = queue,
      currentIndex = 1,
      audioTracks = listOf(
        VideoAudioTrackOption(0, 0, "English • Stereo", "en", 2, 48000, selected = true),
        VideoAudioTrackOption(1, 0, "Arabic • 5.1", "ar", 6, 48000, selected = false),
      ),
      subtitleTracks = listOf(
        VideoSubtitleTrackOption(2, 0, "Arabic", "ar", selected = true),
      ),
      mediaDetails = VideoMediaDetails(
        width = 3840,
        height = 2160,
        frameRate = 60f,
        videoCodec = "hevc",
        audioCodec = "aac",
      ),
    )

    composeRule.setContent {
      SonvaTheme(themeMode = SonvaThemeMode.DARK, language = AppLanguage.EN) {
        VideoPlayerScreen(
          video = queue[1],
          videoState = richSnapshot,
          onStartVideo = {},
          onTogglePlayPause = {},
          onSeekTo = {},
          onSeekBy = {},
          onSetSpeed = {},
          onToggleRepeat = {},
          onBack = {},
          onNextVideo = { nextClicked = true },
          onPreviousVideo = { prevClicked = true },
          onPlayQueueIndex = { pickedQueueIndex = it },
          onSelectAudioTrack = { g, _ -> selectedAudioGroup = g },
          onDisableSubtitles = { disabledSubs = true },
          onSetPointA = { pointASet = true },
          onStartSleepTimer = { sleepMins = it },
          fromHiddenVault = false,
        )
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("video_temp_boost_badge").assertIsDisplayed()
    composeRule.onNodeWithTag("video_background_play_button").assertIsDisplayed()
    composeRule.onNodeWithTag("video_pip_button").assertIsDisplayed()
    composeRule.onNodeWithTag("video_repeat_button").assertIsDisplayed()
    composeRule.onNodeWithTag("video_seek_thumb", useUnmergedTree = true).assertIsDisplayed()
    composeRule.onNodeWithTag("video_seek_track", useUnmergedTree = true).assertIsDisplayed()
    composeRule.onNodeWithTag("video_next_button").assertIsDisplayed().performClick()
    composeRule.onNodeWithTag("video_prev_button").assertIsDisplayed().performClick()
    assertTrue(nextClicked)
    assertTrue(prevClicked)

    // Tracks Sheet
    composeRule.onNodeWithTag("video_tracks_button").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("video_tracks_sheet").assertIsDisplayed()
    composeRule.onNodeWithTag("video_audio_track_1").performClick()
    assertEquals(1, selectedAudioGroup)

    composeRule.onNodeWithTag("video_tracks_button").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("video_subtitles_off").performClick()
    assertTrue(disabledSubs)

    // Queue Sheet
    composeRule.onNodeWithTag("video_queue_button").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("video_queue_sheet").assertIsDisplayed()
    composeRule.onNodeWithTag("video_queue_item_thumb_0", useUnmergedTree = true).assertIsDisplayed()
    composeRule.onNodeWithTag("video_queue_item_thumb_1", useUnmergedTree = true).assertIsDisplayed()
    composeRule.onNodeWithTag("video_queue_item_2").performScrollTo()
    composeRule.onNodeWithTag("video_queue_item_thumb_2", useUnmergedTree = true).assertIsDisplayed()
    composeRule.onNodeWithTag("video_queue_item_2").performClick()
    assertEquals(2, pickedQueueIndex)
    composeRule.waitForIdle()

    // Pro Tools Sheet
    composeRule.onNodeWithTag("video_more_button").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("video_pro_tools_sheet").assertIsDisplayed()
    composeRule.onNodeWithTag("video_night_mode_toggle").performScrollTo().performClick()
    composeRule.onNodeWithTag("video_mirror_toggle").performScrollTo().performClick()
    composeRule.onNodeWithTag("video_ab_set_a").performScrollTo().performClick()
    assertTrue(pointASet)
    composeRule.onNodeWithTag("video_sleep_15m").performScrollTo().performClick()
    assertEquals(15, sleepMins)
  }

  @Test
  fun `VideoPlayerScreen hides background play and PiP controls for hidden vault videos`() {
    composeRule.setContent {
      SonvaTheme(themeMode = SonvaThemeMode.COLORFUL, language = AppLanguage.AR) {
        VideoPlayerScreen(
          video = queue[0],
          videoState = VideoPlaybackSnapshot(currentVideo = queue[0], playing = true),
          onStartVideo = {},
          onTogglePlayPause = {},
          onSeekTo = {},
          onSeekBy = {},
          onSetSpeed = {},
          onToggleRepeat = {},
          onBack = {},
          fromHiddenVault = true,
        )
      }
    }

    composeRule.waitForIdle()
    composeRule.onAllNodesWithTag("video_background_play_button").assertCountEquals(0)
    composeRule.onAllNodesWithTag("video_pip_button").assertCountEquals(0)
  }
}
