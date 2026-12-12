package com.example

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import com.example.data.model.AppLanguage
import com.example.data.model.AudioTrack
import com.example.data.model.LibraryPreparationState
import com.example.data.model.PlaybackSnapshot
import com.example.data.model.PlaylistSummary
import com.example.data.model.QueueSource
import com.example.data.model.SonvaThemeMode
import com.example.data.model.TrackSortOrder
import com.example.ui.components.ConcavePlayPauseSpecKey
import com.example.ui.components.SonvaActionPillCornerRadius
import com.example.ui.components.SonvaBevelGlassStyle
import com.example.ui.components.rememberSonvaBevelGlassStyle
import com.example.ui.screens.MusicLibraryScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.WelcomeScreen
import com.example.ui.theme.SonvaTheme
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
class SonvaUiRobolectricTest {

  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun `welcome onboarding captures language, display name, and finishes`() {
    var completedName = ""
    var completedLang = AppLanguage.AR

    composeRule.setContent {
      SonvaTheme(language = AppLanguage.EN) {
        WelcomeScreen(
          initialLanguage = AppLanguage.EN,
          initialName = "",
          initialAccentArgb = 0xFFFF9D2EL,
          prepState = LibraryPreparationState(audioCount = 12, videoCount = 4),
          onLanguagePreviewChange = {},
          onAccentPreviewChange = {},
          onComplete = { name, lang, _ ->
            completedName = name
            completedLang = lang
          },
        )
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("welcome_circle_logo").assertIsDisplayed()
    composeRule.onNodeWithTag("welcome_wordmark_logo").assertIsDisplayed()

    composeRule.onNodeWithTag("welcome_lang_en").performScrollTo().performClick()
    composeRule.waitForIdle()

    composeRule.onNodeWithTag("welcome_name_input").performScrollTo().performTextInput("Tariq")
    composeRule.waitForIdle()

    composeRule.onNodeWithTag("welcome_grant_permission_button").assertDoesNotExist()
    composeRule.onNodeWithText("Grant required permissions").assertDoesNotExist()
    composeRule.onNodeWithText("Once granted, Sonva will scan your library and prepare everything in the background").assertDoesNotExist()

    composeRule.onAllNodesWithTag("welcome_features_card").assertCountEquals(1)
    val featuresNode = composeRule.onNodeWithTag("welcome_features_card").performScrollTo()
    featuresNode.assertIsDisplayed()
    val nextNode = composeRule.onNodeWithTag("welcome_next_button").performScrollTo()
    val nameBounds = composeRule.onNodeWithTag("welcome_name_input").getUnclippedBoundsInRoot()
    val featuresBounds = featuresNode.getUnclippedBoundsInRoot()
    val nextBounds = nextNode.getUnclippedBoundsInRoot()
    assertTrue("Expected nameBounds.bottom (${nameBounds.bottom}) <= featuresBounds.top (${featuresBounds.top})", nameBounds.bottom <= featuresBounds.top)
    assertTrue("Expected featuresBounds.bottom (${featuresBounds.bottom}) <= nextBounds.top (${nextBounds.top})", featuresBounds.bottom <= nextBounds.top)

    nextNode.performClick()
    composeRule.waitForIdle()

    assertEquals("Tariq", completedName)
    assertEquals(AppLanguage.EN, completedLang)
  }

  @Test
  @Config(qualifiers = "w840dp-h600dp")
  fun `welcome wide layout renders features card once after name input without permission card`() {
    composeRule.setContent {
      SonvaTheme(language = AppLanguage.EN) {
        WelcomeScreen(
          initialLanguage = AppLanguage.EN,
          initialName = "",
          initialAccentArgb = 0xFFFF9D2EL,
          prepState = LibraryPreparationState(audioCount = 12, videoCount = 4),
          onLanguagePreviewChange = {},
          onAccentPreviewChange = {},
          onComplete = { _, _, _ -> },
        )
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("welcome_circle_logo").assertIsDisplayed()
    composeRule.onNodeWithTag("welcome_wordmark_logo").assertIsDisplayed()
    composeRule.onNodeWithTag("welcome_grant_permission_button").assertDoesNotExist()
    composeRule.onNodeWithText("Grant required permissions").assertDoesNotExist()
    composeRule.onAllNodesWithTag("welcome_features_card").assertCountEquals(1)

    composeRule.onNodeWithTag("welcome_features_card").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithTag("welcome_next_button").performScrollTo().assertIsDisplayed()
    val nameBounds = composeRule.onNodeWithTag("welcome_name_input").getUnclippedBoundsInRoot()
    val featuresBounds = composeRule.onNodeWithTag("welcome_features_card").getUnclippedBoundsInRoot()
    val nextBounds = composeRule.onNodeWithTag("welcome_next_button").getUnclippedBoundsInRoot()
    assertTrue("Expected nameBounds.bottom (${nameBounds.bottom}) <= featuresBounds.top (${featuresBounds.top})", nameBounds.bottom <= featuresBounds.top)
    assertTrue("Expected featuresBounds.bottom (${featuresBounds.bottom}) <= nextBounds.top (${nextBounds.top})", featuresBounds.bottom <= nextBounds.top)
  }

  @Test
  fun `music library filters tracks and creates playlist via dialog`() {
    val sampleTracks = listOf(
      AudioTrack(id = "1", uri = "u1", title = "Desert Dawn", artist = "Layla", album = "", durationMs = 180_000L),
      AudioTrack(id = "2", uri = "u2", title = "Neon Pulse", artist = "Zayd", album = "", durationMs = 200_000L),
    )
    var createdPlaylistName = ""

    composeRule.setContent {
      var query by androidx.compose.runtime.remember { mutableStateOf("") }
      val visible = sampleTracks.filter {
        query.isBlank() || it.displayTitle.contains(query, ignoreCase = true)
      }
      SonvaTheme(language = AppLanguage.EN) {
        MusicLibraryScreen(
          tracks = visible,
          allTracksCount = sampleTracks.size,
          artists = emptyList(),
          customPlaylists = emptyList(),
          favoriteIds = emptySet(),
          favoriteTracks = emptyList(),
          mostPlayedTracks = emptyList(),
          recentlyPlayedTracks = emptyList(),
          currentPlayingTrackId = null,
          isPlaying = false,
          query = query,
          sortOrder = TrackSortOrder.DEFAULT,
          hasMediaPermission = true,
          onGrantPermission = {},
          onQueryChange = { query = it },
          onSortOrderChange = {},
          onMoveTrack = { _, _ -> },
          onPlayTrack = { _, _ -> },
          onShuffleAll = {},
          onToggleFavorite = {},
          onCreatePlaylist = { createdPlaylistName = it },
          onRenamePlaylist = { _, _ -> },
          onDeletePlaylist = {},
          onAddTrackToPlaylist = { _, _ -> },
          onOpenArtist = {},
          onOpenPlaylist = { _, _ -> },
          onOpenLyrics = {},
          onOpenEqualizer = {},
          onOpenCutter = {},
        )
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("track_card_1").assertIsDisplayed()
    composeRule.onNodeWithTag("track_card_2").assertIsDisplayed()

    composeRule.onNodeWithTag("audio_search_input").performTextInput("Neon")
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("track_card_2").assertIsDisplayed()
    composeRule.onNodeWithTag("track_card_1").assertDoesNotExist()

    composeRule.onNodeWithTag("tab_playlists").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("create_playlist_button").performClick()
    composeRule.waitForIdle()

    composeRule.onNodeWithTag("playlist_name_input").performTextInput("Late Drive")
    composeRule.onNodeWithTag("playlist_dialog_confirm").performClick()
    composeRule.waitForIdle()

    assertEquals("Late Drive", createdPlaylistName)
  }

  @Test
  fun `settings screen switches language dynamically between Arabic and English`() {
    composeRule.setContent {
      var lang by androidx.compose.runtime.remember { mutableStateOf(AppLanguage.AR) }
      var theme by androidx.compose.runtime.remember { mutableStateOf(SonvaThemeMode.COLORFUL) }
      SonvaTheme(themeMode = theme, language = lang) {
        SettingsScreen(
          userName = "Mazen",
          language = lang,
          themeMode = theme,
          onSetUserName = {},
          onSetLanguage = { lang = it },
          onSetThemeMode = { theme = it },
          onOpenBackgroundEditor = {},
          onOpenNotificationSettings = {},
          onBack = {},
        )
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithText("الإعدادات").assertIsDisplayed()

    composeRule.onNodeWithTag("settings_lang_en").performScrollTo().performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithText("Settings").assertIsDisplayed()
  }

  @Test
  fun `home screen uses four top tabs including videos without bottom navigation bar`() {
    val sampleTrack = AudioTrack(id = "1", uri = "u1", title = "Desert Dawn", artist = "Layla", album = "", durationMs = 180_000L)
    val sampleVideo = com.example.data.model.VideoItem(
      id = "v1",
      uri = "vu1",
      title = "Live Session",
      displayName = "live_session.mp4",
      durationMs = 95_000L,
      width = 1920,
      height = 1080,
    )

    composeRule.setContent {
      SonvaTheme(language = AppLanguage.EN) {
        com.example.ui.screens.HomeScreen(
          userName = "Mahmoud",
          allTracks = listOf(sampleTrack),
          filteredTracks = listOf(sampleTrack),
          artists = listOf("Layla" to listOf(sampleTrack)),
          customPlaylists = emptyList(),
          favoriteIds = emptySet(),
          favoriteTracks = emptyList(),
          mostPlayedTracks = emptyList(),
          recentlyPlayedTracks = emptyList(),
          videos = listOf(sampleVideo),
          audioQuery = "",
          videoQuery = "",
          sortOrder = TrackSortOrder.DEFAULT,
          hasMediaPermission = true,
          playbackState = com.example.data.model.PlaybackSnapshot(),
          onGrantPermission = {},
          onAudioQueryChange = {},
          onVideoQueryChange = {},
          onSortOrderChange = {},
          onMoveTrack = { _, _ -> },
          onPlayQueue = { _, _ -> },
          onShuffleAll = {},
          onToggleFavorite = {},
          onCreatePlaylist = {},
          onRenamePlaylist = { _, _ -> },
          onDeletePlaylist = {},
          onAddTrackToPlaylist = { _, _ -> },
          onOpenArtist = {},
          onOpenPlaylist = { _, _ -> },
          onOpenVideo = {},
          onOpenFullPlayer = {},
          onOpenLyrics = {},
          onOpenEqualizer = {},
          onOpenCutter = {},
          onOpenSettings = {},
          onMiniPlayPause = {},
          onMiniNext = {},
          onMiniPrevious = {},
        )
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("tab_all_tracks").assertIsDisplayed()
    composeRule.onNodeWithTag("tab_artists").assertIsDisplayed()
    composeRule.onNodeWithTag("tab_playlists").assertIsDisplayed()
    composeRule.onNodeWithTag("tab_videos").assertIsDisplayed()
    composeRule.onNodeWithTag("nav_bar_music").assertDoesNotExist()
    composeRule.onNodeWithTag("nav_bar_videos").assertDoesNotExist()

    composeRule.onNodeWithTag("video_card_v1").assertIsDisplayed()

    composeRule.onNodeWithTag("tab_all_tracks").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("track_card_1").assertIsDisplayed()
  }

  @Test
  fun `lyrics screen renders track header tabs, synced line, and playback dock`() {
    val track = AudioTrack(
      id = "t1",
      uri = "u1",
      title = "Sunset Lover",
      artist = "Petit Biscuit",
      album = "Presence",
      durationMs = 237_000L,
    )
    val lyricsState = com.example.ui.viewmodel.LyricsUiState(
      trackId = "t1",
      lines = listOf(
        com.example.data.model.LyricLine(0L, "I can't help myself"),
        com.example.data.model.LyricLine(5_000L, "When I think about you"),
      ),
      sourceType = com.example.data.lyrics.LyricsSourceType.CUSTOM,
    )
    var playPauseClicked = false

    composeRule.setContent {
      SonvaTheme(language = AppLanguage.EN) {
        com.example.ui.screens.LyricsScreen(
          track = track,
          playbackState = com.example.data.model.PlaybackSnapshot(
            playing = true,
            positionMs = 6_000L,
            durationMs = 237_000L,
            currentTrack = track,
          ),
          lyricsState = lyricsState,
          onFetchOnline = {},
          onSeekTo = {},
          onOpenEdit = {},
          onBack = {},
          onPlayPause = { playPauseClicked = true },
          onNext = {},
          onPrevious = {},
        )
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithText("Song Lyrics").assertIsDisplayed()
    composeRule.onNodeWithText("Sunset Lover").assertIsDisplayed()
    composeRule.onNodeWithTag("lyrics_tab_text").assertIsDisplayed()
    composeRule.onNodeWithTag("lyrics_tab_details").assertIsDisplayed()
    composeRule.onNodeWithTag("lyrics_translate_btn").assertIsDisplayed()
    composeRule.onNodeWithTag("lyrics_share_btn").assertIsDisplayed()
    composeRule.onNodeWithTag("lyrics_play_pause_btn").performClick()
    composeRule.waitForIdle()
    assertEquals(true, playPauseClicked)

    composeRule.onNodeWithTag("lyrics_tab_details").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithText("Presence").performScrollTo().assertIsDisplayed()
  }

  @Test
  fun `home top bar and mini player reuse translucent bevel glass style, 14dp corners, and preserve interactions`() {
    val sampleTrack = AudioTrack(
      id = "t1",
      uri = "u1",
      title = "Desert Dawn",
      artist = "Layla",
      album = "Horizons",
      durationMs = 180_000L,
    )
    var colorfulStyle: SonvaBevelGlassStyle? = null
    var darkStyle: SonvaBevelGlassStyle? = null
    var lightStyle: SonvaBevelGlassStyle? = null
    var playPauseCount = 0
    var nextCount = 0
    var prevCount = 0
    var openPlayerCount = 0

    composeRule.setContent {
      SonvaTheme(themeMode = SonvaThemeMode.DARK, language = AppLanguage.EN) {
        darkStyle = rememberSonvaBevelGlassStyle()
      }
      SonvaTheme(themeMode = SonvaThemeMode.LIGHT, language = AppLanguage.EN) {
        lightStyle = rememberSonvaBevelGlassStyle()
      }
      SonvaTheme(themeMode = SonvaThemeMode.COLORFUL, language = AppLanguage.EN) {
        colorfulStyle = rememberSonvaBevelGlassStyle()
        com.example.ui.screens.HomeScreen(
          userName = "Mahmoud",
          allTracks = listOf(sampleTrack),
          filteredTracks = listOf(sampleTrack),
          artists = listOf("Layla" to listOf(sampleTrack)),
          customPlaylists = emptyList(),
          favoriteIds = emptySet(),
          favoriteTracks = emptyList(),
          mostPlayedTracks = emptyList(),
          recentlyPlayedTracks = emptyList(),
          videos = emptyList(),
          audioQuery = "",
          videoQuery = "",
          sortOrder = TrackSortOrder.DEFAULT,
          hasMediaPermission = true,
          playbackState = PlaybackSnapshot(
            playing = true,
            positionMs = 45_000L,
            durationMs = 180_000L,
            currentTrack = sampleTrack,
          ),
          onGrantPermission = {},
          onAudioQueryChange = {},
          onVideoQueryChange = {},
          onSortOrderChange = {},
          onMoveTrack = { _, _ -> },
          onPlayQueue = { _, _ -> },
          onShuffleAll = {},
          onToggleFavorite = {},
          onCreatePlaylist = {},
          onRenamePlaylist = { _, _ -> },
          onDeletePlaylist = {},
          onAddTrackToPlaylist = { _, _ -> },
          onOpenArtist = {},
          onOpenPlaylist = { _, _ -> },
          onOpenVideo = {},
          onOpenFullPlayer = { openPlayerCount++ },
          onOpenLyrics = {},
          onOpenEqualizer = {},
          onOpenCutter = {},
          onOpenSettings = {},
          onMiniPlayPause = { playPauseCount++ },
          onMiniNext = { nextCount++ },
          onMiniPrevious = { prevCount++ },
        )
      }
    }

    composeRule.waitForIdle()
    assertEquals(14.dp, SonvaActionPillCornerRadius)

    val cStyle = colorfulStyle!!
    val dStyle = darkStyle!!
    val lStyle = lightStyle!!
    assertEquals(cStyle.baseFill, dStyle.baseFill)
    assertTrue("Expected translucent dark/colorful glass fill", cStyle.baseFill.alpha in 0.30f..0.55f)
    assertTrue("Expected translucent light glass fill", lStyle.baseFill.alpha in 0.30f..0.55f)
    assertEquals(0x28, (cStyle.baseFill.value shr 48 and 0xFFUL).toInt())
    assertEquals(0xD9, (lStyle.baseFill.value shr 48 and 0xFFUL).toInt())

    composeRule.onNodeWithTag("tab_videos").assertIsDisplayed()
    composeRule.onNodeWithTag("tab_all_tracks").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("track_card_t1").assertIsDisplayed()
    composeRule.onNodeWithTag("tab_artists").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("tab_playlists").performClick()
    composeRule.waitForIdle()

    composeRule.onNodeWithTag("mini_player_bar").assertIsDisplayed()
    composeRule.onNodeWithTag("mini_play_pause_button").performClick()
    composeRule.onNodeWithTag("mini_next_button").performClick()
    composeRule.onNodeWithTag("mini_prev_button").performClick()
    composeRule.onNodeWithTag("mini_player_bar").performClick()
    composeRule.waitForIdle()

    assertEquals(1, playPauseCount)
    assertEquals(1, nextCount)
    assertEquals(1, prevCount)
    assertEquals(1, openPlayerCount)
  }

  @Test
  fun `artists and playlists card play buttons use unified 3D concave spec and trigger playback`() {
    val track = AudioTrack(id = "t1", uri = "u1", title = "Desert Dawn", artist = "Layla", album = "", durationMs = 180_000L)
    val playedSources = mutableListOf<QueueSource>()

    composeRule.setContent {
      SonvaTheme(language = AppLanguage.EN) {
        MusicLibraryScreen(
          tracks = listOf(track),
          allTracksCount = 1,
          artists = listOf("Layla" to listOf(track)),
          customPlaylists = listOf(PlaylistSummary("Drive", listOf(track), isSmart = false)),
          favoriteIds = setOf("t1"),
          favoriteTracks = listOf(track),
          mostPlayedTracks = listOf(track),
          recentlyPlayedTracks = listOf(track),
          currentPlayingTrackId = null,
          isPlaying = false,
          query = "",
          sortOrder = TrackSortOrder.DEFAULT,
          hasMediaPermission = true,
          onGrantPermission = {},
          onQueryChange = {},
          onSortOrderChange = {},
          onMoveTrack = { _, _ -> },
          onPlayTrack = { _, _ -> },
          onPlayWithSource = { _, _, source -> playedSources += source },
          onShuffleAll = {},
          onToggleFavorite = {},
          onCreatePlaylist = {},
          onRenamePlaylist = { _, _ -> },
          onDeletePlaylist = {},
          onAddTrackToPlaylist = { _, _ -> },
          onOpenArtist = {},
          onOpenPlaylist = { _, _ -> },
          onOpenLyrics = {},
          onOpenEqualizer = {},
          onOpenCutter = {},
        )
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("tab_artists").performClick()
    composeRule.waitForIdle()

    val artistPlayNode = composeRule.onNodeWithTag("artist_play_Layla").fetchSemanticsNode()
    val artistSpec = artistPlayNode.config[ConcavePlayPauseSpecKey]
    assertTrue(artistSpec.isRecessedConcave)
    assertEquals(44f, artistSpec.sizeDp, 0.1f)
    assertFalse(artistSpec.playing)
    composeRule.onNodeWithTag("artist_play_Layla").performClick()
    composeRule.waitForIdle()

    composeRule.onNodeWithTag("tab_playlists").performClick()
    composeRule.waitForIdle()

    val favPlayNode = composeRule.onNodeWithTag("smart_playlist_favorites_play").fetchSemanticsNode()
    assertTrue(favPlayNode.config[ConcavePlayPauseSpecKey].isRecessedConcave)
    assertEquals(44f, favPlayNode.config[ConcavePlayPauseSpecKey].sizeDp, 0.1f)
    composeRule.onNodeWithTag("smart_playlist_favorites_play").performClick()
    composeRule.waitForIdle()

    composeRule.onNodeWithTag("playlists_lazy_column").performScrollToNode(hasTestTag("custom_playlist_Drive"))
    composeRule.waitForIdle()
    val customPlayNode = composeRule.onNodeWithTag("custom_playlist_Drive_play").fetchSemanticsNode()
    assertTrue(customPlayNode.config[ConcavePlayPauseSpecKey].isRecessedConcave)
    assertEquals(44f, customPlayNode.config[ConcavePlayPauseSpecKey].sizeDp, 0.1f)
    composeRule.onNodeWithTag("custom_playlist_Drive_play").performClick()
    composeRule.waitForIdle()

    assertEquals(
      listOf(QueueSource.ARTIST, QueueSource.SMART_PLAYLIST, QueueSource.CUSTOM_PLAYLIST),
      playedSources,
    )
  }
}
