package com.example.ui.pegel.profiles

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.pegel.PegelNameError
import com.example.data.pegel.PegelNameException
import com.example.data.pegel.PegelProfile
import com.example.data.pegel.PegelStoredSnapshot
import com.example.data.pegel.SonvaPegelRepository
import com.example.playback.MediaEngineHolder
import com.example.playback.device.OutputDevice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class PegelProfilesScreenState(
  val profiles: List<ProfileRow> = emptyList(),
  val rawProfiles: List<PegelProfile> = emptyList(),
  val devices: List<DeviceRow> = emptyList(),
  val activeModified: ProfileRow? = null,
)

class PegelProfilesViewModel(
  application: Application,
  private val repository: SonvaPegelRepository = MediaEngineHolder.ensurePegelRepository(application),
  private val activeDeviceFlow: StateFlow<OutputDevice?> = MediaEngineHolder.ensureDeviceWatcher(application).activeDevice,
  private val onSyncSnapshot: (PegelStoredSnapshot) -> Unit = { snap ->
    MediaEngineHolder.syncFromRepositorySnapshot(snap)
  },
) : AndroidViewModel(application) {

  val ui: StateFlow<PegelProfilesScreenState> = combine(
    repository.profilesFlow,
    repository.devicesFlow,
    repository.activeProfileFlow,
    repository.modifiedFlow,
    activeDeviceFlow,
  ) { profiles, devices, active, modified, connected ->
    val deviceRows = buildDeviceRows(devices, connected)
    val profileRows = buildProfileRows(profiles, active?.id, modified, deviceRows)
    PegelProfilesScreenState(
      profiles = profileRows,
      rawProfiles = profiles,
      devices = deviceRows,
      activeModified = profileRows.firstOrNull { it.active && it.modified },
    )
  }.stateIn(
    scope = viewModelScope,
    started = SharingStarted.Eagerly,
    initialValue = PegelProfilesScreenState(),
  )

  fun load(id: Long) {
    viewModelScope.launch {
      if (repository.loadProfile(id) != null) {
        onSyncSnapshot(repository.store.readSnapshot())
      }
    }
  }

  fun save() {
    viewModelScope.launch {
      repository.saveActiveProfile()
    }
  }

  fun discard() {
    viewModelScope.launch {
      if (repository.discardChanges() != null) {
        onSyncSnapshot(repository.store.readSnapshot())
      }
    }
  }

  fun delete(id: Long) {
    viewModelScope.launch {
      repository.deleteProfile(id)
      onSyncSnapshot(repository.store.readSnapshot())
    }
  }

  fun bind(row: DeviceRow, profileId: Long?) {
    viewModelScope.launch {
      repository.bindProfileToDevice(row.key, row.label, profileId)
      if (row.connected && profileId != null) {
        if (repository.loadProfile(profileId) != null) {
          onSyncSnapshot(repository.store.readSnapshot())
        }
      }
    }
  }

  fun forget(key: String) {
    viewModelScope.launch {
      repository.forgetDevice(key)
    }
  }

  suspend fun saveAs(name: String): PegelNameError? {
    val result = repository.saveAsProfile(name)
    if (result.isSuccess) return null
    return (result.exceptionOrNull() as? PegelNameException)?.error
  }

  suspend fun rename(id: Long, name: String): PegelNameError? {
    val result = repository.renameProfile(id, name)
    if (result.isSuccess) return null
    return (result.exceptionOrNull() as? PegelNameException)?.error
  }

  suspend fun profileText(id: Long): String? = repository.profileText(id)

  suspend fun importProfile(text: String): Result<PegelProfile> {
    val result = repository.importProfile(text)
    if (result.isSuccess) {
      onSyncSnapshot(repository.store.readSnapshot())
    }
    return result
  }

  companion object {
    fun factory(application: Application): ViewModelProvider.Factory = viewModelFactory {
      initializer { PegelProfilesViewModel(application) }
    }
  }
}
