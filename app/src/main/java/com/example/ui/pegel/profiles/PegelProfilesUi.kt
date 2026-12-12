package com.example.ui.pegel.profiles

import com.example.data.pegel.PegelProfile
import com.example.data.pegel.PegelSavedDevice
import com.example.playback.device.DeviceKind
import com.example.playback.device.OutputDevice

data class ProfileRow(
  val profile: PegelProfile,
  val active: Boolean,
  val modified: Boolean,
  val boundDevices: List<DeviceRow>,
)

data class DeviceRow(
  val key: String,
  val label: String,
  val kind: DeviceKind,
  val connected: Boolean,
  val profileId: Long?,
  val forgettable: Boolean,
)

fun buildProfileRows(
  profiles: List<PegelProfile>,
  activeProfileId: Long?,
  modified: Boolean,
  devices: List<DeviceRow>,
): List<ProfileRow> {
  val byProfile = devices.groupBy { it.profileId }
  return profiles.map { p ->
    ProfileRow(
      profile = p,
      active = p.id == activeProfileId,
      modified = p.id == activeProfileId && modified,
      boundDevices = byProfile[p.id].orEmpty(),
    )
  }
}

fun buildDeviceRows(
  saved: List<PegelSavedDevice>,
  connected: OutputDevice?,
): List<DeviceRow> {
  val list = saved.toMutableList()
  if (connected != null && list.none { it.key == connected.key }) {
    list += PegelSavedDevice(
      key = connected.key,
      label = connected.label,
      profileId = null,
      lastSeen = 0L,
      type = connected.kind.name,
      suggestion = null,
    )
  }
  return list
    .map { d ->
      val isSpeaker = d.key == OutputDevice.SPEAKER_KEY
      val kind = if (isSpeaker) DeviceKind.SPEAKER else OutputDevice.kindOfKey(d.key)
      DeviceRow(
        key = d.key,
        label = d.label,
        kind = kind,
        connected = connected?.key == d.key,
        profileId = d.profileId,
        forgettable = !isSpeaker && connected?.key != d.key,
      )
    }
    .sortedWith(
      compareBy<DeviceRow> { it.key != OutputDevice.SPEAKER_KEY }
        .thenBy(String.CASE_INSENSITIVE_ORDER) { it.label }
    )
}
