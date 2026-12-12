package com.example

import android.app.Application
import android.content.Context
import android.content.pm.ActivityInfo
import android.net.Uri
import android.util.Base64
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration as WorkConfiguration
import androidx.work.WorkManager
import com.example.data.model.AudioTrack
import com.example.data.model.PlaybackBehaviorSettings
import com.example.data.model.PlaybackSnapshot
import com.example.data.model.QueueSource
import com.example.data.model.VideoItem
import com.example.data.model.VideoPlaybackPositionEntry
import com.example.data.preferences.UserPreferencesRepository
import com.example.playback.MediaEngineHolder
import com.example.playback.VideoPlaybackEngine
import com.example.playback.VideoPlaybackService
import com.example.playback.VideoPlaybackSnapshot
import com.example.security.HiddenVaultCrypto
import com.example.security.KeystoreSealer
import com.example.security.SealedEnvelope
import com.example.ui.SonvaApp
import com.example.ui.components.MiniPlayerMorphState
import com.example.ui.components.SonvaMorphPlayerOverlay
import com.example.ui.components.rememberMiniPlayerMorphState
import com.example.ui.navigation.HomeRoute
import com.example.ui.navigation.VideoPlayerRoute
import com.example.ui.navigation.VideoRouteNavigationDecision
import com.example.ui.navigation.evaluateVideoRouteNavigation
import com.example.ui.navigation.resolveAppRequestedOrientation
import com.example.ui.navigation.resolveAppRequestedOrientationOrNull
import com.example.ui.navigation.resolveVideoForPlayerRoute
import com.example.ui.screens.VideoPlayerScreen
import com.example.ui.theme.SonvaTheme
import com.example.ui.viewmodel.LyricsUiState
import com.example.ui.viewmodel.SonvaAuraViewModel
import com.example.ui.viewmodel.SonvaLibraryViewModel
import com.example.ui.viewmodel.SonvaPlayerViewModel
import com.example.ui.viewmodel.VideoLibraryController
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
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
class PlayerTransitionAndInterruptionTest {

  @get:Rule
  val tempFolder = TemporaryFolder()

  @get:Rule
  val composeRule = createAndroidComposeRule<ComponentActivity>()

  private lateinit var app: Application
  private var storeJob: Job? = null

  private val sampleTrack = AudioTrack(
    id = "audio-1",
    uri = "content://media/external/audio/media/1001",
    title = "Night Drive",
    artist = "Sonva",
    album = "Signals",
    durationMs = 180_000L,
  )

  private val sampleVideo1 = VideoItem(
    id = "video:1",
    uri = "content://media/external/video/media/2001",
    title = "First Clip",
    displayName = "first.mp4",
    durationMs = 90_000L,
    width = 1920,
    height = 1080,
  )

  private val sampleVideo2 = VideoItem(
    id = "video:2",
    uri = "content://media/external/video/media/2002",
    title = "Second Clip",
    displayName = "second.mp4",
    durationMs = 120_000L,
    width = 1920,
    height = 1080,
  )

  @Before
  fun setUp() {
    app = ApplicationProvider.getApplicationContext()
    if (!WorkManager.isInitialized()) {
      WorkManager.initialize(app, WorkConfiguration.Builder().build())
    }
    MediaEngineHolder.resetForTesting()
    VideoPlaybackEngine.simulateProcessDeathResetForTesting()
    UserPreferencesRepository.setInstanceForTesting(null)
    app.getSharedPreferences("media_prefs", Context.MODE_PRIVATE).edit().clear().commit()
  }

  @After
  fun tearDown() {
    runBlocking {
      withTimeoutOrNull(3_000L) {
        VideoPlaybackEngine.flushAndAwaitForTesting(app)
      }
    }
    VideoLibraryController.defaultSealerForTesting = null
    MediaEngineHolder.resetForTesting()
    VideoPlaybackEngine.simulateProcessDeathResetForTesting()
    UserPreferencesRepository.setInstanceForTesting(null)
    Shadows.shadowOf(app.mainLooper).idle()
    val job = storeJob
    storeJob = null
    if (job != null) {
      job.cancel()
      runBlocking {
        withTimeoutOrNull(3_000L) {
          job.cancelAndJoin()
        }
      }
    }
  }

  private fun installTestRepo(name: String): UserPreferencesRepository {
    val job = SupervisorJob()
    storeJob = job
    val repo = UserPreferencesRepository.createForTesting(
      appContext = app,
      dataStore = PreferenceDataStoreFactory.create(
        scope = CoroutineScope(job + Dispatchers.IO),
      ) { File(tempFolder.root, "$name.preferences_pb") },
      autoMigrate = false,
    )
    UserPreferencesRepository.setInstanceForTesting(repo)
    return repo
  }

  @Test
  fun `orientation resolver enforces portrait defaults, unlocks music player, and respects video override`() {
    assertEquals(
      ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
      resolveAppRequestedOrientation(
        isVideoPlayerRoute = false,
        videoAutoRotateFullscreen = true,
        videoLandscapeOverride = null,
        isMusicPlayerRoute = false,
        isExpandedMusicPlayer = false,
      ),
    )
    assertEquals(
      ActivityInfo.SCREEN_ORIENTATION_USER,
      resolveAppRequestedOrientation(
        isVideoPlayerRoute = false,
        videoAutoRotateFullscreen = false,
        videoLandscapeOverride = null,
        isMusicPlayerRoute = true,
        isExpandedMusicPlayer = false,
      ),
    )
    assertEquals(
      ActivityInfo.SCREEN_ORIENTATION_USER,
      resolveAppRequestedOrientation(
        isVideoPlayerRoute = false,
        videoAutoRotateFullscreen = false,
        videoLandscapeOverride = null,
        isMusicPlayerRoute = false,
        isExpandedMusicPlayer = true,
      ),
    )
    assertEquals(
      ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
      resolveAppRequestedOrientation(
        isVideoPlayerRoute = true,
        videoAutoRotateFullscreen = true,
        videoLandscapeOverride = null,
        isMusicPlayerRoute = false,
        isExpandedMusicPlayer = false,
      ),
    )
    assertEquals(
      ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
      resolveAppRequestedOrientation(
        isVideoPlayerRoute = true,
        videoAutoRotateFullscreen = true,
        videoLandscapeOverride = false,
        isMusicPlayerRoute = false,
        isExpandedMusicPlayer = false,
      ),
    )
    assertEquals(
      ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
      resolveAppRequestedOrientation(
        isVideoPlayerRoute = true,
        videoAutoRotateFullscreen = false,
        videoLandscapeOverride = true,
        isMusicPlayerRoute = false,
        isExpandedMusicPlayer = false,
      ),
    )
  }

  @Test
  fun `resolveVideoForPlayerRoute rejects stale mismatched snapshot and engine videos`() {
    assertNull(
      resolveVideoForPlayerRoute(
        routeVideoId = sampleVideo2.id,
        libraryVideo = null,
        stateVideo = sampleVideo1,
        engineVideo = sampleVideo1,
      ),
    )
    assertEquals(
      sampleVideo2,
      resolveVideoForPlayerRoute(
        routeVideoId = sampleVideo2.id,
        libraryVideo = null,
        stateVideo = sampleVideo1,
        engineVideo = sampleVideo2,
      ),
    )
    val stateVideo2 = sampleVideo2.copy(title = "State Clip")
    val engineVideo2 = sampleVideo2.copy(title = "Engine Clip")
    assertSame(
      stateVideo2,
      resolveVideoForPlayerRoute(
        routeVideoId = sampleVideo2.id,
        libraryVideo = null,
        stateVideo = stateVideo2,
        engineVideo = engineVideo2,
      ),
    )
    assertSame(
      sampleVideo1,
      resolveVideoForPlayerRoute(
        routeVideoId = sampleVideo1.id,
        libraryVideo = sampleVideo1,
        stateVideo = sampleVideo2,
        engineVideo = sampleVideo2,
      ),
    )
  }

  @Test
  fun `resolveVideoForPlayerRoute returns null when libraryVideo is non-null with mismatched id and neither state nor engine matches`() {
    val wrongLibraryVideo = sampleVideo1.copy(id = "video:wrong-library")
    val wrongStateVideo = sampleVideo2.copy(id = "video:wrong-state")
    val wrongEngineVideo = sampleVideo2.copy(id = "video:wrong-engine")

    val resolved = resolveVideoForPlayerRoute(
      routeVideoId = "video:requested-target",
      libraryVideo = wrongLibraryVideo,
      stateVideo = wrongStateVideo,
      engineVideo = wrongEngineVideo,
    )

    assertNull(resolved)
  }

  @Test
  fun `evaluateVideoRouteNavigation deduplicates active video and replaces different video`() {
    lateinit var navController: NavHostController
    composeRule.setContent {
      navController = rememberNavController()
      NavHost(navController = navController, startDestination = HomeRoute) {
        composable<HomeRoute> {}
        composable<VideoPlayerRoute> {}
      }
    }
    composeRule.waitForIdle()

    assertEquals(
      VideoRouteNavigationDecision.Push,
      evaluateVideoRouteNavigation(navController.currentBackStackEntry, sampleVideo1.id, fromHiddenVault = false),
    )

    composeRule.runOnUiThread {
      navController.navigate(VideoPlayerRoute(sampleVideo1.id, fromHiddenVault = false))
    }
    composeRule.waitForIdle()

    assertEquals(
      VideoRouteNavigationDecision.IgnoreDuplicate,
      evaluateVideoRouteNavigation(navController.currentBackStackEntry, sampleVideo1.id, fromHiddenVault = false),
    )
    assertEquals(
      VideoRouteNavigationDecision.ReplaceExisting,
      evaluateVideoRouteNavigation(navController.currentBackStackEntry, sampleVideo2.id, fromHiddenVault = false),
    )
    assertEquals(
      VideoRouteNavigationDecision.ReplaceExisting,
      evaluateVideoRouteNavigation(navController.currentBackStackEntry, sampleVideo1.id, fromHiddenVault = true),
    )
  }

  @Test
  fun `MiniPlayerMorphState snapCollapsed synchronously zeroes progress and collapses null track overlay`() {
    lateinit var morphState: MiniPlayerMorphState
    var trackState by mutableStateOf<AudioTrack?>(sampleTrack)

    composeRule.mainClock.autoAdvance = false
    composeRule.setContent {
      SonvaTheme {
        morphState = rememberMiniPlayerMorphState()
        Box(modifier = Modifier.fillMaxSize()) {
          SonvaMorphPlayerOverlay(
            morphState = morphState,
            playbackState = PlaybackSnapshot(currentTrack = trackState),
            lyricsState = LyricsUiState(),
            customPlaylistNames = emptyList(),
            customPlaylists = emptyList(),
            favoriteCount = 0,
            onPlayPause = {},
            onNext = {},
            onPrevious = {},
            onSeekTo = {},
            onToggleFavorite = {},
            onToggleShuffle = {},
            onCycleRepeat = {},
            onJumpToQueueIndex = {},
            onAddTrackToPlaylist = { _, _ -> },
            onCreatePlaylist = {},
            onCreatePlaylistWithTrack = { _, _ -> },
            onOpenLyrics = {},
            onOpenEqualizer = {},
            onOpenCutter = {},
            onSetPlaybackSpeed = {},
            onStartSleepTimerMinutes = {},
            onSetSleepTimerEndOfTrack = {},
            onCancelSleepTimer = {},
          )
        }
      }
    }

    composeRule.mainClock.advanceTimeByFrame()
    composeRule.runOnUiThread {
      morphState.expand()
    }
    composeRule.mainClock.advanceTimeBy(180L, ignoreFrameDuration = true)
    composeRule.mainClock.advanceTimeByFrame()
    assertTrue("Morph must become active while expanding", morphState.isActive)
    assertTrue("Morph progress must advance above zero", morphState.progress > 0.05f)

    composeRule.runOnUiThread {
      morphState.snapCollapsed()
      assertEquals(0f, morphState.progress, 0.0001f)
      assertFalse(morphState.isActive)
    }

    // Re-expand then clear track to verify SonvaMorphPlayerOverlay collapses on null track
    composeRule.runOnUiThread {
      morphState.expand()
    }
    composeRule.mainClock.advanceTimeBy(400L, ignoreFrameDuration = true)
    composeRule.mainClock.advanceTimeByFrame()
    assertTrue(morphState.isActive)

    composeRule.mainClock.autoAdvance = true
    composeRule.waitForIdle()
    composeRule.runOnUiThread {
      trackState = null
    }
    composeRule.waitForIdle()
    Shadows.shadowOf(app.mainLooper).idle()
    assertFalse("Overlay must collapse when active track becomes null", morphState.isActive)
    assertEquals(
      0,
      composeRule.onAllNodesWithTag("mini_player_morph_overlay").fetchSemanticsNodes().size,
    )
  }

  @Test
  fun `VideoPlaybackEngine openAndPlay deduplicates duplicate open and preserves session state unless forceRestart`() {
    installTestRepo("video_dedup_test")
    runBlocking {
      VideoPlaybackEngine.hydrateAndAwaitForTesting(app)
    }

    composeRule.runOnUiThread {
      VideoPlaybackEngine.openAndPlay(app, sampleVideo1, listOf(sampleVideo1, sampleVideo2))
    }
    Shadows.shadowOf(app.mainLooper).idle()

    val firstPlayer = VideoPlaybackEngine.player
    assertTrue(firstPlayer != null)
    composeRule.runOnUiThread {
      VideoPlaybackEngine.setAbLoopPointA(1_000L)
      VideoPlaybackEngine.setAbLoopPointB(5_000L)
    }
    Shadows.shadowOf(app.mainLooper).idle()
    assertEquals(1_000L, VideoPlaybackEngine.state.value.abLoopStartMs)
    assertEquals(5_000L, VideoPlaybackEngine.state.value.abLoopEndMs)

    // Duplicate openAndPlay for the same active video should not tear down player or clear A-B loop
    composeRule.runOnUiThread {
      VideoPlaybackEngine.openAndPlay(app, sampleVideo1, listOf(sampleVideo1, sampleVideo2))
    }
    Shadows.shadowOf(app.mainLooper).idle()

    assertSame(firstPlayer, VideoPlaybackEngine.player)
    assertEquals(1_000L, VideoPlaybackEngine.state.value.abLoopStartMs)
    assertEquals(5_000L, VideoPlaybackEngine.state.value.abLoopEndMs)
    assertTrue(firstPlayer!!.playWhenReady)

    // Explicit forceRestart = true resets per-session state as expected
    composeRule.runOnUiThread {
      VideoPlaybackEngine.openAndPlay(
        context = app,
        video = sampleVideo1,
        queue = listOf(sampleVideo1, sampleVideo2),
        isHiddenVault = false,
        forceRestart = true,
      )
    }
    Shadows.shadowOf(app.mainLooper).idle()
    assertNull(VideoPlaybackEngine.state.value.abLoopStartMs)
  }

  @Test
  fun `MediaEngineHolder loadQueue autoPlay=false leaves active video playing while autoPlay=true pauses video`() {
    installTestRepo("music_video_handoff_test")
    runBlocking {
      VideoPlaybackEngine.hydrateAndAwaitForTesting(app)
    }
    MediaEngineHolder.getOrCreatePlayer(app)

    composeRule.runOnUiThread {
      VideoPlaybackEngine.openAndPlay(app, sampleVideo1, listOf(sampleVideo1))
    }
    Shadows.shadowOf(app.mainLooper).idle()
    assertTrue(VideoPlaybackEngine.player?.playWhenReady == true)

    // Preloading audio queue with autoPlay = false must NOT interrupt active video playback
    composeRule.runOnUiThread {
      MediaEngineHolder.loadQueue(listOf(sampleTrack), QueueSource.ALL_SONGS, 0, autoPlay = false)
    }
    Shadows.shadowOf(app.mainLooper).idle()
    assertTrue(VideoPlaybackEngine.player?.playWhenReady == true)

    // Starting audio queue with autoPlay = true pauses active video playback
    composeRule.runOnUiThread {
      MediaEngineHolder.loadQueue(listOf(sampleTrack), QueueSource.ALL_SONGS, 0, autoPlay = true)
    }
    Shadows.shadowOf(app.mainLooper).idle()
    assertFalse(VideoPlaybackEngine.player?.playWhenReady == true)
    assertTrue(MediaEngineHolder.player?.playWhenReady == true)
  }

  @Test
  fun `VideoPlaybackEngine pauseIfPlaying cancels pending hydration prepare job`() {
    installTestRepo("pending_prepare_cancel_test")
    // Intentionally do NOT pre-hydrate so openAndPlay schedules pendingPlaybackPrepareJob
    composeRule.runOnUiThread {
      VideoPlaybackEngine.openAndPlay(app, sampleVideo1, listOf(sampleVideo1))
      VideoPlaybackEngine.pauseIfPlaying()
    }
    val deadline = System.currentTimeMillis() + 1_500L
    while (System.currentTimeMillis() < deadline) {
      Shadows.shadowOf(app.mainLooper).idle()
      Thread.sleep(10L)
    }

    assertFalse(
      "Pending video preparation must remain paused once cancelled by pauseIfPlaying()",
      VideoPlaybackEngine.player?.playWhenReady == true,
    )
  }

  @Test
  fun `VideoPlayerScreen with manageOrientationLocally false preserves host orientation on dispose`() {
    installTestRepo("host_orientation_test")
    runBlocking {
      VideoPlaybackEngine.hydrateAndAwaitForTesting(app)
    }

    var showVideoScreen by mutableStateOf(true)
    var landscapeOverride by mutableStateOf<Boolean?>(true)

    composeRule.setContent {
      SonvaTheme {
        if (showVideoScreen) {
          VideoPlayerScreen(
            video = sampleVideo1,
            videoState = VideoPlaybackSnapshot(currentVideo = sampleVideo1),
            onStartVideo = {},
            onTogglePlayPause = {},
            onSeekTo = {},
            onSeekBy = {},
            onSetSpeed = {},
            onToggleRepeat = {},
            onBack = { showVideoScreen = false },
            manageOrientationLocally = false,
            isLandscapeOverride = landscapeOverride,
            onLandscapeChanged = { landscapeOverride = it },
          )
        }
      }
    }
    composeRule.waitForIdle()

    // Simulate SonvaApp transitioning straight to MusicPlayerRoute (USER orientation) while VideoPlayerScreen disposes
    composeRule.runOnUiThread {
      composeRule.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_USER
      showVideoScreen = false
    }
    composeRule.waitForIdle()

    assertEquals(
      ActivityInfo.SCREEN_ORIENTATION_USER,
      composeRule.activity.requestedOrientation,
    )
  }

  @Test
  fun `VideoPlaybackEngine openAndPlay pauses active music playback`() {
    installTestRepo("video_pauses_music_test")
    runBlocking {
      VideoPlaybackEngine.hydrateAndAwaitForTesting(app)
    }
    MediaEngineHolder.getOrCreatePlayer(app)

    composeRule.runOnUiThread {
      MediaEngineHolder.loadQueue(listOf(sampleTrack), QueueSource.ALL_SONGS, 0, autoPlay = true)
    }
    Shadows.shadowOf(app.mainLooper).idle()
    assertTrue(MediaEngineHolder.player?.playWhenReady == true)

    composeRule.runOnUiThread {
      VideoPlaybackEngine.openAndPlay(app, sampleVideo1, listOf(sampleVideo1))
    }
    Shadows.shadowOf(app.mainLooper).idle()

    assertFalse(
      "Music playWhenReady must be paused when video playback starts",
      MediaEngineHolder.player?.playWhenReady == true,
    )
    assertTrue(VideoPlaybackEngine.player?.playWhenReady == true)
  }

  @Test
  fun `MiniPlayerMorphState rapid expand-collapse-expand settles cleanly expanded`() {
    lateinit var morphState: MiniPlayerMorphState

    composeRule.setContent {
      SonvaTheme {
        morphState = rememberMiniPlayerMorphState()
      }
    }
    composeRule.waitForIdle()

    composeRule.runOnUiThread {
      morphState.expand()
      morphState.collapse()
      morphState.expand()
    }
    composeRule.waitForIdle()

    assertTrue(morphState.targetExpanded)
    assertTrue(morphState.isActive)
    assertEquals(1f, morphState.progress, 0.01f)
  }

  @Test
  fun `MiniPlayerMorphState snapCollapsed during active drag ignores subsequent onDragCancel and onDragEnd`() {
    lateinit var morphState: MiniPlayerMorphState

    composeRule.mainClock.autoAdvance = false
    composeRule.setContent {
      SonvaTheme {
        morphState = rememberMiniPlayerMorphState()
      }
    }
    composeRule.mainClock.advanceTimeByFrame()

    composeRule.runOnUiThread {
      morphState.containerHeightPx = 1000f
      morphState.onDragStart()
      morphState.onDragDelta(-500f)
      morphState.snapCollapsed()
      morphState.onDragCancel()
      morphState.onDragEnd()
    }
    composeRule.mainClock.autoAdvance = true
    composeRule.waitForIdle()
    Shadows.shadowOf(app.mainLooper).idle()

    assertFalse(morphState.isDragging)
    assertFalse(morphState.targetExpanded)
    assertFalse(morphState.isActive)
    assertEquals(0f, morphState.progress, 0.0001f)
  }

  @Test
  fun `VideoPlaybackEngine pauseIfPlaying after cancelling pending prepare preserves saved resume position on reopen`() {
    val repo = installTestRepo("deferred_cancel_resume_test")
    runBlocking {
      repo.saveVideoPlaybackPositionsSnapshot(
        mapOf(
          sampleVideo1.id to VideoPlaybackPositionEntry(
            positionMs = 42_500L,
            durationMs = sampleVideo1.durationMs,
            updatedAtMs = System.currentTimeMillis(),
          ),
        ),
      )
    }
    VideoPlaybackEngine.simulateProcessDeathResetForTesting()

    // Cold-start open triggers deferred hydration prepare, then pauseIfPlaying cancels it before seek
    composeRule.runOnUiThread {
      VideoPlaybackEngine.openAndPlay(app, sampleVideo1, listOf(sampleVideo1))
      VideoPlaybackEngine.pauseIfPlaying()
    }
    val deadline = System.currentTimeMillis() + 1_500L
    while (System.currentTimeMillis() < deadline) {
      Shadows.shadowOf(app.mainLooper).idle()
      Thread.sleep(10L)
    }
    runBlocking {
      VideoPlaybackEngine.hydrateAndAwaitForTesting(app)
      VideoPlaybackEngine.flushAndAwaitForTesting(app)
    }

    assertFalse(
      "Cancelled deferred prepare must remain paused",
      VideoPlaybackEngine.player?.playWhenReady == true,
    )

    // Reopening with forceRestart = false must restore 42_500L instead of resuming from 0L
    composeRule.runOnUiThread {
      VideoPlaybackEngine.openAndPlay(app, sampleVideo1, listOf(sampleVideo1), forceRestart = false)
    }
    Shadows.shadowOf(app.mainLooper).idle()

    assertTrue(VideoPlaybackEngine.player?.playWhenReady == true)
    assertTrue(
      "Expected restored position >= 42_000ms, got ${VideoPlaybackEngine.player?.currentPosition}",
      (VideoPlaybackEngine.player?.currentPosition ?: 0L) >= 42_000L,
    )
  }

  @Test
  fun `VideoPlaybackEngine opening hidden vault video clears prior background service session`() {
    installTestRepo("hidden_vault_service_teardown_test")
    runBlocking {
      VideoPlaybackEngine.hydrateAndAwaitForTesting(app)
    }

    composeRule.runOnUiThread {
      VideoPlaybackEngine.openAndPlay(app, sampleVideo1, listOf(sampleVideo1), isHiddenVault = false)
      VideoPlaybackEngine.setBackgroundPlayEnabled(true, allowService = true)
    }
    Shadows.shadowOf(app.mainLooper).idle()

    val controller = Robolectric.buildService(VideoPlaybackService::class.java).create().startCommand(0, 0)
    Shadows.shadowOf(app.mainLooper).idle()
    assertTrue(VideoPlaybackEngine.mediaSession != null)
    assertTrue(VideoPlaybackEngine.state.value.backgroundPlayEnabled)

    composeRule.runOnUiThread {
      VideoPlaybackEngine.openAndPlay(app, sampleVideo2, listOf(sampleVideo2), isHiddenVault = true)
    }
    Shadows.shadowOf(app.mainLooper).idle()

    assertNull(
      "Hidden Vault playback must release prior background VideoPlaybackService MediaSession",
      VideoPlaybackEngine.mediaSession,
    )
    assertFalse(
      "Hidden Vault playback must disable backgroundPlayEnabled",
      VideoPlaybackEngine.state.value.backgroundPlayEnabled,
    )
    controller.destroy()
  }

  @Test
  fun `resolveAppRequestedOrientationOrNull distinguishes loading null from persisted false and preserves overrides`() {
    assertNull(
      resolveAppRequestedOrientationOrNull(
        isVideoPlayerRoute = true,
        videoAutoRotateFullscreen = null,
        videoLandscapeOverride = null,
        isMusicPlayerRoute = false,
        isExpandedMusicPlayer = false,
      ),
    )
    assertEquals(
      ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
      resolveAppRequestedOrientationOrNull(
        isVideoPlayerRoute = true,
        videoAutoRotateFullscreen = false,
        videoLandscapeOverride = null,
        isMusicPlayerRoute = false,
        isExpandedMusicPlayer = false,
      ),
    )
    assertEquals(
      ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
      resolveAppRequestedOrientationOrNull(
        isVideoPlayerRoute = true,
        videoAutoRotateFullscreen = true,
        videoLandscapeOverride = null,
        isMusicPlayerRoute = false,
        isExpandedMusicPlayer = false,
      ),
    )
    assertEquals(
      ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
      resolveAppRequestedOrientationOrNull(
        isVideoPlayerRoute = true,
        videoAutoRotateFullscreen = null,
        videoLandscapeOverride = true,
        isMusicPlayerRoute = false,
        isExpandedMusicPlayer = false,
      ),
    )
    assertEquals(
      ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
      resolveAppRequestedOrientationOrNull(
        isVideoPlayerRoute = true,
        videoAutoRotateFullscreen = null,
        videoLandscapeOverride = false,
        isMusicPlayerRoute = false,
        isExpandedMusicPlayer = false,
      ),
    )
    assertEquals(
      ActivityInfo.SCREEN_ORIENTATION_USER,
      resolveAppRequestedOrientationOrNull(
        isVideoPlayerRoute = false,
        videoAutoRotateFullscreen = null,
        videoLandscapeOverride = null,
        isMusicPlayerRoute = true,
        isExpandedMusicPlayer = false,
      ),
    )
    assertEquals(
      ActivityInfo.SCREEN_ORIENTATION_USER,
      resolveAppRequestedOrientationOrNull(
        isVideoPlayerRoute = false,
        videoAutoRotateFullscreen = null,
        videoLandscapeOverride = null,
        isMusicPlayerRoute = false,
        isExpandedMusicPlayer = true,
      ),
    )
    assertEquals(
      ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
      resolveAppRequestedOrientationOrNull(
        isVideoPlayerRoute = false,
        videoAutoRotateFullscreen = null,
        videoLandscapeOverride = null,
        isMusicPlayerRoute = false,
        isExpandedMusicPlayer = false,
      ),
    )
  }

  @Test
  fun `SonvaApp prevents transient portrait orientation on restored VideoPlayerRoute while persisted playbackBehavior loads`() {
    val job = SupervisorJob()
    storeJob = job
    val backingStore = PreferenceDataStoreFactory.create(
      scope = CoroutineScope(job + Dispatchers.IO),
    ) { File(tempFolder.root, "gated_orientation_recreate.preferences_pb") }
    val preseedRepo = UserPreferencesRepository.createForTesting(
      appContext = app,
      dataStore = backingStore,
      autoMigrate = false,
    )
    runBlocking {
      preseedRepo.savePlaybackBehavior(PlaybackBehaviorSettings(videoAutoRotateFullscreen = true))
    }

    val gate = CompletableDeferred<Unit>()
    try {
      val gatedStore = object : DataStore<Preferences> {
        override val data: Flow<Preferences> = flow {
          gate.await()
          emitAll(backingStore.data)
        }

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
          backingStore.updateData(transform)
      }
      val gatedRepo = UserPreferencesRepository.createForTesting(
        appContext = app,
        dataStore = gatedStore,
        autoMigrate = false,
      )
      UserPreferencesRepository.setInstanceForTesting(gatedRepo)

      val libraryVm = ViewModelProvider(composeRule.activity)[SonvaLibraryViewModel::class.java]
      val playerVm = ViewModelProvider(composeRule.activity)[SonvaPlayerViewModel::class.java]
      val auraVm = ViewModelProvider(composeRule.activity)[SonvaAuraViewModel::class.java]

      composeRule.runOnUiThread {
        composeRule.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        VideoPlaybackEngine.openAndPlay(app, sampleVideo1, listOf(sampleVideo1), isHiddenVault = false)
      }
      Shadows.shadowOf(app.mainLooper).idle()

      composeRule.mainClock.autoAdvance = false
      composeRule.setContent {
        SonvaApp(
          libraryVm = libraryVm,
          playerVm = playerVm,
          auraVm = auraVm,
          testStartDestination = VideoPlayerRoute(sampleVideo1.id, fromHiddenVault = false),
        )
      }
      repeat(3) {
        composeRule.mainClock.advanceTimeByFrame()
        Shadows.shadowOf(app.mainLooper).idle()
      }

      assertFalse(
        "VideoPlayerRoute must be active on screen",
        composeRule.onAllNodesWithTag("video_player_root").fetchSemanticsNodes().isEmpty(),
      )
      assertNull(
        "Persisted playbackBehavior must still be loading before DataStore gate completes",
        libraryVm.playbackBehaviorLoaded.value,
      )
      assertEquals(
        "SonvaApp must NOT force temporary portrait orientation while playbackBehavior is still loading",
        ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED,
        composeRule.activity.requestedOrientation,
      )

      gate.complete(Unit)
      val deadline = System.currentTimeMillis() + 3_000L
      while (
        composeRule.activity.requestedOrientation != ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE &&
          System.currentTimeMillis() < deadline
      ) {
        composeRule.mainClock.advanceTimeByFrame()
        Shadows.shadowOf(app.mainLooper).idle()
        Thread.sleep(10L)
      }
      composeRule.mainClock.autoAdvance = true
      composeRule.waitForIdle()

      assertTrue(libraryVm.playbackBehaviorLoaded.value?.videoAutoRotateFullscreen == true)
      assertEquals(
        ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
        composeRule.activity.requestedOrientation,
      )
    } finally {
      gate.complete(Unit)
    }
  }

  @Test
  fun `SonvaApp stops Hidden Vault playback immediately on ON_STOP while preserving normal background playback`() {
    VideoLibraryController.defaultSealerForTesting = object : KeystoreSealer {
      override fun seal(plaintext: ByteArray): SealedEnvelope = SealedEnvelope(
        formatVersion = HiddenVaultCrypto.FORMAT_VERSION,
        ivBase64 = Base64.encodeToString(byteArrayOf(1, 2, 3, 4), Base64.NO_WRAP),
        ciphertextBase64 = Base64.encodeToString(plaintext.reversedArray(), Base64.NO_WRAP),
      )

      override fun unseal(envelope: SealedEnvelope): ByteArray =
        Base64.decode(envelope.ciphertextBase64, Base64.NO_WRAP).reversedArray()

      override fun deleteKey() {}
    }

    Shadows.shadowOf(app).grantPermissions(
      android.Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
      android.Manifest.permission.READ_MEDIA_AUDIO,
    )
    installTestRepo("hidden_vault_on_stop_test")
    runBlocking {
      VideoPlaybackEngine.hydrateAndAwaitForTesting(app)
    }
    val hiddenFile = tempFolder.newFile("vault_secret.mp4")
    val hiddenVideo = sampleVideo2.copy(uri = Uri.fromFile(hiddenFile).toString())

    val libraryVm = ViewModelProvider(composeRule.activity)[SonvaLibraryViewModel::class.java]
    val playerVm = ViewModelProvider(composeRule.activity)[SonvaPlayerViewModel::class.java]
    val auraVm = ViewModelProvider(composeRule.activity)[SonvaAuraViewModel::class.java]

    runBlocking {
      assertTrue(libraryVm.videoController.setupPin("123456"))
    }
    val authDeadline = System.currentTimeMillis() + 2_000L
    while (System.currentTimeMillis() < authDeadline && !libraryVm.videoController.vaultLockState.value.isPinConfigured) {
      Shadows.shadowOf(app.mainLooper).idle()
      Thread.sleep(10L)
    }
    if (!libraryVm.videoController.vaultLockState.value.isUnlocked) {
      runBlocking {
        libraryVm.videoController.verifyPin("123456")
      }
      Shadows.shadowOf(app.mainLooper).idle()
    }
    assertTrue(libraryVm.videoController.vaultLockState.value.isUnlocked)
    assertTrue(libraryVm.videoController.canPlayHiddenVideo(hiddenVideo))

    val lifecycleOwner = object : LifecycleOwner {
      val registry = LifecycleRegistry(this).apply {
        currentState = Lifecycle.State.RESUMED
      }
      override val lifecycle: Lifecycle get() = registry
    }

    composeRule.runOnUiThread {
      VideoPlaybackEngine.openAndPlay(app, hiddenVideo, listOf(hiddenVideo), isHiddenVault = true)
    }
    Shadows.shadowOf(app.mainLooper).idle()
    assertTrue(VideoPlaybackEngine.player?.playWhenReady == true)

    composeRule.setContent {
      CompositionLocalProvider(LocalLifecycleOwner provides lifecycleOwner) {
        SonvaApp(
          libraryVm = libraryVm,
          playerVm = playerVm,
          auraVm = auraVm,
          testStartDestination = VideoPlayerRoute(hiddenVideo.id, fromHiddenVault = true),
        )
      }
    }
    composeRule.waitForIdle()
    assertTrue(libraryVm.videoController.vaultLockState.value.isUnlocked)
    assertTrue(VideoPlaybackEngine.player?.playWhenReady == true)

    // Transition lifecycle directly to CREATED (ON_PAUSE -> ON_STOP); collectAsStateWithLifecycle stops below STARTED,
    // so only lifecycle-level ON_STOP protection can stop Hidden Vault playback immediately without waiting for ON_START.
    composeRule.runOnUiThread {
      lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
      lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
    }
    Shadows.shadowOf(app.mainLooper).idle()

    assertEquals(Lifecycle.State.CREATED, lifecycleOwner.lifecycle.currentState)
    assertFalse(
      "Vault must lock immediately on ON_STOP",
      libraryVm.videoController.vaultLockState.value.isUnlocked,
    )
    assertNull(
      "Hidden Vault currentVideo must clear immediately on ON_STOP before returning to foreground",
      VideoPlaybackEngine.state.value.currentVideo,
    )
    assertNull(
      "Hidden Vault ExoPlayer must be stopped and released immediately on ON_STOP",
      VideoPlaybackEngine.player,
    )
    assertFalse(VideoPlaybackEngine.state.value.playing)

    // Returning to foreground must keep Hidden Vault playback stopped instead of auto-resuming
    composeRule.runOnUiThread {
      lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
      lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
    }
    composeRule.waitForIdle()
    assertNull(VideoPlaybackEngine.state.value.currentVideo)
    assertNull(VideoPlaybackEngine.player)
  }

  @Test
  fun `SonvaApp stops Hidden Vault playback unconditionally on ON_STOP even when vaultLockState remains unlocked`() {
    VideoLibraryController.defaultSealerForTesting = object : KeystoreSealer {
      override fun seal(plaintext: ByteArray): SealedEnvelope = SealedEnvelope(
        formatVersion = HiddenVaultCrypto.FORMAT_VERSION,
        ivBase64 = Base64.encodeToString(byteArrayOf(1, 2, 3, 4), Base64.NO_WRAP),
        ciphertextBase64 = Base64.encodeToString(plaintext.reversedArray(), Base64.NO_WRAP),
      )

      override fun unseal(envelope: SealedEnvelope): ByteArray =
        Base64.decode(envelope.ciphertextBase64, Base64.NO_WRAP).reversedArray()

      override fun deleteKey() {}
    }

    Shadows.shadowOf(app).grantPermissions(
      android.Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
      android.Manifest.permission.READ_MEDIA_AUDIO,
    )
    installTestRepo("hidden_vault_unconditional_on_stop_test")
    runBlocking {
      VideoPlaybackEngine.hydrateAndAwaitForTesting(app)
    }
    val hiddenFile = tempFolder.newFile("vault_unconditional_secret.mp4")
    val hiddenVideo = sampleVideo2.copy(uri = Uri.fromFile(hiddenFile).toString())

    val libraryVm = ViewModelProvider(composeRule.activity)[SonvaLibraryViewModel::class.java]
    val playerVm = ViewModelProvider(composeRule.activity)[SonvaPlayerViewModel::class.java]
    val auraVm = ViewModelProvider(composeRule.activity)[SonvaAuraViewModel::class.java]

    runBlocking {
      assertTrue(libraryVm.videoController.setupPin("123456"))
    }
    val authDeadline = System.currentTimeMillis() + 2_000L
    while (System.currentTimeMillis() < authDeadline && !libraryVm.videoController.vaultLockState.value.isPinConfigured) {
      Shadows.shadowOf(app.mainLooper).idle()
      Thread.sleep(10L)
    }
    if (!libraryVm.videoController.vaultLockState.value.isUnlocked) {
      runBlocking {
        libraryVm.videoController.verifyPin("123456")
      }
      Shadows.shadowOf(app.mainLooper).idle()
    }
    assertTrue(libraryVm.videoController.vaultLockState.value.isUnlocked)

    val lifecycleOwner = object : LifecycleOwner {
      val registry = LifecycleRegistry(this).apply {
        currentState = Lifecycle.State.RESUMED
      }
      override val lifecycle: Lifecycle get() = registry
    }

    composeRule.runOnUiThread {
      VideoPlaybackEngine.openAndPlay(app, hiddenVideo, listOf(hiddenVideo), isHiddenVault = true)
    }
    Shadows.shadowOf(app.mainLooper).idle()
    assertTrue(VideoPlaybackEngine.player?.playWhenReady == true)

    composeRule.setContent {
      CompositionLocalProvider(LocalLifecycleOwner provides lifecycleOwner) {
        SonvaApp(
          libraryVm = libraryVm,
          playerVm = playerVm,
          auraVm = auraVm,
          testStartDestination = VideoPlayerRoute(hiddenVideo.id, fromHiddenVault = true),
        )
      }
    }
    composeRule.waitForIdle()

    // Simulate auth-prompt / delayed-lock timing where onActivityStopped() leaves vaultLockState.isUnlocked == true
    composeRule.runOnUiThread {
      libraryVm.videoController.setAuthenticatingPromptActive(true)
      lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
      lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
    }
    Shadows.shadowOf(app.mainLooper).idle()

    assertTrue(
      "Simulated lock delay keeps isUnlocked == true in this race scenario",
      libraryVm.videoController.vaultLockState.value.isUnlocked,
    )
    assertNull(
      "Active Hidden Vault currentVideo must still stop unconditionally on ON_STOP",
      VideoPlaybackEngine.state.value.currentVideo,
    )
    assertNull(
      "Active Hidden Vault ExoPlayer must be stopped and released unconditionally on ON_STOP",
      VideoPlaybackEngine.player,
    )
    assertFalse(VideoPlaybackEngine.state.value.playing)
    libraryVm.videoController.setAuthenticatingPromptActive(false)
  }

  @Test
  fun `SonvaApp preserves normal non-hidden background video playback across ON_STOP`() {
    installTestRepo("normal_video_on_stop_test")
    runBlocking {
      VideoPlaybackEngine.hydrateAndAwaitForTesting(app)
    }

    val libraryVm = ViewModelProvider(composeRule.activity)[SonvaLibraryViewModel::class.java]
    val playerVm = ViewModelProvider(composeRule.activity)[SonvaPlayerViewModel::class.java]
    val auraVm = ViewModelProvider(composeRule.activity)[SonvaAuraViewModel::class.java]

    val lifecycleOwner = object : LifecycleOwner {
      val registry = LifecycleRegistry(this).apply {
        currentState = Lifecycle.State.RESUMED
      }
      override val lifecycle: Lifecycle get() = registry
    }

    composeRule.runOnUiThread {
      VideoPlaybackEngine.openAndPlay(app, sampleVideo1, listOf(sampleVideo1), isHiddenVault = false)
      playerVm.setVideoBackgroundPlay(true, allowService = true)
    }
    Shadows.shadowOf(app.mainLooper).idle()
    assertTrue(VideoPlaybackEngine.state.value.backgroundPlayEnabled)
    assertTrue(VideoPlaybackEngine.player?.playWhenReady == true)

    composeRule.setContent {
      CompositionLocalProvider(LocalLifecycleOwner provides lifecycleOwner) {
        SonvaApp(
          libraryVm = libraryVm,
          playerVm = playerVm,
          auraVm = auraVm,
          testStartDestination = VideoPlayerRoute(sampleVideo1.id, fromHiddenVault = false),
        )
      }
    }
    composeRule.waitForIdle()

    composeRule.runOnUiThread {
      lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
      lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
    }
    Shadows.shadowOf(app.mainLooper).idle()

    assertEquals(sampleVideo1.id, VideoPlaybackEngine.state.value.currentVideo?.id)
    assertTrue(
      "Normal non-hidden background video must remain playing across ON_STOP",
      VideoPlaybackEngine.player?.playWhenReady == true,
    )
    assertTrue(VideoPlaybackEngine.state.value.backgroundPlayEnabled)
  }

  @Test
  fun `VideoPlaybackEngine and VideoPlaybackService keep live session across rapid normal-hidden-normal transitions and stale onDestroy`() {
    installTestRepo("rapid_bg_session_transition_test")
    runBlocking {
      VideoPlaybackEngine.hydrateAndAwaitForTesting(app)
    }

    // 1. Normal video with background playback enabled -> start service1
    composeRule.runOnUiThread {
      VideoPlaybackEngine.openAndPlay(app, sampleVideo1, listOf(sampleVideo1), isHiddenVault = false)
      VideoPlaybackEngine.setBackgroundPlayEnabled(true, allowService = true)
    }
    Shadows.shadowOf(app.mainLooper).idle()

    val service1 = Robolectric.buildService(VideoPlaybackService::class.java).create().startCommand(0, 0)
    Shadows.shadowOf(app.mainLooper).idle()
    val session1 = VideoPlaybackEngine.mediaSession
    assertNotNull(session1)

    // 2. Switch immediately to Hidden Vault video -> releases background session & clears engine reference
    composeRule.runOnUiThread {
      VideoPlaybackEngine.openAndPlay(app, sampleVideo2, listOf(sampleVideo2), isHiddenVault = true)
    }
    Shadows.shadowOf(app.mainLooper).idle()
    assertNull(VideoPlaybackEngine.mediaSession)
    assertFalse(VideoPlaybackEngine.state.value.backgroundPlayEnabled)

    // 3. Immediately return to normal video and re-enable background playback
    composeRule.runOnUiThread {
      VideoPlaybackEngine.openAndPlay(app, sampleVideo1, listOf(sampleVideo1), isHiddenVault = false)
      VideoPlaybackEngine.setBackgroundPlayEnabled(true, allowService = true)
    }
    Shadows.shadowOf(app.mainLooper).idle()

    // 4a. If Android reuses the existing service instance before onDestroy ran, onStartCommand must replace the stale session
    service1.startCommand(0, 1)
    Shadows.shadowOf(app.mainLooper).idle()
    val reusedServiceSession = VideoPlaybackEngine.mediaSession
    assertNotNull(
      "Reused VideoPlaybackService instance must attach a fresh MediaSession after prior release",
      reusedServiceSession,
    )
    assertNotSame(session1, reusedServiceSession)

    // 4b. If a new service2 attaches session2 and then a delayed detachSession/onDestroy fires for stale session1,
    // session2 must NOT be wiped out.
    val service2 = Robolectric.buildService(VideoPlaybackService::class.java).create().startCommand(0, 2)
    Shadows.shadowOf(app.mainLooper).idle()
    val session2 = VideoPlaybackEngine.mediaSession
    assertNotNull(session2)

    VideoPlaybackEngine.detachSession(session1)
    assertSame(
      "Stale detachSession(session1) must not clear newer session2",
      session2,
      VideoPlaybackEngine.mediaSession,
    )

    service1.destroy()
    Shadows.shadowOf(app.mainLooper).idle()
    assertSame(
      "Destroying service1 (which owned reusedServiceSession != session2) must not clear active session2",
      session2,
      VideoPlaybackEngine.mediaSession,
    )

    service2.destroy()
    Shadows.shadowOf(app.mainLooper).idle()
    assertNull(VideoPlaybackEngine.mediaSession)
  }

  @Test
  @Config(qualifiers = "w411dp-h915dp")
  fun `SonvaApp transitions smoothly from expanded morph player to Equalizer without exposing HomeRoute`() {
    installTestRepo("morph_handoff_eq_test")
    val libraryVm = ViewModelProvider(composeRule.activity)[SonvaLibraryViewModel::class.java]
    val playerVm = ViewModelProvider(composeRule.activity)[SonvaPlayerViewModel::class.java]
    val auraVm = ViewModelProvider(composeRule.activity)[SonvaAuraViewModel::class.java]

    composeRule.runOnUiThread {
      MediaEngineHolder.loadQueue(listOf(sampleTrack), QueueSource.ALL_SONGS, 0, autoPlay = false)
    }
    Shadows.shadowOf(app.mainLooper).idle()

    composeRule.setContent {
      SonvaApp(
        libraryVm = libraryVm,
        playerVm = playerVm,
        auraVm = auraVm,
        startAtHomeForTests = true,
      )
    }
    composeRule.waitForIdle()

    // Open expanded player overlay from MiniPlayer on HomeRoute
    composeRule.onNodeWithTag("mini_player_bar").assertIsDisplayed().performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("mini_player_morph_overlay").assertIsDisplayed()
    composeRule.onNodeWithTag("player_eq_button").assertIsDisplayed()

    // Freeze clock right as Equalizer is clicked: overlay must stay mounted while HomeRoute exits quickly (<100ms, no 300ms fadeOut)
    composeRule.mainClock.autoAdvance = false
    composeRule.onNodeWithTag("player_eq_button").performClick()
    var frames = 0
    while (composeRule.onAllNodesWithTag("tab_all_tracks").fetchSemanticsNodes().isNotEmpty() && frames < 8) {
      assertFalse(
        "Player overlay must stay mounted on frame $frames while HomeRoute is still in NavHost",
        composeRule.onAllNodesWithTag("mini_player_morph_overlay").fetchSemanticsNodes().isEmpty(),
      )
      composeRule.mainClock.advanceTimeByFrame()
      Shadows.shadowOf(app.mainLooper).idle()
      frames++
    }

    assertEquals(
      "HomeRoute (All Songs) must exit within immediate handoff frames ($frames frames) without lingering 300ms fadeOut",
      0,
      composeRule.onAllNodesWithTag("tab_all_tracks").fetchSemanticsNodes().size,
    )
    assertFalse(
      "Equalizer screen must be composed underneath the fading player overlay",
      composeRule.onAllNodesWithTag("sonva_audio_screen_root").fetchSemanticsNodes().isEmpty(),
    )
    assertFalse(
      "Player overlay should stay mounted for crossfade handoff instead of snapping away on frame 0",
      composeRule.onAllNodesWithTag("mini_player_morph_overlay").fetchSemanticsNodes().isEmpty(),
    )

    // Let handoff fade complete -> Equalizer and its MiniPlayer are cleanly visible
    composeRule.mainClock.autoAdvance = true
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("sonva_audio_screen_root").assertIsDisplayed()
    composeRule.onNodeWithTag("mini_player_bar").assertIsDisplayed()
    assertEquals(
      0,
      composeRule.onAllNodesWithTag("mini_player_morph_overlay").fetchSemanticsNodes().size,
    )
  }

  @Test
  @Config(qualifiers = "w411dp-h915dp")
  fun `SonvaApp transitions smoothly from expanded morph player to AudioCutter without exposing HomeRoute`() {
    installTestRepo("morph_handoff_cutter_test")
    val libraryVm = ViewModelProvider(composeRule.activity)[SonvaLibraryViewModel::class.java]
    val playerVm = ViewModelProvider(composeRule.activity)[SonvaPlayerViewModel::class.java]
    val auraVm = ViewModelProvider(composeRule.activity)[SonvaAuraViewModel::class.java]

    composeRule.runOnUiThread {
      MediaEngineHolder.loadQueue(listOf(sampleTrack), QueueSource.ALL_SONGS, 0, autoPlay = false)
    }
    Shadows.shadowOf(app.mainLooper).idle()

    composeRule.setContent {
      SonvaApp(
        libraryVm = libraryVm,
        playerVm = playerVm,
        auraVm = auraVm,
        startAtHomeForTests = true,
      )
    }
    composeRule.waitForIdle()

    composeRule.onNodeWithTag("mini_player_bar").assertIsDisplayed().performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("player_cutter_button").assertIsDisplayed()

    composeRule.mainClock.autoAdvance = false
    composeRule.onNodeWithTag("player_cutter_button").performClick()
    var frames = 0
    while (composeRule.onAllNodesWithTag("tab_all_tracks").fetchSemanticsNodes().isNotEmpty() && frames < 8) {
      assertFalse(
        "Player overlay must remain mounted on frame $frames while HomeRoute exits into AudioCutter",
        composeRule.onAllNodesWithTag("mini_player_morph_overlay").fetchSemanticsNodes().isEmpty(),
      )
      composeRule.mainClock.advanceTimeByFrame()
      Shadows.shadowOf(app.mainLooper).idle()
      frames++
    }

    assertEquals(
      "HomeRoute must exit within immediate handoff frames ($frames frames) when opening AudioCutter",
      0,
      composeRule.onAllNodesWithTag("tab_all_tracks").fetchSemanticsNodes().size,
    )
    assertFalse(
      "Player overlay should remain mounted for crossfade into AudioCutter",
      composeRule.onAllNodesWithTag("mini_player_morph_overlay").fetchSemanticsNodes().isEmpty(),
    )

    composeRule.mainClock.autoAdvance = true
    composeRule.waitForIdle()
    assertEquals(
      0,
      composeRule.onAllNodesWithTag("mini_player_morph_overlay").fetchSemanticsNodes().size,
    )
  }

  @Test
  @Config(qualifiers = "w411dp-h915dp")
  fun `SonvaApp keeps Hidden Vault unlocked during exit transition and locks once disposed`() {
    VideoLibraryController.defaultSealerForTesting = object : KeystoreSealer {
      override fun seal(plaintext: ByteArray): SealedEnvelope = SealedEnvelope(
        formatVersion = HiddenVaultCrypto.FORMAT_VERSION,
        ivBase64 = Base64.encodeToString(byteArrayOf(1, 2, 3, 4), Base64.NO_WRAP),
        ciphertextBase64 = Base64.encodeToString(plaintext.reversedArray(), Base64.NO_WRAP),
      )

      override fun unseal(envelope: SealedEnvelope): ByteArray =
        Base64.decode(envelope.ciphertextBase64, Base64.NO_WRAP).reversedArray()

      override fun deleteKey() {}
    }

    installTestRepo("hidden_vault_exit_transition_test")
    val libraryVm = ViewModelProvider(composeRule.activity)[SonvaLibraryViewModel::class.java]
    val playerVm = ViewModelProvider(composeRule.activity)[SonvaPlayerViewModel::class.java]
    val auraVm = ViewModelProvider(composeRule.activity)[SonvaAuraViewModel::class.java]

    runBlocking {
      assertTrue(libraryVm.videoController.setupPin("123456"))
    }
    val authDeadline = System.currentTimeMillis() + 2_000L
    while (System.currentTimeMillis() < authDeadline && !libraryVm.videoController.vaultLockState.value.isPinConfigured) {
      Shadows.shadowOf(app.mainLooper).idle()
      Thread.sleep(10L)
    }
    if (!libraryVm.videoController.vaultLockState.value.isUnlocked) {
      runBlocking {
        libraryVm.videoController.verifyPin("123456")
      }
      Shadows.shadowOf(app.mainLooper).idle()
    }
    assertTrue(libraryVm.videoController.vaultLockState.value.isUnlocked)

    composeRule.setContent {
      SonvaApp(
        libraryVm = libraryVm,
        playerVm = playerVm,
        auraVm = auraVm,
        startAtHomeForTests = true,
      )
    }
    composeRule.waitForIdle()

    // Navigate to HiddenVideosRoute from Home -> Videos -> sort/manage -> Hidden Videos
    composeRule.onNodeWithTag("tab_videos").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("video_sort_manage_button").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("video_menu_hidden_videos").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("hidden_videos_screen").assertIsDisplayed()
    assertEquals(0, composeRule.onAllNodesWithTag("vault_pin_card").fetchSemanticsNodes().size)

    // Pop back: during the fade-out transition, PIN gate must NOT flash inside HiddenVideosScreen
    composeRule.mainClock.autoAdvance = false
    composeRule.runOnUiThread {
      composeRule.activity.onBackPressedDispatcher.onBackPressed()
    }
    repeat(2) {
      composeRule.mainClock.advanceTimeByFrame()
      Shadows.shadowOf(app.mainLooper).idle()
    }
    assertEquals(
      "PIN gate must NOT flash while HiddenVideosScreen is still fading out",
      0,
      composeRule.onAllNodesWithTag("vault_pin_card").fetchSemanticsNodes().size,
    )

    // Once exit transition completes and HiddenVideosRoute disposes, vault must lock automatically
    composeRule.mainClock.autoAdvance = true
    composeRule.waitForIdle()
    assertFalse(
      "Vault must be locked after HiddenVideosRoute finishes exiting",
      libraryVm.videoController.vaultLockState.value.isUnlocked,
    )
    composeRule.onNodeWithTag("tab_videos").assertIsDisplayed()
  }

  @Test
  @Config(qualifiers = "w411dp-h915dp")
  fun `SonvaApp pauses VideoPlayerRoute on back without tearing down session until exit fade disposes`() {
    installTestRepo("video_exit_transition_test")
    val videoFile = tempFolder.newFile("sample_clip.mp4")
    val videoItem = sampleVideo1.copy(uri = Uri.fromFile(videoFile).toString())

    val libraryVm = ViewModelProvider(composeRule.activity)[SonvaLibraryViewModel::class.java]
    val playerVm = ViewModelProvider(composeRule.activity)[SonvaPlayerViewModel::class.java]
    val auraVm = ViewModelProvider(composeRule.activity)[SonvaAuraViewModel::class.java]
    lateinit var navController: NavHostController

    composeRule.runOnUiThread {
      VideoPlaybackEngine.openAndPlay(app, videoItem, listOf(videoItem), isHiddenVault = false)
    }
    Shadows.shadowOf(app.mainLooper).idle()
    assertNotNull(VideoPlaybackEngine.state.value.currentVideo)

    composeRule.setContent {
      navController = rememberNavController()
      SonvaApp(
        libraryVm = libraryVm,
        playerVm = playerVm,
        auraVm = auraVm,
        startAtHomeForTests = true,
        navController = navController,
      )
    }
    composeRule.waitForIdle()

    composeRule.runOnUiThread {
      navController.navigate(VideoPlayerRoute(videoItem.id, fromHiddenVault = false))
    }
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("video_player_root").assertIsDisplayed()
    assertEquals(0, composeRule.onAllNodesWithTag("video_empty_state").fetchSemanticsNodes().size)

    // Press Back inside VideoPlayerScreen: pauses immediately, keeps session alive during 120ms exit fade
    composeRule.mainClock.autoAdvance = false
    composeRule.onNodeWithTag("video_back_button").performClick()
    repeat(2) {
      composeRule.mainClock.advanceTimeByFrame()
      Shadows.shadowOf(app.mainLooper).idle()
    }
    assertFalse(
      "Video playback must pause immediately on back",
      VideoPlaybackEngine.state.value.playing,
    )
    assertNotNull(
      "Video session must remain intact during VideoPlayerRoute fade-out so player surface does not tear down early",
      VideoPlaybackEngine.state.value.currentVideo,
    )
    assertEquals(
      "video_empty_state must NOT flash while VideoPlayerScreen is fading out",
      0,
      composeRule.onAllNodesWithTag("video_empty_state").fetchSemanticsNodes().size,
    )

    // Complete exit transition -> VideoPlayerRoute disposes and tears down non-background session cleanly
    composeRule.mainClock.autoAdvance = true
    composeRule.waitForIdle()
    assertNull(
      "Video session must stop once VideoPlayerRoute finishes exiting",
      VideoPlaybackEngine.state.value.currentVideo,
    )
    composeRule.onNodeWithTag("tab_all_tracks").assertIsDisplayed()
  }
}
