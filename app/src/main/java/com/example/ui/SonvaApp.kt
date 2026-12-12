package com.example.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.data.lyrics.LyricsParser
import com.example.data.media.MediaStoreRepository
import com.example.data.model.AppLanguage
import com.example.data.model.QueueSource
import com.example.data.model.SonvaThemeMode
import com.example.data.model.VideoItem
import com.example.data.preferences.StartupDestination
import com.example.playback.QueueReorderResolver
import com.example.playback.VideoPlaybackEngine
import com.example.playback.events.SonvaDomainEvent
import com.example.playback.events.SonvaEventBus
import com.example.ui.components.AppBackgroundLayer
import com.example.ui.components.LocalMiniPlayerMorphState
import com.example.ui.components.SonvaMorphPlayerOverlay
import com.example.ui.components.findActivity
import com.example.ui.components.openAppDetailsSettings
import com.example.ui.components.rememberMiniPlayerMorphState
import com.example.ui.i18n.stringsFor
import com.example.ui.navigation.ArtistDetailRoute
import com.example.ui.navigation.AudioCutterRoute
import com.example.ui.navigation.AuraRoute
import com.example.ui.navigation.BackgroundEditorRoute
import com.example.ui.navigation.EditLyricsRoute
import com.example.ui.navigation.EqualizerRoute
import com.example.ui.navigation.HiddenVideosRoute
import com.example.ui.navigation.HomeRoute
import com.example.ui.navigation.LyricsRoute
import com.example.ui.navigation.MusicPlayerRoute
import com.example.ui.navigation.NotificationsSettingsRoute
import com.example.ui.navigation.PlaylistDetailRoute
import com.example.ui.navigation.SettingsRoute
import com.example.ui.navigation.SplashRoute
import com.example.ui.navigation.VideoPlayerRoute
import com.example.ui.navigation.VideoRouteNavigationDecision
import com.example.ui.navigation.WelcomeRoute
import com.example.ui.navigation.evaluateVideoRouteNavigation
import com.example.ui.navigation.navigateSingleTopRoute
import com.example.ui.navigation.resolveAppRequestedOrientationOrNull
import com.example.ui.navigation.resolveVideoForPlayerRoute
import com.example.ui.screens.ArtistDetailScreen
import com.example.ui.screens.AudioCutterScreen
import com.example.ui.screens.AuraProfileScreen
import com.example.ui.screens.BackgroundEditorScreen
import com.example.ui.sonva.SonvaAudioScreen
import com.example.ui.screens.EditLyricsScreen
import com.example.ui.screens.FlagSecureEffect
import com.example.ui.screens.HiddenVideosScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.LyricsScreen
import com.example.ui.screens.MusicPlayerScreen
import com.example.ui.screens.NotificationsSettingsScreen
import com.example.ui.screens.PlaylistDetailScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SplashScreen
import com.example.ui.screens.VideoPlayerScreen
import com.example.ui.screens.WelcomeScreen
import com.example.ui.theme.SonvaTheme
import com.example.ui.viewmodel.CustomOrderCommitResult
import com.example.ui.viewmodel.SonvaAuraViewModel
import com.example.ui.viewmodel.SonvaLibraryViewModel
import com.example.ui.viewmodel.SonvaPlayerViewModel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

@Composable
fun SonvaApp(
  libraryVm: SonvaLibraryViewModel = viewModel(),
  playerVm: SonvaPlayerViewModel = viewModel(),
  auraVm: SonvaAuraViewModel = viewModel(),
  startAtHomeForTests: Boolean = false,
  testStartDestination: Any? = null,
  navController: androidx.navigation.NavHostController = rememberNavController(),
) {
  val scope = rememberCoroutineScope()

  val themeMode by libraryVm.themeMode.collectAsStateWithLifecycle()
  val language by libraryVm.language.collectAsStateWithLifecycle()
  val bgSettings by libraryVm.backgroundSettings.collectAsStateWithLifecycle()
  val userName by libraryVm.userName.collectAsStateWithLifecycle()
  val startupDecision by libraryVm.startupDecision.collectAsStateWithLifecycle()
  val welcomeShown by libraryVm.welcomeShown.collectAsStateWithLifecycle()
  val allTracks by libraryVm.audioTracks.collectAsStateWithLifecycle()
  val filteredTracks by libraryVm.filteredSortedTracks.collectAsStateWithLifecycle()
  val artists by libraryVm.artistsGrouped.collectAsStateWithLifecycle()
  val customPlaylists by libraryVm.customPlaylists.collectAsStateWithLifecycle()
  val favoriteIds by libraryVm.favoriteIds.collectAsStateWithLifecycle()
  val lyricsAvailableIds by libraryVm.lyricsAvailableTrackIds.collectAsStateWithLifecycle()
  val favoriteTracks by libraryVm.favoriteTracksState.collectAsStateWithLifecycle()
  val mostPlayedTracks by libraryVm.mostPlayedTracksState.collectAsStateWithLifecycle()
  val recentlyPlayedTracks by libraryVm.recentlyPlayedTracksState.collectAsStateWithLifecycle()
  val videos by libraryVm.filteredVideos.collectAsStateWithLifecycle()
  val audioQuery by libraryVm.audioQuery.collectAsStateWithLifecycle()
  val videoQuery by libraryVm.videoQuery.collectAsStateWithLifecycle()
  val sortOrder by libraryVm.sortOrder.collectAsStateWithLifecycle()
  val hasPermission by libraryVm.hasMediaPermissions.collectAsStateWithLifecycle()
  val videoAccessState by libraryVm.videoAccessState.collectAsStateWithLifecycle()
  val hiddenVideos by libraryVm.hiddenVideos.collectAsStateWithLifecycle()
  val hiddenVideoQuery by libraryVm.hiddenVideoQuery.collectAsStateWithLifecycle()
  val hiddenVideoViewMode by libraryVm.hiddenVideoViewMode.collectAsStateWithLifecycle()
  val hiddenVideoSortSpec by libraryVm.hiddenVideoSortSpec.collectAsStateWithLifecycle()
  val hiddenVideoReorderHintShown by libraryVm.hiddenVideoReorderHintShown.collectAsStateWithLifecycle()
  val ambiguousVideoMatches by libraryVm.ambiguousVideoMatches.collectAsStateWithLifecycle()
  val videoViewMode by libraryVm.videoViewMode.collectAsStateWithLifecycle()
  val videoSortSpec by libraryVm.videoSortSpec.collectAsStateWithLifecycle()
  val videoReorderHintShown by libraryVm.videoReorderHintShown.collectAsStateWithLifecycle()
  val videoSelectionMode by libraryVm.videoSelectionMode.collectAsStateWithLifecycle()
  val selectedVideoUris by libraryVm.selectedVideoUris.collectAsStateWithLifecycle()
  val hiddenSelectionMode by libraryVm.hiddenSelectionMode.collectAsStateWithLifecycle()
  val selectedHiddenUris by libraryVm.selectedHiddenUris.collectAsStateWithLifecycle()
  val vaultLockState by libraryVm.vaultLockState.collectAsStateWithLifecycle()
  val prepState by libraryVm.prepState.collectAsStateWithLifecycle()
  val notifSettings by libraryVm.notificationSettings.collectAsStateWithLifecycle()
  val reorderHintShown by libraryVm.reorderHintShown.collectAsStateWithLifecycle()
  val profileAvatarPath by libraryVm.profileAvatarPath.collectAsStateWithLifecycle()
  val minAudioDurationSec by libraryVm.minAudioDurationSec.collectAsStateWithLifecycle()
  val playbackBehaviorLoaded by libraryVm.playbackBehaviorLoaded.collectAsStateWithLifecycle()
  val playbackBehavior by libraryVm.playbackBehavior.collectAsStateWithLifecycle()
  val cacheStats by libraryVm.cacheStats.collectAsStateWithLifecycle()

  val playbackState by playerVm.playbackState.collectAsStateWithLifecycle()
  val visualizerFrame by playerVm.visualizerFrame.collectAsStateWithLifecycle()
  val visualizerNeedsMic by playerVm.visualizerNeedsMic.collectAsStateWithLifecycle()
  val videoState by playerVm.videoState.collectAsStateWithLifecycle()
  val eqState by playerVm.equalizerState.collectAsStateWithLifecycle()
  val lyricsState by playerVm.lyricsState.collectAsStateWithLifecycle()
  val visualizerStyle by playerVm.visualizerStyle.collectAsStateWithLifecycle()
  val canvasSettings by playerVm.canvasSettings.collectAsStateWithLifecycle()

  val auraLearningEnabled by auraVm.learningEnabled.collectAsStateWithLifecycle()
  val auraStats by auraVm.statsSnapshot.collectAsStateWithLifecycle()
  val auraSuggestions by auraVm.suggestions.collectAsStateWithLifecycle()
  val auraUnifiedInsights by auraVm.unifiedInsights.collectAsStateWithLifecycle()
  val auraFeedbackKey by auraVm.lastFeedbackKey.collectAsStateWithLifecycle()

  // Live preview overrides during Welcome flow before saving
  var previewLang by remember { mutableStateOf<AppLanguage?>(null) }
  var previewAccent by remember { mutableStateOf<Long?>(null) }
  val appContext = LocalContext.current
  var showPermSettingsDialog by remember { mutableStateOf(false) }

  val mediaPermLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.RequestMultiplePermissions()
  ) { result ->
    libraryVm.refreshMediaPermissionStatus()
    libraryVm.scanAllMedia()
    val requiredPerms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      listOf(Manifest.permission.READ_MEDIA_AUDIO, Manifest.permission.READ_MEDIA_VIDEO)
    } else {
      listOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }
    if (!MediaStoreRepository.hasAudioPermission(appContext)) {
      val act = appContext.findActivity()
      val permanentlyDenied = act != null && requiredPerms.any { perm ->
        result[perm] == false && !ActivityCompat.shouldShowRequestPermissionRationale(act, perm)
      }
      if (permanentlyDenied) {
        showPermSettingsDialog = true
      }
    }
  }

  val videoPermLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.RequestMultiplePermissions()
  ) { result ->
    libraryVm.refreshMediaPermissionStatus()
    libraryVm.syncVideos(forceFullReconcile = true)
    if (!MediaStoreRepository.hasVideoPermission(appContext)) {
      val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_VIDEO
      } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
      }
      val act = appContext.findActivity()
      if (act != null && result[perm] == false &&
        !ActivityCompat.shouldShowRequestPermissionRationale(act, perm)
      ) {
        showPermSettingsDialog = true
      }
    }
  }

  val requestMediaPermissions: () -> Unit = {
    val perms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      arrayOf(
        Manifest.permission.READ_MEDIA_AUDIO,
        Manifest.permission.READ_MEDIA_VIDEO,
        Manifest.permission.POST_NOTIFICATIONS,
      )
    } else {
      arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }
    mediaPermLauncher.launch(perms)
  }

  val requestVideoPermissions: () -> Unit = {
    val perms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      arrayOf(Manifest.permission.READ_MEDIA_VIDEO)
    } else {
      arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }
    videoPermLauncher.launch(perms)
  }

  LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
    val prevAccess = libraryVm.videoAccessState.value
    libraryVm.refreshMediaPermissionStatus()
    if (prevAccess != libraryVm.videoAccessState.value &&
      MediaStoreRepository.hasVideoPermission(appContext)
    ) {
      libraryVm.syncVideos(forceFullReconcile = true)
    }
  }

  LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
    com.example.playback.VideoPlaybackEngine.flushPlaybackPosition(appContext)
    libraryVm.videoController.onActivityStopped()
    val currentEntry = navController.currentBackStackEntry
    val currentHiddenRoute = currentEntry?.destination?.hasRoute<VideoPlayerRoute>() == true &&
      runCatching { currentEntry.toRoute<VideoPlayerRoute>().fromHiddenVault }.getOrDefault(false)
    val isHiddenSession = currentHiddenRoute || com.example.playback.VideoPlaybackEngine.isCurrentSessionHiddenVault()
    if (isHiddenSession && com.example.playback.VideoPlaybackEngine.hasActiveSessionOrPlayer()) {
      playerVm.stopVideoSession()
    }
  }

  val morphState = rememberMiniPlayerMorphState()
  val currentBackStackEntry by navController.currentBackStackEntryAsState()
  val visibleEntries by navController.visibleEntries.collectAsStateWithLifecycle()
  val currentDest = currentBackStackEntry?.destination
  val handoffDestinationSettled = currentBackStackEntry != null &&
    visibleEntries.isNotEmpty() &&
    visibleEntries.all { it.id == currentBackStackEntry?.id }
  val isHomeRoute = currentDest?.hasRoute<HomeRoute>() == true
  val isArtistDetailRoute = currentDest?.hasRoute<ArtistDetailRoute>() == true
  val isPlaylistDetailRoute = currentDest?.hasRoute<PlaylistDetailRoute>() == true
  val isEqualizerRoute = currentDest?.hasRoute<EqualizerRoute>() == true
  val isMusicPlayerRoute = currentDest?.hasRoute<MusicPlayerRoute>() == true
  val isVideoPlayerRoute = currentDest?.hasRoute<VideoPlayerRoute>() == true
  val supportsMiniPlayerMorph = !isMusicPlayerRoute &&
    (isHomeRoute || isArtistDetailRoute || isPlaylistDetailRoute || isEqualizerRoute)
  val isHiddenVaultRoute = currentDest?.hasRoute<HiddenVideosRoute>() == true
  val isHiddenPlayerRoute = remember(currentBackStackEntry) {
    if (currentBackStackEntry?.destination?.hasRoute<VideoPlayerRoute>() == true) {
      runCatching { currentBackStackEntry?.toRoute<VideoPlayerRoute>()?.fromHiddenVault == true }
        .getOrDefault(false)
    } else false
  }

  val isExpandedMusicPlayer = supportsMiniPlayerMorph &&
    !morphState.isHandoffCollapsing &&
    morphState.progress > 0.5f

  LaunchedEffect(morphState.isHandoffCollapsing, handoffDestinationSettled) {
    if (morphState.isHandoffCollapsing && handoffDestinationSettled) {
      morphState.markHandoffDestinationSettled()
    }
  }

  LaunchedEffect(
    supportsMiniPlayerMorph,
    isMusicPlayerRoute,
    isVideoPlayerRoute,
    morphState.isHandoffCollapsing,
  ) {
    if ((!supportsMiniPlayerMorph || isMusicPlayerRoute || isVideoPlayerRoute) &&
      morphState.isActive &&
      !morphState.isHandoffCollapsing
    ) {
      morphState.snapCollapsed()
    }
  }

  LaunchedEffect(auraVm) {
    auraVm.ensureCollectorStarted()
  }

  LaunchedEffect(allTracks) {
    auraVm.updateLibraryTracks(allTracks)
  }

  LaunchedEffect(videos, hiddenVideos) {
    auraVm.updateVideoContext(videos, hiddenVideos.map { it.id }.toSet())
  }

  LaunchedEffect(visualizerStyle, canvasSettings) {
    auraVm.updateCanvasContext(visualizerStyle, canvasSettings)
  }

  LaunchedEffect(currentDest, isHiddenVaultRoute, isHiddenPlayerRoute) {
    // Hidden Vault navigation is strictly excluded from Aura behavioral telemetry
    if (isHiddenVaultRoute || isHiddenPlayerRoute) return@LaunchedEffect
    val routeName = when {
      currentDest?.hasRoute<HomeRoute>() == true -> "home"
      currentDest?.hasRoute<ArtistDetailRoute>() == true -> "artist_detail"
      currentDest?.hasRoute<PlaylistDetailRoute>() == true -> "playlist_detail"
      currentDest?.hasRoute<EqualizerRoute>() == true -> "equalizer"
      currentDest?.hasRoute<MusicPlayerRoute>() == true -> "player"
      currentDest?.hasRoute<LyricsRoute>() == true -> "lyrics"
      currentDest?.hasRoute<AudioCutterRoute>() == true -> "audio_cutter"
      currentDest?.hasRoute<VideoPlayerRoute>() == true -> "video"
      currentDest?.hasRoute<SettingsRoute>() == true -> "settings"
      currentDest?.hasRoute<NotificationsSettingsRoute>() == true -> "echo_settings"
      currentDest?.hasRoute<AuraRoute>() == true -> "aura"
      else -> null
    }
    if (routeName != null) {
      SonvaEventBus.emit(SonvaDomainEvent.ScreenVisited(routeName))
    }
  }

  LaunchedEffect(libraryVm) {
    com.example.playback.VideoPlaybackEngine.ensureHydrated(appContext)
    libraryVm.prefs.playbackBehaviorFlow
      .map { it.rememberPlaybackPosition }
      .distinctUntilChanged()
      .collect { remember ->
        com.example.playback.VideoPlaybackEngine.setRememberPositions(remember, appContext)
      }
  }

  LaunchedEffect(hiddenVideos) {
    val hiddenIds = hiddenVideos.map { it.id }.toSet()
    com.example.playback.VideoPlaybackEngine.markKnownHiddenVideos(hiddenIds, appContext)
  }

  var videoLandscapeOverride by rememberSaveable { mutableStateOf<Boolean?>(null) }
  val entrySnapshot = currentBackStackEntry
  val autoRotateSetting = playbackBehaviorLoaded?.videoAutoRotateFullscreen
  LaunchedEffect(entrySnapshot, isVideoPlayerRoute) {
    if (entrySnapshot != null && !isVideoPlayerRoute) {
      videoLandscapeOverride = null
    }
  }

  LaunchedEffect(
    entrySnapshot,
    isVideoPlayerRoute,
    isMusicPlayerRoute,
    isExpandedMusicPlayer,
    autoRotateSetting,
    videoLandscapeOverride,
  ) {
    if (entrySnapshot == null) return@LaunchedEffect
    val act = appContext.findActivity() ?: return@LaunchedEffect
    val desiredOrientation = resolveAppRequestedOrientationOrNull(
      isVideoPlayerRoute = isVideoPlayerRoute,
      videoAutoRotateFullscreen = autoRotateSetting,
      videoLandscapeOverride = videoLandscapeOverride,
      isMusicPlayerRoute = isMusicPlayerRoute,
      isExpandedMusicPlayer = isExpandedMusicPlayer,
    ) ?: return@LaunchedEffect
    if (act.requestedOrientation != desiredOrientation) {
      act.requestedOrientation = desiredOrientation
    }
  }

  val navigateSingleTop: (Any, Boolean) -> Unit = { route, alreadyOnRoute ->
    if (morphState.isActive) {
      if (alreadyOnRoute) {
        morphState.collapse()
      } else if (!morphState.isHandoffCollapsing) {
        morphState.handoffToRoute()
      }
    }
    navigateSingleTopRoute(
      navController = navController,
      route = route,
      alreadyOnRoute = alreadyOnRoute,
    )
  }

  val openVideoPlayer: (VideoItem, List<VideoItem>, Boolean) -> Unit = { video, queue, fromHiddenVault ->
    when (evaluateVideoRouteNavigation(navController.currentBackStackEntry, video.id, fromHiddenVault)) {
      VideoRouteNavigationDecision.IgnoreDuplicate -> Unit
      VideoRouteNavigationDecision.Push -> {
        if (morphState.isActive && !morphState.isHandoffCollapsing) {
          morphState.handoffToRoute()
        }
        videoLandscapeOverride = null
        if (fromHiddenVault) {
          libraryVm.videoController.markNavigatingToHiddenPlayer()
          playerVm.setVideoBackgroundPlay(false, allowService = false)
        }
        playerVm.openVideo(
          video = video,
          queue = queue,
          isHiddenVault = fromHiddenVault,
        )
        navController.navigate(VideoPlayerRoute(video.id, fromHiddenVault = fromHiddenVault)) {
          launchSingleTop = true
        }
      }
      VideoRouteNavigationDecision.ReplaceExisting -> {
        if (morphState.isActive && !morphState.isHandoffCollapsing) {
          morphState.handoffToRoute()
        }
        videoLandscapeOverride = null
        if (fromHiddenVault) {
          libraryVm.videoController.markNavigatingToHiddenPlayer()
          playerVm.setVideoBackgroundPlay(false, allowService = false)
        }
        playerVm.openVideo(
          video = video,
          queue = queue,
          isHiddenVault = fromHiddenVault,
        )
        navController.navigate(VideoPlayerRoute(video.id, fromHiddenVault = fromHiddenVault)) {
          popUpTo<VideoPlayerRoute> { inclusive = true }
          launchSingleTop = true
        }
      }
    }
  }

  FlagSecureEffect(
    enabled = isHiddenVaultRoute || isHiddenPlayerRoute,
    manageStandalone = true,
  )

  var wasOnHiddenVault by remember { mutableStateOf(false) }
  var wasOnHiddenPlayer by remember { mutableStateOf(false) }
  LaunchedEffect(isHiddenVaultRoute, isHiddenPlayerRoute) {
    when {
      isHiddenVaultRoute -> {
        if (wasOnHiddenPlayer) {
          libraryVm.videoController.onReturnedFromHiddenPlayer()
        }
        wasOnHiddenVault = true
        wasOnHiddenPlayer = false
      }
      isHiddenPlayerRoute -> {
        wasOnHiddenPlayer = true
      }
      else -> {
        if (wasOnHiddenPlayer) {
          libraryVm.videoController.onReturnedFromHiddenPlayer()
          libraryVm.videoController.onLeftHiddenVideosRoute()
        }
        wasOnHiddenVault = false
        wasOnHiddenPlayer = false
      }
    }
  }

  val activeLanguage = previewLang ?: language
  val activeAccent = previewAccent ?: bgSettings.accentColorArgb

  SonvaTheme(
    themeMode = themeMode,
    accentColorArgb = activeAccent,
    language = activeLanguage,
  ) {
    val dialogStrings = stringsFor(activeLanguage)
    if (showPermSettingsDialog) {
      AlertDialog(
        onDismissRequest = { showPermSettingsDialog = false },
        title = { Text(dialogStrings.permissionNeededTitle) },
        text = { Text(dialogStrings.openAppSettingsHint) },
        confirmButton = {
          TextButton(onClick = {
            showPermSettingsDialog = false
            appContext.openAppDetailsSettings(dialogStrings.actionUnavailableMsg)
          }) {
            Text(dialogStrings.openSettings)
          }
        },
        dismissButton = {
          TextButton(onClick = { showPermSettingsDialog = false }) {
            Text(dialogStrings.cancel)
          }
        },
      )
    }
    CompositionLocalProvider(LocalMiniPlayerMorphState provides morphState) {
    Box(modifier = Modifier.fillMaxSize()) {
      AppBackgroundLayer(
        themeMode = themeMode,
        backgroundSettings = bgSettings,
      )

      val resolvedStartDestination: Any? = when {
        testStartDestination != null -> testStartDestination
        startAtHomeForTests -> HomeRoute
        else -> when (startupDecision?.destination) {
          StartupDestination.SPLASH -> SplashRoute
          StartupDestination.WELCOME -> WelcomeRoute
          StartupDestination.HOME -> HomeRoute
          null -> null
        }
      }
      var lockedStartDestination by remember(startAtHomeForTests, testStartDestination) {
        mutableStateOf<Any?>(testStartDestination ?: if (startAtHomeForTests) HomeRoute else null)
      }
      if (lockedStartDestination == null && resolvedStartDestination != null) {
        lockedStartDestination = resolvedStartDestination
      }

      val initialRoute = lockedStartDestination
      if (initialRoute != null) {
        val navFadeProgress = when {
          morphState.isHandoffCollapsing && !handoffDestinationSettled -> 1f
          supportsMiniPlayerMorph && !morphState.isHandoffCollapsing -> morphState.progress.coerceIn(0f, 1f)
          else -> 0f
        }
        NavHost(
          navController = navController,
          startDestination = initialRoute,
          enterTransition = {
            if (morphState.isHandoffCollapsing) EnterTransition.None else fadeIn()
          },
          exitTransition = {
            if (morphState.isHandoffCollapsing) ExitTransition.None else fadeOut()
          },
          popEnterTransition = { fadeIn() },
          popExitTransition = { fadeOut() },
          modifier = Modifier.graphicsLayer {
            val fadeAlpha = (1f - (navFadeProgress / 0.48f)).coerceIn(0f, 1f)
            val pushScale = 1f - 0.03f * (navFadeProgress / 0.62f).coerceIn(0f, 1f)
            alpha = fadeAlpha
            scaleX = pushScale
            scaleY = pushScale
          },
        ) {
          composable<SplashRoute> {
            SplashScreen(
              hasMediaPermission = hasPermission,
              welcomeShown = welcomeShown || (startupDecision?.welcomeShown == true),
              prepState = prepState,
            onPermissionResult = {
              libraryVm.refreshMediaPermissionStatus()
              libraryVm.scanAllMedia()
            },
            onNavigateNext = { goToWelcome ->
              val dest: Any = if (goToWelcome) WelcomeRoute else HomeRoute
              navController.navigate(dest) {
                popUpTo<SplashRoute> { inclusive = true }
              }
            },
          )
        }

        composable<WelcomeRoute> {
          WelcomeScreen(
            initialLanguage = activeLanguage,
            initialName = userName,
            initialAccentArgb = activeAccent,
            prepState = prepState,
            onLanguagePreviewChange = { previewLang = it },
            onAccentPreviewChange = { previewAccent = it },
            onComplete = { name, chosenLang, chosenAccent ->
              scope.launch {
                libraryVm.prefs.setWelcomeCompleted(name, chosenLang, chosenAccent)
                previewLang = null
                previewAccent = null
                navController.navigate(HomeRoute) {
                  popUpTo<WelcomeRoute> { inclusive = true }
                }
              }
            },
          )
        }

        composable<HomeRoute> {
          HomeScreen(
            userName = userName,
            allTracks = allTracks,
            filteredTracks = filteredTracks,
            artists = artists,
            customPlaylists = customPlaylists,
            favoriteIds = favoriteIds,
            lyricsAvailableIds = lyricsAvailableIds,
            favoriteTracks = favoriteTracks,
            mostPlayedTracks = mostPlayedTracks,
            recentlyPlayedTracks = recentlyPlayedTracks,
            videos = videos,
            audioQuery = audioQuery,
            videoQuery = videoQuery,
            sortOrder = sortOrder,
            hasMediaPermission = hasPermission,
            playbackState = playbackState,
            onGrantPermission = requestMediaPermissions,
            onAudioQueryChange = libraryVm::setAudioQuery,
            onVideoQueryChange = libraryVm::setVideoQuery,
            onSortOrderChange = libraryVm::setSortOrder,
            onMoveTrack = libraryVm::moveTrackInDefaultOrder,
            reorderHintShown = reorderHintShown,
            onMarkReorderHintShown = libraryVm::markReorderHintShown,
            onMoveTrackOptimistically = libraryVm::moveTrackOptimistically,
            onCancelReorder = libraryVm::cancelOptimisticReorder,
            onCommitReorder = { movedTrackId, finalOrderedIds ->
              commitReorderAndSync(
                movedTrackId = movedTrackId,
                finalOrderedIds = finalOrderedIds,
                commit = libraryVm::commitCustomOrder,
                cancelOptimistic = libraryVm::cancelOptimisticReorder,
                syncPlayback = { id, ordered -> playerVm.syncLibraryTrackMove(id, ordered) },
              )
            },
            onPlayQueue = { tracks, startIndex ->
              val source = QueueReorderResolver.resolveLibraryQueueSource(sortOrder, audioQuery)
              playerVm.playQueue(tracks, startIndex, source)
            },
            onShuffleAll = { tracks ->
              val source = QueueReorderResolver.resolveLibraryQueueSource(sortOrder, audioQuery)
              playerVm.playShuffled(tracks, source)
            },
            onPlayQueueWithSource = { tracks, startIndex, source ->
              playerVm.playQueue(tracks, startIndex, source)
            },
            onPlayAllFromLibrary = { tracks, source ->
              playerVm.playAllFromLibrary(tracks, source)
            },
            onShuffleAllWithSource = { tracks, source ->
              playerVm.playShuffled(tracks, source)
            },
            onPlayNext = playerVm::playNext,
            onToggleFavorite = playerVm::toggleFavoriteById,
            onCreatePlaylist = libraryVm::createPlaylist,
            onRenamePlaylist = libraryVm::renamePlaylist,
            onDeletePlaylist = libraryVm::deletePlaylist,
            onAddTrackToPlaylist = libraryVm::addTrackToPlaylist,
            onAddTracksToPlaylist = libraryVm::addTracksToPlaylist,
            onOpenArtist = { artistName ->
              navigateSingleTop(ArtistDetailRoute(artistName), false)
            },
            onOpenPlaylist = { name, isSmart ->
              SonvaEventBus.emit(
                SonvaDomainEvent.PlaylistInteraction(
                  action = "open",
                  playlistName = name,
                  isSmart = isSmart,
                  trackCount = customPlaylists.firstOrNull { it.name == name }?.tracks?.size ?: 0,
                )
              )
              navigateSingleTop(PlaylistDetailRoute(name, isSmart), false)
            },
            onOpenVideo = { video ->
              openVideoPlayer(video, videos, false)
            },
            onOpenFullPlayer = { morphState.expand() },
            onOpenLyrics = { id -> navigateSingleTop(LyricsRoute(id), false) },
            onOpenEqualizer = { navigateSingleTop(EqualizerRoute, isEqualizerRoute) },
            onOpenCutter = { id -> navigateSingleTop(AudioCutterRoute(id), false) },
            onOpenSettings = { navigateSingleTop(SettingsRoute, currentDest?.hasRoute<SettingsRoute>() == true) },
            onMiniPlayPause = playerVm::togglePlayPause,
            onMiniNext = playerVm::next,
            onMiniPrevious = playerVm::previous,
            videoAccessState = videoAccessState,
            videoViewMode = videoViewMode,
            videoSortSpec = videoSortSpec,
            videoReorderHintShown = videoReorderHintShown,
            videoSelectionMode = videoSelectionMode,
            selectedVideoUris = selectedVideoUris,
            ambiguousVideoMatches = ambiguousVideoMatches,
            onGrantVideoPermission = requestVideoPermissions,
            onCycleVideoViewMode = libraryVm::cycleVideoViewMode,
            onSelectVideoSortField = libraryVm::selectVideoSortField,
            onMarkVideoReorderHintShown = libraryVm::markVideoReorderHintShown,
            onMoveVideoOptimistically = libraryVm::moveVideoOptimistically,
            onCancelVideoReorder = libraryVm::cancelVideoReorder,
            onCommitVideoOrder = libraryVm::commitVideoManualOrder,
            onEnterVideoSelectionMode = libraryVm::enterVideoSelectionMode,
            onExitVideoSelectionMode = libraryVm::exitVideoSelectionMode,
            onToggleVideoSelection = libraryVm::toggleVideoSelection,
            onSelectAllVisibleVideos = libraryVm::selectAllVisibleVideos,
            onHideSelectedVideos = libraryVm::hideSelectedVideos,
            onExcludeSelectedVideos = libraryVm::excludeSelectedVideosFromApp,
            onOpenHiddenVideos = { navigateSingleTop(HiddenVideosRoute, isHiddenVaultRoute) },
            onResolveAmbiguousVideoMatch = libraryVm::resolveAmbiguousVideoMatch,
            auraSuggestions = auraSuggestions,
            onAcceptAuraSuggestion = { suggestion ->
              auraVm.acceptSuggestion(
                suggestion = suggestion,
                onOpenArtist = { artistName ->
                  navigateSingleTop(ArtistDetailRoute(artistName), false)
                },
              )
            },
            onDismissAuraSuggestion = auraVm::dismissSuggestion,
            onOpenAuraProfile = { navigateSingleTop(AuraRoute, currentDest?.hasRoute<AuraRoute>() == true) },
            auraHomeInsight = auraUnifiedInsights.homeInsight,
            auraVideoRecommendations = auraUnifiedInsights.videoRecommendations,
            onAcceptAuraVideo = { video ->
              auraVm.recordDomainRecommendationAccepted("video_pick_${video.id}", "VIDEO_PICK")
              openVideoPlayer(video, videos, false)
            },
            onDismissAuraVideo = { key -> auraVm.dismissSuggestion(key, "VIDEO_PICK") },
            onTabVisited = { tabIdx ->
              val tabRoute = when (tabIdx) {
                0 -> "home_videos"
                1 -> "home_songs"
                2 -> "home_artists"
                else -> "home_playlists"
              }
              SonvaEventBus.emit(SonvaDomainEvent.ScreenVisited(tabRoute))
            },
          )
        }

        composable<ArtistDetailRoute> { entry ->
          val route = entry.toRoute<ArtistDetailRoute>()
          val artistTracks = artists.firstOrNull { it.first == route.artistName }?.second.orEmpty()
          ArtistDetailScreen(
            artistName = route.artistName,
            tracks = artistTracks,
            favoriteIds = favoriteIds,
            lyricsAvailableIds = lyricsAvailableIds,
            customPlaylistNames = customPlaylists.map { it.name },
            playbackState = playbackState,
            onBack = { navController.popBackStack() },
            onPlayQueue = { tracks, startIndex ->
              playerVm.playQueue(tracks, startIndex, QueueSource.ARTIST)
            },
            onShuffleAll = { tracks ->
              playerVm.playShuffled(tracks, QueueSource.ARTIST)
            },
            onToggleFavorite = playerVm::toggleFavoriteById,
            onAddTrackToPlaylist = libraryVm::addTrackToPlaylist,
            onCreatePlaylist = libraryVm::createPlaylist,
            onOpenLyrics = { id -> navigateSingleTop(LyricsRoute(id), false) },
            onOpenEqualizer = { navigateSingleTop(EqualizerRoute, isEqualizerRoute) },
            onOpenCutter = { id -> navigateSingleTop(AudioCutterRoute(id), false) },
            onOpenPlayer = { morphState.expand() },
            onMiniPlayPause = playerVm::togglePlayPause,
            onMiniNext = playerVm::next,
            onMiniPrevious = playerVm::previous,
            onPlayNext = playerVm::playNext,
          )
        }

        composable<PlaylistDetailRoute> { entry ->
          val route = entry.toRoute<PlaylistDetailRoute>()
          val listTracks = when {
            route.isSmart && route.playlistName == "smart_favorites" -> favoriteTracks
            route.isSmart && route.playlistName == "smart_most_played" -> mostPlayedTracks
            route.isSmart && route.playlistName == "smart_recently_played" -> recentlyPlayedTracks
            else -> customPlaylists.firstOrNull { it.name == route.playlistName }?.tracks.orEmpty()
          }
          val playlistSource = resolvePlaylistQueueSource(route.isSmart)
          PlaylistDetailScreen(
            playlistKeyOrName = route.playlistName,
            isSmart = route.isSmart,
            tracks = listTracks,
            favoriteIds = favoriteIds,
            lyricsAvailableIds = lyricsAvailableIds,
            playbackState = playbackState,
            customPlaylistNames = customPlaylists.map { it.name },
            onBack = { navController.popBackStack() },
            onPlayQueue = { tracks, startIndex ->
              playerVm.playQueue(tracks, startIndex, playlistSource)
            },
            onShuffleAll = { tracks ->
              playerVm.playShuffled(tracks, playlistSource)
            },
            onToggleFavorite = playerVm::toggleFavoriteById,
            onAddTrackToPlaylist = libraryVm::addTrackToPlaylist,
            onCreatePlaylist = libraryVm::createPlaylist,
            onRemoveFromPlaylist = { trackId ->
              libraryVm.removeTrackFromPlaylist(route.playlistName, trackId)
            },
            onOpenLyrics = { id -> navigateSingleTop(LyricsRoute(id), false) },
            onOpenEqualizer = { navigateSingleTop(EqualizerRoute, isEqualizerRoute) },
            onOpenCutter = { id -> navigateSingleTop(AudioCutterRoute(id), false) },
            onOpenPlayer = { morphState.expand() },
            onMiniPlayPause = playerVm::togglePlayPause,
            onMiniNext = playerVm::next,
            onMiniPrevious = playerVm::previous,
            onPlayNext = playerVm::playNext,
          )
        }

        composable<MusicPlayerRoute> {
          MusicPlayerScreen(
            playbackState = playbackState,
            lyricsState = lyricsState,
            customPlaylistNames = customPlaylists.map { it.name },
            customPlaylists = customPlaylists,
            favoriteCount = favoriteTracks.size,
            lyricsAvailableIds = lyricsAvailableIds,
            onClose = { navController.popBackStack() },
            onPlayPause = playerVm::togglePlayPause,
            onNext = playerVm::next,
            onPrevious = playerVm::previous,
            onSeekTo = playerVm::seekTo,
            onToggleFavorite = playerVm::toggleFavoriteCurrent,
            onToggleShuffle = playerVm::toggleShuffle,
            onCycleRepeat = playerVm::cycleRepeat,
            onJumpToQueueIndex = playerVm::jumpToQueueIndex,
            onAddTrackToPlaylist = libraryVm::addTrackToPlaylist,
            onCreatePlaylist = libraryVm::createPlaylist,
            onCreatePlaylistWithTrack = libraryVm::createPlaylistWithTrack,
            onOpenLyrics = { id -> navigateSingleTop(LyricsRoute(id), false) },
            onOpenEqualizer = { navigateSingleTop(EqualizerRoute, isEqualizerRoute) },
            onOpenCutter = { id -> navigateSingleTop(AudioCutterRoute(id), false) },
            onSetPlaybackSpeed = playerVm::setPlaybackSpeed,
            onStartSleepTimerMinutes = playerVm::startSleepTimerMinutes,
            onSetSleepTimerEndOfTrack = playerVm::setSleepTimerEndOfTrack,
            onCancelSleepTimer = playerVm::cancelSleepTimer,
          )
        }

        composable<LyricsRoute> { entry ->
          val route = entry.toRoute<LyricsRoute>()
          val track = if (route.trackId.isNotBlank()) {
            libraryVm.findTrackById(route.trackId) ?: playbackState.currentTrack
          } else {
            playbackState.currentTrack
          }
          if (track != null && lyricsState.trackId != track.id && !lyricsState.isLoading) {
            playerVm.loadLyricsForTrack(track, allowOnline = false)
          }
          val versePrefsMap by playerVm.verseTrackPreferences.collectAsStateWithLifecycle()
          val trackVersePrefs = remember(track, versePrefsMap) {
            playerVm.versePreferencesForTrack(track, versePrefsMap)
          }
          LaunchedEffect(track?.id, trackVersePrefs.fontScaleLevel) {
            if (track != null) {
              auraVm.updateVerseFontScale(trackVersePrefs.fontScaleLevel)
            }
          }
          LyricsScreen(
            track = track,
            playbackState = playbackState,
            lyricsState = lyricsState,
            onFetchOnline = { playerVm.loadLyricsForTrack(it, allowOnline = true) },
            onSeekTo = playerVm::seekTo,
            onOpenEdit = { id -> navigateSingleTop(EditLyricsRoute(id), false) },
            onBack = { navController.popBackStack() },
            onPlayPause = playerVm::togglePlayPause,
            onNext = playerVm::next,
            onPrevious = playerVm::previous,
            persistedPrefs = trackVersePrefs,
            onSyncOffsetChange = playerVm::updateVerseSyncOffset,
            onFontScaleChange = playerVm::updateVerseFontScaleLevel,
            auraVerseRecommendation = auraUnifiedInsights.verseRecommendation,
            onAcceptAuraVerse = { rec ->
              auraVm.recordDomainRecommendationAccepted(rec.key, "VERSE_STYLE")
            },
            onDismissAuraVerse = { key -> auraVm.dismissSuggestion(key, "VERSE_STYLE") },
            onVerseAction = playerVm::recordVerseAction,
          )
        }

        composable<EditLyricsRoute> { entry ->
          val route = entry.toRoute<EditLyricsRoute>()
          val track = if (route.trackId.isNotBlank()) {
            libraryVm.findTrackById(route.trackId) ?: playbackState.currentTrack
          } else {
            playbackState.currentTrack
          }
          val initialRaw = if (track != null && lyricsState.trackId == track.id) {
            LyricsParser.formatToRawText(lyricsState.lines)
          } else ""
          EditLyricsScreen(
            track = track,
            initialRawText = initialRaw,
            onSave = playerVm::saveCustomLyrics,
            onClear = playerVm::clearCustomLyrics,
            onBack = { navController.popBackStack() },
            currentPositionMs = playbackState.positionMs,
          )
        }

        composable<EqualizerRoute> {
          SonvaAudioScreen(
            language = activeLanguage,
            onSetLanguage = { lang -> scope.launch { libraryVm.prefs.setLanguage(lang) } },
            playerVm = playerVm,
            onOpenFullPlayer = { morphState.expand() },
            onBack = { navController.popBackStack() },
            auraSoundRecommendation = auraUnifiedInsights.soundRecommendation,
            auraCanvasRecommendation = auraUnifiedInsights.canvasRecommendation,
            onAcceptAuraSound = auraVm::acceptSoundRecommendation,
            onDismissAuraSound = { key -> auraVm.dismissSuggestion(key, "RESONANCE_SOUND") },
            onAcceptAuraCanvas = auraVm::acceptCanvasRecommendation,
            onDismissAuraCanvas = { key -> auraVm.dismissSuggestion(key, "CANVAS_STYLE") },
          )
        }

        composable<AudioCutterRoute> { entry ->
          val route = entry.toRoute<AudioCutterRoute>()
          val track = if (route.trackId.isNotBlank()) {
            libraryVm.findTrackById(route.trackId) ?: playbackState.currentTrack
          } else {
            playbackState.currentTrack
          }
          AudioCutterScreen(
            track = track,
            onBack = { navController.popBackStack() },
          )
        }

        composable<VideoPlayerRoute>(
          enterTransition = { EnterTransition.None },
          exitTransition = { fadeOut(animationSpec = tween(120)) },
          popEnterTransition = { EnterTransition.None },
          popExitTransition = { fadeOut(animationSpec = tween(120)) },
        ) { entry ->
          val route = entry.toRoute<VideoPlayerRoute>()
          val activeQueue = if (route.fromHiddenVault) hiddenVideos else videos
          val video = resolveVideoForPlayerRoute(
            routeVideoId = route.videoId,
            libraryVideo = libraryVm.findVideoById(route.videoId),
            stateVideo = videoState.currentVideo,
            engineVideo = VideoPlaybackEngine.findVideoById(route.videoId),
          )
          val authorizedToPlay = !route.fromHiddenVault ||
            (vaultLockState.isUnlocked && video != null && libraryVm.videoController.canPlayHiddenVideo(video))
          LaunchedEffect(route.fromHiddenVault, authorizedToPlay) {
            if (route.fromHiddenVault && !authorizedToPlay && VideoPlaybackEngine.state.value.currentVideo != null) {
              playerVm.stopVideoSession()
            }
          }
          var stopSessionOnDispose by remember(entry.id) { mutableStateOf(false) }
          DisposableEffect(entry.id, route.videoId) {
            onDispose {
              if (stopSessionOnDispose &&
                navController.currentDestination?.hasRoute<VideoPlayerRoute>() != true &&
                !VideoPlaybackEngine.state.value.backgroundPlayEnabled
              ) {
                playerVm.stopVideoSession()
              }
            }
          }
          VideoPlayerScreen(
            video = if (authorizedToPlay) video else null,
            videoState = videoState,
            onStartVideo = { target ->
              if (route.fromHiddenVault) {
                playerVm.setVideoBackgroundPlay(false, allowService = false)
              }
              playerVm.openVideo(
                video = target,
                queue = activeQueue,
                isHiddenVault = route.fromHiddenVault,
              )
            },
            onRetryVideo = { target ->
              if (route.fromHiddenVault) {
                playerVm.setVideoBackgroundPlay(false, allowService = false)
              }
              playerVm.openVideo(
                video = target,
                queue = activeQueue,
                isHiddenVault = route.fromHiddenVault,
                forceRestart = true,
              )
            },
            onTogglePlayPause = playerVm::toggleVideoPlayPause,
            onSeekTo = playerVm::seekVideoTo,
            onSeekBy = playerVm::seekVideoBy,
            onSetSpeed = playerVm::setVideoSpeed,
            onToggleRepeat = playerVm::toggleVideoRepeat,
            onNextVideo = playerVm::nextVideo,
            onPreviousVideo = playerVm::previousVideo,
            onPlayQueueIndex = playerVm::playVideoAt,
            onBeginTempBoost = playerVm::beginVideoTempBoost,
            onEndTempBoost = playerVm::endVideoTempBoost,
            onToggleAutoPlayNext = playerVm::toggleVideoAutoPlayNext,
            onSetBackgroundPlay = { enabled ->
              playerVm.setVideoBackgroundPlay(enabled, allowService = !route.fromHiddenVault)
            },
            onSetAudioBoostPercent = playerVm::setVideoAudioBoost,
            onSelectAudioTrack = playerVm::selectVideoAudioTrack,
            onSelectSubtitleTrack = playerVm::selectVideoSubtitleTrack,
            onDisableSubtitles = playerVm::disableVideoSubtitles,
            onAddExternalSubtitle = playerVm::addExternalVideoSubtitle,
            onSetPointA = playerVm::setVideoAbPointA,
            onSetPointB = playerVm::setVideoAbPointB,
            onClearAbLoop = playerVm::clearVideoAbLoop,
            onStartSleepTimer = playerVm::startVideoSleepTimer,
            onCancelSleepTimer = playerVm::cancelVideoSleepTimer,
            onBack = {
              val latestVideoState = VideoPlaybackEngine.state.value
              val keepPlayingInBg = !route.fromHiddenVault && latestVideoState.backgroundPlayEnabled && latestVideoState.playing
              videoLandscapeOverride = null
              if (!keepPlayingInBg) {
                VideoPlaybackEngine.pauseIfPlaying()
                stopSessionOnDispose = true
              }
              navController.popBackStack()
            },
            fromHiddenVault = route.fromHiddenVault,
            manageFlagSecureLocally = false,
            manageOrientationLocally = false,
            isLandscapeOverride = videoLandscapeOverride,
            onLandscapeChanged = { landscape -> videoLandscapeOverride = landscape },
            defaultResizeIndex = playbackBehavior.defaultVideoResizeMode,
            autoRotateFullscreen = playbackBehavior.videoAutoRotateFullscreen,
          )
        }

        composable<HiddenVideosRoute> {
          DisposableEffect(Unit) {
            onDispose {
              libraryVm.videoController.onLeftHiddenVideosRoute()
            }
          }
          HiddenVideosScreen(
            hiddenVideos = hiddenVideos,
            lockState = vaultLockState,
            videoAccessState = videoAccessState,
            selectionMode = hiddenSelectionMode,
            selectedUris = selectedHiddenUris,
            onBack = {
              navController.popBackStack()
            },
            onGrantPermission = requestVideoPermissions,
            onPlayHiddenVideo = { video ->
              if (libraryVm.videoController.canPlayHiddenVideo(video)) {
                openVideoPlayer(video, hiddenVideos, true)
              }
            },
            onUnhideVideos = { uris ->
              scope.launch { libraryVm.videoController.unhideVideos(uris) }
            },
            onExcludeVideosFromApp = { uris ->
              scope.launch { libraryVm.videoController.excludeVideosFromApp(uris) }
            },
            onEnterSelectionMode = libraryVm.videoController::enterHiddenSelectionMode,
            onExitSelectionMode = libraryVm.videoController::exitHiddenSelectionMode,
            onToggleSelection = libraryVm.videoController::toggleHiddenVideoSelection,
            onSelectAll = libraryVm::selectAllHiddenVideos,
            onVerifyPin = libraryVm.videoController::verifyPin,
            onSetupPin = libraryVm.videoController::setupPin,
            onChangePin = libraryVm.videoController::changePin,
            onRecoverPinAfterDeviceCredential = libraryVm.videoController::recoverPinAfterDeviceCredential,
            onBiometricSucceeded = libraryVm.videoController::onBiometricAuthSucceeded,
            onToggleBiometric = libraryVm.videoController::setBiometricEnabled,
            onSetAuthenticatingPrompt = libraryVm.videoController::setAuthenticatingPromptActive,
            onLockNow = libraryVm.videoController::lockVault,
            query = hiddenVideoQuery,
            viewMode = hiddenVideoViewMode,
            sortSpec = hiddenVideoSortSpec,
            reorderHintShown = hiddenVideoReorderHintShown,
            onQueryChange = libraryVm::setHiddenVideoQuery,
            onCycleViewMode = libraryVm::cycleHiddenVideoViewMode,
            onSelectSortField = libraryVm::selectHiddenVideoSortField,
            onMarkReorderHintShown = libraryVm::markHiddenVideoReorderHintShown,
            onMoveVideoOptimistically = libraryVm::moveHiddenVideoOptimistically,
            onCancelVideoReorder = libraryVm::cancelHiddenVideoReorder,
            onCommitVideoOrder = libraryVm::commitHiddenVideoManualOrder,
            manageFlagSecureLocally = false,
          )
        }

        composable<SettingsRoute> {
          SettingsScreen(
            userName = userName,
            language = language,
            themeMode = themeMode,
            accentColorArgb = bgSettings.accentColorArgb,
            onSetUserName = { name -> scope.launch { libraryVm.prefs.setUserName(name) } },
            onSetLanguage = { lang -> scope.launch { libraryVm.prefs.setLanguage(lang) } },
            onSetThemeMode = { mode -> scope.launch { libraryVm.prefs.setThemeMode(mode) } },
            onSelectAccentColor = { argb ->
              scope.launch {
                libraryVm.prefs.saveBackgroundSettings(
                  pickedImageUri = null,
                  keepExistingImage = bgSettings.imagePath != null,
                  opacity = bgSettings.opacity,
                  blur = bgSettings.blur,
                  accentColorArgb = argb,
                )
              }
            },
            onOpenBackgroundEditor = {
              navigateSingleTop(BackgroundEditorRoute, currentDest?.hasRoute<BackgroundEditorRoute>() == true)
            },
            onOpenNotificationSettings = {
              navigateSingleTop(NotificationsSettingsRoute, currentDest?.hasRoute<NotificationsSettingsRoute>() == true)
            },
            onBack = { navController.popBackStack() },
            avatarPath = profileAvatarPath,
            onPickAvatar = libraryVm::saveProfileAvatar,
            onRemoveAvatar = libraryVm::removeProfileAvatar,
            audioCount = allTracks.size,
            videoCount = videos.size,
            isRescanning = prepState.isPreparing,
            onRescanLibrary = { libraryVm.scanAllMedia() },
            minAudioDurationSec = minAudioDurationSec,
            onSetMinAudioDurationSec = libraryVm::setMinAudioDurationSec,
            cacheStats = cacheStats,
            onClearCache = { libraryVm.clearAppCache() },
            playbackBehavior = playbackBehavior,
            onUpdatePlaybackBehavior = libraryVm::savePlaybackBehavior,
            onOpenEqualizer = { navigateSingleTop(EqualizerRoute, isEqualizerRoute) },
            vaultLockState = vaultLockState,
            onSetupVaultPin = libraryVm.videoController::setupPin,
            onChangeVaultPin = libraryVm.videoController::changePin,
            onToggleVaultBiometric = libraryVm.videoController::setBiometricEnabled,
            onOpenHiddenVault = { navigateSingleTop(HiddenVideosRoute, isHiddenVaultRoute) },
            onExportBackupJson = libraryVm::exportFullAppBackupJson,
            onImportBackupJson = libraryVm::importFullAppBackupJson,
            onOpenAura = { navigateSingleTop(AuraRoute, currentDest?.hasRoute<AuraRoute>() == true) },
          )
        }

        composable<BackgroundEditorRoute> {
          BackgroundEditorScreen(
            settings = bgSettings,
            onSave = { pickedUri, keepExisting, opacity, blur, accentArgb ->
              scope.launch {
                libraryVm.prefs.saveBackgroundSettings(
                  pickedImageUri = pickedUri,
                  keepExistingImage = keepExisting,
                  opacity = opacity,
                  blur = blur,
                  accentColorArgb = accentArgb,
                )
              }
            },
            onResetDefault = {
              scope.launch { libraryVm.prefs.removeBackgroundImage() }
            },
            onBack = { navController.popBackStack() },
            themeMode = themeMode,
            onActivateColorfulMode = {
              scope.launch { libraryVm.prefs.setThemeMode(SonvaThemeMode.COLORFUL) }
            },
          )
        }

        composable<NotificationsSettingsRoute> {
          NotificationsSettingsScreen(
            settings = notifSettings,
            onUpdate = { updated ->
              scope.launch { libraryVm.prefs.saveNotificationSettings(updated) }
            },
            onBack = { navController.popBackStack() },
          )
        }

        composable<AuraRoute> {
          AuraProfileScreen(
            learningEnabled = auraLearningEnabled,
            stats = auraStats,
            suggestions = auraSuggestions,
            feedbackKey = auraFeedbackKey,
            onConsumeFeedbackKey = auraVm::consumeFeedbackKey,
            onSetLearningEnabled = auraVm::setLearningEnabled,
            onAcceptSuggestion = { suggestion ->
              auraVm.acceptSuggestion(
                suggestion = suggestion,
                onOpenArtist = { artistName ->
                  navigateSingleTop(ArtistDetailRoute(artistName), false)
                },
              )
            },
            onDismissSuggestion = auraVm::dismissSuggestion,
            onClearAllData = auraVm::clearAllAuraData,
            onBack = { navController.popBackStack() },
          )
        }
      }
      }

      if (supportsMiniPlayerMorph || morphState.isHandoffCollapsing) {
        SonvaMorphPlayerOverlay(
          morphState = morphState,
          playbackState = playbackState,
          lyricsState = lyricsState,
          customPlaylistNames = customPlaylists.map { it.name },
          customPlaylists = customPlaylists,
          favoriteCount = favoriteTracks.size,
          lyricsAvailableIds = lyricsAvailableIds,
          onPlayPause = playerVm::togglePlayPause,
          onNext = playerVm::next,
          onPrevious = playerVm::previous,
          onSeekTo = playerVm::seekTo,
          onToggleFavorite = playerVm::toggleFavoriteCurrent,
          onToggleShuffle = playerVm::toggleShuffle,
          onCycleRepeat = playerVm::cycleRepeat,
          onJumpToQueueIndex = playerVm::jumpToQueueIndex,
          onAddTrackToPlaylist = libraryVm::addTrackToPlaylist,
          onCreatePlaylist = libraryVm::createPlaylist,
          onCreatePlaylistWithTrack = libraryVm::createPlaylistWithTrack,
          onOpenLyrics = { id -> navigateSingleTop(LyricsRoute(id), false) },
          onOpenEqualizer = { navigateSingleTop(EqualizerRoute, isEqualizerRoute) },
          onOpenCutter = { id -> navigateSingleTop(AudioCutterRoute(id), false) },
          onSetPlaybackSpeed = playerVm::setPlaybackSpeed,
          onStartSleepTimerMinutes = playerVm::startSleepTimerMinutes,
          onSetSleepTimerEndOfTrack = playerVm::setSleepTimerEndOfTrack,
          onCancelSleepTimer = playerVm::cancelSleepTimer,
        )
      }
    }
    }
  }
}

internal suspend fun commitReorderAndSync(
  movedTrackId: String,
  finalOrderedIds: List<String>,
  commit: suspend (List<String>) -> CustomOrderCommitResult,
  cancelOptimistic: () -> Unit,
  syncPlayback: (movedTrackId: String, orderedIds: List<String>) -> Unit,
): CustomOrderCommitResult {
  val result = commit(finalOrderedIds)
  when (result) {
    is CustomOrderCommitResult.Saved -> syncPlayback(movedTrackId, result.finalOrderedIds)
    is CustomOrderCommitResult.Failed -> cancelOptimistic()
    is CustomOrderCommitResult.Rejected -> Unit
  }
  return result
}

internal fun resolvePlaylistQueueSource(isSmart: Boolean): QueueSource =
  if (isSmart) QueueSource.SMART_PLAYLIST else QueueSource.CUSTOM_PLAYLIST
