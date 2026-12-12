package com.example

import android.app.Application
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.AppLanguage
import com.example.data.model.AudioTrack
import com.example.data.model.NotificationSettings
import com.example.data.model.PlaybackBehaviorSettings
import com.example.data.model.QueueEntry
import com.example.data.model.QueueEntryOrigin
import com.example.data.model.QueueSource
import com.example.data.model.SonvaThemeMode
import com.example.data.preferences.LegacyFlutterPrefsMigrator
import com.example.data.preferences.MediaPreferences
import com.example.data.preferences.UserPrefKeys
import com.example.data.preferences.UserPreferencesRepository
import com.example.playback.MediaEngineHolder
import com.example.playback.NewAudioNotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Rm10PreferencesAndQueueConsistencyTest {

  @get:Rule
  val tempFolder = TemporaryFolder()

  private lateinit var app: Application
  private val activeStoreJobs = mutableListOf<Job>()

  @Before
  fun setUp() {
    app = ApplicationProvider.getApplicationContext()
    MediaPreferences.beforeSessionCommitLockForTesting = null
    MediaPreferences.afterSessionCommitAttemptForTesting = null
    UserPreferencesRepository.setInstanceForTesting(null)
    MediaEngineHolder.resetForTesting()
    clearAllTestPrefs()
    Shadows.shadowOf(app.mainLooper).idle()
  }

  @After
  fun tearDown() {
    MediaPreferences.beforeSessionCommitLockForTesting = null
    MediaPreferences.afterSessionCommitAttemptForTesting = null
    UserPreferencesRepository.setInstanceForTesting(null)
    MediaEngineHolder.resetForTesting()
    Shadows.shadowOf(app.mainLooper).idle()
    val jobs = activeStoreJobs.toList()
    activeStoreJobs.clear()
    jobs.forEach(::closeStoreJob)
    clearAllTestPrefs()
  }

  private fun clearAllTestPrefs() {
    app.getSharedPreferences("media_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    app.getSharedPreferences(LegacyFlutterPrefsMigrator.LEGACY_PREFS_NAME, Context.MODE_PRIVATE)
      .edit().clear().commit()
    app.getSharedPreferences("sonva_audio_baseline_v1", Context.MODE_PRIVATE)
      .edit().clear().commit()
    app.getSharedPreferences("sonva_notif_lang_cache_v1", Context.MODE_PRIVATE)
      .edit().clear().commit()
  }

  private fun createDataStore(file: File): Pair<DataStore<Preferences>, Job> {
    val job = SupervisorJob()
    activeStoreJobs += job
    val store = PreferenceDataStoreFactory.create(
      scope = CoroutineScope(job + Dispatchers.IO),
    ) { file }
    return store to job
  }

  private fun closeStoreJob(job: Job) {
    job.cancel()
    val drainDeadline = System.currentTimeMillis() + 500L
    while (!job.isCompleted && System.currentTimeMillis() < drainDeadline) {
      Shadows.shadowOf(app.mainLooper).idle()
      Thread.sleep(5L)
    }
    val completed = runBlocking {
      withTimeoutOrNull(3_000L) {
        job.cancelAndJoin()
        true
      }
    }
    assertTrue("DataStore job did not finish cleanly", completed == true)
  }

  private suspend fun awaitUntil(timeoutMs: Long = 5_000L, predicate: suspend () -> Boolean) {
    val deadline = System.currentTimeMillis() + timeoutMs
    while (System.currentTimeMillis() < deadline) {
      Shadows.shadowOf(app.mainLooper).idle()
      if (predicate()) return
      Thread.sleep(10L)
    }
    Shadows.shadowOf(app.mainLooper).idle()
    assertTrue("Condition timed out after ${timeoutMs}ms", predicate())
  }

  private fun sampleTrack(id: String, title: String = "Track $id") = AudioTrack(
    id = id,
    uri = "content://media/external/audio/media/$id",
    title = title,
    artist = "Artist $id",
    album = "Album $id",
    albumId = "alb_$id",
    albumArtUri = "content://art/$id",
    durationMs = 195_000L,
    displayName = "$id.mp3",
    path = null,
    dateAddedSec = 1_700_000_000L,
    sizeBytes = 4_000_000L,
  )

  @Test
  fun `legacy media_prefs favorites and Flutter prefs migrate once and never resurrect cleared empty set`() = runBlocking {
    val mediaSp = app.getSharedPreferences("media_prefs", Context.MODE_PRIVATE)
    mediaSp.edit().putStringSet("favorites_ids", setOf("legacy-a", "legacy-b")).commit()

    val flutterSp = app.getSharedPreferences(LegacyFlutterPrefsMigrator.LEGACY_PREFS_NAME, Context.MODE_PRIVATE)
    flutterSp.edit()
      .putString("flutter.sonva_user_name", "Tariq")
      .putBoolean("flutter.new_song_notifications_sound_enabled", false)
      .commit()

    val storeFile = File(tempFolder.root, "rm10_migration.preferences_pb")
    val (store1, _) = createDataStore(storeFile)
    val repo1 = UserPreferencesRepository.createForTesting(app, store1, autoMigrate = false)

    // Pre-migration fallback immediately exposes legacy media_prefs favorites
    assertEquals(setOf("legacy-a", "legacy-b"), repo1.favoriteIdsFlow.first())

    // Explicit migration is idempotent and non-destructive
    repo1.ensureMigrated()
    repo1.ensureMigrated()
    val migratedRaw = store1.data.first()
    assertEquals(true, migratedRaw[LegacyFlutterPrefsMigrator.KEY_MIGRATED])
    assertEquals(true, migratedRaw[UserPrefKeys.LEGACY_MEDIA_FAVS_MIGRATED])
    assertEquals(setOf("legacy-a", "legacy-b"), migratedRaw[UserPrefKeys.FAVORITE_IDS])
    assertEquals("Tariq", repo1.userNameFlow.first())
    assertFalse(repo1.notificationSettingsFlow.first().soundEnabled)

    // Clearing all favorites must persist emptySet() cleanly
    repo1.setFavorite("legacy-a", false)
    repo1.setFavorite("legacy-b", false)
    assertEquals(emptySet<String>(), repo1.favoriteIdsFlow.first())

    // Shut down first DataStore instance and reopen same file in a fresh session
    // while media_prefs still holds the legacy favorites_ids key
    UserPreferencesRepository.setInstanceForTesting(null)
    val jobsToClose = activeStoreJobs.toList()
    activeStoreJobs.clear()
    jobsToClose.forEach(::closeStoreJob)

    val (store2, _) = createDataStore(storeFile)
    val repo2 = UserPreferencesRepository.createForTesting(app, store2, autoMigrate = true)
    UserPreferencesRepository.setInstanceForTesting(repo2)
    repo2.resolveAndMarkStartupState()
    MediaEngineHolder.prepareForAppLaunch(app)

    awaitUntil {
      Shadows.shadowOf(app.mainLooper).idle()
      repo2.favoriteIdsFlow.first().isEmpty()
    }
    assertEquals(emptySet<String>(), repo2.favoriteIdsFlow.first())
    assertEquals(emptySet<String>(), MediaEngineHolder.playbackState.value.favoriteIds)
    // Legacy value remains preserved untouched for backward-read safety
    assertEquals(setOf("legacy-a", "legacy-b"), mediaSp.getStringSet("favorites_ids", null))
  }

  @Test
  fun `fresh repository and MediaPreferences preserve exact established default values`() = runBlocking {
    val storeFile = File(tempFolder.root, "rm10_defaults.preferences_pb")
    val (store, _) = createDataStore(storeFile)
    val repo = UserPreferencesRepository.createForTesting(app, store, autoMigrate = true)

    assertEquals(SonvaThemeMode.DARK, repo.themeModeFlow.first())
    assertEquals(AppLanguage.AR, repo.languageFlow.first())
    assertEquals(emptySet<String>(), repo.favoriteIdsFlow.first())
    assertEquals(NotificationSettings(), repo.notificationSettingsFlow.first())
    assertEquals(PlaybackBehaviorSettings(), repo.playbackBehaviorFlow.first())
    assertEquals(0, repo.minAudioDurationSecFlow.first())

    val session = MediaPreferences.loadPlaybackSessionReady(app)
    assertTrue(session.queueOutcome is MediaPreferences.QueueLoadOutcome.Ready)
    assertTrue((session.queueOutcome as MediaPreferences.QueueLoadOutcome.Ready).entries.isEmpty())
    assertEquals(QueueSource.UNKNOWN, session.source)
    assertEquals(0, session.index)
    assertEquals(0L, session.positionMs)
    assertEquals(0, session.repeatMode)
    assertFalse(session.shuffleMode)
  }

  @Test
  fun `MediaEngineHolder favorite toggles persist solely to DataStore and backup import updates playbackState`() = runBlocking {
    val storeFile = File(tempFolder.root, "rm10_single_owner_favs.preferences_pb")
    val (store, _) = createDataStore(storeFile)
    val repo = UserPreferencesRepository.createForTesting(app, store, autoMigrate = true)
    UserPreferencesRepository.setInstanceForTesting(repo)

    val t1 = sampleTrack("t1", "Song One")
    val t2 = sampleTrack("t2", "Song Two")
    MediaEngineHolder.prepareForAppLaunch(app)
    MediaEngineHolder.loadQueue(listOf(t1, t2), QueueSource.ALL_SONGS, startIndex = 0, autoPlay = false)
    Shadows.shadowOf(app.mainLooper).idle()

    // Toggle favorite on current track (t1)
    assertTrue(MediaEngineHolder.toggleFavoriteForCurrent())
    assertTrue(MediaEngineHolder.playbackState.value.isFavorite)
    assertEquals(setOf("t1"), MediaEngineHolder.playbackState.value.favoriteIds)

    awaitUntil { repo.favoriteIdsFlow.first() == setOf("t1") }
    // DataStore is the single owner; media_prefs must NOT receive favorites_ids dual-writes
    val mediaSp = app.getSharedPreferences("media_prefs", Context.MODE_PRIVATE)
    assertFalse(mediaSp.contains("favorites_ids"))

    // Simulate external/backup update directly into DataStore
    val backupJson = """
      {
        "schemaVersion": 1,
        "app": "Sonva",
        "favoriteIds": ["t2"]
      }
    """.trimIndent()
    assertTrue(repo.importFullAppBackupJson(backupJson))
    assertEquals(setOf("t2"), repo.favoriteIdsFlow.first())

    awaitUntil { MediaEngineHolder.playbackState.value.favoriteIds == setOf("t2") }
    assertFalse(MediaEngineHolder.playbackState.value.isFavorite)
    assertFalse(mediaSp.contains("favorites_ids"))
  }

  @Test
  fun `concurrent favorite toggles playlist edits and session progress writes preserve consistency`() = runBlocking {
    val storeFile = File(tempFolder.root, "rm10_concurrency.preferences_pb")
    val (store, _) = createDataStore(storeFile)
    val repo = UserPreferencesRepository.createForTesting(app, store, autoMigrate = true)
    UserPreferencesRepository.setInstanceForTesting(repo)

    withTimeout(10_000L) {
      coroutineScope {
        val favJobs = (0 until 12).map { idx ->
          async(Dispatchers.Default) { repo.setFavorite("track_$idx", true) }
        }
        val playlistAdds = (0 until 6).map { idx ->
          async(Dispatchers.Default) { repo.addTracksToPlaylist("Mix", listOf("track_$idx")) }
        }
        val nameJob = async(Dispatchers.Default) { repo.setUserName("Samira") }
        val durationJob = async(Dispatchers.Default) { repo.setMinAudioDurationSec(25) }
        (favJobs + playlistAdds + listOf(nameJob, durationJob)).awaitAll()
      }
      repo.removeTrackFromPlaylist("Mix", "track_0")
    }

    val expectedFavs = (0 until 12).map { "track_$it" }.toSet()
    assertEquals(expectedFavs, repo.favoriteIdsFlow.first())
    assertEquals("Samira", repo.userNameFlow.first())
    assertEquals(25, repo.minAudioDurationSecFlow.first())
    val mixTracks = repo.customPlaylistsMapFlow.first()["Mix"].orEmpty()
    assertEquals(5, mixTracks.size)
    assertFalse(mixTracks.contains("track_0"))

    // Concurrent MediaEngineHolder rapid toggles must not drop earlier toggles
    val repo2File = File(tempFolder.root, "rm10_engine_favs.preferences_pb")
    val (store2, _) = createDataStore(repo2File)
    val repo2 = UserPreferencesRepository.createForTesting(app, store2, autoMigrate = true)
    UserPreferencesRepository.setInstanceForTesting(repo2)
    MediaEngineHolder.prepareForAppLaunch(app)
    val tracks = listOf(sampleTrack("c1"), sampleTrack("c2"), sampleTrack("c3"))
    MediaEngineHolder.loadQueue(tracks, QueueSource.ALL_SONGS, 0, autoPlay = false)
    Shadows.shadowOf(app.mainLooper).idle()

    MediaEngineHolder.toggleFavoriteById("c1")
    MediaEngineHolder.toggleFavoriteById("c2")
    MediaEngineHolder.toggleFavoriteById("c3")

    awaitUntil { repo2.favoriteIdsFlow.first() == setOf("c1", "c2", "c3") }
    assertEquals(setOf("c1", "c2", "c3"), MediaEngineHolder.playbackState.value.favoriteIds)

    // Atomic batched progress write updates both index and position cleanly
    MediaPreferences.saveQueueSession(
      context = app,
      entries = tracks.map { QueueEntry.fromTrack(it) },
      source = QueueSource.ALL_SONGS,
      index = 0,
      positionMs = 1_000L,
    )
    MediaPreferences.savePlaybackProgress(app, index = 2, positionMs = 77_500L)
    val snap = MediaPreferences.loadPlaybackSessionReady(app)
    assertEquals(2, snap.index)
    assertEquals(77_500L, snap.positionMs)
  }

  @Test
  fun `startup hydration does not overwrite early repeat shuffle or newer loadQueue mutations`() = runBlocking {
    val storeFile = File(tempFolder.root, "rm10_hydration_race.preferences_pb")
    val (store, _) = createDataStore(storeFile)
    val repo = UserPreferencesRepository.createForTesting(app, store, autoMigrate = true)
    UserPreferencesRepository.setInstanceForTesting(repo)

    val t1 = sampleTrack("r1")
    val t2 = sampleTrack("r2")
    val t3 = sampleTrack("r3")

    // Case A: early setRepeatMode / setShuffleMode right after prepareForAppLaunch
    MediaPreferences.saveQueueSessionCommitted(
      context = app,
      entries = listOf(QueueEntry.fromTrack(t1), QueueEntry.fromTrack(t2)),
      source = QueueSource.CUSTOM_PLAYLIST,
      index = 1,
      positionMs = 15_000L,
    )
    MediaPreferences.saveRepeatMode(app, 2)
    MediaPreferences.saveShuffleMode(app, true)

    MediaEngineHolder.prepareForAppLaunch(app)
    MediaEngineHolder.setRepeatMode(1)
    MediaEngineHolder.setShuffleMode(false)

    awaitUntil { MediaEngineHolder.playbackState.value.queue.size == 2 }
    assertEquals(1, MediaEngineHolder.playbackState.value.repeatMode)
    assertFalse(MediaEngineHolder.playbackState.value.shuffleMode)
    assertEquals(1, MediaEngineHolder.playbackState.value.currentIndex)
    assertEquals(15_000L, MediaEngineHolder.playbackState.value.positionMs)

    // Case B: newer loadQueue immediately after restoreLastSession cancels stale restore & persists t3
    MediaEngineHolder.resetForTesting()
    Shadows.shadowOf(app.mainLooper).idle()
    MediaPreferences.saveQueueSessionCommitted(
      context = app,
      entries = listOf(QueueEntry.fromTrack(t1), QueueEntry.fromTrack(t2)),
      source = QueueSource.ALL_SONGS,
      index = 1,
      positionMs = 20_000L,
    )
    repo.saveAllTracksOrder(listOf("r2", "r1"))

    MediaEngineHolder.restoreLastSession(app)
    MediaEngineHolder.loadQueue(
      tracks = listOf(t3),
      source = QueueSource.CUSTOM_PLAYLIST,
      startIndex = 0,
      startPositionMs = 0L,
      autoPlay = false,
    )

    awaitUntil { MediaEngineHolder.playbackState.value.queue.map { it.id } == listOf("r3") }
    Shadows.shadowOf(app.mainLooper).idle()
    assertEquals(QueueSource.CUSTOM_PLAYLIST, MediaEngineHolder.currentQueueSource)
    val persistedAfter = MediaPreferences.loadPlaybackSessionReady(app)
    val persistedEntries = (persistedAfter.queueOutcome as MediaPreferences.QueueLoadOutcome.Ready).entries
    assertEquals(listOf("r3"), persistedEntries.map { it.track.id })
    assertEquals(QueueSource.CUSTOM_PLAYLIST, persistedAfter.source)
  }

  @Test
  fun `queue restoration reconciles ALL_SONGS with custom order while preserving entryId index position and modes`() = runBlocking {
    val storeFile = File(tempFolder.root, "rm10_queue_reconcile.preferences_pb")
    val (store, _) = createDataStore(storeFile)
    val repo = UserPreferencesRepository.createForTesting(app, store, autoMigrate = true)
    UserPreferencesRepository.setInstanceForTesting(repo)

    repo.saveAllTracksOrder(listOf("2", "3", "1"))

    val entries = listOf(
      QueueEntry("e1", sampleTrack("1"), QueueEntryOrigin.SOURCE_TRACK),
      QueueEntry("e2", sampleTrack("2"), QueueEntryOrigin.SOURCE_TRACK),
      QueueEntry("e3", sampleTrack("3"), QueueEntryOrigin.SOURCE_TRACK),
    )
    MediaPreferences.saveQueueSessionCommitted(
      context = app,
      entries = entries,
      source = QueueSource.ALL_SONGS,
      index = 2, // active entry = e3 / track 3
      positionMs = 44_000L,
    )
    MediaPreferences.saveRepeatMode(app, 1)
    MediaPreferences.saveShuffleMode(app, true)

    MediaEngineHolder.prepareForAppLaunch(app)

    awaitUntil { MediaEngineHolder.currentQueueEntries.size == 3 }
    assertEquals(listOf("e2", "e3", "e1"), MediaEngineHolder.currentQueueEntries.map { it.entryId })
    assertEquals(1, MediaEngineHolder.playbackState.value.currentIndex)
    assertEquals("3", MediaEngineHolder.playbackState.value.currentTrack?.id)
    assertEquals(44_000L, MediaEngineHolder.playbackState.value.positionMs)
    assertEquals(1, MediaEngineHolder.playbackState.value.repeatMode)
    assertTrue(MediaEngineHolder.playbackState.value.shuffleMode)

    val diskSnap = MediaPreferences.loadPlaybackSessionReady(app)
    val diskEntries = (diskSnap.queueOutcome as MediaPreferences.QueueLoadOutcome.Ready).entries
    assertEquals(listOf("e2", "e3", "e1"), diskEntries.map { it.entryId })
    assertEquals(1, diskSnap.index)
    assertEquals(44_000L, diskSnap.positionMs)
  }

  @Test
  fun `legacy queue upgrade corrupt preservation and concurrent NewAudioNotificationHelper sync stay safe`() = runBlocking {
    val sp = app.getSharedPreferences("media_prefs", Context.MODE_PRIVATE)
    val legacyQueueJson = """[{"id":"901","uri":"content://audio/901","title":"Legacy"}]"""
    sp.edit().putString("last_queue", legacyQueueJson).commit()

    val first = MediaPreferences.loadPlaybackSessionReady(app)
    val ready1 = first.queueOutcome as MediaPreferences.QueueLoadOutcome.Ready
    assertTrue(ready1.wasUpgraded)
    assertEquals(1, ready1.entries.size)
    assertTrue(ready1.entries[0].entryId.isNotBlank())

    val second = MediaPreferences.loadPlaybackSessionReady(app)
    val ready2 = second.queueOutcome as MediaPreferences.QueueLoadOutcome.Ready
    assertFalse(ready2.wasUpgraded)
    assertEquals(ready1.entries[0].entryId, ready2.entries[0].entryId)

    val corrupt = "{corrupt-queue-json"
    sp.edit().putString("last_queue", corrupt).commit()
    val corruptOutcome = MediaPreferences.loadPlaybackSessionReady(app).queueOutcome
    assertTrue(corruptOutcome is MediaPreferences.QueueLoadOutcome.CorruptPreserved)
    assertEquals(corrupt, sp.getString("last_queue", null))

    // Concurrent baseline sync does not throw or corrupt sonva_audio_baseline_v1
    val storeFile = File(tempFolder.root, "rm10_echo_baseline.preferences_pb")
    val (store, _) = createDataStore(storeFile)
    val repo = UserPreferencesRepository.createForTesting(app, store, autoMigrate = true)
    UserPreferencesRepository.setInstanceForTesting(repo)

    val baselineTracks = listOf(sampleTrack("a1"))
    NewAudioNotificationHelper.syncAndNotifyIfNeeded(app, baselineTracks)
    val expanded = listOf(sampleTrack("a1"), sampleTrack("a2"))
    coroutineScope {
      val j1 = async(Dispatchers.Default) { NewAudioNotificationHelper.syncAndNotifyIfNeeded(app, expanded) }
      val j2 = async(Dispatchers.Default) { NewAudioNotificationHelper.syncAndNotifyIfNeeded(app, expanded) }
      awaitAll(j1, j2)
    }
    val baselineSp = app.getSharedPreferences("sonva_audio_baseline_v1", Context.MODE_PRIVATE)
    assertTrue(baselineSp.getBoolean("audio_library_baseline_ready_v1", false))
    assertEquals(
      setOf("a1:4000000", "a2:4000000"),
      baselineSp.getStringSet("known_audio_tracks_v1", emptySet()),
    )
  }

  @Test
  fun `in-flight restore past initial generation check cannot commit stale queue after loadQueue or playAllFromLibrary`() = runBlocking {
    val storeFile = File(tempFolder.root, "rm10_commit_interleave.preferences_pb")
    val (store1, _) = createDataStore(storeFile)
    val repo1 = UserPreferencesRepository.createForTesting(app, store1, autoMigrate = true)
    UserPreferencesRepository.setInstanceForTesting(repo1)

    val t1 = sampleTrack("i1")
    val t2 = sampleTrack("i2")
    val t3 = sampleTrack("i3")
    val t4 = sampleTrack("i4")
    repo1.saveAllTracksOrder(listOf("i2", "i1"))

    // Case A: old restore passes initial generation check, loadQueue + mode updates supersede it,
    // old restore attempts to commit afterward, and persisted state survives cold reopen.
    MediaPreferences.saveQueueSessionCommitted(
      context = app,
      entries = listOf(QueueEntry.fromTrack(t1), QueueEntry.fromTrack(t2)),
      source = QueueSource.ALL_SONGS,
      index = 1,
      positionMs = 25_000L,
    )
    MediaPreferences.saveRepeatMode(app, 2)
    MediaPreferences.saveShuffleMode(app, true)

    val reachedCommitLockA = CountDownLatch(1)
    val allowCommitAttemptA = CountDownLatch(1)
    val commitAttemptFinishedA = CountDownLatch(1)
    val committedResultA = AtomicBoolean(true)

    try {
      MediaPreferences.beforeSessionCommitLockForTesting = {
        reachedCommitLockA.countDown()
        assertTrue("Timed out waiting to proceed with restore commit attempt", allowCommitAttemptA.await(5, TimeUnit.SECONDS))
      }
      MediaPreferences.afterSessionCommitAttemptForTesting = { committed ->
        committedResultA.set(committed)
        commitAttemptFinishedA.countDown()
      }

      MediaEngineHolder.restoreLastSession(app)
      assertTrue(
        "Old restore did not reach commit lock entry after initial generation check",
        reachedCommitLockA.await(5, TimeUnit.SECONDS),
      )
      MediaPreferences.beforeSessionCommitLockForTesting = null

      MediaEngineHolder.loadQueue(
        tracks = listOf(t3),
        source = QueueSource.CUSTOM_PLAYLIST,
        startIndex = 0,
        startPositionMs = 7_500L,
        autoPlay = false,
      )
      MediaEngineHolder.setRepeatMode(1)
      MediaEngineHolder.setShuffleMode(false)
      Shadows.shadowOf(app.mainLooper).idle()

      allowCommitAttemptA.countDown()
      assertTrue("Old restore commit attempt did not finish", commitAttemptFinishedA.await(5, TimeUnit.SECONDS))
      assertFalse("Superseded restore must NOT commit stale queue over loadQueue", committedResultA.get())
    } finally {
      allowCommitAttemptA.countDown()
      MediaPreferences.beforeSessionCommitLockForTesting = null
      MediaPreferences.afterSessionCommitAttemptForTesting = null
    }

    // Reopen / reload from persisted storage after resetting all in-memory engine & repository state
    MediaEngineHolder.resetForTesting()
    UserPreferencesRepository.setInstanceForTesting(null)
    val jobsAfterCaseA = activeStoreJobs.toList()
    activeStoreJobs.clear()
    jobsAfterCaseA.forEach(::closeStoreJob)

    val (store2, _) = createDataStore(storeFile)
    val repo2 = UserPreferencesRepository.createForTesting(app, store2, autoMigrate = true)
    UserPreferencesRepository.setInstanceForTesting(repo2)

    val diskAfterCaseA = MediaPreferences.loadPlaybackSessionReady(app)
    val diskEntriesA = (diskAfterCaseA.queueOutcome as MediaPreferences.QueueLoadOutcome.Ready).entries
    assertEquals(listOf("i3"), diskEntriesA.map { it.track.id })
    assertEquals(QueueSource.CUSTOM_PLAYLIST, diskAfterCaseA.source)
    assertEquals(0, diskAfterCaseA.index)
    assertEquals(7_500L, diskAfterCaseA.positionMs)
    assertEquals(1, diskAfterCaseA.repeatMode)
    assertFalse(diskAfterCaseA.shuffleMode)

    MediaEngineHolder.prepareForAppLaunch(app)
    awaitUntil { MediaEngineHolder.playbackState.value.queue.map { it.id } == listOf("i3") }
    assertEquals(QueueSource.CUSTOM_PLAYLIST, MediaEngineHolder.currentQueueSource)
    assertEquals(0, MediaEngineHolder.playbackState.value.currentIndex)
    assertEquals(7_500L, MediaEngineHolder.playbackState.value.positionMs)
    assertEquals(1, MediaEngineHolder.playbackState.value.repeatMode)
    assertFalse(MediaEngineHolder.playbackState.value.shuffleMode)

    // Case B: old restore passes initial generation check, playAllFromLibrary supersedes it
    // (mutating queue, source, repeatMode, and shuffleMode), and persisted state survives cold reopen.
    MediaEngineHolder.resetForTesting()
    Shadows.shadowOf(app.mainLooper).idle()
    MediaPreferences.saveQueueSessionCommitted(
      context = app,
      entries = listOf(QueueEntry.fromTrack(t1), QueueEntry.fromTrack(t2)),
      source = QueueSource.ALL_SONGS,
      index = 1,
      positionMs = 31_000L,
    )
    MediaPreferences.saveRepeatMode(app, 2)
    MediaPreferences.saveShuffleMode(app, true)

    val reachedCommitLockB = CountDownLatch(1)
    val allowCommitAttemptB = CountDownLatch(1)
    val commitAttemptFinishedB = CountDownLatch(1)
    val committedResultB = AtomicBoolean(true)

    try {
      MediaPreferences.beforeSessionCommitLockForTesting = {
        reachedCommitLockB.countDown()
        assertTrue("Timed out waiting to proceed with restore commit attempt (Case B)", allowCommitAttemptB.await(5, TimeUnit.SECONDS))
      }
      MediaPreferences.afterSessionCommitAttemptForTesting = { committed ->
        committedResultB.set(committed)
        commitAttemptFinishedB.countDown()
      }

      MediaEngineHolder.restoreLastSession(app)
      assertTrue(
        "Old restore did not reach commit lock entry in Case B",
        reachedCommitLockB.await(5, TimeUnit.SECONDS),
      )
      MediaPreferences.beforeSessionCommitLockForTesting = null

      MediaEngineHolder.playAllFromLibrary(
        tracks = listOf(t3, t4),
        source = QueueSource.SORTED_LIBRARY,
      )
      Shadows.shadowOf(app.mainLooper).idle()

      allowCommitAttemptB.countDown()
      assertTrue("Old restore commit attempt did not finish in Case B", commitAttemptFinishedB.await(5, TimeUnit.SECONDS))
      assertFalse("Superseded restore must NOT commit stale queue over playAllFromLibrary", committedResultB.get())
    } finally {
      allowCommitAttemptB.countDown()
      MediaPreferences.beforeSessionCommitLockForTesting = null
      MediaPreferences.afterSessionCommitAttemptForTesting = null
    }

    MediaEngineHolder.resetForTesting()
    UserPreferencesRepository.setInstanceForTesting(null)
    val jobsAfterCaseB = activeStoreJobs.toList()
    activeStoreJobs.clear()
    jobsAfterCaseB.forEach(::closeStoreJob)

    val (store3, _) = createDataStore(storeFile)
    val repo3 = UserPreferencesRepository.createForTesting(app, store3, autoMigrate = true)
    UserPreferencesRepository.setInstanceForTesting(repo3)

    val diskAfterCaseB = MediaPreferences.loadPlaybackSessionReady(app)
    val diskEntriesB = (diskAfterCaseB.queueOutcome as MediaPreferences.QueueLoadOutcome.Ready).entries
    assertEquals(listOf("i3", "i4"), diskEntriesB.map { it.track.id })
    assertEquals(QueueSource.SORTED_LIBRARY, diskAfterCaseB.source)
    assertEquals(0, diskAfterCaseB.index)
    assertEquals(0L, diskAfterCaseB.positionMs)
    assertEquals(0, diskAfterCaseB.repeatMode)
    assertFalse(diskAfterCaseB.shuffleMode)

    MediaEngineHolder.prepareForAppLaunch(app)
    awaitUntil { MediaEngineHolder.playbackState.value.queue.map { it.id } == listOf("i3", "i4") }
    assertEquals(QueueSource.SORTED_LIBRARY, MediaEngineHolder.currentQueueSource)
    assertEquals(0, MediaEngineHolder.playbackState.value.currentIndex)
    assertEquals(0L, MediaEngineHolder.playbackState.value.positionMs)
    assertEquals(0, MediaEngineHolder.playbackState.value.repeatMode)
    assertFalse(MediaEngineHolder.playbackState.value.shuffleMode)
  }
}
