package com.example

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.pm.ActivityInfo
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration as WorkConfiguration
import androidx.work.WorkManager
import com.example.data.model.AppLanguage
import com.example.data.model.AudioTrack
import com.example.data.model.QueueSource
import com.example.data.preferences.LegacyFlutterPrefsMigrator
import com.example.data.preferences.UserPreferencesRepository
import com.example.playback.MediaEngineHolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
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
class OrientationLockRobolectricTest {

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
      val msg = "OrientationLockRobolectricTest: DataStore storeJob failed to complete within 3000ms (isActive=${job.isActive}, isCancelled=${job.isCancelled})"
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
  fun `manifest locks MainActivity initial orientation to portrait`() {
    val activityInfo = app.packageManager.getActivityInfo(
      ComponentName(app, MainActivity::class.java),
      0,
    )
    assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, activityInfo.screenOrientation)
  }

  @Test
  fun `group 3 screens enforce portrait orientation on startup and navigation`() {
    val storeFile = File(tempFolder.root, "orientation_lock.preferences_pb")
    val job = SupervisorJob()
    storeJob = job
    val repo = UserPreferencesRepository.createForTesting(
      appContext = app,
      dataStore = PreferenceDataStoreFactory.create(
        scope = CoroutineScope(job + Dispatchers.IO),
      ) { storeFile },
    )
    runBlocking {
      repo.setWelcomeCompleted("Test", AppLanguage.EN, 0xFFFF9D2EL)
    }
    UserPreferencesRepository.setInstanceForTesting(repo)

    composeRule.mainClock.autoAdvance = false
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val activity = controller.get()

    assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, activity.requestedOrientation)

    composeRule.mainClock.advanceTimeBy(1900L, ignoreFrameDuration = true)
    composeRule.mainClock.advanceTimeByFrame()
    Shadows.shadowOf(app.mainLooper).idle()
    awaitTag("settings_button")

    assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, activity.requestedOrientation)

    composeRule.onNodeWithTag("settings_button").performClick()
    Shadows.shadowOf(app.mainLooper).idle()
    composeRule.mainClock.advanceTimeByFrame()
    assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, activity.requestedOrientation)

    controller.pause().stop().destroy()
  }

  @Test
  fun `music player morph unlocks orientation and restores portrait on collapse`() {
    MediaEngineHolder.resetForTesting()
    val storeFile = File(tempFolder.root, "music_player_orientation.preferences_pb")
    val job = SupervisorJob()
    storeJob = job
    val repo = UserPreferencesRepository.createForTesting(
      appContext = app,
      dataStore = PreferenceDataStoreFactory.create(
        scope = CoroutineScope(job + Dispatchers.IO),
      ) { storeFile },
    )
    runBlocking {
      repo.setWelcomeCompleted("Test", AppLanguage.EN, 0xFFFF9D2EL)
    }
    UserPreferencesRepository.setInstanceForTesting(repo)

    composeRule.mainClock.autoAdvance = false
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
    val activity = controller.get()

    composeRule.mainClock.advanceTimeBy(1900L, ignoreFrameDuration = true)
    composeRule.mainClock.advanceTimeByFrame()
    Shadows.shadowOf(app.mainLooper).idle()
    awaitTag("settings_button")

    val track = AudioTrack(
      id = "rotatable-track-1",
      uri = "content://media/external/audio/media/501",
      title = "Rotatable Player",
      artist = "Sonva",
      album = "Test",
      durationMs = 150_000L,
    )
    MediaEngineHolder.loadQueue(listOf(track), QueueSource.ALL_SONGS, 0, autoPlay = false)
    Shadows.shadowOf(app.mainLooper).idle()
    composeRule.mainClock.advanceTimeByFrame()
    awaitTag("mini_player_bar")

    assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, activity.requestedOrientation)

    composeRule.onNodeWithTag("mini_player_bar").performClick()
    composeRule.mainClock.advanceTimeBy(600L, ignoreFrameDuration = true)
    composeRule.mainClock.advanceTimeByFrame()
    Shadows.shadowOf(app.mainLooper).idle()
    awaitTag("player_portrait_layout")

    assertEquals(ActivityInfo.SCREEN_ORIENTATION_USER, activity.requestedOrientation)

    composeRule.onNodeWithTag("player_close_button").performClick()
    composeRule.mainClock.advanceTimeBy(600L, ignoreFrameDuration = true)
    composeRule.mainClock.advanceTimeByFrame()
    Shadows.shadowOf(app.mainLooper).idle()

    assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, activity.requestedOrientation)

    controller.pause().stop().destroy()
    MediaEngineHolder.resetForTesting()
  }
}
