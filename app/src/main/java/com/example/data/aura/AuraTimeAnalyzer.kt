package com.example.data.aura

import com.example.data.model.AudioTrack
import com.example.data.model.CanvasFrequencyTilt
import com.example.data.model.CanvasRefreshRateMode
import com.example.data.model.CanvasSmoothingPreset
import com.example.data.model.VisualizerStyle
import com.example.playback.events.PauseOrigin
import com.example.playback.events.TransitionReason
import com.example.playback.pegel.ReverbRoom
import java.util.Calendar
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pure time-of-day, day-type, behavioral-shift, and multi-domain usage synthesizer
 * operating strictly over local Room telemetry rows.
 */
object AuraTimeAnalyzer {

  const val SEVEN_DAYS_MS = 7L * 24L * 60L * 60L * 1000L
  const val HALF_LIFE_DAYS = 14.0
  const val HALF_LIFE_MS = HALF_LIFE_DAYS * 24.0 * 60.0 * 60.0 * 1000.0

  fun bucketForHour(hourOfDay: Int): AuraTimeBucket {
    val h = ((hourOfDay % 24) + 24) % 24
    return when (h) {
      in 5..11 -> AuraTimeBucket.MORNING
      in 12..16 -> AuraTimeBucket.AFTERNOON
      in 17..22 -> AuraTimeBucket.EVENING
      else -> AuraTimeBucket.NIGHT
    }
  }

  fun currentBucket(nowMs: Long = System.currentTimeMillis()): AuraTimeBucket {
    val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
    return bucketForHour(cal.get(Calendar.HOUR_OF_DAY))
  }

  fun timeFieldsFor(timestampMs: Long): Triple<Int, Int, Boolean> {
    val cal = Calendar.getInstance().apply { timeInMillis = timestampMs }
    val hour = cal.get(Calendar.HOUR_OF_DAY)
    val day = cal.get(Calendar.DAY_OF_WEEK)
    val stdWeekend = day == Calendar.SATURDAY || day == Calendar.SUNDAY
    return Triple(hour, day, stdWeekend)
  }

  /**
   * Exponential recency decay in [0.25f, 1.0f]: fresh events weigh full 1.0, older events decay gracefully
   * rather than disappearing abruptly.
   */
  fun recencyWeight(eventTimestampMs: Long, nowMs: Long): Float {
    val ageMs = (nowMs - eventTimestampMs).coerceAtLeast(0L)
    if (ageMs <= 24L * 60L * 60L * 1000L) return 1.0f
    val decayed = exp(-ageMs.toDouble() / HALF_LIFE_MS).toFloat()
    return decayed.coerceIn(0.25f, 1.0f)
  }

  fun analyzeStats(
    events: List<AuraEventEntity>,
    sessions: List<AuraSessionEntity>,
    favoriteIds: Set<String> = emptySet(),
    allTracks: List<AudioTrack> = emptyList(),
    habitStates: List<AuraHabitStateEntity> = emptyList(),
    nowMs: Long = System.currentTimeMillis(),
  ): AuraStatsSnapshot {
    if (events.isEmpty() && sessions.isEmpty() && habitStates.isEmpty()) {
      return AuraStatsSnapshot()
    }

    val trackEvents = events.filter { it.eventType == AuraEventTypes.TRACK_SESSION }
    val videoEvents = events.filter { it.eventType == AuraEventTypes.VIDEO_SESSION }
    val screenEvents = events.filter { it.eventType == AuraEventTypes.SCREEN_VISIT }
    val soundEvents = events.filter { it.eventType == AuraEventTypes.SOUND_ADJUSTED || it.eventType == AuraEventTypes.PROFILE_APPLIED }
    val deviceEvents = events.filter { it.eventType == AuraEventTypes.DEVICE_CHANGED }
    val canvasEvents = events.filter { it.eventType == AuraEventTypes.CANVAS_UPDATED }
    val verseEvents = events.filter { it.eventType == AuraEventTypes.VERSE_ACTION }
    val echoEvents = events.filter { it.eventType == AuraEventTypes.ECHO_INTERACTION }

    val bucketMs = mutableMapOf(
      AuraTimeBucket.MORNING to 0L,
      AuraTimeBucket.AFTERNOON to 0L,
      AuraTimeBucket.EVENING to 0L,
      AuraTimeBucket.NIGHT to 0L,
    )

    var totalAudioMs = 0L
    var weekdayMs = 0L
    var weekendMs = 0L
    var completedTracks = 0
    var skippedTracks = 0
    var replayTracks = 0

    data class ArtistAccum(
      var completes: Int = 0,
      var listenedMs: Long = 0L,
      var skips: Int = 0,
      var recentWeighted: Float = 0f,
      var olderWeighted: Float = 0f,
    )

    data class TrackAccum(
      var title: String = "",
      var artist: String = "",
      var completes: Int = 0,
      var skips: Int = 0,
      var replays: Int = 0,
      var listenedMs: Long = 0L,
    )

    val artistMap = linkedMapOf<String, ArtistAccum>()
    val trackMap = linkedMapOf<String, TrackAccum>()
    val tracksById = allTracks.associateBy { it.id }

    val latestEventTs = events.maxOfOrNull { it.timestampMs } ?: nowMs
    val effectiveNow = maxOf(nowMs, latestEventTs)
    val recentCutoffMs = effectiveNow - SEVEN_DAYS_MS

    val recentBucketMs = mutableMapOf<AuraTimeBucket, Long>()
    val olderBucketMs = mutableMapOf<AuraTimeBucket, Long>()
    var recentAudioMs = 0L
    var olderAudioMs = 0L
    var recentVideoMs = 0L
    var olderVideoMs = 0L

    trackEvents.forEach { ev ->
      if (ev.pauseOrigin == PauseOrigin.FORCED_EXTERNAL.name) return@forEach
      val listened = ev.listenedMs.coerceAtLeast(0L)
      totalAudioMs += listened
      val bucket = bucketForHour(ev.hourOfDay)
      bucketMs[bucket] = (bucketMs[bucket] ?: 0L) + listened
      if (ev.isWeekend) weekendMs += listened else weekdayMs += listened

      val isRecent = ev.timestampMs >= recentCutoffMs
      if (isRecent) {
        recentAudioMs += listened
        recentBucketMs[bucket] = (recentBucketMs[bucket] ?: 0L) + listened
      } else {
        olderAudioMs += listened
        olderBucketMs[bucket] = (olderBucketMs[bucket] ?: 0L) + listened
      }

      val isComplete = ev.reasonOrDetail == TransitionReason.COMPLETED.name || ev.completionRatio >= 0.85f
      val isManualSkip = ev.reasonOrDetail == TransitionReason.MANUAL_SKIP.name && ev.completionRatio < 0.25f
      val isReplay = ev.deviceKey == "REPLAY"

      if (isComplete) completedTracks++
      if (isManualSkip) skippedTracks++
      if (isReplay) replayTracks++

      val artistKey = ev.artist.trim().ifBlank { "Unknown" }
      val aAcc = artistMap.getOrPut(artistKey) { ArtistAccum() }
      aAcc.listenedMs += listened
      val w = recencyWeight(ev.timestampMs, effectiveNow)
      if (isComplete) {
        aAcc.completes++
        if (isRecent) aAcc.recentWeighted += w * (if (isReplay) 1.35f else 1f)
        else aAcc.olderWeighted += w
      }
      if (isManualSkip) aAcc.skips++

      if (ev.mediaId.isNotBlank()) {
        val metaTrack = tracksById[ev.mediaId]
        val tAcc = trackMap.getOrPut(ev.mediaId) {
          TrackAccum(
            title = metaTrack?.title ?: ev.title,
            artist = metaTrack?.artist ?: artistKey,
          )
        }
        tAcc.listenedMs += listened
        if (isComplete) tAcc.completes++
        if (isManualSkip) tAcc.skips++
        if (isReplay) tAcc.replays++
      }
    }

    var totalVideoMs = 0L
    data class VideoAccum(
      var title: String = "",
      var watches: Int = 0,
      var completes: Int = 0,
      var rewatches: Int = 0,
      var watchedMs: Long = 0L,
      var lastWatchedMs: Long = 0L,
      var bucketName: String = "",
    )
    val videoMap = linkedMapOf<String, VideoAccum>()
    videoEvents.forEach { ev ->
      val watched = ev.listenedMs.coerceAtLeast(0L)
      totalVideoMs += watched
      if (ev.timestampMs >= recentCutoffMs) recentVideoMs += watched else olderVideoMs += watched

      if (ev.mediaId.isNotBlank()) {
        val vAcc = videoMap.getOrPut(ev.mediaId) {
          VideoAccum(title = ev.title, bucketName = ev.deviceKey)
        }
        vAcc.watches++
        if (ev.reasonOrDetail == "COMPLETED" || ev.completionRatio >= 0.85f) vAcc.completes++
        if (ev.pauseOrigin == "REWATCH") vAcc.rewatches++
        vAcc.watchedMs += watched
        if (ev.timestampMs > vAcc.lastWatchedMs) vAcc.lastWatchedMs = ev.timestampMs
        if (vAcc.title.isBlank() && ev.title.isNotBlank()) vAcc.title = ev.title
      }
    }

    val topVideos = videoMap.entries
      .map { (id, acc) ->
        AuraVideoStat(
          videoId = id,
          title = acc.title.ifBlank { id },
          watchCount = acc.watches,
          completedCount = acc.completes,
          rewatchCount = acc.rewatches,
          totalMinutes = (acc.watchedMs / 60_000.0).roundToInt(),
          lastWatchedMs = acc.lastWatchedMs,
          bucketName = acc.bucketName,
        )
      }
      .sortedWith(
        compareByDescending<AuraVideoStat> { it.rewatchCount * 3 + it.completedCount * 2 + it.watchCount }
          .thenByDescending { it.totalMinutes }
          .thenByDescending { it.lastWatchedMs }
      )
      .take(5)

    val featureMap = linkedMapOf<String, Pair<Int, Long>>()
    screenEvents.forEach { ev ->
      val key = ev.reasonOrDetail.trim()
      if (key.isBlank() || key == "private" || key.contains("hidden", ignoreCase = true)) return@forEach
      val cur = featureMap[key]
      val nextCount = (cur?.first ?: 0) + 1
      val nextTs = maxOf(cur?.second ?: 0L, ev.timestampMs)
      featureMap[key] = nextCount to nextTs
    }
    val topFeatures = featureMap.entries
      .map { (route, pair) -> AuraFeatureStat(routeName = route, visitCount = pair.first, lastVisitedMs = pair.second) }
      .sortedWith(compareByDescending<AuraFeatureStat> { it.visitCount }.thenByDescending { it.lastVisitedMs })
      .take(6)

    val bucketMinutes = bucketMs.mapValues { (_, ms) -> (ms / 60_000.0).roundToInt() }
    val peakEntry = bucketMs.maxByOrNull { it.value }
    val peakBucket = peakEntry?.takeIf { it.value > 0L }?.key

    val topArtists = artistMap.entries
      .filter { it.value.completes > 0 || it.value.listenedMs >= 30_000L }
      .map { (artist, acc) ->
        AuraArtistStat(
          artist = artist,
          completedPlays = acc.completes,
          totalMinutes = (acc.listenedMs / 60_000.0).roundToInt(),
          skipCount = acc.skips,
        )
      }
      .sortedWith(
        compareByDescending<AuraArtistStat> { it.completedPlays }
          .thenByDescending { it.totalMinutes }
          .thenBy { it.skipCount }
      )
      .take(5)

    // Long-term anchors vs Emerging interests
    val habitArtistAnchors = habitStates
      .filter { it.domain == "artist" && it.longTermScore >= 3f }
      .sortedByDescending { it.longTermScore }
      .map { it.habitKey }

    val longTermArtists = (
      habitArtistAnchors + artistMap.entries
        .filter { (_, acc) -> acc.completes >= 3 || acc.olderWeighted >= 2f }
        .sortedByDescending { it.value.olderWeighted + it.value.completes }
        .map { it.key }
      ).distinct()
      .filterNot { it.equals("Unknown", ignoreCase = true) || it.equals("<unknown>", ignoreCase = true) }
      .take(4)

    val emergingArtists = artistMap.entries
      .filter { (name, acc) ->
        !name.equals("Unknown", ignoreCase = true) &&
          !name.equals("<unknown>", ignoreCase = true) &&
          acc.recentWeighted >= 1.8f &&
          acc.recentWeighted > (acc.olderWeighted * 1.4f + 0.5f)
      }
      .sortedByDescending { it.value.recentWeighted }
      .map { it.key }
      .take(3)

    // Detect behavioral shifts cleanly
    val shifts = mutableListOf<AuraBehavioralShift>()
    val recentPeak = recentBucketMs.maxByOrNull { it.value }?.takeIf { it.value >= 120_000L }?.key
    val olderPeak = olderBucketMs.maxByOrNull { it.value }?.takeIf { it.value >= 120_000L }?.key
    if (recentPeak != null && olderPeak != null && recentPeak != olderPeak) {
      shifts += AuraBehavioralShift(
        key = "shift_time_${olderPeak.name}_to_${recentPeak.name}",
        type = AuraShiftType.TIME_WINDOW_SHIFT,
        fromLabel = olderPeak.name,
        toLabel = recentPeak.name,
        confidencePercent = 76,
      )
    }
    val topEmerging = emergingArtists.firstOrNull()
    val topLongTerm = longTermArtists.firstOrNull()
    if (topEmerging != null && topLongTerm != null && !topEmerging.equals(topLongTerm, ignoreCase = true)) {
      shifts += AuraBehavioralShift(
        key = "shift_artist_${topEmerging.lowercase()}",
        type = AuraShiftType.ARTIST_SHIFT,
        fromLabel = topLongTerm,
        toLabel = topEmerging,
        confidencePercent = 74,
      )
    }
    if (recentVideoMs > recentAudioMs && recentVideoMs >= 300_000L && olderAudioMs > olderVideoMs) {
      shifts += AuraBehavioralShift(
        key = "shift_media_video",
        type = AuraShiftType.MEDIA_BALANCE_SHIFT,
        fromLabel = "AUDIO",
        toLabel = "VIDEO",
        confidencePercent = 72,
      )
    }

    val topTracks = trackMap.entries
      .mapNotNull { (id, acc) ->
        val favBoost = if (id in favoriteIds) 2.5f else 0f
        val score = acc.completes * 2f + acc.replays * 1.5f + favBoost - acc.skips * 1.25f
        if (acc.completes == 0 && id !in favoriteIds && acc.listenedMs < 30_000L) {
          null
        } else {
          AuraTrackStat(
            trackId = id,
            title = acc.title.ifBlank { id },
            artist = acc.artist.ifBlank { "Unknown" },
            completedPlays = acc.completes,
            totalMinutes = (acc.listenedMs / 60_000.0).roundToInt(),
            affinityScore = score,
            replayCount = acc.replays,
          )
        }
      }
      .sortedWith(
        compareByDescending<AuraTrackStat> { it.affinityScore }
          .thenByDescending { it.completedPlays }
          .thenByDescending { it.totalMinutes }
      )
      .take(8)

    val recentSessions = sessions
      .sortedByDescending { it.endedAtMs }
      .take(10)
      .map { s ->
        AuraSessionSummary(
          id = s.id,
          startedAtMs = s.startedAtMs,
          endedAtMs = s.endedAtMs,
          totalMinutes = (s.totalListenedMs / 60_000.0).roundToInt(),
          tracksPlayed = s.tracksPlayed,
          tracksCompleted = s.tracksCompleted,
          tracksSkipped = s.tracksSkipped,
          timeBucket = bucketForHour(s.hourOfDay),
          isWeekend = s.isWeekend,
        )
      }

    val soundInsight = synthesizeSoundInsight(soundEvents, deviceEvents)
    val canvasInsight = synthesizeCanvasInsight(canvasEvents)
    val verseInsight = synthesizeVerseInsight(verseEvents)
    val echoAdaptivity = synthesizeEchoAdaptivity(echoEvents)

    val evidenceTotal = trackEvents.size + videoEvents.size + soundEvents.size + canvasEvents.size + verseEvents.size
    val overallConfidence = if (evidenceTotal == 0) {
      0
    } else {
      (42 + min(evidenceTotal * 3, 53)).coerceIn(42, 95)
    }

    return AuraStatsSnapshot(
      totalListeningMinutes = (totalAudioMs / 60_000.0).roundToInt(),
      totalVideoMinutes = (totalVideoMs / 60_000.0).roundToInt(),
      totalSessions = sessions.size,
      completedTracksCount = completedTracks,
      skippedTracksCount = skippedTracks,
      replayTracksCount = replayTracks,
      bucketMinutes = bucketMinutes,
      peakTimeBucket = peakBucket,
      weekdayMinutes = (weekdayMs / 60_000.0).roundToInt(),
      weekendMinutes = (weekendMs / 60_000.0).roundToInt(),
      topArtists = topArtists,
      topTracks = topTracks,
      topVideos = topVideos,
      topFeatures = topFeatures,
      recentSessions = recentSessions,
      longTermArtists = longTermArtists,
      emergingArtists = emergingArtists,
      behavioralShifts = shifts,
      soundInsight = soundInsight,
      canvasInsight = canvasInsight,
      verseInsight = verseInsight,
      echoAdaptivity = echoAdaptivity,
      overallConfidencePercent = overallConfidence,
    )
  }

  private fun synthesizeSoundInsight(
    soundEvents: List<AuraEventEntity>,
    deviceEvents: List<AuraEventEntity>,
  ): AuraSoundPreferenceInsight? {
    val adjusted = soundEvents.filter { it.eventType == AuraEventTypes.SOUND_ADJUSTED }
    if (adjusted.isEmpty() && deviceEvents.isEmpty()) return null

    var bassSum = 0f
    var loudSum = 0f
    var virtSum = 0f
    val reverbCounts = linkedMapOf<ReverbRoom, Int>()
    val presetCounts = linkedMapOf<String, Int>()
    var n = 0

    adjusted.forEach { ev ->
      // Packed detail format: "presetId|bass|loud|virt|balance|volPct|reverbRoom|source"
      val parts = ev.reasonOrDetail.split('|')
      if (parts.size >= 7) {
        val preset = parts[0].takeIf { it.isNotBlank() && it != "none" }
        val bass = parts[1].toFloatOrNull() ?: 0f
        val loud = parts[2].toFloatOrNull() ?: 0f
        val virt = parts[3].toFloatOrNull() ?: 0f
        val reverb = runCatching { ReverbRoom.valueOf(parts[6]) }.getOrDefault(ReverbRoom.NONE)
        bassSum += bass
        loudSum += loud
        virtSum += virt
        reverbCounts[reverb] = (reverbCounts[reverb] ?: 0) + 1
        if (preset != null) {
          presetCounts[preset] = (presetCounts[preset] ?: 0) + 1
        }
        n++
      }
    }

    val topDeviceLabel = deviceEvents
      .map { it.title }
      .filter { it.isNotBlank() }
      .groupingBy { it }
      .eachCount()
      .maxByOrNull { it.value }
      ?.key

    if (n == 0 && topDeviceLabel == null) return null

    val avgBass = if (n > 0) bassSum / n else 0f
    val avgLoud = if (n > 0) loudSum / n else 0f
    val avgVirt = if (n > 0) virtSum / n else 0f
    val domReverb = reverbCounts.maxByOrNull { it.value }?.key ?: ReverbRoom.NONE
    val topPreset = presetCounts.maxByOrNull { it.value }?.key
    val confidence = (52 + min(n * 8 + deviceEvents.size * 4, 42)).coerceIn(52, 94)

    return AuraSoundPreferenceInsight(
      preferredDeviceLabel = topDeviceLabel,
      dominantReverb = domReverb,
      avgBassStrength = avgBass,
      avgLoudnessStrength = avgLoud,
      avgVirtualizerStrength = avgVirt,
      preferredPresetId = topPreset,
      sampleCount = n,
      confidencePercent = confidence,
    )
  }

  private fun synthesizeCanvasInsight(canvasEvents: List<AuraEventEntity>): AuraCanvasPreferenceInsight? {
    if (canvasEvents.isEmpty()) return null
    val styleCounts = linkedMapOf<VisualizerStyle, Int>()
    val smoothCounts = linkedMapOf<CanvasSmoothingPreset, Int>()
    val tiltCounts = linkedMapOf<CanvasFrequencyTilt, Int>()
    val refreshCounts = linkedMapOf<CanvasRefreshRateMode, Int>()

    canvasEvents.forEach { ev ->
      // Packed format: "style|smoothing|tilt|sensitivity|refresh|trigger"
      val parts = ev.reasonOrDetail.split('|')
      if (parts.size >= 5) {
        val style = VisualizerStyle.fromWireName(parts[0])
        val smooth = CanvasSmoothingPreset.fromWireName(parts[1])
        val tilt = CanvasFrequencyTilt.fromWireName(parts[2])
        val refresh = CanvasRefreshRateMode.fromWireName(parts[4])
        styleCounts[style] = (styleCounts[style] ?: 0) + 1
        smoothCounts[smooth] = (smoothCounts[smooth] ?: 0) + 1
        tiltCounts[tilt] = (tiltCounts[tilt] ?: 0) + 1
        refreshCounts[refresh] = (refreshCounts[refresh] ?: 0) + 1
      }
    }
    if (styleCounts.isEmpty()) return null
    return AuraCanvasPreferenceInsight(
      preferredStyle = styleCounts.maxByOrNull { it.value }?.key ?: VisualizerStyle.LED_MATRIX,
      preferredRefreshMode = refreshCounts.maxByOrNull { it.value }?.key ?: CanvasRefreshRateMode.STANDARD_60HZ,
      preferredSmoothing = smoothCounts.maxByOrNull { it.value }?.key ?: CanvasSmoothingPreset.BALANCED,
      preferredTilt = tiltCounts.maxByOrNull { it.value }?.key ?: CanvasFrequencyTilt.NEUTRAL,
      sampleCount = canvasEvents.size,
      confidencePercent = (55 + min(canvasEvents.size * 9, 39)).coerceIn(55, 94),
    )
  }

  private fun synthesizeVerseInsight(verseEvents: List<AuraEventEntity>): AuraVersePreferenceInsight? {
    if (verseEvents.isEmpty()) return null
    var openCount = 0
    var syncCount = 0
    var translateSearchCount = 0
    val fontCounts = linkedMapOf<Int, Int>()

    verseEvents.forEach { ev ->
      // Packed format: "action|fontScaleLevel|syncOffsetMs"
      val parts = ev.reasonOrDetail.split('|')
      val action = parts.getOrNull(0).orEmpty()
      val fontScale = parts.getOrNull(1)?.toIntOrNull()
      when (action) {
        "opened" -> openCount++
        "sync_offset" -> syncCount++
        "font_scale" -> {
          if (fontScale != null && fontScale in 0..2) {
            fontCounts[fontScale] = (fontCounts[fontScale] ?: 0) + 1
          }
        }
        "translate", "search_external" -> translateSearchCount++
      }
    }

    val bestFont = fontCounts.maxByOrNull { it.value }?.key ?: 1
    return AuraVersePreferenceInsight(
      preferredFontScaleLevel = bestFont,
      lyricsOpenCount = openCount,
      syncAdjustCount = syncCount,
      translateOrSearchCount = translateSearchCount,
      confidencePercent = (54 + min(verseEvents.size * 7, 40)).coerceIn(54, 94),
    )
  }

  fun synthesizeEchoAdaptivity(echoEvents: List<AuraEventEntity>): AuraEchoAdaptivity {
    if (echoEvents.isEmpty()) return AuraEchoAdaptivity()
    var shown = 0
    var opened = 0
    var dismissed = 0
    var consecutiveDismiss = 0

    // Events arrive sorted newest-first from Room DAO; walk chronological oldest->newest for streak
    echoEvents.sortedBy { it.timestampMs }.forEach { ev ->
      when (ev.reasonOrDetail) {
        "shown" -> shown++
        "opened" -> {
          opened++
          consecutiveDismiss = 0
        }
        "dismissed", "ignored" -> {
          dismissed++
          consecutiveDismiss++
        }
      }
    }
    val totalInteractions = opened + dismissed
    val responsiveness = if (totalInteractions == 0) {
      100
    } else {
      ((opened.toFloat() / totalInteractions.toFloat()) * 100f).roundToInt().coerceIn(0, 100)
    }
    val quiet = consecutiveDismiss >= 3 || (dismissed >= 4 && opened == 0)
    return AuraEchoAdaptivity(
      shownCount = shown,
      openedCount = opened,
      dismissedCount = dismissed,
      consecutiveDismissOrIgnore = consecutiveDismiss,
      responsivenessPercent = responsiveness,
      deliverQuietly = quiet,
    )
  }
}
