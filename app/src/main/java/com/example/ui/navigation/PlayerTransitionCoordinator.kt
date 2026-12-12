package com.example.ui.navigation

import android.content.pm.ActivityInfo
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.toRoute
import com.example.data.model.VideoItem

/**
 * Single authoritative orientation resolver across SONVA's navigation routes and morph overlay.
 * Keeps standard app screens locked to portrait, unlocks full music player rotation (`USER`), and
 * coordinates video playback fullscreen/portrait orientation without conflicting `onDispose` writes.
 */
internal fun resolveAppRequestedOrientationOrNull(
  isVideoPlayerRoute: Boolean,
  videoAutoRotateFullscreen: Boolean?,
  videoLandscapeOverride: Boolean?,
  isMusicPlayerRoute: Boolean,
  isExpandedMusicPlayer: Boolean,
): Int? {
  return when {
    isVideoPlayerRoute -> {
      val landscape = videoLandscapeOverride ?: videoAutoRotateFullscreen ?: return null
      if (landscape) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
      else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    }
    isMusicPlayerRoute || isExpandedMusicPlayer -> ActivityInfo.SCREEN_ORIENTATION_USER
    else -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
  }
}

internal fun resolveAppRequestedOrientation(
  isVideoPlayerRoute: Boolean,
  videoAutoRotateFullscreen: Boolean,
  videoLandscapeOverride: Boolean?,
  isMusicPlayerRoute: Boolean,
  isExpandedMusicPlayer: Boolean,
): Int {
  return resolveAppRequestedOrientationOrNull(
    isVideoPlayerRoute = isVideoPlayerRoute,
    videoAutoRotateFullscreen = videoAutoRotateFullscreen,
    videoLandscapeOverride = videoLandscapeOverride,
    isMusicPlayerRoute = isMusicPlayerRoute,
    isExpandedMusicPlayer = isExpandedMusicPlayer,
  ) ?: ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
}

/**
 * Resolves the [VideoItem] strictly matching [routeVideoId] so stale snapshot items from another
 * video session cannot accidentally trigger wrong-video playback during async library updates or
 * Activity recreation.
 */
internal fun resolveVideoForPlayerRoute(
  routeVideoId: String,
  libraryVideo: VideoItem?,
  stateVideo: VideoItem?,
  engineVideo: VideoItem?,
): VideoItem? {
  if (libraryVideo != null && libraryVideo.id == routeVideoId) return libraryVideo
  if (stateVideo != null && stateVideo.id == routeVideoId) return stateVideo
  if (engineVideo != null && engineVideo.id == routeVideoId) return engineVideo
  return null
}

internal sealed interface VideoRouteNavigationDecision {
  data object IgnoreDuplicate : VideoRouteNavigationDecision
  data object Push : VideoRouteNavigationDecision
  data object ReplaceExisting : VideoRouteNavigationDecision
}

internal fun evaluateVideoRouteNavigation(
  currentEntry: NavBackStackEntry?,
  targetVideoId: String,
  fromHiddenVault: Boolean,
): VideoRouteNavigationDecision {
  val dest = currentEntry?.destination
  if (dest?.hasRoute<VideoPlayerRoute>() != true) {
    return VideoRouteNavigationDecision.Push
  }
  val currentRoute = runCatching { currentEntry.toRoute<VideoPlayerRoute>() }.getOrNull()
  return if (currentRoute != null &&
    currentRoute.videoId == targetVideoId &&
    currentRoute.fromHiddenVault == fromHiddenVault
  ) {
    VideoRouteNavigationDecision.IgnoreDuplicate
  } else {
    VideoRouteNavigationDecision.ReplaceExisting
  }
}

internal fun navigateSingleTopRoute(
  navController: NavController,
  route: Any,
  alreadyOnRoute: Boolean = false,
) {
  if (alreadyOnRoute) return
  navController.navigate(route) {
    launchSingleTop = true
  }
}
