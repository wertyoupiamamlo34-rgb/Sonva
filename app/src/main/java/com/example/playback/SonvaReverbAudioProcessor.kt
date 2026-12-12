package com.example.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.example.playback.pegel.ReverbRoom
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Real-time stereo Freeverb/Schroeder room-reverb [BaseAudioProcessor] running inside ExoPlayer's
 * `DefaultAudioSink` PCM pipeline (`pcmTapProcessor -> reverbProcessor -> masterVolumeProcessor`).
 *
 * Android's native `PresetReverb` is an auxiliary session-0 effect (`AuxEffectInfo`) whose
 * hardware implementation is frequently silent, attenuated, or unavailable on OEM audio HALs
 * (and disabled on Global Mix fallback). Processing decoded PCM directly in-pipeline guarantees
 * consistent, click-free room acoustics across all 6 [ReverbRoom] presets on every device while
 * keeping bit-exact zero-overhead pass-through when [ReverbRoom.NONE] is selected.
 */
@UnstableApi
class SonvaReverbAudioProcessor : BaseAudioProcessor() {

  private data class RoomProfile(
    val sizeScale: Float,
    val feedback: Float,
    val damp: Float,
    val wetGain: Float,
    val dryGain: Float,
  )

  companion object {
    private const val REFERENCE_SAMPLE_RATE = 44100f
    private const val STEREO_SPREAD_SAMPLES_AT_44K = 23
    private const val RAMP_TIME_SEC = 0.020f
    private const val TAIL_SILENCE_EPSILON = 1e-5f

    // Classic prime Freeverb comb & allpass lengths at 44.1 kHz
    private val COMB_TUNINGS_44K = intArrayOf(1116, 1188, 1277, 1356)
    private val ALLPASS_TUNINGS_44K = intArrayOf(556, 441)
    private const val ALLPASS_FEEDBACK = 0.5f

    private fun profileFor(room: ReverbRoom): RoomProfile = when (room) {
      ReverbRoom.NONE -> RoomProfile(
        sizeScale = 1.0f,
        feedback = 0f,
        damp = 0.5f,
        wetGain = 0f,
        dryGain = 1.0f,
      )
      ReverbRoom.SMALL_ROOM -> RoomProfile(
        sizeScale = 0.55f,
        feedback = 0.68f,
        damp = 0.45f,
        wetGain = 0.24f,
        dryGain = 0.94f,
      )
      ReverbRoom.MEDIUM_ROOM -> RoomProfile(
        sizeScale = 0.78f,
        feedback = 0.76f,
        damp = 0.38f,
        wetGain = 0.30f,
        dryGain = 0.92f,
      )
      ReverbRoom.LARGE_ROOM -> RoomProfile(
        sizeScale = 1.00f,
        feedback = 0.82f,
        damp = 0.32f,
        wetGain = 0.35f,
        dryGain = 0.90f,
      )
      ReverbRoom.MEDIUM_HALL -> RoomProfile(
        sizeScale = 1.25f,
        feedback = 0.86f,
        damp = 0.26f,
        wetGain = 0.40f,
        dryGain = 0.88f,
      )
      ReverbRoom.LARGE_HALL -> RoomProfile(
        sizeScale = 1.55f,
        feedback = 0.90f,
        damp = 0.20f,
        wetGain = 0.46f,
        dryGain = 0.86f,
      )
      ReverbRoom.PLATE -> RoomProfile(
        sizeScale = 0.92f,
        feedback = 0.87f,
        damp = 0.12f,
        wetGain = 0.38f,
        dryGain = 0.89f,
      )
    }
  }

  @Volatile
  private var targetRoom: ReverbRoom = ReverbRoom.NONE

  val currentRoom: ReverbRoom
    get() = targetRoom

  private var sampleRateHz: Int = 44100
  private var channelCount: Int = 2
  private var encoding: Int = C.ENCODING_PCM_16BIT

  private var currentWet: Float = 0f
  private var currentDry: Float = 1f
  private var rampStepPerSample: Float = 1f / (RAMP_TIME_SEC * 44100f)
  private var activeTailEnergy: Float = 0f

  // Pre-allocated comb and allpass state for L and R channels (zero audio-thread allocations)
  private var combBuffersL: Array<FloatArray> = emptyArray()
  private var combBuffersR: Array<FloatArray> = emptyArray()
  private var combIdxL = IntArray(COMB_TUNINGS_44K.size)
  private var combIdxR = IntArray(COMB_TUNINGS_44K.size)
  private var combLenL = IntArray(COMB_TUNINGS_44K.size)
  private var combLenR = IntArray(COMB_TUNINGS_44K.size)
  private var combFilterL = FloatArray(COMB_TUNINGS_44K.size)
  private var combFilterR = FloatArray(COMB_TUNINGS_44K.size)

  private var allpassBuffersL: Array<FloatArray> = emptyArray()
  private var allpassBuffersR: Array<FloatArray> = emptyArray()
  private var allpassIdxL = IntArray(ALLPASS_TUNINGS_44K.size)
  private var allpassIdxR = IntArray(ALLPASS_TUNINGS_44K.size)
  private var allpassLenL = IntArray(ALLPASS_TUNINGS_44K.size)
  private var allpassLenR = IntArray(ALLPASS_TUNINGS_44K.size)

  private var configuredRoomForLengths: ReverbRoom? = null

  fun setRoom(room: ReverbRoom) {
    targetRoom = room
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
    rampStepPerSample = 1f / (RAMP_TIME_SEC * sampleRateHz.toFloat())

    allocateMaxDelayBuffers()
    val profile = profileFor(targetRoom)
    updateEffectiveDelayLengths(targetRoom, profile.sizeScale)
    currentWet = profile.wetGain
    currentDry = profile.dryGain
    activeTailEnergy = 0f
    return inputAudioFormat
  }

  private fun allocateMaxDelayBuffers() {
    val srScale = sampleRateHz.toFloat() / REFERENCE_SAMPLE_RATE
    val maxScale = 1.60f * srScale
    val spreadMax = max(1, (STEREO_SPREAD_SAMPLES_AT_44K * srScale).roundToInt())

    combBuffersL = Array(COMB_TUNINGS_44K.size) { i ->
      val cap = max(64, (COMB_TUNINGS_44K[i] * maxScale).roundToInt() + 16)
      FloatArray(cap)
    }
    combBuffersR = Array(COMB_TUNINGS_44K.size) { i ->
      val cap = max(64, (COMB_TUNINGS_44K[i] * maxScale).roundToInt() + spreadMax + 16)
      FloatArray(cap)
    }
    allpassBuffersL = Array(ALLPASS_TUNINGS_44K.size) { i ->
      val cap = max(32, (ALLPASS_TUNINGS_44K[i] * maxScale).roundToInt() + 16)
      FloatArray(cap)
    }
    allpassBuffersR = Array(ALLPASS_TUNINGS_44K.size) { i ->
      val cap = max(32, (ALLPASS_TUNINGS_44K[i] * maxScale).roundToInt() + spreadMax + 16)
      FloatArray(cap)
    }
    clearDelayState()
  }

  private fun updateEffectiveDelayLengths(room: ReverbRoom, sizeScale: Float) {
    if (configuredRoomForLengths == room && combBuffersL.isNotEmpty()) return
    configuredRoomForLengths = room
    if (combBuffersL.isEmpty()) return

    val srScale = (sampleRateHz.toFloat() / REFERENCE_SAMPLE_RATE) * sizeScale
    val spread = max(1, (STEREO_SPREAD_SAMPLES_AT_44K * (sampleRateHz.toFloat() / REFERENCE_SAMPLE_RATE)).roundToInt())

    for (i in COMB_TUNINGS_44K.indices) {
      val lenL = max(16, (COMB_TUNINGS_44K[i] * srScale).roundToInt())
        .coerceAtMost(combBuffersL[i].size)
      val lenR = max(16, ((COMB_TUNINGS_44K[i] * srScale).roundToInt() + spread))
        .coerceAtMost(combBuffersR[i].size)
      combLenL[i] = lenL
      combLenR[i] = lenR
      if (combIdxL[i] >= lenL) combIdxL[i] = 0
      if (combIdxR[i] >= lenR) combIdxR[i] = 0
    }
    for (i in ALLPASS_TUNINGS_44K.indices) {
      val lenL = max(8, (ALLPASS_TUNINGS_44K[i] * srScale).roundToInt())
        .coerceAtMost(allpassBuffersL[i].size)
      val lenR = max(8, ((ALLPASS_TUNINGS_44K[i] * srScale).roundToInt() + spread))
        .coerceAtMost(allpassBuffersR[i].size)
      allpassLenL[i] = lenL
      allpassLenR[i] = lenR
      if (allpassIdxL[i] >= lenL) allpassIdxL[i] = 0
      if (allpassIdxR[i] >= lenR) allpassIdxR[i] = 0
    }
  }

  private fun clearDelayState() {
    combBuffersL.forEach { it.fill(0f) }
    combBuffersR.forEach { it.fill(0f) }
    allpassBuffersL.forEach { it.fill(0f) }
    allpassBuffersR.forEach { it.fill(0f) }
    combIdxL.fill(0)
    combIdxR.fill(0)
    combFilterL.fill(0f)
    combFilterR.fill(0f)
    allpassIdxL.fill(0)
    allpassIdxR.fill(0)
    activeTailEnergy = 0f
  }

  override fun queueInput(inputBuffer: ByteBuffer) {
    val remaining = inputBuffer.remaining()
    if (remaining == 0) return

    val room = targetRoom
    val profile = profileFor(room)
    if (room != ReverbRoom.NONE) {
      updateEffectiveDelayLengths(room, profile.sizeScale)
    }

    val isBypass =
      room == ReverbRoom.NONE &&
        currentWet <= 1e-5f &&
        abs(currentDry - 1f) <= 1e-5f &&
        activeTailEnergy < TAIL_SILENCE_EPSILON

    if (isBypass && inputBuffer.order() == ByteOrder.nativeOrder()) {
      val outBuffer = replaceOutputBuffer(remaining)
      outBuffer.put(inputBuffer)
      outBuffer.flip()
      return
    }

    val inputOrder = inputBuffer.order()
    val readView = inputBuffer.asReadOnlyBuffer().order(inputOrder)
    val outBuffer = replaceOutputBuffer(remaining)
    if (outBuffer.order() != ByteOrder.nativeOrder()) {
      outBuffer.order(ByteOrder.nativeOrder())
    }

    if (isBypass) {
      copyOrderNormalized(readView, outBuffer)
    } else {
      processPcm(readView, outBuffer, profile)
    }

    inputBuffer.position(inputBuffer.limit())
    outBuffer.flip()
  }

  override fun onFlush() {
    clearDelayState()
    val profile = profileFor(targetRoom)
    currentWet = profile.wetGain
    currentDry = profile.dryGain
  }

  override fun onReset() {
    clearDelayState()
    configuredRoomForLengths = null
    val profile = profileFor(targetRoom)
    currentWet = profile.wetGain
    currentDry = profile.dryGain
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

  private fun processPcm(inBuf: ByteBuffer, outBuf: ByteBuffer, profile: RoomProfile) {
    val chCount = channelCount
    val feedback = profile.feedback
    val damp1 = profile.damp
    val damp2 = 1f - damp1
    val targetWet = profile.wetGain
    val targetDry = profile.dryGain
    var peakWet = 0f

    when (encoding) {
      C.ENCODING_PCM_16BIT -> {
        val frameBytes = chCount * 2
        val totalFrames = inBuf.remaining() / frameBytes
        for (f in 0 until totalFrames) {
          val dryL = inBuf.short.toFloat() / 32768f
          val dryR = if (chCount >= 2) inBuf.short.toFloat() / 32768f else dryL
          val inputMono = (dryL + dryR) * 0.5f * 0.25f

          stepWetDryRamp(targetWet, targetDry)
          val wetL = processChannelL(inputMono, feedback, damp1, damp2)
          val wetR = if (chCount >= 2) processChannelR(inputMono, feedback, damp1, damp2) else wetL
          peakWet = max(peakWet, max(abs(wetL), abs(wetR)))

          val outL = (dryL * currentDry + wetL * currentWet).coerceIn(-1f, 1f)
          outBuf.putShort(floatToPcm16(outL))
          if (chCount >= 2) {
            val outR = (dryR * currentDry + wetR * currentWet).coerceIn(-1f, 1f)
            outBuf.putShort(floatToPcm16(outR))
          }
          for (ch in 2 until chCount) {
            outBuf.putShort(inBuf.short)
          }
        }
      }
      C.ENCODING_PCM_FLOAT -> {
        val frameBytes = chCount * 4
        val totalFrames = inBuf.remaining() / frameBytes
        for (f in 0 until totalFrames) {
          val rawL = inBuf.float
          val dryL = if (rawL.isFinite()) rawL else 0f
          val rawR = if (chCount >= 2) inBuf.float else dryL
          val dryR = if (rawR.isFinite()) rawR else 0f
          val inputMono = (dryL + dryR) * 0.5f * 0.25f

          stepWetDryRamp(targetWet, targetDry)
          val wetL = processChannelL(inputMono, feedback, damp1, damp2)
          val wetR = if (chCount >= 2) processChannelR(inputMono, feedback, damp1, damp2) else wetL
          peakWet = max(peakWet, max(abs(wetL), abs(wetR)))

          outBuf.putFloat((dryL * currentDry + wetL * currentWet).coerceIn(-1.5f, 1.5f))
          if (chCount >= 2) {
            outBuf.putFloat((dryR * currentDry + wetR * currentWet).coerceIn(-1.5f, 1.5f))
          }
          for (ch in 2 until chCount) {
            outBuf.putFloat(inBuf.float)
          }
        }
      }
    }

    activeTailEnergy = peakWet
    while (inBuf.hasRemaining() && outBuf.hasRemaining()) {
      outBuf.put(inBuf.get())
    }
  }

  private fun stepWetDryRamp(targetWet: Float, targetDry: Float) {
    val wetDiff = targetWet - currentWet
    currentWet = when {
      abs(wetDiff) <= rampStepPerSample -> targetWet
      wetDiff > 0f -> currentWet + rampStepPerSample
      else -> currentWet - rampStepPerSample
    }
    val dryDiff = targetDry - currentDry
    currentDry = when {
      abs(dryDiff) <= rampStepPerSample -> targetDry
      dryDiff > 0f -> currentDry + rampStepPerSample
      else -> currentDry - rampStepPerSample
    }
  }

  private fun processChannelL(input: Float, feedback: Float, damp1: Float, damp2: Float): Float {
    var acc = 0f
    for (i in COMB_TUNINGS_44K.indices) {
      val buf = combBuffersL[i]
      val idx = combIdxL[i]
      val out = buf[idx]
      val store = out * damp2 + combFilterL[i] * damp1
      combFilterL[i] = store
      buf[idx] = input + store * feedback
      val nextIdx = idx + 1
      combIdxL[i] = if (nextIdx >= combLenL[i]) 0 else nextIdx
      acc += out
    }
    var signal = acc
    for (i in ALLPASS_TUNINGS_44K.indices) {
      val buf = allpassBuffersL[i]
      val idx = allpassIdxL[i]
      val bufOut = buf[idx]
      val y = -signal + bufOut
      buf[idx] = signal + bufOut * ALLPASS_FEEDBACK
      val nextIdx = idx + 1
      allpassIdxL[i] = if (nextIdx >= allpassLenL[i]) 0 else nextIdx
      signal = y
    }
    return signal
  }

  private fun processChannelR(input: Float, feedback: Float, damp1: Float, damp2: Float): Float {
    var acc = 0f
    for (i in COMB_TUNINGS_44K.indices) {
      val buf = combBuffersR[i]
      val idx = combIdxR[i]
      val out = buf[idx]
      val store = out * damp2 + combFilterR[i] * damp1
      combFilterR[i] = store
      buf[idx] = input + store * feedback
      val nextIdx = idx + 1
      combIdxR[i] = if (nextIdx >= combLenR[i]) 0 else nextIdx
      acc += out
    }
    var signal = acc
    for (i in ALLPASS_TUNINGS_44K.indices) {
      val buf = allpassBuffersR[i]
      val idx = allpassIdxR[i]
      val bufOut = buf[idx]
      val y = -signal + bufOut
      buf[idx] = signal + bufOut * ALLPASS_FEEDBACK
      val nextIdx = idx + 1
      allpassIdxR[i] = if (nextIdx >= allpassLenR[i]) 0 else nextIdx
      signal = y
    }
    return signal
  }

  private fun floatToPcm16(sample: Float): Short {
    return if (sample >= 0f) {
      (sample * 32767f).roundToInt().coerceIn(0, 32767).toShort()
    } else {
      (sample * 32768f).roundToInt().coerceIn(-32768, 0).toShort()
    }
  }
}
