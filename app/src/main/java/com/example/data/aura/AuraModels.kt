package com.example.data.aura

import androidx.compose.runtime.Immutable
import com.example.data.model.CanvasFrequencyTilt
import com.example.data.model.CanvasRefreshRateMode
import com.example.data.model.CanvasSettings
import com.example.data.model.CanvasSmoothingPreset
import com.example.data.model.VisualizerStyle
import com.example.playback.pegel.ReverbRoom

enum class AuraTimeBucket {
  MORNING,
  AFTERNOON,
  EVENING,
  NIGHT,
}

enum class AuraFeedbackOutcome {
  ACCEPTED,
  DISMISSED,
  IGNORED,
}

enum class AuraShiftType {
  TIME_WINDOW_SHIFT,
  ARTIST_SHIFT,
  MEDIA_BALANCE_SHIFT,
  SOUND_STYLE_SHIFT,
}

@Immutable
data class AuraArtistStat(
  val artist: String,
  val completedPlays: Int,
  val totalMinutes: Int,
  val skipCount: Int,
)

@Immutable
data class AuraTrackStat(
  val trackId: String,
  val title: String,
  val artist: String,
  val completedPlays: Int,
  val totalMinutes: Int,
  val affinityScore: Float,
  val replayCount: Int = 0,
)

@Immutable
data class AuraVideoStat(
  val videoId: String,
  val title: String,
  val watchCount: Int,
  val completedCount: Int,
  val rewatchCount: Int,
  val totalMinutes: Int,
  val lastWatchedMs: Long,
  val bucketName: String = "",
)

@Immutable
data class AuraFeatureStat(
  val routeName: String,
  val visitCount: Int,
  val lastVisitedMs: Long,
)

@Immutable
data class AuraSessionSummary(
  val id: Long,
  val startedAtMs: Long,
  val endedAtMs: Long,
  val totalMinutes: Int,
  val tracksPlayed: Int,
  val tracksCompleted: Int,
  val tracksSkipped: Int,
  val timeBucket: AuraTimeBucket,
  val isWeekend: Boolean,
)

@Immutable
data class AuraBehavioralShift(
  val key: String,
  val type: AuraShiftType,
  val fromLabel: String,
  val toLabel: String,
  val confidencePercent: Int,
)

@Immutable
data class AuraSoundPreferenceInsight(
  val preferredDeviceLabel: String? = null,
  val dominantReverb: ReverbRoom = ReverbRoom.NONE,
  val avgBassStrength: Float = 0f,
  val avgLoudnessStrength: Float = 0f,
  val avgVirtualizerStrength: Float = 0f,
  val preferredPresetId: String? = null,
  val sampleCount: Int = 0,
  val confidencePercent: Int = 0,
)

@Immutable
data class AuraCanvasPreferenceInsight(
  val preferredStyle: VisualizerStyle = VisualizerStyle.LED_MATRIX,
  val preferredRefreshMode: CanvasRefreshRateMode = CanvasRefreshRateMode.STANDARD_60HZ,
  val preferredSmoothing: CanvasSmoothingPreset = CanvasSmoothingPreset.BALANCED,
  val preferredTilt: CanvasFrequencyTilt = CanvasFrequencyTilt.NEUTRAL,
  val sampleCount: Int = 0,
  val confidencePercent: Int = 0,
)

@Immutable
data class AuraVersePreferenceInsight(
  val preferredFontScaleLevel: Int = 1,
  val lyricsOpenCount: Int = 0,
  val syncAdjustCount: Int = 0,
  val translateOrSearchCount: Int = 0,
  val confidencePercent: Int = 0,
)

@Immutable
data class AuraEchoAdaptivity(
  val shownCount: Int = 0,
  val openedCount: Int = 0,
  val dismissedCount: Int = 0,
  val consecutiveDismissOrIgnore: Int = 0,
  val responsivenessPercent: Int = 100,
  val deliverQuietly: Boolean = false,
)

@Immutable
data class AuraStatsSnapshot(
  val totalListeningMinutes: Int = 0,
  val totalVideoMinutes: Int = 0,
  val totalSessions: Int = 0,
  val completedTracksCount: Int = 0,
  val skippedTracksCount: Int = 0,
  val replayTracksCount: Int = 0,
  val bucketMinutes: Map<AuraTimeBucket, Int> = AuraTimeBucket.entries.associateWith { 0 },
  val peakTimeBucket: AuraTimeBucket? = null,
  val weekdayMinutes: Int = 0,
  val weekendMinutes: Int = 0,
  val topArtists: List<AuraArtistStat> = emptyList(),
  val topTracks: List<AuraTrackStat> = emptyList(),
  val topVideos: List<AuraVideoStat> = emptyList(),
  val topFeatures: List<AuraFeatureStat> = emptyList(),
  val recentSessions: List<AuraSessionSummary> = emptyList(),
  val longTermArtists: List<String> = emptyList(),
  val emergingArtists: List<String> = emptyList(),
  val behavioralShifts: List<AuraBehavioralShift> = emptyList(),
  val soundInsight: AuraSoundPreferenceInsight? = null,
  val canvasInsight: AuraCanvasPreferenceInsight? = null,
  val verseInsight: AuraVersePreferenceInsight? = null,
  val echoAdaptivity: AuraEchoAdaptivity = AuraEchoAdaptivity(),
  val overallConfidencePercent: Int = 0,
)

enum class AuraSuggestionKind {
  CONTEXTUAL_TIME_MIX,
  SOUND_PROFILE_MATCH,
  ARTIST_FOCUS,
  EMERGING_TASTE_MIX,
}

@Immutable
data class AuraSuggestion(
  val key: String,
  val kind: AuraSuggestionKind,
  val timeBucket: AuraTimeBucket? = null,
  val targetTrackIds: List<String> = emptyList(),
  val targetArtist: String? = null,
  val targetProfileId: Long? = null,
  val targetProfileName: String? = null,
  val targetDeviceLabel: String? = null,
  val evidenceCount: Int = 0,
  val confidencePercent: Int = 0,
  val isEmergingSignal: Boolean = false,
)

enum class AuraQuickDestination {
  VIDEOS,
  SONGS,
  ARTISTS,
  PLAYLISTS,
  RESONANCE,
}

@Immutable
data class AuraHomeInsight(
  val hasMeaningfulSignal: Boolean = false,
  val currentBucket: AuraTimeBucket = AuraTimeBucket.EVENING,
  val preferredDestination: AuraQuickDestination? = null,
  val secondaryDestination: AuraQuickDestination? = null,
  val highlightedShift: AuraBehavioralShift? = null,
  val topSuggestion: AuraSuggestion? = null,
)

@Immutable
data class AuraVideoRecommendation(
  val key: String,
  val videoId: String,
  val title: String,
  val evidenceCount: Int,
  val confidencePercent: Int,
  val isRewatchPattern: Boolean,
)

@Immutable
data class AuraSoundRecommendation(
  val key: String,
  val profileId: Long? = null,
  val profileName: String? = null,
  val deviceLabel: String? = null,
  val reverbRoom: ReverbRoom = ReverbRoom.NONE,
  val bassStrength: Float = 0f,
  val loudnessStrength: Float = 0f,
  val virtualizerStrength: Float = 0f,
  val evidenceCount: Int = 0,
  val confidencePercent: Int = 0,
)

@Immutable
data class AuraCanvasRecommendation(
  val key: String,
  val targetStyle: VisualizerStyle? = null,
  val targetSettings: CanvasSettings? = null,
  val evidenceCount: Int = 0,
  val confidencePercent: Int = 0,
)

@Immutable
data class AuraVerseRecommendation(
  val key: String,
  val targetFontScaleLevel: Int = 1,
  val evidenceCount: Int = 0,
  val confidencePercent: Int = 0,
)

@Immutable
data class AuraUnifiedInsights(
  val homeInsight: AuraHomeInsight = AuraHomeInsight(),
  val videoRecommendations: List<AuraVideoRecommendation> = emptyList(),
  val soundRecommendation: AuraSoundRecommendation? = null,
  val canvasRecommendation: AuraCanvasRecommendation? = null,
  val verseRecommendation: AuraVerseRecommendation? = null,
  val echoAdaptivity: AuraEchoAdaptivity = AuraEchoAdaptivity(),
)
