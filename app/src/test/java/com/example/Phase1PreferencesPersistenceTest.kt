package com.example

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.AppLanguage
import com.example.data.model.AudioTrack
import com.example.data.model.QueueEntry
import com.example.data.model.QueueEntryOrigin
import com.example.data.model.QueueSource
import com.example.data.model.SonvaThemeMode
import com.example.data.model.VisualizerStyle
import com.example.data.preferences.MediaPreferences
import com.example.data.preferences.UserPrefKeys
import com.example.data.preferences.UserPreferencesRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase1PreferencesPersistenceTest {

  @get:Rule
  val tempFolder = TemporaryFolder()

  private fun clearMediaPrefs(context: Context) {
    context.applicationContext
      .getSharedPreferences("media_prefs", Context.MODE_PRIVATE)
      .edit()
      .clear()
      .commit()
  }

  private fun sampleTrack(id: String, title: String, path: String? = "/music/$id.mp3") = AudioTrack(
    id = id,
    uri = "content://media/external/audio/media/$id",
    title = title,
    artist = "Artist $id",
    album = "Album $id",
    albumId = "alb_$id",
    albumArtUri = "content://art/$id",
    durationMs = 200_000L,
    displayName = "$id.mp3",
    path = path,
    dateAddedSec = 1_700_000_001L,
    sizeBytes = 3_500_000L,
  )

  @Test
  fun `saves and restores QueueEntry list preserving entryId, origin, and order`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    clearMediaPrefs(context)

    val t1 = sampleTrack("11", "Aurora")
    val t2 = sampleTrack("22", "Horizon", path = null)
    val entries = listOf(
      QueueEntry(entryId = "e-11-src", track = t1, origin = QueueEntryOrigin.SOURCE_TRACK),
      QueueEntry(entryId = "e-22-next", track = t2, origin = QueueEntryOrigin.PLAY_NEXT_INJECTED),
      QueueEntry(entryId = "e-11-next", track = t1, origin = QueueEntryOrigin.PLAY_NEXT_INJECTED),
    )

    MediaPreferences.saveQueueEntries(context, entries)

    val restored = MediaPreferences.loadQueueEntries(context)
    assertEquals(3, restored.size)
    assertEquals(listOf("e-11-src", "e-22-next", "e-11-next"), restored.map { it.entryId })
    assertEquals(
      listOf(
        QueueEntryOrigin.SOURCE_TRACK,
        QueueEntryOrigin.PLAY_NEXT_INJECTED,
        QueueEntryOrigin.PLAY_NEXT_INJECTED,
      ),
      restored.map { it.origin }
    )
    assertEquals(listOf("11", "22", "11"), restored.map { it.track.id })
    assertEquals(t1, restored[0].track)
    assertNull(restored[1].track.path)

    val tracksOnly = MediaPreferences.loadQueue(context)
    assertEquals(listOf(t1, t2, t1), tracksOnly)
  }

  @Test
  fun `saves and restores all QueueSource enum values and defaults missing source to UNKNOWN`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    clearMediaPrefs(context)

    assertEquals(QueueSource.UNKNOWN, MediaPreferences.loadQueueSource(context))

    QueueSource.entries.forEach { source ->
      MediaPreferences.saveQueueSource(context, source)
      assertEquals(source, MediaPreferences.loadQueueSource(context))
    }
  }

  @Test
  fun `reading legacy last_queue twice stabilizes entryId and preserves order and metadata`() = runTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    clearMediaPrefs(context)

    val legacyRaw = """
      [
        {
          "id": "501",
          "uri": "content://media/external/audio/media/501",
          "title": "Legacy Alpha",
          "artist": "Old Artist",
          "album": "Old Album",
          "albumId": "50",
          "albumArtUri": "content://art/50",
          "duration": 245000,
          "displayName": "legacy_alpha.flac",
          "path": "/storage/emulated/0/Music/legacy_alpha.flac",
          "dateAdded": 1680000000,
          "size": 12345678
        },
        {
          "id": "502",
          "uri": "content://media/external/audio/media/502",
          "title": "Legacy Beta",
          "artist": "Second Artist",
          "album": "Second Album",
          "albumId": "51",
          "albumArtUri": "",
          "duration": 180000,
          "displayName": "legacy_beta.mp3",
          "path": null,
          "dateAdded": 1680000099,
          "size": 4567890
        }
      ]
    """.trimIndent()

    context.applicationContext
      .getSharedPreferences("media_prefs", Context.MODE_PRIVATE)
      .edit()
      .putString("last_queue", legacyRaw)
      .putInt("last_index", 1)
      .putLong("last_position_ms", 42_000L)
      .commit()

    assertEquals(QueueSource.UNKNOWN, MediaPreferences.loadQueueSource(context))

    // First IO-committed upgrade
    val firstOutcome = MediaPreferences.loadQueueEntriesReady(context)
    assertTrue(firstOutcome is MediaPreferences.QueueLoadOutcome.Ready)
    val firstReady = firstOutcome as MediaPreferences.QueueLoadOutcome.Ready
    assertTrue(firstReady.wasUpgraded)
    val firstEntries = firstReady.entries

    assertEquals(2, firstEntries.size)
    assertEquals(listOf("501", "502"), firstEntries.map { it.track.id })
    assertEquals(QueueEntryOrigin.SOURCE_TRACK, firstEntries[0].origin)
    assertEquals(QueueEntryOrigin.SOURCE_TRACK, firstEntries[1].origin)
    assertTrue(firstEntries[0].entryId.isNotBlank())
    assertTrue(firstEntries[1].entryId.isNotBlank())
    assertNotEquals("501", firstEntries[0].entryId)
    assertNotEquals("502", firstEntries[1].entryId)
    assertNotEquals(firstEntries[0].entryId, firstEntries[1].entryId)

    // Second read (both synchronous and suspend) returns identical entryIds
    val secondEntries = MediaPreferences.loadQueueEntries(context)
    assertEquals(firstEntries.map { it.entryId }, secondEntries.map { it.entryId })

    val secondOutcome = MediaPreferences.loadQueueEntriesReady(context) as MediaPreferences.QueueLoadOutcome.Ready
    assertFalse(secondOutcome.wasUpgraded)
    assertEquals(firstEntries.map { it.entryId }, secondOutcome.entries.map { it.entryId })

    // Re-check all AudioTrack metadata
    assertEquals("Legacy Alpha", secondEntries[0].track.title)
    assertEquals("Old Artist", secondEntries[0].track.artist)
    assertEquals("Old Album", secondEntries[0].track.album)
    assertEquals("50", secondEntries[0].track.albumId)
    assertEquals("content://art/50", secondEntries[0].track.albumArtUri)
    assertEquals(245_000L, secondEntries[0].track.durationMs)
    assertEquals("legacy_alpha.flac", secondEntries[0].track.displayName)
    assertEquals("/storage/emulated/0/Music/legacy_alpha.flac", secondEntries[0].track.path)
    assertEquals(1680000000L, secondEntries[0].track.dateAddedSec)
    assertEquals(12345678L, secondEntries[0].track.sizeBytes)

    assertEquals("Legacy Beta", secondEntries[1].track.title)
    assertNull(secondEntries[1].track.path)
    assertEquals(1, MediaPreferences.loadIndex(context))
    assertEquals(42_000L, MediaPreferences.loadPosition(context))

    val legacyTracks = MediaPreferences.loadQueue(context)
    assertEquals(listOf("501", "502"), legacyTracks.map { it.id })
  }

  @Test
  fun `distinguishes absent vs unknown vs empty origin and preserves corrupt SharedPreferences data`() = runTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    clearMediaPrefs(context)
    val prefs = context.applicationContext.getSharedPreferences("media_prefs", Context.MODE_PRIVATE)

    val mixedOriginsJson = """
      [
        {"id": "1", "uri": "u1", "title": "Legacy"},
        {"id": "2", "uri": "u2", "title": "UnknownVal", "entryId": "e2", "origin": "OTHER_SOURCE"},
        {"id": "3", "uri": "u3", "title": "EmptyVal", "entryId": "e3", "origin": ""}
      ]
    """.trimIndent()
    prefs.edit().putString("last_queue", mixedOriginsJson).commit()

    val first = MediaPreferences.loadQueueEntries(context)
    val second = MediaPreferences.loadQueueEntries(context)
    assertEquals(first.map { it.entryId }, second.map { it.entryId })
    assertEquals(QueueEntryOrigin.SOURCE_TRACK, second[0].origin)
    assertEquals(QueueEntryOrigin.UNKNOWN, second[1].origin)
    assertEquals(QueueEntryOrigin.UNKNOWN, second[2].origin)

    val corruptJson = "{not-valid-json"
    prefs.edit().putString("last_queue", corruptJson).commit()
    val outcome = MediaPreferences.loadQueueEntriesReady(context)
    assertTrue(outcome is MediaPreferences.QueueLoadOutcome.CorruptPreserved)
    assertEquals(emptyList<QueueEntry>(), MediaPreferences.loadQueueEntries(context))
    assertEquals(corruptJson, prefs.getString("last_queue", null))
  }

  @Test
  fun `saveQueueSession and saveQueueSessionCommitted persist all four session keys together`() = runTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    clearMediaPrefs(context)
    val prefs = context.applicationContext.getSharedPreferences("media_prefs", Context.MODE_PRIVATE)

    val entries = listOf(
      QueueEntry(entryId = "e-a", track = sampleTrack("1", "One"), origin = QueueEntryOrigin.SOURCE_TRACK),
      QueueEntry(entryId = "e-b", track = sampleTrack("2", "Two"), origin = QueueEntryOrigin.PLAY_NEXT_INJECTED),
    )

    MediaPreferences.saveQueueSession(
      context = context,
      entries = entries,
      source = QueueSource.CUSTOM_PLAYLIST,
      index = 1,
      positionMs = 15_500L,
    )

    assertEquals(QueueSource.CUSTOM_PLAYLIST, MediaPreferences.loadQueueSource(context))
    assertEquals(1, MediaPreferences.loadIndex(context))
    assertEquals(15_500L, MediaPreferences.loadPosition(context))
    assertEquals(listOf("e-a", "e-b"), MediaPreferences.loadQueueEntries(context).map { it.entryId })

    val committed = MediaPreferences.saveQueueSessionCommitted(
      context = context,
      entries = entries.reversed(),
      source = QueueSource.ALL_SONGS,
      index = 0,
      positionMs = 99_000L,
    )
    assertTrue(committed)
    assertEquals("ALL_SONGS", prefs.getString("last_queue_source", null))
    assertEquals(0, prefs.getInt("last_index", -1))
    assertEquals(99_000L, prefs.getLong("last_position_ms", -1L))
    assertEquals(listOf("e-b", "e-a"), MediaPreferences.loadQueueEntries(context).map { it.entryId })
  }

  @Test
  fun `saves and restores REORDER_HINT_SHOWN without affecting custom playlists or other preferences`() = runTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val storeFile = tempFolder.newFile("sonva_phase1_prefs.preferences_pb")
    val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope) { storeFile }
    val repo = UserPreferencesRepository.createForTesting(context, dataStore)

    repo.setWelcomeCompleted("Tariq", AppLanguage.EN, 0xFF30E3C5L)
    repo.setThemeMode(SonvaThemeMode.DARK)
    repo.saveAllTracksOrder(listOf("3", "1", "2"))
    repo.createPlaylist("Workout")
    repo.addTracksToPlaylist("Workout", listOf("10", "20"))
    repo.syncFavorites(setOf("10"))

    assertFalse(repo.reorderHintShownFlow.first())

    repo.markReorderHintShown()
    assertTrue(repo.reorderHintShownFlow.first())

    val rawPrefs = dataStore.data.first()
    assertEquals(true, rawPrefs[UserPrefKeys.REORDER_HINT_SHOWN])

    assertEquals("Tariq", repo.userNameFlow.first())
    assertEquals(AppLanguage.EN, repo.languageFlow.first())
    assertEquals(SonvaThemeMode.DARK, repo.themeModeFlow.first())
    assertEquals(listOf("3", "1", "2"), repo.allTracksCustomOrderFlow.first())
    assertEquals(listOf("Workout"), repo.customPlaylistNamesFlow.first())
    assertEquals(mapOf("Workout" to listOf("10", "20")), repo.customPlaylistsMapFlow.first())
    assertEquals(setOf("10"), repo.favoriteIdsFlow.first())
  }

  @Test
  fun `default themeMode is DARK when no preference is saved`() = runTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val storeFile = tempFolder.newFile("sonva_default_theme.preferences_pb")
    val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope) { storeFile }
    val repo = UserPreferencesRepository.createForTesting(context, dataStore)

    assertEquals(SonvaThemeMode.DARK, repo.themeModeFlow.first())
    assertEquals(SonvaThemeMode.DARK, SonvaThemeMode.fromWireName(null))
    assertEquals(SonvaThemeMode.DARK, SonvaThemeMode.fromWireName("unknown_value"))
  }

  @Test
  fun `migrates legacy EQ_VISUALIZER_STYLE to CANVAS_VISUALIZER_STYLE and writes new styles away from eq_ keys`() = runTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val storeFile = tempFolder.newFile("sonva_visualizer_migration.preferences_pb")
    val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope) { storeFile }
    dataStore.edit { prefs ->
      prefs[UserPrefKeys.EQ_VISUALIZER_STYLE] = VisualizerStyle.SPECTRUM_BARS.wireName
    }

    val repo = UserPreferencesRepository.createForTesting(context, dataStore, autoMigrate = false)
    // Fallback reads legacy value immediately before migration completes
    assertEquals(VisualizerStyle.SPECTRUM_BARS, repo.visualizerStyleFlow.first())

    // Explicit migration copies into CANVAS_VISUALIZER_STYLE non-destructively
    repo.ensureMigrated()
    val migratedRaw = dataStore.data.first()
    assertEquals(VisualizerStyle.SPECTRUM_BARS.wireName, migratedRaw[UserPrefKeys.CANVAS_VISUALIZER_STYLE])
    assertEquals(VisualizerStyle.SPECTRUM_BARS, repo.visualizerStyleFlow.first())

    // Saving a new style writes strictly to CANVAS_VISUALIZER_STYLE without altering legacy EQ_VISUALIZER_STYLE
    repo.saveVisualizerStyle(VisualizerStyle.MIRROR_SYMMETRY)
    assertEquals(VisualizerStyle.MIRROR_SYMMETRY, repo.visualizerStyleFlow.first())
    assertEquals(VisualizerStyle.MIRROR_SYMMETRY, repo.equalizerStateFlow.first().visualizerStyle)
    val updatedRaw = dataStore.data.first()
    assertEquals(VisualizerStyle.MIRROR_SYMMETRY.wireName, updatedRaw[UserPrefKeys.CANVAS_VISUALIZER_STYLE])
    assertEquals(VisualizerStyle.SPECTRUM_BARS.wireName, updatedRaw[UserPrefKeys.EQ_VISUALIZER_STYLE])
  }
}
