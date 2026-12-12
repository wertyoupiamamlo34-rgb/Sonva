package com.example.playback.device

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Watches connected audio output devices using [AudioManager.registerAudioDeviceCallback] without
 * requesting any Bluetooth permissions (`BLUETOOTH`, `BLUETOOTH_CONNECT`, etc.).
 *
 * Strictly separates *detected output device* ([activeDevice]) from Pegel's verified AudioEffect
 * session status (`PegelRuntimeStatus`). Call routes (`EARPIECE`, `TELEPHONY`, `BLUETOOTH_SCO`)
 * are filtered out automatically.
 */
class SonvaDeviceWatcher(
  context: Context,
  private val callbackHandler: Handler? = Handler(Looper.getMainLooper()),
) {

  private val audioManager = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

  private val _connectedDevices = MutableStateFlow<List<OutputDevice>>(emptyList())
  val connectedDevices: StateFlow<List<OutputDevice>> = _connectedDevices.asStateFlow()

  private val _activeDevice = MutableStateFlow<OutputDevice?>(null)
  val activeDevice: StateFlow<OutputDevice?> = _activeDevice.asStateFlow()

  @Volatile
  private var started = false

  private val deviceCallback = object : AudioDeviceCallback() {
    override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
      refreshFromAudioManager()
    }

    override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
      refreshFromAudioManager()
    }
  }

  @Synchronized
  fun start() {
    if (started) return
    started = true
    runCatching {
      audioManager?.registerAudioDeviceCallback(deviceCallback, callbackHandler)
    }
    refreshFromAudioManager()
  }

  @Synchronized
  fun stop() {
    if (!started) return
    started = false
    runCatching {
      audioManager?.unregisterAudioDeviceCallback(deviceCallback)
    }
  }

  fun refreshFromAudioManager() {
    val manager = audioManager ?: return
    val outputs = runCatching { manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS) }.getOrNull()
      ?: return
    val descriptors = outputs.map { info ->
      val addr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        runCatching { info.address }.getOrNull()
      } else {
        null
      }
      AudioDeviceDescriptor(
        id = info.id,
        type = info.type,
        isSink = info.isSink,
        productName = info.productName?.toString(),
        address = addr,
      )
    }
    updateFromDescriptors(descriptors)
  }

  /**
   * Deterministic entry point for both [AudioManager] polling and JVM/Robolectric unit tests.
   */
  fun updateFromDescriptors(descriptors: List<AudioDeviceDescriptor>) {
    val (devices, active) = OutputDeviceResolver.resolveConnectedAndActive(descriptors)
    _connectedDevices.value = devices
    _activeDevice.value = active
  }
}
