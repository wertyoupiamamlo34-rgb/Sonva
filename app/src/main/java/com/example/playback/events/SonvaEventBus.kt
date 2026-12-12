package com.example.playback.events

import com.example.data.model.QueueSource
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

enum class TransitionReason {
  COMPLETED,
  MANUAL_SKIP,
  MANUAL_SWITCH,
  PAUSED,
  STOPPED,
}

enum class PauseOrigin {
  USER,
  FORCED_EXTERNAL,
}

sealed interface SonvaDomainEvent {
  val timestampMs: Long

  data class TrackStarted(
    val trackId: String,
    val artist: String,
    val title: String,
    val durationMs: Long,
    val source: QueueSource,
    override val timestampMs: Long = System.currentTimeMillis(),
  ) : SonvaDomainEvent

  data class TrackEndedOrTransitioned(
    val trackId: String,
    val artist: String,
    val title: String,
    val listenedMs: Long,
    val durationMs: Long,
    val completionRatio: Float,
    val reason: TransitionReason,
    val pauseOrigin: PauseOrigin = PauseOrigin.USER,
    val album: String = "",
    val isReplay: Boolean = false,
    val queueSource: QueueSource = QueueSource.UNKNOWN,
    override val timestampMs: Long = System.currentTimeMillis(),
  ) : SonvaDomainEvent

  data class FavoriteToggled(
    val trackId: String,
    val isFavorite: Boolean,
    override val timestampMs: Long = System.currentTimeMillis(),
  ) : SonvaDomainEvent

  data class PlaylistInteraction(
    val playlistName: String,
    val isSmart: Boolean,
    val action: String,
    val trackCount: Int = 0,
    override val timestampMs: Long = System.currentTimeMillis(),
  ) : SonvaDomainEvent

  data class AudioProfileApplied(
    val profileId: Long?,
    val profileName: String? = null,
    val outputDeviceKey: String? = null,
    override val timestampMs: Long = System.currentTimeMillis(),
  ) : SonvaDomainEvent

  data class SoundEffectAdjusted(
    val presetId: String? = null,
    val eqOn: Boolean = true,
    val bassStrength: Float = 0f,
    val loudnessStrength: Float = 0f,
    val virtualizerStrength: Float = 0f,
    val balance: Float = 0f,
    val masterVolumePercent: Int = 100,
    val reverbRoom: String = "NONE",
    val deviceKey: String = "",
    val source: String = "manual",
    override val timestampMs: Long = System.currentTimeMillis(),
  ) : SonvaDomainEvent

  data class OutputDeviceChanged(
    val deviceKey: String,
    val deviceType: String,
    val label: String,
    override val timestampMs: Long = System.currentTimeMillis(),
  ) : SonvaDomainEvent

  data class VideoSessionRecorded(
    val videoId: String,
    val title: String,
    val watchedMs: Long,
    val durationMs: Long,
    val completed: Boolean,
    val bucketName: String = "",
    val isRewatch: Boolean = false,
    override val timestampMs: Long = System.currentTimeMillis(),
  ) : SonvaDomainEvent

  data class ScreenVisited(
    val routeName: String,
    val featureCategory: String = "",
    val dwellMs: Long = 0L,
    override val timestampMs: Long = System.currentTimeMillis(),
  ) : SonvaDomainEvent

  data class CanvasPreferenceUpdated(
    val visualizerStyle: String,
    val smoothing: String,
    val frequencyTilt: String,
    val sensitivity: Float,
    val refreshRateMode: String,
    val trigger: String = "tuning",
    override val timestampMs: Long = System.currentTimeMillis(),
  ) : SonvaDomainEvent

  data class VerseActionRecorded(
    val trackKey: String,
    val action: String,
    val fontScaleLevel: Int = 1,
    val syncOffsetMs: Long = 0L,
    override val timestampMs: Long = System.currentTimeMillis(),
  ) : SonvaDomainEvent

  data class EchoNotificationInteraction(
    val outcome: String,
    val trackCount: Int = 1,
    override val timestampMs: Long = System.currentTimeMillis(),
  ) : SonvaDomainEvent

  data class AuraSuggestionFeedback(
    val suggestionKey: String,
    val kind: String,
    val outcome: String,
    override val timestampMs: Long = System.currentTimeMillis(),
  ) : SonvaDomainEvent

  data class MediaLibrarySynced(
    val audioCount: Int,
    val videoCount: Int,
    override val timestampMs: Long = System.currentTimeMillis(),
  ) : SonvaDomainEvent
}

/**
 * Central non-blocking playback and interaction domain event bus.
 * Uses a buffered [MutableSharedFlow] so media pipelines never block on storage/analytics consumers.
 */
object SonvaEventBus {
  private val _events = MutableSharedFlow<SonvaDomainEvent>(
    replay = 0,
    extraBufferCapacity = 64,
    onBufferOverflow = BufferOverflow.DROP_OLDEST,
  )

  val events: SharedFlow<SonvaDomainEvent> = _events.asSharedFlow()

  fun emit(event: SonvaDomainEvent): Boolean = _events.tryEmit(event)
}
