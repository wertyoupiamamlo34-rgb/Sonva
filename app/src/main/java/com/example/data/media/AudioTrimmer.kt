package com.example.data.media

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import androidx.core.content.FileProvider
import com.example.data.model.AudioTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max

enum class AudioTrimActionMode {
  SAVE,
  RINGTONE,
  NOTIFICATION,
  ALARM,
}

sealed interface AudioTrimResult {
  data class Success(
    val savedUri: String,
    val displayPath: String,
    val assignedAsSystemTone: Boolean,
    val requiresWriteSettingsPermission: Boolean = false,
  ) : AudioTrimResult

  data class Error(val message: String) : AudioTrimResult
}

internal data class NormalizedPcm16(
  val data: ByteArray,
  val channels: Int,
)

private data class SavedClipDestination(
  val uri: Uri,
  val displayPath: String,
)

object AudioTrimmer {

  private var previewPlayer: MediaPlayer? = null
  private var previewJob: Job? = null

  private val SUPPORTED_AAC_SAMPLE_RATES = intArrayOf(
    8000, 11025, 12000, 16000, 22050, 24000, 32000, 44100, 48000,
  )

  fun startPreview(
    context: Context,
    track: AudioTrack,
    startMs: Long,
    endMs: Long,
    scope: CoroutineScope,
    onProgressMs: (Long) -> Unit,
    onCompleted: () -> Unit,
    loop: Boolean = false,
    fadeInMs: Long = 0L,
    fadeOutMs: Long = 0L,
    onError: (Throwable) -> Unit = {},
  ) {
    stopPreview()
    val safeStart = startMs.coerceAtLeast(0L)
    val safeEnd = max(safeStart + 400L, endMs)
    val clipDur = (safeEnd - safeStart).coerceAtLeast(400L)
    val player = MediaPlayer()
    runCatching {
      val path = track.path
      var configured = false
      if (!path.isNullOrBlank()) {
        val file = File(path)
        if (file.exists() && file.canRead()) {
          configured = runCatching {
            player.setDataSource(file.absolutePath)
            true
          }.getOrElse {
            runCatching { player.reset() }
            false
          }
        }
      }
      if (!configured) {
        player.setDataSource(context, Uri.parse(track.uri))
      }
      player.prepare()
      player.seekTo(safeStart.toInt())
      player.start()
      previewPlayer = player
      previewJob = scope.launch(Dispatchers.Main) {
        while (isActive && previewPlayer === player) {
          val pos = runCatching {
            if (player.isPlaying) player.currentPosition.toLong() else -1L
          }.getOrDefault(-1L)
          if (pos < 0L) {
            stopPreview()
            onCompleted()
            break
          }
          if (pos >= safeEnd) {
            if (loop) {
              runCatching { player.seekTo(safeStart.toInt()) }
              onProgressMs(safeStart)
              delay(50L)
              continue
            } else {
              stopPreview()
              onCompleted()
              break
            }
          }
          val relMs = (pos - safeStart).coerceIn(0L, clipDur)
          val remMs = (safeEnd - pos).coerceIn(0L, clipDur)
          val inGain = if (fadeInMs > 0L && relMs < fadeInMs) {
            (relMs.toFloat() / fadeInMs.toFloat()).coerceIn(0f, 1f)
          } else 1f
          val outGain = if (fadeOutMs > 0L && remMs < fadeOutMs) {
            (remMs.toFloat() / fadeOutMs.toFloat()).coerceIn(0f, 1f)
          } else 1f
          val gain = (inGain * outGain).coerceIn(0.02f, 1f)
          runCatching { player.setVolume(gain, gain) }
          onProgressMs(pos)
          delay(50L)
        }
      }
    }.onFailure { err ->
      runCatching { player.release() }
      previewPlayer = null
      onCompleted()
      onError(err)
    }
  }

  fun stopPreview() {
    previewJob?.cancel()
    previewJob = null
    runCatching {
      previewPlayer?.let {
        if (it.isPlaying) it.stop()
        it.release()
      }
    }
    previewPlayer = null
  }

  suspend fun trimAndSave(
    context: Context,
    track: AudioTrack,
    startMs: Long,
    endMs: Long,
    clipTitle: String,
    mode: AudioTrimActionMode,
    fadeInMs: Long = 0L,
    fadeOutMs: Long = 0L,
  ): AudioTrimResult = withContext(Dispatchers.IO) {
    val safeStart = startMs.coerceAtLeast(0L)
    val safeEnd = endMs.coerceAtLeast(safeStart + 500L)
    val sanitizedTitle = clipTitle
      .trim()
      .replace(Regex("[\\\\/:*?\"<>|]"), "_")
      .ifEmpty { "${track.displayTitle}_clip" }
      .take(64)

    val tempDir = File(context.cacheDir, "sonva_trim_tmp").apply { mkdirs() }
    val tempOut = File(tempDir, "${sanitizedTitle}_${System.currentTimeMillis()}.m4a")

    val trimmedOk = trimToM4a(context, track, safeStart, safeEnd, tempOut, fadeInMs, fadeOutMs)
    if (!trimmedOk || !tempOut.exists() || tempOut.length() == 0L) {
      tempOut.delete()
      return@withContext AudioTrimResult.Error("Failed to encode trimmed audio clip.")
    }

    return@withContext try {
      val savedDest = publishClipToMediaStore(context, tempOut, sanitizedTitle, safeEnd - safeStart, mode)
      tempOut.delete()

      if (savedDest == null) {
        AudioTrimResult.Error("Could not save trimmed clip to device storage.")
      } else if (mode == AudioTrimActionMode.SAVE) {
        AudioTrimResult.Success(
          savedUri = savedDest.uri.toString(),
          displayPath = savedDest.displayPath,
          assignedAsSystemTone = false,
        )
      } else {
        val canWrite = Settings.System.canWrite(context)
        if (!canWrite) {
          AudioTrimResult.Success(
            savedUri = savedDest.uri.toString(),
            displayPath = savedDest.displayPath,
            assignedAsSystemTone = false,
            requiresWriteSettingsPermission = true,
          )
        } else {
          val ringtoneType = when (mode) {
            AudioTrimActionMode.RINGTONE -> RingtoneManager.TYPE_RINGTONE
            AudioTrimActionMode.NOTIFICATION -> RingtoneManager.TYPE_NOTIFICATION
            AudioTrimActionMode.ALARM -> RingtoneManager.TYPE_ALARM
            AudioTrimActionMode.SAVE -> RingtoneManager.TYPE_RINGTONE
          }
          RingtoneManager.setActualDefaultRingtoneUri(context, ringtoneType, savedDest.uri)
          AudioTrimResult.Success(
            savedUri = savedDest.uri.toString(),
            displayPath = savedDest.displayPath,
            assignedAsSystemTone = true,
          )
        }
      }
    } catch (t: Throwable) {
      tempOut.delete()
      AudioTrimResult.Error(t.message ?: "Unexpected error trimming audio.")
    }
  }

  fun buildWriteSettingsIntent(context: Context): Intent {
    return Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS).apply {
      data = Uri.parse("package:${context.packageName}")
      addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
  }

  private fun trimToM4a(
    context: Context,
    track: AudioTrack,
    startMs: Long,
    endMs: Long,
    destFile: File,
    fadeInMs: Long = 0L,
    fadeOutMs: Long = 0L,
  ): Boolean {
    // Attempt fast lossless muxing if source stream is AAC/MP4-compatible and no PCM fade DSP is requested.
    if (fadeInMs <= 0L && fadeOutMs <= 0L && tryDirectMuxTrim(context, track, startMs, endMs, destFile)) {
      return true
    }
    destFile.delete()
    // Decode PCM -> normalize/resample -> apply optional fade envelope -> encode AAC -> write M4A container.
    return transcodeTrimToAacM4a(context, track, startMs, endMs, destFile, fadeInMs, fadeOutMs)
  }

  private fun tryDirectMuxTrim(
    context: Context,
    track: AudioTrack,
    startMs: Long,
    endMs: Long,
    destFile: File,
  ): Boolean {
    val extractor = MediaExtractor()
    var muxer: MediaMuxer? = null
    return try {
      setExtractorSource(context, extractor, track)
      var audioIdx = -1
      var format: MediaFormat? = null
      for (i in 0 until extractor.trackCount) {
        val f = extractor.getTrackFormat(i)
        val mime = f.getString(MediaFormat.KEY_MIME).orEmpty()
        if (mime == MediaFormat.MIMETYPE_AUDIO_AAC) {
          audioIdx = i
          format = f
          break
        }
      }
      if (audioIdx < 0 || format == null) return false

      extractor.selectTrack(audioIdx)
      val startUs = startMs * 1000L
      val endUs = endMs * 1000L
      extractor.seekTo((startUs - 50_000L).coerceAtLeast(0L), MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

      muxer = MediaMuxer(destFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
      val outTrack = muxer.addTrack(format)
      muxer.start()

      val buffer = ByteBuffer.allocate(256 * 1024)
      val info = MediaCodec.BufferInfo()
      var firstPtsUs = -1L
      var wroteSamples = 0

      while (true) {
        buffer.clear()
        val sampleSize = extractor.readSampleData(buffer, 0)
        if (sampleSize < 0) break
        val sampleTimeUs = extractor.sampleTime
        if (sampleTimeUs > endUs) break
        if (sampleTimeUs >= startUs - 50_000L) {
          if (firstPtsUs < 0L) firstPtsUs = sampleTimeUs
          info.offset = 0
          info.size = sampleSize
          info.presentationTimeUs = (sampleTimeUs - firstPtsUs).coerceAtLeast(0L)
          info.flags = extractor.sampleFlags
          muxer.writeSampleData(outTrack, buffer, info)
          wroteSamples++
        }
        extractor.advance()
      }
      if (wroteSamples == 0) return false
      muxer.stop()
      destFile.exists() && destFile.length() > 0L
    } catch (_: Throwable) {
      false
    } finally {
      runCatching { muxer?.release() }
      runCatching { extractor.release() }
    }
  }

  private fun transcodeTrimToAacM4a(
    context: Context,
    track: AudioTrack,
    startMs: Long,
    endMs: Long,
    destFile: File,
    fadeInMs: Long = 0L,
    fadeOutMs: Long = 0L,
  ): Boolean {
    val extractor = MediaExtractor()
    var decoder: MediaCodec? = null
    var encoder: MediaCodec? = null
    var muxer: MediaMuxer? = null

    return try {
      setExtractorSource(context, extractor, track)
      var audioIdx = -1
      var inFormat: MediaFormat? = null
      for (i in 0 until extractor.trackCount) {
        val f = extractor.getTrackFormat(i)
        val mime = f.getString(MediaFormat.KEY_MIME).orEmpty()
        if (mime.startsWith("audio/")) {
          audioIdx = i
          inFormat = f
          break
        }
      }
      if (audioIdx < 0 || inFormat == null) return false

      val inMime = inFormat.getString(MediaFormat.KEY_MIME).orEmpty()
      var decSampleRate = if (inFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
        inFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
      } else 44100
      var decChannels = if (inFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
        inFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
      } else 2
      var decPcmEncoding = AudioFormat.ENCODING_PCM_16BIT

      extractor.selectTrack(audioIdx)
      val startUs = startMs * 1000L
      val endUs = endMs * 1000L
      extractor.seekTo((startUs - 100_000L).coerceAtLeast(0L), MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

      decoder = MediaCodec.createDecoderByType(inMime).apply {
        configure(inFormat, null, null, 0)
        start()
      }

      muxer = MediaMuxer(destFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
      var muxerTrackIndex = -1
      var muxerStarted = false
      var encSampleRate = nearestSupportedAacSampleRate(decSampleRate)
      var encChannels = decChannels.coerceIn(1, 2)

      fun ensureEncoderInitialized(decodedFormat: MediaFormat?) {
        if (encoder != null) return
        if (decodedFormat != null) {
          if (decodedFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
            decSampleRate = decodedFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
          }
          if (decodedFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
            decChannels = decodedFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
          }
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
            decodedFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)
          ) {
            decPcmEncoding = decodedFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
          }
        }
        encSampleRate = nearestSupportedAacSampleRate(decSampleRate)
        encChannels = decChannels.coerceIn(1, 2)
        val outFormat = MediaFormat.createAudioFormat(
          MediaFormat.MIMETYPE_AUDIO_AAC,
          encSampleRate,
          encChannels,
        ).apply {
          setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
          setInteger(MediaFormat.KEY_BIT_RATE, if (encChannels == 1) 128_000 else 192_000)
        }
        encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
          configure(outFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
          start()
        }
      }

      val decInfo = MediaCodec.BufferInfo()
      val encInfo = MediaCodec.BufferInfo()
      var extractorDone = false
      var decoderDone = false
      var encoderDone = false
      var pendingPcm: ByteArray? = null
      var pendingOffset = 0
      var pendingEos = false
      var eosQueuedToEncoder = false
      var totalEncodedFrames = 0L
      var muxedSampleCount = 0
      var idleCycles = 0

      while (!encoderDone) {
        var didWork = false

        // 1. Drain encoder output BEFORE queuing new input so encoder buffers never deadlock.
        val activeEncoder = encoder
        if (activeEncoder != null) {
          var drainTimeout = 2_000L
          while (true) {
            val encOutIdx = activeEncoder.dequeueOutputBuffer(encInfo, drainTimeout)
            drainTimeout = 0L
            when {
              encOutIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                didWork = true
                if (!muxerStarted) {
                  muxerTrackIndex = muxer.addTrack(activeEncoder.outputFormat)
                  muxer.start()
                  muxerStarted = true
                }
              }
              encOutIdx >= 0 -> {
                didWork = true
                val encodedBuf = activeEncoder.getOutputBuffer(encOutIdx)
                if (encodedBuf != null &&
                  (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 &&
                  encInfo.size > 0 &&
                  muxerStarted
                ) {
                  encodedBuf.position(encInfo.offset)
                  encodedBuf.limit(encInfo.offset + encInfo.size)
                  muxer.writeSampleData(muxerTrackIndex, encodedBuf, encInfo)
                  muxedSampleCount++
                }
                activeEncoder.releaseOutputBuffer(encOutIdx, false)
                if ((encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                  encoderDone = true
                  break
                }
              }
              else -> break
            }
          }
          if (encoderDone) break

          // 2. Feed any pending PCM bytes into encoder without blocking.
          val activePcm = pendingPcm
          if (activePcm != null && pendingOffset < activePcm.size) {
            val frameBytes = (encChannels * 2).coerceAtLeast(2)
            while (pendingOffset < activePcm.size) {
              val encInIdx = activeEncoder.dequeueInputBuffer(0L)
              if (encInIdx < 0) break
              val encInBuf = activeEncoder.getInputBuffer(encInIdx) ?: break
              encInBuf.clear()
              val maxAligned = ((encInBuf.capacity() / frameBytes) * frameBytes).coerceAtLeast(frameBytes)
              val remaining = activePcm.size - pendingOffset
              val toCopy = minOf(remaining, maxAligned)
              encInBuf.put(activePcm, pendingOffset, toCopy)
              val ptsUs = (totalEncodedFrames * 1_000_000L) / encSampleRate.toLong()
              totalEncodedFrames += (toCopy / frameBytes).toLong()
              pendingOffset += toCopy
              activeEncoder.queueInputBuffer(encInIdx, 0, toCopy, ptsUs, 0)
              didWork = true
            }
            if (pendingOffset >= activePcm.size) {
              pendingPcm = null
              pendingOffset = 0
            }
          } else if (pendingEos && !eosQueuedToEncoder) {
            val encInIdx = activeEncoder.dequeueInputBuffer(2_000L)
            if (encInIdx >= 0) {
              val ptsUs = (totalEncodedFrames * 1_000_000L) / encSampleRate.toLong()
              activeEncoder.queueInputBuffer(encInIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
              eosQueuedToEncoder = true
              didWork = true
            }
          }
        }

        // 3. Only feed/drain decoder when no PCM buffer is waiting for encoder space.
        if (pendingPcm == null && !decoderDone) {
          if (!extractorDone) {
            val decInIdx = decoder.dequeueInputBuffer(2_000L)
            if (decInIdx >= 0) {
              didWork = true
              val buf = decoder.getInputBuffer(decInIdx)!!
              buf.clear()
              val sampleSize = extractor.readSampleData(buf, 0)
              val sampleTime = extractor.sampleTime
              if (sampleSize < 0 || sampleTime > endUs + 50_000L) {
                decoder.queueInputBuffer(decInIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                extractorDone = true
              } else {
                decoder.queueInputBuffer(decInIdx, 0, sampleSize, sampleTime, 0)
                extractor.advance()
              }
            }
          }

          val outIdx = decoder.dequeueOutputBuffer(decInfo, 2_000L)
          when {
            outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
              didWork = true
              ensureEncoderInitialized(decoder.outputFormat)
            }
            outIdx >= 0 -> {
              didWork = true
              val decodedFormat = runCatching { decoder.outputFormat }.getOrNull()
              ensureEncoderInitialized(decodedFormat)
              val decodedBuf = decoder.getOutputBuffer(outIdx)
              val isEos = (decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
              if (decodedBuf != null &&
                decInfo.size > 0 &&
                decInfo.presentationTimeUs >= startUs - 20_000L &&
                decInfo.presentationTimeUs <= endUs + 20_000L
              ) {
                decodedBuf.position(decInfo.offset)
                decodedBuf.limit(decInfo.offset + decInfo.size)
                val raw = ByteArray(decodedBuf.remaining())
                decodedBuf.get(raw)
                val normalized = normalizeDecodedPcmTo16Bit(raw, decChannels, decPcmEncoding)
                var pcm = normalized.data
                val outCh = normalized.channels
                if (decSampleRate != encSampleRate && pcm.isNotEmpty()) {
                  pcm = resamplePcm16Linear(pcm, outCh, decSampleRate, encSampleRate)
                }
                if ((fadeInMs > 0L || fadeOutMs > 0L) && pcm.isNotEmpty()) {
                  val totalClipFrames = (((endMs - startMs).coerceAtLeast(500L) * encSampleRate) / 1000L).coerceAtLeast(1L)
                  applyPcm16Fade(
                    pcm = pcm,
                    channels = outCh,
                    sampleRate = encSampleRate,
                    priorFrames = totalEncodedFrames,
                    totalClipFrames = totalClipFrames,
                    fadeInMs = fadeInMs,
                    fadeOutMs = fadeOutMs,
                  )
                }
                if (pcm.isNotEmpty()) {
                  pendingPcm = pcm
                  pendingOffset = 0
                }
              }
              decoder.releaseOutputBuffer(outIdx, false)
              if (isEos) {
                decoderDone = true
                pendingEos = true
              }
            }
          }
        }

        if (decoderDone && encoder == null) break
        if (didWork) {
          idleCycles = 0
        } else {
          idleCycles++
          if (idleCycles > 2_000) break
        }
      }

      if (muxerStarted && muxedSampleCount > 0) {
        muxer.stop()
      }
      muxedSampleCount > 0 && destFile.exists() && destFile.length() > 0L
    } catch (_: Throwable) {
      false
    } finally {
      runCatching { encoder?.stop() }
      runCatching { encoder?.release() }
      runCatching { decoder?.stop() }
      runCatching { decoder?.release() }
      runCatching { muxer?.release() }
      runCatching { extractor.release() }
    }
  }

  internal fun nearestSupportedAacSampleRate(sampleRate: Int): Int {
    val safeRate = sampleRate.coerceAtLeast(8000)
    if (SUPPORTED_AAC_SAMPLE_RATES.contains(safeRate)) return safeRate
    return SUPPORTED_AAC_SAMPLE_RATES.minByOrNull { abs(it - safeRate) } ?: 44100
  }

  internal fun normalizeDecodedPcmTo16Bit(
    raw: ByteArray,
    srcChannels: Int,
    pcmEncoding: Int,
  ): NormalizedPcm16 {
    val ch = srcChannels.coerceAtLeast(1)
    val isFloat = pcmEncoding == AudioFormat.ENCODING_PCM_FLOAT
    val bytesPerSrcSample = if (isFloat) 4 else 2
    val bytesPerSrcFrame = ch * bytesPerSrcSample
    val frameCount = raw.size / bytesPerSrcFrame
    val outCh = ch.coerceIn(1, 2)
    if (frameCount <= 0) return NormalizedPcm16(ByteArray(0), outCh)

    // Fast path: already 16-bit mono or stereo LE PCM
    if (!isFloat && ch == outCh) {
      val alignedLen = frameCount * bytesPerSrcFrame
      val aligned = if (alignedLen == raw.size) raw else raw.copyOf(alignedLen)
      return NormalizedPcm16(aligned, outCh)
    }

    val inBuf = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
    val outBytes = ByteArray(frameCount * outCh * 2)
    val outBuf = ByteBuffer.wrap(outBytes).order(ByteOrder.LITTLE_ENDIAN)

    for (f in 0 until frameCount) {
      val baseOffset = f * bytesPerSrcFrame
      if (ch == 1) {
        val sample = readSampleNormalized(inBuf, baseOffset, isFloat)
        outBuf.putShort(floatToShortSample(sample))
      } else if (ch == 2) {
        val l = readSampleNormalized(inBuf, baseOffset, isFloat)
        val r = readSampleNormalized(inBuf, baseOffset + bytesPerSrcSample, isFloat)
        outBuf.putShort(floatToShortSample(l))
        outBuf.putShort(floatToShortSample(r))
      } else {
        // Multi-channel (>2): average even channels to L, odd channels to R
        var sumL = 0f
        var countL = 0
        var sumR = 0f
        var countR = 0
        for (c in 0 until ch) {
          val s = readSampleNormalized(inBuf, baseOffset + c * bytesPerSrcSample, isFloat)
          if (c % 2 == 0) {
            sumL += s
            countL++
          } else {
            sumR += s
            countR++
          }
        }
        val l = if (countL > 0) sumL / countL else 0f
        val r = if (countR > 0) sumR / countR else l
        outBuf.putShort(floatToShortSample(l))
        outBuf.putShort(floatToShortSample(r))
      }
    }

    return NormalizedPcm16(outBytes, outCh)
  }

  private fun readSampleNormalized(buf: ByteBuffer, byteOffset: Int, isFloat: Boolean): Float {
    return if (isFloat) {
      buf.getFloat(byteOffset).coerceIn(-1f, 1f)
    } else {
      buf.getShort(byteOffset).toFloat() / 32768f
    }
  }

  private fun floatToShortSample(value: Float): Short {
    val clamped = value.coerceIn(-1f, 1f)
    return (clamped * Short.MAX_VALUE.toFloat()).toInt()
      .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
      .toShort()
  }

  internal fun resamplePcm16Linear(
    pcm: ByteArray,
    channels: Int,
    srcRate: Int,
    dstRate: Int,
  ): ByteArray {
    val ch = channels.coerceIn(1, 2)
    val frameBytes = ch * 2
    val srcFrames = pcm.size / frameBytes
    if (srcFrames <= 1 || srcRate == dstRate || srcRate <= 0 || dstRate <= 0) return pcm

    val dstFrames = ((srcFrames.toLong() * dstRate.toLong()) / srcRate.toLong()).toInt().coerceAtLeast(1)
    val inBuf = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN)
    val outBytes = ByteArray(dstFrames * frameBytes)
    val outBuf = ByteBuffer.wrap(outBytes).order(ByteOrder.LITTLE_ENDIAN)

    for (df in 0 until dstFrames) {
      val srcPos = (df.toDouble() * srcRate.toDouble()) / dstRate.toDouble()
      val idx0 = srcPos.toInt().coerceIn(0, srcFrames - 1)
      val idx1 = (idx0 + 1).coerceAtMost(srcFrames - 1)
      val frac = (srcPos - idx0).toFloat()
      for (c in 0 until ch) {
        val s0 = inBuf.getShort((idx0 * ch + c) * 2).toFloat()
        val s1 = inBuf.getShort((idx1 * ch + c) * 2).toFloat()
        val interp = (s0 + (s1 - s0) * frac).toInt()
          .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
        outBuf.putShort(interp.toShort())
      }
    }
    return outBytes
  }

  internal fun applyPcm16Fade(
    pcm: ByteArray,
    channels: Int,
    sampleRate: Int,
    priorFrames: Long,
    totalClipFrames: Long,
    fadeInMs: Long,
    fadeOutMs: Long,
  ) {
    val ch = channels.coerceAtLeast(1)
    val sr = sampleRate.coerceAtLeast(8000)
    val bytesPerFrame = ch * 2
    val frameCount = pcm.size / bytesPerFrame
    val fadeInFrames = ((fadeInMs.coerceAtLeast(0L) * sr) / 1000L).coerceAtMost(totalClipFrames / 2L)
    val fadeOutFrames = ((fadeOutMs.coerceAtLeast(0L) * sr) / 1000L).coerceAtMost(totalClipFrames / 2L)

    for (f in 0 until frameCount) {
      val globalFrame = priorFrames + f
      var gain = 1f
      if (fadeInFrames > 0L && globalFrame < fadeInFrames) {
        gain *= (globalFrame.toFloat() / fadeInFrames.toFloat()).coerceIn(0f, 1f)
      }
      val remFrames = (totalClipFrames - 1L - globalFrame).coerceAtLeast(0L)
      if (fadeOutFrames > 0L && remFrames < fadeOutFrames) {
        gain *= (remFrames.toFloat() / fadeOutFrames.toFloat()).coerceIn(0f, 1f)
      }
      if (gain < 0.9999f) {
        val base = f * bytesPerFrame
        for (c in 0 until ch) {
          val idx = base + c * 2
          val lo = pcm[idx].toInt() and 0xFF
          val hi = pcm[idx + 1].toInt()
          val sample = ((hi shl 8) or lo).toShort().toInt()
          val scaled = (sample * gain).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
          pcm[idx] = (scaled and 0xFF).toByte()
          pcm[idx + 1] = ((scaled shr 8) and 0xFF).toByte()
        }
      }
    }
  }

  private fun setExtractorSource(context: Context, extractor: MediaExtractor, track: AudioTrack) {
    val path = track.path
    if (!path.isNullOrBlank()) {
      val file = File(path)
      if (file.exists() && file.canRead()) {
        val pathOk = runCatching {
          extractor.setDataSource(file.absolutePath)
          true
        }.getOrDefault(false)
        if (pathOk) return
      }
    }
    val uri = Uri.parse(track.uri)
    val afdOk = runCatching {
      context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
        extractor.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
        true
      } ?: false
    }.getOrDefault(false)
    if (!afdOk) {
      extractor.setDataSource(context, uri, null)
    }
  }

  internal fun buildRelativePathCandidates(mode: AudioTrimActionMode): List<String> = when (mode) {
    AudioTrimActionMode.SAVE -> listOf(
      "${Environment.DIRECTORY_MUSIC}/Sonva/Clips",
      "${Environment.DIRECTORY_MUSIC}/Sonva",
      Environment.DIRECTORY_MUSIC,
    )
    AudioTrimActionMode.RINGTONE -> listOf(
      "${Environment.DIRECTORY_RINGTONES}/Sonva",
      Environment.DIRECTORY_RINGTONES,
    )
    AudioTrimActionMode.NOTIFICATION -> listOf(
      "${Environment.DIRECTORY_NOTIFICATIONS}/Sonva",
      Environment.DIRECTORY_NOTIFICATIONS,
    )
    AudioTrimActionMode.ALARM -> listOf(
      "${Environment.DIRECTORY_ALARMS}/Sonva",
      Environment.DIRECTORY_ALARMS,
    )
  }

  private fun publishClipToMediaStore(
    context: Context,
    sourceFile: File,
    title: String,
    durationMs: Long,
    mode: AudioTrimActionMode,
  ): SavedClipDestination? {
    val resolver = context.contentResolver
    val fileName = "${title}_${System.currentTimeMillis()}.m4a"
    val safeDuration = durationMs.coerceAtLeast(500L)

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      val collections = listOf(
        MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
      ).distinct()
      val pathCandidates = buildRelativePathCandidates(mode)

      for (collection in collections) {
        for (relPath in pathCandidates) {
          var insertedUri: Uri? = null
          val ok = runCatching {
            val values = ContentValues().apply {
              put(MediaStore.Audio.Media.DISPLAY_NAME, fileName)
              put(MediaStore.Audio.Media.TITLE, title)
              put(MediaStore.Audio.Media.MIME_TYPE, "audio/mp4")
              put(MediaStore.Audio.Media.DURATION, safeDuration)
              put(MediaStore.Audio.Media.IS_MUSIC, mode == AudioTrimActionMode.SAVE)
              put(MediaStore.Audio.Media.IS_RINGTONE, mode == AudioTrimActionMode.RINGTONE)
              put(MediaStore.Audio.Media.IS_NOTIFICATION, mode == AudioTrimActionMode.NOTIFICATION)
              put(MediaStore.Audio.Media.IS_ALARM, mode == AudioTrimActionMode.ALARM)
              put(MediaStore.Audio.Media.RELATIVE_PATH, relPath)
              put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(collection, values) ?: return@runCatching false
            insertedUri = uri
            val copied = resolver.openOutputStream(uri)?.use { out ->
              sourceFile.inputStream().use { input -> input.copyTo(out) }
              true
            } ?: false
            if (!copied) {
              runCatching { resolver.delete(uri, null, null) }
              return@runCatching false
            }
            val done = ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }
            runCatching { resolver.update(uri, done, null, null) }
            true
          }.getOrDefault(false)

          if (ok && insertedUri != null) {
            return SavedClipDestination(
              uri = insertedUri!!,
              displayPath = "$relPath/$fileName",
            )
          }
          insertedUri?.let { runCatching { resolver.delete(it, null, null) } }
        }
      }
      return fallbackAppPrivateClipSave(context, sourceFile, fileName, mode)
    }

    // Legacy Android <= 9 (API <= 28)
    @Suppress("DEPRECATION")
    val publicDirs = when (mode) {
      AudioTrimActionMode.SAVE -> listOf(
        File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "Sonva/Clips"),
        File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "Sonva"),
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
      )
      AudioTrimActionMode.RINGTONE -> listOf(
        File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_RINGTONES), "Sonva"),
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_RINGTONES),
      )
      AudioTrimActionMode.NOTIFICATION -> listOf(
        File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_NOTIFICATIONS), "Sonva"),
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_NOTIFICATIONS),
      )
      AudioTrimActionMode.ALARM -> listOf(
        File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_ALARMS), "Sonva"),
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_ALARMS),
      )
    }

    for (dir in publicDirs) {
      val legacyDest = runCatching {
        if (!dir.exists()) dir.mkdirs()
        File(dir, fileName).also { dest ->
          sourceFile.copyTo(dest, overwrite = true)
        }
      }.getOrNull() ?: continue

      val insertedUri = runCatching {
        val values = ContentValues().apply {
          put(MediaStore.Audio.Media.DISPLAY_NAME, fileName)
          put(MediaStore.Audio.Media.TITLE, title)
          put(MediaStore.Audio.Media.MIME_TYPE, "audio/mp4")
          put(MediaStore.Audio.Media.DURATION, safeDuration)
          put(MediaStore.Audio.Media.IS_MUSIC, mode == AudioTrimActionMode.SAVE)
          put(MediaStore.Audio.Media.IS_RINGTONE, mode == AudioTrimActionMode.RINGTONE)
          put(MediaStore.Audio.Media.IS_NOTIFICATION, mode == AudioTrimActionMode.NOTIFICATION)
          put(MediaStore.Audio.Media.IS_ALARM, mode == AudioTrimActionMode.ALARM)
          @Suppress("DEPRECATION")
          put(MediaStore.Audio.Media.DATA, legacyDest.absolutePath)
        }
        resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
      }.getOrNull()

      if (insertedUri != null) {
        return SavedClipDestination(
          uri = insertedUri,
          displayPath = legacyDest.absolutePath,
        )
      }
      val fileProviderUri = runCatching {
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", legacyDest)
      }.getOrNull() ?: Uri.fromFile(legacyDest)
      return SavedClipDestination(
        uri = fileProviderUri,
        displayPath = legacyDest.absolutePath,
      )
    }

    return fallbackAppPrivateClipSave(context, sourceFile, fileName, mode)
  }

  private fun fallbackAppPrivateClipSave(
    context: Context,
    sourceFile: File,
    fileName: String,
    mode: AudioTrimActionMode,
  ): SavedClipDestination? {
    if (mode != AudioTrimActionMode.SAVE) return null
    val externalMusic = context.getExternalFilesDir(Environment.DIRECTORY_MUSIC)
    val targetDir = if (externalMusic != null) {
      File(externalMusic, "Sonva/Clips")
    } else {
      File(context.filesDir, "sonva_clips")
    }
    return runCatching {
      if (!targetDir.exists()) targetDir.mkdirs()
      val dest = File(targetDir, fileName)
      sourceFile.copyTo(dest, overwrite = true)
      val shareableUri = runCatching {
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", dest)
      }.getOrDefault(Uri.fromFile(dest))
      SavedClipDestination(
        uri = shareableUri,
        displayPath = dest.absolutePath,
      )
    }.getOrNull()
  }
}
