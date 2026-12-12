package com.example

import android.content.Context
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.lyrics.LyricsRepository
import com.example.data.model.AppLanguage
import com.example.data.model.AudioTrack
import com.example.data.model.LyricLine
import com.example.data.model.PlaybackSnapshot
import com.example.data.model.TrackSortOrder
import com.example.data.preferences.UserPreferencesRepository
import com.example.ui.screens.ArtistDetailScreen
import com.example.ui.screens.MusicLibraryScreen
import com.example.ui.screens.MusicPlayerScreen
import com.example.ui.screens.PlaylistDetailScreen
import com.example.ui.theme.SonvaTheme
import com.example.ui.viewmodel.LyricsUiState
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LyricsBadgeAvailabilityRobolectricTest {

  @get:Rule
  val composeRule = createComposeRule()

  @get:Rule
  val tempFolder = TemporaryFolder()

  private fun track(
    id: String,
    title: String = "Track $id",
    artist: String = "Artist $id",
    path: String? = "/music/$id.mp3",
    durationMs: Long = 185_000L,
  ) = AudioTrack(
    id = id,
    uri = if (path != null) "file://$path" else "content://media/external/audio/media/$id",
    title = title,
    artist = artist,
    album = "Album $id",
    albumId = "alb_$id",
    albumArtUri = "",
    durationMs = durationMs,
    displayName = "$id.mp3",
    path = path,
    dateAddedSec = 1_700_000_000L,
    sizeBytes = 2_000_000L,
  )

  private fun createTempRepo(name: String): UserPreferencesRepository {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val store = PreferenceDataStoreFactory.create(
      produceFile = { File(tempFolder.root, "$name.preferences_pb") },
    )
    return UserPreferencesRepository.createForTesting(context, store, autoMigrate = false)
  }

  @Test
  fun `music library row shows LRC badge next to artist only for tracks with lyrics`() {
    val withLyrics = track(id = "trk_with", title = "Dawn Song", artist = "Fairouz")
    val mixedCaseLyrics = track(id = "Trk_Mixed", title = "Evening Echo", artist = "Sabah")
    val withoutLyrics = track(id = "trk_plain", title = "Instrumental", artist = "Omar Khairat")

    composeRule.setContent {
      SonvaTheme(language = AppLanguage.EN) {
        MusicLibraryScreen(
          tracks = listOf(withLyrics, mixedCaseLyrics, withoutLyrics),
          allTracksCount = 3,
          artists = emptyList(),
          customPlaylists = emptyList(),
          favoriteIds = emptySet(),
          favoriteTracks = emptyList(),
          mostPlayedTracks = emptyList(),
          recentlyPlayedTracks = emptyList(),
          currentPlayingTrackId = null,
          isPlaying = false,
          query = "",
          sortOrder = TrackSortOrder.DEFAULT,
          hasMediaPermission = true,
          onGrantPermission = {},
          onQueryChange = {},
          onSortOrderChange = {},
          onPlayTrack = { _, _ -> },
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
          selectedSubTab = 0,
          lyricsAvailableIds = setOf("trk_with", "trk_mixed"),
        )
      }
    }

    composeRule.waitForIdle()
    composeRule.onAllNodesWithText("LRC", useUnmergedTree = true).assertCountEquals(2)
    composeRule.onNodeWithTag("track_lrc_badge_trk_with", useUnmergedTree = true).assertIsDisplayed()
    composeRule.onNodeWithTag("track_lrc_badge_Trk_Mixed", useUnmergedTree = true).assertIsDisplayed()
    composeRule.onNodeWithTag("track_lrc_badge_trk_plain", useUnmergedTree = true).assertDoesNotExist()

    val artistBounds = composeRule.onNodeWithText("Fairouz", useUnmergedTree = true).getUnclippedBoundsInRoot()
    val badgeBounds = composeRule.onNodeWithTag("track_lrc_badge_trk_with", useUnmergedTree = true).getUnclippedBoundsInRoot()
    assertTrue(
      "Expected badge to sit to the right of artist name in LTR (${artistBounds.right} <= ${badgeBounds.left})",
      artistBounds.right <= badgeBounds.left,
    )
  }

  @Test
  @Config(qualifiers = "w320dp-h640dp")
  fun `music library keeps LRC badge visible with long artist name in Arabic RTL`() {
    val longArtist = "فنان عربي طويل الاسم جداً للاختبار والتأكد من الاقتطاع السليم"
    val rtlTrack = track(id = "rtl_1", title = "أغنية طويلة", artist = longArtist)

    composeRule.setContent {
      SonvaTheme(language = AppLanguage.AR) {
        MusicLibraryScreen(
          tracks = listOf(rtlTrack),
          allTracksCount = 1,
          artists = emptyList(),
          customPlaylists = emptyList(),
          favoriteIds = emptySet(),
          favoriteTracks = emptyList(),
          mostPlayedTracks = emptyList(),
          recentlyPlayedTracks = emptyList(),
          currentPlayingTrackId = null,
          isPlaying = false,
          query = "",
          sortOrder = TrackSortOrder.DEFAULT,
          hasMediaPermission = true,
          onGrantPermission = {},
          onQueryChange = {},
          onSortOrderChange = {},
          onPlayTrack = { _, _ -> },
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
          selectedSubTab = 0,
          lyricsAvailableIds = setOf("rtl_1"),
        )
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("track_lrc_badge_rtl_1", useUnmergedTree = true).assertIsDisplayed()
    val cardBounds = composeRule.onNodeWithTag("track_card_rtl_1", useUnmergedTree = true).getUnclippedBoundsInRoot()
    val badgeBounds = composeRule.onNodeWithTag("track_lrc_badge_rtl_1", useUnmergedTree = true).getUnclippedBoundsInRoot()
    assertTrue("Expected badge inside card width", badgeBounds.left >= cardBounds.left && badgeBounds.right <= cardBounds.right)
  }

  @Test
  fun `detail screens show LRC badge next to artist name only when lyrics exist`() {
    val t1 = track(id = "det_1", title = "With Lyrics", artist = "Amr Diab")
    val t2 = track(id = "det_2", title = "No Lyrics", artist = "Amr Diab")

    composeRule.setContent {
      SonvaTheme(language = AppLanguage.EN) {
        ArtistDetailScreen(
          artistName = "Amr Diab",
          tracks = listOf(t1, t2),
          favoriteIds = emptySet(),
          customPlaylistNames = emptyList(),
          playbackState = PlaybackSnapshot(),
          onBack = {},
          onPlayQueue = { _, _ -> },
          onShuffleAll = {},
          onToggleFavorite = {},
          onAddTrackToPlaylist = { _, _ -> },
          onCreatePlaylist = {},
          onOpenLyrics = {},
          onOpenEqualizer = {},
          onOpenCutter = {},
          onOpenPlayer = {},
          onMiniPlayPause = {},
          onMiniNext = {},
          onMiniPrevious = {},
          lyricsAvailableIds = setOf("det_1"),
        )
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("track_lrc_badge_det_1", useUnmergedTree = true).assertIsDisplayed()
    composeRule.onNodeWithTag("track_lrc_badge_det_2", useUnmergedTree = true).assertDoesNotExist()
  }

  @Test
  fun `playlist detail screen shows LRC badge next to artist name`() {
    val t1 = track(id = "pl_1", title = "Playlist Song", artist = "Nawal")
    val t2 = track(id = "pl_2", title = "Instrumental", artist = "Yanni")

    composeRule.setContent {
      SonvaTheme(language = AppLanguage.EN) {
        PlaylistDetailScreen(
          playlistKeyOrName = "Road Trip",
          isSmart = false,
          tracks = listOf(t1, t2),
          favoriteIds = emptySet(),
          playbackState = PlaybackSnapshot(),
          onBack = {},
          onPlayQueue = { _, _ -> },
          onShuffleAll = {},
          onToggleFavorite = {},
          onRemoveFromPlaylist = {},
          onOpenLyrics = {},
          onOpenEqualizer = {},
          onOpenCutter = {},
          onOpenPlayer = {},
          onMiniPlayPause = {},
          onMiniNext = {},
          onMiniPrevious = {},
          lyricsAvailableIds = setOf("pl_1"),
        )
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("track_lrc_badge_pl_1", useUnmergedTree = true).assertIsDisplayed()
    composeRule.onNodeWithTag("track_lrc_badge_pl_2", useUnmergedTree = true).assertDoesNotExist()
  }

  @Test
  @Config(qualifiers = "w411dp-h915dp")
  fun `player queue sheet displays LRC badge beside artist name for queued tracks with lyrics`() {
    val q1 = track(id = "q_1", title = "Queue Song One", artist = "Majida")
    val q2 = track(id = "q_2", title = "Queue Song Two", artist = "Kazem")
    val playback = PlaybackSnapshot(
      currentTrack = q1,
      queue = listOf(q1, q2),
      currentIndex = 0,
      durationMs = 185_000L,
    )

    composeRule.setContent {
      SonvaTheme(language = AppLanguage.EN) {
        MusicPlayerScreen(
          playbackState = playback,
          lyricsState = LyricsUiState(trackId = "q_1"),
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
          lyricsAvailableIds = setOf("q_2"),
        )
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("player_queue_button").performClick()
    composeRule.waitForIdle()

    composeRule.onNodeWithTag("queue_lrc_badge_q_2", useUnmergedTree = true).assertIsDisplayed()
    composeRule.onNodeWithTag("queue_lrc_badge_q_1", useUnmergedTree = true).assertDoesNotExist()
  }

  @Test
  fun `local scan and custom lyrics lifecycle update lyricsAvailableTrackIdsFlow accurately`() = runTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val repo = createTempRepo("lyrics_availability_scan")

    val musicDir = File(tempFolder.root, "Music").apply { mkdirs() }
    val audioWithLrc = File(musicDir, "with_sibling.mp3").apply { writeBytes(byteArrayOf(0, 1, 2)) }
    File(musicDir, "with_sibling.lrc").writeText("[00:01.00]Hello sibling lyrics")
    val audioWithoutLrc = File(musicDir, "no_lyrics.mp3").apply { writeBytes(byteArrayOf(0, 1, 2)) }

    val t1 = track(id = "ID_Sibling_1", path = audioWithLrc.absolutePath)
    val t2 = track(id = "ID_Custom_2", path = audioWithoutLrc.absolutePath)

    val discovered = LyricsRepository.scanAvailableLocalLyrics(
      context = context,
      tracks = listOf(t1, t2),
      prefs = repo,
    )
    assertTrue(discovered.contains("id_sibling_1"))
    assertFalse(discovered.contains("id_custom_2"))

    val initialFlow = repo.lyricsAvailableTrackIdsFlow.first()
    assertTrue(initialFlow.contains("id_sibling_1"))
    assertFalse(initialFlow.contains("id_custom_2"))

    repo.saveCustomLyrics(t2.id, listOf(LyricLine(2_000L, "Custom user lyric")))
    val afterSave = repo.lyricsAvailableTrackIdsFlow.first()
    assertTrue(afterSave.contains("id_sibling_1"))
    assertTrue(afterSave.contains("id_custom_2"))

    repo.clearCustomLyrics(t2.id)
    val afterClear = repo.lyricsAvailableTrackIdsFlow.first()
    assertTrue(afterClear.contains("id_sibling_1"))
    assertFalse(afterClear.contains("id_custom_2"))
  }
}
