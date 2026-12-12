package com.example

import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.SessionCommand
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.AudioTrack
import com.example.data.model.QueueSource
import com.example.data.model.VideoItem
import com.example.playback.MediaEngineHolder
import com.example.playback.PlaybackService
import com.example.playback.SonvaMediaBitmapLoader
import com.example.playback.VideoPlaybackEngine
import com.example.playback.VideoPlaybackService
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@OptIn(UnstableApi::class)
class PlaybackMediaSessionNotificationTest {

  private lateinit var context: Context

  @Before
  fun setUp() {
    context = ApplicationProvider.getApplicationContext()
    context.getSharedPreferences("media_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    MediaEngineHolder.resetForTesting()
    MediaEngineHolder.prepareForAppLaunch(context)
    org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
  }

  @After
  fun tearDown() {
    MediaEngineHolder.resetForTesting()
    VideoPlaybackEngine.stopAndReleaseSession(context)
    context.getSharedPreferences("media_prefs", Context.MODE_PRIVATE).edit().clear().commit()
  }

  @Test
  fun `trackArtworkUri prefers cached art file, then albumArtUri, then sonva-art URI`() {
    val cachedFile = File(File(context.cacheDir, "album_art").apply { mkdirs() }, "audio_art_901.jpg")
    cachedFile.writeBytes(byteArrayOf(1, 2, 3))

    val fromCache = SonvaMediaBitmapLoader.trackArtworkUri(context, "901", "content://media/external/audio/albumart/9")
    assertEquals(Uri.fromFile(cachedFile), fromCache)

    cachedFile.delete()
    val fromMediaStore = SonvaMediaBitmapLoader.trackArtworkUri(context, "901", "content://media/external/audio/albumart/9")
    assertEquals(Uri.parse("content://media/external/audio/albumart/9"), fromMediaStore)

    val fromScheme = SonvaMediaBitmapLoader.trackArtworkUri(context, "901", "")
    assertEquals("sonva-art", fromScheme.scheme)
    assertEquals("901", fromScheme.lastPathSegment)
  }

  @Test
  fun `MediaEngineHolder populates MediaMetadata artworkUri and music fields on active track`() {
    val track = AudioTrack(
      id = "track-art-1",
      uri = "content://media/external/audio/media/42",
      title = "Desert Pulse",
      artist = "Sonva Artist",
      album = "Midnight Session",
      albumArtUri = "content://media/external/audio/albumart/42",
      durationMs = 185_000L,
    )

    MediaEngineHolder.loadQueue(
      tracks = listOf(track),
      source = QueueSource.ALL_SONGS,
      startIndex = 0,
      autoPlay = false,
    )

    val player = MediaEngineHolder.player
    assertNotNull(player)
    val item = player!!.getMediaItemAt(0)
    assertEquals("Desert Pulse", item.mediaMetadata.title?.toString())
    assertEquals("Sonva Artist", item.mediaMetadata.artist?.toString())
    assertEquals("Midnight Session", item.mediaMetadata.albumTitle?.toString())
    assertEquals(Uri.parse("content://media/external/audio/albumart/42"), item.mediaMetadata.artworkUri)
    assertEquals(MediaMetadata.MEDIA_TYPE_MUSIC, item.mediaMetadata.mediaType)
  }

  @Test
  fun `PlaybackService exposes Favorite and Repeat CommandButtons and handles custom commands`() {
    val track = AudioTrack(
      id = "track-cmd-1",
      uri = "content://media/external/audio/media/77",
      title = "Night Sky",
      artist = "Artist X",
      album = "Album Y",
      durationMs = 200_000L,
    )
    MediaEngineHolder.loadQueue(listOf(track), QueueSource.ALL_SONGS, 0, autoPlay = false)

    val controller = Robolectric.buildService(PlaybackService::class.java).create().startCommand(0, 0)
    val service = controller.get()
    val session = service.getSessions().firstOrNull()
    assertNotNull(session)

    val prefs = session!!.mediaButtonPreferences
    assertEquals(2, prefs.size)
    assertEquals(CommandButton.ICON_HEART_UNFILLED, prefs[0].icon)
    assertEquals(PlaybackService.ACTION_TOGGLE_FAVORITE, prefs[0].sessionCommand?.customAction)
    assertEquals(CommandButton.ICON_REPEAT_OFF, prefs[1].icon)
    assertEquals(PlaybackService.ACTION_CYCLE_REPEAT, prefs[1].sessionCommand?.customAction)

    MediaEngineHolder.toggleFavoriteForCurrent()
    MediaEngineHolder.cycleRepeatMode()
    org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

    val updated = session.mediaButtonPreferences
    assertEquals(CommandButton.ICON_HEART_FILLED, updated[0].icon)
    assertEquals(CommandButton.ICON_REPEAT_ONE, updated[1].icon)
    controller.destroy()
  }

  @Test
  fun `VideoPlaybackEngine populates video MediaMetadata and VideoPlaybackService creates session`() {
    val video = VideoItem(
      id = "vid-10",
      uri = "content://media/external/video/media/10",
      title = "Sample Clip",
      displayName = "sample.mp4",
      width = 1920,
      height = 1080,
      durationMs = 60_000L,
    )
    VideoPlaybackEngine.openAndPlay(context, video)

    val controller = Robolectric.buildService(VideoPlaybackService::class.java).create().startCommand(0, 0)
    val service = controller.get()
    val session = service.getSessions().firstOrNull()
    assertNotNull(session)
    val item = session!!.player.currentMediaItem
    assertNotNull(item)
    assertEquals("Sample Clip", item!!.mediaMetadata.title?.toString())
    assertEquals("1920x1080", item.mediaMetadata.subtitle?.toString())
    assertEquals(MediaMetadata.MEDIA_TYPE_VIDEO, item.mediaMetadata.mediaType)
    assertEquals("sonva-video", item.mediaMetadata.artworkUri?.scheme)
    controller.destroy()
  }
}
