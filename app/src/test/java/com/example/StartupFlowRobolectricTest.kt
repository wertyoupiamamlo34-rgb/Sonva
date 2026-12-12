package com.example

import android.app.Application
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration as WorkConfiguration
import androidx.work.WorkManager
import com.example.data.model.AppLanguage
import com.example.data.model.AudioTrack
import com.example.data.model.QueueEntry
import com.example.data.model.QueueSource
import com.example.data.preferences.LegacyFlutterPrefsMigrator
import com.example.data.preferences.MediaPreferences
import com.example.data.preferences.StartupDestination
import com.example.data.preferences.UserPrefKeys
import com.example.data.preferences.UserPreferencesRepository
import com.example.ui.SonvaApp
import com.example.ui.viewmodel.SonvaLibraryViewModel
import com.example.ui.viewmodel.SonvaPlayerViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StartupFlowRobolectricTest {

  @get:Rule
  val tempFolder = TemporaryFolder()

  @get:Rule
  val composeRule = createComposeRule()

  private lateinit var app: Application
  private val activeStoreJobs = mutableListOf<Job>()

  @Before
  fun setUp() {
    app = ApplicationProvider.getApplicationContext()
    if (!WorkManager.isInitialized()) {
      WorkManager.initialize(app, WorkConfiguration.Builder().build())
    }
    UserPreferencesRepository.setInstanceForTesting(null)
    clearMediaPrefs()
    clearLegacyFlutterPrefs()
  }

  @After
  fun tearDown() {
    UserPreferencesRepository.setInstanceForTesting(null)
    Shadows.shadowOf(app.mainLooper).idle()
    val jobs = activeStoreJobs.toList()
    activeStoreJobs.clear()
    jobs.forEach { job ->
      closeStoreJob(job)
    }
    clearMediaPrefs()
    clearLegacyFlutterPrefs()
  }

  private fun clearMediaPrefs() {
    app.getSharedPreferences("media_prefs", Context.MODE_PRIVATE).edit().clear().commit()
  }

  private fun clearLegacyFlutterPrefs() {
    app.getSharedPreferences(LegacyFlutterPrefsMigrator.LEGACY_PREFS_NAME, Context.MODE_PRIVATE)
      .edit()
      .clear()
      .commit()
  }

  private fun grantMediaPermissions() {
    Shadows.shadowOf(app).grantPermissions(
      android.Manifest.permission.READ_MEDIA_AUDIO,
      android.Manifest.permission.READ_MEDIA_VIDEO,
      android.Manifest.permission.POST_NOTIFICATIONS,
      android.Manifest.permission.READ_EXTERNAL_STORAGE,
    )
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
      kotlinx.coroutines.withTimeoutOrNull(3_000L) {
        job.cancelAndJoin()
        true
      }
    }
    if (completed != true) {
      val msg = "StartupFlowRobolectricTest: DataStore storeJob failed to complete within 3000ms (isActive=${job.isActive}, isCancelled=${job.isCancelled})"
      System.err.println(msg)
      throw AssertionError(msg)
    }
  }

  private fun installRepo(
    dataStore: DataStore<Preferences>,
    autoMigrate: Boolean = false,
  ): UserPreferencesRepository {
    val repo = UserPreferencesRepository.createForTesting(
      appContext = app,
      dataStore = dataStore,
      autoMigrate = autoMigrate,
    )
    UserPreferencesRepository.setInstanceForTesting(repo)
    return repo
  }

  private fun pumpUntilStartupResolved(libraryVm: SonvaLibraryViewModel) {
    val deadline = System.currentTimeMillis() + 5_000L
    while (libraryVm.startupDecision.value == null && System.currentTimeMillis() < deadline) {
      Shadows.shadowOf(app.mainLooper).idle()
      composeRule.mainClock.advanceTimeByFrame()
      Thread.sleep(10L)
    }
    Shadows.shadowOf(app.mainLooper).idle()
    composeRule.mainClock.advanceTimeByFrame()
    composeRule.mainClock.advanceTimeByFrame()
  }

  private class ControlledDataStore(
    private val delegate: DataStore<Preferences>,
    private val readGate: CompletableDeferred<Unit>? = null,
    private val failRead: Boolean = false,
    private val failWrite: Boolean = false,
  ) : DataStore<Preferences> {
    override val data: Flow<Preferences> = flow {
      readGate?.await()
      if (failRead) throw IOException("Simulated DataStore read failure")
      emitAll(delegate.data)
    }

    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
      readGate?.await()
      if (failWrite) throw IOException("Simulated DataStore write failure")
      return delegate.updateData(transform)
    }
  }

  @Test
  fun `1_fresh_install_starts_at_Splash_and_persists_app_launched_before`() {
    grantMediaPermissions()
    val storeFile = File(tempFolder.root, "fresh_install.preferences_pb")
    val (ds, _) = createDataStore(storeFile)
    val repo = installRepo(ds)
    val libraryVm = SonvaLibraryViewModel(app)
    val playerVm = SonvaPlayerViewModel(app)

    composeRule.mainClock.autoAdvance = false
    composeRule.setContent {
      SonvaApp(libraryVm = libraryVm, playerVm = playerVm)
    }

    pumpUntilStartupResolved(libraryVm)

    assertEquals(StartupDestination.SPLASH, libraryVm.startupDecision.value?.destination)
    composeRule.onNodeWithTag("splash_root").assertIsDisplayed()
    assertTrue(runBlocking { repo.appLaunchedBeforeFlow.first() })
    assertFalse(runBlocking { repo.welcomeShownFlow.first() })
  }

  @Test
  fun `2_relaunch_after_Splash_without_completing_Welcome_starts_directly_at_Welcome`() {
    grantMediaPermissions()
    val storeFile = File(tempFolder.root, "after_splash_no_welcome.preferences_pb")

    // First run (new install)
    val (firstDs, firstJob) = createDataStore(storeFile)
    runBlocking {
      val firstRepo = installRepo(firstDs)
      val firstDecision = firstRepo.resolveAndMarkStartupState()
      assertEquals(StartupDestination.SPLASH, firstDecision.destination)
      assertTrue(firstRepo.appLaunchedBeforeFlow.first())
      assertFalse(firstRepo.welcomeShownFlow.first())
    }
    closeDataStore(firstJob)

    // Second run (new process / fresh repo + ViewModel reading same DataStore)
    UserPreferencesRepository.setInstanceForTesting(null)
    val (secondDs, _) = createDataStore(storeFile)
    installRepo(secondDs)
    val libraryVm = SonvaLibraryViewModel(app)
    val playerVm = SonvaPlayerViewModel(app)

    composeRule.mainClock.autoAdvance = false
    composeRule.setContent {
      SonvaApp(libraryVm = libraryVm, playerVm = playerVm)
    }

    pumpUntilStartupResolved(libraryVm)

    assertEquals(StartupDestination.WELCOME, libraryVm.startupDecision.value?.destination)
    composeRule.onNodeWithTag("welcome_circle_logo").assertIsDisplayed()
    assertTrue(composeRule.onAllNodesWithTag("splash_root").fetchSemanticsNodes().isEmpty())
  }

  @Test
  fun `3_relaunch_after_completing_Welcome_starts_directly_at_Home`() {
    grantMediaPermissions()
    val storeFile = File(tempFolder.root, "after_welcome.preferences_pb")

    val (firstDs, firstJob) = createDataStore(storeFile)
    runBlocking {
      val firstRepo = installRepo(firstDs)
      firstRepo.resolveAndMarkStartupState()
      firstRepo.setWelcomeCompleted("Tariq", AppLanguage.EN, 0xFFFF9D2EL)
    }
    closeDataStore(firstJob)

    UserPreferencesRepository.setInstanceForTesting(null)
    val (secondDs, _) = createDataStore(storeFile)
    installRepo(secondDs)
    val libraryVm = SonvaLibraryViewModel(app)
    val playerVm = SonvaPlayerViewModel(app)

    composeRule.mainClock.autoAdvance = false
    composeRule.setContent {
      SonvaApp(libraryVm = libraryVm, playerVm = playerVm)
    }

    pumpUntilStartupResolved(libraryVm)

    assertEquals(StartupDestination.HOME, libraryVm.startupDecision.value?.destination)
    composeRule.onNodeWithTag("tab_all_tracks").assertIsDisplayed()
    assertTrue(composeRule.onAllNodesWithTag("splash_root").fetchSemanticsNodes().isEmpty())
    assertTrue(composeRule.onAllNodesWithTag("welcome_circle_logo").fetchSemanticsNodes().isEmpty())
  }

  @Test
  fun `4_user_who_never_played_song_or_video_skips_Splash_on_relaunch`() {
    grantMediaPermissions()
    val storeFile = File(tempFolder.root, "no_media_played.preferences_pb")

    val (firstDs, firstJob) = createDataStore(storeFile)
    runBlocking {
      val firstRepo = installRepo(firstDs)
      firstRepo.resolveAndMarkStartupState()
      firstRepo.setWelcomeCompleted("Noor", AppLanguage.AR, 0xFFFF9D2EL)
    }
    closeDataStore(firstJob)
    assertTrue(MediaPreferences.loadQueueEntries(app).isEmpty())

    UserPreferencesRepository.setInstanceForTesting(null)
    val (secondDs, _) = createDataStore(storeFile)
    installRepo(secondDs)
    val libraryVm = SonvaLibraryViewModel(app)
    val playerVm = SonvaPlayerViewModel(app)

    composeRule.mainClock.autoAdvance = false
    composeRule.setContent {
      SonvaApp(libraryVm = libraryVm, playerVm = playerVm)
    }

    pumpUntilStartupResolved(libraryVm)

    assertEquals(StartupDestination.HOME, libraryVm.startupDecision.value?.destination)
    composeRule.onNodeWithTag("tab_all_tracks").assertIsDisplayed()
    assertTrue(composeRule.onAllNodesWithTag("splash_root").fetchSemanticsNodes().isEmpty())
  }

  @Test
  fun `5_user_who_played_an_audio_song_skips_Splash_on_relaunch`() {
    grantMediaPermissions()
    val storeFile = File(tempFolder.root, "audio_played.preferences_pb")

    val (firstDs, firstJob) = createDataStore(storeFile)
    runBlocking {
      val firstRepo = installRepo(firstDs)
      firstRepo.resolveAndMarkStartupState()
      firstRepo.setWelcomeCompleted("Sami", AppLanguage.EN, 0xFFFF9D2EL)
      firstRepo.recordTrackPlayed("track-1")
    }
    closeDataStore(firstJob)
    MediaPreferences.saveQueueSession(
      context = app,
      entries = listOf(
        QueueEntry.fromTrack(
          AudioTrack(
            id = "track-1",
            uri = "content://media/external/audio/media/1",
            title = "Song One",
            artist = "Artist One",
            album = "Album One",
            durationMs = 120_000L,
          )
        )
      ),
      source = QueueSource.ALL_SONGS,
      index = 0,
      positionMs = 15_000L,
    )

    UserPreferencesRepository.setInstanceForTesting(null)
    val (secondDs, _) = createDataStore(storeFile)
    installRepo(secondDs)
    val libraryVm = SonvaLibraryViewModel(app)
    val playerVm = SonvaPlayerViewModel(app)

    composeRule.mainClock.autoAdvance = false
    composeRule.setContent {
      SonvaApp(libraryVm = libraryVm, playerVm = playerVm)
    }

    pumpUntilStartupResolved(libraryVm)

    assertEquals(StartupDestination.HOME, libraryVm.startupDecision.value?.destination)
    composeRule.onNodeWithTag("tab_all_tracks").assertIsDisplayed()
    assertTrue(composeRule.onAllNodesWithTag("splash_root").fetchSemanticsNodes().isEmpty())
  }

  @Test
  fun `6_user_who_watched_video_only_skips_Splash_on_relaunch`() {
    grantMediaPermissions()
    val storeFile = File(tempFolder.root, "video_only.preferences_pb")

    val (firstDs, firstJob) = createDataStore(storeFile)
    runBlocking {
      val firstRepo = installRepo(firstDs)
      firstRepo.resolveAndMarkStartupState()
      firstRepo.setWelcomeCompleted("Lina", AppLanguage.EN, 0xFFFF9D2EL)
    }
    closeDataStore(firstJob)
    assertTrue(MediaPreferences.loadQueueEntries(app).isEmpty())

    UserPreferencesRepository.setInstanceForTesting(null)
    val (secondDs, _) = createDataStore(storeFile)
    installRepo(secondDs)
    val libraryVm = SonvaLibraryViewModel(app)
    val playerVm = SonvaPlayerViewModel(app)

    composeRule.mainClock.autoAdvance = false
    composeRule.setContent {
      SonvaApp(libraryVm = libraryVm, playerVm = playerVm)
    }

    pumpUntilStartupResolved(libraryVm)

    assertEquals(StartupDestination.HOME, libraryVm.startupDecision.value?.destination)
    composeRule.onNodeWithTag("tab_videos").assertIsDisplayed()
    assertTrue(composeRule.onAllNodesWithTag("splash_root").fetchSemanticsNodes().isEmpty())
  }

  @Test
  fun `7_clearing_app_data_resets_flags_and_shows_Splash_again`() {
    grantMediaPermissions()
    val storeFile = File(tempFolder.root, "cleared_data.preferences_pb")

    val (firstDs, firstJob) = createDataStore(storeFile)
    runBlocking {
      val repoBeforeClear = installRepo(firstDs)
      repoBeforeClear.resolveAndMarkStartupState()
      repoBeforeClear.setWelcomeCompleted("Tariq", AppLanguage.EN, 0xFFFF9D2EL)
      assertTrue(repoBeforeClear.appLaunchedBeforeFlow.first())
    }
    closeDataStore(firstJob)

    // Simulate OS "Clear App Data": delete DataStore file & recreate empty repository on same path
    assertTrue(storeFile.delete())
    clearMediaPrefs()
    clearLegacyFlutterPrefs()
    UserPreferencesRepository.setInstanceForTesting(null)
    val (secondDs, _) = createDataStore(storeFile)
    val repoAfterClear = installRepo(secondDs)
    val libraryVm = SonvaLibraryViewModel(app)
    val playerVm = SonvaPlayerViewModel(app)

    composeRule.mainClock.autoAdvance = false
    composeRule.setContent {
      SonvaApp(libraryVm = libraryVm, playerVm = playerVm)
    }

    pumpUntilStartupResolved(libraryVm)

    assertEquals(StartupDestination.SPLASH, libraryVm.startupDecision.value?.destination)
    composeRule.onNodeWithTag("splash_root").assertIsDisplayed()
    assertTrue(runBlocking { repoAfterClear.appLaunchedBeforeFlow.first() })
    assertFalse(runBlocking { repoAfterClear.welcomeShownFlow.first() })
  }

  @Test
  fun `9_slow_DataStore_read_shows_zero_Splash_or_Welcome_flicker_before_resolving`() {
    grantMediaPermissions()
    val storeFile = File(tempFolder.root, "slow_datastore.preferences_pb")
    val (delegate, _) = createDataStore(storeFile)
    runBlocking {
      delegate.edit { prefs ->
        prefs[UserPrefKeys.APP_LAUNCHED_BEFORE] = true
        prefs[UserPrefKeys.WELCOME_SHOWN] = true
      }
    }

    val gate = CompletableDeferred<Unit>()
    val slowStore = ControlledDataStore(delegate = delegate, readGate = gate)
    installRepo(slowStore)
    val libraryVm = SonvaLibraryViewModel(app)
    val playerVm = SonvaPlayerViewModel(app)

    composeRule.mainClock.autoAdvance = false
    composeRule.setContent {
      SonvaApp(libraryVm = libraryVm, playerVm = playerVm)
    }

    // Pump several frames while DataStore is still blocked: neither Splash, Welcome, nor Home appears prematurely
    repeat(10) {
      composeRule.mainClock.advanceTimeByFrame()
      assertEquals(null, libraryVm.startupDecision.value)
      assertTrue(composeRule.onAllNodesWithTag("splash_root").fetchSemanticsNodes().isEmpty())
      assertTrue(composeRule.onAllNodesWithTag("welcome_circle_logo").fetchSemanticsNodes().isEmpty())
      assertTrue(composeRule.onAllNodesWithTag("tab_all_tracks").fetchSemanticsNodes().isEmpty())
    }

    // Unblock DataStore and verify direct navigation to HomeRoute without Splash or Welcome
    gate.complete(Unit)
    pumpUntilStartupResolved(libraryVm)

    assertEquals(StartupDestination.HOME, libraryVm.startupDecision.value?.destination)
    composeRule.onNodeWithTag("tab_all_tracks").assertIsDisplayed()
    assertTrue(composeRule.onAllNodesWithTag("splash_root").fetchSemanticsNodes().isEmpty())
    assertTrue(composeRule.onAllNodesWithTag("welcome_circle_logo").fetchSemanticsNodes().isEmpty())
  }

  @Test
  fun `10_startAtHomeForTests_preserves_immediate_Home_start_behavior`() {
    grantMediaPermissions()
    val storeFile = File(tempFolder.root, "test_flag_home.preferences_pb")
    val (ds, _) = createDataStore(storeFile)
    installRepo(ds)
    val libraryVm = SonvaLibraryViewModel(app)
    val playerVm = SonvaPlayerViewModel(app)

    composeRule.mainClock.autoAdvance = false
    composeRule.setContent {
      SonvaApp(libraryVm = libraryVm, playerVm = playerVm, startAtHomeForTests = true)
    }

    composeRule.mainClock.advanceTimeByFrame()
    composeRule.onNodeWithTag("tab_all_tracks").assertIsDisplayed()
    assertTrue(composeRule.onAllNodesWithTag("splash_root").fetchSemanticsNodes().isEmpty())
  }

  @Test
  fun `existing_user_with_welcome_shown_true_before_new_key_skips_Splash_and_persists_flag`() = runBlocking(Dispatchers.IO) {
    val storeFile = File(tempFolder.root, "existing_user_upgrade.preferences_pb")
    val (ds, _) = createDataStore(storeFile)
    ds.edit { prefs ->
      prefs[UserPrefKeys.WELCOME_SHOWN] = true
    }

    val repo = installRepo(ds)
    val decision = repo.resolveAndMarkStartupState()

    assertEquals(StartupDestination.HOME, decision.destination)
    assertTrue(decision.welcomeShown)
    assertTrue(repo.appLaunchedBeforeFlow.first())
  }

  @Test
  fun `legacy_flutter_user_with_flutter_welcome_shown_true_skips_Splash`() = runBlocking(Dispatchers.IO) {
    app.getSharedPreferences(LegacyFlutterPrefsMigrator.LEGACY_PREFS_NAME, Context.MODE_PRIVATE)
      .edit()
      .putBoolean("flutter.welcome_shown_v1", true)
      .commit()

    val storeFile = File(tempFolder.root, "legacy_flutter_upgrade.preferences_pb")
    val (ds, _) = createDataStore(storeFile)
    val repo = installRepo(ds)
    val decision = repo.resolveAndMarkStartupState()

    assertEquals(StartupDestination.HOME, decision.destination)
    assertTrue(decision.welcomeShown)
    assertTrue(repo.appLaunchedBeforeFlow.first())
  }

  @Test
  fun `datastore_write_and_read_failures_are_handled_safely_without_crashing`() = runBlocking(Dispatchers.IO) {
    val backingFile = File(tempFolder.root, "failing_write.preferences_pb")
    val (backingStore, _) = createDataStore(backingFile)
    backingStore.edit { prefs ->
      prefs[UserPrefKeys.APP_LAUNCHED_BEFORE] = true
      prefs[UserPrefKeys.WELCOME_SHOWN] = false
    }
    val writeFailRepo = installRepo(
      ControlledDataStore(delegate = backingStore, failWrite = true)
    )
    val writeFailDecision = writeFailRepo.resolveAndMarkStartupState()
    assertEquals(StartupDestination.WELCOME, writeFailDecision.destination)

    val bothFailRepo = installRepo(
      ControlledDataStore(delegate = backingStore, failRead = true, failWrite = true)
    )
    val bothFailDecision = bothFailRepo.resolveAndMarkStartupState()
    assertEquals(StartupDestination.SPLASH, bothFailDecision.destination)
  }
}
