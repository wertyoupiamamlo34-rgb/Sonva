package com.example

import com.example.data.model.AudioTrack
import com.example.data.model.TrackSortOrder
import com.example.ui.viewmodel.CustomOrderCommitResult
import com.example.ui.viewmodel.CustomOrderRejectReason
import com.example.ui.viewmodel.LibraryOrderCoordinator
import com.example.ui.viewmodel.SonvaLibraryViewModel
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class Phase3LibraryOrderCoordinatorTest {

  private fun track(id: String, title: String = "Title $id", artist: String = "Artist $id") = AudioTrack(
    id = id,
    uri = "content://media/external/audio/media/$id",
    title = title,
    artist = artist,
    album = "Album $id",
    durationMs = 180_000L,
  )

  private fun displayedIds(
    coordinator: LibraryOrderCoordinator,
    tracks: List<AudioTrack>,
    query: String = "",
    sortOrder: TrackSortOrder = TrackSortOrder.DEFAULT,
    savedOrder: List<String> = emptyList(),
  ): List<String> = coordinator.computeDisplayedTracks(
    tracks = tracks,
    query = query,
    sortOrder = sortOrder,
    savedOrder = savedOrder,
    optimisticOrder = coordinator.optimisticOrderIds.value,
    filterAndSort = SonvaLibraryViewModel::filterAndSortTracks,
  ).map { it.id }

  @Test
  fun `optimistic update changes displayed order in memory with zero persistence writes during drag`() {
    var persistCalls = 0
    val coordinator = LibraryOrderCoordinator { _ -> persistCalls++ }
    val tracks = listOf(track("1"), track("2"), track("3"), track("4"))
    coordinator.onSavedOrderObserved(listOf("1", "2", "3", "4"))

    val accepted = coordinator.updateOptimisticOrder(
      orderedIds = listOf("4", "1", "2", "3"),
      tracks = tracks,
      sortOrder = TrackSortOrder.DEFAULT,
      query = "",
    )
    assertTrue(accepted)
    assertEquals(0, persistCalls)
    assertEquals(listOf("4", "1", "2", "3"), coordinator.optimisticOrderIds.value)
    assertEquals(listOf("4", "1", "2", "3"), displayedIds(coordinator, tracks, savedOrder = listOf("1", "2", "3", "4")))

    val moved = coordinator.moveOptimistically(
      fromIndex = 0,
      toIndex = 2,
      currentDisplayedTracks = tracks.let { listOf(it[3], it[0], it[1], it[2]) },
      allTracks = tracks,
      sortOrder = TrackSortOrder.DEFAULT,
      query = "",
    )
    assertEquals(listOf("1", "2", "4", "3"), moved)
    assertEquals(0, persistCalls)
    assertEquals(listOf("1", "2", "4", "3"), displayedIds(coordinator, tracks, savedOrder = listOf("1", "2", "3", "4")))
  }

  @Test
  fun `commitCustomOrder persists once on drop and returns Saved`() = runTest {
    val persistedSnapshots = mutableListOf<List<String>>()
    val coordinator = LibraryOrderCoordinator { order -> persistedSnapshots += order }
    val tracks = listOf(track("1"), track("2"), track("3"))
    var savedInStore = listOf("1", "2", "3")
    coordinator.onSavedOrderObserved(savedInStore)

    assertTrue(
      coordinator.updateOptimisticOrder(
        orderedIds = listOf("3", "1", "2"),
        tracks = tracks,
        sortOrder = TrackSortOrder.DEFAULT,
        query = "",
      )
    )
    assertEquals(0, persistedSnapshots.size)

    val result = coordinator.commitCustomOrder(
      finalOrderedIds = listOf("3", "1", "2"),
      tracksProvider = { tracks },
      sortOrderProvider = { TrackSortOrder.DEFAULT },
      queryProvider = { "" },
      savedOrderProvider = { savedInStore },
    )

    assertTrue(result is CustomOrderCommitResult.Saved)
    assertEquals(listOf("3", "1", "2"), result.finalOrderedIds)
    assertEquals(listOf(listOf("3", "1", "2")), persistedSnapshots)

    // Before DataStore flow emits, displayed tracks stay at committed order
    assertEquals(listOf("3", "1", "2"), displayedIds(coordinator, tracks, savedOrder = savedInStore))

    // Once DataStore catches up and emits, optimistic buffer clears seamlessly
    savedInStore = listOf("3", "1", "2")
    coordinator.onSavedOrderObserved(savedInStore)
    assertNull(coordinator.optimisticOrderIds.value)
    assertEquals(listOf("3", "1", "2"), displayedIds(coordinator, tracks, savedOrder = savedInStore))
  }

  @Test
  fun `ten rapid consecutive saves serialize cleanly via Mutex and keep exact final order`() = runTest {
    val persistedSnapshots = mutableListOf<List<String>>()
    var currentStoreOrder = listOf("1", "2", "3", "4", "5")
    val coordinator = LibraryOrderCoordinator { order ->
      // Simulate variable DataStore IO latency where earlier calls are slower than later ones
      delay(if (persistedSnapshots.size < 3) 20L else 5L)
      persistedSnapshots += order
    }
    val tracks = listOf(track("1"), track("2"), track("3"), track("4"), track("5"))
    coordinator.onSavedOrderObserved(currentStoreOrder)

    val orders = (1..10).map { step ->
      val shifted = currentStoreOrder.toMutableList()
      val idxToMove = 1 + (step % (shifted.size - 1))
      val moved = shifted.removeAt(idxToMove)
      shifted.add(0, moved)
      currentStoreOrder = shifted.toList()
      currentStoreOrder
    }

    val results = orders.map { targetOrder ->
      coordinator.updateOptimisticOrder(
        orderedIds = targetOrder,
        tracks = tracks,
        sortOrder = TrackSortOrder.DEFAULT,
        query = "",
      )
      async {
        coordinator.commitCustomOrder(
          finalOrderedIds = targetOrder,
          tracksProvider = { tracks },
          sortOrderProvider = { TrackSortOrder.DEFAULT },
          queryProvider = { "" },
          savedOrderProvider = { listOf("1", "2", "3", "4", "5") },
        )
      }
    }.awaitAll()

    assertEquals(10, persistedSnapshots.size)
    assertEquals(orders, persistedSnapshots)
    assertTrue(results.all { it is CustomOrderCommitResult.Saved })
    assertEquals(orders.last(), results.last().finalOrderedIds)

    // Stale DataStore emission from save #1 must NOT overwrite final order #10 or clear optimistic buffer
    coordinator.onSavedOrderObserved(orders.first())
    assertEquals(orders.last(), coordinator.optimisticOrderIds.value)
    assertEquals(orders.last(), displayedIds(coordinator, tracks, savedOrder = orders.first()))

    // Final DataStore emission clears optimistic buffer cleanly
    coordinator.onSavedOrderObserved(orders.last())
    assertNull(coordinator.optimisticOrderIds.value)
    assertEquals(orders.last(), displayedIds(coordinator, tracks, savedOrder = orders.last()))
  }

  @Test
  fun `rejects reorder when search query is active`() = runTest {
    var persistCalls = 0
    val coordinator = LibraryOrderCoordinator { _ -> persistCalls++ }
    val tracks = listOf(track("1", title = "Alpha"), track("2", title = "Beta"), track("3", title = "Gamma"))
    val saved = listOf("1", "2", "3")
    coordinator.onSavedOrderObserved(saved)

    val optimisticAccepted = coordinator.updateOptimisticOrder(
      orderedIds = listOf("3", "1", "2"),
      tracks = tracks,
      sortOrder = TrackSortOrder.DEFAULT,
      query = "al",
    )
    assertFalse(optimisticAccepted)
    assertNull(coordinator.optimisticOrderIds.value)

    val result = coordinator.commitCustomOrder(
      finalOrderedIds = listOf("3", "1", "2"),
      tracksProvider = { tracks },
      sortOrderProvider = { TrackSortOrder.DEFAULT },
      queryProvider = { "al" },
      savedOrderProvider = { saved },
    )
    assertTrue(result is CustomOrderCommitResult.Rejected)
    assertEquals(CustomOrderRejectReason.SEARCH_ACTIVE, (result as CustomOrderCommitResult.Rejected).reason)
    assertEquals(saved, result.finalOrderedIds)
    assertEquals(0, persistCalls)
  }

  @Test
  fun `rejects reorder when sort order is TITLE or ARTIST`() = runTest {
    var persistCalls = 0
    val coordinator = LibraryOrderCoordinator { _ -> persistCalls++ }
    val tracks = listOf(
      track("1", title = "Zeta", artist = "B"),
      track("2", title = "Alpha", artist = "C"),
      track("3", title = "Mid", artist = "A"),
    )
    val saved = listOf("1", "2", "3")
    coordinator.onSavedOrderObserved(saved)

    listOf(TrackSortOrder.TITLE, TrackSortOrder.ARTIST).forEach { nonDefaultSort ->
      assertFalse(
        coordinator.updateOptimisticOrder(
          orderedIds = listOf("2", "3", "1"),
          tracks = tracks,
          sortOrder = nonDefaultSort,
          query = "",
        )
      )
      val result = coordinator.commitCustomOrder(
        finalOrderedIds = listOf("2", "3", "1"),
        tracksProvider = { tracks },
        sortOrderProvider = { nonDefaultSort },
        queryProvider = { "" },
        savedOrderProvider = { saved },
      )
      assertTrue(result is CustomOrderCommitResult.Rejected)
      assertEquals(CustomOrderRejectReason.NOT_DEFAULT_SORT, (result as CustomOrderCommitResult.Rejected).reason)
      assertEquals(saved, result.finalOrderedIds)
    }

    assertEquals(0, persistCalls)
  }

  @Test
  fun `preserves all library tracks and rejects duplicate or missing track IDs`() = runTest {
    var persistCalls = 0
    val coordinator = LibraryOrderCoordinator { _ -> persistCalls++ }
    val tracks = listOf(track("1"), track("2"), track("3"))
    val saved = listOf("1", "2", "3")
    coordinator.onSavedOrderObserved(saved)

    // Duplicate ID
    assertFalse(
      coordinator.updateOptimisticOrder(
        orderedIds = listOf("1", "1", "2"),
        tracks = tracks,
        sortOrder = TrackSortOrder.DEFAULT,
        query = "",
      )
    )
    val dupCommit = coordinator.commitCustomOrder(
      finalOrderedIds = listOf("1", "1", "2"),
      tracksProvider = { tracks },
      sortOrderProvider = { TrackSortOrder.DEFAULT },
      queryProvider = { "" },
      savedOrderProvider = { saved },
    )
    assertTrue(dupCommit is CustomOrderCommitResult.Rejected)
    assertEquals(CustomOrderRejectReason.INVALID_TRACK_SET, (dupCommit as CustomOrderCommitResult.Rejected).reason)
    assertEquals(saved, dupCommit.finalOrderedIds)

    // Missing track ID
    val missingCommit = coordinator.commitCustomOrder(
      finalOrderedIds = listOf("1", "3"),
      tracksProvider = { tracks },
      sortOrderProvider = { TrackSortOrder.DEFAULT },
      queryProvider = { "" },
      savedOrderProvider = { saved },
    )
    assertTrue(missingCommit is CustomOrderCommitResult.Rejected)
    assertEquals(CustomOrderRejectReason.INVALID_TRACK_SET, (missingCommit as CustomOrderCommitResult.Rejected).reason)

    // Unknown extra ID
    val extraCommit = coordinator.commitCustomOrder(
      finalOrderedIds = listOf("1", "2", "3", "999"),
      tracksProvider = { tracks },
      sortOrderProvider = { TrackSortOrder.DEFAULT },
      queryProvider = { "" },
      savedOrderProvider = { saved },
    )
    assertTrue(extraCommit is CustomOrderCommitResult.Rejected)
    assertEquals(CustomOrderRejectReason.INVALID_TRACK_SET, (extraCommit as CustomOrderCommitResult.Rejected).reason)

    assertEquals(0, persistCalls)
  }

  @Test
  fun `handles newly scanned tracks cleanly without breaking or duplicating saved custom order`() {
    val coordinator = LibraryOrderCoordinator { _ -> }
    val initialTracks = listOf(track("1"), track("2"), track("3"))
    val savedOrder = listOf("3", "1", "2")
    coordinator.onSavedOrderObserved(savedOrder)

    assertEquals(listOf("3", "1", "2"), displayedIds(coordinator, initialTracks, savedOrder = savedOrder))

    // Track "4" scanned and "2" removed from device
    val updatedTracks = listOf(track("1"), track("3"), track("4"))
    val resolved = LibraryOrderCoordinator.resolveOrderedTrackIds(
      tracks = updatedTracks,
      preferredOrderIds = savedOrder,
    )
    assertEquals(listOf("3", "1", "4"), resolved)
    assertEquals(listOf("3", "1", "4"), displayedIds(coordinator, updatedTracks, savedOrder = savedOrder))
  }

  @Test
  fun `canceling optimistic reorder reverts to last saved order with zero persistence writes`() = runTest {
    val persisted = mutableListOf<List<String>>()
    val coordinator = LibraryOrderCoordinator { order -> persisted += order }
    val tracks = listOf(track("1"), track("2"), track("3"))
    var storeOrder = listOf("1", "2", "3")
    coordinator.onSavedOrderObserved(storeOrder)

    // Drag 1 -> persisted [2, 3, 1], DataStore hasn't emitted yet
    val saved1 = coordinator.commitCustomOrder(
      finalOrderedIds = listOf("2", "3", "1"),
      tracksProvider = { tracks },
      sortOrderProvider = { TrackSortOrder.DEFAULT },
      queryProvider = { "" },
      savedOrderProvider = { storeOrder },
    )
    assertTrue(saved1 is CustomOrderCommitResult.Saved)
    assertEquals(1, persisted.size)

    // User starts drag 2 optimistically then cancels before drop
    assertTrue(
      coordinator.updateOptimisticOrder(
        orderedIds = listOf("1", "2", "3"),
        tracks = tracks,
        sortOrder = TrackSortOrder.DEFAULT,
        query = "",
      )
    )
    assertEquals(listOf("1", "2", "3"), displayedIds(coordinator, tracks, savedOrder = storeOrder))

    coordinator.cancelOptimisticOrder()

    // Should revert to confirmed [2, 3, 1] without any new write or flickering back to stale [1, 2, 3]
    assertEquals(1, persisted.size)
    assertEquals(listOf("2", "3", "1"), displayedIds(coordinator, tracks, savedOrder = storeOrder))

    // Once DataStore catches up to [2, 3, 1], optimistic buffer clears cleanly
    storeOrder = listOf("2", "3", "1")
    coordinator.onSavedOrderObserved(storeOrder)
    assertNull(coordinator.optimisticOrderIds.value)
    assertEquals(listOf("2", "3", "1"), displayedIds(coordinator, tracks, savedOrder = storeOrder))
  }

  @Test
  fun `save failure returns Failed and rolls back optimistic state to last confirmed order`() = runTest {
    var shouldFail = false
    val coordinator = LibraryOrderCoordinator { _ ->
      if (shouldFail) throw IOException("Disk full")
    }
    val tracks = listOf(track("1"), track("2"), track("3"))
    val initialSaved = listOf("1", "2", "3")
    coordinator.onSavedOrderObserved(initialSaved)

    // Commit first confirmed custom order [2, 1, 3]
    val first = coordinator.commitCustomOrder(
      finalOrderedIds = listOf("2", "1", "3"),
      tracksProvider = { tracks },
      sortOrderProvider = { TrackSortOrder.DEFAULT },
      queryProvider = { "" },
      savedOrderProvider = { initialSaved },
    )
    assertTrue(first is CustomOrderCommitResult.Saved)

    // Now simulate IO failure on second drag [3, 2, 1]
    shouldFail = true
    assertTrue(
      coordinator.updateOptimisticOrder(
        orderedIds = listOf("3", "2", "1"),
        tracks = tracks,
        sortOrder = TrackSortOrder.DEFAULT,
        query = "",
      )
    )
    val failed = coordinator.commitCustomOrder(
      finalOrderedIds = listOf("3", "2", "1"),
      tracksProvider = { tracks },
      sortOrderProvider = { TrackSortOrder.DEFAULT },
      queryProvider = { "" },
      savedOrderProvider = { initialSaved },
    )

    assertTrue(failed is CustomOrderCommitResult.Failed)
    val failedResult = failed as CustomOrderCommitResult.Failed
    assertNotNull(failedResult.error)
    assertEquals(listOf("2", "1", "3"), failedResult.finalOrderedIds)
    assertEquals(listOf("2", "1", "3"), displayedIds(coordinator, tracks, savedOrder = initialSaved))
  }

  @Test
  fun `ALL_TRACKS_ORDER never alters TITLE, ARTIST, or smart-playlist derived track orders`() {
    val t1 = track("1", title = "Zulu", artist = "Bob")
    val t2 = track("2", title = "Alpha", artist = "Charlie")
    val t3 = track("3", title = "Mango", artist = "Alice")
    val tracks = listOf(t1, t2, t3)
    val customOrder = listOf("3", "1", "2")

    // Default uses saved custom order
    assertEquals(
      listOf("3", "1", "2"),
      SonvaLibraryViewModel.filterAndSortTracks(tracks, "", TrackSortOrder.DEFAULT, customOrder).map { it.id }
    )
    // Title sort stays alphabetical: Alpha (2), Mango (3), Zulu (1)
    assertEquals(
      listOf("2", "3", "1"),
      SonvaLibraryViewModel.filterAndSortTracks(tracks, "", TrackSortOrder.TITLE, customOrder).map { it.id }
    )
    // Artist sort stays by artist: Alice (3), Bob (1), Charlie (2)
    assertEquals(
      listOf("3", "1", "2"),
      SonvaLibraryViewModel.filterAndSortTracks(tracks, "", TrackSortOrder.ARTIST, customOrder).map { it.id }
    )
  }
}
