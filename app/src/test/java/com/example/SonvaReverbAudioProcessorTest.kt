package com.example

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.util.UnstableApi
import androidx.test.core.app.ApplicationProvider
import com.example.data.pegel.PegelSettings
import com.example.playback.MediaEngineHolder
import com.example.playback.SonvaReverbAudioProcessor
import com.example.playback.pegel.ReverbRoom
import com.example.playback.pegel.SoundState
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SonvaReverbAudioProcessorTest {

  @After
  fun tearDown() {
    val active = MediaEngineHolder.player
    MediaEngineHolder.detachFromService(active)
    runCatching { active?.release() }
  }

  private fun buildImpulseBuffer(totalFrames: Int, impulseFrames: Int = 32): ByteBuffer {
    val buf = ByteBuffer.allocateDirect(totalFrames * 4).order(ByteOrder.nativeOrder())
    for (f in 0 until totalFrames) {
      val s: Short = if (f < impulseFrames) 18000 else 0
      buf.putShort(s)
      buf.putShort(s)
    }
    buf.flip()
    return buf
  }

  private fun measureTailEnergy(room: ReverbRoom): Pair<Double, Double> {
    val proc = SonvaReverbAudioProcessor()
    proc.setRoom(room)
    proc.configure(AudioFormat(44100, 2, C.ENCODING_PCM_16BIT))
    proc.flush()

    val totalFrames = 22050
    val impulseFrames = 32
    val input = buildImpulseBuffer(totalFrames, impulseFrames)
    proc.queueInput(input)
    val out = proc.output

    var tailEnergyL = 0.0
    var tailEnergyR = 0.0
    var diffLr = 0.0
    for (f in 0 until totalFrames) {
      val l = out.short.toDouble()
      val r = out.short.toDouble()
      if (f >= 2205) {
        tailEnergyL += abs(l)
        tailEnergyR += abs(r)
        diffLr += abs(l - r)
      }
    }
    proc.reset()
    return tailEnergyL + tailEnergyR to diffLr
  }

  @Test
  fun `reverb NONE is bit-exact pass-through`() {
    val proc = SonvaReverbAudioProcessor()
    proc.setRoom(ReverbRoom.NONE)
    proc.configure(AudioFormat(44100, 2, C.ENCODING_PCM_16BIT))
    proc.flush()

    val src = buildImpulseBuffer(512, 64)
    val expected = ByteArray(src.remaining()).also { arr ->
      src.duplicate().get(arr)
    }

    proc.queueInput(src)
    val out = proc.output
    val actual = ByteArray(out.remaining()).also { arr ->
      out.get(arr)
    }

    assertArrayEquals(expected, actual)
    proc.reset()
  }

  @Test
  fun `all 6 room presets generate audible stereo reverb tails scaling by room size`() {
    val activeRooms = listOf(
      ReverbRoom.SMALL_ROOM,
      ReverbRoom.MEDIUM_ROOM,
      ReverbRoom.LARGE_ROOM,
      ReverbRoom.MEDIUM_HALL,
      ReverbRoom.LARGE_HALL,
      ReverbRoom.PLATE,
    )

    val results = activeRooms.associateWith { measureTailEnergy(it) }
    activeRooms.forEach { room ->
      val (energy, lrDiff) = results.getValue(room)
      assertTrue("Expected audible tail energy for $room, got $energy", energy > 1000.0)
      assertTrue("Expected stereo spread difference for $room, got $lrDiff", lrDiff > 10.0)
    }

    val smallEnergy = results.getValue(ReverbRoom.SMALL_ROOM).first
    val hallEnergy = results.getValue(ReverbRoom.LARGE_HALL).first
    assertTrue(
      "LARGE_HALL ($hallEnergy) should carry stronger tail energy than SMALL_ROOM ($smallEnergy)",
      hallEnergy > smallEnergy,
    )
  }

  @Test
  fun `MediaEngineHolder wires reverbProcessor in Pegel mode and respects master enable toggle`() {
    val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
    MediaEngineHolder.getOrCreatePlayer(ctx)

    MediaEngineHolder.applyPegelSettings(PegelSettings(enabled = true), persist = false)
    MediaEngineHolder.applySoundState(SoundState(reverb = ReverbRoom.LARGE_HALL), persist = false)
    assertEquals(ReverbRoom.LARGE_HALL, MediaEngineHolder.reverbProcessor.currentRoom)

    // Master switch OFF disables reverb processor cleanly without losing SoundState room
    MediaEngineHolder.applyPegelSettings(PegelSettings(enabled = false), persist = false)
    assertEquals(ReverbRoom.NONE, MediaEngineHolder.reverbProcessor.currentRoom)

    // Master switch ON restores the chosen room immediately
    MediaEngineHolder.applyPegelSettings(PegelSettings(enabled = true), persist = false)
    assertEquals(ReverbRoom.LARGE_HALL, MediaEngineHolder.reverbProcessor.currentRoom)
  }
}
