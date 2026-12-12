package com.example.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.tanh

/**
 * Real-time Media3 [BaseAudioProcessor] implementing SONVA's PCM Boost (`101%..180%`)
 * with smooth click-free gain ramping and coupled multi-channel peak-limiting protection.
 *
 * Placement in `DefaultAudioSink`:
 *   Decoder -> [SonvaPcmTapProcessor] -> [SonvaMasterVolumeAudioProcessor] -> AudioTrack
 * Because it sits *after* [SonvaPcmTapProcessor], the visualizer reads pre-boost PCM and stays
 * completely stable regardless of Master Volume slider movement (0% through 180%).
 *
 * Gain curve:
 * - `0..100%`: unity reference (`1.0`). Normal `0..100%` attenuation is handled by `ExoPlayer.volume`.
 *   Once gain ramping and limiter release settle to `1.0`, processing switches to zero-overhead
 *   bit-exact pass-through (`outBuffer.put(inputBuffer)`).
 * - `101..150%`: boost up to `+50%` (`1.01..1.50`).
 * - `151..160%`: boost up to `+60%` (`1.51..1.60`).
 * - `161..180%`: boost up to `+80%` (`1.61..1.80`).
 * - `< 0%` or `> 180%`: rejected with [IllegalArgumentException].
 *
 * Signal protection math (applied on every frame when gain != 1.0 or limiter active):
 * 1. Linear per-frame volume ramp (`RAMP_TIME_SEC = 0.015s`) from `currentGain` toward `targetGain`,
 *    preventing clicks/zipper noise while converging to exact `1.0` in finite time.
 * 2. Coupled all-channel peak detection: `peak = max_c(|x[c] * currentGain|)` so stereo/surround
 *    imaging never shifts during gain reduction.
 * 3. Feedforward Peak-Hold + Attack + Release envelope follower:
 *    - Threshold `LIMITER_THRESHOLD = 0.95` (~ `-0.45 dBFS`).
 *    - `requiredGain = if (peak > T) T / peak else 1.0`.
 *    - Attack (`tau_a = 0.2 ms`): rapid gain reduction on overshoots + resets `holdSamples` (`10 ms`).
 *    - Hold (`10 ms`): holds gain steady across low-frequency half-cycles so steady boosted tones
 *      remain purely linearly scaled with negligible harmonic distortion.
 *    - Release (`tau_r = 60 ms`): smooth gain recovery back toward `1.0`.
 * 4. `C^1` soft-knee safety ceiling (`KNEE = 0.96`, `CEILING = 0.999`):
 *    For `|z| <= 0.96`: exact `z` (zero waveshaping distortion).
 *    For `|z| > 0.96` (only during the sub-millisecond attack of an instantaneous full-scale step):
 *    `out = sign(z) * (KNEE + (CEILING - KNEE) * tanh((|z| - KNEE) / (CEILING - KNEE)))`,
 *    strictly bounded inside `(-0.999, +0.999)` — preventing hard clipping and 16-bit wrap-around.
 *
 * Note: Digital peak limiting prevents DAC/integer clipping and distortion; it does NOT guarantee a
 * safe acoustic dB SPL level on arbitrary headphones/amplifiers.
 */
@UnstableApi
class SonvaMasterVolumeAudioProcessor : BaseAudioProcessor() {

  companion object {
    const val MIN_PERCENT = SonvaMasterVolumeControl.MIN_PERCENT
    const val DEFAULT_PERCENT = SonvaMasterVolumeControl.DEFAULT_PERCENT
    const val MAX_PERCENT = SonvaMasterVolumeControl.MAX_PERCENT

    private const val MAX_CHANNELS = 16
    private const val RAMP_TIME_SEC = 0.015
    private const val LIMITER_THRESHOLD = 0.95
    private const val ATTACK_TIME_SEC = 0.0002
    private const val HOLD_TIME_SEC = 0.010
    private const val RELEASE_TIME_SEC = 0.060
    private const val SOFT_KNEE = 0.96
    private const val HARD_CEILING = 0.999
    private const val SOFT_HEADROOM = HARD_CEILING - SOFT_KNEE

    fun isValidPercent(percent: Int): Boolean = SonvaMasterVolumeControl.isValidPercent(percent)

    fun linearGainForPercent(percent: Int): Double =
      SonvaMasterVolumeControl.pcmGainForPercent(percent)
  }

  @Volatile
  private var targetVolumePercent: Int = DEFAULT_PERCENT

  @Volatile
  private var targetGain: Double = 1.0

  // Audio-thread processing state (primitive fields, zero per-frame allocations)
  private var sampleRateHz: Int = 44100
  private var channelCount: Int = 2
  private var encoding: Int = C.ENCODING_PCM_16BIT
  private var frameScratch = DoubleArray(MAX_CHANNELS)

  private var currentGain: Double = 1.0
  private var limiterEnv: Double = 1.0
  private var holdRemainingSamples: Int = 0

  private var maxGainStepPerSample: Double = 1.0 / (RAMP_TIME_SEC * 44100.0)
  private var attackAlpha: Double = 1.0
  private var releaseAlpha: Double = 1.0
  private var holdDurationSamples: Int = 441

  val currentTargetPercent: Int
    get() = targetVolumePercent

  /**
   * Updates the target master volume (`0..180`). Thread-safe and live-applicable while playing
   * without recreating ExoPlayer. Rejects any value outside `0..180` with [IllegalArgumentException].
   */
  fun setMasterVolumePercent(percent: Int) {
    val gain = linearGainForPercent(percent)
    targetVolumePercent = percent
    targetGain = gain
  }

  /**
   * Convenience setter that clamps out-of-range values into `0..180` before applying.
   */
  fun setMasterVolumePercentClamped(percent: Int): Int {
    val clamped = percent.coerceIn(MIN_PERCENT, MAX_PERCENT)
    setMasterVolumePercent(clamped)
    return clamped
  }

  override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
    val enc = inputAudioFormat.encoding
    if (enc != C.ENCODING_PCM_16BIT && enc != C.ENCODING_PCM_FLOAT) {
      return AudioFormat.NOT_SET
    }
    if (inputAudioFormat.channelCount < 1) {
      return AudioFormat.NOT_SET
    }
    sampleRateHz = inputAudioFormat.sampleRate.coerceAtLeast(8000)
    channelCount = inputAudioFormat.channelCount
    encoding = enc
    if (frameScratch.size < channelCount) {
      frameScratch = DoubleArray(channelCount)
    }
    recomputeTimeConstants()
    currentGain = targetGain
    limiterEnv = 1.0
    holdRemainingSamples = 0
    return inputAudioFormat
  }

  override fun queueInput(inputBuffer: ByteBuffer) {
    val remaining = inputBuffer.remaining()
    if (remaining == 0) return

    val desiredGain = targetGain
    val isUnityTransparent =
      desiredGain == 1.0 &&
        currentGain == 1.0 &&
        limiterEnv >= 0.999999 &&
        holdRemainingSamples == 0

    // At 100% with settled ramp and idle limiter, pass bytes through completely untouched.
    // Media3 BaseAudioProcessor.replaceOutputBuffer returns ByteOrder.nativeOrder().
    if (isUnityTransparent && inputBuffer.order() == ByteOrder.nativeOrder()) {
      val outBuffer = replaceOutputBuffer(remaining)
      outBuffer.put(inputBuffer)
      outBuffer.flip()
      return
    }

    val inputOrder = inputBuffer.order()
    val readView = inputBuffer.asReadOnlyBuffer().order(inputOrder)
    val outBuffer = replaceOutputBuffer(remaining)
    val outputOrder = outBuffer.order()
    // Ensure output respects nativeOrder() required by Media3 AudioProcessor contract
    if (outputOrder != ByteOrder.nativeOrder()) {
      outBuffer.order(ByteOrder.nativeOrder())
    }

    if (isUnityTransparent) {
      // Byte order normalization pass-through without modifying sample magnitudes
      copyOrderNormalized(readView, outBuffer)
    } else {
      processPcmBuffer(readView, outBuffer, desiredGain)
    }

    inputBuffer.position(inputBuffer.limit())
    outBuffer.flip()
  }

  override fun onFlush() {
    currentGain = targetGain
    limiterEnv = 1.0
    holdRemainingSamples = 0
  }

  override fun onReset() {
    currentGain = targetGain
    limiterEnv = 1.0
    holdRemainingSamples = 0
  }

  private fun recomputeTimeConstants() {
    val sr = sampleRateHz.toDouble()
    maxGainStepPerSample = 1.0 / (RAMP_TIME_SEC * sr)
    attackAlpha = 1.0 - exp(-1.0 / (ATTACK_TIME_SEC * sr))
    releaseAlpha = 1.0 - exp(-1.0 / (RELEASE_TIME_SEC * sr))
    holdDurationSamples = max(1, (HOLD_TIME_SEC * sr).roundToInt())
  }

  private fun copyOrderNormalized(inBuf: ByteBuffer, outBuf: ByteBuffer) {
    when (encoding) {
      C.ENCODING_PCM_16BIT -> {
        while (inBuf.remaining() >= 2 && outBuf.remaining() >= 2) {
          outBuf.putShort(inBuf.short)
        }
      }
      C.ENCODING_PCM_FLOAT -> {
        while (inBuf.remaining() >= 4 && outBuf.remaining() >= 4) {
          outBuf.putFloat(inBuf.float)
        }
      }
    }
    while (inBuf.hasRemaining() && outBuf.hasRemaining()) {
      outBuf.put(inBuf.get())
    }
  }

  private fun processPcmBuffer(inBuf: ByteBuffer, outBuf: ByteBuffer, desiredGain: Double) {
    val chCount = channelCount
    when (encoding) {
      C.ENCODING_PCM_16BIT -> {
        val frameBytes = chCount * 2
        val totalFrames = inBuf.remaining() / frameBytes
        for (f in 0 until totalFrames) {
          for (ch in 0 until chCount) {
            frameScratch[ch] = inBuf.short.toDouble() / 32768.0
          }
          processFrameInPlace(chCount, desiredGain)
          for (ch in 0 until chCount) {
            val s = frameScratch[ch]
            val q = if (s >= 0.0) {
              (s * 32767.0).roundToInt().coerceIn(0, 32767)
            } else {
              (s * 32768.0).roundToInt().coerceIn(-32768, 0)
            }
            outBuf.putShort(q.toShort())
          }
        }
      }
      C.ENCODING_PCM_FLOAT -> {
        val frameBytes = chCount * 4
        val totalFrames = inBuf.remaining() / frameBytes
        for (f in 0 until totalFrames) {
          for (ch in 0 until chCount) {
            val raw = inBuf.float.toDouble()
            frameScratch[ch] = if (raw.isFinite()) raw else 0.0
          }
          processFrameInPlace(chCount, desiredGain)
          for (ch in 0 until chCount) {
            outBuf.putFloat(frameScratch[ch].toFloat())
          }
        }
      }
    }
    while (inBuf.hasRemaining() && outBuf.hasRemaining()) {
      outBuf.put(inBuf.get())
    }
  }

  private fun processFrameInPlace(chCount: Int, desiredGain: Double) {
    // 1. Click-free linear volume ramp toward desiredGain
    val diff = desiredGain - currentGain
    currentGain = when {
      abs(diff) <= maxGainStepPerSample -> desiredGain
      diff > 0.0 -> currentGain + maxGainStepPerSample
      else -> currentGain - maxGainStepPerSample
    }

    // Exact mute fast path once ramp reaches 0.0
    if (currentGain <= 0.0) {
      for (ch in 0 until chCount) {
        frameScratch[ch] = 0.0
      }
      if (limiterEnv < 1.0) {
        limiterEnv += releaseAlpha * (1.0 - limiterEnv)
        if (limiterEnv > 0.999999) limiterEnv = 1.0
      }
      holdRemainingSamples = 0
      return
    }

    // 2. Apply volume gain & find stereo/multi-channel linked frame peak
    var linkedPeak = 0.0
    for (ch in 0 until chCount) {
      val scaled = frameScratch[ch] * currentGain
      frameScratch[ch] = scaled
      val absScaled = abs(scaled)
      if (absScaled > linkedPeak) {
        linkedPeak = absScaled
      }
    }

    // 3. Coupled Peak-Hold + Attack/Release Limiter
    val requiredLimGain = if (linkedPeak > LIMITER_THRESHOLD) {
      LIMITER_THRESHOLD / linkedPeak
    } else {
      1.0
    }

    if (requiredLimGain < limiterEnv) {
      limiterEnv += attackAlpha * (requiredLimGain - limiterEnv)
      holdRemainingSamples = holdDurationSamples
    } else if (holdRemainingSamples > 0) {
      holdRemainingSamples--
    } else if (requiredLimGain > limiterEnv) {
      limiterEnv += releaseAlpha * (requiredLimGain - limiterEnv)
      if (limiterEnv > 0.999999 && requiredLimGain == 1.0) {
        limiterEnv = 1.0
      }
    }

    // 4. Apply linked limiter gain + C1 soft-knee safety ceiling
    val env = limiterEnv
    for (ch in 0 until chCount) {
      frameScratch[ch] = applySoftCeiling(frameScratch[ch] * env)
    }
  }

  private fun applySoftCeiling(x: Double): Double {
    val absX = abs(x)
    if (absX <= SOFT_KNEE) return x
    val limited = SOFT_KNEE + SOFT_HEADROOM * tanh((absX - SOFT_KNEE) / SOFT_HEADROOM)
    return if (x >= 0.0) limited else -limited
  }
}
