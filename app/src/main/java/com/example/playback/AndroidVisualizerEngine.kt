package com.example.playback

import android.media.audiofx.Visualizer
import com.example.data.model.CanvasPerformanceSnapshot
import com.example.data.model.CanvasSettings
import com.example.data.model.VisualizerFrame
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * High-precision musical FFT + Waveform + Beat/Onset analyzer.
 *
 * Primary feed: direct Media3 [SonvaPcmTapProcessor] (1024-point Hann-windowed Radix-2 FFT,
 * zero permissions, sub-10ms latency, immune to volume scaling or audio offload).
 * Fallback feed: `android.media.audiofx.Visualizer` when an external session is used without PCM tap.
 */
class AndroidVisualizerEngine {

  private var visualizer: Visualizer? = null
  private var attachedSessionId: Int = 0
  @Volatile private var active = false
  @Volatile var hasPcmPipeline: Boolean = false
  @Volatile private var lastPcmFrameMs: Long = 0L

  private val stateLock = Any()
  private val bandCount = 32
  private val waveformPointCount = 64
  private val fftSize = 1024

  // Pre-allocated DSP buffers (zero per-frame allocations)
  private val smoothedBins = FloatArray(bandCount)
  private val peakBins = FloatArray(bandCount)
  private val peakVelocity = FloatArray(bandCount)
  private val rawBandEnergies = FloatArray(bandCount)
  private val fftReal = FloatArray(fftSize)
  private val fftImag = FloatArray(fftSize)
  private val magBins = FloatArray(fftSize / 2)
  private val hannWindow = FloatArray(fftSize) { i ->
    (0.5 * (1.0 - cos(2.0 * PI * i / (fftSize - 1)))).toFloat()
  }

  // Pre-computed twiddle factors and bit-reversal indices for 1024-point Radix-2 FFT
  private val bitReversed = IntArray(fftSize).apply {
    val log2N = 10
    for (i in 0 until fftSize) {
      var rev = 0
      var x = i
      for (b in 0 until log2N) {
        rev = (rev shl 1) or (x and 1)
        x = x shr 1
      }
      this[i] = rev
    }
  }
  private val cosTable = FloatArray(fftSize / 2) { k -> cos(-2.0 * PI * k / fftSize).toFloat() }
  private val sinTable = FloatArray(fftSize / 2) { k -> sin(-2.0 * PI * k / fftSize).toFloat() }

  // Cached musical frequency band edges (recomputed only when sample rate or FFT size changes)
  private var cachedSampleRateHz: Double = -1.0
  private var cachedFftBins: Int = -1
  private val cachedStartIdx = IntArray(bandCount)
  private val cachedEndIdx = IntArray(bandCount)
  private val cachedPerceptualGain = FloatArray(bandCount) { band ->
    val bandProgress = band.toFloat() / (bandCount - 1).toFloat()
    1.0f + 2.35f * bandProgress.pow(0.72f)
  }

  private var latestWaveform: List<Float> = List(waveformPointCount) { 0f }
  private var lastPcmEmitMs = 0L
  private var lastAudioFxEmitMs = 0L

  @Volatile private var currentConfig = CanvasSettings()
  private var framesProcessedCount = 0L
  private var framesSkippedThrottleCount = 0L
  private var lastComputeMicrosValue = 0L

  private var adaptiveCeiling = 0.22f
  private var rollingBassAvg = 0.08f
  private var prevBassEnergy = 0f
  private var prevMidEnergy = 0f
  private var beatPulse = 0f
  private var peakLevelSmoothed = 0f
  private var lastBeatMs = 0L

  private val _frame = MutableStateFlow(emptyFrame(0L))
  val frame: StateFlow<VisualizerFrame> = _frame.asStateFlow()

  private val _permissionRequired = MutableStateFlow(false)
  val permissionRequired: StateFlow<Boolean> = _permissionRequired.asStateFlow()

  private val _telemetry = MutableStateFlow(CanvasPerformanceSnapshot())
  val telemetry: StateFlow<CanvasPerformanceSnapshot> = _telemetry.asStateFlow()

  fun updateConfig(config: CanvasSettings) {
    currentConfig = config.normalized()
  }

  private fun publishTelemetryLocked() {
    _telemetry.value = CanvasPerformanceSnapshot(
      isActive = active,
      usingDirectPcm = hasPcmPipeline,
      framesProcessed = framesProcessedCount,
      framesSkippedThrottle = framesSkippedThrottleCount,
      lastComputeMicros = lastComputeMicrosValue,
    )
  }

  fun setActive(enabled: Boolean) {
    active = enabled
    if (!enabled) {
      resetToZero()
      runCatching { visualizer?.enabled = false }
    } else if (hasPcmPipeline) {
      // Direct PCM pipeline handles frames without needing RECORD_AUDIO
      _permissionRequired.value = false
      synchronized(stateLock) { publishTelemetryLocked() }
    } else if (attachedSessionId != 0) {
      attach(attachedSessionId)
      synchronized(stateLock) { publishTelemetryLocked() }
    } else {
      synchronized(stateLock) { publishTelemetryLocked() }
    }
  }

  fun attach(audioSessionId: Int) {
    attachedSessionId = audioSessionId
    if (!active || audioSessionId <= 0) return

    if (hasPcmPipeline) {
      _permissionRequired.value = false
      return
    }

    releaseVisualizerOnly()
    val created = runCatching {
      Visualizer(audioSessionId).apply {
        val range = Visualizer.getCaptureSizeRange()
        captureSize = 1024.coerceIn(range[0], range[1])
        setDataCaptureListener(
          object : Visualizer.OnDataCaptureListener {
            override fun onWaveFormDataCapture(
              v: Visualizer?,
              waveform: ByteArray?,
              samplingRate: Int,
            ) {
              if (!active || waveform == null || waveform.isEmpty()) return
              updateWaveform(waveform)
            }

            override fun onFftDataCapture(
              v: Visualizer?,
              fft: ByteArray?,
              samplingRate: Int,
            ) {
              if (!active || fft == null || fft.size < 4) return
              // Skip fallback updates if direct PCM tap just delivered a fresher frame
              val now = System.currentTimeMillis()
              if (now - lastPcmFrameMs < 200L) return
              val minInterval = currentConfig.refreshRateMode.minIntervalMs
              if (now - lastAudioFxEmitMs < minInterval) {
                synchronized(stateLock) {
                  framesSkippedThrottleCount++
                  publishTelemetryLocked()
                }
                return
              }
              lastAudioFxEmitMs = now
              _frame.value = processAudioData(
                fft = fft,
                waveform = null,
                samplingRateMilliHz = samplingRate,
                nowMs = now,
              )
            }
          },
          Visualizer.getMaxCaptureRate().coerceAtMost(20_000),
          true,
          true,
        )
        enabled = true
      }
    }

    created.onSuccess {
      visualizer = it
      _permissionRequired.value = false
    }.onFailure {
      visualizer = null
      if (!hasPcmPipeline) {
        _permissionRequired.value = true
      }
    }
  }

  fun release() {
    active = false
    attachedSessionId = 0
    releaseVisualizerOnly()
    resetToZero()
  }

  private fun releaseVisualizerOnly() {
    runCatching {
      visualizer?.enabled = false
      visualizer?.release()
    }
    visualizer = null
  }

  fun resetToZero() {
    synchronized(stateLock) {
      smoothedBins.fill(0f)
      peakBins.fill(0f)
      peakVelocity.fill(0f)
      latestWaveform = List(waveformPointCount) { 0f }
      adaptiveCeiling = 0.22f
      rollingBassAvg = 0.08f
      prevBassEnergy = 0f
      prevMidEnergy = 0f
      beatPulse = 0f
      peakLevelSmoothed = 0f
      lastBeatMs = 0L
      _frame.value = emptyFrame(System.currentTimeMillis())
      publishTelemetryLocked()
    }
  }

  /**
   * Direct PCM feed from [SonvaPcmTapProcessor] (throttle configurable 60Hz/30Hz, zero-allocation FFT).
   */
  fun onPcmSamples(samples: FloatArray, sampleRateHz: Int, nowMs: Long = System.currentTimeMillis()) {
    if (!active || samples.size < fftSize) return
    val minInterval = currentConfig.refreshRateMode.minIntervalMs
    val frame = synchronized(stateLock) {
      if (nowMs - lastPcmEmitMs < minInterval) {
        framesSkippedThrottleCount++
        return
      }
      val startNs = System.nanoTime()
      lastPcmEmitMs = nowMs
      lastPcmFrameMs = nowMs

      var samplePeak = 0f
      for (i in 0 until fftSize) {
        val s = samples[i]
        val absS = abs(s)
        if (absS > samplePeak) samplePeak = absS
        val revIdx = bitReversed[i]
        fftReal[revIdx] = s * hannWindow[i]
        fftImag[revIdx] = 0f
      }

      runRadix2FftInPlace()

      val half = fftSize / 2
      val scale = 2.0f / fftSize.toFloat()
      for (k in 1 until half) {
        magBins[k] = hypot(fftReal[k], fftImag[k]) * scale * 2.2f
      }

      latestWaveform = List(waveformPointCount) { idx ->
        val sIdx = ((idx * fftSize) / waveformPointCount).coerceIn(0, fftSize - 1)
        samples[sIdx].coerceIn(-1f, 1f)
      }

      val computed = computeMusicalFrame(
        fftBins = half,
        samplingRateHz = sampleRateHz.toDouble().coerceIn(8000.0, 96000.0),
        waveformPeak = samplePeak,
        nowMs = nowMs,
      )
      lastComputeMicrosValue = ((System.nanoTime() - startNs) / 1000L).coerceAtLeast(0L)
      framesProcessedCount++
      publishTelemetryLocked()
      computed
    }
    _permissionRequired.value = false
    _frame.value = frame
  }

  private fun runRadix2FftInPlace() {
    var size = 2
    while (size <= fftSize) {
      val halfSize = size ushr 1
      val step = fftSize / size
      var i = 0
      while (i < fftSize) {
        var tableIdx = 0
        for (j in 0 until halfSize) {
          val k = i + j
          val l = k + halfSize
          val cosW = cosTable[tableIdx]
          val sinW = sinTable[tableIdx]
          val rL = fftReal[l]
          val iL = fftImag[l]
          val tReal = rL * cosW - iL * sinW
          val tImag = rL * sinW + iL * cosW
          fftReal[l] = fftReal[k] - tReal
          fftImag[l] = fftImag[k] - tImag
          fftReal[k] += tReal
          fftImag[k] += tImag
          tableIdx += step
        }
        i += size
      }
      size = size shl 1
    }
  }

  private fun emptyFrame(ts: Long): VisualizerFrame = VisualizerFrame(
    bins = List(bandCount) { 0f },
    peaks = List(bandCount) { 0f },
    waveform = List(waveformPointCount) { 0f },
    bassEnergy = 0f,
    midEnergy = 0f,
    highEnergy = 0f,
    beatPulse = 0f,
    peakLevel = 0f,
    isBeat = false,
    timestampMs = ts,
  )

  private fun updateWaveform(waveform: ByteArray) {
    val downsampled = downsampleWaveform(waveform, waveformPointCount)
    synchronized(stateLock) {
      latestWaveform = downsampled
    }
  }

  internal fun processAudioData(
    fft: ByteArray,
    waveform: ByteArray?,
    samplingRateMilliHz: Int,
    nowMs: Long = System.currentTimeMillis(),
  ): VisualizerFrame = synchronized(stateLock) {
    var waveformPeak = 0f
    if (waveform != null && waveform.isNotEmpty()) {
      latestWaveform = downsampleWaveform(waveform, waveformPointCount)
      for (b in waveform) {
        val v = abs(((b.toInt() and 0xFF) - 128) / 128f)
        if (v > waveformPeak) waveformPeak = v
      }
    } else {
      for (s in latestWaveform) {
        val v = abs(s)
        if (v > waveformPeak) waveformPeak = v
      }
    }

    val fftBins = fft.size / 2
    if (fftBins < 2) {
      return@synchronized emptyFrame(nowMs)
    }

    val limit = min(fftBins, magBins.size)
    for (k in 1 until limit) {
      val re = fft[2 * k].toInt().toFloat()
      val im = fft[2 * k + 1].toInt().toFloat()
      magBins[k] = hypot(re, im) / 128.0f
    }

    val samplingRateHz = (samplingRateMilliHz / 1000.0).coerceIn(8000.0, 96000.0)
    return@synchronized computeMusicalFrame(
      fftBins = limit,
      samplingRateHz = samplingRateHz,
      waveformPeak = waveformPeak,
      nowMs = nowMs,
    )
  }

  private fun ensureBandEdgeCache(fftBins: Int, samplingRateHz: Double) {
    if (cachedFftBins == fftBins && abs(cachedSampleRateHz - samplingRateHz) < 1.0) return
    cachedFftBins = fftBins
    cachedSampleRateHz = samplingRateHz

    val nyquistHz = samplingRateHz / 2.0
    val binWidthHz = nyquistHz / fftBins.toDouble()
    val minFreqHz = 36.0
    val maxFreqHz = min(15500.0, nyquistHz * 0.88)
    val freqRatio = (maxFreqHz / minFreqHz).coerceAtLeast(2.0)

    for (band in 0 until bandCount) {
      val f0 = minFreqHz * freqRatio.pow(band.toDouble() / bandCount.toDouble())
      val f1 = minFreqHz * freqRatio.pow((band + 1).toDouble() / bandCount.toDouble())
      val exactStart = (f0 / binWidthHz).coerceIn(1.0, (fftBins - 1).toDouble())
      val exactEnd = (f1 / binWidthHz).coerceIn(exactStart + 0.05, fftBins.toDouble())
      val startIdx = floor(exactStart).toInt().coerceIn(1, fftBins - 1)
      val endIdx = floor(exactEnd).toInt().coerceIn(startIdx, fftBins - 1)
      cachedStartIdx[band] = startIdx
      cachedEndIdx[band] = endIdx
    }
  }

  private fun computeMusicalFrame(
    fftBins: Int,
    samplingRateHz: Double,
    waveformPeak: Float,
    nowMs: Long,
  ): VisualizerFrame {
    ensureBandEdgeCache(fftBins, samplingRateHz)

    val cfg = currentConfig
    val sensitivity = cfg.sensitivity
    val tilt = cfg.frequencyTilt

    var framePeakEnergy = 0f
    for (band in 0 until bandCount) {
      val startIdx = cachedStartIdx[band]
      val endIdx = cachedEndIdx[band]
      var sumSq = 0.0
      var count = 0
      for (k in startIdx..endIdx) {
        val mag = magBins[k].toDouble()
        sumSq += mag * mag
        count++
      }
      val rms = if (count > 0) sqrt(sumSq / count).toFloat() else 0f
      val tiltGain = when {
        band <= 5 -> tilt.bassGain
        band <= 18 -> tilt.midGain
        else -> tilt.highGain
      }
      val compensated = rms * cachedPerceptualGain[band] * sensitivity * tiltGain
      rawBandEnergies[band] = compensated
      if (compensated > framePeakEnergy) {
        framePeakEnergy = compensated
      }
    }

    // Adaptive AGC keeps dynamic range expressive across quiet and loud tracks
    adaptiveCeiling = if (framePeakEnergy > adaptiveCeiling) {
      adaptiveCeiling + (framePeakEnergy - adaptiveCeiling) * 0.55f
    } else {
      max(0.14f, adaptiveCeiling * 0.992f)
    }
    val normDenom = adaptiveCeiling.coerceAtLeast(0.12f)
    val attackCoeff = cfg.smoothing.attackCoeff
    val decayCoeff = cfg.smoothing.decayCoeff

    for (band in 0 until bandCount) {
      val normalized = (rawBandEnergies[band] / normDenom).coerceIn(0f, 1.4f)
      val logCompressed = (ln(1f + normalized * 6.5f) / ln(7.5f)).coerceIn(0f, 1f)

      val prev = smoothedBins[band]
      val coeff = if (logCompressed > prev) attackCoeff else decayCoeff
      val next = (prev + (logCompressed - prev) * coeff).coerceIn(0f, 1f)
      smoothedBins[band] = next

      val prevPeak = peakBins[band]
      if (next >= prevPeak) {
        peakBins[band] = next
        peakVelocity[band] = 0f
      } else {
        val vel = (peakVelocity[band] + 0.0045f).coerceAtMost(0.055f)
        peakVelocity[band] = vel
        peakBins[band] = (prevPeak - vel).coerceAtLeast(next)
      }
    }

    val bassEnergy = averageRange(smoothedBins, 0, 5)
    val midEnergy = averageRange(smoothedBins, 6, 18)
    val highEnergy = averageRange(smoothedBins, 19, bandCount - 1)

    rollingBassAvg = rollingBassAvg * 0.90f + bassEnergy * 0.10f
    val bassFlux = (bassEnergy - prevBassEnergy).coerceAtLeast(0f)
    val midFlux = (midEnergy - prevMidEnergy).coerceAtLeast(0f)
    val onsetFlux = bassFlux * 1.45f + midFlux * 0.65f

    val canTriggerBeat = nowMs - lastBeatMs >= 120L
    val isBeat = canTriggerBeat && bassEnergy > 0.14f &&
      (bassEnergy > rollingBassAvg * 1.24f + 0.05f || onsetFlux > 0.15f)

    if (isBeat) {
      beatPulse = 1.0f
      lastBeatMs = nowMs
    } else {
      val decayed = beatPulse * 0.83f
      val floorEnergy = (bassEnergy * 0.55f).coerceIn(0f, 0.65f)
      beatPulse = max(decayed, floorEnergy).coerceIn(0f, 1f)
    }

    val instPeak = max(waveformPeak, max(bassEnergy * 0.88f, midEnergy * 0.82f)).coerceIn(0f, 1f)
    peakLevelSmoothed = if (instPeak >= peakLevelSmoothed) {
      instPeak
    } else {
      (peakLevelSmoothed * 0.90f).coerceAtLeast(instPeak)
    }

    prevBassEnergy = bassEnergy
    prevMidEnergy = midEnergy

    return VisualizerFrame(
      bins = smoothedBins.toList(),
      peaks = peakBins.toList(),
      waveform = latestWaveform,
      bassEnergy = bassEnergy,
      midEnergy = midEnergy,
      highEnergy = highEnergy,
      beatPulse = beatPulse,
      peakLevel = peakLevelSmoothed,
      isBeat = isBeat,
      timestampMs = nowMs,
    )
  }

  private fun averageRange(arr: FloatArray, start: Int, endInclusive: Int): Float {
    val s = start.coerceIn(0, arr.lastIndex)
    val e = endInclusive.coerceIn(s, arr.lastIndex)
    var sum = 0f
    for (i in s..e) sum += arr[i]
    return (sum / (e - s + 1)).coerceIn(0f, 1f)
  }

  private fun downsampleWaveform(raw: ByteArray, targetCount: Int): List<Float> {
    if (raw.isEmpty() || targetCount <= 0) return List(targetCount.coerceAtLeast(0)) { 0f }
    return List(targetCount) { idx ->
      val sampleIndex = ((idx.toLong() * raw.size) / targetCount).toInt().coerceIn(0, raw.lastIndex)
      val unsigned = raw[sampleIndex].toInt() and 0xFF
      ((unsigned - 128) / 128f).coerceIn(-1f, 1f)
    }
  }
}
