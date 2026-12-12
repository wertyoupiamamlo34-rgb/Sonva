package com.example.ui.pegel.suggest

import com.example.data.pegel.PegelSavedDevice
import com.example.playback.device.DeviceKind
import com.example.playback.device.DeviceType
import com.example.playback.device.HeadphoneModel
import com.example.playback.device.OutputDevice
import com.example.playback.device.SonvaHeadphoneCatalog

/** What Pegel offers for the active or selected output device. */
sealed interface PegelSuggestion {
  data object None : PegelSuggestion
  /** Measured AutoEq correction for recognized headphones. */
  data class Headphones(
    val device: OutputDevice,
    val model: HeadphoneModel,
    val alternatives: List<HeadphoneModel>,
  ) : PegelSuggestion
  /** Pegel starter curve for this device category. */
  data class StartCurve(val device: OutputDevice, val type: DeviceType) : PegelSuggestion
  /** Unknown output type: ask the user what kind of device it is. */
  data class AskType(val device: OutputDevice) : PegelSuggestion
  /** Headphones not recognized by Bluetooth/USB name: let user search the AutoEq catalog. */
  data class PickModel(val device: OutputDevice) : PegelSuggestion
}

/**
 * Pure suggestion resolver faithful to upstream Pegel `suggestionFor`:
 * - [askAgain] ignores prior dismissals and bound profiles when opened manually from Profiles.
 */
fun pegelSuggestionFor(
  connected: OutputDevice?,
  stored: PegelSavedDevice?,
  catalog: SonvaHeadphoneCatalog?,
  askAgain: Boolean = false,
): PegelSuggestion {
  connected ?: return PegelSuggestion.None
  if (!askAgain && (stored?.profileId != null || stored?.suggestion != null)) {
    return PegelSuggestion.None
  }
  if (connected.kind == DeviceKind.SPEAKER) {
    return PegelSuggestion.StartCurve(connected, DeviceType.PHONE_SPEAKER)
  }
  val type = DeviceType.of(stored?.type)
  if (type != null && type != DeviceType.HEADPHONES) {
    return PegelSuggestion.StartCurve(connected, type)
  }
  catalog ?: return PegelSuggestion.None
  val matches = catalog.match(connected.label)
  return when {
    matches.isNotEmpty() -> PegelSuggestion.Headphones(connected, matches.first(), matches.drop(1))
    type == DeviceType.HEADPHONES -> PegelSuggestion.PickModel(connected)
    else -> PegelSuggestion.AskType(connected)
  }
}
