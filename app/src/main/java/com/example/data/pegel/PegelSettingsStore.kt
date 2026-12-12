package com.example.data.pegel

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.example.data.preferences.sonvaDataStore
import com.example.playback.pegel.SoundState
import com.example.playback.pegel.SoundStateJson
import com.example.playback.pegel.Tuning
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException

/**
 * SONVA session attachment policy over Pegel's unmodified engine.
 * Default is always [PRIVATE_FIRST]. [GLOBAL_ONLY] requires explicit user selection with warning.
 */
enum class PegelSessionPolicy {
  PRIVATE_FIRST,
  AUTO,
  PLAYERS_ONLY,
  GLOBAL_ONLY,
}

enum class PegelThemeMode {
  SYSTEM,
  LIGHT,
  DARK;

  companion object {
    fun fromName(name: String?): PegelThemeMode =
      entries.firstOrNull { it.name == name } ?: SYSTEM
  }
}

/**
 * Pegel settings persisted in DataStore (`pegel_*`), paired with SONVA's independent
 * `sonva_master_volume_percent` (`0..180`, default `100`).
 */
data class PegelSettings(
  val enabled: Boolean = false,
  val sessionPolicy: PegelSessionPolicy = PegelSessionPolicy.PRIVATE_FIRST,
  val tuning: Tuning = Tuning(),
  val showReverb: Boolean = false,
  val showBalance: Boolean = false,
  val frameDurationMs: Int = 10,
  val masterVolumePercent: Int = MASTER_VOLUME_DEFAULT_PERCENT,
) {
  fun normalized(): PegelSettings = copy(
    tuning = tuning.normalized(),
    frameDurationMs = frameDurationMs.coerceIn(FRAME_MIN_MS, FRAME_MAX_MS),
    masterVolumePercent = masterVolumePercent.coerceIn(MASTER_VOLUME_MIN_PERCENT, MASTER_VOLUME_MAX_PERCENT),
  )

  companion object {
    const val FRAME_MIN_MS = 10
    const val FRAME_MAX_MS = 1000
    const val MASTER_VOLUME_MIN_PERCENT = 0
    const val MASTER_VOLUME_DEFAULT_PERCENT = 100
    const val MASTER_VOLUME_MAX_PERCENT = 180
  }
}

data class PegelStoredSnapshot(
  val settings: PegelSettings = PegelSettings(),
  val working: SoundState = SoundState(),
  val activeProfileId: Long? = null,
  val lastDeviceKey: String? = null,
)

object PegelPrefKeys {
  val PEGEL_ENABLED = booleanPreferencesKey("pegel_enabled")
  val PEGEL_SESSION_POLICY = stringPreferencesKey("pegel_session_policy")
  val PEGEL_BASS_CUTOFF_HZ = intPreferencesKey("pegel_bass_cutoff_hz")
  val PEGEL_BASS_MAX_DB = intPreferencesKey("pegel_bass_max_db")
  val PEGEL_LOUDNESS_MAX_DB = intPreferencesKey("pegel_loudness_max_db")
  val PEGEL_SHOW_REVERB = booleanPreferencesKey("pegel_show_reverb")
  val PEGEL_SHOW_BALANCE = booleanPreferencesKey("pegel_show_balance")
  val PEGEL_FRAME_DURATION_MS = intPreferencesKey("pegel_frame_duration_ms")
  val PEGEL_WORKING_STATE = stringPreferencesKey("pegel_working_state")
  val PEGEL_ACTIVE_PROFILE_ID = longPreferencesKey("pegel_active_profile_id")
  val PEGEL_LAST_DEVICE_KEY = stringPreferencesKey("pegel_last_device_key")
  val PEGEL_LEGACY_EQ_MIGRATED_V1 = booleanPreferencesKey("pegel_legacy_eq_migrated_v1")
  val PEGEL_THEME_MODE = stringPreferencesKey("pegel_theme_mode")
  val PEGEL_DYNAMIC_COLOR = booleanPreferencesKey("pegel_dynamic_color")

  val SONVA_MASTER_VOLUME_PERCENT = intPreferencesKey("sonva_master_volume_percent")
}

class PegelSettingsStore(
  private val dataStore: DataStore<Preferences>,
) {
  constructor(context: Context) : this(context.applicationContext.sonvaDataStore)

  private val safeData: Flow<Preferences> = dataStore.data.catch { err ->
    if (err is IOException) emit(emptyPreferences()) else throw err
  }

  val snapshotFlow: Flow<PegelStoredSnapshot> = safeData.map(::decodeSnapshot)

  val themeModeFlow: Flow<PegelThemeMode> = safeData.map { p ->
    PegelThemeMode.fromName(p[PegelPrefKeys.PEGEL_THEME_MODE])
  }

  val dynamicColorFlow: Flow<Boolean> = safeData.map { p ->
    p[PegelPrefKeys.PEGEL_DYNAMIC_COLOR] ?: false
  }

  suspend fun setThemeMode(mode: PegelThemeMode) {
    dataStore.edit { prefs -> prefs[PegelPrefKeys.PEGEL_THEME_MODE] = mode.name }
  }

  suspend fun setDynamicColor(enabled: Boolean) {
    dataStore.edit { prefs -> prefs[PegelPrefKeys.PEGEL_DYNAMIC_COLOR] = enabled }
  }

  val masterVolumePercentFlow: Flow<Int> = safeData.map { p ->
    (p[PegelPrefKeys.SONVA_MASTER_VOLUME_PERCENT] ?: PegelSettings.MASTER_VOLUME_DEFAULT_PERCENT)
      .coerceIn(PegelSettings.MASTER_VOLUME_MIN_PERCENT, PegelSettings.MASTER_VOLUME_MAX_PERCENT)
  }

  suspend fun readSnapshot(): PegelStoredSnapshot = decodeSnapshot(safeData.first())

  suspend fun rawPreferences(): Preferences = safeData.first()

  suspend fun isLegacyEqMigrated(): Boolean =
    safeData.first()[PegelPrefKeys.PEGEL_LEGACY_EQ_MIGRATED_V1] == true

  suspend fun writeSettings(settings: PegelSettings) {
    val clean = settings.normalized()
    dataStore.edit { prefs ->
      writeSettingsInto(prefs, clean)
    }
  }

  suspend fun writeMasterVolumePercent(percent: Int) {
    val clamped = percent.coerceIn(
      PegelSettings.MASTER_VOLUME_MIN_PERCENT,
      PegelSettings.MASTER_VOLUME_MAX_PERCENT,
    )
    dataStore.edit { prefs ->
      prefs[PegelPrefKeys.SONVA_MASTER_VOLUME_PERCENT] = clamped
    }
  }

  suspend fun writeWorking(state: SoundState, activeProfileId: Long?) {
    val cleanState = state.normalized()
    dataStore.edit { prefs ->
      prefs[PegelPrefKeys.PEGEL_WORKING_STATE] = SoundStateJson.encode(cleanState)
      if (activeProfileId == null) {
        prefs.remove(PegelPrefKeys.PEGEL_ACTIVE_PROFILE_ID)
      } else {
        prefs[PegelPrefKeys.PEGEL_ACTIVE_PROFILE_ID] = activeProfileId
      }
    }
  }

  suspend fun writeLastDeviceKey(deviceKey: String?) {
    dataStore.edit { prefs ->
      if (deviceKey.isNullOrBlank()) {
        prefs.remove(PegelPrefKeys.PEGEL_LAST_DEVICE_KEY)
      } else {
        prefs[PegelPrefKeys.PEGEL_LAST_DEVICE_KEY] = deviceKey
      }
    }
  }

  suspend fun markLegacyEqMigratedOnly() {
    dataStore.edit { prefs ->
      if (prefs[PegelPrefKeys.SONVA_MASTER_VOLUME_PERCENT] == null) {
        prefs[PegelPrefKeys.SONVA_MASTER_VOLUME_PERCENT] = PegelSettings.MASTER_VOLUME_DEFAULT_PERCENT
      }
      prefs[PegelPrefKeys.PEGEL_LEGACY_EQ_MIGRATED_V1] = true
    }
  }

  suspend fun commitLegacyMigration(
    enabled: Boolean,
    bassCutoffHz: Int,
    workingState: SoundState,
    activeProfileId: Long?,
    masterVolumePercent: Int = PegelSettings.MASTER_VOLUME_DEFAULT_PERCENT,
  ) {
    val cleanState = workingState.normalized()
    val cleanTuning = Tuning(bassCutoffHz = bassCutoffHz).normalized()
    val cleanVolume = masterVolumePercent.coerceIn(
      PegelSettings.MASTER_VOLUME_MIN_PERCENT,
      PegelSettings.MASTER_VOLUME_DEFAULT_PERCENT,
    )
    dataStore.edit { prefs ->
      if (prefs[PegelPrefKeys.PEGEL_LEGACY_EQ_MIGRATED_V1] == true) return@edit
      prefs[PegelPrefKeys.PEGEL_ENABLED] = enabled
      if (prefs[PegelPrefKeys.PEGEL_SESSION_POLICY] == null) {
        prefs[PegelPrefKeys.PEGEL_SESSION_POLICY] = PegelSessionPolicy.PRIVATE_FIRST.name
      }
      prefs[PegelPrefKeys.PEGEL_BASS_CUTOFF_HZ] = cleanTuning.bassCutoffHz
      if (prefs[PegelPrefKeys.PEGEL_BASS_MAX_DB] == null) {
        prefs[PegelPrefKeys.PEGEL_BASS_MAX_DB] = cleanTuning.bassMaxDb
      }
      if (prefs[PegelPrefKeys.PEGEL_LOUDNESS_MAX_DB] == null) {
        prefs[PegelPrefKeys.PEGEL_LOUDNESS_MAX_DB] = cleanTuning.loudnessMaxDb
      }
      prefs[PegelPrefKeys.PEGEL_WORKING_STATE] = SoundStateJson.encode(cleanState)
      if (activeProfileId != null) {
        prefs[PegelPrefKeys.PEGEL_ACTIVE_PROFILE_ID] = activeProfileId
      }
      prefs[PegelPrefKeys.SONVA_MASTER_VOLUME_PERCENT] = cleanVolume
      prefs[PegelPrefKeys.PEGEL_LEGACY_EQ_MIGRATED_V1] = true
    }
  }

  private fun writeSettingsInto(prefs: MutablePreferences, settings: PegelSettings) {
    prefs[PegelPrefKeys.PEGEL_ENABLED] = settings.enabled
    prefs[PegelPrefKeys.PEGEL_SESSION_POLICY] = settings.sessionPolicy.name
    prefs[PegelPrefKeys.PEGEL_BASS_CUTOFF_HZ] = settings.tuning.bassCutoffHz
    prefs[PegelPrefKeys.PEGEL_BASS_MAX_DB] = settings.tuning.bassMaxDb
    prefs[PegelPrefKeys.PEGEL_LOUDNESS_MAX_DB] = settings.tuning.loudnessMaxDb
    prefs[PegelPrefKeys.PEGEL_SHOW_REVERB] = settings.showReverb
    prefs[PegelPrefKeys.PEGEL_SHOW_BALANCE] = settings.showBalance
    prefs[PegelPrefKeys.PEGEL_FRAME_DURATION_MS] = settings.frameDurationMs
    prefs[PegelPrefKeys.SONVA_MASTER_VOLUME_PERCENT] = settings.masterVolumePercent
  }

  private fun decodeSnapshot(p: Preferences): PegelStoredSnapshot {
    val def = PegelSettings()
    val settings = PegelSettings(
      enabled = p[PegelPrefKeys.PEGEL_ENABLED] ?: def.enabled,
      sessionPolicy = PegelSessionPolicy.entries.firstOrNull {
        it.name == p[PegelPrefKeys.PEGEL_SESSION_POLICY]
      } ?: def.sessionPolicy,
      tuning = Tuning(
        bassCutoffHz = p[PegelPrefKeys.PEGEL_BASS_CUTOFF_HZ] ?: def.tuning.bassCutoffHz,
        bassMaxDb = p[PegelPrefKeys.PEGEL_BASS_MAX_DB] ?: def.tuning.bassMaxDb,
        loudnessMaxDb = p[PegelPrefKeys.PEGEL_LOUDNESS_MAX_DB] ?: def.tuning.loudnessMaxDb,
      ),
      showReverb = p[PegelPrefKeys.PEGEL_SHOW_REVERB] ?: def.showReverb,
      showBalance = p[PegelPrefKeys.PEGEL_SHOW_BALANCE] ?: def.showBalance,
      frameDurationMs = p[PegelPrefKeys.PEGEL_FRAME_DURATION_MS] ?: def.frameDurationMs,
      masterVolumePercent = p[PegelPrefKeys.SONVA_MASTER_VOLUME_PERCENT] ?: def.masterVolumePercent,
    ).normalized()

    val working = p[PegelPrefKeys.PEGEL_WORKING_STATE]
      ?.let(SoundStateJson::decode)
      ?: SoundState()

    return PegelStoredSnapshot(
      settings = settings,
      working = working,
      activeProfileId = p[PegelPrefKeys.PEGEL_ACTIVE_PROFILE_ID],
      lastDeviceKey = p[PegelPrefKeys.PEGEL_LAST_DEVICE_KEY],
    )
  }
}
