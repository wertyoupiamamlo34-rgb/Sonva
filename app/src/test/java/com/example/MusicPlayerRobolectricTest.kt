package com.example

import android.content.Context
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.AppLanguage
import com.example.data.model.AudioTrack
import com.example.data.model.LyricLine
import com.example.data.model.PlaybackSnapshot
import com.example.data.model.PlaylistSummary
import com.example.data.model.TrackSortOrder
import com.example.data.preferences.UserPreferencesRepository
import com.example.ui.components.ConcavePlayPauseSpecKey
import com.example.ui.components.MiniPlayer
import com.example.ui.screens.LyricsScreen
import com.example.ui.screens.MusicLibraryScreen
import com.example.ui.screens.MusicPlayerScreen
import com.example.ui.screens.computeGoldDividerGeometry
import com.example.ui.theme.SonvaTheme
import com.example.ui.viewmodel.LyricsUiState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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
class MusicPlayerRobolectricTest {

  @get:Rule
  val composeRule = createComposeRule()

  @get:Rule
  val tempFolder = TemporaryFolder()

  private fun sampleTracks() = listOf(
    AudioTrack(
      id = "t1",
      uri = "content://media/external/audio/media/1",
      title = "معجب - ميحد حمد",
      artist = "Mehad Hamad",
      album = "Classics",
      durationMs = 200_000L,
    ),
    AudioTrack(
      id = "t2",
      uri = "content://media/external/audio/media/2",
      title = "Desert Dawn",
      artist = "Layla",
      album = "Horizons",
      durationMs = 180_000L,
    ),
  )

  private fun sampleLyrics() = LyricsUiState(
    trackId = "t1",
    lines = listOf(
      LyricLine(0L, "السطر الأول من الكلمات"),
      LyricLine(10_000L, "Second lyric line"),
    ),
  )

  @Test
  @Config(qualifiers = "w411dp-h915dp")
  fun `portrait player locks structural LTR layout across Arabic and English, uses slim seek bar, and keeps seek direction LTR`() {
    var language by mutableStateOf(AppLanguage.AR)
    var positionMs by mutableLongStateOf(40_000L)
    var playPauseClicks = 0
    var nextClicks = 0
    var prevClicks = 0
    var shuffleClicks = 0
    var repeatClicks = 0
    var favoriteClicks = 0
    var lyricsClicks = 0
    var eqClicks = 0
    var cutterClicks = 0
    var jumpIdx = -1

    val tracks = sampleTracks()

    composeRule.setContent {
      SonvaTheme(language = language) {
        MusicPlayerScreen(
          playbackState = PlaybackSnapshot(
            playing = true,
            positionMs = positionMs,
            durationMs = 200_000L,
            currentIndex = 0,
            currentTrack = tracks.first(),
            queue = tracks,
          ),
          lyricsState = sampleLyrics(),
          customPlaylistNames = emptyList(),
          onClose = {},
          onPlayPause = { playPauseClicks++ },
          onNext = { nextClicks++ },
          onPrevious = { prevClicks++ },
          onSeekTo = { positionMs = it },
          onToggleFavorite = { favoriteClicks++ },
          onToggleShuffle = { shuffleClicks++ },
          onCycleRepeat = { repeatClicks++ },
          onJumpToQueueIndex = { jumpIdx = it },
          onAddTrackToPlaylist = { _, _ -> },
          onCreatePlaylist = {},
          onOpenLyrics = { lyricsClicks++ },
          onOpenEqualizer = { eqClicks++ },
          onOpenCutter = { cutterClicks++ },
        )
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("player_portrait_layout").assertIsDisplayed()
    // Gold curved divider is Landscape-only
    composeRule.onNodeWithTag("landscape_gold_curved_divider").assertDoesNotExist()

    // Slim track + compact thumb + comfortable touch target height (>= 44dp)
    val sliderBounds = composeRule.onNodeWithTag("player_seek_slider").fetchSemanticsNode().boundsInRoot
    val trackBounds = composeRule.onNodeWithTag("player_seek_track", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
    val thumbBoundsStart = composeRule.onNodeWithTag("player_seek_thumb", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
    assertTrue("Touch target height should be >= 44px at mdpi (was ${sliderBounds.height})", sliderBounds.height >= 44f)
    assertTrue("Slim seek track should be <= 4px at mdpi (was ${trackBounds.height})", trackBounds.height <= 4f)
    assertTrue("Seek thumb should be sleek <= 20px (was ${thumbBoundsStart.width})", thumbBoundsStart.width <= 20f)

    fun capturePortraitOrder(): List<Float> {
      val close = composeRule.onNodeWithTag("player_close_button").fetchSemanticsNode().boundsInRoot
      val fav = composeRule.onNodeWithTag("player_favorite_button").fetchSemanticsNode().boundsInRoot
      val pl = composeRule.onNodeWithTag("player_playlist_add_button").fetchSemanticsNode().boundsInRoot
      val elapsed = composeRule.onNodeWithTag("player_elapsed_time").fetchSemanticsNode().boundsInRoot
      val seek = composeRule.onNodeWithTag("player_seek_slider").fetchSemanticsNode().boundsInRoot
      val total = composeRule.onNodeWithTag("player_total_time").fetchSemanticsNode().boundsInRoot
      val shuffle = composeRule.onNodeWithTag("player_shuffle_button").fetchSemanticsNode().boundsInRoot
      val prev = composeRule.onNodeWithTag("player_prev_button").fetchSemanticsNode().boundsInRoot
      val play = composeRule.onNodeWithTag("player_play_pause_button").fetchSemanticsNode().boundsInRoot
      val next = composeRule.onNodeWithTag("player_next_button").fetchSemanticsNode().boundsInRoot
      val repeat = composeRule.onNodeWithTag("player_repeat_button").fetchSemanticsNode().boundsInRoot
      val queue = composeRule.onNodeWithTag("player_queue_button").fetchSemanticsNode().boundsInRoot
      val eq = composeRule.onNodeWithTag("player_eq_button").fetchSemanticsNode().boundsInRoot
      val cutter = composeRule.onNodeWithTag("player_cutter_button").fetchSemanticsNode().boundsInRoot

      assertTrue("TopBar bounds: close=$close fav=$fav pl=$pl", close.left < fav.left && fav.left < pl.left)
      assertTrue("SeekRow bounds: elapsed=$elapsed seek=$seek total=$total", elapsed.left < seek.left && seek.right <= total.left + 1f)
      assertTrue("Transport bounds: shuffle=$shuffle prev=$prev play=$play next=$next repeat=$repeat", shuffle.left < prev.left && prev.left < play.left && play.left < next.left && next.left < repeat.left)
      assertTrue("Dock bounds: queue=$queue eq=$eq cutter=$cutter", queue.left < eq.left && eq.left < cutter.left)

      return listOf(
        close.left, fav.left, pl.left,
        elapsed.left, total.left,
        shuffle.left, prev.left, play.left, next.left, repeat.left,
        queue.left, eq.left, cutter.left,
      )
    }

    val arOrder = capturePortraitOrder()

    // Verify LTR seek direction even while app language is Arabic (RTL):
    // Forward progress moves thumb rightward, SetProgress & horizontal swipes seek forward/backward cleanly
    composeRule.onNodeWithTag("player_seek_slider")
      .performSemanticsAction(SemanticsActions.SetProgress) { setProgress -> setProgress(0.8f) }
    composeRule.waitForIdle()
    assertEquals(160_000L, positionMs)
    val thumbBoundsLater = composeRule.onNodeWithTag("player_seek_thumb", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
    assertTrue("Thumb must move rightward as progress increases in AR", thumbBoundsLater.left > thumbBoundsStart.left)

    positionMs = 40_000L
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("player_seek_slider").performTouchInput {
      swipeRight(startX = width * 0.20f, endX = width * 0.85f)
    }
    composeRule.waitForIdle()
    assertTrue("Swiping right in Arabic must seek forward (was $positionMs)", positionMs > 40_000L)

    val beforeBackSwipe = positionMs
    composeRule.onNodeWithTag("player_seek_slider").performTouchInput {
      swipeLeft(startX = width * 0.85f, endX = width * 0.20f)
    }
    composeRule.waitForIdle()
    assertTrue("Swiping left in Arabic must seek backward (was $positionMs vs $beforeBackSwipe)", positionMs < beforeBackSwipe)

    // Switch language AR -> EN and confirm layout positions stay structurally identical
    language = AppLanguage.EN
    composeRule.waitForIdle()
    val enOrder = capturePortraitOrder()
    arOrder.zip(enOrder).forEach { (arLeft, enLeft) ->
      assertEquals(arLeft, enLeft, 1.5f)
    }

    // Verify all controls & lyrics remain interactive
    composeRule.onNodeWithTag("player_play_pause_button").performClick()
    composeRule.onNodeWithTag("player_next_button").performClick()
    composeRule.onNodeWithTag("player_prev_button").performClick()
    composeRule.onNodeWithTag("player_shuffle_button").performClick()
    composeRule.onNodeWithTag("player_repeat_button").performClick()
    composeRule.onNodeWithTag("player_favorite_button").performClick()
    composeRule.onNodeWithTag("player_lyric_preview_pill").performClick()
    composeRule.onNodeWithTag("player_eq_button").performClick()
    composeRule.onNodeWithTag("player_cutter_button").performClick()
    composeRule.waitForIdle()

    assertEquals(1, playPauseClicks)
    assertEquals(1, nextClicks)
    assertEquals(1, prevClicks)
    assertEquals(1, shuffleClicks)
    assertEquals(1, repeatClicks)
    assertEquals(1, favoriteClicks)
    assertEquals(1, lyricsClicks)
    assertEquals(1, eqClicks)
    assertEquals(1, cutterClicks)
    assertEquals(-1, jumpIdx)
  }

  @Test
  @Config(qualifiers = "w840dp-h411dp")
  fun `landscape player shows gold curved divider bowing toward Region 1, keeps slim seek bar, and locks layout across AR and EN`() {
    var language by mutableStateOf(AppLanguage.AR)
    var positionMs by mutableLongStateOf(50_000L)
    var queueJumpIdx = -1
    var lyricsClicks = 0
    var playPauseClicks = 0
    var repeatClicks = 0
    var favoriteClicks = 0
    var shuffleClicks = 0
    val tracks = sampleTracks()

    composeRule.setContent {
      SonvaTheme(language = language) {
        MusicPlayerScreen(
          playbackState = PlaybackSnapshot(
            playing = true,
            positionMs = positionMs,
            durationMs = 200_000L,
            currentIndex = 0,
            currentTrack = tracks.first(),
            queue = tracks,
          ),
          lyricsState = sampleLyrics(),
          customPlaylistNames = emptyList(),
          onClose = {},
          onPlayPause = { playPauseClicks++ },
          onNext = {},
          onPrevious = {},
          onSeekTo = { positionMs = it },
          onToggleFavorite = { favoriteClicks++ },
          onToggleShuffle = { shuffleClicks++ },
          onCycleRepeat = { repeatClicks++ },
          onJumpToQueueIndex = { queueJumpIdx = it },
          onAddTrackToPlaylist = { _, _ -> },
          onCreatePlaylist = {},
          onOpenLyrics = { lyricsClicks++ },
          onOpenEqualizer = {},
          onOpenCutter = {},
        )
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("player_landscape_layout").assertIsDisplayed()
    composeRule.onNodeWithTag("landscape_gold_curved_divider").assertIsDisplayed()

    // Mathematical curve direction check: curve bows strictly rightward toward Region 1 (Lyrics/SeekBar/Controls)
    val curveGeom = computeGoldDividerGeometry(
      widthPx = 18f,
      heightPx = 300f,
      startInsetPx = 3f,
      endInsetPx = 2f,
    )
    assertTrue("Gold curve must bow toward Region 1 (apexX > startX)", curveGeom.apexX > curveGeom.startX)
    assertTrue("Control point must pull toward Region 1", curveGeom.ctrlX > curveGeom.apexX)
    assertEquals(150f, curveGeom.midY, 0.01f)

    // Landscape Slim Seek Bar dimensions & touch target check
    val sliderBounds = composeRule.onNodeWithTag("player_seek_slider").fetchSemanticsNode().boundsInRoot
    val trackBounds = composeRule.onNodeWithTag("player_seek_track", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
    val thumbStart = composeRule.onNodeWithTag("player_seek_thumb", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
    assertTrue("Landscape seek slider touch height >= 44px", sliderBounds.height >= 44f)
    assertTrue("Landscape slim track <= 4px", trackBounds.height <= 4f)
    assertTrue("Landscape sleek thumb <= 20px", thumbStart.width <= 20f)

    fun captureLandscapeBounds(): List<Float> {
      val artPane = composeRule.onNodeWithTag("player_art_controls_pane").fetchSemanticsNode().boundsInRoot
      val queuePane = composeRule.onNodeWithTag("player_queue_pane").fetchSemanticsNode().boundsInRoot
      val divider = composeRule.onNodeWithTag("landscape_gold_curved_divider").fetchSemanticsNode().boundsInRoot
      val region1 = composeRule.onNodeWithTag("player_lyrics_seek_pane").fetchSemanticsNode().boundsInRoot
      val prev = composeRule.onNodeWithTag("player_prev_button").fetchSemanticsNode().boundsInRoot
      val play = composeRule.onNodeWithTag("player_play_pause_button").fetchSemanticsNode().boundsInRoot
      val next = composeRule.onNodeWithTag("player_next_button").fetchSemanticsNode().boundsInRoot
      val repeat = composeRule.onNodeWithTag("player_repeat_button").fetchSemanticsNode().boundsInRoot
      val fav = composeRule.onNodeWithTag("player_favorite_button").fetchSemanticsNode().boundsInRoot
      val shuffle = composeRule.onNodeWithTag("player_shuffle_button").fetchSemanticsNode().boundsInRoot
      val elapsed = composeRule.onNodeWithTag("player_elapsed_time").fetchSemanticsNode().boundsInRoot
      val total = composeRule.onNodeWithTag("player_total_time").fetchSemanticsNode().boundsInRoot

      assertTrue(artPane.right <= queuePane.left + 20f)
      assertTrue(queuePane.left < divider.left && divider.right <= region1.left + 1f)
      assertTrue(prev.left < play.left && play.left < next.left)
      assertTrue(repeat.left < fav.left && fav.left < shuffle.left)
      assertTrue(elapsed.left < total.left)

      return listOf(
        artPane.left, queuePane.left, divider.left, region1.left,
        prev.left, play.left, next.left,
        repeat.left, fav.left, shuffle.left,
        elapsed.left, total.left,
      )
    }

    val arBounds = captureLandscapeBounds()

    // Check LTR seeking in Landscape even with AR language
    val landscapeSeekBounds = composeRule.onNodeWithTag("player_seek_slider").fetchSemanticsNode().boundsInRoot
    composeRule.onNodeWithTag("player_seek_slider").performTouchInput {
      swipeRight(startX = width * 0.20f, endX = width * 0.85f)
    }
    composeRule.waitForIdle()
    assertTrue("Landscape swipeRight must seek forward in AR (pos=$positionMs, seekBounds=$landscapeSeekBounds)", positionMs > 50_000L)
    val afterForward = positionMs
    composeRule.onNodeWithTag("player_seek_slider").performTouchInput {
      swipeLeft(startX = width * 0.85f, endX = width * 0.20f)
    }
    composeRule.waitForIdle()
    assertTrue("Landscape swipeLeft must seek backward in AR (pos=$positionMs vs $afterForward)", positionMs < afterForward)

    // Switch AR -> EN and confirm landscape bounds remain structurally locked
    language = AppLanguage.EN
    composeRule.waitForIdle()
    val enBounds = captureLandscapeBounds()
    arBounds.zip(enBounds).forEach { (arLeft, enLeft) ->
      assertEquals(arLeft, enLeft, 1.5f)
    }

    // Verify queue, lyrics, art controls & bottom buttons remain responsive
    composeRule.onNodeWithTag("queue_item_1").performClick()
    composeRule.onNodeWithTag("player_lyric_preview_pill").performClick()
    composeRule.onNodeWithTag("player_play_pause_button").performClick()
    composeRule.onNodeWithTag("player_repeat_button").performClick()
    composeRule.onNodeWithTag("player_favorite_button").performClick()
    composeRule.onNodeWithTag("player_shuffle_button").performClick()
    composeRule.waitForIdle()

    assertEquals(1, queueJumpIdx)
    assertEquals(1, lyricsClicks)
    assertEquals(1, playPauseClicks)
    assertEquals(1, repeatClicks)
    assertEquals(1, favoriteClicks)
    assertEquals(1, shuffleClicks)
    composeRule.onNodeWithText("السطر الأول من الكلمات").assertIsDisplayed()
  }

  @Test
  @Config(qualifiers = "w411dp-h915dp")
  fun `portrait add to playlist shows only Favorites smart playlist and user custom playlists, prevents duplicates, creates new playlist with song, updates Playlists tab, and persists`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val storeFile = tempFolder.newFile("sonva_player_playlists.preferences_pb")
    val firstScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main.immediate)
    val firstStore = PreferenceDataStoreFactory.create(scope = firstScope) { storeFile }
    val repo = UserPreferencesRepository.createForTesting(context, firstStore)
    runBlocking {
      repo.createPlaylist("Roadtrip")
    }

    val tracks = sampleTracks()
    val byId = tracks.associateBy { it.id }
    var language by mutableStateOf(AppLanguage.AR)
    var showLibraryPlaylists by mutableStateOf(false)

    composeRule.setContent {
      val scope = rememberCoroutineScope()
      val customMap by repo.customPlaylistsMapFlow.collectAsState(initial = emptyMap())
      val favIds by repo.favoriteIdsFlow.collectAsState(initial = emptySet())
      val customPlaylists = customMap.entries.map { (name, ids) ->
        PlaylistSummary(name = name, tracks = ids.mapNotNull { byId[it] }, isSmart = false)
      }
      val favoriteTracks = tracks.filter { favIds.contains(it.id) }
      val currentTrack = tracks.first()

      SonvaTheme(language = language) {
        if (!showLibraryPlaylists) {
          MusicPlayerScreen(
            playbackState = PlaybackSnapshot(
              playing = true,
              positionMs = 15_000L,
              durationMs = currentTrack.durationMs,
              currentIndex = 0,
              currentTrack = currentTrack,
              queue = tracks,
              isFavorite = favIds.contains(currentTrack.id),
            ),
            lyricsState = sampleLyrics(),
            customPlaylistNames = customPlaylists.map { it.name },
            customPlaylists = customPlaylists,
            favoriteCount = favoriteTracks.size,
            onClose = {},
            onPlayPause = {},
            onNext = {},
            onPrevious = {},
            onSeekTo = {},
            onToggleFavorite = {
              val next = if (favIds.contains(currentTrack.id)) {
                favIds - currentTrack.id
              } else {
                favIds + currentTrack.id
              }
              scope.launch { repo.syncFavorites(next) }
            },
            onToggleShuffle = {},
            onCycleRepeat = {},
            onJumpToQueueIndex = {},
            onAddTrackToPlaylist = { plName, id ->
              scope.launch { repo.addTracksToPlaylist(plName, listOf(id)) }
            },
            onCreatePlaylist = { name ->
              scope.launch { repo.createPlaylist(name) }
            },
            onCreatePlaylistWithTrack = { name, id ->
              scope.launch { repo.addTracksToPlaylist(name, listOf(id)) }
            },
            onOpenLyrics = {},
            onOpenEqualizer = {},
            onOpenCutter = {},
          )
        } else {
          MusicLibraryScreen(
            tracks = tracks,
            allTracksCount = tracks.size,
            artists = emptyList(),
            customPlaylists = customPlaylists,
            favoriteIds = favIds,
            favoriteTracks = favoriteTracks,
            mostPlayedTracks = emptyList(),
            recentlyPlayedTracks = emptyList(),
            currentPlayingTrackId = currentTrack.id,
            isPlaying = true,
            query = "",
            sortOrder = TrackSortOrder.DEFAULT,
            hasMediaPermission = true,
            onGrantPermission = {},
            onQueryChange = {},
            onSortOrderChange = {},
            onMoveTrack = { _, _ -> },
            onPlayTrack = { _, _ -> },
            onShuffleAll = {},
            onToggleFavorite = {},
            onCreatePlaylist = { name -> scope.launch { repo.createPlaylist(name) } },
            onRenamePlaylist = { _, _ -> },
            onDeletePlaylist = {},
            onAddTrackToPlaylist = { plName, id -> scope.launch { repo.addTracksToPlaylist(plName, listOf(id)) } },
            onOpenArtist = {},
            onOpenPlaylist = { _, _ -> },
            onOpenLyrics = {},
            onOpenEqualizer = {},
            onOpenCutter = {},
          )
        }
      }
    }

    composeRule.waitForIdle()

    // Open Add to Playlist card in Arabic
    composeRule.onNodeWithTag("player_playlist_add_button").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("add_to_playlist_dialog").assertIsDisplayed()

    // Only Favorites smart playlist + user custom playlists appear; other smart playlists do NOT appear
    composeRule.onNodeWithTag("pick_playlist_favorites").assertIsDisplayed()
    composeRule.onNodeWithText("المفضلة").assertIsDisplayed()
    composeRule.onNodeWithTag("pick_playlist_Roadtrip").assertIsDisplayed()
    composeRule.onNodeWithText("الأكثر تشغيلاً").assertDoesNotExist()
    composeRule.onNodeWithText("المشغلة مؤخراً").assertDoesNotExist()

    // Switch to English and check smart exclusions + labels
    language = AppLanguage.EN
    composeRule.waitForIdle()
    composeRule.onNodeWithText("Favorites").assertIsDisplayed()
    composeRule.onNodeWithText("Most Played").assertDoesNotExist()
    composeRule.onNodeWithText("Recently Played").assertDoesNotExist()

    // Click Favorites -> adds song to Favorites
    composeRule.onNodeWithTag("pick_playlist_favorites").performClick()
    composeRule.waitForIdle()
    assertEquals(setOf("t1"), runBlocking { repo.favoriteIdsFlow.first() })

    // Reopen -> Favorites shows checkmark, clicking again does NOT remove or duplicate
    composeRule.onNodeWithTag("player_playlist_add_button").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("pick_playlist_favorites_added", useUnmergedTree = true).assertIsDisplayed()
    composeRule.onNodeWithTag("pick_playlist_favorites").performClick()
    composeRule.waitForIdle()
    assertEquals(setOf("t1"), runBlocking { repo.favoriteIdsFlow.first() })

    // Add to existing custom playlist "Roadtrip" twice -> deduplicated cleanly
    composeRule.onNodeWithTag("player_playlist_add_button").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("pick_playlist_Roadtrip").performClick()
    composeRule.waitForIdle()

    composeRule.onNodeWithTag("player_playlist_add_button").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("pick_playlist_Roadtrip_added", useUnmergedTree = true).assertIsDisplayed()
    composeRule.onNodeWithTag("pick_playlist_Roadtrip").performClick()
    composeRule.waitForIdle()
    assertEquals(listOf("t1"), runBlocking { repo.customPlaylistsMapFlow.first()["Roadtrip"] })

    // Create a brand new playlist directly from the player card -> automatically includes t1
    composeRule.onNodeWithTag("player_playlist_add_button").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("dialog_new_playlist_btn").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("playlist_name_input").performTextInput("Night Drive")
    composeRule.onNodeWithTag("playlist_dialog_confirm").performClick()
    composeRule.waitForIdle()

    val persistedMap = runBlocking { repo.customPlaylistsMapFlow.first() }
    assertEquals(listOf("t1"), persistedMap["Night Drive"])
    assertEquals(listOf("t1"), persistedMap["Roadtrip"])

    // Reopen dialog in player -> new playlist immediately visible with checkmark
    composeRule.onNodeWithTag("player_playlist_add_button").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("pick_playlist_Night Drive").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithTag("pick_playlist_Night Drive_added", useUnmergedTree = true).assertIsDisplayed()
    composeRule.onNodeWithText("Cancel").performClick()
    composeRule.waitForIdle()

    // Switch immediately to Playlists tab -> Favorites + both custom playlists reflect immediately
    showLibraryPlaylists = true
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("tab_playlists").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("smart_playlist_favorites").assertIsDisplayed()
    composeRule.onNodeWithTag("custom_playlist_Roadtrip").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithTag("custom_playlist_Night Drive").performScrollTo().assertIsDisplayed()

    // Simulate closing and reopening the app with a fresh DataStore instance on the same file
    firstScope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
    val reopenScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main.immediate)
    val reopenedStore = PreferenceDataStoreFactory.create(scope = reopenScope) { storeFile }
    val reopenedRepo = UserPreferencesRepository.createForTesting(context, reopenedStore)
    val reopenedMap = runBlocking { reopenedRepo.customPlaylistsMapFlow.first() }
    val reopenedFavs = runBlocking { reopenedRepo.favoriteIdsFlow.first() }
    assertEquals(listOf("t1"), reopenedMap["Night Drive"])
    assertEquals(listOf("t1"), reopenedMap["Roadtrip"])
    assertEquals(setOf("t1"), reopenedFavs)
    reopenScope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
  }

  @Test
  @Config(qualifiers = "w411dp-h915dp")
  fun `unified 3D concave Play Pause button works in Portrait and MiniPlayer with smooth toggle and skips untouched`() {
    val track = sampleTracks().first()
    var playing by mutableStateOf(false)
    var playPauseClicks = 0
    var nextClicks = 0
    var prevClicks = 0
    var showMiniOnly by mutableStateOf(false)

    composeRule.setContent {
      SonvaTheme(language = AppLanguage.AR) {
        val snap = PlaybackSnapshot(
          playing = playing,
          positionMs = 30_000L,
          durationMs = track.durationMs,
          currentIndex = 0,
          currentTrack = track,
          queue = sampleTracks(),
        )
        if (!showMiniOnly) {
          MusicPlayerScreen(
            playbackState = snap,
            lyricsState = sampleLyrics(),
            customPlaylistNames = emptyList(),
            onClose = {},
            onPlayPause = {
              playPauseClicks++
              playing = !playing
            },
            onNext = { nextClicks++ },
            onPrevious = { prevClicks++ },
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
          )
        } else {
          MiniPlayer(
            playbackState = snap,
            onOpenPlayer = {},
            onPlayPause = {
              playPauseClicks++
              playing = !playing
            },
            onNext = { nextClicks++ },
            onPrevious = { prevClicks++ },
          )
        }
      }
    }

    composeRule.waitForIdle()
    val portraitNode = composeRule.onNodeWithTag("player_play_pause_button").fetchSemanticsNode()
    val portraitSpec = portraitNode.config[ConcavePlayPauseSpecKey]
    assertTrue(portraitSpec.isRecessedConcave)
    assertTrue(portraitSpec.innerShadowAlpha > 0f)
    assertTrue(portraitSpec.oppositeHighlightAlpha > 0f)
    assertEquals(68f, portraitSpec.sizeDp, 0.1f)
    assertFalse(portraitSpec.playing)

    // Prev/Next buttons do NOT share the concave centerpiece style
    val prevNode = composeRule.onNodeWithTag("player_prev_button").fetchSemanticsNode()
    assertFalse(prevNode.config.contains(ConcavePlayPauseSpecKey))

    // Tapping toggles Play -> Pause smoothly and keeps skip buttons responsive
    composeRule.onNodeWithTag("player_play_pause_button").performClick()
    composeRule.waitForIdle()
    assertTrue(composeRule.onNodeWithTag("player_play_pause_button").fetchSemanticsNode().config[ConcavePlayPauseSpecKey].playing)
    composeRule.onNodeWithTag("player_next_button").performClick()
    composeRule.onNodeWithTag("player_prev_button").performClick()
    composeRule.waitForIdle()
    assertEquals(1, playPauseClicks)
    assertEquals(1, nextClicks)
    assertEquals(1, prevClicks)

    // Switch to MiniPlayer -> verifies identical unified concave 3D spec scaled to 46.dp
    showMiniOnly = true
    composeRule.waitForIdle()
    val miniNode = composeRule.onNodeWithTag("mini_play_pause_button").fetchSemanticsNode()
    val miniSpec = miniNode.config[ConcavePlayPauseSpecKey]
    assertTrue(miniSpec.isRecessedConcave)
    assertTrue(miniSpec.innerShadowAlpha > 0f)
    assertTrue(miniSpec.oppositeHighlightAlpha > 0f)
    assertEquals(46f, miniSpec.sizeDp, 0.1f)
    assertTrue(miniSpec.playing)

    composeRule.onNodeWithTag("mini_play_pause_button").performClick()
    composeRule.onNodeWithTag("mini_next_button").performClick()
    composeRule.onNodeWithTag("mini_prev_button").performClick()
    composeRule.waitForIdle()
    assertFalse(composeRule.onNodeWithTag("mini_play_pause_button").fetchSemanticsNode().config[ConcavePlayPauseSpecKey].playing)
    assertEquals(2, playPauseClicks)
    assertEquals(2, nextClicks)
    assertEquals(2, prevClicks)
  }

  @Test
  @Config(qualifiers = "w840dp-h411dp")
  fun `landscape Play Pause button uses unified 3D concave spec adapted to 50dp and displays player action controls`() {
    var playing by mutableStateOf(false)
    var nextClicks = 0
    var prevClicks = 0
    var eqClicks = 0
    var cutterClicks = 0
    var closeClicks = 0
    val tracks = sampleTracks()

    composeRule.setContent {
      SonvaTheme(language = AppLanguage.EN) {
        MusicPlayerScreen(
          playbackState = PlaybackSnapshot(
            playing = playing,
            positionMs = 40_000L,
            durationMs = 200_000L,
            currentIndex = 0,
            currentTrack = tracks.first(),
            queue = tracks,
          ),
          lyricsState = sampleLyrics(),
          customPlaylistNames = listOf("Chill"),
          onClose = { closeClicks++ },
          onPlayPause = { playing = !playing },
          onNext = { nextClicks++ },
          onPrevious = { prevClicks++ },
          onSeekTo = {},
          onToggleFavorite = {},
          onToggleShuffle = {},
          onCycleRepeat = {},
          onJumpToQueueIndex = {},
          onAddTrackToPlaylist = { _, _ -> },
          onCreatePlaylist = {},
          onOpenLyrics = {},
          onOpenEqualizer = { eqClicks++ },
          onOpenCutter = { cutterClicks++ },
        )
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("player_close_button").assertIsDisplayed()
    composeRule.onNodeWithTag("player_options_pill").assertIsDisplayed()
    composeRule.onNodeWithTag("player_playlist_add_button").assertIsDisplayed()
    composeRule.onNodeWithTag("player_dock_eq_button").assertIsDisplayed()
    composeRule.onNodeWithTag("player_dock_cutter_button").assertIsDisplayed()

    composeRule.onNodeWithTag("player_dock_eq_button").performClick()
    composeRule.onNodeWithTag("player_dock_cutter_button").performClick()
    composeRule.onNodeWithTag("player_close_button").performClick()
    assertEquals(1, eqClicks)
    assertEquals(1, cutterClicks)
    assertEquals(1, closeClicks)

    composeRule.onNodeWithTag("player_playlist_add_button").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("add_to_playlist_dialog").assertIsDisplayed()
    composeRule.onNodeWithText("Cancel").performClick()
    composeRule.waitForIdle()

    val landscapeNode = composeRule.onNodeWithTag("player_play_pause_button").fetchSemanticsNode()
    val spec = landscapeNode.config[ConcavePlayPauseSpecKey]
    assertTrue(spec.isRecessedConcave)
    assertTrue(spec.innerShadowAlpha > 0f)
    assertTrue(spec.oppositeHighlightAlpha > 0f)
    assertEquals(50f, spec.sizeDp, 0.1f)
    assertFalse(spec.playing)

    composeRule.onNodeWithTag("player_play_pause_button").performClick()
    composeRule.onNodeWithTag("player_next_button").performClick()
    composeRule.onNodeWithTag("player_prev_button").performClick()
    composeRule.waitForIdle()

    assertTrue(composeRule.onNodeWithTag("player_play_pause_button").fetchSemanticsNode().config[ConcavePlayPauseSpecKey].playing)
    assertEquals(1, nextClicks)
    assertEquals(1, prevClicks)
  }

  @Test
  @Config(qualifiers = "w411dp-h915dp")
  fun `lyrics screen uses unified 3D concave Play Pause button and slim LTR seek bar matching player`() {
    var playing by mutableStateOf(false)
    var positionMs by mutableLongStateOf(40_000L)
    var playPauseClicks = 0
    var nextClicks = 0
    var prevClicks = 0
    val tracks = sampleTracks()

    composeRule.setContent {
      SonvaTheme(language = AppLanguage.AR) {
        LyricsScreen(
          track = tracks.first(),
          playbackState = PlaybackSnapshot(
            playing = playing,
            positionMs = positionMs,
            durationMs = 200_000L,
            currentIndex = 0,
            currentTrack = tracks.first(),
            queue = tracks,
          ),
          lyricsState = sampleLyrics(),
          onFetchOnline = {},
          onSeekTo = { positionMs = it },
          onOpenEdit = {},
          onBack = {},
          onPlayPause = {
            playPauseClicks++
            playing = !playing
          },
          onNext = { nextClicks++ },
          onPrevious = { prevClicks++ },
        )
      }
    }

    composeRule.waitForIdle()
    val lyricsPlayNode = composeRule.onNodeWithTag("lyrics_play_pause_btn").fetchSemanticsNode()
    val spec = lyricsPlayNode.config[ConcavePlayPauseSpecKey]
    assertTrue(spec.isRecessedConcave)
    assertTrue(spec.innerShadowAlpha > 0f)
    assertTrue(spec.oppositeHighlightAlpha > 0f)
    assertEquals(58f, spec.sizeDp, 0.1f)
    assertFalse(spec.playing)

    val prevBounds = composeRule.onNodeWithTag("lyrics_prev_btn").fetchSemanticsNode().boundsInRoot
    val playBounds = lyricsPlayNode.boundsInRoot
    val nextBounds = composeRule.onNodeWithTag("lyrics_next_btn").fetchSemanticsNode().boundsInRoot
    assertTrue("Lyrics transport stays LTR: prev=$prevBounds play=$playBounds next=$nextBounds", prevBounds.left < playBounds.left && playBounds.left < nextBounds.left)

    composeRule.onNodeWithTag("lyrics_play_pause_btn").performClick()
    composeRule.onNodeWithTag("lyrics_next_btn").performClick()
    composeRule.onNodeWithTag("lyrics_prev_btn").performClick()
    composeRule.waitForIdle()
    assertTrue(composeRule.onNodeWithTag("lyrics_play_pause_btn").fetchSemanticsNode().config[ConcavePlayPauseSpecKey].playing)
    assertEquals(1, playPauseClicks)
    assertEquals(1, nextClicks)
    assertEquals(1, prevClicks)

    val sliderBounds = composeRule.onNodeWithTag("lyrics_seek_slider").fetchSemanticsNode().boundsInRoot
    val trackBounds = composeRule.onNodeWithTag("lyrics_seek_track", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
    val thumbBoundsStart = composeRule.onNodeWithTag("lyrics_seek_thumb", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
    assertTrue("Touch target height >= 44px (was ${sliderBounds.height})", sliderBounds.height >= 44f)
    assertTrue("Slim seek track <= 4px (was ${trackBounds.height})", trackBounds.height <= 4f)
    assertTrue("Slim seek thumb <= 20px (was ${thumbBoundsStart.width})", thumbBoundsStart.width <= 20f)

    composeRule.onNodeWithTag("lyrics_seek_slider").performTouchInput {
      swipeRight(startX = width * 0.20f, endX = width * 0.85f)
    }
    composeRule.waitForIdle()
    assertTrue("Swiping right in Arabic lyrics screen must seek forward (was $positionMs)", positionMs > 40_000L)
  }
}
