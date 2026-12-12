package com.example.data.pegel

import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.room.withTransaction
import com.example.data.model.BassBoostMode
import com.example.data.preferences.UserPrefKeys
import com.example.playback.pegel.BAND_COUNT
import com.example.playback.pegel.GAIN_LIMIT_DB
import com.example.playback.pegel.Preset
import com.example.playback.pegel.ReverbRoom
import com.example.playback.pegel.SoundState
import com.example.playback.pegel.SoundStateJson
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONException
import kotlin.math.abs

enum class PegelNameError {
  Empty,
  Duplicate,
}

class PegelNameException(val error: PegelNameError) : Exception(error.name)

data class PegelProfile(
  val id: Long,
  val name: String,
  val state: SoundState,
  val updatedAt: Long,
)

data class PegelSavedDevice(
  val key: String,
  val label: String,
  val profileId: Long?,
  val lastSeen: Long,
  val type: String? = null,
  val suggestion: String? = null,
)

sealed interface LegacyMigrationResult {
  data object AlreadyMigrated : LegacyMigrationResult
  data object NoLegacyKeys : LegacyMigrationResult
  data class Migrated(
    val legacyProfileId: Long?,
    val legacyPresetId: Long?,
    val savedLegacyName: Boolean,
  ) : LegacyMigrationResult
}

/**
 * Coordinates relational storage in [SonvaPegelDatabase] (Room) and lightweight preferences /
 * working state in [PegelSettingsStore] (DataStore), plus fail-safe one-time legacy EQ migration.
 */
class SonvaPegelRepository(
  private val db: SonvaPegelDatabase,
  val store: PegelSettingsStore,
  private val clock: () -> Long = { System.currentTimeMillis() },
) {
  private val lock = Mutex()

  val profilesFlow: Flow<List<PegelProfile>> = db.profiles().observeAll().map { rows ->
    rows.map { it.toDomain() }
  }

  val customPresetsFlow: Flow<List<Preset>> = db.presets().observeAll().map { rows ->
    rows.map { it.toDomain() }
  }

  val devicesFlow: Flow<List<PegelSavedDevice>> = db.devices().observeAll().map { rows ->
    rows.map { it.toDomain() }
  }

  val snapshotFlow: Flow<PegelStoredSnapshot> = store.snapshotFlow

  val activeProfileFlow: Flow<PegelProfile?> = combine(profilesFlow, snapshotFlow) { profiles, snap ->
    snap.activeProfileId?.let { id -> profiles.firstOrNull { it.id == id } }
  }

  val modifiedFlow: Flow<Boolean> = combine(activeProfileFlow, snapshotFlow) { active, snap ->
    active != null && active.state.normalized() != snap.working.normalized()
  }

  suspend fun createProfile(rawName: String, state: SoundState): Result<PegelProfile> = lock.withLock {
    val name = cleanName(rawName) ?: return fail(PegelNameError.Empty)
    val cleanState = state.normalized()
    return try {
      val created = db.withTransaction {
        if (db.profiles().byName(name) != null) throw PegelNameException(PegelNameError.Duplicate)
        val ts = clock()
        val id = db.profiles().insert(
          ProfileEntity(
            name = name,
            stateJson = SoundStateJson.encode(cleanState),
            updatedAt = ts,
          )
        )
        PegelProfile(id = id, name = name, state = cleanState, updatedAt = ts)
      }
      store.writeWorking(cleanState, created.id)
      Result.success(created)
    } catch (e: PegelNameException) {
      Result.failure(e)
    } catch (_: android.database.sqlite.SQLiteConstraintException) {
      fail(PegelNameError.Duplicate)
    }
  }

  suspend fun saveProfile(profileId: Long, state: SoundState): Boolean = lock.withLock {
    val cleanState = state.normalized()
    val updated = db.withTransaction {
      val existing = db.profiles().byId(profileId) ?: return@withTransaction false
      db.profiles().setState(existing.id, SoundStateJson.encode(cleanState), clock())
      true
    }
    if (updated) {
      store.writeWorking(cleanState, profileId)
    }
    updated
  }

  suspend fun renameProfile(profileId: Long, rawNewName: String): Result<Unit> = lock.withLock {
    val newName = cleanName(rawNewName) ?: return fail(PegelNameError.Empty)
    return try {
      db.withTransaction {
        val current = db.profiles().byId(profileId) ?: return@withTransaction
        val conflict = db.profiles().byName(newName)
        if (conflict != null && conflict.id != profileId) {
          throw PegelNameException(PegelNameError.Duplicate)
        }
        db.profiles().setName(current.id, newName, clock())
      }
      Result.success(Unit)
    } catch (e: PegelNameException) {
      Result.failure(e)
    } catch (_: android.database.sqlite.SQLiteConstraintException) {
      fail(PegelNameError.Duplicate)
    }
  }

  suspend fun loadProfile(profileId: Long): PegelProfile? = lock.withLock {
    val entity = db.profiles().byId(profileId) ?: return@withLock null
    val profile = entity.toDomain()
    store.writeWorking(profile.state, profile.id)
    profile
  }

  suspend fun deleteProfile(profileId: Long) = lock.withLock {
    val snap = store.readSnapshot()
    db.withTransaction {
      // Devices referencing profileId have profileId automatically set to NULL via ForeignKey.SET_NULL
      db.profiles().delete(profileId)
    }
    if (snap.activeProfileId == profileId) {
      store.writeWorking(snap.working, null)
    }
  }

  suspend fun getProfileById(profileId: Long): PegelProfile? =
    db.profiles().byId(profileId)?.toDomain()

  suspend fun saveAsProfile(rawName: String): Result<PegelProfile> {
    val working = store.readSnapshot().working
    return createProfile(rawName, working)
  }

  suspend fun saveActiveProfile(): PegelProfile? = lock.withLock {
    val snap = store.readSnapshot()
    val id = snap.activeProfileId ?: return@withLock null
    val cleanState = snap.working.normalized()
    val updated = db.withTransaction {
      val existing = db.profiles().byId(id) ?: return@withTransaction null
      val ts = clock()
      db.profiles().setState(existing.id, SoundStateJson.encode(cleanState), ts)
      PegelProfile(id = existing.id, name = existing.name, state = cleanState, updatedAt = ts)
    } ?: return@withLock null
    store.writeWorking(cleanState, id)
    updated
  }

  suspend fun discardChanges(): PegelProfile? = lock.withLock {
    val id = store.readSnapshot().activeProfileId ?: return@withLock null
    val entity = db.profiles().byId(id) ?: return@withLock null
    val profile = entity.toDomain()
    store.writeWorking(profile.state, profile.id)
    profile
  }

  suspend fun updateWorkingState(transform: (SoundState) -> SoundState): SoundState = lock.withLock {
    val snap = store.readSnapshot()
    val next = transform(snap.working).normalized()
    store.writeWorking(next, snap.activeProfileId)
    next
  }

  suspend fun updateSettings(transform: (PegelSettings) -> PegelSettings): PegelSettings = lock.withLock {
    val snap = store.readSnapshot()
    val next = transform(snap.settings).normalized()
    store.writeSettings(next)
    next
  }

  suspend fun createCustomPreset(rawName: String, gainsDb: List<Float>): Result<Preset> = lock.withLock {
    val name = cleanName(rawName) ?: return fail(PegelNameError.Empty)
    val cleanGains = SoundState(gainsDb = gainsDb).normalized().gainsDb
    val gainsJson = encodeGainsJson(cleanGains)
    return try {
      val preset = db.withTransaction {
        if (db.presets().byName(name) != null) throw PegelNameException(PegelNameError.Duplicate)
        val id = db.presets().insert(PresetEntity(name = name, gainsJson = gainsJson))
        Preset("$CUSTOM_PRESET_PREFIX$id", name, cleanGains, builtIn = false)
      }
      Result.success(preset)
    } catch (e: PegelNameException) {
      Result.failure(e)
    } catch (_: android.database.sqlite.SQLiteConstraintException) {
      fail(PegelNameError.Duplicate)
    }
  }

  suspend fun deleteCustomPreset(presetId: String) = lock.withLock {
    val rowId = presetId.removePrefix(CUSTOM_PRESET_PREFIX).toLongOrNull() ?: return@withLock
    db.withTransaction {
      db.presets().delete(rowId)
    }
  }

  suspend fun seeDevice(key: String, label: String): PegelSavedDevice = lock.withLock {
    val cleanKey = key.trim()
    require(cleanKey.isNotEmpty()) { "device key cannot be blank" }
    db.withTransaction {
      val existing = db.devices().byKey(cleanKey)
      val entity = DeviceEntity(
        key = cleanKey,
        label = label.trim().ifEmpty { existing?.label ?: cleanKey },
        profileId = existing?.profileId,
        lastSeen = clock(),
        type = existing?.type,
        suggestion = existing?.suggestion,
      )
      db.devices().upsert(entity)
      entity.toDomain()
    }
  }

  suspend fun bindProfileToDevice(deviceKey: String, label: String, profileId: Long?) = lock.withLock {
    val cleanKey = deviceKey.trim()
    if (cleanKey.isEmpty()) return@withLock
    db.withTransaction {
      val existing = db.devices().byKey(cleanKey)
      val validProfileId = profileId?.let { id -> db.profiles().byId(id)?.id }
      db.devices().upsert(
        DeviceEntity(
          key = cleanKey,
          label = label.trim().ifEmpty { existing?.label ?: cleanKey },
          profileId = validProfileId,
          lastSeen = existing?.lastSeen ?: clock(),
          type = existing?.type,
          suggestion = existing?.suggestion,
        )
      )
    }
  }

  suspend fun setDeviceTypeAndSuggestion(
    deviceKey: String,
    type: String?,
    suggestion: String?,
  ) = lock.withLock {
    val existing = db.devices().byKey(deviceKey) ?: return@withLock
    db.withTransaction {
      db.devices().upsert(existing.copy(type = type, suggestion = suggestion))
    }
  }

  suspend fun forgetDevice(deviceKey: String) = lock.withLock {
    db.withTransaction {
      db.devices().delete(deviceKey)
    }
    if (store.readSnapshot().lastDeviceKey == deviceKey) {
      store.writeLastDeviceKey(null)
    }
  }

  suspend fun getDevice(deviceKey: String): PegelSavedDevice? =
    db.devices().byKey(deviceKey)?.toDomain()

  suspend fun profileForDevice(deviceKey: String): PegelProfile? {
    val device = db.devices().byKey(deviceKey) ?: return null
    val profileId = device.profileId ?: return null
    return db.profiles().byId(profileId)?.toDomain()
  }

  suspend fun setDeviceType(deviceKey: String, label: String, type: String?) = lock.withLock {
    val cleanKey = deviceKey.trim()
    if (cleanKey.isEmpty()) return@withLock
    db.withTransaction {
      val existing = db.devices().byKey(cleanKey)
      db.devices().upsert(
        DeviceEntity(
          key = cleanKey,
          label = existing?.label?.takeIf { it.isNotBlank() } ?: label.trim().ifEmpty { cleanKey },
          profileId = existing?.profileId,
          lastSeen = existing?.lastSeen ?: clock(),
          type = type,
          suggestion = existing?.suggestion,
        )
      )
    }
  }

  suspend fun dismissSuggestion(deviceKey: String, label: String) = lock.withLock {
    val cleanKey = deviceKey.trim()
    if (cleanKey.isEmpty()) return@withLock
    db.withTransaction {
      val existing = db.devices().byKey(cleanKey)
      db.devices().upsert(
        DeviceEntity(
          key = cleanKey,
          label = existing?.label?.takeIf { it.isNotBlank() } ?: label.trim().ifEmpty { cleanKey },
          profileId = existing?.profileId,
          lastSeen = existing?.lastSeen ?: clock(),
          type = existing?.type,
          suggestion = "dismissed",
        )
      )
    }
  }

  /**
   * Creates or overwrites a profile named after [profileName] with [gainsDb] and binds it to
   * [deviceKey], saving any dirty edits on the previously active profile first, and marking
   * suggestion = "accepted". Returns the resulting [PegelProfile].
   */
  suspend fun applySuggestion(
    deviceKey: String,
    label: String,
    profileName: String,
    gainsDb: List<Float>,
    load: Boolean,
    deviceType: String? = null,
  ): PegelProfile = lock.withLock {
    val snap = store.readSnapshot()
    val cleanGains = SoundState(gainsDb = gainsDb).normalized().gainsDb
    val base = if (load) snap.working else SoundState()
    val nextState = base.copy(eqOn = true, gainsDb = cleanGains, presetId = null).normalized()
    val cleanName = cleanName(profileName) ?: "Sound"
    val ts = clock()

    val saved = db.withTransaction {
      // Flush dirty active profile if switching to a different one
      val prevId = snap.activeProfileId
      val existingByName = db.profiles().byName(cleanName)
      if (load && prevId != null && prevId != existingByName?.id) {
        val prevEntity = db.profiles().byId(prevId)
        if (prevEntity != null) {
          val prevState = SoundStateJson.decode(prevEntity.stateJson)?.normalized()
          if (prevState != snap.working.normalized()) {
            db.profiles().setState(prevId, SoundStateJson.encode(snap.working.normalized()), ts)
          }
        }
      }

      val targetProfile = if (existingByName != null) {
        db.profiles().setState(existingByName.id, SoundStateJson.encode(nextState), ts)
        PegelProfile(id = existingByName.id, name = existingByName.name, state = nextState, updatedAt = ts)
      } else {
        val id = db.profiles().insert(
          ProfileEntity(name = cleanName, stateJson = SoundStateJson.encode(nextState), updatedAt = ts)
        )
        PegelProfile(id = id, name = cleanName, state = nextState, updatedAt = ts)
      }

      val existingDev = db.devices().byKey(deviceKey)
      db.devices().upsert(
        DeviceEntity(
          key = deviceKey,
          label = label.trim().ifEmpty { existingDev?.label ?: deviceKey },
          profileId = targetProfile.id,
          lastSeen = ts,
          type = deviceType ?: existingDev?.type,
          suggestion = "accepted",
        )
      )
      targetProfile
    }

    if (load) {
      store.writeWorking(saved.state, saved.id)
      store.writeLastDeviceKey(deviceKey)
    }
    saved
  }

  suspend fun backupText(): String {
    val profiles = db.profiles().all().map { it.toDomain() }
    val presets = db.presets().all().map { it.toDomain() }
    val devices = db.devices().all().map { it.toDomain() }
    val settings = store.readSnapshot().settings
    return BackupCodec.encode(profiles, presets, settings, devices)
  }

  suspend fun importAll(data: BackupData) = lock.withLock {
    val currentSettings = store.readSnapshot().settings
    db.withTransaction {
      db.devices().clear()
      db.profiles().clear()
      db.presets().clear()

      val idsByName = mutableMapOf<String, Long>()
      data.profiles.forEach { p ->
        val cleanName = cleanName(p.name) ?: return@forEach
        if (!idsByName.containsKey(cleanName.lowercase())) {
          val id = db.profiles().insert(
            ProfileEntity(
              name = cleanName,
              stateJson = SoundStateJson.encode(p.state.normalized()),
              updatedAt = p.updatedAt,
            )
          )
          idsByName[cleanName.lowercase()] = id
        }
      }

      val seenPresets = mutableSetOf<String>()
      data.presets.forEach { preset ->
        val cleanName = cleanName(preset.name) ?: return@forEach
        if (seenPresets.add(cleanName.lowercase())) {
          val cleanGains = SoundState(gainsDb = preset.gainsDb).normalized().gainsDb
          db.presets().insert(PresetEntity(name = cleanName, gainsJson = encodeGainsJson(cleanGains)))
        }
      }

      data.devices.forEach { d ->
        val profileId = d.profileName?.lowercase()?.let(idsByName::get)
        db.devices().upsert(
          DeviceEntity(
            key = d.key,
            label = d.label,
            profileId = profileId,
            lastSeen = d.lastSeen,
            type = d.type,
            suggestion = d.suggestion,
          )
        )
      }
    }
    store.writeSettings(data.settings.copy(enabled = currentSettings.enabled))
    store.writeWorking(SoundState(), null)
    store.writeLastDeviceKey(null)
  }

  suspend fun profileText(profileId: Long): String? =
    db.profiles().byId(profileId)?.toDomain()?.let(BackupCodec::encodeProfile)

  suspend fun importProfile(text: String): Result<PegelProfile> {
    val imported = BackupCodec.decodeProfile(text).getOrElse { return Result.failure(it) }
    return lock.withLock {
      val ts = clock()
      val created = db.withTransaction {
        var candidate = imported.name
        var suffix = 2
        while (db.profiles().byName(candidate) != null) {
          val tag = " ($suffix)"
          candidate = imported.name.take(NAME_MAX - tag.length).trim() + tag
          suffix++
        }
        val cleanState = imported.state.normalized()
        val id = db.profiles().insert(
          ProfileEntity(
            name = candidate,
            stateJson = SoundStateJson.encode(cleanState),
            updatedAt = ts,
          )
        )
        PegelProfile(id = id, name = candidate, state = cleanState, updatedAt = ts)
      }
      store.writeWorking(created.state, created.id)
      Result.success(created)
    }
  }

  /**
   * Fail-safe, one-time migration from legacy SONVA `eq_*` DataStore keys into Pegel Room + DataStore.
   *
   * Order of durability:
   * 1. Reads legacy `eq_*` keys without mutating or deleting them.
   * 2. Persists any non-flat `"SONVA Legacy"` profile / custom preset in Room FIRST (idempotent).
   * 3. Atomically writes `pegel_*`, `sonva_master_volume_percent = 100`, and `pegel_legacy_eq_migrated_v1 = true`
   *    into DataStore LAST. If step 2 throws, step 3 is never reached, so the migration safely retries later.
   */
  suspend fun migrateLegacyEqIfNeeded(
    beforeCommitHookForTesting: (suspend () -> Unit)? = null,
  ): LegacyMigrationResult = lock.withLock {
    if (store.isLegacyEqMigrated()) return@withLock LegacyMigrationResult.AlreadyMigrated

    val prefs = store.rawPreferences()
    if (!hasAnyLegacyEqKeys(prefs)) {
      store.markLegacyEqMigratedOnly()
      return@withLock LegacyMigrationResult.NoLegacyKeys
    }

    val legacyEnabled = prefs[UserPrefKeys.EQ_ENABLED] ?: true
    val legacyBassDb = (prefs[UserPrefKeys.EQ_BASS_DB] ?: 0.0).toFloat().coerceIn(0f, 10f)
    val legacyBassMode = BassBoostMode.fromWireName(prefs[UserPrefKeys.EQ_BASS_MODE])
    val legacyTrebleDb = (prefs[UserPrefKeys.EQ_TREBLE_DB] ?: 0.0).toFloat().coerceIn(-10f, 10f)
    val legacyVirtOn = prefs[UserPrefKeys.EQ_VIRTUALIZER_ENABLED] ?: false
    val legacyVirtBass = (prefs[UserPrefKeys.EQ_VIRTUAL_BASS] ?: 0.0).toFloat().coerceIn(0f, 10f)
    val legacySelectedPreset = prefs[UserPrefKeys.EQ_SELECTED_PRESET]
    val legacyHasCustom = prefs[UserPrefKeys.EQ_HAS_CUSTOM_PRESET] ?: false

    val bandsRaw = (0 until BAND_COUNT).map { idx ->
      (prefs[doublePreferencesKey("eq_band_$idx")] ?: 0.0).toFloat()
    }
    val foldedGains = List(BAND_COUNT) { idx ->
      val tilt = if (idx >= 7) legacyTrebleDb * 0.7f else 0f
      (bandsRaw[idx] + tilt).coerceIn(-GAIN_LIMIT_DB, GAIN_LIMIT_DB)
    }

    val customRaw = (0 until BAND_COUNT).map { idx ->
      (prefs[doublePreferencesKey("eq_custom_band_$idx")] ?: 0.0).toFloat()
    }
    val customNonFlat = legacyHasCustom && customRaw.any { abs(it) >= 0.05f }

    val mappedPresetId = when (legacySelectedPreset?.trim()?.lowercase()) {
      null, "" -> "flat"
      "flat" -> "flat"
      "bass boost", "bass" -> "bass"
      "rock" -> "rock"
      "pop" -> "pop"
      "jazz" -> "jazz"
      "classical" -> "classical"
      "electronic" -> "electronic"
      "vocal" -> "vocal"
      "custom" -> null
      else -> null
    }

    val migratedWorking = SoundState(
      eqOn = legacyEnabled,
      gainsDb = foldedGains,
      presetId = if (abs(legacyTrebleDb) >= 0.05f) null else mappedPresetId,
      bassOn = legacyBassDb > 0.05f,
      bassStrength = (legacyBassDb / 10f).coerceIn(0f, 1f),
      loudnessOn = false,
      loudnessStrength = 0.3f,
      virtualizerOn = legacyVirtOn,
      virtualizerStrength = (legacyVirtBass / 10f).coerceIn(0f, 1f),
      reverb = ReverbRoom.NONE,
      balance = 0f,
    ).normalized()

    val migratedCutoffHz = when (legacyBassMode) {
      BassBoostMode.DEEP -> 50
      BassBoostMode.WARM -> 90
      BassBoostMode.PUNCHY -> 110
    }

    val workingIsNonFlat = migratedWorking.gainsDb.any { abs(it) >= 0.05f } ||
      migratedWorking.bassOn ||
      migratedWorking.virtualizerOn

    var createdProfileId: Long? = null
    var createdPresetId: Long? = null

    if (workingIsNonFlat || customNonFlat) {
      db.withTransaction {
        beforeCommitHookForTesting?.invoke()
        if (workingIsNonFlat) {
          val existingProfile = db.profiles().byName(LEGACY_NAME)
          createdProfileId = if (existingProfile != null) {
            existingProfile.id
          } else {
            db.profiles().insert(
              ProfileEntity(
                name = LEGACY_NAME,
                stateJson = SoundStateJson.encode(migratedWorking),
                updatedAt = clock(),
              )
            )
          }
        }
        val presetSourceGains = if (customNonFlat) customRaw else if (workingIsNonFlat && migratedWorking.gainsDb.any { abs(it) >= 0.05f }) migratedWorking.gainsDb else null
        if (presetSourceGains != null) {
          val existingPreset = db.presets().byName(LEGACY_NAME)
          createdPresetId = if (existingPreset != null) {
            existingPreset.id
          } else {
            val cleanPresetGains = SoundState(gainsDb = presetSourceGains).normalized().gainsDb
            db.presets().insert(
              PresetEntity(
                name = LEGACY_NAME,
                gainsJson = encodeGainsJson(cleanPresetGains),
              )
            )
          }
        }
      }
    } else {
      beforeCommitHookForTesting?.invoke()
    }

    store.commitLegacyMigration(
      enabled = legacyEnabled,
      bassCutoffHz = migratedCutoffHz,
      workingState = migratedWorking,
      activeProfileId = createdProfileId,
      masterVolumePercent = PegelSettings.MASTER_VOLUME_DEFAULT_PERCENT,
    )

    LegacyMigrationResult.Migrated(
      legacyProfileId = createdProfileId,
      legacyPresetId = createdPresetId,
      savedLegacyName = createdProfileId != null || createdPresetId != null,
    )
  }

  private fun hasAnyLegacyEqKeys(prefs: Preferences): Boolean {
    if (prefs.contains(UserPrefKeys.EQ_ENABLED) ||
      prefs.contains(UserPrefKeys.EQ_MASTER_VOLUME) ||
      prefs.contains(UserPrefKeys.EQ_BASS_DB) ||
      prefs.contains(UserPrefKeys.EQ_BASS_MODE) ||
      prefs.contains(UserPrefKeys.EQ_TREBLE_DB) ||
      prefs.contains(UserPrefKeys.EQ_VIRTUALIZER_ENABLED) ||
      prefs.contains(UserPrefKeys.EQ_VIRTUAL_BASS) ||
      prefs.contains(UserPrefKeys.EQ_SELECTED_PRESET) ||
      prefs.contains(UserPrefKeys.EQ_HAS_CUSTOM_PRESET)
    ) {
      return true
    }
    for (i in 0 until BAND_COUNT) {
      if (prefs.contains(doublePreferencesKey("eq_band_$i")) ||
        prefs.contains(doublePreferencesKey("eq_custom_band_$i"))
      ) {
        return true
      }
    }
    return false
  }

  companion object {
    const val NAME_MAX = 40
    const val CUSTOM_PRESET_PREFIX = "custom:"
    const val LEGACY_NAME = "SONVA Legacy"

    fun cleanName(raw: String): String? =
      raw.trim().take(NAME_MAX).trim().ifEmpty { null }

    fun encodeGainsJson(gainsDb: List<Float>): String =
      JSONArray().also { arr ->
        gainsDb.forEach { arr.put(it.toDouble()) }
      }.toString()

    internal fun ProfileEntity.toDomain(): PegelProfile =
      PegelProfile(
        id = id,
        name = name,
        state = SoundStateJson.decode(stateJson) ?: SoundState(),
        updatedAt = updatedAt,
      )

    internal fun PresetEntity.toDomain(): Preset {
      val gains = try {
        SoundStateJson.gains(JSONArray(gainsJson))
      } catch (_: JSONException) {
        null
      }
      return Preset(
        id = "$CUSTOM_PRESET_PREFIX$id",
        name = name,
        gainsDb = SoundState(gainsDb = gains ?: emptyList()).normalized().gainsDb,
        builtIn = false,
      )
    }

    internal fun DeviceEntity.toDomain(): PegelSavedDevice =
      PegelSavedDevice(
        key = key,
        label = label,
        profileId = profileId,
        lastSeen = lastSeen,
        type = type,
        suggestion = suggestion,
      )

    private fun <T> fail(err: PegelNameError): Result<T> =
      Result.failure(PegelNameException(err))
  }
}
