package com.example.playback

const val DEFAULT_AUX_REVERB_SEND_LEVEL = 0.40f

/**
 * Computed output control targets for SONVA's Master Volume (`0..180%`):
 * - `0..100%`: [playerVolume] = `P / 100f`, [pcmGain] = `1.0f` (bit-exact pass-through),
 *   [auxReverbSendLevel] = `baseSendLevel * P / 100f`.
 * - `101..180%`: [playerVolume] = `1.0f`, [pcmGain] = `P / 100f`,
 *   [auxReverbSendLevel] = `baseSendLevel`.
 */
data class SonvaMasterVolumeTargets(
  val percent: Int,
  val playerVolume: Float,
  val pcmGain: Float,
  val auxReverbSendLevel: Float,
)

/**
 * Single source of truth separating ExoPlayer output attenuation (`0..100%`),
 * PCM boost (`101..180%`), and proportional send scaling (`0..100%` -> `0..0.40f`).
 */
object SonvaMasterVolumeControl {
  const val MIN_PERCENT = 0
  const val DEFAULT_PERCENT = 100
  const val MAX_PERCENT = 180

  fun isValidPercent(percent: Int): Boolean = percent in MIN_PERCENT..MAX_PERCENT

  fun requireValidPercent(percent: Int): Int {
    require(isValidPercent(percent)) {
      "Master volume percent must be in $MIN_PERCENT..$MAX_PERCENT, got $percent"
    }
    return percent
  }

  fun playerVolumeForPercent(percent: Int): Float {
    val p = requireValidPercent(percent)
    return if (p <= DEFAULT_PERCENT) {
      (p / 100f).coerceIn(0f, 1f)
    } else {
      1.0f
    }
  }

  fun pcmGainForPercent(percent: Int): Double {
    val p = requireValidPercent(percent)
    return if (p <= DEFAULT_PERCENT) {
      1.0
    } else {
      p / 100.0
    }
  }

  fun auxReverbSendForPercent(
    percent: Int,
    baseSendLevel: Float = DEFAULT_AUX_REVERB_SEND_LEVEL,
  ): Float {
    val p = requireValidPercent(percent)
    val cleanBase = baseSendLevel.coerceIn(0f, 1f)
    return if (p <= DEFAULT_PERCENT) {
      (cleanBase * (p / 100f)).coerceIn(0f, 1f)
    } else {
      cleanBase
    }
  }

  fun computeTargets(
    percent: Int,
    baseSendLevel: Float = DEFAULT_AUX_REVERB_SEND_LEVEL,
  ): SonvaMasterVolumeTargets {
    val p = requireValidPercent(percent)
    return SonvaMasterVolumeTargets(
      percent = p,
      playerVolume = playerVolumeForPercent(p),
      pcmGain = pcmGainForPercent(p).toFloat(),
      auxReverbSendLevel = auxReverbSendForPercent(p, baseSendLevel),
    )
  }
}
