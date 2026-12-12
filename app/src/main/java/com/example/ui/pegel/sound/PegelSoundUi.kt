package com.example.ui.pegel.sound

import com.example.data.pegel.PegelProfile
import com.example.data.pegel.PegelSessionPolicy
import com.example.data.pegel.PegelSettings
import com.example.playback.PegelRuntimeStatus
import com.example.playback.PegelSessionStrategy
import com.example.playback.pegel.BUILT_IN_PRESETS
import com.example.playback.pegel.ChainStatus
import com.example.playback.pegel.Preset
import com.example.playback.pegel.ReverbRoom
import com.example.playback.pegel.SoundState
import com.example.playback.pegel.Target
import com.example.playback.pegel.planFor
import kotlin.math.abs

enum class PegelNotice {
  ENGINE_FAILED,
  EQ_UNAVAILABLE,
  NOTIFICATIONS_OFF,
}

enum class PegelActiveEffect {
  EQUALIZER,
  BASS,
  LOUDNESS,
  VIRTUALIZER,
  REVERB,
  BALANCE,
}

sealed interface PegelProfileLabel {
  data object Unsaved : PegelProfileLabel
  data class Named(val name: String, val modified: Boolean) : PegelProfileLabel
}

data class PegelSoundUi(
  val enabled: Boolean = false,
  val state: SoundState = SoundState(),
  val presets: List<Preset> = BUILT_IN_PRESETS,
  val profileLabel: PegelProfileLabel = PegelProfileLabel.Unsaved,
  val target: Target = Target.None,
  val sessionStrategy: PegelSessionStrategy = PegelSessionStrategy.IDLE,
  val sessionPolicy: PegelSessionPolicy = PegelSessionPolicy.PRIVATE_FIRST,
  val effects: List<PegelActiveEffect> = emptyList(),
  val headroomDb: Float = 0f,
  val notice: PegelNotice? = null,
  val virtualizerAvailable: Boolean = true,
  val reverbAvailable: Boolean = true,
  val showReverb: Boolean = false,
  val showBalance: Boolean = false,
  val masterVolumePercent: Int = PegelSettings.MASTER_VOLUME_DEFAULT_PERCENT,
) {
  val isOverMaxSafeVolume: Boolean
    get() = masterVolumePercent > PegelSettings.MASTER_VOLUME_DEFAULT_PERCENT
}

fun activePegelEffects(
  state: SoundState,
  status: ChainStatus?,
): List<PegelActiveEffect> = buildList {
  if (state.eqOn && state.gainsDb.any { abs(it) >= 0.05f }) add(PegelActiveEffect.EQUALIZER)
  if (state.bassOn && state.bassStrength > 0f && status?.dynamics != false) add(PegelActiveEffect.BASS)
  if (state.loudnessOn && state.loudnessStrength > 0f) add(PegelActiveEffect.LOUDNESS)
  if (state.virtualizerOn && state.virtualizerStrength > 0f && status?.virtualizer != false) add(PegelActiveEffect.VIRTUALIZER)
  if (state.reverb != ReverbRoom.NONE && status?.reverb != false) add(PegelActiveEffect.REVERB)
  if (abs(state.balance) >= 0.01f) add(PegelActiveEffect.BALANCE)
}

fun buildPegelSoundUi(
  settings: PegelSettings,
  state: SoundState,
  customPresets: List<Preset>,
  activeProfile: PegelProfile?,
  modified: Boolean,
  runtimeStatus: PegelRuntimeStatus,
  notificationsAllowed: Boolean,
): PegelSoundUi {
  val chainStatus = runtimeStatus.chainStatus.takeIf { settings.enabled }
  val engineFailed = runtimeStatus.strategy == PegelSessionStrategy.FAILED
  val notice = when {
    !settings.enabled -> null
    engineFailed -> PegelNotice.ENGINE_FAILED
    chainStatus != null && !chainStatus.dynamics -> PegelNotice.EQ_UNAVAILABLE
    !notificationsAllowed -> PegelNotice.NOTIFICATIONS_OFF
    else -> null
  }
  return PegelSoundUi(
    enabled = settings.enabled,
    state = state,
    presets = BUILT_IN_PRESETS + customPresets,
    profileLabel = activeProfile?.let { PegelProfileLabel.Named(it.name, modified) } ?: PegelProfileLabel.Unsaved,
    target = runtimeStatus.target,
    sessionStrategy = runtimeStatus.strategy,
    sessionPolicy = settings.sessionPolicy,
    effects = if (settings.enabled) activePegelEffects(state, chainStatus) else emptyList(),
    headroomDb = if (settings.enabled && chainStatus?.dynamics != false) {
      planFor(state, settings.tuning).headroomDb
    } else {
      0f
    },
    notice = notice,
    virtualizerAvailable = chainStatus?.virtualizer ?: true,
    reverbAvailable = chainStatus?.reverb ?: true,
    showReverb = settings.showReverb,
    showBalance = settings.showBalance,
    masterVolumePercent = settings.masterVolumePercent,
  )
}
