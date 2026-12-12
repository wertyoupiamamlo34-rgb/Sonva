package com.example

import com.example.data.lyrics.Id3LyricsExtractor
import com.example.data.lyrics.LyricsParser
import com.example.data.model.AudioTrack
import com.example.data.model.BassBoostMode
import com.example.data.model.EqualizerState
import com.example.data.model.TrackSortOrder
import com.example.playback.AndroidVisualizerEngine
import com.example.playback.SonvaDspAudioProcessor
import com.example.ui.viewmodel.SonvaLibraryViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

class LyricsAndEqualizerTest {

  @Test
  fun `parses LRC timestamps and resolves active line index`() {
    val lrc = """
      [ti:Test]
      [00:05.00]First line
      [00:12.50][00:30.00]Chorus line
      [00:20.00]Verse two
    """.trimIndent()

    val lines = LyricsParser.parseSmart(lrc)
    assertEquals(4, lines.size)
    assertEquals(5_000L, lines[0].timeMs)
    assertEquals("First line", lines[0].text)
    assertEquals(30_000L, lines[3].timeMs)

    assertEquals(-1, LyricsParser.findActiveLineIndex(lines, 1_000L))
    assertEquals(0, LyricsParser.findActiveLineIndex(lines, 6_000L))
    assertEquals(1, LyricsParser.findActiveLineIndex(lines, 15_000L))
    assertEquals(3, LyricsParser.findActiveLineIndex(lines, 35_000L))
  }

  @Test
  fun `parses SRT subtitle blocks cleanly`() {
    val srt = """
      1
      00:00:02,000 --> 00:00:05,000
      <i>Hello world</i>

      2
      00:01:05,500 --> 00:01:10,000
      Second line here
    """.trimIndent()

    val lines = LyricsParser.parseLrcOrSrt(srt)
    assertEquals(2, lines.size)
    assertEquals(2_000L, lines[0].timeMs)
    assertEquals("Hello world", lines[0].text)
    assertEquals(65_500L, lines[1].timeMs)
  }

  @Test
  fun `extracts USLT lyrics from ID3v2_3 byte stream`() {
    val payload = ByteArrayOutputStream().apply {
      write(3) // UTF-8
      write("eng".toByteArray(Charsets.ISO_8859_1))
      write(0) // empty descriptor terminator
      write("Midnight rhythm in the glass".toByteArray(Charsets.UTF_8))
    }.toByteArray()

    val frame = ByteArrayOutputStream().apply {
      write("USLT".toByteArray(Charsets.ISO_8859_1))
      write((payload.size shr 24) and 0xFF)
      write((payload.size shr 16) and 0xFF)
      write((payload.size shr 8) and 0xFF)
      write(payload.size and 0xFF)
      write(0); write(0) // flags
      write(payload)
    }.toByteArray()

    val id3 = ByteArrayOutputStream().apply {
      write("ID3".toByteArray(Charsets.ISO_8859_1))
      write(3); write(0); write(0) // v2.3.0
      val sz = frame.size
      // syncsafe size
      write((sz shr 21) and 0x7F)
      write((sz shr 14) and 0x7F)
      write((sz shr 7) and 0x7F)
      write(sz and 0x7F)
      write(frame)
    }.toByteArray()

    val extracted = Id3LyricsExtractor.extractFromStream(ByteArrayInputStream(id3))
    assertEquals("Midnight rhythm in the glass", extracted)
  }

  @Test
  fun `maps 10 UI EQ bands plus bass and treble tilt to 5 native bands`() {
    val uiBands = listOf(6f, 4f, 0f, 0f, 0f, 0f, 0f, 2f, 4f, 6f)
    val nativeFreqs = intArrayOf(60, 230, 910, 3600, 14000)

    val mapped = EqualizerState.mapUiBandsToNativeBands(
      uiBandsDb = uiBands,
      bassDb = 5f,
      trebleDb = 4f,
      nativeCenterFreqsHz = nativeFreqs,
    )

    assertEquals(5, mapped.size)
    // Bass bands receive positive bassDb boost
    assertTrue(mapped[0] > 6f)
    // Mid band remains neutral
    assertEquals(0f, mapped[2], 0.01f)
    // High band receives positive treble tilt
    assertTrue(mapped[4] > 6f)
  }

  @Test
  fun `filters and sorts audio tracks by query and saved order`() {
    val tracks = listOf(
      AudioTrack(id = "1", uri = "u1", title = "Zeta", artist = "Beta", album = ""),
      AudioTrack(id = "2", uri = "u2", title = "Alpha", artist = "Gamma", album = ""),
      AudioTrack(id = "3", uri = "u3", title = "Moonlight", artist = "Alpha Artist", album = ""),
    )

    val byTitle = SonvaLibraryViewModel.filterAndSortTracks(tracks, "", TrackSortOrder.TITLE, emptyList())
    assertEquals(listOf("2", "3", "1"), byTitle.map { it.id })

    val bySearch = SonvaLibraryViewModel.filterAndSortTracks(tracks, "alpha", TrackSortOrder.DEFAULT, emptyList())
    assertEquals(listOf("2", "3"), bySearch.map { it.id })

    val byCustomOrder = SonvaLibraryViewModel.filterAndSortTracks(
      tracks,
      "",
      TrackSortOrder.DEFAULT,
      listOf("3", "1", "2")
    )
    assertEquals(listOf("3", "1", "2"), byCustomOrder.map { it.id })
  }

  @Test
  fun `visualizer engine detects rhythm beats and maps full spectrum plus waveform`() {
    val engine = AndroidVisualizerEngine()
    val quietFft = ByteArray(1024)
    val quietFrame = engine.processAudioData(
      fft = quietFft,
      waveform = ByteArray(1024) { 128.toByte() },
      samplingRateMilliHz = 48_000_000,
      nowMs = 1_000L,
    )
    assertEquals(32, quietFrame.bins.size)
    assertEquals(64, quietFrame.waveform.size)
    assertTrue(!quietFrame.isBeat)

    // Inject strong kick-drum bass (bins 1..4) and crisp mid/high harmonics
    val punchyFft = ByteArray(1024)
    for (k in 1..4) {
      punchyFft[2 * k] = 95
      punchyFft[2 * k + 1] = 60
    }
    for (k in 30..60) {
      punchyFft[2 * k] = 28
      punchyFft[2 * k + 1] = 18
    }
    val wave = ByteArray(1024) { idx ->
      if (idx % 2 == 0) 200.toByte() else 56.toByte()
    }

    val beatFrame = engine.processAudioData(
      fft = punchyFft,
      waveform = wave,
      samplingRateMilliHz = 48_000_000,
      nowMs = 1_300L,
    )

    assertTrue("Expected beat trigger on bass transient", beatFrame.isBeat)
    assertTrue("Expected high beatPulse on onset", beatFrame.beatPulse > 0.7f)
    assertTrue("Expected elevated bassEnergy", beatFrame.bassEnergy > 0.3f)
    assertTrue("Expected non-zero high-mid energy", beatFrame.midEnergy > 0.1f)
    assertTrue("Expected live waveform excursion", beatFrame.waveform.any { kotlin.math.abs(it) > 0.3f })
  }

  @Test
  fun `direct PCM pipeline computes Radix-2 FFT spectrum peakLevel and beats without Visualizer permission`() {
    val engine = AndroidVisualizerEngine().apply {
      hasPcmPipeline = true
      setActive(true)
    }

    val quietPcm = FloatArray(1024)
    engine.onPcmSamples(quietPcm, sampleRateHz = 48_000, nowMs = 1_000L)
    val quietFrame = engine.frame.value
    assertEquals(32, quietFrame.bins.size)
    assertEquals(64, quietFrame.waveform.size)
    assertEquals(false, engine.permissionRequired.value)
    assertEquals(0f, quietFrame.peakLevel, 0.01f)
    assertTrue(!quietFrame.isBeat)

    val kickAndHiHatPcm = FloatArray(1024) { i ->
      val subKick = 0.80 * kotlin.math.sin(2.0 * Math.PI * 90.0 * i / 48_000.0)
      val shimmer = 0.20 * kotlin.math.sin(2.0 * Math.PI * 3500.0 * i / 48_000.0)
      (subKick + shimmer).toFloat()
    }
    engine.onPcmSamples(kickAndHiHatPcm, sampleRateHz = 48_000, nowMs = 1_300L)
    val activeFrame = engine.frame.value

    assertEquals(false, engine.permissionRequired.value)
    assertTrue("Expected beat trigger from PCM kick", activeFrame.isBeat)
    assertTrue("Expected strong beatPulse", activeFrame.beatPulse > 0.7f)
    assertTrue("Expected elevated bassEnergy", activeFrame.bassEnergy > 0.3f)
    assertTrue("Expected non-zero mid/high energy", activeFrame.midEnergy > 0.05f || activeFrame.highEnergy > 0.05f)
    assertTrue("Expected peakLevel headroom meter > 0.5", activeFrame.peakLevel > 0.5f)
    assertTrue("Expected PCM waveform excursion", activeFrame.waveform.any { kotlin.math.abs(it) > 0.4f })
  }

  @Test
  fun `BassBoostMode shapes sub-bass warm and punchy frequency curves distinctly`() {
    assertEquals(BassBoostMode.DEEP, BassBoostMode.fromWireName("deep"))
    assertEquals(BassBoostMode.WARM, BassBoostMode.fromWireName("unknown"))
    assertEquals(BassBoostMode.PUNCHY, BassBoostMode.fromWireName("punchy"))

    val flat = List(10) { 0f }
    val deepCurve = EqualizerState.effectiveBandsDb(flat, bassDb = 8f, trebleDb = 0f, bassMode = BassBoostMode.DEEP)
    val warmCurve = EqualizerState.effectiveBandsDb(flat, bassDb = 8f, trebleDb = 0f, bassMode = BassBoostMode.WARM)
    val punchyCurve = EqualizerState.effectiveBandsDb(flat, bassDb = 8f, trebleDb = 0f, bassMode = BassBoostMode.PUNCHY)

    // Deep emphasizes 32Hz sub-bass and trims 250Hz mud slightly
    assertTrue(deepCurve[0] > punchyCurve[0])
    assertTrue(deepCurve[3] < 0f)
    // Punchy emphasizes 125Hz kick punch more than Deep
    assertTrue(punchyCurve[2] > deepCurve[2])
    // Warm fills 32Hz/64Hz evenly and remains neutral at mids
    assertEquals(warmCurve[0], warmCurve[1], 0.01f)
    assertEquals(0f, warmCurve[4], 0.01f)
  }

  @Test
  fun `SonvaDspAudioProcessor bypasses when disabled and delivers audible Bass EQ Virtualizer and soft limiting`() {
    val sr = 48_000
    val frames = 2048

    fun stereoSine(freqHz: Double, ampL: Float, ampR: Float = ampL): FloatArray {
      val buf = FloatArray(frames * 2)
      for (i in 0 until frames) {
        val w = sin(2.0 * PI * freqHz * i / sr).toFloat()
        buf[i * 2] = ampL * w
        buf[i * 2 + 1] = ampR * w
      }
      return buf
    }

    fun rms(buf: FloatArray): Double {
      var sum = 0.0
      val tailStart = buf.size / 2 // measure steady-state after filter settle
      val count = buf.size - tailStart
      for (i in tailStart until buf.size) {
        val v = buf[i].toDouble()
        sum += v * v
      }
      return sqrt(sum / count.coerceAtLeast(1))
    }

    // 1. Bypass when enabled == false
    val bypassDsp = SonvaDspAudioProcessor()
    bypassDsp.updateState(EqualizerState(enabled = false, bassDb = 10f))
    val raw60 = stereoSine(60.0, 0.20f)
    val bypassOut = raw60.copyOf()
    bypassDsp.processInterleavedFloatForTest(bypassOut, sr, 2)
    assertEquals(rms(raw60), rms(bypassOut), 1e-6)

    // 2. Bass Boost modes deliver strong low-frequency gain & soft limiter prevents clipping
    for (mode in listOf(BassBoostMode.DEEP, BassBoostMode.WARM, BassBoostMode.PUNCHY)) {
      val dsp = SonvaDspAudioProcessor()
      dsp.updateState(EqualizerState(enabled = true, bassDb = 9f, bassMode = mode))
      val freq = if (mode == BassBoostMode.PUNCHY) 100.0 else 60.0
      val input = stereoSine(freq, 0.18f)
      val inputRms = rms(input)
      val out = input.copyOf()
      dsp.processInterleavedFloatForTest(out, sr, 2)
      val outRms = rms(out)
      assertTrue("Expected >1.8x bass RMS boost for $mode (was ${outRms / inputRms})", outRms > inputRms * 1.8)

      // High-amplitude stress test stays bounded <= 1.0f
      val loud = stereoSine(freq, 0.90f)
      dsp.processInterleavedFloatForTest(loud, sr, 2)
      assertTrue("Soft limiter must prevent >1.0f clipping", loud.all { !it.isNaN() && abs(it) <= 1.0f })
    }

    // 3. 10-band Parametric EQ boosts 1kHz band (+12 dB -> ~4x amplitude)
    val eqDsp = SonvaDspAudioProcessor()
    val bands = List(10) { idx -> if (idx == 5) 12f else 0f } // index 5 = 1000Hz
    eqDsp.updateState(EqualizerState(enabled = true, bandsDb = bands))
    val raw1k = stereoSine(1000.0, 0.10f)
    val eqOut = raw1k.copyOf()
    eqDsp.processInterleavedFloatForTest(eqOut, sr, 2)
    assertTrue("Expected >2.5x RMS at 1kHz +12dB", rms(eqOut) > rms(raw1k) * 2.5)

    // 4. Stereo Mid-Side Virtualizer widens L-R channel separation
    val virtDsp = SonvaDspAudioProcessor()
    virtDsp.updateState(EqualizerState(enabled = true, virtualizerEnabled = true, virtualBass = 8f))
    val asymmetric = stereoSine(440.0, ampL = 0.40f, ampR = 0.15f)
    val virtOut = asymmetric.copyOf()
    virtDsp.processInterleavedFloatForTest(virtOut, sr, 2)
    val diffIn = abs(asymmetric[frames] - asymmetric[frames + 1])
    val diffOut = abs(virtOut[frames] - virtOut[frames + 1])
    assertTrue("Expected Virtualizer to widen stereo L-R difference", diffOut > diffIn * 1.4f)
  }
}
