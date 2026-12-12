package com.example

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import com.example.data.model.AppLanguage
import com.example.data.model.AudioTrack
import com.example.data.model.PlaybackSnapshot
import com.example.data.model.PlaylistSummary
import com.example.data.model.QueueEntry
import com.example.data.model.QueueEntryOrigin
import com.example.data.model.QueueSource
import com.example.data.model.TrackSortOrder
import com.example.playback.QueueReorderResolver
import com.example.ui.commitReorderAndSync
import com.example.ui.resolvePlaylistQueueSource
import com.example.ui.screens.ArtistDetailScreen
import com.example.ui.screens.LibraryDragDropState
import com.example.ui.screens.MusicLibraryScreen
import com.example.ui.screens.PlaylistDetailScreen
import com.example.ui.screens.VisibleTrackLayoutCandidate
import com.example.ui.screens.findMiddleVisibleTrackId
import com.example.ui.theme.SonvaTheme
import com.example.ui.viewmodel.CustomOrderCommitResult
import com.example.ui.viewmodel.LibraryOrderCoordinator
import com.example.ui.viewmodel.SonvaLibraryViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase4DragDropAndPlaybackWiringTest {

  @get:Rule
  val composeRule = createComposeRule()

  private fun track(id: String, title: String = "Track $id", artist: String = "Artist $id") = AudioTrack(
    id = id,
    uri = "content://media/external/audio/media/$id",
    title = title,
    artist = artist,
    album = "Album $id",
    durationMs = 180_000L,
  )

  private fun sampleTracks(count: Int): List<AudioTrack> = (1..count).map { idx ->
    track(idx.toString(), title = "Song $idx", artist = "Artist $idx")
  }

  private fun stepDragDown(nodeTag: String, totalDeltaY: Float, steps: Int = 6) {
    val stepY = totalDeltaY / steps
    composeRule.onNodeWithTag(nodeTag).performTouchInput {
      down(center)
    }
    composeRule.mainClock.advanceTimeBy(600L)
    composeRule.waitForIdle()
    repeat(steps) {
      composeRule.onNodeWithTag(nodeTag).performTouchInput {
        moveBy(Offset(0f, stepY))
      }
      composeRule.waitForIdle()
    }
    composeRule.onNodeWithTag(nodeTag).performTouchInput {
      up()
    }
    composeRule.waitForIdle()
  }

  @Test
  fun `long-press drag in DEFAULT sort removes legacy handles, reorders optimistically, and commits once on drop`() {
    val initial = sampleTracks(4)
    val persistedOrders = mutableListOf<List<String>>()
    val syncedMoves = mutableListOf<Pair<String, List<String>>>()
    var playCalls = 0

    composeRule.setContent {
      var tracks by remember { mutableStateOf(initial) }
      SonvaTheme(language = AppLanguage.EN) {
        MusicLibraryScreen(
          tracks = tracks,
          allTracksCount = tracks.size,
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
          onPlayTrack = { _, _ -> playCalls++ },
          onPlayWithSource = { _, _, _ -> playCalls++ },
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
          onMoveTrackOptimistically = { from, to ->
            val mutable = tracks.toMutableList()
            val moved = mutable.removeAt(from)
            mutable.add(to, moved)
            tracks = mutable
            mutable.map { it.id }
          },
          onCommitReorder = { movedTrackId, finalOrderedIds ->
            persistedOrders += finalOrderedIds
            syncedMoves += movedTrackId to finalOrderedIds
            CustomOrderCommitResult.Saved(finalOrderedIds)
          },
        )
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("track_reorder_1").assertDoesNotExist()

    composeRule.onNodeWithTag("track_card_1").performTouchInput {
      down(center)
    }
    composeRule.mainClock.advanceTimeBy(600L)
    composeRule.waitForIdle()

    composeRule.onNodeWithTag("track_card_1").performTouchInput {
      moveBy(Offset(0f, 130f))
    }
    composeRule.waitForIdle()
    assertEquals(0, persistedOrders.size)
    assertEquals(0, syncedMoves.size)

    composeRule.onNodeWithTag("all_songs_lazy_column").performTouchInput { up() }
    composeRule.waitForIdle()

    assertEquals(1, persistedOrders.size)
    assertEquals(listOf("2", "1", "3", "4"), persistedOrders.single())
    assertEquals("1" to listOf("2", "1", "3", "4"), syncedMoves.single())
    assertEquals(0, playCalls)
  }

  @Test
  fun `drag is disabled during active search`() {
    val initial = listOf(
      track("1", title = "Delta", artist = "Zed"),
      track("2", title = "Alpha", artist = "Amy"),
      track("3", title = "Gamma", artist = "Ben"),
    )
    var optimisticMoves = 0
    var commits = 0

    composeRule.setContent {
      val visible = SonvaLibraryViewModel.filterAndSortTracks(initial, "a", TrackSortOrder.DEFAULT, emptyList())
      SonvaTheme(language = AppLanguage.EN) {
        MusicLibraryScreen(
          tracks = visible,
          allTracksCount = initial.size,
          artists = emptyList(),
          customPlaylists = emptyList(),
          favoriteIds = emptySet(),
          favoriteTracks = emptyList(),
          mostPlayedTracks = emptyList(),
          recentlyPlayedTracks = emptyList(),
          currentPlayingTrackId = null,
          isPlaying = false,
          query = "a",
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
          onMoveTrackOptimistically = { _, _ -> optimisticMoves++; null },
          onCommitReorder = { _, ids -> commits++; CustomOrderCommitResult.Saved(ids) },
        )
      }
    }

    composeRule.waitForIdle()
    stepDragDown("track_card_1", 200f)
    assertEquals(0, optimisticMoves)
    assertEquals(0, commits)
  }

  @Test
  fun `drag is disabled during TITLE and ARTIST sort`() {
    val initial = listOf(
      track("1", title = "Delta", artist = "Zed"),
      track("2", title = "Alpha", artist = "Amy"),
      track("3", title = "Gamma", artist = "Ben"),
    )
    var sortOrder by mutableStateOf(TrackSortOrder.TITLE)
    var optimisticMoves = 0
    var commits = 0

    composeRule.setContent {
      val visible = SonvaLibraryViewModel.filterAndSortTracks(initial, "", sortOrder, emptyList())
      SonvaTheme(language = AppLanguage.EN) {
        MusicLibraryScreen(
          tracks = visible,
          allTracksCount = initial.size,
          artists = emptyList(),
          customPlaylists = emptyList(),
          favoriteIds = emptySet(),
          favoriteTracks = emptyList(),
          mostPlayedTracks = emptyList(),
          recentlyPlayedTracks = emptyList(),
          currentPlayingTrackId = null,
          isPlaying = false,
          query = "",
          sortOrder = sortOrder,
          hasMediaPermission = true,
          onGrantPermission = {},
          onQueryChange = {},
          onSortOrderChange = { sortOrder = it },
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
          onMoveTrackOptimistically = { _, _ -> optimisticMoves++; null },
          onCommitReorder = { _, ids -> commits++; CustomOrderCommitResult.Saved(ids) },
        )
      }
    }

    composeRule.waitForIdle()
    stepDragDown("track_card_2", 200f)
    assertEquals(0, optimisticMoves)
    assertEquals(0, commits)

    composeRule.runOnIdle { sortOrder = TrackSortOrder.ARTIST }
    composeRule.waitForIdle()
    stepDragDown("track_card_2", 200f)
    assertEquals(0, optimisticMoves)
    assertEquals(0, commits)
  }

  @Test
  fun `short tap plays song and MoreVert opens action sheet without conflicting with drag`() {
    val tracks = sampleTracks(3)
    val playedCalls = mutableListOf<Triple<List<String>, Int, QueueSource>>()
    var optimisticMoves = 0

    composeRule.setContent {
      SonvaTheme(language = AppLanguage.EN) {
        MusicLibraryScreen(
          tracks = tracks,
          allTracksCount = tracks.size,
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
          onPlayWithSource = { list, idx, src -> playedCalls += Triple(list.map { it.id }, idx, src) },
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
          onMoveTrackOptimistically = { _, _ -> optimisticMoves++; null },
        )
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("track_card_2").performClick()
    composeRule.waitForIdle()
    assertEquals(1, playedCalls.size)
    assertEquals(Triple(listOf("1", "2", "3"), 1, QueueSource.ALL_SONGS), playedCalls.single())
    assertEquals(0, optimisticMoves)

    stepDragDown("track_more_1", 180f)
    assertEquals(0, optimisticMoves)

    composeRule.onNodeWithTag("track_more_1").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("sheet_play_now_btn").assertIsDisplayed()
    composeRule.onNodeWithTag("sheet_play_next_btn").assertIsDisplayed()
  }

  @Test
  fun `normal vertical scrolling works cleanly without starting reorder`() {
    val tracks = sampleTracks(25)
    var optimisticMoves = 0
    var commits = 0

    composeRule.setContent {
      SonvaTheme(language = AppLanguage.EN) {
        Box(modifier = Modifier.width(380.dp).height(480.dp)) {
          MusicLibraryScreen(
            tracks = tracks,
            allTracksCount = tracks.size,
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
            onMoveTrackOptimistically = { _, _ -> optimisticMoves++; null },
            onCommitReorder = { _, ids -> commits++; CustomOrderCommitResult.Saved(ids) },
          )
        }
      }
    }

    composeRule.waitForIdle()
    assertTrue(composeRule.onAllNodesWithTag("track_card_20").fetchSemanticsNodes().isEmpty())

    repeat(4) {
      composeRule.onNodeWithTag("all_songs_lazy_column").performTouchInput {
        swipeUp()
      }
      composeRule.waitForIdle()
    }

    assertTrue(
      composeRule.onAllNodesWithTag("track_card_15").fetchSemanticsNodes().isNotEmpty() ||
        composeRule.onAllNodesWithTag("track_card_18").fetchSemanticsNodes().isNotEmpty() ||
        composeRule.onAllNodesWithTag("track_card_20").fetchSemanticsNodes().isNotEmpty(),
    )
    assertEquals(0, optimisticMoves)
    assertEquals(0, commits)
  }

  @Test
  fun `auto-scroll computes edge velocities and scrolls LazyColumn while dragging near bottom edge`() {
    val topStep = LibraryDragDropState.computeAutoScrollStepPx(
      pointerYInViewport = 10f,
      viewportHeightPx = 1000f,
      thresholdPx = 100f,
      maxSpeedPxPerFrame = 20f,
      canScrollBackward = true,
      canScrollForward = true,
    )
    assertTrue("Expected negative auto-scroll at top edge, got $topStep", topStep < 0f)

    assertEquals(
      0f,
      LibraryDragDropState.computeAutoScrollStepPx(
        pointerYInViewport = 10f,
        viewportHeightPx = 1000f,
        thresholdPx = 100f,
        maxSpeedPxPerFrame = 20f,
        canScrollBackward = false,
        canScrollForward = true,
      ),
      0.001f,
    )

    assertEquals(
      0f,
      LibraryDragDropState.computeAutoScrollStepPx(
        pointerYInViewport = 500f,
        viewportHeightPx = 1000f,
        thresholdPx = 100f,
        maxSpeedPxPerFrame = 20f,
        canScrollBackward = true,
        canScrollForward = true,
      ),
      0.001f,
    )

    val bottomStep = LibraryDragDropState.computeAutoScrollStepPx(
      pointerYInViewport = 990f,
      viewportHeightPx = 1000f,
      thresholdPx = 100f,
      maxSpeedPxPerFrame = 20f,
      canScrollBackward = true,
      canScrollForward = true,
    )
    assertTrue("Expected positive auto-scroll at bottom edge, got $bottomStep", bottomStep > 0f)

    val initial = sampleTracks(25)
    composeRule.setContent {
      var tracks by remember { mutableStateOf(initial) }
      SonvaTheme(language = AppLanguage.EN) {
        Box(modifier = Modifier.width(380.dp).height(460.dp)) {
          MusicLibraryScreen(
            tracks = tracks,
            allTracksCount = tracks.size,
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
            onMoveTrackOptimistically = { from, to ->
              val mutable = tracks.toMutableList()
              val moved = mutable.removeAt(from)
              mutable.add(to, moved)
              tracks = mutable
              mutable.map { it.id }
            },
            onCommitReorder = { _, ids -> CustomOrderCommitResult.Saved(ids) },
          )
        }
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("track_card_1").performTouchInput {
      down(center)
    }
    composeRule.mainClock.advanceTimeBy(600L)
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("track_card_1").performTouchInput {
      moveBy(Offset(0f, 260f))
    }
    composeRule.mainClock.advanceTimeBy(450L)
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("all_songs_lazy_column").performTouchInput { up() }
    composeRule.waitForIdle()

    assertTrue(
      composeRule.onAllNodesWithTag("track_card_2").fetchSemanticsNodes().isEmpty() ||
        composeRule.onAllNodesWithTag("track_card_10").fetchSemanticsNodes().isNotEmpty(),
    )
  }

  @Test
  fun `canceling drag reverts optimistic order with zero writes and zero playback sync`() {
    val initial = sampleTracks(3)
    var cancelCount = 0
    var commits = 0

    composeRule.setContent {
      SonvaTheme(language = AppLanguage.EN) {
        MusicLibraryScreen(
          tracks = initial,
          allTracksCount = initial.size,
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
          onMoveTrackOptimistically = { from, to ->
            val m = initial.map { it.id }.toMutableList()
            val item = m.removeAt(from)
            m.add(to, item)
            m
          },
          onCancelReorder = { cancelCount++ },
          onCommitReorder = { _, ids -> commits++; CustomOrderCommitResult.Saved(ids) },
        )
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("track_card_1").performTouchInput {
      down(center)
      advanceEventTime(650L)
      cancel()
    }
    composeRule.waitForIdle()

    assertTrue(cancelCount >= 1)
    assertEquals(0, commits)
  }

  @Test
  fun `commitReorderAndSync syncs Playback Queue ONLY on Saved and skips sync + rolls back on Failed`() = runTest {
    val tracks = sampleTracks(3)
    val events = mutableListOf<String>()
    var failPersistence = false
    val coordinator = LibraryOrderCoordinator { order ->
      if (failPersistence) {
        events += "persist_failed"
        throw IOException("Storage unavailable")
      }
      events += "persisted:${order.joinToString(",")}"
    }
    val initialOrder = listOf("1", "2", "3")
    coordinator.onSavedOrderObserved(initialOrder)

    assertTrue(
      coordinator.updateOptimisticOrder(
        orderedIds = listOf("2", "3", "1"),
        tracks = tracks,
        sortOrder = TrackSortOrder.DEFAULT,
        query = "",
      )
    )
    assertTrue("No persistence should occur before drop", events.isEmpty())

    val savedResult = commitReorderAndSync(
      movedTrackId = "1",
      finalOrderedIds = listOf("2", "3", "1"),
      commit = { ids ->
        coordinator.commitCustomOrder(
          finalOrderedIds = ids,
          tracksProvider = { tracks },
          sortOrderProvider = { TrackSortOrder.DEFAULT },
          queryProvider = { "" },
          savedOrderProvider = { initialOrder },
        )
      },
      cancelOptimistic = coordinator::cancelOptimisticOrder,
      syncPlayback = { movedId, ordered ->
        events += "sync:$movedId:${ordered.joinToString(",")}"
      },
    )
    assertTrue(savedResult is CustomOrderCommitResult.Saved)
    assertEquals(listOf("persisted:2,3,1", "sync:1:2,3,1"), events)

    events.clear()
    failPersistence = true
    assertTrue(
      coordinator.updateOptimisticOrder(
        orderedIds = listOf("3", "2", "1"),
        tracks = tracks,
        sortOrder = TrackSortOrder.DEFAULT,
        query = "",
      )
    )
    val failedResult = commitReorderAndSync(
      movedTrackId = "3",
      finalOrderedIds = listOf("3", "2", "1"),
      commit = { ids ->
        coordinator.commitCustomOrder(
          finalOrderedIds = ids,
          tracksProvider = { tracks },
          sortOrderProvider = { TrackSortOrder.DEFAULT },
          queryProvider = { "" },
          savedOrderProvider = { initialOrder },
        )
      },
      cancelOptimistic = coordinator::cancelOptimisticOrder,
      syncPlayback = { movedId, ordered ->
        events += "sync:$movedId:${ordered.joinToString(",")}"
      },
    )
    assertTrue(failedResult is CustomOrderCommitResult.Failed)
    assertEquals(listOf("persist_failed"), events)
    val effective = coordinator.computeDisplayedTracks(
      tracks = tracks,
      query = "",
      sortOrder = TrackSortOrder.DEFAULT,
      savedOrder = initialOrder,
      optimisticOrder = coordinator.optimisticOrderIds.value,
      filterAndSort = SonvaLibraryViewModel::filterAndSortTracks,
    ).map { it.id }
    assertEquals(listOf("2", "3", "1"), effective)
  }

  @Test
  fun `playback queue sync only applies to ALL_SONGS and ignores every other QueueSource`() {
    val queue = sampleTracks(3).map { t -> QueueEntry(entryId = "e-${t.id}", track = t, origin = QueueEntryOrigin.SOURCE_TRACK) }
    val newOrder = listOf("3", "1", "2")

    QueueSource.entries.forEach { source ->
      val decision = QueueReorderResolver.resolveLibraryTrackMove(
        queueEntries = queue,
        queueSource = source,
        currentQueueIndex = 0,
        movedTrackId = "3",
        newLibraryOrderIds = newOrder,
      )
      if (source == QueueSource.ALL_SONGS) {
        assertTrue(decision is QueueReorderResolver.MoveDecision.Move)
      } else {
        assertTrue("Expected Ignored for $source", decision is QueueReorderResolver.MoveDecision.Ignored)
        assertEquals(
          QueueReorderResolver.SyncIgnoreReason.UNSUPPORTED_SOURCE,
          (decision as QueueReorderResolver.MoveDecision.Ignored).reason,
        )
      }
    }
  }

  @Test
  fun `all playback paths pass the exact expected QueueSource`() {
    val tracks = sampleTracks(3)
    val artistTracks = listOf(tracks[0], tracks[1])
    val playlist = PlaylistSummary(name = "RoadTrip", tracks = listOf(tracks[2], tracks[0]), isSmart = false)

    val playedSources = mutableListOf<QueueSource>()
    val playAllSources = mutableListOf<QueueSource>()
    val shuffleSources = mutableListOf<QueueSource>()

    var subTab by mutableIntStateOf(0)
    var sortOrder by mutableStateOf(TrackSortOrder.DEFAULT)
    var query by mutableStateOf("")

    composeRule.setContent {
      val visible = SonvaLibraryViewModel.filterAndSortTracks(tracks, query, sortOrder, emptyList())
      SonvaTheme(language = AppLanguage.EN) {
        MusicLibraryScreen(
          tracks = visible,
          allTracksCount = tracks.size,
          artists = listOf("Artist 1" to artistTracks),
          customPlaylists = listOf(playlist),
          favoriteIds = setOf("1"),
          favoriteTracks = listOf(tracks[0]),
          mostPlayedTracks = listOf(tracks[1]),
          recentlyPlayedTracks = listOf(tracks[2]),
          currentPlayingTrackId = null,
          isPlaying = false,
          query = query,
          sortOrder = sortOrder,
          hasMediaPermission = true,
          selectedSubTab = subTab,
          onGrantPermission = {},
          onQueryChange = { query = it },
          onSortOrderChange = { sortOrder = it },
          onPlayTrack = { _, _ -> },
          onPlayWithSource = { _, _, source -> playedSources += source },
          onPlayAllFromLibrary = { _, source -> playAllSources += source },
          onShuffleAll = {},
          onShuffleAllWithSource = { _, source -> shuffleSources += source },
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
    composeRule.onNodeWithTag("track_card_1").performClick()
    composeRule.onNodeWithTag("play_all_button").performClick()
    composeRule.onNodeWithTag("shuffle_all_button").performClick()

    composeRule.runOnIdle { sortOrder = TrackSortOrder.TITLE }
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("track_card_1").performClick()
    composeRule.onNodeWithTag("play_all_button").performClick()
    composeRule.onNodeWithTag("shuffle_all_button").performClick()

    composeRule.runOnIdle { sortOrder = TrackSortOrder.ARTIST }
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("track_card_1").performClick()
    composeRule.onNodeWithTag("play_all_button").performClick()
    composeRule.onNodeWithTag("shuffle_all_button").performClick()

    composeRule.runOnIdle {
      sortOrder = TrackSortOrder.DEFAULT
      query = "Song"
    }
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("track_card_1").performClick()
    composeRule.onNodeWithTag("play_all_button").performClick()
    composeRule.onNodeWithTag("shuffle_all_button").performClick()

    composeRule.runOnIdle {
      query = ""
      subTab = 1
    }
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("artist_play_Artist 1").performClick()

    composeRule.runOnIdle { subTab = 2 }
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("playlists_lazy_column").performScrollToNode(hasTestTag("smart_playlist_recent_play"))
    composeRule.onNodeWithTag("smart_playlist_recent_play").performClick()
    composeRule.onNodeWithTag("playlists_lazy_column").performScrollToNode(hasTestTag("smart_playlist_favorites_play"))
    composeRule.onNodeWithTag("smart_playlist_favorites_play").performClick()
    composeRule.onNodeWithTag("playlists_lazy_column").performScrollToNode(hasTestTag("smart_playlist_most_played_play"))
    composeRule.onNodeWithTag("smart_playlist_most_played_play").performClick()
    composeRule.onNodeWithTag("playlists_lazy_column").performScrollToNode(hasTestTag("custom_playlist_RoadTrip_play"))
    composeRule.onNodeWithTag("custom_playlist_RoadTrip_play").performClick()

    assertEquals(
      listOf(
        QueueSource.ALL_SONGS,
        QueueSource.SORTED_LIBRARY,
        QueueSource.SORTED_LIBRARY,
        QueueSource.SEARCH_FILTERED,
        QueueSource.ARTIST,
        QueueSource.SMART_PLAYLIST,
        QueueSource.SMART_PLAYLIST,
        QueueSource.SMART_PLAYLIST,
        QueueSource.CUSTOM_PLAYLIST,
      ),
      playedSources,
    )
    assertEquals(
      listOf(
        QueueSource.ALL_SONGS,
        QueueSource.SORTED_LIBRARY,
        QueueSource.SORTED_LIBRARY,
        QueueSource.SEARCH_FILTERED,
      ),
      playAllSources,
    )
    assertEquals(
      listOf(
        QueueSource.ALL_SONGS,
        QueueSource.SORTED_LIBRARY,
        QueueSource.SORTED_LIBRARY,
        QueueSource.SEARCH_FILTERED,
      ),
      shuffleSources,
    )
    assertEquals(QueueSource.SMART_PLAYLIST, resolvePlaylistQueueSource(isSmart = true))
    assertEquals(QueueSource.CUSTOM_PLAYLIST, resolvePlaylistQueueSource(isSmart = false))
  }

  @Test
  fun `one-time hint runs once without popup text and never repeats`() {
    val tracks2 = sampleTracks(2)
    var markCount = 0

    composeRule.setContent {
      var shown by remember { mutableStateOf(false) }
      SonvaTheme(language = AppLanguage.EN) {
        MusicLibraryScreen(
          tracks = tracks2,
          allTracksCount = tracks2.size,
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
          reorderHintShown = shown,
          onMarkReorderHintShown = {
            markCount++
            shown = true
          },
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
        )
      }
    }

    composeRule.waitForIdle()
    assertEquals(0, markCount)
    composeRule.onNode(
      SemanticsMatcher("no reorder dialog") {
        SemanticsProperties.IsDialog in it.config
      }
    ).assertDoesNotExist()

    composeRule.mainClock.advanceTimeBy(1600L)
    composeRule.waitForIdle()
    assertEquals(1, markCount)

    composeRule.mainClock.advanceTimeBy(2000L)
    composeRule.waitForIdle()
    assertEquals(1, markCount)
  }

  @Test
  fun `one-time hint is NOT marked shown when interrupted by user interaction and disabled below two tracks`() {
    val tracks2 = sampleTracks(2)
    var guardMarks = 0
    var activeTracks by mutableStateOf(tracks2)
    var query by mutableStateOf("")

    composeRule.setContent {
      SonvaTheme(language = AppLanguage.EN) {
        MusicLibraryScreen(
          tracks = activeTracks,
          allTracksCount = activeTracks.size,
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
          reorderHintShown = false,
          onMarkReorderHintShown = { guardMarks++ },
          onGrantPermission = {},
          onQueryChange = { query = it },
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
        )
      }
      LaunchedEffect(Unit) {
        delay(650L)
        query = "interrupt"
      }
    }

    composeRule.mainClock.advanceTimeBy(2500L)
    composeRule.waitForIdle()
    assertEquals(0, guardMarks)

    // Clear search with fewer than 2 tracks -> still must not mark shown
    composeRule.runOnIdle {
      activeTracks = tracks2.take(1)
      query = ""
    }
    composeRule.mainClock.advanceTimeBy(2500L)
    composeRule.waitForIdle()
    assertEquals(0, guardMarks)
  }

  @Test
  fun `artist detail screen displays hero header, All Songs style play and shuffle row, and plays tracks`() {
    val tracks = sampleTracks(2)
    var artistPlayIndex = -1
    var shuffleCalls = 0

    composeRule.setContent {
      SonvaTheme(language = AppLanguage.AR) {
        ArtistDetailScreen(
          artistName = "Artist 1",
          tracks = tracks,
          favoriteIds = emptySet(),
          customPlaylistNames = emptyList(),
          playbackState = PlaybackSnapshot(),
          onBack = {},
          onPlayQueue = { _, idx -> artistPlayIndex = idx },
          onShuffleAll = { shuffleCalls++ },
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
        )
      }
    }

    composeRule.waitForIdle()
    val heroBounds = composeRule.onNodeWithTag("detail_hero_header").fetchSemanticsNode().boundsInRoot
    val playBounds = composeRule.onNodeWithTag("artist_play_all").fetchSemanticsNode().boundsInRoot
    val shuffleBounds = composeRule.onNodeWithTag("artist_shuffle").fetchSemanticsNode().boundsInRoot
    val track1Bounds = composeRule.onNodeWithTag("track_card_1").fetchSemanticsNode().boundsInRoot

    assertTrue("Hero header must sit above Play/Shuffle buttons", heroBounds.bottom <= playBounds.top + 4f)
    assertTrue("Play/Shuffle buttons must sit above track list", playBounds.bottom <= track1Bounds.top + 4f)
    assertEquals(playBounds.top, shuffleBounds.top, 2f)

    composeRule.onNodeWithTag("artist_shuffle").performClick()
    assertEquals(1, shuffleCalls)

    composeRule.onNodeWithTag("track_card_2").performClick()
    assertEquals(1, artistPlayIndex)
  }

  @Test
  fun `custom and smart playlist detail screens display hero header, preserve remove, and trigger play and shuffle`() {
    val tracks = sampleTracks(2)
    var isSmart by mutableStateOf(false)
    var smartPlayCalled = false
    var shuffleCalls = 0
    var removedTrackId = ""

    composeRule.setContent {
      SonvaTheme(language = AppLanguage.EN) {
        PlaylistDetailScreen(
          playlistKeyOrName = if (isSmart) "smart_favorites" else "My Custom",
          isSmart = isSmart,
          tracks = tracks,
          favoriteIds = setOf("1"),
          playbackState = PlaybackSnapshot(),
          onBack = {},
          onPlayQueue = { _, _ -> smartPlayCalled = true },
          onShuffleAll = { shuffleCalls++ },
          onToggleFavorite = {},
          onRemoveFromPlaylist = { removedTrackId = it },
          onOpenLyrics = {},
          onOpenEqualizer = {},
          onOpenCutter = {},
          onOpenPlayer = {},
          onMiniPlayPause = {},
          onMiniNext = {},
          onMiniPrevious = {},
        )
      }
    }

    composeRule.waitForIdle()
    val heroBounds = composeRule.onNodeWithTag("detail_hero_header").fetchSemanticsNode().boundsInRoot
    val playBounds = composeRule.onNodeWithTag("playlist_play_all").fetchSemanticsNode().boundsInRoot
    val track1Bounds = composeRule.onNodeWithTag("track_card_1").fetchSemanticsNode().boundsInRoot
    assertTrue(heroBounds.bottom <= playBounds.top + 4f)
    assertTrue(playBounds.bottom <= track1Bounds.top + 4f)

    composeRule.onNodeWithTag("remove_from_playlist_1").performClick()
    assertEquals("1", removedTrackId)

    composeRule.runOnIdle { isSmart = true }
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("remove_from_playlist_1").assertDoesNotExist()
    composeRule.onNodeWithTag("playlist_play_all").performClick()
    composeRule.onNodeWithTag("playlist_shuffle_all").performClick()
    assertTrue(smartPlayCalled)
    assertEquals(1, shuffleCalls)
  }

  @Test
  fun `findMiddleVisibleTrackId selects middle song card and excludes headers or non-track items`() {
    val trackIds = (1..7).map { it.toString() }.toSet()

    // 5 visible song cards with a non-track header at the top and a non-track footer at the bottom
    val itemsWithHeaders = listOf(
      VisibleTrackLayoutCandidate(key = "header_banner", offset = 0, size = 140),
      VisibleTrackLayoutCandidate(key = "1", offset = 150, size = 76),
      VisibleTrackLayoutCandidate(key = "2", offset = 236, size = 76),
      VisibleTrackLayoutCandidate(key = "3", offset = 322, size = 76),
      VisibleTrackLayoutCandidate(key = "4", offset = 408, size = 76),
      VisibleTrackLayoutCandidate(key = "5", offset = 494, size = 76),
      VisibleTrackLayoutCandidate(key = "footer_spacer", offset = 580, size = 120),
    )
    assertEquals(
      "3",
      findMiddleVisibleTrackId(
        visibleItems = itemsWithHeaders,
        viewportStartOffset = 0,
        viewportEndOffset = 720,
        trackIds = trackIds,
      ),
    )

    // Scrolled list showing tracks 3..7 -> middle visible song card is "5"
    val scrolledItems = listOf(
      VisibleTrackLayoutCandidate(key = "3", offset = 0, size = 76),
      VisibleTrackLayoutCandidate(key = "4", offset = 86, size = 76),
      VisibleTrackLayoutCandidate(key = "5", offset = 172, size = 76),
      VisibleTrackLayoutCandidate(key = "6", offset = 258, size = 76),
      VisibleTrackLayoutCandidate(key = "7", offset = 344, size = 76),
    )
    assertEquals(
      "5",
      findMiddleVisibleTrackId(
        visibleItems = scrolledItems,
        viewportStartOffset = 0,
        viewportEndOffset = 500,
        trackIds = trackIds,
      ),
    )

    // Only non-track items visible -> returns null
    assertEquals(
      null,
      findMiddleVisibleTrackId(
        visibleItems = listOf(VisibleTrackLayoutCandidate(key = "header_banner", offset = 0, size = 120)),
        viewportStartOffset = 0,
        viewportEndOffset = 500,
        trackIds = trackIds,
      ),
    )
  }

  @Test
  @Config(sdk = [36], qualifiers = "w411dp-h920dp")
  fun `one-time hint animates middle visible song card with exact motion and preserves first card static`() {
    val tracks5 = sampleTracks(5)
    var markCount = 0
    composeRule.mainClock.autoAdvance = false

    composeRule.setContent {
      var shown by remember { mutableStateOf(false) }
      Box(modifier = Modifier.width(400.dp).height(760.dp)) {
        SonvaTheme(language = AppLanguage.EN) {
          MusicLibraryScreen(
            tracks = tracks5,
            allTracksCount = tracks5.size,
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
            reorderHintShown = shown,
            onMarkReorderHintShown = {
              markCount++
              shown = true
            },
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
          )
        }
      }
    }

    // Initial layout frame
    composeRule.mainClock.advanceTimeBy(32L)
    val card1Initial = composeRule.onNodeWithTag("track_card_1").fetchSemanticsNode().boundsInRoot
    val card3Initial = composeRule.onNodeWithTag("track_card_3").fetchSemanticsNode().boundsInRoot
    val card5Initial = composeRule.onNodeWithTag("track_card_5").fetchSemanticsNode().boundsInRoot
    assertEquals(0, markCount)

    // Advance past 450ms delay + 200ms scale-up to 1.018f
    composeRule.mainClock.advanceTimeBy(450L + 200L)
    val card3Scaled = composeRule.onNodeWithTag("track_card_3").fetchSemanticsNode().boundsInRoot
    val card1DuringScale = composeRule.onNodeWithTag("track_card_1").fetchSemanticsNode().boundsInRoot
    val scaleRatio = card3Scaled.width / card3Initial.width
    assertTrue("Expected middle card scale ~1.018f, was $scaleRatio", scaleRatio > 1.01f && scaleRatio < 1.025f)
    assertEquals(card1Initial.top, card1DuringScale.top, 0.25f)
    assertEquals(card1Initial.width, card1DuringScale.width, 0.25f)

    // Advance 220ms through the upward nudge (-8.dp)
    composeRule.mainClock.advanceTimeBy(220L)
    val card3Nudged = composeRule.onNodeWithTag("track_card_3").fetchSemanticsNode().boundsInRoot
    val card1DuringNudge = composeRule.onNodeWithTag("track_card_1").fetchSemanticsNode().boundsInRoot
    val card5DuringNudge = composeRule.onNodeWithTag("track_card_5").fetchSemanticsNode().boundsInRoot
    val heightGrowthHalf = (card3Nudged.height - card3Initial.height) / 2f
    val actualShiftUp = card3Initial.top - card3Nudged.top - heightGrowthHalf
    assertTrue("Expected ~8dp upward nudge on middle card, was $actualShiftUp", actualShiftUp in 6.5f..9.5f)
    assertEquals("First card must stay static", card1Initial.top, card1DuringNudge.top, 0.25f)
    assertEquals("Last card must stay static", card5Initial.top, card5DuringNudge.top, 0.25f)
    assertEquals(0, markCount)

    // Complete return nudge (240ms) + scale-down (180ms) + settle margin
    composeRule.mainClock.advanceTimeBy(240L + 180L + 100L)
    val card3Settled = composeRule.onNodeWithTag("track_card_3").fetchSemanticsNode().boundsInRoot
    assertEquals(card3Initial.top, card3Settled.top, 0.5f)
    assertEquals(card3Initial.width, card3Settled.width, 0.5f)
    assertEquals(1, markCount)
  }

  @Test
  fun `one-time hint does not run during active search or non-default sort even with five tracks`() {
    val tracks5 = sampleTracks(5)
    var markCount = 0
    var query by mutableStateOf("Song")
    var sortOrder by mutableStateOf(TrackSortOrder.DEFAULT)
    composeRule.mainClock.autoAdvance = false

    composeRule.setContent {
      Box(modifier = Modifier.width(400.dp).height(760.dp)) {
        SonvaTheme(language = AppLanguage.EN) {
          MusicLibraryScreen(
            tracks = tracks5,
            allTracksCount = tracks5.size,
            artists = emptyList(),
            customPlaylists = emptyList(),
            favoriteIds = emptySet(),
            favoriteTracks = emptyList(),
            mostPlayedTracks = emptyList(),
            recentlyPlayedTracks = emptyList(),
            currentPlayingTrackId = null,
            isPlaying = false,
            query = query,
            sortOrder = sortOrder,
            hasMediaPermission = true,
            reorderHintShown = false,
            onMarkReorderHintShown = { markCount++ },
            onGrantPermission = {},
            onQueryChange = { query = it },
            onSortOrderChange = { sortOrder = it },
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
          )
        }
      }
    }

    composeRule.mainClock.advanceTimeBy(32L)
    val card3Initial = composeRule.onNodeWithTag("track_card_3").fetchSemanticsNode().boundsInRoot
    composeRule.mainClock.advanceTimeBy(1500L)
    val card3DuringSearch = composeRule.onNodeWithTag("track_card_3").fetchSemanticsNode().boundsInRoot
    assertEquals(card3Initial.top, card3DuringSearch.top, 0.25f)
    assertEquals(0, markCount)

    composeRule.runOnIdle {
      query = ""
      sortOrder = TrackSortOrder.TITLE
    }
    composeRule.mainClock.advanceTimeBy(1500L)
    val card3DuringTitleSort = composeRule.onNodeWithTag("track_card_3").fetchSemanticsNode().boundsInRoot
    assertEquals(card3Initial.top, card3DuringTitleSort.top, 0.25f)
    assertEquals(0, markCount)
  }

  @Test
  fun `artist outer three-dot menu offers play all, shuffle, batch add to playlist, and open artist`() {
    val tracks = sampleTracks(2)
    var playedArtist: Pair<List<AudioTrack>, QueueSource>? = null
    var shuffledArtist: Pair<List<AudioTrack>, QueueSource>? = null
    var openedArtist: String? = null
    var batchAdded: Pair<String, List<String>>? = null

    composeRule.setContent {
      SonvaTheme(language = AppLanguage.EN) {
        MusicLibraryScreen(
          tracks = tracks,
          allTracksCount = tracks.size,
          artists = listOf("Artist 1" to tracks),
          customPlaylists = listOf(PlaylistSummary(name = "Roadtrip", isSmart = false, tracks = emptyList())),
          favoriteIds = emptySet(),
          favoriteTracks = emptyList(),
          mostPlayedTracks = emptyList(),
          recentlyPlayedTracks = emptyList(),
          currentPlayingTrackId = null,
          isPlaying = false,
          query = "",
          sortOrder = TrackSortOrder.DEFAULT,
          hasMediaPermission = true,
          selectedSubTab = 1,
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
          onAddTracksToPlaylist = { name, ids -> batchAdded = name to ids },
          onPlayWithSource = { list, _, source -> playedArtist = list to source },
          onShuffleAllWithSource = { list, source -> shuffledArtist = list to source },
          onOpenArtist = { openedArtist = it },
          onOpenPlaylist = { _, _ -> },
          onOpenLyrics = {},
          onOpenEqualizer = {},
          onOpenCutter = {},
        )
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("artist_more_Artist 1").performClick()
    composeRule.onNodeWithTag("collection_menu_play_all").performClick()
    assertEquals(listOf("1", "2"), playedArtist?.first?.map { it.id })
    assertEquals(QueueSource.ARTIST, playedArtist?.second)

    composeRule.onNodeWithTag("artist_more_Artist 1").performClick()
    composeRule.onNodeWithTag("collection_menu_shuffle_all").performClick()
    assertEquals(listOf("1", "2"), shuffledArtist?.first?.map { it.id })
    assertEquals(QueueSource.ARTIST, shuffledArtist?.second)

    composeRule.onNodeWithTag("artist_more_Artist 1").performClick()
    composeRule.onNodeWithTag("collection_menu_add_playlist").performClick()
    composeRule.onNodeWithTag("add_to_playlist_dialog").assertIsDisplayed()
    composeRule.onNodeWithTag("pick_playlist_Roadtrip").performClick()
    assertEquals("Roadtrip", batchAdded?.first)
    assertEquals(listOf("1", "2"), batchAdded?.second)

    composeRule.onNodeWithTag("artist_more_Artist 1").performClick()
    composeRule.onNodeWithTag("collection_menu_open").performClick()
    assertEquals("Artist 1", openedArtist)
  }

  @Test
  fun `playlist outer three-dot menus support smart quick actions and custom play shuffle rename delete`() {
    val tracks = sampleTracks(2)
    var playedList: Pair<List<AudioTrack>, QueueSource>? = null
    var shuffledList: Pair<List<AudioTrack>, QueueSource>? = null
    var batchAdded: Pair<String, List<String>>? = null
    var openedPlaylist: Pair<String, Boolean>? = null
    var deletedPlaylist: String? = null

    composeRule.setContent {
      SonvaTheme(language = AppLanguage.EN) {
        MusicLibraryScreen(
          tracks = tracks,
          allTracksCount = tracks.size,
          artists = emptyList(),
          customPlaylists = listOf(PlaylistSummary(name = "Workout", isSmart = false, tracks = tracks)),
          favoriteIds = setOf("1", "2"),
          favoriteTracks = tracks,
          mostPlayedTracks = emptyList(),
          recentlyPlayedTracks = emptyList(),
          currentPlayingTrackId = null,
          isPlaying = false,
          query = "",
          sortOrder = TrackSortOrder.DEFAULT,
          hasMediaPermission = true,
          selectedSubTab = 2,
          onGrantPermission = {},
          onQueryChange = {},
          onSortOrderChange = {},
          onPlayTrack = { _, _ -> },
          onShuffleAll = {},
          onToggleFavorite = {},
          onCreatePlaylist = {},
          onRenamePlaylist = { _, _ -> },
          onDeletePlaylist = { deletedPlaylist = it },
          onAddTrackToPlaylist = { _, _ -> },
          onAddTracksToPlaylist = { name, ids -> batchAdded = name to ids },
          onPlayWithSource = { list, _, source -> playedList = list to source },
          onShuffleAllWithSource = { list, source -> shuffledList = list to source },
          onOpenArtist = {},
          onOpenPlaylist = { name, isSmart -> openedPlaylist = name to isSmart },
          onOpenLyrics = {},
          onOpenEqualizer = {},
          onOpenCutter = {},
        )
      }
    }

    composeRule.waitForIdle()
    // Smart playlist (Favorites has tracks -> Play, Shuffle, Add to Playlist, View)
    composeRule.onNodeWithTag("smart_playlist_favorites_more").performClick()
    composeRule.onNodeWithTag("collection_menu_add_playlist").performClick()
    composeRule.onNodeWithTag("pick_playlist_Workout").performClick()
    assertEquals("Workout", batchAdded?.first)
    assertEquals(listOf("1", "2"), batchAdded?.second)

    composeRule.onNodeWithTag("smart_playlist_favorites_more").performClick()
    composeRule.onNodeWithTag("collection_menu_open").performClick()
    assertEquals("smart_favorites" to true, openedPlaylist)

    // Scroll to custom playlist card and verify Play, Shuffle, Delete actions
    composeRule.onNodeWithTag("playlists_lazy_column")
      .performScrollToNode(hasTestTag("custom_playlist_Workout_more"))
    composeRule.onNodeWithTag("custom_playlist_Workout_more").performClick()
    composeRule.onNodeWithTag("collection_menu_play_all").performClick()
    assertEquals(QueueSource.CUSTOM_PLAYLIST, playedList?.second)

    composeRule.onNodeWithTag("custom_playlist_Workout_more").performClick()
    composeRule.onNodeWithTag("collection_menu_shuffle_all").performClick()
    assertEquals(QueueSource.CUSTOM_PLAYLIST, shuffledList?.second)

    composeRule.onNodeWithTag("custom_playlist_Workout_more").performClick()
    composeRule.onNodeWithTag("collection_menu_delete").performClick()
    assertEquals("Workout", deletedPlaylist)
  }
}
