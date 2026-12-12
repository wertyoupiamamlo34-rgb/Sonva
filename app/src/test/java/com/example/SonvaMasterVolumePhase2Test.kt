package com.example

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.util.UnstableApi
import com.example.playback.SonvaMasterVolumeAudioProcessor
import com.example.playback.SonvaMasterVolumeControl
import com.example.playback.SonvaPcmTapProcessor
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

@OptIn(UnstableApi::class)
class SonvaMasterVolumePhase2Test {

  private fun configureStereoFloat(proc: SonvaMasterVolumeAudioProcessor, sampleRate: Int = 48000) {
    proc.configure(AudioFormat(sampleRate, 2, C.ENCODING_PCM_FLOAT))
    proc.flush()
  }

  private fun configureStereoPcm16(proc: SonvaMasterVolumeAudioProcessor, sampleRate: Int = 48000) {
    proc.configure(AudioFormat(sampleRate, 2, C.ENCODING_PCM_16BIT))
    proc.flush()
  }

  private fun processFloatBuffer(
    proc: SonvaMasterVolumeAudioProcessor,
    interleaved: FloatArray,
    inputOrder: ByteOrder = ByteOrder.nativeOrder(),
  ): FloatArray {
    val inBuf = ByteBuffer.allocateDirect(interleaved.size * 4).order(inputOrder)
    interleaved.forEach { inBuf.putFloat(it) }
    inBuf.flip()
    proc.queueInput(inBuf)
    val outBuf = proc.output
    assertEquals(ByteOrder.nativeOrder(), outBuf.order())
    val out = FloatArray(interleaved.size)
    for (i in out.indices) {
      out[i] = outBuf.float
    }
    return out
  }

  private fun processPcm16Buffer(
    proc: SonvaMasterVolumeAudioProcessor,
    interleaved: ShortArray,
    inputOrder: ByteOrder = ByteOrder.nativeOrder(),
  ): ShortArray {
    val inBuf = ByteBuffer.allocateDirect(interleaved.size * 2).order(inputOrder)
    interleaved.forEach { inBuf.putShort(it) }
    inBuf.flip()
    proc.queueInput(inBuf)
    val outBuf = proc.output
    assertEquals(ByteOrder.nativeOrder(), outBuf.order())
    val out = ShortArray(interleaved.size)
    for (i in out.indices) {
      out[i] = outBuf.short
    }
    return out
  }

  private fun generateStereoSineFloat(frames: Int, sampleRate: Int, freqHz: Double, amp: Float): FloatArray {
    val out = FloatArray(frames * 2)
    for (i in 0 until frames) {
      val s = (amp * sin(2.0 * PI * freqHz * i / sampleRate)).toFloat()
      out[i * 2] = s
      out[i * 2 + 1] = s
    }
    return out
  }

  private fun generateStereoSinePcm16(frames: Int, sampleRate: Int, freqHz: Double, amp: Double): ShortArray {
    val out = ShortArray(frames * 2)
    for (i in 0 until frames) {
      val s = (amp * 32767.0 * sin(2.0 * PI * freqHz * i / sampleRate)).toInt().toShort()
      out[i * 2] = s
      out[i * 2 + 1] = s
    }
    return out
  }

  /**
   * Computes Total Harmonic Distortion (ratio of RMS of harmonics 2..8 to fundamental RMS)
   * on the left channel of a stereo buffer using exact DFT projection over an integer-cycle window.
   */
  private fun measureThdRatio(
    monoSamples: DoubleArray,
    startFrame: Int,
    windowFrames: Int,
    sampleRate: Int,
    fundamentalHz: Double,
  ): Double {
    fun harmonicMagnitude(harmonic: Int): Double {
      val freq = fundamentalHz * harmonic
      if (freq >= sampleRate * 0.49) return 0.0
      var re = 0.0
      var im = 0.0
      for (n in 0 until windowFrames) {
        val x = monoSamples[startFrame + n]
        val phase = 2.0 * PI * freq * n / sampleRate
        re += x * cos(phase)
        im -= x * sin(phase)
      }
      return sqrt(re * re + im * im) / windowFrames
    }

    val f1 = harmonicMagnitude(1)
    if (f1 < 1e-9) return 0.0
    var harmonicsSq = 0.0
    for (h in 2..8) {
      val fh = harmonicMagnitude(h)
      harmonicsSq += fh * fh
    }
    return sqrt(harmonicsSq) / f1
  }

  @Test
  fun `rejects out of range values above 180 or below 0`() {
    val proc = SonvaMasterVolumeAudioProcessor()
    for (bad in listOf(-100, -1, 181, 200, 500)) {
      val threw = runCatching { proc.setMasterVolumePercent(bad) }.isFailure
      assertTrue("Expected IllegalArgumentException for $bad%", threw)
      assertFalse(SonvaMasterVolumeAudioProcessor.isValidPercent(bad))
    }
    for (valid in listOf(0, 1, 50, 99, 100, 101, 150, 160, 180)) {
      proc.setMasterVolumePercent(valid)
      assertEquals(valid, proc.currentTargetPercent)
      assertTrue(SonvaMasterVolumeAudioProcessor.isValidPercent(valid))
    }
  }

  @Test
  fun `supports 0 50 99 100 101 150 160 180 percent separating ExoPlayer volume and PCM boost`() {
    val sampleRate = 48000
    val frames = 2400 // 50 ms
    val inputFloat = generateStereoSineFloat(frames, sampleRate, 1000.0, amp = 0.25f)
    val inputPcm16 = generateStereoSinePcm16(frames, sampleRate, 1000.0, amp = 0.25)

    val levels = listOf(0, 50, 99, 100, 101, 150, 160, 180)
    for (pct in levels) {
      val expectedPlayerVolume = if (pct <= 100) pct / 100f else 1.0f
      val expectedPcmScale = if (pct <= 100) 1.0f else pct / 100f
      assertEquals(expectedPlayerVolume, SonvaMasterVolumeControl.playerVolumeForPercent(pct), 0.0001f)
      assertEquals(expectedPcmScale.toDouble(), SonvaMasterVolumeControl.pcmGainForPercent(pct), 0.0001)

      val floatProc = SonvaMasterVolumeAudioProcessor().apply {
        setMasterVolumePercent(pct)
        configureStereoFloat(this, sampleRate)
      }
      val outFloat = processFloatBuffer(floatProc, inputFloat)
      val peakFloat = outFloat.maxOf { abs(it) }
      val expectedFloat = 0.25f * expectedPcmScale
      assertEquals("PCM Float peak at $pct%", expectedFloat, peakFloat, 0.005f)

      val pcm16Proc = SonvaMasterVolumeAudioProcessor().apply {
        setMasterVolumePercent(pct)
        configureStereoPcm16(this, sampleRate)
      }
      val outPcm16 = processPcm16Buffer(pcm16Proc, inputPcm16)
      val peak16 = outPcm16.maxOf { abs(it.toInt()) } / 32767f
      assertEquals("PCM 16-bit peak at $pct%", expectedFloat, peak16, 0.005f)
    }
  }

  @Test
  fun `100 percent is bit-exact transparent for PCM 16-bit and PCM Float`() {
    val sampleRate = 48000
    val frames = 1024
    val inputFloat = generateStereoSineFloat(frames, sampleRate, 440.0, amp = 0.9f)
    val floatProc = SonvaMasterVolumeAudioProcessor().apply {
      setMasterVolumePercent(100)
      configureStereoFloat(this, sampleRate)
    }
    val outFloat = processFloatBuffer(floatProc, inputFloat)
    assertArrayEquals(inputFloat, outFloat, 0f)

    val input16 = generateStereoSinePcm16(frames, sampleRate, 440.0, amp = 0.9)
    val pcm16Proc = SonvaMasterVolumeAudioProcessor().apply {
      setMasterVolumePercent(100)
      configureStereoPcm16(this, sampleRate)
    }
    val out16 = processPcm16Buffer(pcm16Proc, input16)
    assertArrayEquals(input16, out16)
  }

  @Test
  fun `handles silence and non-native byte order cleanly`() {
    val proc = SonvaMasterVolumeAudioProcessor().apply {
      setMasterVolumePercent(180)
      configureStereoPcm16(this, 48000)
    }
    val silence = ShortArray(512) { 0 }
    val outSilence = processPcm16Buffer(proc, silence, inputOrder = ByteOrder.BIG_ENDIAN)
    assertTrue("Silence must remain exact zero at 180%", outSilence.all { it == 0.toShort() })

    val unityProc = SonvaMasterVolumeAudioProcessor().apply {
      setMasterVolumePercent(100)
      configureStereoPcm16(this, 48000)
    }
    val tone16 = generateStereoSinePcm16(256, 48000, 1000.0, 0.5)
    val bigEndianOrderNormalized = processPcm16Buffer(unityProc, tone16, inputOrder = ByteOrder.BIG_ENDIAN)
    assertArrayEquals(tone16, bigEndianOrderNormalized)
  }

  @Test
  fun `prevents wrap-around and hard clipping on full-scale PCM 16-bit and Float at 180 percent`() {
    val sampleRate = 48000
    val frames = 4800 // 100 ms

    // Near full-scale PCM 16-bit (0.98) at 180%
    val fullScale16 = generateStereoSinePcm16(frames, sampleRate, 1000.0, amp = 0.98)
    val proc16 = SonvaMasterVolumeAudioProcessor().apply {
      setMasterVolumePercent(180)
      configureStereoPcm16(this, sampleRate)
    }
    val out16 = processPcm16Buffer(proc16, fullScale16)
    for (i in fullScale16.indices) {
      val inSign = fullScale16[i].toInt()
      val outSign = out16[i].toInt()
      if (inSign > 500) assertTrue("Sample wrap-around detected at idx=$i: $outSign", outSign >= 0)
      if (inSign < -500) assertTrue("Sample wrap-around detected at idx=$i: $outSign", outSign <= 0)
      assertTrue("Output out of signed 16-bit ceiling: $outSign", outSign in -32767..32767)
    }

    // Near full-scale PCM Float (0.95) at 180% + measure THD vs un-limited hard clip
    val fullScaleFloat = generateStereoSineFloat(frames, sampleRate, 1000.0, amp = 0.95f)
    val procFloat = SonvaMasterVolumeAudioProcessor().apply {
      setMasterVolumePercent(180)
      configureStereoFloat(this, sampleRate)
    }
    val outFloat = processFloatBuffer(procFloat, fullScaleFloat)
    val maxOut = outFloat.maxOf { abs(it) }
    assertTrue("Peak must stay strictly < 1.0f, was $maxOut", maxOut < 1.0f)

    // Steady-state window (last 48 ms = 2304 frames = 48 cycles of 1000 Hz at 48 kHz)
    val monoBefore = DoubleArray(frames) { fullScaleFloat[it * 2].toDouble() }
    val monoAfter = DoubleArray(frames) { outFloat[it * 2].toDouble() }
    val monoNaiveHardClip = DoubleArray(frames) { (fullScaleFloat[it * 2] * 1.8).coerceIn(-1.0, 1.0) }

    val startFrame = 2400
    val window = 2400 // exact integer 50 cycles of 1 kHz
    val thdBefore = measureThdRatio(monoBefore, startFrame, window, sampleRate, 1000.0)
    val thdAfter = measureThdRatio(monoAfter, startFrame, window, sampleRate, 1000.0)
    val thdNaiveClip = measureThdRatio(monoNaiveHardClip, startFrame, window, sampleRate, 1000.0)

    assertTrue("Input sine THD should be ~0, was $thdBefore", thdBefore < 0.001)
    assertTrue("Naive hard-clip at 180% causes massive distortion ($thdNaiveClip)", thdNaiveClip > 0.15)
    assertTrue(
      "Peak-hold limiter steady-state THD ($thdAfter) must be dramatically below hard-clip ($thdNaiveClip)",
      thdAfter < 0.02 && thdAfter < thdNaiveClip * 0.15,
    )
  }

  @Test
  fun `links channels to preserve stereo image under limiting`() {
    val proc = SonvaMasterVolumeAudioProcessor().apply {
      setMasterVolumePercent(180)
      configureStereoFloat(this, 48000)
    }
    // Left is 0.90 (would hit 1.62 -> limited), Right is 0.30 (ratio L:R = 3:1)
    val frames = 2400
    val stereo = FloatArray(frames * 2)
    for (i in 0 until frames) {
      val s = sin(2.0 * PI * 1000.0 * i / 48000.0).toFloat()
      stereo[i * 2] = s * 0.90f
      stereo[i * 2 + 1] = s * 0.30f
    }
    val out = processFloatBuffer(proc, stereo)
    // Measure steady-state L/R ratio around frame 1200..2399
    var peakL = 0f
    var peakR = 0f
    for (i in 1200 until frames) {
      peakL = maxOf(peakL, abs(out[i * 2]))
      peakR = maxOf(peakR, abs(out[i * 2 + 1]))
    }
    val ratio = peakL / peakR
    assertEquals("Stereo L/R balance must stay 3.0 after linked limiting", 3.0f, ratio, 0.05f)
  }

  @Test
  fun `smooth live volume transitions avoid clicks and never require processor reconfiguration`() {
    val sampleRate = 48000
    val proc = SonvaMasterVolumeAudioProcessor().apply {
      setMasterVolumePercent(100)
      configureStereoFloat(this, sampleRate)
    }
    // Constant DC-like test signal of +0.5 so any discontinuity shows directly in sample delta
    val blockFrames = 480 // 10 ms per block
    val constBlock = FloatArray(blockFrames * 2) { 0.5f }

    val outUnity = processFloatBuffer(proc, constBlock)
    assertTrue(outUnity.all { it == 0.5f })

    // Jump target live from 100% -> 180% mid-stream without flush/reconfigure
    proc.setMasterVolumePercent(180)
    val outRamp1 = processFloatBuffer(proc, constBlock)
    var maxStep = 0f
    for (i in 1 until blockFrames) {
      val step = abs(outRamp1[i * 2] - outRamp1[(i - 1) * 2])
      if (step > maxStep) maxStep = step
    }
    assertTrue("Live ramp step must be click-free (maxStep=$maxStep)", maxStep < 0.01f)
    assertTrue("Gain must increase smoothly over the 10ms block", outRamp1.last() > outRamp1.first())

    // Subsequent blocks converge to boosted level (0.5 * 1.8 = 0.9)
    processFloatBuffer(proc, constBlock)
    val outSettled = processFloatBuffer(proc, constBlock)
    assertEquals(0.90f, outSettled.last(), 0.01f)
  }

  @Test
  fun `SonvaPcmTapProcessor captures raw PCM before SonvaMasterVolumeAudioProcessor boosts`() {
    var tappedCount = 0
    var tappedMax = 0f
    val tap = SonvaPcmTapProcessor { samples, _ ->
      tappedCount++
      tappedMax = maxOf(tappedMax, samples.maxOf { abs(it) })
    }.apply {
      tapEnabled = true
      configure(AudioFormat(48000, 2, C.ENCODING_PCM_FLOAT))
      flush()
    }
    val master = SonvaMasterVolumeAudioProcessor().apply {
      setMasterVolumePercent(180) // 1.8x boost downstream
      configure(AudioFormat(48000, 2, C.ENCODING_PCM_FLOAT))
      flush()
    }

    val frames = 1024
    val rawInput = generateStereoSineFloat(frames, 48000, 440.0, amp = 0.4f)
    val inBuf = ByteBuffer.allocateDirect(rawInput.size * 4).order(ByteOrder.nativeOrder())
    rawInput.forEach { inBuf.putFloat(it) }
    inBuf.flip()

    // Pipeline order matching PlaybackService: tap -> masterVolume
    tap.queueInput(inBuf)
    val afterTap = tap.output
    master.queueInput(afterTap)
    val afterMaster = master.output

    assertEquals(1, tappedCount)
    assertEquals(0.4f, tappedMax, 0.01f)
    var boostedMax = 0f
    while (afterMaster.hasRemaining()) {
      boostedMax = maxOf(boostedMax, abs(afterMaster.float))
    }
    assertEquals(0.72f, boostedMax, 0.02f)
  }
}
