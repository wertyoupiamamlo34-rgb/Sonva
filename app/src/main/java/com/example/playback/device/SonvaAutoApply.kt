package com.example.playback.device

import com.example.data.pegel.PegelProfile
import com.example.data.pegel.PegelSavedDevice
import com.example.data.pegel.SonvaPegelRepository
import com.example.playback.pegel.SoundState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class DeviceSuggestionStatus {
  PENDING,
  ACCEPTED,
  DISMISSED,
  ASK_AGAIN;

  fun toWireValue(): String? = when (this) {
    PENDING -> null
    ACCEPTED -> "accepted"
    DISMISSED -> "dismissed"
    ASK_AGAIN -> "ask_again"
  }

  companion object {
    fun fromWireValue(raw: String?): DeviceSuggestionStatus = when (raw?.trim()?.lowercase()) {
      "accepted", "done" -> ACCEPTED
      "dismissed" -> DISMISSED
      "ask_again" -> ASK_AGAIN
      else -> PENDING
    }
  }
}

sealed interface DeviceSuggestionDecision {
  data object None : DeviceSuggestionDecision
  data class Offer(
    val device: OutputDevice,
    val status: DeviceSuggestionStatus,
    val suggestion: DeviceCurveSuggestion,
  ) : DeviceSuggestionDecision
  data class Suppressed(
    val device: OutputDevice,
    val status: DeviceSuggestionStatus,
    val boundProfileId: Long?,
  ) : DeviceSuggestionDecision
}

data class AutoApplyState(
  val activeDevice: OutputDevice? = null,
  val activeProfile: PegelProfile? = null,
  val suggestionDecision: DeviceSuggestionDecision = DeviceSuggestionDecision.None,
  val lastAppliedProfileId: Long? = null,
  val autoApplyCount: Int = 0,
)

/**
 * Coordinates automatic profile binding & switching on output device changes, smart curve
 * suggestion lifecycle (accept / dismiss / ask again), and dirty-profile preservation before
 * switching. Prevents redundant re-application when neither device profile nor sound state changed.
 */
class SonvaAutoApply(
  private val repository: SonvaPegelRepository,
  private val catalogProvider: () -> SonvaHeadphoneCatalog = { SonvaHeadphoneCatalog.EMPTY },
  private val onApplySoundState: (state: SoundState, activeProfileId: Long?) -> Unit,
) {

  private val mutex = Mutex()

  private val _state = MutableStateFlow(AutoApplyState())
  val state: StateFlow<AutoApplyState> = _state.asStateFlow()

  private var lastAppliedDeviceKey: String? = null
  private var lastAppliedProfileId: Long? = null
  private var lastAppliedState: SoundState? = null

  /**
   * Handles a newly detected active [OutputDevice] (or `null` when none).
   *
   * 1. Records device presence in Room (`seeDevice`) and updates its [DeviceKind].
   * 2. Looks up the profile bound to `device.key`.
   * 3. If a different bound profile should be loaded:
   *    - First saves any unsaved edits on the *currently active* profile (`snapshot.activeProfileId`)
   *      so user tweaks are never lost during a device switch.
   *    - Loads the new profile into `PegelSettingsStore` and invokes [onApplySoundState].
   * 4. Prevents redundant re-application when the effective profile ID & [SoundState] match what is
   *    already active.
   * 5. Evaluates smart suggestion eligibility for unbound devices.
   */
  suspend fun onActiveDeviceChanged(device: OutputDevice?): AutoApplyState = mutex.withLock {
    if (device == null) {
      val next = _state.value.copy(
        activeDevice = null,
        suggestionDecision = DeviceSuggestionDecision.None,
      )
      _state.value = next
      return@withLock next
    }

    val existingSaved = repository.getDevice(device.key)
    repository.seeDevice(device.key, device.label)
    if (existingSaved?.type == null) {
      repository.setDeviceTypeAndSuggestion(
        deviceKey = device.key,
        type = device.kind.name,
        suggestion = existingSaved?.suggestion,
      )
    }

    val snap = repository.store.readSnapshot()
    val boundProfile = repository.profileForDevice(device.key)
    val sameDeviceRestart = lastAppliedDeviceKey == null && snap.lastDeviceKey == device.key

    var appliedProfile: PegelProfile? = boundProfile
    var applyCount = _state.value.autoApplyCount

    if (sameDeviceRestart) {
      // Same output device as last session on cold boot: preserve user's unsaved working tweaks
      appliedProfile = snap.activeProfileId?.let { repository.getProfileById(it) } ?: boundProfile
      lastAppliedDeviceKey = device.key
      lastAppliedProfileId = appliedProfile?.id
      lastAppliedState = snap.working.normalized()
    } else if (boundProfile != null) {
      val targetState = boundProfile.state.normalized()
      val isAlreadyActiveAndIdentical =
        snap.activeProfileId == boundProfile.id &&
          snap.working.normalized() == targetState &&
          lastAppliedProfileId == boundProfile.id &&
          lastAppliedState == targetState

      if (!isAlreadyActiveAndIdentical) {
        // Save unsaved edits on outgoing active profile before switching
        saveOutgoingProfileIfDirtyLocked(
          outgoingProfileId = snap.activeProfileId,
          workingState = snap.working,
          incomingProfileId = boundProfile.id,
        )

        val loaded = repository.loadProfile(boundProfile.id)
        if (loaded != null) {
          appliedProfile = loaded
          lastAppliedDeviceKey = device.key
          lastAppliedProfileId = loaded.id
          lastAppliedState = loaded.state.normalized()
          applyCount++
          onApplySoundState(loaded.state, loaded.id)
        }
      } else {
        lastAppliedDeviceKey = device.key
      }
    } else {
      // Unbound device: update active device key without overwriting user's working curve
      appliedProfile = snap.activeProfileId?.let { repository.getProfileById(it) }
      lastAppliedDeviceKey = device.key
    }

    repository.store.writeLastDeviceKey(device.key)

    val savedAfter = repository.getDevice(device.key)
    val decision = evaluateSuggestionLocked(device, savedAfter, boundProfile)

    val next = AutoApplyState(
      activeDevice = device,
      activeProfile = appliedProfile,
      suggestionDecision = decision,
      lastAppliedProfileId = lastAppliedProfileId,
      autoApplyCount = applyCount,
    )
    _state.value = next
    next
  }

  /**
   * Accepts a smart suggestion (from AutoEq catalog or [SonvaStartCurves]), saves/reuses a
   * profile, binds it to [device], marks suggestion as `accepted`, and applies it immediately.
   */
  suspend fun acceptSuggestion(
    device: OutputDevice,
    profileName: String,
    soundState: SoundState,
  ): Result<PegelProfile> = mutex.withLock {
    val snap = repository.store.readSnapshot()
    saveOutgoingProfileIfDirtyLocked(
      outgoingProfileId = snap.activeProfileId,
      workingState = snap.working,
      incomingProfileId = null,
    )

    val cleanState = soundState.normalized()
    val profileResult = repository.createProfile(profileName, cleanState)
    val profile = profileResult.getOrElse { err ->
      return@withLock Result.failure(err)
    }

    repository.seeDevice(device.key, device.label)
    repository.bindProfileToDevice(device.key, device.label, profile.id)
    repository.setDeviceTypeAndSuggestion(
      deviceKey = device.key,
      type = device.kind.name,
      suggestion = DeviceSuggestionStatus.ACCEPTED.toWireValue(),
    )
    repository.store.writeLastDeviceKey(device.key)

    lastAppliedDeviceKey = device.key
    lastAppliedProfileId = profile.id
    lastAppliedState = profile.state.normalized()
    onApplySoundState(profile.state, profile.id)

    val saved = repository.getDevice(device.key)
    val decision = evaluateSuggestionLocked(device, saved, profile)
    _state.value = _state.value.copy(
      activeDevice = device,
      activeProfile = profile,
      suggestionDecision = decision,
      lastAppliedProfileId = profile.id,
      autoApplyCount = _state.value.autoApplyCount + 1,
    )
    Result.success(profile)
  }

  /**
   * Marks the smart suggestion for [device] as dismissed so SONVA stops prompting on reconnect.
   */
  suspend fun dismissSuggestion(device: OutputDevice) = mutex.withLock {
    repository.seeDevice(device.key, device.label)
    repository.setDeviceTypeAndSuggestion(
      deviceKey = device.key,
      type = device.kind.name,
      suggestion = DeviceSuggestionStatus.DISMISSED.toWireValue(),
    )
    val saved = repository.getDevice(device.key)
    val bound = repository.profileForDevice(device.key)
    if (_state.value.activeDevice?.key == device.key) {
      _state.value = _state.value.copy(
        suggestionDecision = evaluateSuggestionLocked(device, saved, bound),
      )
    }
  }

  /**
   * Requests the smart suggestion again (`ask_again`), clearing any prior dismissal.
   */
  suspend fun requestSuggestionAgain(device: OutputDevice): DeviceSuggestionDecision = mutex.withLock {
    repository.seeDevice(device.key, device.label)
    repository.setDeviceTypeAndSuggestion(
      deviceKey = device.key,
      type = device.kind.name,
      suggestion = DeviceSuggestionStatus.ASK_AGAIN.toWireValue(),
    )
    val saved = repository.getDevice(device.key)
    val bound = repository.profileForDevice(device.key)
    val decision = evaluateSuggestionLocked(device, saved, bound)
    if (_state.value.activeDevice?.key == device.key) {
      _state.value = _state.value.copy(suggestionDecision = decision)
    }
    decision
  }

  /**
   * Binds an existing [PegelProfile] to [device] and applies it if not already active & identical.
   */
  suspend fun bindProfileToDeviceAndApply(device: OutputDevice, profileId: Long): Boolean = mutex.withLock {
    val profile = repository.getProfileById(profileId) ?: return@withLock false
    val snap = repository.store.readSnapshot()
    val targetState = profile.state.normalized()

    repository.seeDevice(device.key, device.label)
    repository.bindProfileToDevice(device.key, device.label, profile.id)
    repository.setDeviceTypeAndSuggestion(
      deviceKey = device.key,
      type = device.kind.name,
      suggestion = DeviceSuggestionStatus.ACCEPTED.toWireValue(),
    )
    repository.store.writeLastDeviceKey(device.key)

    val alreadySame = snap.activeProfileId == profile.id &&
      snap.working.normalized() == targetState &&
      lastAppliedProfileId == profile.id &&
      lastAppliedState == targetState

    var applyCount = _state.value.autoApplyCount
    if (!alreadySame) {
      saveOutgoingProfileIfDirtyLocked(
        outgoingProfileId = snap.activeProfileId,
        workingState = snap.working,
        incomingProfileId = profile.id,
      )
      repository.loadProfile(profile.id)
      lastAppliedDeviceKey = device.key
      lastAppliedProfileId = profile.id
      lastAppliedState = targetState
      applyCount++
      onApplySoundState(profile.state, profile.id)
    }

    val saved = repository.getDevice(device.key)
    _state.value = _state.value.copy(
      activeDevice = device,
      activeProfile = profile,
      suggestionDecision = evaluateSuggestionLocked(device, saved, profile),
      lastAppliedProfileId = lastAppliedProfileId,
      autoApplyCount = applyCount,
    )
    true
  }

  private suspend fun saveOutgoingProfileIfDirtyLocked(
    outgoingProfileId: Long?,
    workingState: SoundState,
    incomingProfileId: Long?,
  ) {
    if (outgoingProfileId == null || outgoingProfileId == incomingProfileId) return
    val outgoing = repository.getProfileById(outgoingProfileId) ?: return
    val cleanWorking = workingState.normalized()
    if (outgoing.state.normalized() != cleanWorking) {
      repository.saveProfile(outgoingProfileId, cleanWorking)
    }
  }

  private fun evaluateSuggestionLocked(
    device: OutputDevice,
    saved: PegelSavedDevice?,
    boundProfile: PegelProfile?,
  ): DeviceSuggestionDecision {
    val status = DeviceSuggestionStatus.fromWireValue(saved?.suggestion)
    if (status == DeviceSuggestionStatus.ASK_AGAIN) {
      return DeviceSuggestionDecision.Offer(
        device = device,
        status = status,
        suggestion = SonvaStartCurves.suggestForDevice(device, catalogProvider()),
      )
    }
    if (boundProfile != null || status == DeviceSuggestionStatus.ACCEPTED || status == DeviceSuggestionStatus.DISMISSED) {
      return DeviceSuggestionDecision.Suppressed(
        device = device,
        status = status,
        boundProfileId = boundProfile?.id,
      )
    }
    return DeviceSuggestionDecision.Offer(
      device = device,
      status = status,
      suggestion = SonvaStartCurves.suggestForDevice(device, catalogProvider()),
    )
  }
}
