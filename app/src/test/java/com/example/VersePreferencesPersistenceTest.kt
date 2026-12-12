package com.example

import android.app.Application
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.core.app.ApplicationProvider
import com.example.data.lyrics.LyricsSourceType
import com.example.data.model.AppLanguage
import com.example.data.model.AudioTrack
import com.example.data.model.LyricLine
import com.example.data.model.PlaybackSnapshot
import com.example.data.model.VerseTrackPreferences
import com.example.data.preferences.UserPrefKeys
import com.example.data.preferences.UserPreferencesRepository
import com.example.ui.i18n.stringsFor
import com.example.ui.screens.LyricsScreen
import com.example.ui.theme.SonvaTheme
import com.example.ui.viewmodel.LyricsUiState
import com.example.ui.viewmodel.SonvaPlayerViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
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
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VersePreferencesPersistenceTest {

  @get:Rule
  val tempFolder = TemporaryFolder()

  @get:Rule
  val composeRule = createComposeRule()

  private lateinit var app: Application
  private val activeStoreJobs = mutableListOf<Job>()
  private val activeVmStores = mutableListOf<ViewModelStore>()

  private val trackAlpha = AudioTrack(
    id = "track_verse_1",
    uri = "content://media/external/audio/media/101",
    title = "Starlight Echo",
    artist = "Sonva Quartet",
    album = "Nocturne",
    durationMs = 210_000L,
  )

  private val trackBeta = AudioTrack(
    id = "track_verse_2",
    uri = "content://media/external/audio/media/102",
    title = "Velvet Pulse",
    artist = "Nadia Ray",
    album = "Horizon",
    durationMs = 195_000L,
  )

  private val trackGamma = AudioTrack(
    id = "track_verse_3",
    uri = "content://media/external/audio/media/103",
    title = "Silent Harbor",
    artist = "Lumen",
    album = "Coastline",
    durationMs = 180_000L,
  )

  @Before
  fun setUp() {
    app = ApplicationProvider.getApplicationContext()
    UserPreferencesRepository.setInstanceForTesting(null)
  }

  @After
  fun tearDown() {
    activeVmStores.forEach { runCatching { it.clear() } }
    activeVmStores.clear()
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
    val deadline = System.currentTimeMillis() + 500L
    while (!job.isCompleted && System.currentTimeMillis() < deadline) {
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

  private fun createViewModel(): SonvaPlayerViewModel {
    val store = ViewModelStore()
    activeVmStores += store
    val factory = ViewModelProvider.AndroidViewModelFactory.getInstance(app)
    return ViewModelProvider(store, factory)[SonvaPlayerViewModel::class.java]
  }

  private suspend fun waitUntil(timeoutMs: Long = 3_000L, condition: suspend () -> Boolean) {
    val deadline = System.currentTimeMillis() + timeoutMs
    while (System.currentTimeMillis() < deadline) {
      Shadows.shadowOf(app.mainLooper).idle()
      if (condition()) return
      kotlinx.coroutines.delay(15L)
    }
    assertTrue("Condition was not satisfied within ${timeoutMs}ms", condition())
  }

  @Test
  fun `saves and restores per-track syncOffsetMs and fontScaleLevel across repository recreation`() = runBlocking {
    val prefsFile = File(tempFolder.newFolder("verse_repo"), "sonva_prefs.preferences_pb")
    val (store1, job1) = createDataStore(prefsFile)
    val repo1 = UserPreferencesRepository.createForTesting(app, store1, autoMigrate = false)

    // Unsaved tracks return defaults
    assertEquals(VerseTrackPreferences(), repo1.getVerseTrackPreferences(trackAlpha))
    assertEquals(VerseTrackPreferences(), repo1.getVerseTrackPreferences(trackGamma))

    // Saving syncOffsetMs preserves default fontScaleLevel; saving fontScaleLevel preserves syncOffsetMs
    repo1.updateVerseSyncOffset(trackAlpha, 1_500L)
    repo1.updateVerseFontScaleLevel(trackAlpha, 2)

    repo1.updateVerseSyncOffset(trackBeta, -1_000L)
    repo1.updateVerseFontScaleLevel(trackBeta, 0)

    // Verify independent values immediately and clamping at boundaries
    val alphaFirst = repo1.getVerseTrackPreferences(trackAlpha)
    assertEquals(1_500L, alphaFirst.syncOffsetMs)
    assertEquals(2, alphaFirst.fontScaleLevel)

    // Calling update with unchanged values avoids unnecessary writes
    repo1.updateVerseSyncOffset(trackAlpha, 1_500L)
    repo1.updateVerseFontScaleLevel(trackAlpha, 2)
    val alphaAfterNoOp = repo1.getVerseTrackPreferences(trackAlpha)
    assertEquals(alphaFirst.updatedAtMs, alphaAfterNoOp.updatedAtMs)

    // Simulate closing app / recreating repository on the same DataStore file
    closeDataStore(job1)

    val (store2, job2) = createDataStore(prefsFile)
    val repo2 = UserPreferencesRepository.createForTesting(app, store2, autoMigrate = false)

    val restoredAlpha = repo2.getVerseTrackPreferences(trackAlpha)
    val restoredBeta = repo2.getVerseTrackPreferences(trackBeta)
    val restoredGamma = repo2.getVerseTrackPreferences(trackGamma)

    assertEquals(1_500L, restoredAlpha.syncOffsetMs)
    assertEquals(2, restoredAlpha.fontScaleLevel)

    assertEquals(-1_000L, restoredBeta.syncOffsetMs)
    assertEquals(0, restoredBeta.fontScaleLevel)

    assertEquals(0L, restoredGamma.syncOffsetMs)
    assertEquals(1, restoredGamma.fontScaleLevel)

    // Resetting a track back to defaults cleanly removes its stored override without affecting other tracks
    repo2.updateVerseSyncOffset(trackAlpha, VerseTrackPreferences.DEFAULT_SYNC_OFFSET_MS)
    repo2.updateVerseFontScaleLevel(trackAlpha, VerseTrackPreferences.DEFAULT_FONT_SCALE_LEVEL)

    val mapAfterReset = repo2.verseTrackPreferencesFlow.first()
    assertFalse(mapAfterReset.containsKey(trackAlpha.id))
    assertEquals(VerseTrackPreferences(), repo2.getVerseTrackPreferences(trackAlpha))
    assertEquals(-1_000L, repo2.getVerseTrackPreferences(trackBeta).syncOffsetMs)
    assertEquals(0, repo2.getVerseTrackPreferences(trackBeta).fontScaleLevel)

    closeDataStore(job2)
  }

  @Test
  fun `track identity handles incomplete metadata safely without cross-track collisions`() = runBlocking {
    val prefsFile = File(tempFolder.newFolder("verse_identity"), "sonva_prefs.preferences_pb")
    val (store, job) = createDataStore(prefsFile)
    val repo = UserPreferencesRepository.createForTesting(app, store, autoMigrate = false)

    val idBlankWithUri = AudioTrack(
      id = "   ",
      uri = "content://media/external/audio/media/777",
      title = "",
      artist = "<unknown>",
      album = "",
    )
    val idBlankWithPath = AudioTrack(
      id = "",
      uri = "",
      title = "Untitled Path Track",
      artist = "",
      album = "",
      path = "/storage/emulated/0/Music/untagged.flac",
    )
    val completelyEmpty = AudioTrack(
      id = "",
      uri = "",
      title = "",
      artist = "<unknown>",
      album = "",
      displayName = "",
      path = null,
      durationMs = 0L,
    )

    assertEquals("track_verse_1", VerseTrackPreferences.resolveTrackKey(trackAlpha))
    assertEquals("__uri__:content://media/external/audio/media/777", VerseTrackPreferences.resolveTrackKey(idBlankWithUri))
    assertEquals("__path__:/storage/emulated/0/Music/untagged.flac", VerseTrackPreferences.resolveTrackKey(idBlankWithPath))
    assertNull(VerseTrackPreferences.resolveTrackKey(completelyEmpty))
    assertNull(VerseTrackPreferences.resolveTrackKey(null))

    repo.updateVerseSyncOffset(idBlankWithUri, 500L)
    repo.updateVerseFontScaleLevel(idBlankWithPath, 0)
    repo.updateVerseSyncOffset(completelyEmpty, 2_500L)
    repo.updateVerseFontScaleLevel(null, 2)

    assertEquals(500L, repo.getVerseTrackPreferences(idBlankWithUri).syncOffsetMs)
    assertEquals(1, repo.getVerseTrackPreferences(idBlankWithUri).fontScaleLevel)
    assertEquals(0L, repo.getVerseTrackPreferences(idBlankWithPath).syncOffsetMs)
    assertEquals(0, repo.getVerseTrackPreferences(idBlankWithPath).fontScaleLevel)
    assertEquals(VerseTrackPreferences(), repo.getVerseTrackPreferences(completelyEmpty))

    val rawPref = store.data.first()[UserPrefKeys.VERSE_TRACK_PREFERENCES_JSON].orEmpty()
    assertEquals(2, repo.verseTrackPreferencesFlow.first().size)
    assertFalse(rawPref.contains("2500"))

    closeDataStore(job)
  }

  @Test
  fun `SonvaPlayerViewModel persists across simulated process restart and rapid track switches`() = runBlocking {
    val prefsFile = File(tempFolder.newFolder("verse_vm"), "sonva_prefs.preferences_pb")
    val (store1, job1) = createDataStore(prefsFile)
    val repo1 = UserPreferencesRepository.createForTesting(app, store1, autoMigrate = false)
    UserPreferencesRepository.setInstanceForTesting(repo1)

    val vm1 = createViewModel()

    // Simulate rapid updates while quickly switching between tracks
    vm1.loadLyricsForTrack(trackAlpha, allowOnline = false)
    vm1.updateVerseSyncOffset(trackAlpha, 500L)
    vm1.updateVerseSyncOffset(trackAlpha, 1_000L)
    vm1.updateVerseFontScaleLevel(trackAlpha, 2)

    vm1.loadLyricsForTrack(trackBeta, allowOnline = false)
    vm1.updateVerseSyncOffset(trackBeta, -500L)
    vm1.updateVerseFontScaleLevel(trackBeta, 0)

    vm1.loadLyricsForTrack(trackGamma, allowOnline = false)
    assertEquals(VerseTrackPreferences(), vm1.versePreferencesForTrack(trackGamma))

    vm1.loadLyricsForTrack(trackAlpha, allowOnline = false)
    vm1.updateVerseSyncOffset(trackAlpha, 1_500L)

    // Synchronous optimistic values should match immediately without waiting
    assertEquals(1_500L, vm1.lyricsState.value.syncOffsetMs)
    assertEquals(2, vm1.lyricsState.value.fontScaleLevel)
    assertEquals(-500L, vm1.versePreferencesForTrack(trackBeta).syncOffsetMs)
    assertEquals(0, vm1.versePreferencesForTrack(trackBeta).fontScaleLevel)

    waitUntil {
      val a = repo1.getVerseTrackPreferences(trackAlpha)
      val b = repo1.getVerseTrackPreferences(trackBeta)
      a.syncOffsetMs == 1_500L && a.fontScaleLevel == 2 && b.syncOffsetMs == -500L && b.fontScaleLevel == 0
    }

    // Tear down first ViewModel + DataStore (process death simulation)
    activeVmStores.removeLast().clear()
    UserPreferencesRepository.setInstanceForTesting(null)
    closeDataStore(job1)

    // Restart with fresh DataStore + Repository + ViewModel
    val (store2, job2) = createDataStore(prefsFile)
    val repo2 = UserPreferencesRepository.createForTesting(app, store2, autoMigrate = false)
    UserPreferencesRepository.setInstanceForTesting(repo2)

    val vm2 = createViewModel()
    waitUntil {
      vm2.versePreferencesForTrack(trackAlpha).let { it.syncOffsetMs == 1_500L && it.fontScaleLevel == 2 } &&
        vm2.versePreferencesForTrack(trackBeta).let { it.syncOffsetMs == -500L && it.fontScaleLevel == 0 }
    }

    assertEquals(VerseTrackPreferences(), vm2.versePreferencesForTrack(trackGamma))

    vm2.loadLyricsForTrack(trackBeta, allowOnline = false)
    waitUntil {
      vm2.lyricsState.value.syncOffsetMs == -500L && vm2.lyricsState.value.fontScaleLevel == 0
    }

    activeVmStores.removeLast().clear()
    UserPreferencesRepository.setInstanceForTesting(null)
    closeDataStore(job2)
  }

  @Test
  @Config(qualifiers = "w411dp-h915dp")
  fun `LyricsScreen restores per-track preferences and preserves seek and offset sync behavior`() {
    val prefsFile = File(tempFolder.newFolder("verse_ui"), "sonva_prefs.preferences_pb")
    val (store, job) = createDataStore(prefsFile)
    val repo = UserPreferencesRepository.createForTesting(app, store, autoMigrate = false)
    UserPreferencesRepository.setInstanceForTesting(repo)
    val vm = createViewModel()

    val linesAlpha = listOf(
      LyricLine(2_000L, "Alpha line early"),
      LyricLine(6_000L, "Alpha line synced"),
    )
    val linesBeta = listOf(
      LyricLine(3_000L, "Beta line one"),
      LyricLine(9_000L, "Beta line two"),
    )

    var activeTrack by mutableStateOf<AudioTrack?>(trackAlpha)
    var showLyricsScreen by mutableStateOf(true)
    var lastSeekTargetMs = -1L

    composeRule.setContent {
      SonvaTheme(language = AppLanguage.EN) {
        val currentTrack = activeTrack
        if (showLyricsScreen && currentTrack != null) {
          val verseMap by vm.verseTrackPreferences.collectAsStateWithLifecycle()
          val trackPrefs = remember(currentTrack, verseMap) {
            vm.versePreferencesForTrack(currentTrack, verseMap)
          }
          val lines = if (currentTrack.id == trackAlpha.id) linesAlpha else linesBeta
          LyricsScreen(
            track = currentTrack,
            playbackState = PlaybackSnapshot(
              playing = true,
              positionMs = 4_000L,
              durationMs = currentTrack.durationMs,
              currentTrack = currentTrack,
            ),
            lyricsState = LyricsUiState(
              trackId = currentTrack.id,
              lines = lines,
              sourceType = LyricsSourceType.LOCAL_FILE,
              syncOffsetMs = trackPrefs.syncOffsetMs,
              fontScaleLevel = trackPrefs.fontScaleLevel,
            ),
            onFetchOnline = {},
            onSeekTo = { lastSeekTargetMs = it },
            onOpenEdit = {},
            onBack = {},
            persistedPrefs = trackPrefs,
            onSyncOffsetChange = vm::updateVerseSyncOffset,
            onFontScaleChange = vm::updateVerseFontScaleLevel,
          )
        }
      }
    }

    composeRule.waitForIdle()
    // Track Alpha defaults: 0.0s, M
    composeRule.onNodeWithText("0.0s").assertIsDisplayed()
    composeRule.onNodeWithText("M").assertIsDisplayed()

    // Step offset twice (+1.0s) and switch font M -> L (level 2)
    composeRule.onNodeWithTag("lyrics_offset_plus_btn").performClick()
    composeRule.onNodeWithTag("lyrics_offset_plus_btn").performClick()
    composeRule.onNodeWithTag("lyrics_font_size_btn").performClick()
    composeRule.waitForIdle()

    composeRule.onNodeWithText("+1.0s").assertIsDisplayed()
    composeRule.onNodeWithText("L").assertIsDisplayed()

    // Clicking synced line at 6_000ms subtracts +1_000ms offset -> seeks to 5_000ms
    composeRule.onNodeWithText("Alpha line synced").performClick()
    assertEquals(5_000L, lastSeekTargetMs)

    // Switch rapidly to Track Beta -> shows Beta's defaults, not Alpha's +1.0s / L
    activeTrack = trackBeta
    composeRule.waitForIdle()
    composeRule.onNodeWithText("0.0s").assertIsDisplayed()
    composeRule.onNodeWithText("M").assertIsDisplayed()

    // Adjust Track Beta to -0.5s and font S (level 0: M -> L -> S)
    composeRule.onNodeWithTag("lyrics_offset_minus_btn").performClick()
    composeRule.onNodeWithTag("lyrics_font_size_btn").performClick()
    composeRule.onNodeWithTag("lyrics_font_size_btn").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithText("-0.5s").assertIsDisplayed()
    composeRule.onNodeWithText("S").assertIsDisplayed()

    // Navigate away (dispose LyricsScreen), switch back to Track Alpha, and reopen
    showLyricsScreen = false
    composeRule.waitForIdle()
    activeTrack = trackAlpha
    showLyricsScreen = true
    composeRule.waitForIdle()

    composeRule.onNodeWithText("+1.0s").assertIsDisplayed()
    composeRule.onNodeWithText("L").assertIsDisplayed()

    // Switch back to Track Beta and verify -0.5s & S remain intact
    activeTrack = trackBeta
    composeRule.waitForIdle()
    composeRule.onNodeWithText("-0.5s").assertIsDisplayed()
    composeRule.onNodeWithText("S").assertIsDisplayed()

    runBlocking {
      waitUntil {
        repo.getVerseTrackPreferences(trackAlpha).let { it.syncOffsetMs == 1_000L && it.fontScaleLevel == 2 } &&
          repo.getVerseTrackPreferences(trackBeta).let { it.syncOffsetMs == -500L && it.fontScaleLevel == 0 }
      }
    }

    activeVmStores.removeLast().clear()
    UserPreferencesRepository.setInstanceForTesting(null)
    closeDataStore(job)
  }

  @Test
  @Config(qualifiers = "w411dp-h915dp")
  fun `external search and translation labels are explicit across AR EN FR and preserve URLs`() {
    for (lang in AppLanguage.entries) {
      val s = stringsFor(lang)
      assertTrue("Expected Google in ${s.searchGoogle}", s.searchGoogle.contains("Google"))
      assertTrue("Expected Genius in ${s.searchGenius}", s.searchGenius.contains("Genius"))
      assertTrue("Expected Google in ${s.translateLyrics}", s.translateLyrics.contains("Google"))
    }

    var currentLanguage by mutableStateOf(AppLanguage.AR)
    var currentLines by mutableStateOf(listOf(LyricLine(1_000L, "Hello world")))

    composeRule.setContent {
      SonvaTheme(language = currentLanguage) {
        LyricsScreen(
          track = trackAlpha,
          playbackState = PlaybackSnapshot(
            playing = false,
            positionMs = 0L,
            durationMs = trackAlpha.durationMs,
            currentTrack = trackAlpha,
          ),
          lyricsState = LyricsUiState(
            trackId = trackAlpha.id,
            lines = currentLines,
            sourceType = if (currentLines.isEmpty()) LyricsSourceType.NONE else LyricsSourceType.LOCAL_FILE,
          ),
          onFetchOnline = {},
          onSeekTo = {},
          onOpenEdit = {},
          onBack = {},
        )
      }
    }

    val shadowApp = Shadows.shadowOf(app)

    for (lang in AppLanguage.entries) {
      currentLanguage = lang
      currentLines = listOf(LyricLine(1_000L, "Hello world"))
      composeRule.waitForIdle()

      val expected = stringsFor(lang)
      val translateNode = composeRule.onNodeWithTag("lyrics_translate_btn").fetchSemanticsNode()
      val contentDesc = translateNode.config[SemanticsProperties.ContentDescription]
      assertEquals(listOf(expected.translateLyrics), contentDesc)

      composeRule.onNodeWithTag("lyrics_translate_btn").performClick()
      val launchedTranslate: Intent? = shadowApp.nextStartedActivity
      assertNotNull(launchedTranslate)
      assertEquals(Intent.ACTION_VIEW, launchedTranslate?.action)
      assertTrue(
        launchedTranslate?.data?.toString()?.startsWith("https://translate.google.com/?sl=auto&tl=") == true,
      )

      // Open 3-dot overflow menu and verify clarified Google, Genius & Translate labels
      composeRule.onNodeWithTag("lyrics_more_button").performClick()
      composeRule.waitForIdle()
      composeRule.onNodeWithText(expected.searchGoogle).assertIsDisplayed()
      composeRule.onNodeWithText(expected.searchGenius).assertIsDisplayed()
      composeRule.onNodeWithTag("lyrics_menu_translate_btn").assertIsDisplayed().performClick()
      val menuTranslateIntent: Intent? = shadowApp.nextStartedActivity
      assertNotNull(menuTranslateIntent)
      assertTrue(
        menuTranslateIntent?.data?.toString()?.startsWith("https://translate.google.com/?sl=auto&tl=") == true,
      )

      // Empty lyrics state clarifies external Google search and keeps Google search URL
      currentLines = emptyList()
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("lyrics_google_btn").assertIsDisplayed().performClick()
      val googleIntent: Intent? = shadowApp.nextStartedActivity
      assertNotNull(googleIntent)
      assertTrue(
        googleIntent?.data?.toString()?.startsWith("https://www.google.com/search?q=") == true,
      )
    }
  }
}
