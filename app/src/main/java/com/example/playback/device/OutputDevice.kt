package com.example.playback.device

import android.media.AudioDeviceInfo
import android.os.Build

/**
 * High-level output route classification for SONVA's device layer.
 * Note: This represents the *detected* Android audio output route and is kept strictly separate
 * from whether Pegel's AudioEffect chain could be verified on the active audio session.
 */
enum class DeviceKind {
  SPEAKER,
  WIRED,
  USB,
  BLUETOOTH,
  OTHER,
}

/**
 * Pure platform-independent representation of a detected media output device.
 */
data class OutputDevice(
  val key: String,
  val label: String,
  val kind: DeviceKind,
  val productName: String? = null,
  val isDefaultSpeaker: Boolean = false,
) {
  companion object {
    const val SPEAKER_KEY = "SPEAKER:Phone Speaker"

    fun kindOfKey(key: String): DeviceKind {
      val prefix = key.substringBefore(':').uppercase()
      return DeviceKind.entries.firstOrNull { it.name == prefix } ?: DeviceKind.OTHER
    }
  }
}

/**
 * Lightweight descriptor extracted from [AudioDeviceInfo] (or constructed directly in JVM tests).
 */
data class AudioDeviceDescriptor(
  val id: Int,
  val type: Int,
  val isSink: Boolean,
  val productName: String? = null,
  val address: String? = null,
)

object OutputDeviceResolver {

  /**
   * Call/voice-only Android routes that must NEVER trigger music EQ suggestions or device switches.
   */
  fun isCallOrIgnoredRoute(type: Int): Boolean = when (type) {
    AudioDeviceInfo.TYPE_BUILTIN_EARPIECE,
    AudioDeviceInfo.TYPE_TELEPHONY,
    AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
    AudioDeviceInfo.TYPE_UNKNOWN -> true
    else -> false
  }

  /**
   * Maps an Android [AudioDeviceInfo.getType] value to SONVA's [DeviceKind], or `null` if the
   * route is a call route or non-media route.
   */
  fun classifyMediaDeviceType(type: Int): DeviceKind? {
    if (isCallOrIgnoredRoute(type)) return null
    return when (type) {
      AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
      AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE -> DeviceKind.SPEAKER

      AudioDeviceInfo.TYPE_WIRED_HEADSET,
      AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
      AudioDeviceInfo.TYPE_LINE_ANALOG,
      AudioDeviceInfo.TYPE_LINE_DIGITAL,
      AudioDeviceInfo.TYPE_AUX_LINE -> DeviceKind.WIRED

      AudioDeviceInfo.TYPE_USB_DEVICE,
      AudioDeviceInfo.TYPE_USB_ACCESSORY,
      AudioDeviceInfo.TYPE_USB_HEADSET -> DeviceKind.USB

      AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
      AudioDeviceInfo.TYPE_HEARING_AID -> DeviceKind.BLUETOOTH

      else -> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
          (type == AudioDeviceInfo.TYPE_BLE_HEADSET || type == AudioDeviceInfo.TYPE_BLE_SPEAKER)
        ) {
          DeviceKind.BLUETOOTH
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
          type == AudioDeviceInfo.TYPE_BLE_BROADCAST
        ) {
          DeviceKind.BLUETOOTH
        } else {
          DeviceKind.OTHER
        }
      }
    }
  }

  fun fromDescriptor(descriptor: AudioDeviceDescriptor): OutputDevice? {
    if (!descriptor.isSink) return null
    val kind = classifyMediaDeviceType(descriptor.type) ?: return null
    val cleanProduct = descriptor.productName?.trim()?.takeIf { it.isNotEmpty() }
    val cleanAddress = descriptor.address?.trim()?.takeIf { it.isNotEmpty() }

    val label = when {
      kind == DeviceKind.SPEAKER -> "Phone Speaker"
      cleanProduct != null -> cleanProduct
      kind == DeviceKind.WIRED -> "Wired Headphones"
      kind == DeviceKind.USB -> "USB Audio"
      kind == DeviceKind.BLUETOOTH -> "Bluetooth Audio"
      else -> "External Audio"
    }

    val keySuffix = when {
      kind == DeviceKind.SPEAKER -> "Phone Speaker"
      cleanProduct != null -> cleanProduct
      cleanAddress != null -> cleanAddress
      else -> "${kind.name.lowercase()}_${descriptor.type}"
    }

    return OutputDevice(
      key = "${kind.name}:$keySuffix",
      label = label,
      kind = kind,
      productName = cleanProduct,
      isDefaultSpeaker = kind == DeviceKind.SPEAKER,
    )
  }

  fun fromAudioDeviceInfo(info: AudioDeviceInfo): OutputDevice? {
    val address = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
      runCatching { info.address }.getOrNull()
    } else {
      null
    }
    return fromDescriptor(
      AudioDeviceDescriptor(
        id = info.id,
        type = info.type,
        isSink = info.isSink,
        productName = info.productName?.toString(),
        address = address,
      )
    )
  }

  /**
   * Resolves all valid media sink devices (excluding call routes) and picks the active output route
   * using Android's typical media routing precedence: USB > BLUETOOTH > WIRED > OTHER > SPEAKER.
   */
  fun resolveConnectedAndActive(descriptors: List<AudioDeviceDescriptor>): Pair<List<OutputDevice>, OutputDevice?> {
    val devices = descriptors
      .mapNotNull(::fromDescriptor)
      .distinctBy { it.key }
    val active = devices.maxByOrNull { priorityOf(it.kind) }
    return devices to active
  }

  private fun priorityOf(kind: DeviceKind): Int = when (kind) {
    DeviceKind.USB -> 5
    DeviceKind.BLUETOOTH -> 4
    DeviceKind.WIRED -> 3
    DeviceKind.OTHER -> 2
    DeviceKind.SPEAKER -> 1
  }
}
