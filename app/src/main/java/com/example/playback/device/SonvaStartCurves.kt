package com.example.playback.device

import com.example.playback.pegel.ReverbRoom
import com.example.playback.pegel.SoundState

/**
 * Pegel device type classification stored in `DeviceEntity.type` (alongside SONVA's hardware
 * [DeviceKind]) so users can refine speaker size / car / headphone suggestions interactively.
 */
enum class DeviceType {
  HEADPHONES,
  SPEAKER_SMALL,
  SPEAKER_LARGE,
  CAR,
  PHONE_SPEAKER;

  companion object {
    fun of(name: String?): DeviceType? = entries.firstOrNull { it.name == name }
  }
}

/**
 * Upstream Pegel starter EQ curves for non-AutoEq outputs.
 */
fun startCurveDb(type: DeviceType): List<Float> = when (type) {
  DeviceType.HEADPHONES -> listOf(1.5f, 1f, 0f, -0.5f, 0f, 0f, 0.5f, 1.5f, 1.5f, 1f)
  DeviceType.SPEAKER_SMALL -> listOf(-6f, -3f, 0f, 1f, 0f, 0f, 1f, 1.5f, 1.5f, 0f)
  DeviceType.SPEAKER_LARGE -> listOf(1.5f, 1f, 0.5f, 0f, 0f, 0f, 0f, 1f, 1f, 0.5f)
  DeviceType.CAR -> listOf(3f, 2f, 0f, -2f, 0f, 1f, 1.5f, 1f, 0f, -1f)
  DeviceType.PHONE_SPEAKER -> listOf(-8f, -4f, -1f, 1f, 0f, 0f, 1f, 1.5f, 1f, -2f)
}

/**
 * Built-in starter sound curves for output devices that do not match an entry in
 * [SonvaHeadphoneCatalog] (phone speaker, external speakers, car audio, generic headphones).
 */
enum class StartCurveKind(
  val id: String,
  val defaultProfileName: String,
  val soundState: SoundState,
) {
  PHONE_SPEAKER(
    id = "start_phone_speaker",
    defaultProfileName = "Phone Speaker",
    soundState = SoundState(
      eqOn = true,
      gainsDb = listOf(-6f, -3f, 0f, 0.5f, 1f, 1.5f, 1.5f, 1f, 1f, 0.5f),
      presetId = null,
      bassOn = false,
      bassStrength = 0f,
      loudnessOn = false,
      loudnessStrength = 0.25f,
      virtualizerOn = false,
      virtualizerStrength = 0f,
      reverb = ReverbRoom.NONE,
      balance = 0f,
    ).normalized(),
  ),
  EXTERNAL_SPEAKER(
    id = "start_external_speaker",
    defaultProfileName = "External Speaker",
    soundState = SoundState(
      eqOn = true,
      gainsDb = listOf(2f, 1.5f, 0.5f, 0f, 0f, 0f, 0.5f, 1.5f, 2f, 1.5f),
      presetId = null,
      bassOn = true,
      bassStrength = 0.25f,
      loudnessOn = false,
      loudnessStrength = 0.3f,
      virtualizerOn = false,
      virtualizerStrength = 0f,
      reverb = ReverbRoom.NONE,
      balance = 0f,
    ).normalized(),
  ),
  CAR_AUDIO(
    id = "start_car_audio",
    defaultProfileName = "Car Audio",
    soundState = SoundState(
      eqOn = true,
      gainsDb = listOf(3f, 2f, 0.5f, -1f, 0f, 1.5f, 2f, 1.5f, 1f, 0.5f),
      presetId = null,
      bassOn = true,
      bassStrength = 0.3f,
      loudnessOn = false,
      loudnessStrength = 0.3f,
      virtualizerOn = false,
      virtualizerStrength = 0f,
      reverb = ReverbRoom.NONE,
      balance = 0f,
    ).normalized(),
  ),
  GENERIC_HEADPHONES(
    id = "start_generic_headphones",
    defaultProfileName = "Headphones",
    soundState = SoundState(
      eqOn = true,
      gainsDb = listOf(2f, 1.5f, 0f, -0.5f, 0f, 0.5f, 1.5f, 2f, 1f, 0f),
      presetId = null,
      bassOn = false,
      bassStrength = 0.35f,
      loudnessOn = false,
      loudnessStrength = 0.3f,
      virtualizerOn = false,
      virtualizerStrength = 0.3f,
      reverb = ReverbRoom.NONE,
      balance = 0f,
    ).normalized(),
  ),
}

sealed interface DeviceCurveSuggestion {
  val device: OutputDevice

  data class AutoEqMatches(
    override val device: OutputDevice,
    val matches: List<HeadphoneModel>,
  ) : DeviceCurveSuggestion {
    fun soundStateFor(model: HeadphoneModel): SoundState = SoundState(
      eqOn = true,
      gainsDb = model.correctionDb(),
      presetId = null,
      bassOn = false,
      bassStrength = 0f,
      loudnessOn = false,
      loudnessStrength = 0.3f,
      virtualizerOn = false,
      virtualizerStrength = 0f,
      reverb = ReverbRoom.NONE,
      balance = 0f,
    ).normalized()
  }

  data class StartCurves(
    override val device: OutputDevice,
    val recommended: StartCurveKind,
    val alternatives: List<StartCurveKind>,
  ) : DeviceCurveSuggestion
}

object SonvaStartCurves {

  private val CAR_KEYWORDS = listOf(
    "car", "auto", "carplay", "uconnect", "sync", "mbux", "android auto",
    "toyota", "honda", "ford", "chevrolet", "hyundai", "kia", "bmw",
    "mercedes", "audi", "volkswagen", "mazda", "nissan", "subaru", "tesla",
    "lexus", "volvo", "pioneer", "kenwood", "alpine", "jvc",
  )

  private val SPEAKER_KEYWORDS = listOf(
    "speaker", "soundbar", "boombox", "homepod", "echo", "sonos", "bose soundlink",
    "jbl flip", "jbl charge", "jbl xtreme", "marshall", "ue boom", "megaboom",
    "hdmi", "tv", "dock",
  )

  fun isCarAudioLabel(label: String): Boolean {
    val lower = label.lowercase()
    return CAR_KEYWORDS.any { kw ->
      Regex("\\b${Regex.escape(kw)}\\b").containsMatchIn(lower)
    }
  }

  fun isExternalSpeakerLabel(label: String): Boolean {
    val lower = label.lowercase()
    return SPEAKER_KEYWORDS.any { kw -> kw in lower }
  }

  fun recommendedStartCurveFor(device: OutputDevice): StartCurveKind = when (device.kind) {
    DeviceKind.SPEAKER -> StartCurveKind.PHONE_SPEAKER
    DeviceKind.OTHER -> when {
      isCarAudioLabel(device.label) -> StartCurveKind.CAR_AUDIO
      else -> StartCurveKind.EXTERNAL_SPEAKER
    }
    DeviceKind.BLUETOOTH -> when {
      isCarAudioLabel(device.label) -> StartCurveKind.CAR_AUDIO
      isExternalSpeakerLabel(device.label) -> StartCurveKind.EXTERNAL_SPEAKER
      else -> StartCurveKind.GENERIC_HEADPHONES
    }
    DeviceKind.WIRED,
    DeviceKind.USB -> StartCurveKind.GENERIC_HEADPHONES
  }

  fun alternativesFor(recommended: StartCurveKind): List<StartCurveKind> =
    StartCurveKind.entries.filter { it != recommended }

  /**
   * Produces smart curve suggestions for [device]:
   * - Phone speakers always get [StartCurveKind.PHONE_SPEAKER] starter curves.
   * - Other devices first query [SonvaHeadphoneCatalog.match] using intact AutoEq records.
   * - If no catalog match exists, falls back to [DeviceCurveSuggestion.StartCurves].
   */
  fun suggestForDevice(
    device: OutputDevice,
    catalog: SonvaHeadphoneCatalog,
  ): DeviceCurveSuggestion {
    if (device.kind != DeviceKind.SPEAKER && !isCarAudioLabel(device.label)) {
      val matches = catalog.match(device.label)
      if (matches.isNotEmpty()) {
        return DeviceCurveSuggestion.AutoEqMatches(device = device, matches = matches)
      }
    }
    val recommended = recommendedStartCurveFor(device)
    return DeviceCurveSuggestion.StartCurves(
      device = device,
      recommended = recommended,
      alternatives = alternativesFor(recommended),
    )
  }
}
