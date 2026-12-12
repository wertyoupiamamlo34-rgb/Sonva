package com.example.ui.navigation

import kotlinx.serialization.Serializable

@Serializable
data object SplashRoute

@Serializable
data object WelcomeRoute

@Serializable
data object HomeRoute

@Serializable
data class ArtistDetailRoute(val artistName: String)

@Serializable
data class PlaylistDetailRoute(val playlistName: String, val isSmart: Boolean)

@Serializable
data object MusicPlayerRoute

@Serializable
data class LyricsRoute(val trackId: String = "")

@Serializable
data class EditLyricsRoute(val trackId: String = "")

@Serializable
data object EqualizerRoute

@Serializable
data class AudioCutterRoute(val trackId: String = "")

@Serializable
data class VideoPlayerRoute(val videoId: String, val fromHiddenVault: Boolean = false)

@Serializable
data object HiddenVideosRoute

@Serializable
data object SettingsRoute

@Serializable
data object BackgroundEditorRoute

@Serializable
data object NotificationsSettingsRoute

@Serializable
data object AuraRoute

