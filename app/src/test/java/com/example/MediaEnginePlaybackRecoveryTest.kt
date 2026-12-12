package com.example

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.AudioTrack
import com.example.data.model.QueueSource
import com.example.playback.MediaEngineHolder
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MediaEnginePlaybackRecoveryTest {

  private lateinit var context: Context
  private lateinit var tempAudioFile: File

  @Before
  fun setUp() {
    context = ApplicationProvider.getApplicationContext()
    tempAudioFile = File(context.cacheDir, "test_track_art_l29.mp3").apply {
      writeBytes(byteArrayOf(0x49, 0x44, 0x33, 0x03, 0x00))
    }
    MediaEngineHolder.detachFromService()
  }

  @After
  fun tearDown() {
    val active = MediaEngineHolder.player
    MediaEngineHolder.detachFromService(active)
    runCatching { active?.release() }
    tempAudioFile.delete()
  }

  @Test
  fun `resolvePrimaryTrackUri prefers content URI over existing file path on Android Q`() {
    val contentUri = "content://media/external/audio/media/42"
    val track = AudioTrack(
      id = "42",
      uri = contentUri,
      title = "Test Song",
      artist = "Artist",
      album = "Album",
      albumId = "1",
      albumArtUri = "",
      durationMs = 180_000L,
      displayName = "test.mp3",
      path = tempAudioFile.absolutePath,
    )

    val resolved = MediaEngineHolder.resolvePrimaryTrackUri(track)
    assertEquals("content", resolved.scheme)
    assertEquals(contentUri, resolved.toString())
  }

  @Test
  fun `resolvePrimaryTrackUri uses file URI when content URI is blank`() {
    val track = AudioTrack(
      id = "43",
      uri = "",
      title = "Local File Song",
      artist = "Artist",
      album = "Album",
      albumId = "1",
      albumArtUri = "",
      durationMs = 120_000L,
      displayName = "local.mp3",
      path = tempAudioFile.absolutePath,
    )

    val resolved = MediaEngineHolder.resolvePrimaryTrackUri(track)
    assertEquals("file", resolved.scheme)
    assertEquals(Uri.fromFile(tempAudioFile).toString(), resolved.toString())
  }

  @Test
  fun `resolveFallbackTrackUri switches between content and file URIs`() {
    val contentUriStr = "content://media/external/audio/media/77"
    val track = AudioTrack(
      id = "77",
      uri = contentUriStr,
      title = "Fallback Song",
      artist = "Artist",
      album = "Album",
      albumId = "1",
      albumArtUri = "",
      durationMs = 200_000L,
      displayName = "fallback.mp3",
      path = tempAudioFile.absolutePath,
    )

    val fromContent = MediaEngineHolder.resolveFallbackTrackUri(track, Uri.parse(contentUriStr))
    assertNotNull(fromContent)
    assertEquals("file", fromContent?.scheme)
    assertEquals(Uri.fromFile(tempAudioFile).toString(), fromContent.toString())

    val fromFile = MediaEngineHolder.resolveFallbackTrackUri(track, Uri.fromFile(tempAudioFile))
    assertNotNull(fromFile)
    assertEquals("content", fromFile?.scheme)
    assertEquals(contentUriStr, fromFile.toString())
  }

  @Test
  fun `loadQueue creates player synchronously even before PlaybackService attaches`() {
    val track = AudioTrack(
      id = "101",
      uri = "content://media/external/audio/media/101",
      title = "Instant Start",
      artist = "Sonva",
      album = "Test",
      albumId = "1",
      albumArtUri = "",
      durationMs = 150_000L,
      displayName = "instant.mp3",
      path = tempAudioFile.absolutePath,
    )

    assertNull(MediaEngineHolder.player)
    MediaEngineHolder.ensureServiceStarted(context)
    MediaEngineHolder.loadQueue(
      tracks = listOf(track),
      source = QueueSource.ALL_SONGS,
      startIndex = 0,
      startPositionMs = 0L,
      autoPlay = true,
    )

    val createdPlayer = MediaEngineHolder.player
    assertNotNull(createdPlayer)
    assertEquals(1, createdPlayer!!.mediaItemCount)
    assertTrue(createdPlayer.playWhenReady)
    assertEquals(track.id, MediaEngineHolder.playbackState.value.currentTrack?.id)
    assertEquals("content", createdPlayer.getMediaItemAt(0).localConfiguration?.uri?.scheme)
  }

  @Test
  fun `detachFromService clears released player and subsequent loadQueue recovers cleanly`() {
    val track1 = AudioTrack(
      id = "201",
      uri = "content://media/external/audio/media/201",
      title = "Track One",
      artist = "Sonva",
      album = "Test",
      albumId = "1",
      albumArtUri = "",
      durationMs = 100_000L,
      displayName = "one.mp3",
      path = tempAudioFile.absolutePath,
    )
    val track2 = track1.copy(id = "202", uri = "content://media/external/audio/media/202", title = "Track Two")

    MediaEngineHolder.ensureServiceStarted(context)
    MediaEngineHolder.loadQueue(listOf(track1), QueueSource.ALL_SONGS, 0, 0L, autoPlay = true)
    val firstPlayer = MediaEngineHolder.player
    assertNotNull(firstPlayer)

    MediaEngineHolder.detachFromService(firstPlayer)
    firstPlayer?.release()
    assertNull(MediaEngineHolder.player)

    MediaEngineHolder.loadQueue(listOf(track2), QueueSource.ALL_SONGS, 0, 0L, autoPlay = true)
    val secondPlayer = MediaEngineHolder.player
    assertNotNull(secondPlayer)
    assertNotSame(firstPlayer, secondPlayer)
    assertEquals(1, secondPlayer!!.mediaItemCount)
    assertEquals(track2.id, MediaEngineHolder.playbackState.value.currentTrack?.id)
  }
}
