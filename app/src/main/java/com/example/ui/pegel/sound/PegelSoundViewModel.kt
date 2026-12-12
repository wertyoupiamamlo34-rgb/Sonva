package com.example.ui.pegel.sound

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.pegel.PegelNameError
import com.example.data.pegel.PegelNameException
import com.example.data.pegel.PegelProfile
import com.example.data.pegel.PegelSettings
import com.example.data.pegel.SonvaPegelRepository
import com.example.playback.MediaEngineHolder
import com.example.playback.PegelRuntimeStatus
import com.example.playback.pegel.BUILT_IN_PRESETS
import com.example.playback.pegel.SoundState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Coordinates SONVA's embedded Pegel Sound screen actions with [SonvaPegelRepository] and
 * [MediaEngineHolder] (coordinator + `SonvaMasterVolumeAudioProcessor`).
 */
class PegelSoundViewModel(
  application: Application,
  private val repository: SonvaPegelRepository = MediaEngineHolder.ensurePegelRepository(application),
  private val runtimeStatusFlow: StateFlow<PegelRuntimeStatus> = MediaEngineHolder.pegelStatus,
  private val onApplySound: (SoundState, Long?) -> Unit = { s, id ->
    MediaEngineHolder.applySoundState(s, activeProfileId = id, persist = false)
  },
  private val onApplySettings: (PegelSettings) -> Unit = { cfg ->
    MediaEngineHolder.applyPegelSettings(cfg, persist = false)
  },
  private val onApplyMasterVolume: (Int) -> Unit = { pct ->
    MediaEngineHolder.setMasterVolumePercent(pct, persist = false)
  },
  private val onDetachPlayers: () -> Unit = { MediaEngineHolder.detachPlayers() },
  private val onRetryPrivate: () -> Unit = { MediaEngineHolder.retryPrivateSession() },
) : AndroidViewModel(application) {

  private val notificationsAllowed = MutableStateFlow(true)

  private data class ProfileMeta(val active: PegelProfile?, val modified: Boolean)

  private val profileMetaFlow = combine(
    repository.activeProfileFlow,
    repository.modifiedFlow,
    ::ProfileMeta,
  )

  private val statusAndNotifFlow = combine(
    runtimeStatusFlow,
    notificationsAllowed,
    ::Pair,
  )

  val ui: StateFlow<PegelSoundUi> = combine(
    repository.snapshotFlow,
    repository.customPresetsFlow,
    profileMetaFlow,
    statusAndNotifFlow,
  ) { snap, presets, meta, (runtimeStatus, notifOk) ->
    buildPegelSoundUi(
      settings = snap.settings,
      state = snap.working,
      customPresets = presets,
      activeProfile = meta.active,
      modified = meta.modified,
      runtimeStatus = runtimeStatus,
      notificationsAllowed = notifOk,
    )
  }.stateIn(
    scope = viewModelScope,
    started = SharingStarted.Eagerly,
    initialValue = buildPegelSoundUi(
      settings = PegelSettings(),
      state = SoundState(),
      customPresets = emptyList(),
      activeProfile = null,
      modified = false,
      runtimeStatus = runtimeStatusFlow.value,
      notificationsAllowed = true,
    ),
  )

  fun setNotificationsAllowed(allowed: Boolean) {
    notificationsAllowed.value = allowed
  }

  fun setEnabled(enabled: Boolean) {
    viewModelScope.launch {
      val next = repository.updateSettings { it.copy(enabled = enabled) }
      onApplySettings(next)
    }
  }

  fun setMasterVolumePercent(percent: Int) {
    val clamped = percent.coerceIn(
      PegelSettings.MASTER_VOLUME_MIN_PERCENT,
      PegelSettings.MASTER_VOLUME_MAX_PERCENT,
    )
    onApplyMasterVolume(clamped)
    viewModelScope.launch {
      repository.store.writeMasterVolumePercent(clamped)
    }
  }

  fun setGain(band: Int, db: Float) {
    viewModelScope.launch {
      val snap = repository.store.readSnapshot()
      val next = repository.updateWorkingState { it.withGain(band, db) }
      onApplySound(next, snap.activeProfileId)
    }
  }

  fun selectPreset(id: String) {
    viewModelScope.launch {
      val preset = BUILT_IN_PRESETS.firstOrNull { it.id == id }
        ?: repository.customPresetsFlow.first().firstOrNull { it.id == id }
        ?: return@launch
      val snap = repository.store.readSnapshot()
      val next = repository.updateWorkingState { it.withPreset(preset) }
      onApplySound(next, snap.activeProfileId)
    }
  }

  suspend fun saveAsPreset(name: String): PegelNameError? {
    val snap = repository.store.readSnapshot()
    val result = repository.createCustomPreset(name, snap.working.gainsDb)
    val preset = result.getOrNull()
    if (preset != null) {
      val next = repository.updateWorkingState { it.copy(presetId = preset.id) }
      onApplySound(next, snap.activeProfileId)
      return null
    }
    return (result.exceptionOrNull() as? PegelNameException)?.error
  }

  fun deletePreset(id: String) {
    viewModelScope.launch {
      repository.deleteCustomPreset(id)
      val snap = repository.store.readSnapshot()
      val next = repository.updateWorkingState {
        if (it.presetId == id) it.copy(presetId = null) else it
      }
      onApplySound(next, snap.activeProfileId)
    }
  }

  fun resetEqualizer() {
    viewModelScope.launch {
      val snap = repository.store.readSnapshot()
      val next = repository.updateWorkingState { it.withPreset(BUILT_IN_PRESETS.first()) }
      onApplySound(next, snap.activeProfileId)
    }
  }

  fun mutate(transform: (SoundState) -> SoundState) {
    viewModelScope.launch {
      val snap = repository.store.readSnapshot()
      val next = repository.updateWorkingState(transform)
      onApplySound(next, snap.activeProfileId)
    }
  }

  fun detachPlayers() = onDetachPlayers()

  fun retryPrivateSession() = onRetryPrivate()

  companion object {
    fun factory(application: Application): ViewModelProvider.Factory = viewModelFactory {
      initializer { PegelSoundViewModel(application) }
    }
  }
}
