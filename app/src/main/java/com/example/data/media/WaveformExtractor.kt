package com.example.data.media

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Extracts real downsampled PCM amplitude peaks from an audio file/URI for the Audio Cutter
 * waveform view. Uses sparse window sampling across the track duration so long audio files
 * decode rapidly on Dispatchers.IO without blocking playback.
 */
object WaveformExtractor {

  suspend fun extractPeaks(
    context: Context,
    source: String,
    durationMs: Long,
    targetBins: Int = 140,
  ): List<Float> = withContext(Dispatchers.IO) {
    val bins = targetBins.coerceIn(48, 240)
    val rawPeaks = FloatArray(bins) { 0f }
    val extractor = MediaExtractor()
    var codec: MediaCodec? = null

    try {
      setExtractorDataSource(context, extractor, source)
      var audioTrackIndex = -1
      var format: MediaFormat? = null
      for (i in 0 until extractor.trackCount) {
        val trackFormat = extractor.getTrackFormat(i)
        val mime = trackFormat.getString(MediaFormat.KEY_MIME).orEmpty()
        if (mime.startsWith("audio/")) {
          audioTrackIndex = i
          format = trackFormat
          break
        }
      }
      if (audioTrackIndex < 0 || format == null) {
        return@withContext fallbackEnvelope(bins)
      }

      extractor.selectTrack(audioTrackIndex)
      val formatDurationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) {
        format.getLong(MediaFormat.KEY_DURATION)
      } else {
        durationMs * 1000L
      }
      val totalUs = max(formatDurationUs, durationMs * 1000L).coerceAtLeast(1_000_000L)
      val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()

      codec = MediaCodec.createDecoderByType(mime).apply {
        configure(format, null, null, 0)
        start()
      }

      val bufferInfo = MediaCodec.BufferInfo()
      val stepUs = (totalUs / bins).coerceAtLeast(10_000L)
      var maxAmp = 0.001f

      for (binIdx in 0 until bins) {
        val seekTargetUs = binIdx * stepUs
        extractor.seekTo(seekTargetUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
        codec.flush()

        var binEnergy = 0f
        var packets = 0
        var decodedSamples = 0
        var inputDone = false

        while (packets < 4 && decodedSamples < 2) {
          if (!inputDone) {
            val inIdx = codec.dequeueInputBuffer(8_000L)
            if (inIdx >= 0) {
              val inBuf = codec.getInputBuffer(inIdx)
              val sampleSize = if (inBuf != null) extractor.readSampleData(inBuf, 0) else -1
              if (sampleSize < 0) {
                codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                inputDone = true
              } else {
                codec.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime, 0)
                extractor.advance()
              }
            }
          }

          val outIdx = codec.dequeueOutputBuffer(bufferInfo, 8_000L)
          if (outIdx >= 0) {
            val outBuf = codec.getOutputBuffer(outIdx)
            if (outBuf != null && bufferInfo.size > 0) {
              outBuf.position(bufferInfo.offset)
              outBuf.limit(bufferInfo.offset + bufferInfo.size)
              val shortBuf = outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
              var sumSq = 0.0
              var count = 0
              val stride = max(1, shortBuf.remaining() / 256)
              var idx = 0
              while (idx < shortBuf.remaining()) {
                val sample = shortBuf.get(idx).toDouble() / 32768.0
                sumSq += sample * sample
                count++
                idx += stride
              }
              if (count > 0) {
                val rms = sqrt(sumSq / count).toFloat()
                binEnergy = max(binEnergy, rms)
                decodedSamples++
              }
            }
            codec.releaseOutputBuffer(outIdx, false)
            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
          }
          packets++
        }

        rawPeaks[binIdx] = binEnergy
        if (binEnergy > maxAmp) maxAmp = binEnergy
      }

      if (maxAmp <= 0.002f) {
        return@withContext fallbackEnvelope(bins)
      }

      // Normalize with subtle dynamic compression so quiet & loud sections both read clearly.
      return@withContext rawPeaks.map { value ->
        val norm = (abs(value) / maxAmp).coerceIn(0f, 1f)
        (0.10f + 0.90f * sqrt(norm)).coerceIn(0.08f, 1.0f)
      }
    } catch (_: Throwable) {
      return@withContext fallbackEnvelope(bins)
    } finally {
      runCatching { codec?.stop() }
      runCatching { codec?.release() }
      runCatching { extractor.release() }
    }
  }

  private fun setExtractorDataSource(context: Context, extractor: MediaExtractor, source: String) {
    val file = File(source)
    if (file.exists() && file.canRead()) {
      extractor.setDataSource(file.absolutePath)
    } else {
      extractor.setDataSource(context, Uri.parse(source), null)
    }
  }

  private fun fallbackEnvelope(bins: Int): List<Float> = List(bins) { 0.22f }
}
