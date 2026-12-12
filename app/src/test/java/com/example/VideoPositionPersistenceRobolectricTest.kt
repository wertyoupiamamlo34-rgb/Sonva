package com.example

import android.app.Application
import android.content.Intent
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.media3.common.Player
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.PlaybackBehaviorSettings
import com.example.data.model.VideoIdentityRecord
import com.example.data.model.VideoItem
import com.example.data.model.VideoPlaybackPositionEntry
import com.example.data.preferences.UserPrefKeys
import com.example.data.preferences.UserPreferencesRepository
import com.example.playback.VideoPlaybackEngine
import com.example.playback.VideoPlaybackService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VideoPositionPersistenceRobolectricTest {

  @get:Rule
  val tempFolder = TemporaryFolder()

  private lateinit var app: Application
  private val activeStoreJobs = mutableListOf<Job>()
  private val jsonCodec = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
  }

  private val video1 = VideoItem(
    id = "external:101",
    uri = "content://media/external/video/media/101",
    title = "Ocean Intro",
    displayName = "ocean.mp4",
    durationMs = 120_000L,
    width = 1920,
    height = 1080,
  )

  private val video2 = VideoItem(
    id = "external:102",
    uri = "content://media/external/video/media/102",
    title = "City Timelapse",
    displayName = "city.mp4",
    durationMs = 180_000L,
    width = 1920,
    height = 1080,
  )

  private val video3 = VideoItem(
    id = "external:103",
    uri = "content://media/external/video/media/103",
    title = "Mountain Dusk",
    displayName = "mountain.mp4",
    durationMs = 90_000L,
    width = 1280,
    height = 720,
  )

  private val shortClip = VideoItem(
    id = "external:104",
    uri = "content://media/external/video/media/104",
    title = "Tiny Bumper",
    displayName = "bumper.mp4",
    durationMs = 2_000L,
    width = 1280,
    height = 720,
  )

  private val hiddenVaultVideo = VideoItem(
    id = "external:999",
    uri = "file:///data/user/0/com.example/files/vault/secret.mp4",
    title = "Vault Clip",
    displayName = "secret.mp4",
    durationMs = 95_000L,
    width = 1920,
    height = 1080,
  )

  @Before
  fun setUp() {
    app = ApplicationProvider.getApplicationContext()
    VideoPlaybackEngine.simulateProcessDeathResetForTesting()
    UserPreferencesRepository.setInstanceForTesting(null)
  }

  @After
  fun tearDown() {
    runBlocking {
      withTimeoutOrNull(3_000L) {
        VideoPlaybackEngine.flushAndAwaitForTesting(app)
      }
    }
    VideoPlaybackEngine.simulateProcessDeathResetForTesting()
    UserPreferencesRepository.setInstanceForTesting(null)
    Shadows.shadowOf(app.mainLooper).idle()
    val jobs = activeStoreJobs.toList()
    activeStoreJobs.clear()
    jobs.forEach(::closeStoreJob)
  }

  private fun createDataStore(file: File): Pair<DataStore<Preferences>, Job> {
    val job = SupervisorJob()
    activeStoreJobs += job
    val store = PreferenceDataStoreFactory.create(
      scope = CoroutineScope(job + Dispatchers.IO),
    ) { file }
    return store to job
  }

  private fun closeDataStore(job: Job) {
    activeStoreJobs.remove(job)
    closeStoreJob(job)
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
    if (completed != true) {
      throw AssertionError("DataStore storeJob failed to complete within 3000ms")
    }
  }

  private fun installRepo(dataStore: DataStore<Preferences>): UserPreferencesRepository {
    val repo = UserPreferencesRepository.createForTesting(
      appContext = app,
      dataStore = dataStore,
      autoMigrate = false,
    )
    UserPreferencesRepository.setInstanceForTesting(repo)
    return repo
  }

  private fun pumpColdRestore(expectedMinPositionMs: Long) {
    val deadline = System.currentTimeMillis() + 3_000L
    while (System.currentTimeMillis() < deadline) {
      Shadows.shadowOf(app.mainLooper).idle()
      val pos = VideoPlaybackEngine.player?.currentPosition ?: 0L
      if (pos >= expectedMinPositionMs) break
      Thread.sleep(10L)
    }
    Shadows.shadowOf(app.mainLooper).idle()
  }

  @Test
  fun `persists playback position across simulated process death and cold-restores without blocking`() {
    val storeFile = File(tempFolder.root, "video_resume.preferences_pb")

    // Process 1: play, seek, flush, release, kill process
    val (ds1, job1) = createDataStore(storeFile)
    val repo1 = installRepo(ds1)
    runBlocking { VideoPlaybackEngine.hydrateAndAwaitForTesting(app) }

    VideoPlaybackEngine.openAndPlay(app, video1, listOf(video1, video2))
    VideoPlaybackEngine.seekTo(42_500L)
    VideoPlaybackEngine.pauseIfPlaying()
    VideoPlaybackEngine.stopAndReleaseSession(app)
    runBlocking { VideoPlaybackEngine.flushAndAwaitForTesting(app) }

    val persisted = runBlocking { repo1.getVideoPlaybackPositionsSnapshot() }
    assertEquals(42_500L, persisted[video1.id]?.positionMs)

    UserPreferencesRepository.setInstanceForTesting(null)
    closeDataStore(job1)
    VideoPlaybackEngine.simulateProcessDeathResetForTesting()

    // Process 2: fresh repo + unhydrated VideoPlaybackEngine reading same DataStore
    val (ds2, _) = createDataStore(storeFile)
    installRepo(ds2)

    // Cold open WITHOUT calling hydrateAndAwaitForTesting first
    VideoPlaybackEngine.openAndPlay(app, video1, listOf(video1, video2))
    pumpColdRestore(42_500L)

    val restoredPlayer = VideoPlaybackEngine.player
    assertTrue(restoredPlayer != null)
    assertEquals(42_500L, restoredPlayer!!.currentPosition)
  }

  @Test
  fun `queue switching saves outgoing position while starting next previous and picked item from zero`() {
    val storeFile = File(tempFolder.root, "queue_stepping.preferences_pb")
    val (ds, _) = createDataStore(storeFile)
    val repo = installRepo(ds)

    // Pre-seed a previously saved position for video2 and video3 in DataStore
    runBlocking {
      repo.saveVideoPlaybackPositionsSnapshot(
        mapOf(
          video2.id to VideoPlaybackPositionEntry(positionMs = 55_000L, durationMs = video2.durationMs, updatedAtMs = 100L),
          video3.id to VideoPlaybackPositionEntry(positionMs = 31_000L, durationMs = video3.durationMs, updatedAtMs = 200L),
        )
      )
      VideoPlaybackEngine.hydrateAndAwaitForTesting(app)
    }

    val queue = listOf(video1, video2, video3)
    VideoPlaybackEngine.openAndPlay(app, video1, queue)
    VideoPlaybackEngine.seekTo(24_000L)

    // Stepping Next saves video1=24_000L and starts video2 from 0L (preserving queue-step semantics)
    assertTrue(VideoPlaybackEngine.playNextVideo())
    assertEquals(video2.id, VideoPlaybackEngine.state.value.currentVideo?.id)
    assertEquals(0L, VideoPlaybackEngine.player!!.currentPosition)

    runBlocking { VideoPlaybackEngine.flushAndAwaitForTesting(app) }
    val afterNext = runBlocking { repo.getVideoPlaybackPositionsSnapshot() }
    assertEquals(24_000L, afterNext[video1.id]?.positionMs)

    // Seek video2, pick queue index 2 -> saves video2 and starts video3 from 0L
    VideoPlaybackEngine.seekTo(61_000L)
    assertTrue(VideoPlaybackEngine.playQueueIndex(2))
    assertEquals(video3.id, VideoPlaybackEngine.state.value.currentVideo?.id)
    assertEquals(0L, VideoPlaybackEngine.player!!.currentPosition)

    runBlocking { VideoPlaybackEngine.flushAndAwaitForTesting(app) }
    val afterPick = runBlocking { repo.getVideoPlaybackPositionsSnapshot() }
    assertEquals(61_000L, afterPick[video2.id]?.positionMs)

    // Seek video3, step Previous -> saves video3 and starts video2 from 0L
    VideoPlaybackEngine.seekTo(19_000L)
    assertTrue(VideoPlaybackEngine.playPreviousVideo())
    assertEquals(video2.id, VideoPlaybackEngine.state.value.currentVideo?.id)
    assertEquals(0L, VideoPlaybackEngine.player!!.currentPosition)

    runBlocking { VideoPlaybackEngine.flushAndAwaitForTesting(app) }
    val afterPrev = runBlocking { repo.getVideoPlaybackPositionsSnapshot() }
    assertEquals(19_000L, afterPrev[video3.id]?.positionMs)
  }

  @Test
  fun `VideoPlaybackService onTaskRemoved and onDestroy flush active position to DataStore`() {
    val storeFile = File(tempFolder.root, "service_flush.preferences_pb")
    val (ds, _) = createDataStore(storeFile)
    val repo = installRepo(ds)
    runBlocking { VideoPlaybackEngine.hydrateAndAwaitForTesting(app) }

    VideoPlaybackEngine.openAndPlay(app, video1)
    val serviceController = Robolectric.buildService(VideoPlaybackService::class.java).create()
    val service = serviceController.get()

    VideoPlaybackEngine.seekTo(37_250L)
    service.onTaskRemoved(Intent())
    runBlocking { VideoPlaybackEngine.flushAndAwaitForTesting(app) }
    assertEquals(37_250L, runBlocking { repo.getVideoPlaybackPositionsSnapshot()[video1.id]?.positionMs })

    VideoPlaybackEngine.seekTo(48_500L)
    serviceController.destroy()
    runBlocking { VideoPlaybackEngine.flushAndAwaitForTesting(app) }
    assertEquals(48_500L, runBlocking { repo.getVideoPlaybackPositionsSnapshot()[video1.id]?.positionMs })
  }

  @Test
  fun `disabling rememberPlaybackPosition clears memory and DataStore and prevents restoring stale entries`() {
    val storeFile = File(tempFolder.root, "remember_disabled.preferences_pb")
    val (ds1, job1) = createDataStore(storeFile)
    val repo1 = installRepo(ds1)
    runBlocking { VideoPlaybackEngine.hydrateAndAwaitForTesting(app) }

    VideoPlaybackEngine.openAndPlay(app, video1)
    VideoPlaybackEngine.seekTo(33_000L)
    runBlocking { VideoPlaybackEngine.flushAndAwaitForTesting(app) }
    assertEquals(33_000L, runBlocking { repo1.getVideoPlaybackPositionsSnapshot()[video1.id]?.positionMs })

    // Disabling via repository + engine wipes both DataStore and in-memory map
    runBlocking {
      repo1.savePlaybackBehavior(PlaybackBehaviorSettings(rememberPlaybackPosition = false))
    }
    VideoPlaybackEngine.setRememberPositions(false, app)
    runBlocking { VideoPlaybackEngine.flushAndAwaitForTesting(app) }

    assertTrue(runBlocking { repo1.getVideoPlaybackPositionsSnapshot().isEmpty() })
    val rawAfterDisable = runBlocking { ds1.data.first() }
    assertNull(rawAfterDisable[UserPrefKeys.VIDEO_PLAYBACK_POSITIONS_JSON])

    // Subsequent seeks must not persist
    VideoPlaybackEngine.seekTo(15_000L)
    runBlocking { VideoPlaybackEngine.flushAndAwaitForTesting(app) }
    assertNull(runBlocking { ds1.data.first()[UserPrefKeys.VIDEO_PLAYBACK_POSITIONS_JSON] })

    // Even if stale JSON exists on disk while rememberPlaybackPosition == false, cold open must start at 0L
    runBlocking {
      ds1.edit { prefs ->
        prefs[UserPrefKeys.VIDEO_PLAYBACK_POSITIONS_JSON] = jsonCodec.encodeToString(
          mapOf(video1.id to VideoPlaybackPositionEntry(positionMs = 45_000L, durationMs = video1.durationMs, updatedAtMs = 500L))
        )
      }
    }
    UserPreferencesRepository.setInstanceForTesting(null)
    closeDataStore(job1)
    VideoPlaybackEngine.simulateProcessDeathResetForTesting()

    val (ds2, _) = createDataStore(storeFile)
    installRepo(ds2)
    VideoPlaybackEngine.openAndPlay(app, video1)
    Shadows.shadowOf(app.mainLooper).idle()
    runBlocking { VideoPlaybackEngine.flushAndAwaitForTesting(app) }
    Shadows.shadowOf(app.mainLooper).idle()

    assertEquals(0L, VideoPlaybackEngine.player!!.currentPosition)
  }

  @Test
  fun `near-end short duration and past-duration positions normalize and reset cleanly`() {
    val storeFile = File(tempFolder.root, "normalization.preferences_pb")
    val (ds1, job1) = createDataStore(storeFile)
    val repo1 = installRepo(ds1)
    runBlocking { VideoPlaybackEngine.hydrateAndAwaitForTesting(app) }

    // 1) Short clip (< 2501ms) should not save non-zero resume position
    VideoPlaybackEngine.openAndPlay(app, shortClip)
    VideoPlaybackEngine.seekTo(1_200L)
    runBlocking { VideoPlaybackEngine.flushAndAwaitForTesting(app) }
    assertFalse(runBlocking { repo1.getVideoPlaybackPositionsSnapshot().containsKey(shortClip.id) })

    // 2) Normal clip saved mid-way, then seeked into last 2.5s -> cleared from DataStore
    VideoPlaybackEngine.openAndPlay(app, video1)
    VideoPlaybackEngine.seekTo(40_000L)
    runBlocking { VideoPlaybackEngine.flushAndAwaitForTesting(app) }
    assertEquals(40_000L, runBlocking { repo1.getVideoPlaybackPositionsSnapshot()[video1.id]?.positionMs })

    VideoPlaybackEngine.seekTo(video1.durationMs - 1_500L) // 118_500ms >= 120_000 - 2_500
    runBlocking { VideoPlaybackEngine.flushAndAwaitForTesting(app) }
    assertFalse(runBlocking { repo1.getVideoPlaybackPositionsSnapshot().containsKey(video1.id) })

    // 3) Out-of-bounds stale timestamp on disk >= duration clamps/resets to 0L on cold restore
    runBlocking {
      ds1.edit { prefs ->
        prefs[UserPrefKeys.VIDEO_PLAYBACK_POSITIONS_JSON] = jsonCodec.encodeToString(
          mapOf(video3.id to VideoPlaybackPositionEntry(positionMs = video3.durationMs + 10_000L, durationMs = video3.durationMs, updatedAtMs = 999L))
        )
      }
    }
    UserPreferencesRepository.setInstanceForTesting(null)
    closeDataStore(job1)
    VideoPlaybackEngine.simulateProcessDeathResetForTesting()

    val (ds2, _) = createDataStore(storeFile)
    installRepo(ds2)
    runBlocking { VideoPlaybackEngine.hydrateAndAwaitForTesting(app) }
    VideoPlaybackEngine.openAndPlay(app, video3)
    assertEquals(0L, VideoPlaybackEngine.player!!.currentPosition)
  }

  @Test
  fun `hidden vault videos keep position in memory during session but never leak to DataStore`() {
    val storeFile = File(tempFolder.root, "hidden_vault_isolation.preferences_pb")
    val (ds1, job1) = createDataStore(storeFile)
    val repo1 = installRepo(ds1)
    runBlocking {
      // Also register a hidden identity record in DataStore for video2 to test record-based filtering
      repo1.saveVideoIdentityRecords(
        listOf(
          VideoIdentityRecord(
            recordId = "rec-hidden-2",
            volumeName = "external",
            lastKnownUri = video2.uri,
            isHidden = true,
          )
        )
      )
      VideoPlaybackEngine.hydrateAndAwaitForTesting(app)
    }

    // Play vault video and seek to 41_000L
    VideoPlaybackEngine.openAndPlay(app, hiddenVaultVideo, listOf(hiddenVaultVideo), isHiddenVault = true)
    VideoPlaybackEngine.seekTo(41_000L)
    VideoPlaybackEngine.pauseIfPlaying()
    VideoPlaybackEngine.flushPlaybackPosition(app)
    runBlocking { VideoPlaybackEngine.flushAndAwaitForTesting(app) }

    // Same-session reopen keeps in-memory resume for hidden vault video
    VideoPlaybackEngine.openAndPlay(app, video1)
    VideoPlaybackEngine.openAndPlay(app, hiddenVaultVideo, listOf(hiddenVaultVideo), isHiddenVault = true)
    assertEquals(41_000L, VideoPlaybackEngine.player!!.currentPosition)

    // Also try saving video2 while it is marked hidden in VIDEO_IDENTITY_RECORDS_JSON
    VideoPlaybackEngine.openAndPlay(app, video2)
    VideoPlaybackEngine.seekTo(22_000L)
    VideoPlaybackEngine.stopAndReleaseSession(app)
    runBlocking { VideoPlaybackEngine.flushAndAwaitForTesting(app) }

    // DataStore must NEVER contain hiddenVaultVideo or hidden video2
    val rawPrefs = runBlocking { ds1.data.first() }
    val rawJson = rawPrefs[UserPrefKeys.VIDEO_PLAYBACK_POSITIONS_JSON].orEmpty()
    assertFalse(rawJson.contains(hiddenVaultVideo.id))
    assertFalse(rawJson.contains(video2.id))
    val snapshot = runBlocking { repo1.getVideoPlaybackPositionsSnapshot() }
    assertFalse(snapshot.containsKey(hiddenVaultVideo.id))
    assertFalse(snapshot.containsKey(video2.id))

    // Simulate process death: hiddenVaultVideo starts from 0L
    UserPreferencesRepository.setInstanceForTesting(null)
    closeDataStore(job1)
    VideoPlaybackEngine.simulateProcessDeathResetForTesting()

    val (ds2, _) = createDataStore(storeFile)
    installRepo(ds2)
    VideoPlaybackEngine.openAndPlay(app, hiddenVaultVideo, listOf(hiddenVaultVideo), isHiddenVault = true)
    assertEquals(0L, VideoPlaybackEngine.player!!.currentPosition)
  }

  @Test
  fun `repository bounds saved video positions to 250 entries by recency and excludes them from backup`() {
    val storeFile = File(tempFolder.root, "lru_and_backup.preferences_pb")
    val (ds, _) = createDataStore(storeFile)
    val repo = installRepo(ds)

    val entries = linkedMapOf<String, VideoPlaybackPositionEntry>()
    for (i in 0 until 260) {
      entries["external:${1000 + i}"] = VideoPlaybackPositionEntry(
        positionMs = 10_000L + i,
        durationMs = 120_000L,
        updatedAtMs = 1_000L + i,
      )
    }

    runBlocking {
      repo.saveVideoPlaybackPositionsSnapshot(entries)
    }

    val stored = runBlocking { repo.getVideoPlaybackPositionsSnapshot() }
    assertEquals(UserPreferencesRepository.MAX_VIDEO_PLAYBACK_POSITIONS, stored.size)
    // Oldest 10 (updatedAtMs 1000..1009) evicted; newest 250 retained
    for (i in 0 until 10) {
      assertFalse(stored.containsKey("external:${1000 + i}"))
    }
    for (i in 10 until 260) {
      assertTrue(stored.containsKey("external:${1000 + i}"))
    }

    val backupJson = runBlocking { repo.exportFullAppBackupJson() }
    val root = JSONObject(backupJson)
    assertFalse(root.has("videoPlaybackPositions"))
    assertFalse(root.has("video_playback_positions_v1"))
    assertFalse(backupJson.contains("external:1259"))
  }

  @Test
  fun `debounced seek persists without immediate pause and cancelling remember prevents stale write`() {
    val storeFile = File(tempFolder.root, "debounce_cancel.preferences_pb")
    val (ds, _) = createDataStore(storeFile)
    val repo = installRepo(ds)
    runBlocking { VideoPlaybackEngine.hydrateAndAwaitForTesting(app) }

    VideoPlaybackEngine.openAndPlay(app, video1)
    VideoPlaybackEngine.seekTo(12_000L)
    VideoPlaybackEngine.seekTo(28_400L)
    runBlocking {
      kotlinx.coroutines.delay(550L)
    }
    assertEquals(28_400L, runBlocking { repo.getVideoPlaybackPositionsSnapshot()[video1.id]?.positionMs })

    // Rapid seek followed immediately by disabling rememberPlaybackPosition must not write stale 50_000L
    VideoPlaybackEngine.seekTo(50_000L)
    VideoPlaybackEngine.setRememberPositions(false, app)
    runBlocking {
      repo.savePlaybackBehavior(PlaybackBehaviorSettings(rememberPlaybackPosition = false))
      VideoPlaybackEngine.flushAndAwaitForTesting(app)
      kotlinx.coroutines.delay(500L)
    }

    assertTrue(runBlocking { repo.getVideoPlaybackPositionsSnapshot().isEmpty() })
    assertNull(runBlocking { ds.data.first()[UserPrefKeys.VIDEO_PLAYBACK_POSITIONS_JSON] })
  }
}
