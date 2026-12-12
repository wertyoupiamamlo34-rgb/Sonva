package com.example.data.lyrics

import android.content.Context
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.charset.Charset

/**
 * Pure-Kotlin ID3v2 parser extracting USLT / SYLT (ID3v2.3 & v2.4) and ULT / SLT (ID3v2.2) frames
 * directly from MP3 files or content:// URIs without heavy third-party taggers.
 */
object Id3LyricsExtractor {

  fun extract(context: Context, uri: Uri): String? = runCatching {
    context.contentResolver.openInputStream(uri)?.use { stream ->
      extractFromStream(stream)
    }
  }.getOrNull()

  fun extract(file: File): String? = runCatching {
    if (!file.exists()) return null
    file.inputStream().use { stream ->
      extractFromStream(stream)
    }
  }.getOrNull()

  fun extractFromStream(stream: InputStream): String? {
    val header = ByteArray(10)
    if (readFully(stream, header) != 10) return null
    if (header[0] != 'I'.code.toByte() || header[1] != 'D'.code.toByte() || header[2] != '3'.code.toByte()) {
      return null
    }
    val majorVersion = header[3].toInt() and 0xFF
    val flags = header[5].toInt() and 0xFF
    val tagSize = syncSafeInt(header[6], header[7], header[8], header[9])
    if (tagSize <= 0 || tagSize > 16 * 1024 * 1024) return null

    var tagBytes = ByteArray(tagSize)
    val read = readFully(stream, tagBytes)
    if (read <= 0) return null
    if (read < tagSize) tagBytes = tagBytes.copyOf(read)

    var pos = 0
    // Skip extended header if bit 6 is set (ID3v2.3 / v2.4)
    if ((flags and 0x40) != 0 && majorVersion >= 3 && tagBytes.size >= 4) {
      val extSize = if (majorVersion == 4) {
        syncSafeInt(tagBytes[0], tagBytes[1], tagBytes[2], tagBytes[3])
      } else {
        bigEndianInt(tagBytes[0], tagBytes[1], tagBytes[2], tagBytes[3]) + 4
      }
      if (extSize > 0 && extSize < tagBytes.size) pos = extSize
    }

    var fallbackPlain: String? = null
    while (pos < tagBytes.size) {
      if (tagBytes[pos] == 0.toByte()) break

      val frameId: String
      val frameSize: Int
      val headerLen: Int

      if (majorVersion == 2) {
        if (pos + 6 > tagBytes.size) break
        frameId = String(tagBytes, pos, 3, Charsets.ISO_8859_1)
        frameSize = ((tagBytes[pos + 3].toInt() and 0xFF) shl 16) or
          ((tagBytes[pos + 4].toInt() and 0xFF) shl 8) or
          (tagBytes[pos + 5].toInt() and 0xFF)
        headerLen = 6
      } else {
        if (pos + 10 > tagBytes.size) break
        frameId = String(tagBytes, pos, 4, Charsets.ISO_8859_1)
        frameSize = if (majorVersion == 4) {
          syncSafeInt(tagBytes[pos + 4], tagBytes[pos + 5], tagBytes[pos + 6], tagBytes[pos + 7])
        } else {
          bigEndianInt(tagBytes[pos + 4], tagBytes[pos + 5], tagBytes[pos + 6], tagBytes[pos + 7])
        }
        headerLen = 10
      }

      if (frameSize <= 0 || pos + headerLen + frameSize > tagBytes.size) break

      if (frameId.equals("SYLT", true) || frameId.equals("SLT", true)) {
        val payload = tagBytes.copyOfRange(pos + headerLen, pos + headerLen + frameSize)
        val synced = parseSyltPayload(payload)
        if (!synced.isNullOrBlank()) return synced
      } else if (frameId.equals("USLT", true) || frameId.equals("ULT", true)) {
        val payload = tagBytes.copyOfRange(pos + headerLen, pos + headerLen + frameSize)
        val unsynced = parseUsltPayload(payload)
        if (!unsynced.isNullOrBlank() && fallbackPlain == null) {
          fallbackPlain = unsynced
        }
      }

      pos += headerLen + frameSize
    }
    return fallbackPlain
  }

  private fun parseUsltPayload(payload: ByteArray): String? {
    if (payload.size < 5) return null
    val encoding = payload[0].toInt() and 0xFF
    // Skip encoding (1 byte) + language (3 bytes)
    var idx = 4
    val isUtf16 = encoding == 1 || encoding == 2
    idx = skipTerminatedText(payload, idx, isUtf16)
    if (idx >= payload.size) return null
    return decodeText(payload.copyOfRange(idx, payload.size), encoding).trim().ifEmpty { null }
  }

  private fun parseSyltPayload(payload: ByteArray): String? {
    if (payload.size < 7) return null
    val encoding = payload[0].toInt() and 0xFF
    val timestampFormat = payload[4].toInt() and 0xFF
    val isUtf16 = encoding == 1 || encoding == 2
    // Skip encoding (1) + language (3) + timestampFormat (1) + contentType (1) + descriptor
    var idx = skipTerminatedText(payload, 6, isUtf16)
    val sb = StringBuilder()
    while (idx < payload.size) {
      val term = findTerminator(payload, idx, isUtf16)
      if (term < 0) break
      val text = decodeText(payload.copyOfRange(idx, term), encoding).replace("\n", " ").trim()
      val afterTerm = term + if (isUtf16) 2 else 1
      if (afterTerm + 4 > payload.size) break
      val timeVal = bigEndianInt(
        payload[afterTerm],
        payload[afterTerm + 1],
        payload[afterTerm + 2],
        payload[afterTerm + 3]
      ).toLong() and 0xFFFFFFFFL
      if (text.isNotEmpty() && timestampFormat == 2) {
        val totalSec = timeVal / 1000L
        val centi = (timeVal % 1000L) / 10L
        sb.append("[%02d:%02d.%02d]%s\n".format(totalSec / 60L, totalSec % 60L, centi, text))
      } else if (text.isNotEmpty()) {
        sb.append(text).append('\n')
      }
      idx = afterTerm + 4
    }
    return sb.toString().trim().ifEmpty { null }
  }

  private fun skipTerminatedText(bytes: ByteArray, start: Int, utf16: Boolean): Int {
    val term = findTerminator(bytes, start, utf16)
    return if (term < 0) bytes.size else term + if (utf16) 2 else 1
  }

  private fun findTerminator(bytes: ByteArray, start: Int, utf16: Boolean): Int {
    var i = start
    if (utf16) {
      while (i + 1 < bytes.size) {
        if (bytes[i] == 0.toByte() && bytes[i + 1] == 0.toByte()) return i
        i += 2
      }
    } else {
      while (i < bytes.size) {
        if (bytes[i] == 0.toByte()) return i
        i++
      }
    }
    return -1
  }

  private fun decodeText(bytes: ByteArray, encoding: Int): String {
    if (bytes.isEmpty()) return ""
    val charset: Charset = when (encoding) {
      0 -> Charsets.ISO_8859_1
      1 -> Charsets.UTF_16
      2 -> Charsets.UTF_16BE
      3 -> Charsets.UTF_8
      else -> Charsets.UTF_8
    }
    return String(bytes, charset).replace("\u0000", "").trim()
  }

  private fun syncSafeInt(b0: Byte, b1: Byte, b2: Byte, b3: Byte): Int {
    return ((b0.toInt() and 0x7F) shl 21) or
      ((b1.toInt() and 0x7F) shl 14) or
      ((b2.toInt() and 0x7F) shl 7) or
      (b3.toInt() and 0x7F)
  }

  private fun bigEndianInt(b0: Byte, b1: Byte, b2: Byte, b3: Byte): Int {
    return ((b0.toInt() and 0xFF) shl 24) or
      ((b1.toInt() and 0xFF) shl 16) or
      ((b2.toInt() and 0xFF) shl 8) or
      (b3.toInt() and 0xFF)
  }

  private fun readFully(stream: InputStream, dest: ByteArray): Int {
    var total = 0
    while (total < dest.size) {
      val n = stream.read(dest, total, dest.size - total)
      if (n <= 0) break
      total += n
    }
    return total
  }
}
