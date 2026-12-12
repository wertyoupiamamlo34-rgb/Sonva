package com.example.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.example.data.model.BassBoostMode
import com.example.data.model.EqualizerState
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Zero-HAL, real-time 64-bit floating-point Media3 [BaseAudioProcessor] implementing:
 * - 10-band Parametric Peaking EQ (32Hz..16kHz)
 * - Pro Bass Booster (Low-Shelf / Punch Bell + psychoacoustic sub-harmonic warmth per [BassBoostMode])
 * - Treble High-Shelf (5.5kHz)
 * - Stereo Mid-Side Virtualizer width matrix
 * - C1-smooth soft-knee anti-clipping limiter
 *
 * Runs directly inside ExoPlayer's audio pipeline before [SonvaPcmTapProcessor], guaranteeing
 * unmistakable, consistent DSP across all Android hardware, headphones, Bluetooth, and emulators.
 */
@UnstableApi
class SonvaDspAudioProcessor : BaseAudioProcessor() {

  private companion object {
    const val EQ_BAND_COUNT = 10
    const val MAX_CHANNELS = 8
    val EQ_FREQUENCIES_HZ = doubleArrayOf(
      32.0, 64.0, 125.0, 250.0, 500.0, 1000.0, 2000.0, 4000.0, 8000.0, 16000.0,
    )
    const val EQ_Q = 1.414
  }

  private class BiquadFilter {
    var active = false
    var b0 = 1.0
    var b1 = 0.0
    var b2 = 0.0
    var a1 = 0.0
    var a2 = 0.0

    // Direct Form II Transposed state per channel
    val z1 = DoubleArray(MAX_CHANNELS)
    val z2 = DoubleArray(MAX_CHANNELS)

    fun resetState() {
      z1.fill(0.0)
      z2.fill(0.0)
    }

    fun setBypass() {
      active = false
      b0 = 1.0; b1 = 0.0; b2 = 0.0; a1 = 0.0; a2 = 0.0
    }

    fun setPeaking(freqHz: Double, q: Double, gainDb: Double, sampleRate: Double) {
      if (abs(gainDb) < 0.05) {
        setBypass()
        return
      }
      val safeFreq = freqHz.coerceIn(20.0, sampleRate * 0.45)
      val amp = 10.0.pow(gainDb / 40.0)
      val w0 = 2.0 * PI * safeFreq / sampleRate
      val cosW0 = cos(w0)
      val sinW0 = sin(w0)
      val alpha = sinW0 / (2.0 * q.coerceAtLeast(0.2))

      val nb0 = 1.0 + alpha * amp
      val nb1 = -2.0 * cosW0
      val nb2 = 1.0 - alpha * amp
      val na0 = 1.0 + alpha / amp
      val na1 = -2.0 * cosW0
      val na2 = 1.0 - alpha / amp

      val invA0 = 1.0 / na0
      b0 = nb0 * invA0
      b1 = nb1 * invA0
      b2 = nb2 * invA0
      a1 = na1 * invA0
      a2 = na2 * invA0
      active = true
    }

    fun setLowShelf(freqHz: Double, slope: Double, gainDb: Double, sampleRate: Double) {
      if (abs(gainDb) < 0.05) {
        setBypass()
        return
      }
      val safeFreq = freqHz.coerceIn(20.0, sampleRate * 0.45)
      val amp = 10.0.pow(gainDb / 40.0)
      val w0 = 2.0 * PI * safeFreq / sampleRate
      val cosW0 = cos(w0)
      val sinW0 = sin(w0)
      val inner = ((amp + 1.0 / amp) * (1.0 / slope.coerceIn(0.25, 2.0) - 1.0) + 2.0).coerceAtLeast(0.0001)
      val alpha = sinW0 * 0.5 * sqrt(inner)
      val twoSqrtAAlpha = 2.0 * sqrt(amp) * alpha

      val nb0 = amp * ((amp + 1.0) - (amp - 1.0) * cosW0 + twoSqrtAAlpha)
      val nb1 = 2.0 * amp * ((amp - 1.0) - (amp + 1.0) * cosW0)
      val nb2 = amp * ((amp + 1.0) - (amp - 1.0) * cosW0 - twoSqrtAAlpha)
      val na0 = (amp + 1.0) + (amp - 1.0) * cosW0 + twoSqrtAAlpha
      val na1 = -2.0 * ((amp - 1.0) + (amp + 1.0) * cosW0)
      val na2 = (amp + 1.0) + (amp - 1.0) * cosW0 - twoSqrtAAlpha

      val invA0 = 1.0 / na0
      b0 = nb0 * invA0
      b1 = nb1 * invA0
      b2 = nb2 * invA0
      a1 = na1 * invA0
      a2 = na2 * invA0
      active = true
    }

    fun setHighShelf(freqHz: Double, slope: Double, gainDb: Double, sampleRate: Double) {
      if (abs(gainDb) < 0.05) {
        setBypass()
        return
      }
      val safeFreq = freqHz.coerceIn(20.0, sampleRate * 0.45)
      val amp = 10.0.pow(gainDb / 40.0)
      val w0 = 2.0 * PI * safeFreq / sampleRate
      val cosW0 = cos(w0)
      val sinW0 = sin(w0)
      val inner = ((amp + 1.0 / amp) * (1.0 / slope.coerceIn(0.25, 2.0) - 1.0) + 2.0).coerceAtLeast(0.0001)
      val alpha = sinW0 * 0.5 * sqrt(inner)
      val twoSqrtAAlpha = 2.0 * sqrt(amp) * alpha

      val nb0 = amp * ((amp + 1.0) + (amp - 1.0) * cosW0 + twoSqrtAAlpha)
      val nb1 = -2.0 * amp * ((amp - 1.0) + (amp + 1.0) * cosW0)
      val nb2 = amp * ((amp + 1.0) + (amp - 1.0) * cosW0 - twoSqrtAAlpha)
      val na0 = (amp + 1.0) - (amp - 1.0) * cosW0 + twoSqrtAAlpha
      val na1 = 2.0 * ((amp - 1.0) - (amp + 1.0) * cosW0)
      val na2 = (amp + 1.0) - (amp - 1.0) * cosW0 - twoSqrtAAlpha

      val invA0 = 1.0 / na0
      b0 = nb0 * invA0
      b1 = nb1 * invA0
      b2 = nb2 * invA0
      a1 = na1 * invA0
      a2 = na2 * invA0
      active = true
    }

    fun process(sample: Double, ch: Int): Double {
      if (!active) return sample
      val out = b0 * sample + z1[ch]
      z1[ch] = b1 * sample - a1 * out + z2[ch]
      z2[ch] = b2 * sample - a2 * out
      return out
    }
  }

  @Volatile private var pendingState: EqualizerState = EqualizerState()
  @Volatile private var stateVersion: Long = 1L

  private var appliedVersion: Long = -1L
  private var appliedSampleRateHz: Int = -1
  private var sampleRateHz: Int = 44100
  private var channelCount: Int = 2
  private var encoding: Int = C.ENCODING_PCM_16BIT

  private val eqFilters = Array(EQ_BAND_COUNT) { BiquadFilter() }
  private val bassPrimaryFilter = BiquadFilter()
  private val bassSecondaryFilter = BiquadFilter()
  private val trebleFilter = BiquadFilter()

  private var dspEnabled = false
  private var anyFilterActive = false
  private var harmonicDrive = 0.0
  private var harmonicAlpha = 0.015
  private val lowPassState = DoubleArray(MAX_CHANNELS)
  private var stereoWidth = 1.0
  private var inputTrimGain = 1.0

  private val frameWorkBuffer = DoubleArray(MAX_CHANNELS)

  fun updateState(state: EqualizerState) {
    pendingState = state
    stateVersion++
  }

  override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
    val enc = inputAudioFormat.encoding
    if (enc != C.ENCODING_PCM_16BIT && enc != C.ENCODING_PCM_FLOAT) {
      return AudioFormat.NOT_SET
    }
    if (inputAudioFormat.channelCount !in 1..MAX_CHANNELS) {
      return AudioFormat.NOT_SET
    }
    sampleRateHz = inputAudioFormat.sampleRate.coerceAtLeast(8000)
    channelCount = inputAudioFormat.channelCount
    encoding = enc
    resetAllFilterStates()
    appliedSampleRateHz = -1
    return inputAudioFormat
  }

  override fun queueInput(inputBuffer: ByteBuffer) {
    val remaining = inputBuffer.remaining()
    if (remaining == 0) return

    syncCoefficientsIfNeeded()

    if (!dspEnabled || !anyFilterActive) {
      val outBuffer = replaceOutputBuffer(remaining)
      outBuffer.put(inputBuffer)
      outBuffer.flip()
      return
    }

    val readView = inputBuffer.asReadOnlyBuffer().order(ByteOrder.LITTLE_ENDIAN)
    val outBuffer = replaceOutputBuffer(remaining).order(ByteOrder.LITTLE_ENDIAN)
    processPcmBuffer(readView, outBuffer)
    inputBuffer.position(inputBuffer.limit())
    outBuffer.flip()
  }

  /**
   * Direct unit-testable interleaved PCM float processor (channels <= MAX_CHANNELS).
   */
  internal fun processInterleavedFloatForTest(
    samples: FloatArray,
    sampleRate: Int,
    channels: Int,
  ) {
    sampleRateHz = sampleRate.coerceAtLeast(8000)
    channelCount = channels.coerceIn(1, MAX_CHANNELS)
    syncCoefficientsIfNeeded()
    if (!dspEnabled || !anyFilterActive) return

    val totalFrames = samples.size / channelCount
    var idx = 0
    for (f in 0 until totalFrames) {
      for (ch in 0 until channelCount) {
        frameWorkBuffer[ch] = samples[idx + ch].toDouble()
      }
      processFrameInPlace(channelCount)
      for (ch in 0 until channelCount) {
        samples[idx + ch] = frameWorkBuffer[ch].toFloat().coerceIn(-1f, 1f)
      }
      idx += channelCount
    }
  }

  override fun onFlush() {
    resetAllFilterStates()
  }

  override fun onReset() {
    resetAllFilterStates()
  }

  private fun resetAllFilterStates() {
    for (filter in eqFilters) filter.resetState()
    bassPrimaryFilter.resetState()
    bassSecondaryFilter.resetState()
    trebleFilter.resetState()
    lowPassState.fill(0.0)
  }

  private fun syncCoefficientsIfNeeded() {
    val targetVer = stateVersion
    if (appliedVersion == targetVer && appliedSampleRateHz == sampleRateHz) return
    appliedVersion = targetVer
    appliedSampleRateHz = sampleRateHz

    val st = pendingState
    val sr = sampleRateHz.toDouble()
    dspEnabled = st.enabled
    if (!st.enabled) {
      anyFilterActive = false
      return
    }

    var activeFound = false
    for (i in 0 until EQ_BAND_COUNT) {
      val db = st.bandsDb.getOrElse(i) { 0f }.coerceIn(-12f, 12f).toDouble()
      eqFilters[i].setPeaking(EQ_FREQUENCIES_HZ[i], EQ_Q, db, sr)
      if (eqFilters[i].active) activeFound = true
    }

    val bassDb = st.bassDb.coerceIn(0f, 10f).toDouble()
    if (bassDb > 0.05) {
      activeFound = true
      when (st.bassMode) {
        BassBoostMode.DEEP -> {
          bassPrimaryFilter.setLowShelf(65.0, 0.85, bassDb * 1.25, sr)
          bassSecondaryFilter.setPeaking(220.0, 1.1, -bassDb * 0.22, sr)
        }
        BassBoostMode.WARM -> {
          bassPrimaryFilter.setLowShelf(100.0, 0.78, bassDb * 1.20, sr)
          bassSecondaryFilter.setBypass()
        }
        BassBoostMode.PUNCHY -> {
          bassPrimaryFilter.setPeaking(105.0, 1.05, bassDb * 1.20, sr)
          bassSecondaryFilter.setLowShelf(55.0, 0.85, bassDb * 0.55, sr)
        }
      }
      harmonicDrive = (bassDb / 10.0) * 0.22
      val cutoffHz = when (st.bassMode) {
        BassBoostMode.DEEP -> 95.0
        BassBoostMode.WARM -> 120.0
        BassBoostMode.PUNCHY -> 145.0
      }
      harmonicAlpha = (2.0 * PI * cutoffHz / sr).coerceIn(0.002, 0.25)
    } else {
      bassPrimaryFilter.setBypass()
      bassSecondaryFilter.setBypass()
      harmonicDrive = 0.0
    }

    val trebleDb = st.trebleDb.coerceIn(-10f, 10f).toDouble()
    trebleFilter.setHighShelf(5500.0, 0.75, trebleDb * 1.1, sr)
    if (trebleFilter.active) activeFound = true

    stereoWidth = if (st.virtualizerEnabled && st.virtualBass > 0.05f) {
      activeFound = true
      1.0 + (st.virtualBass.coerceIn(0f, 10f) / 10.0) * 0.85
    } else {
      1.0
    }

    // Slight headroom trim only at heavy boosts so dynamic range stays musical before soft limiter
    inputTrimGain = if (bassDb > 2.0) {
      10.0.pow(-((bassDb - 2.0) * 0.18).coerceIn(0.0, 2.0) / 20.0)
    } else {
      1.0
    }

    anyFilterActive = activeFound
  }

  private fun processPcmBuffer(inBuf: ByteBuffer, outBuf: ByteBuffer) {
    val chCount = channelCount
    when (encoding) {
      C.ENCODING_PCM_16BIT -> {
        val totalFrames = inBuf.remaining() / (chCount * 2)
        for (f in 0 until totalFrames) {
          for (ch in 0 until chCount) {
            frameWorkBuffer[ch] = inBuf.short.toDouble() / 32768.0
          }
          processFrameInPlace(chCount)
          for (ch in 0 until chCount) {
            val scaled = (frameWorkBuffer[ch] * 32767.0).toInt().coerceIn(-32768, 32767).toShort()
            outBuf.putShort(scaled)
          }
        }
        // Copy any trailing partial bytes safely if present
        while (inBuf.hasRemaining() && outBuf.hasRemaining()) {
          outBuf.put(inBuf.get())
        }
      }
      C.ENCODING_PCM_FLOAT -> {
        val totalFrames = inBuf.remaining() / (chCount * 4)
        for (f in 0 until totalFrames) {
          for (ch in 0 until chCount) {
            frameWorkBuffer[ch] = inBuf.float.toDouble()
          }
          processFrameInPlace(chCount)
          for (ch in 0 until chCount) {
            outBuf.putFloat(frameWorkBuffer[ch].toFloat().coerceIn(-1f, 1f))
          }
        }
        while (inBuf.hasRemaining() && outBuf.hasRemaining()) {
          outBuf.put(inBuf.get())
        }
      }
    }
  }

  private fun processFrameInPlace(chCount: Int) {
    for (ch in 0 until chCount) {
      var s = frameWorkBuffer[ch] * inputTrimGain

      // 1. 10-band Parametric EQ
      for (b in 0 until EQ_BAND_COUNT) {
        val filter = eqFilters[b]
        if (filter.active) {
          s = filter.process(s, ch)
        }
      }

      // 2. Pro Bass Booster Shelf/Punch + psychoacoustic sub-harmonic saturation
      if (bassPrimaryFilter.active) {
        s = bassPrimaryFilter.process(s, ch)
      }
      if (bassSecondaryFilter.active) {
        s = bassSecondaryFilter.process(s, ch)
      }
      if (harmonicDrive > 0.0) {
        val lp = lowPassState[ch] + harmonicAlpha * (s - lowPassState[ch])
        lowPassState[ch] = lp
        // Odd-symmetric harmonic generation for deep perceived bass on small speakers & headphones
        val harmonics = tanh(lp * 2.2) - lp * 0.75
        s += harmonics * harmonicDrive
      }

      // 3. Treble High-Shelf
      if (trebleFilter.active) {
        s = trebleFilter.process(s, ch)
      }

      frameWorkBuffer[ch] = s
    }

    // 4. Stereo Mid-Side Virtualizer width enhancement
    if (chCount == 2 && stereoWidth != 1.0) {
      val l = frameWorkBuffer[0]
      val r = frameWorkBuffer[1]
      val mid = 0.5 * (l + r)
      val side = 0.5 * (l - r) * stereoWidth
      frameWorkBuffer[0] = mid + side
      frameWorkBuffer[1] = mid - side
    }

    // 5. C1-smooth soft-knee ceiling protection (bit-transparent below 0.82, never clips)
    for (ch in 0 until chCount) {
      frameWorkBuffer[ch] = softLimit(frameWorkBuffer[ch])
    }
  }

  private fun softLimit(x: Double): Double {
    val threshold = 0.82
    val absX = abs(x)
    if (absX <= threshold) return x
    val headroom = 0.175
    val limited = threshold + headroom * tanh((absX - threshold) / headroom)
    return if (x >= 0.0) limited else -limited
  }
}
