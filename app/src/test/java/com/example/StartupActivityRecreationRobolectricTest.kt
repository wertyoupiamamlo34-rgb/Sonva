package com.example

import android.app.Application
import android.content.Context
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration as WorkConfiguration
import androidx.work.WorkManager
import com.example.data.model.AudioTrack
import com.example.data.model.QueueSource
import com.example.data.preferences.LegacyFlutterPrefsMigrator
import com.example.data.preferences.UserPreferencesRepository
import com.example.playback.MediaEngineHolder
import com.example.playback.PlaybackService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
class StartupActivityRecreationRobolectricTest {

  @get:Rule
  val tempFolder = TemporaryFolder()

  @get:Rule
  val composeRule = createEmptyComposeRule()

  private lateinit var app: Application
  private var storeJob: Job? = null

  @Before
  fun setUp() {
    app = ApplicationProvider.getApplicationContext()
    if (!WorkManager.isInitialized()) {
      WorkManager.initialize(app, WorkConfiguration.Builder().build())
    }
    UserPreferencesRepository.setInstanceForTesting(null)
    app.getSharedPreferences("media_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    app.getSharedPreferences(LegacyFlutterPrefsMigrator.LEGACY_PREFS_NAME, Context.MODE_PRIVATE)
      .edit()
      .clear()
      .commit()
    Shadows.shadowOf(app).grantPermissions(
      android.Manifest.permission.READ_MEDIA_AUDIO,
      android.Manifest.permission.READ_MEDIA_VIDEO,
      android.Manifest.permission.POST_NOTIFICATIONS,
      android.Manifest.permission.READ_EXTERNAL_STORAGE,
    )
  }

  @After
  fun tearDown() {
    UserPreferencesRepository.setInstanceForTesting(null)
    MediaEngineHolder.resetForTesting()
    Shadows.shadowOf(app.mainLooper).idle()
    val job = storeJob
    storeJob = null
    if (job != null) {
      closeStoreJob(job)
    }
  }

  private fun closeStoreJob(job: Job) {
    job.cancel()
    val drainDeadline = System.currentTimeMillis() + 500L
    while (!job.isCompleted && System.currentTimeMillis() < drainDeadline) {
      Shadows.shadowOf(app.mainLooper).idle()
      Thread.sleep(5L)
    }
    val completed = runBlocking {
      kotlinx.coroutines.withTimeoutOrNull(3_000L) {
        job.cancelAndJoin()
        true
      }
    }
    if (completed != true) {
      val msg = "StartupActivityRecreationRobolectricTest: DataStore storeJob failed to complete within 3000ms (isActive=${job.isActive}, isCancelled=${job.isCancelled})"
      System.err.println(msg)
      throw AssertionError(msg)
    }
  }

  private fun awaitTag(tag: String) {
    val deadline = System.currentTimeMillis() + 5_000L
    while (
      composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isEmpty() &&
        System.currentTimeMillis() < deadline
    ) {
      Shadows.shadowOf(app.mainLooper).idle()
      composeRule.mainClock.advanceTimeByFrame()
      Thread.sleep(10L)
    }
  }

  @Test
  fun `8_recreating_Activity_and_relaunching_MainActivity_in_same_process_does_not_re_show_Splash`() {
    val storeFile = File(tempFolder.root, "activity_recreate.preferences_pb")
    val job = SupervisorJob()
    storeJob = job
    val repo = UserPreferencesRepository.createForTesting(
      appContext = app,
      dataStore = PreferenceDataStoreFactory.create(
        scope = CoroutineScope(job + Dispatchers.IO),
      ) { storeFile },
    )
    UserPreferencesRepository.setInstanceForTesting(repo)

    composeRule.mainClock.autoAdvance = false
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()

    // First launch enters Splash and transitions to Welcome after splash delay
    awaitTag("splash_root")
    assertFalse(composeRule.onAllNodesWithTag("splash_root").fetchSemanticsNodes().isEmpty())

    composeRule.mainClock.advanceTimeBy(1900L, ignoreFrameDuration = true)
    composeRule.mainClock.advanceTimeByFrame()
    Shadows.shadowOf(app.mainLooper).idle()
    awaitTag("welcome_circle_logo")
    assertFalse(composeRule.onAllNodesWithTag("welcome_circle_logo").fetchSemanticsNodes().isEmpty())

    // 1) Configuration-change / Activity.recreate() inside the same process
    controller.recreate()
    Shadows.shadowOf(app.mainLooper).idle()
    composeRule.mainClock.advanceTimeByFrame()
    composeRule.mainClock.advanceTimeByFrame()

    assertTrue(composeRule.onAllNodesWithTag("splash_root").fetchSemanticsNodes().isEmpty())
    assertFalse(composeRule.onAllNodesWithTag("welcome_circle_logo").fetchSemanticsNodes().isEmpty())

    // 2) Destroy and relaunch a brand-new MainActivity in the same process
    controller.pause().stop().destroy()
    val secondController = Robolectric.buildActivity(MainActivity::class.java).setup()
    awaitTag("welcome_circle_logo")

    assertTrue(composeRule.onAllNodesWithTag("splash_root").fetchSemanticsNodes().isEmpty())
    assertFalse(composeRule.onAllNodesWithTag("welcome_circle_logo").fetchSemanticsNodes().isEmpty())
    secondController.pause().stop().destroy()
    MediaEngineHolder.resetForTesting()
  }

  @Test
  fun `cold_launch_does_not_start_foreground_PlaybackService_until_playback_begins`() {
    MediaEngineHolder.resetForTesting()
    val storeFile = File(tempFolder.root, "cold_launch_fgs.preferences_pb")
    val job = SupervisorJob()
    storeJob = job
    val repo = UserPreferencesRepository.createForTesting(
      appContext = app,
      dataStore = PreferenceDataStoreFactory.create(
        scope = CoroutineScope(job + Dispatchers.IO),
      ) { storeFile },
    )
    UserPreferencesRepository.setInstanceForTesting(repo)
    Shadows.shadowOf(app).clearStartedServices()

    composeRule.mainClock.autoAdvance = false
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    awaitTag("splash_root")
    Shadows.shadowOf(app.mainLooper).idle()

    // Cold launch must NOT call startForegroundService(PlaybackService) before user plays audio
    assertNull(Shadows.shadowOf(app).nextStartedService)

    val track = AudioTrack(
      id = "cold-boot-track-1",
      uri = "content://media/external/audio/media/900",
      title = "Launch Safe Track",
      artist = "Sonva",
      album = "Boot",
      durationMs = 120_000L,
    )
    MediaEngineHolder.loadQueue(listOf(track), QueueSource.ALL_SONGS, 0, autoPlay = true)
    Shadows.shadowOf(app.mainLooper).idle()

    val startedService = Shadows.shadowOf(app).nextStartedService
    assertNotNull(startedService)
    assertEquals(PlaybackService::class.java.name, startedService!!.component?.className)

    controller.pause().stop().destroy()
    MediaEngineHolder.resetForTesting()
  }
}
