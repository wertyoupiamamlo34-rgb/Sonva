package com.example

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.AudioTrack
import com.example.data.model.TrackSortOrder
import com.example.data.preferences.UserPreferencesRepository
import com.example.ui.viewmodel.CustomOrderCommitResult
import com.example.ui.viewmodel.LibraryOrderCoordinator
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase3LibraryOrderDataStoreTest {

  @get:Rule
  val tempFolder = TemporaryFolder()

  private fun track(id: String) = AudioTrack(
    id = id,
    uri = "content://media/external/audio/media/$id",
    title = "Song $id",
    artist = "Artist $id",
    album = "Album $id",
    durationMs = 180_000L,
  )

  @Test
  fun `persisting custom library order to DataStore leaves custom playlists and smart playlist metrics untouched`() = runTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val storeFile = tempFolder.newFile("sonva_phase3_prefs.preferences_pb")
    val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope) { storeFile }
    val repo = UserPreferencesRepository.createForTesting(context, dataStore)

    val tracks = listOf(track("1"), track("2"), track("3"), track("4"))
    repo.createPlaylist("Chill")
    repo.addTracksToPlaylist("Chill", listOf("4", "2", "1"))
    repo.syncFavorites(setOf("3", "1"))
    repo.recordTrackPlayed("2")

    val coordinator = LibraryOrderCoordinator { orderedIds ->
      repo.saveAllTracksOrder(orderedIds)
    }
    coordinator.onSavedOrderObserved(repo.allTracksCustomOrderFlow.first())

    // Perform 10 rapid commits into real DataStore
    var current = listOf("1", "2", "3", "4")
    val targetOrders = (1..10).map { step ->
      val rotated = current.toMutableList()
      val idxToMove = 1 + (step % (rotated.size - 1))
      val moved = rotated.removeAt(idxToMove)
      rotated.add(0, moved)
      current = rotated.toList()
      current
    }

    val results = targetOrders.map { target ->
      coordinator.updateOptimisticOrder(
        orderedIds = target,
        tracks = tracks,
        sortOrder = TrackSortOrder.DEFAULT,
        query = "",
      )
      async {
        coordinator.commitCustomOrder(
          finalOrderedIds = target,
          tracksProvider = { tracks },
          sortOrderProvider = { TrackSortOrder.DEFAULT },
          queryProvider = { "" },
          savedOrderProvider = { emptyList() },
        )
      }
    }.awaitAll()

    assertTrue(results.all { it is CustomOrderCommitResult.Saved })
    assertEquals(targetOrders.last(), repo.allTracksCustomOrderFlow.first())

    // Custom playlists and smart playlist backing data remain intact
    assertEquals(mapOf("Chill" to listOf("4", "2", "1")), repo.customPlaylistsMapFlow.first())
    assertEquals(setOf("3", "1"), repo.favoriteIdsFlow.first())
    assertEquals(1, repo.playCountsFlow.first()["2"])
    assertTrue((repo.lastPlayedAtFlow.first()["2"] ?: 0L) > 0L)
  }
}
