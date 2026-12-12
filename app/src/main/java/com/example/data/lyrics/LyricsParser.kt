package com.example.data.lyrics

import com.example.data.model.LyricLine

object LyricsParser {

  private val lrcTimeTagRegex = Regex("\\[(\\d{1,2}):(\\d{1,2})(?:[.:](\\d{1,3}))?]")
  private val srtTimeRegex = Regex("(\\d{2}):(\\d{2}):(\\d{2})[,.](\\d{3})\\s*-->\\s*\\d{2}:\\d{2}:\\d{2}[,.]\\d{3}")

  fun parseLrcOrSrt(raw: String): List<LyricLine> {
    if (raw.isBlank()) return emptyList()
    if (srtTimeRegex.containsMatchIn(raw)) {
      val srtLines = parseSrt(raw)
      if (srtLines.isNotEmpty()) return srtLines
    }
    val parsed = mutableListOf<LyricLine>()
    raw.lineSequence().forEach { line ->
      val matches = lrcTimeTagRegex.findAll(line).toList()
      if (matches.isEmpty()) return@forEach
      val text = lrcTimeTagRegex.replace(line, "").trim()
      if (text.isEmpty()) return@forEach
      matches.forEach { m ->
        val min = m.groupValues[1].toLongOrNull() ?: 0L
        val sec = m.groupValues[2].toLongOrNull() ?: 0L
        val fracRaw = m.groupValues[3]
        val fracMs = when (fracRaw.length) {
          0 -> 0L
          1 -> (fracRaw.toLongOrNull() ?: 0L) * 100L
          2 -> (fracRaw.toLongOrNull() ?: 0L) * 10L
          else -> fracRaw.take(3).toLongOrNull() ?: 0L
        }
        val timeMs = (min * 60_000L) + (sec * 1_000L) + fracMs
        parsed.add(LyricLine(timeMs = timeMs, text = text))
      }
    }
    return parsed.sortedBy { it.timeMs }
  }

  private fun parseSrt(raw: String): List<LyricLine> {
    val normalized = raw.replace("\r\n", "\n").replace("\r", "\n")
    val blocks = normalized.split(Regex("\\n\\s*\\n"))
    val result = mutableListOf<LyricLine>()
    blocks.forEach { block ->
      val lines = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
      val timingIdx = lines.indexOfFirst { srtTimeRegex.containsMatchIn(it) }
      if (timingIdx < 0) return@forEach
      val match = srtTimeRegex.find(lines[timingIdx]) ?: return@forEach
      val hrs = match.groupValues[1].toLongOrNull() ?: 0L
      val min = match.groupValues[2].toLongOrNull() ?: 0L
      val sec = match.groupValues[3].toLongOrNull() ?: 0L
      val ms = match.groupValues[4].toLongOrNull() ?: 0L
      val timeMs = (hrs * 3_600_000L) + (min * 60_000L) + (sec * 1_000L) + ms
      val body = lines.drop(timingIdx + 1)
        .joinToString(" ")
        .replace(Regex("<[^>]+>"), "")
        .trim()
      if (body.isNotEmpty()) {
        result.add(LyricLine(timeMs = timeMs, text = body))
      }
    }
    return result.sortedBy { it.timeMs }
  }

  fun fromPlain(raw: String): List<LyricLine> {
    return raw.lineSequence()
      .map { it.trim() }
      .filter { it.isNotEmpty() }
      .map { LyricLine(timeMs = -1L, text = it) }
      .toList()
  }

  fun parseSmart(raw: String): List<LyricLine> {
    val synced = parseLrcOrSrt(raw)
    return if (synced.isNotEmpty()) synced else fromPlain(raw)
  }

  fun findActiveLineIndex(lines: List<LyricLine>, positionMs: Long): Int {
    if (lines.isEmpty() || lines.none { it.isSynced }) return -1
    var active = -1
    for (i in lines.indices) {
      val t = lines[i].timeMs
      if (t in 0..positionMs) {
        active = i
      } else if (t > positionMs) {
        break
      }
    }
    return active
  }

  fun formatToRawText(lines: List<LyricLine>): String {
    if (lines.isEmpty()) return ""
    return lines.joinToString("\n") { line ->
      if (line.isSynced) {
        val totalSec = line.timeMs / 1000L
        val min = totalSec / 60L
        val sec = totalSec % 60L
        val centi = (line.timeMs % 1000L) / 10L
        "[%02d:%02d.%02d]%s".format(min, sec, centi, line.text)
      } else {
        line.text
      }
    }
  }
}
