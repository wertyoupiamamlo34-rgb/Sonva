package com.example.data.model

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable
import java.util.UUID

enum class SonvaThemeMode(val wireName: String) {
  DARK("dark"),
  LIGHT("light"),
  COLORFUL("colorful");

  companion object {
    fun fromWireName(value: String?): SonvaThemeMode =
      entries.firstOrNull { it.wireName == value } ?: DARK
  }
}

enum class AppLanguage(val code: String, val displayLabel: String) {
  AR("ar", "العربية"),
  EN("en", "English"),
  FR("fr", "Français");

  companion object {
    fun fromCode(code: String?): AppLanguage =
      entries.firstOrNull { it.code == code } ?: AR
  }
}

enum class TrackSortOrder {
  DEFAULT,
  TITLE,
  ARTIST,
}

@Serializable
enum class QueueSource {
  ALL_SONGS,
  SORTED_LIBRARY,
  SEARCH_FILTERED,
  ARTIST,
  CUSTOM_PLAYLIST,
  SMART_PLAYLIST,
  UNKNOWN;

  companion object {
    fun fromRaw(raw: String?): QueueSource {
      val normalized = raw?.trim()?.uppercase() ?: return UNKNOWN
      return entries.firstOrNull { it.name == normalized } ?: UNKNOWN
    }
  }
}

@Serializable
enum class QueueEntryOrigin {
  SOURCE_TRACK,
  PLAY_NEXT_INJECTED,
  UNKNOWN;

  companion object {
    fun fromRaw(raw: String?): QueueEntryOrigin {
      val normalized = raw?.trim()?.uppercase()
      if (normalized.isNullOrEmpty()) return UNKNOWN
      return entries.firstOrNull { it.name == normalized } ?: UNKNOWN
    }
  }
}

@Immutable
@Serializable
data class QueueEntry(
  val entryId: String = newEntryId(),
  val track: AudioTrack,
  val origin: QueueEntryOrigin = QueueEntryOrigin.SOURCE_TRACK,
) {
  companion object {
    fun newEntryId(): String = UUID.randomUUID().toString()

    fun fromTrack(
      track: AudioTrack,
      origin: QueueEntryOrigin = QueueEntryOrigin.SOURCE_TRACK,
      entryId: String = newEntryId(),
    ): QueueEntry = QueueEntry(
      entryId = entryId,
      track = track,
      origin = origin,
    )
  }
}

@Immutable
@Serializable
data class AudioTrack(
  val id: String,
  val uri: String,
  val title: String,
  val artist: String,
  val album: String,
  val albumId: String = "",
  val albumArtUri: String = "",
  val durationMs: Long = 0L,
  val displayName: String = "",
  val path: String? = null,
  val dateAddedSec: Long = 0L,
  val sizeBytes: Long = 0L,
) {
  val displayTitle: String
    get() = title.trim().ifEmpty {
      displayName.substringBeforeLast('.').trim().ifEmpty { "Unknown Track" }
    }

  val displayArtist: String
    get() {
      val trimmed = artist.trim()
      return if (trimmed.isEmpty() || trimmed == "<unknown>") "Unknown Artist" else trimmed
    }

  val sourceForPlayback: String
    get() = path?.takeIf { it.isNotBlank() } ?: uri
}

@Immutable
@Serializable
data class VideoItem(
  val id: String,
  val uri: String,
  val title: String,
  val displayName: String,
  val path: String? = null,
  val durationMs: Long = 0L,
  val sizeBytes: Long = 0L,
  val dateAddedSec: Long = 0L,
  val width: Int = 0,
  val height: Int = 0,
  val mimeType: String = "",
  val bucketName: String = "",
  val thumbnailUri: String = "",
  val relativePath: String = "",
  val volumeName: String = "",
  val dateModifiedSec: Long = 0L,
  val generationAdded: Long = 0L,
  val generationModified: Long = 0L,
  val contentSha256: String? = null,
  val isAccessible: Boolean = true,
) {
  val displayTitle: String
    get() = title.trim().ifEmpty {
      displayName.substringBeforeLast('.').trim().ifEmpty { "Unknown Video" }
    }

  val resolutionLabel: String
    get() = if (width > 0 && height > 0) "${width}x${height}" else ""

  val identityKey: String
    get() = uri.ifBlank { id }
}

@Serializable
enum class VideoViewMode(val wireName: String) {
  LIST("list"),
  GRID_2("grid_2"),
  GRID_3("grid_3");

  fun next(): VideoViewMode = when (this) {
    LIST -> GRID_2
    GRID_2 -> GRID_3
    GRID_3 -> LIST
  }

  companion object {
    fun fromWireName(raw: String?): VideoViewMode =
      entries.firstOrNull { it.wireName == raw } ?: LIST
  }
}

@Serializable
enum class VideoSortField(val wireName: String) {
  MANUAL_DEFAULT("manual_default"),
  DATE_ADDED("date_added"),
  TITLE("title"),
  DURATION("duration"),
  SIZE("size");

  val supportsDirectionToggle: Boolean
    get() = this != MANUAL_DEFAULT

  fun defaultDirection(): SortDirection = when (this) {
    MANUAL_DEFAULT -> SortDirection.ASCENDING
    DATE_ADDED -> SortDirection.DESCENDING
    TITLE -> SortDirection.ASCENDING
    DURATION -> SortDirection.DESCENDING
    SIZE -> SortDirection.DESCENDING
  }

  companion object {
    fun fromWireName(raw: String?): VideoSortField =
      entries.firstOrNull { it.wireName == raw } ?: MANUAL_DEFAULT
  }
}

@Serializable
enum class SortDirection(val wireName: String) {
  ASCENDING("asc"),
  DESCENDING("desc");

  fun toggled(): SortDirection =
    if (this == ASCENDING) DESCENDING else ASCENDING

  companion object {
    fun fromWireName(raw: String?, fallback: SortDirection = DESCENDING): SortDirection =
      entries.firstOrNull { it.wireName == raw } ?: fallback
  }
}

@Immutable
@Serializable
data class VideoSortSpec(
  val field: VideoSortField = VideoSortField.MANUAL_DEFAULT,
  val direction: SortDirection = SortDirection.DESCENDING,
)

enum class VideoAccessState {
  FULL,
  PARTIAL,
  DENIED,
}

@Immutable
@Serializable
data class VideoIdentityRecord(
  val recordId: String,
  val lastKnownUri: String,
  val volumeName: String = "",
  val relativePath: String = "",
  val displayName: String = "",
  val title: String = "",
  val durationMs: Long = 0L,
  val sizeBytes: Long = 0L,
  val dateAddedSec: Long = 0L,
  val dateModifiedSec: Long = 0L,
  val generationModified: Long = 0L,
  val contentSha256: String? = null,
  val needsHashVerification: Boolean = false,
  val width: Int = 0,
  val height: Int = 0,
  val mimeType: String = "",
  val bucketName: String = "",
  val thumbnailUri: String = "",
  val isHidden: Boolean = false,
  val isExcluded: Boolean = false,
  val ambiguousCandidateUris: List<String> = emptyList(),
) {
  fun toFallbackVideoItem(isAccessible: Boolean): VideoItem = VideoItem(
    id = recordId,
    uri = lastKnownUri,
    title = title,
    displayName = displayName,
    path = null,
    durationMs = durationMs,
    sizeBytes = sizeBytes,
    dateAddedSec = dateAddedSec,
    width = width,
    height = height,
    mimeType = mimeType,
    bucketName = bucketName,
    thumbnailUri = thumbnailUri,
    relativePath = relativePath,
    volumeName = volumeName,
    dateModifiedSec = dateModifiedSec,
    generationModified = generationModified,
    contentSha256 = contentSha256,
    isAccessible = isAccessible,
  )
}

@Immutable
data class AmbiguousVideoMatch(
  val record: VideoIdentityRecord,
  val candidates: List<VideoItem>,
)

@Immutable
@Serializable
data class VolumeSyncState(
  val version: String = "",
  val lastGeneration: Long = 0L,
)

@Immutable
@Serializable
data class VideoPlaybackPositionEntry(
  val positionMs: Long,
  val durationMs: Long = 0L,
  val updatedAtMs: Long = 0L,
)

@Immutable
data class HiddenVaultLockState(
  val isPinConfigured: Boolean = false,
  val biometricEnabled: Boolean = false,
  val biometricAvailable: Boolean = false,
  val failedAttempts: Int = 0,
  val lockoutRemainingSec: Long = 0L,
  val isUnlocked: Boolean = false,
  val requiresKeystoreRecovery: Boolean = false,
)

@Immutable
@Serializable
data class LyricLine(
  val timeMs: Long,
  val text: String,
) {
  val isSynced: Boolean
    get() = timeMs >= 0L
}

@Immutable
data class PlaybackSnapshot(
  val playing: Boolean = false,
  val positionMs: Long = 0L,
  val durationMs: Long = 0L,
  val bufferedPositionMs: Long = 0L,
  val currentIndex: Int = -1,
  val currentTrack: AudioTrack? = null,
  val repeatMode: Int = 0, // 0 = off, 1 = one, 2 = all
  val shuffleMode: Boolean = false,
  val isFavorite: Boolean = false,
  val favoriteIds: Set<String> = emptySet(),
  val queue: List<AudioTrack> = emptyList(),
  val playbackSpeed: Float = 1.0f,
  val sleepTimerRemainingMs: Long = 0L,
  val sleepTimerEndOfTrack: Boolean = false,
) {
  val currentTrackId: String?
    get() = currentTrack?.id?.takeIf { it.isNotBlank() }
}

enum class VisualizerStyle(val wireName: String) {
  LED_MATRIX("led_matrix"),
  SPECTRUM_BARS("spectrum_bars"),
  AUDIO_WAVE("audio_wave"),
  RADIAL_PULSE("radial_pulse"),
  MIRROR_SYMMETRY("mirror_symmetry");

  companion object {
    fun fromWireName(raw: String?): VisualizerStyle =
      entries.firstOrNull { it.wireName == raw } ?: LED_MATRIX
  }
}

@Immutable
data class VisualizerFrame(
  val bins: List<Float> = emptyList(),
  val peaks: List<Float> = emptyList(),
  val waveform: List<Float> = emptyList(),
  val bassEnergy: Float = 0f,
  val midEnergy: Float = 0f,
  val highEnergy: Float = 0f,
  val beatPulse: Float = 0f,
  val peakLevel: Float = 0f,
  val isBeat: Boolean = false,
  val timestampMs: Long = 0L,
)

enum class CanvasSmoothingPreset(
  val wireName: String,
  val attackCoeff: Float,
  val decayCoeff: Float,
) {
  SNAPPY("snappy", attackCoeff = 0.84f, decayCoeff = 0.36f),
  BALANCED("balanced", attackCoeff = 0.68f, decayCoeff = 0.25f),
  SILKY("silky", attackCoeff = 0.46f, decayCoeff = 0.14f);

  companion object {
    fun fromWireName(raw: String?): CanvasSmoothingPreset =
      entries.firstOrNull { it.wireName == raw } ?: BALANCED
  }
}

enum class CanvasFrequencyTilt(
  val wireName: String,
  val bassGain: Float,
  val midGain: Float,
  val highGain: Float,
) {
  NEUTRAL("neutral", bassGain = 1.0f, midGain = 1.0f, highGain = 1.0f),
  BASS_FOCUS("bass_focus", bassGain = 1.32f, midGain = 0.96f, highGain = 0.84f),
  VOCAL_CLEAR("vocal_clear", bassGain = 0.86f, midGain = 1.28f, highGain = 1.04f),
  AIRY_TREBLE("airy_treble", bassGain = 0.88f, midGain = 1.0f, highGain = 1.34f);

  companion object {
    fun fromWireName(raw: String?): CanvasFrequencyTilt =
      entries.firstOrNull { it.wireName == raw } ?: NEUTRAL
  }
}

enum class CanvasRefreshRateMode(
  val wireName: String,
  val minIntervalMs: Long,
) {
  STANDARD_60HZ("standard_60hz", 16L),
  ECO_30HZ("eco_30hz", 33L);

  companion object {
    fun fromWireName(raw: String?): CanvasRefreshRateMode =
      entries.firstOrNull { it.wireName == raw } ?: STANDARD_60HZ
  }
}

@Immutable
data class CanvasSettings(
  val smoothing: CanvasSmoothingPreset = CanvasSmoothingPreset.BALANCED,
  val sensitivity: Float = 1.0f,
  val frequencyTilt: CanvasFrequencyTilt = CanvasFrequencyTilt.NEUTRAL,
  val refreshRateMode: CanvasRefreshRateMode = CanvasRefreshRateMode.STANDARD_60HZ,
) {
  fun normalized(): CanvasSettings = copy(
    sensitivity = sensitivity.coerceIn(0.5f, 1.8f),
  )
}

@Immutable
data class CanvasPerformanceSnapshot(
  val isActive: Boolean = false,
  val usingDirectPcm: Boolean = false,
  val framesProcessed: Long = 0L,
  val framesSkippedThrottle: Long = 0L,
  val lastComputeMicros: Long = 0L,
)

@Immutable
data class BackgroundSettings(
  val imagePath: String? = null,
  val opacity: Float = 0.28f,
  val blur: Float = 0f,
  val accentColorArgb: Long = 0xFFFF9D2E,
)

enum class BassBoostMode(val wireName: String, val centerHz: Int) {
  DEEP("deep", 50),
  WARM("warm", 85),
  PUNCHY("punchy", 110);

  companion object {
    fun fromWireName(raw: String?): BassBoostMode =
      entries.firstOrNull { it.wireName == raw } ?: WARM
  }
}

@Immutable
data class EqualizerState(
  val enabled: Boolean = true,
  val masterVolume: Float = 0.7f,
  val bassDb: Float = 0f,
  val bassMode: BassBoostMode = BassBoostMode.WARM,
  val trebleDb: Float = 0f,
  val virtualizerEnabled: Boolean = false,
  val virtualBass: Float = 0f,
  val selectedPreset: String = "Flat",
  val hasCustomPreset: Boolean = false,
  val bandsDb: List<Float> = List(10) { 0f },
  val customBandsDb: List<Float> = List(10) { 0f },
  val visualizerStyle: VisualizerStyle = VisualizerStyle.LED_MATRIX,
) {
  companion object {
    val BandLabels = listOf(
      "32Hz", "64Hz", "125Hz", "250Hz", "500Hz",
      "1kHz", "2kHz", "4kHz", "8kHz", "16kHz"
    )
    val BandFrequenciesHz = listOf(32, 64, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)

    val Presets: Map<String, List<Float>> = linkedMapOf(
      "Flat" to listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f),
      "Rock" to listOf(5f, 3f, -2f, -1f, 1f, 2f, 3f, 4f, 3f, 2f),
      "Pop" to listOf(2f, 3f, 4f, 3f, 0f, -1f, -2f, -1f, 2f, 3f),
      "Jazz" to listOf(3f, 2f, 1f, 2f, -1f, -2f, 0f, 1f, 2f, 3f),
      "Classical" to listOf(4f, 3f, 2f, 0f, -1f, -1f, 0f, 2f, 3f, 4f),
      "Electronic" to listOf(6f, 4f, 2f, 0f, -2f, 2f, 0f, 2f, 4f, 5f),
      "Hip Hop" to listOf(6f, 5f, 3f, 1f, -1f, -1f, 1f, 2f, 3f, 4f),
      "Vocal" to listOf(0f, -1f, -2f, 1f, 3f, 4f, 4f, 3f, 1f, 0f),
    )

    fun effectiveBandsDb(
      uiBandsDb: List<Float>,
      bassDb: Float,
      trebleDb: Float,
      bassMode: BassBoostMode = BassBoostMode.WARM,
    ): List<Float> = List(10) { uiIdx ->
      val base = uiBandsDb.getOrElse(uiIdx) { 0f }
      val clampedBass = bassDb.coerceIn(0f, 10f)
      val bassTilt = when (bassMode) {
        BassBoostMode.DEEP -> when (uiIdx) {
          0 -> clampedBass * 1.00f
          1 -> clampedBass * 0.72f
          2 -> clampedBass * 0.20f
          3 -> -clampedBass * 0.14f
          else -> 0f
        }
        BassBoostMode.WARM -> when (uiIdx) {
          0 -> clampedBass * 0.85f
          1 -> clampedBass * 0.85f
          2 -> clampedBass * 0.45f
          else -> 0f
        }
        BassBoostMode.PUNCHY -> when (uiIdx) {
          0 -> clampedBass * 0.45f
          1 -> clampedBass * 0.90f
          2 -> clampedBass * 0.82f
          3 -> clampedBass * 0.25f
          else -> 0f
        }
      }
      val trebleTilt = if (uiIdx >= 7) trebleDb * 0.7f else 0f
      (base + bassTilt + trebleTilt).coerceIn(-12f, 12f)
    }

    fun effectiveBandsDb(state: EqualizerState): List<Float> = effectiveBandsDb(
      uiBandsDb = state.bandsDb,
      bassDb = state.bassDb,
      trebleDb = state.trebleDb,
      bassMode = state.bassMode,
    )

    fun mapUiBandsToNativeBands(
      uiBandsDb: List<Float>,
      bassDb: Float,
      trebleDb: Float,
      nativeCenterFreqsHz: IntArray,
      bassMode: BassBoostMode = BassBoostMode.WARM,
    ): List<Float> {
      if (nativeCenterFreqsHz.isEmpty()) return emptyList()
      val sums = FloatArray(nativeCenterFreqsHz.size)
      val counts = IntArray(nativeCenterFreqsHz.size)
      val effective = effectiveBandsDb(
        uiBandsDb = uiBandsDb,
        bassDb = bassDb,
        trebleDb = trebleDb,
        bassMode = bassMode,
      )

      for (uiIdx in 0 until minOf(10, effective.size)) {
        val uiFreqLog = kotlin.math.ln(BandFrequenciesHz[uiIdx].toDouble())
        val effectiveDb = effective[uiIdx]
        var bestNative = 0
        var bestDist = Double.MAX_VALUE
        for (nIdx in nativeCenterFreqsHz.indices) {
          val nativeHz = nativeCenterFreqsHz[nIdx].coerceAtLeast(1).toDouble()
          val dist = kotlin.math.abs(kotlin.math.ln(nativeHz) - uiFreqLog)
          if (dist < bestDist) {
            bestDist = dist
            bestNative = nIdx
          }
        }
        sums[bestNative] += effectiveDb
        counts[bestNative]++
      }

      return List(nativeCenterFreqsHz.size) { nIdx ->
        if (counts[nIdx] > 0) (sums[nIdx] / counts[nIdx]).coerceIn(-12f, 12f) else 0f
      }
    }
  }
}

enum class NotificationToneOption(
  val key: String,
  val titleAr: String,
  val titleEn: String,
  val titleFr: String,
  val subtitleAr: String,
  val subtitleEn: String,
  val subtitleFr: String,
) {
  TONE_ONE(
    key = "tone_one",
    titleAr = "نبضة الأورا",
    titleEn = "Aura Pulse",
    titleFr = "Impulsion Aura",
    subtitleAr = "رنين دافئ ومتوازن للأغاني الجديدة",
    subtitleEn = "Warm balanced tone for new tracks",
    subtitleFr = "Tonalité douce et équilibrée pour nouveaux titres",
  ),
  TONE_TWO(
    key = "tone_two",
    titleAr = "وميض سونفا",
    titleEn = "Sonva Shimmer",
    titleFr = "Éclat Sonva",
    subtitleAr = "نغمة إلكترونية خفيفة وسريعة",
    subtitleEn = "Crisp luminous chime",
    subtitleFr = "Carillon lumineux et vif",
  ),
  TONE_THREE(
    key = "tone_three",
    titleAr = "صدى الطاقة",
    titleEn = "Energy Echo",
    titleFr = "Écho Énergie",
    subtitleAr = "نغمة حديثة بلمسة إيقاعية",
    subtitleEn = "Modern rhythmic alert",
    subtitleFr = "Alerte rythmique moderne",
  );

  fun titleFor(language: AppLanguage): String = when (language) {
    AppLanguage.AR -> titleAr
    AppLanguage.EN -> titleEn
    AppLanguage.FR -> titleFr
  }

  fun subtitleFor(language: AppLanguage): String = when (language) {
    AppLanguage.AR -> subtitleAr
    AppLanguage.EN -> subtitleEn
    AppLanguage.FR -> subtitleFr
  }

  companion object {
    fun fromKey(key: String?): NotificationToneOption =
      entries.firstOrNull { it.key == key } ?: TONE_ONE
  }
}

@Immutable
data class NotificationSettings(
  val enabled: Boolean = true,
  val soundEnabled: Boolean = true,
  val toneKey: String = NotificationToneOption.TONE_ONE.key,
)

@Immutable
data class PlaylistSummary(
  val name: String,
  val tracks: List<AudioTrack>,
  val isSmart: Boolean,
)

@Immutable
data class LibraryPreparationState(
  val isPreparing: Boolean = false,
  val audioCount: Int = 0,
  val videoCount: Int = 0,
  val lyricsCount: Int = 0,
)

@Immutable
data class PlaybackBehaviorSettings(
  val pauseOnHeadsetDisconnect: Boolean = true,
  val rememberPlaybackPosition: Boolean = true,
  val defaultVideoResizeMode: Int = 0, // 0 = FIT, 1 = FILL, 2 = ZOOM
  val videoAutoRotateFullscreen: Boolean = false,
)

@Immutable
data class CacheStorageStats(
  val totalBytes: Long = 0L,
  val albumArtBytes: Long = 0L,
  val videoThumbBytes: Long = 0L,
  val trimTempBytes: Long = 0L,
  val waveformEntryCount: Int = 0,
)

@Immutable
@Serializable
data class VerseTrackPreferences(
  val syncOffsetMs: Long = DEFAULT_SYNC_OFFSET_MS,
  val fontScaleLevel: Int = DEFAULT_FONT_SCALE_LEVEL,
  val updatedAtMs: Long = 0L,
) {
  fun normalized(): VerseTrackPreferences = copy(
    syncOffsetMs = syncOffsetMs.coerceIn(MIN_SYNC_OFFSET_MS, MAX_SYNC_OFFSET_MS),
    fontScaleLevel = fontScaleLevel.coerceIn(MIN_FONT_SCALE_LEVEL, MAX_FONT_SCALE_LEVEL),
  )

  val isDefault: Boolean
    get() = syncOffsetMs == DEFAULT_SYNC_OFFSET_MS && fontScaleLevel == DEFAULT_FONT_SCALE_LEVEL

  companion object {
    const val DEFAULT_SYNC_OFFSET_MS = 0L
    const val MIN_SYNC_OFFSET_MS = -15_000L
    const val MAX_SYNC_OFFSET_MS = 15_000L
    const val DEFAULT_FONT_SCALE_LEVEL = 1
    const val MIN_FONT_SCALE_LEVEL = 0
    const val MAX_FONT_SCALE_LEVEL = 2

    fun resolveTrackKey(track: AudioTrack?): String? {
      if (track == null) return null
      val id = track.id.trim()
      if (id.isNotEmpty()) return id
      val uri = track.uri.trim()
      if (uri.isNotEmpty()) return "__uri__:$uri"
      val path = track.path?.trim().orEmpty()
      if (path.isNotEmpty()) return "__path__:$path"
      val hasTitle = track.title.isNotBlank() || track.displayName.isNotBlank()
      val hasArtist = track.artist.trim().let { it.isNotEmpty() && it != "<unknown>" }
      if (!hasTitle && !hasArtist && track.durationMs <= 0L) return null
      return "__meta__:${track.displayTitle.lowercase()}|${track.displayArtist.lowercase()}|${track.durationMs}"
    }
  }
}


