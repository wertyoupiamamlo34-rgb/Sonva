package com.example

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.AppLanguage
import com.example.data.model.BassBoostMode
import com.example.data.model.SonvaThemeMode
import com.example.data.model.VisualizerStyle
import com.example.data.pegel.LegacyMigrationResult
import com.example.data.pegel.PegelNameError
import com.example.data.pegel.PegelNameException
import com.example.data.pegel.PegelPrefKeys
import com.example.data.pegel.PegelSessionPolicy
import com.example.data.pegel.PegelSettings
import com.example.data.pegel.PegelSettingsStore
import com.example.data.pegel.SonvaPegelDatabase
import com.example.data.pegel.SonvaPegelRepository
import com.example.data.preferences.UserPrefKeys
import com.example.data.preferences.UserPreferencesRepository
import com.example.playback.device.SonvaHeadphoneCatalog
import com.example.playback.pegel.BAND_COUNT
import com.example.playback.pegel.ReverbRoom
import com.example.playback.pegel.SoundState
import com.example.playback.pegel.SoundStateJson
import com.example.playback.pegel.Tuning
import com.example.playback.pegel.curveSamples
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PegelPhase1StorageAndAssetsTest {

  @get:Rule
  val tempFolder = TemporaryFolder()

  private lateinit var context: Context
  private lateinit var db: SonvaPegelDatabase
  private var fakeNow = 1_700_000_000_000L

  @Before
  fun setUp() {
    context = ApplicationProvider.getApplicationContext()
    db = SonvaPegelDatabase.inMemory(context)
  }

  @After
  fun tearDown() {
    db.close()
  }

  private fun newDataStore(name: String) = PreferenceDataStoreFactory.create(
    produceFile = { File(tempFolder.newFolder(), "$name.preferences_pb") }
  )

  private fun newRepository(dsName: String = "prefs"): SonvaPegelRepository {
    val store = PegelSettingsStore(newDataStore(dsName))
    return SonvaPegelRepository(db = db, store = store, clock = { fakeNow++ })
  }

  @Test
  fun `1 - Room creates tables and saves, updates, and reads profiles, presets, and devices`() = runTest(UnconfinedTestDispatcher()) {
    val repo = newRepository("room_crud")
    val state = SoundState(
      eqOn = true,
      gainsDb = listOf(3f, 2f, 1f, 0f, -1f, 0f, 1.5f, 2.5f, 3f, 2f),
      presetId = null,
      bassOn = true,
      bassStrength = 0.65f,
      loudnessOn = true,
      loudnessStrength = 0.4f,
      virtualizerOn = true,
      virtualizerStrength = 0.5f,
      reverb = ReverbRoom.SMALL_ROOM,
      balance = -0.25f,
    )

    val created = repo.createProfile("Studio Phones", state).getOrThrow()
    assertTrue(created.id > 0L)
    assertEquals("Studio Phones", created.name)
    assertEquals(state.normalized(), created.state)

    val updatedState = state.copy(reverb = ReverbRoom.PLATE, balance = 0.2f)
    assertTrue(repo.saveProfile(created.id, updatedState))
    assertEquals(updatedState.normalized(), repo.getProfileById(created.id)?.state)

    val preset = repo.createCustomPreset("Warm Night", listOf(2f, 1.5f, 1f, 0f, 0f, 0f, -1f, -2f, -2f, -3f)).getOrThrow()
    assertTrue(preset.id.startsWith("custom:"))
    assertFalse(preset.builtIn)

    val dev = repo.seeDevice("BLUETOOTH:WH-1000XM5", "WH-1000XM5")
    assertEquals("BLUETOOTH:WH-1000XM5", dev.key)
    repo.bindProfileToDevice(dev.key, dev.label, created.id)
    repo.setDeviceTypeAndSuggestion(dev.key, "HEADPHONES", "done")

    val boundProfile = repo.profileForDevice(dev.key)
    assertEquals(created.id, boundProfile?.id)
    val savedDevices = repo.devicesFlow.first()
    assertEquals(1, savedDevices.size)
    assertEquals(created.id, savedDevices[0].profileId)
    assertEquals("HEADPHONES", savedDevices[0].type)
    assertEquals("done", savedDevices[0].suggestion)
  }

  @Test
  fun `2 - Profile and preset names enforce case-insensitive uniqueness and non-empty validation`() = runTest(UnconfinedTestDispatcher()) {
    val repo = newRepository("uniqueness")

    val emptyProfile = repo.createProfile("   ", SoundState())
    assertTrue(emptyProfile.isFailure)
    assertEquals(PegelNameError.Empty, (emptyProfile.exceptionOrNull() as PegelNameException).error)

    val p1 = repo.createProfile("Bass Club", SoundState()).getOrThrow()
    val dupProfile = repo.createProfile("bass club", SoundState())
    assertTrue(dupProfile.isFailure)
    assertEquals(PegelNameError.Duplicate, (dupProfile.exceptionOrNull() as PegelNameException).error)

    val p2 = repo.createProfile("Vocal Clear", SoundState()).getOrThrow()
    val renameConflict = repo.renameProfile(p2.id, "BASS CLUB")
    assertTrue(renameConflict.isFailure)
    assertEquals(PegelNameError.Duplicate, (renameConflict.exceptionOrNull() as PegelNameException).error)
    assertTrue(repo.renameProfile(p1.id, "Bass Club Pro").isSuccess)

    repo.createCustomPreset("Late Night", listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)).getOrThrow()
    val dupPreset = repo.createCustomPreset("LATE NIGHT", listOf(1f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f))
    assertTrue(dupPreset.isFailure)
    assertEquals(PegelNameError.Duplicate, (dupPreset.exceptionOrNull() as PegelNameException).error)
  }

  @Test
  fun `3 - Deleting a profile preserves device row with SET_NULL foreign key and clears activeProfileId`() = runTest(UnconfinedTestDispatcher()) {
    val repo = newRepository("fk_set_null")
    val profile = repo.createProfile("Car Audio", SoundState(bassOn = true)).getOrThrow()
    repo.seeDevice("BLUETOOTH:CarKit", "CarKit")
    repo.bindProfileToDevice("BLUETOOTH:CarKit", "CarKit", profile.id)
    assertEquals(profile.id, repo.store.readSnapshot().activeProfileId)

    repo.deleteProfile(profile.id)

    assertNull(repo.getProfileById(profile.id))
    assertNull(repo.store.readSnapshot().activeProfileId)
    val devices = db.devices().all()
    assertEquals(1, devices.size)
    assertEquals("BLUETOOTH:CarKit", devices[0].key)
    assertNull(devices[0].profileId)
    assertNull(repo.profileForDevice("BLUETOOTH:CarKit"))
  }

  @Test
  fun `4 - PegelSettingsStore persists all pegel_ keys and sonva_master_volume_percent within 0 to 180`() = runTest(UnconfinedTestDispatcher()) {
    val ds = newDataStore("settings_store")
    val store = PegelSettingsStore(ds)

    // Defaults check
    val initial = store.readSnapshot()
    assertEquals(100, initial.settings.masterVolumePercent)
    assertEquals(PegelSessionPolicy.PRIVATE_FIRST, initial.settings.sessionPolicy)
    assertFalse(initial.settings.enabled)

    val customSettings = PegelSettings(
      enabled = true,
      sessionPolicy = PegelSessionPolicy.PLAYERS_ONLY,
      tuning = Tuning(bassCutoffHz = 110, bassMaxDb = 25, loudnessMaxDb = 30),
      showReverb = true,
      showBalance = true,
      frameDurationMs = 50,
      masterVolumePercent = 165,
    )
    store.writeSettings(customSettings)

    val working = SoundState(
      eqOn = true,
      gainsDb = listOf(4f, 3f, 2f, 0f, -1.5f, 0f, 1f, 2f, 3.5f, 4f),
      presetId = null,
      bassOn = true,
      bassStrength = 0.8f,
      loudnessOn = true,
      loudnessStrength = 0.55f,
      virtualizerOn = true,
      virtualizerStrength = 0.7f,
      reverb = ReverbRoom.MEDIUM_HALL,
      balance = 0.35f,
    )
    store.writeWorking(working, activeProfileId = 42L)
    store.writeLastDeviceKey("USB:FiiO_KA13")

    // Exceeding 180 or dropping below 0 is strictly clamped
    store.writeMasterVolumePercent(250)
    assertEquals(180, store.readSnapshot().settings.masterVolumePercent)
    store.writeMasterVolumePercent(-20)
    assertEquals(0, store.readSnapshot().settings.masterVolumePercent)
    store.writeMasterVolumePercent(155)

    val restored = store.readSnapshot()
    assertTrue(restored.settings.enabled)
    assertEquals(PegelSessionPolicy.PLAYERS_ONLY, restored.settings.sessionPolicy)
    assertEquals(110, restored.settings.tuning.bassCutoffHz)
    assertEquals(25, restored.settings.tuning.bassMaxDb)
    assertEquals(30, restored.settings.tuning.loudnessMaxDb)
    assertTrue(restored.settings.showReverb)
    assertTrue(restored.settings.showBalance)
    assertEquals(50, restored.settings.frameDurationMs)
    assertEquals(155, restored.settings.masterVolumePercent)
    assertEquals(working.normalized(), restored.working)
    assertEquals(42L, restored.activeProfileId)
    assertEquals("USB:FiiO_KA13", restored.lastDeviceKey)

    // Verify exact DataStore key names directly
    val raw = ds.data.first()
    assertEquals(true, raw[PegelPrefKeys.PEGEL_ENABLED])
    assertEquals("PLAYERS_ONLY", raw[PegelPrefKeys.PEGEL_SESSION_POLICY])
    assertEquals(110, raw[PegelPrefKeys.PEGEL_BASS_CUTOFF_HZ])
    assertEquals(25, raw[PegelPrefKeys.PEGEL_BASS_MAX_DB])
    assertEquals(30, raw[PegelPrefKeys.PEGEL_LOUDNESS_MAX_DB])
    assertEquals(true, raw[PegelPrefKeys.PEGEL_SHOW_REVERB])
    assertEquals(true, raw[PegelPrefKeys.PEGEL_SHOW_BALANCE])
    assertEquals(50, raw[PegelPrefKeys.PEGEL_FRAME_DURATION_MS])
    assertNotNull(raw[PegelPrefKeys.PEGEL_WORKING_STATE])
    assertEquals(42L, raw[PegelPrefKeys.PEGEL_ACTIVE_PROFILE_ID])
    assertEquals("USB:FiiO_KA13", raw[PegelPrefKeys.PEGEL_LAST_DEVICE_KEY])
    assertEquals(155, raw[PegelPrefKeys.SONVA_MASTER_VOLUME_PERCENT])
  }

  @Test
  fun `5 and 6 - Migrates legacy eq_* settings safely without losing data or mutating other SONVA prefs`() = runTest(UnconfinedTestDispatcher()) {
    val ds = newDataStore("legacy_migration")
    ds.edit { prefs ->
      // Unrelated SONVA preferences that MUST remain completely untouched
      prefs[UserPrefKeys.APP_LANGUAGE] = AppLanguage.EN.code
      prefs[UserPrefKeys.THEME_MODE] = SonvaThemeMode.DARK.wireName
      prefs[UserPrefKeys.EQ_VISUALIZER_STYLE] = VisualizerStyle.SPECTRUM_BARS.wireName
      prefs[UserPrefKeys.FAVORITE_IDS] = setOf("track_1", "track_2")
      prefs[UserPrefKeys.CUSTOM_PLAYLIST_NAMES] = "[\"Workout\"]"
      prefs[UserPrefKeys.VIDEO_VIEW_MODE] = "grid"

      // Legacy eq_* settings
      prefs[UserPrefKeys.EQ_ENABLED] = true
      prefs[UserPrefKeys.EQ_MASTER_VOLUME] = 0.85
      prefs[UserPrefKeys.EQ_BASS_DB] = 6.5
      prefs[UserPrefKeys.EQ_BASS_MODE] = BassBoostMode.DEEP.wireName
      prefs[UserPrefKeys.EQ_TREBLE_DB] = 2.0
      prefs[UserPrefKeys.EQ_VIRTUALIZER_ENABLED] = true
      prefs[UserPrefKeys.EQ_VIRTUAL_BASS] = 7.0
      prefs[UserPrefKeys.EQ_SELECTED_PRESET] = "Custom"
      prefs[UserPrefKeys.EQ_HAS_CUSTOM_PRESET] = true
      val legacyBands = listOf(4.0, 3.0, 1.0, 0.0, -1.0, 0.0, 1.0, 2.0, 2.5, 3.0)
      val customBands = listOf(5.0, 4.0, 2.0, 0.0, 0.0, 0.0, 1.0, 3.0, 4.0, 5.0)
      for (i in 0 until BAND_COUNT) {
        prefs[doublePreferencesKey("eq_band_$i")] = legacyBands[i]
        prefs[doublePreferencesKey("eq_custom_band_$i")] = customBands[i]
      }
    }

    val store = PegelSettingsStore(ds)
    val repo = SonvaPegelRepository(db = db, store = store, clock = { fakeNow++ })

    // Simulate failure before DataStore commit -> must stay retryable with flag unset
    val failedAttempt = runCatching {
      repo.migrateLegacyEqIfNeeded(
        beforeCommitHookForTesting = { error("Simulated Room write failure") }
      )
    }
    assertTrue(failedAttempt.isFailure)
    assertFalse(store.isLegacyEqMigrated())

    // Retry cleanly
    val result = repo.migrateLegacyEqIfNeeded()
    assertTrue(result is LegacyMigrationResult.Migrated)
    assertTrue(store.isLegacyEqMigrated())

    val snap = store.readSnapshot()
    assertTrue(snap.settings.enabled)
    assertEquals(50, snap.settings.tuning.bassCutoffHz) // BassBoostMode.DEEP -> 50 Hz
    assertEquals(100, snap.settings.masterVolumePercent) // Default 100%, never >100% automatically
    assertTrue(snap.working.bassOn)
    assertEquals(0.65f, snap.working.bassStrength, 0.01f)
    assertTrue(snap.working.virtualizerOn)
    assertEquals(0.7f, snap.working.virtualizerStrength, 0.01f)
    // Treble tilt (2.0 * 0.7 = 1.4) folded cleanly into top 3 bands and snapped to 0.5 dB
    assertEquals(4.0f, snap.working.gainsDb[0], 0.01f)
    assertEquals(3.5f, snap.working.gainsDb[7], 0.01f)
    assertEquals(4.5f, snap.working.gainsDb[9], 0.01f)

    // Verify "SONVA Legacy" saved in Room for both Profile and Custom Preset
    val profiles = db.profiles().all()
    assertEquals(1, profiles.size)
    assertEquals(SonvaPegelRepository.LEGACY_NAME, profiles[0].name)
    assertEquals(profiles[0].id, snap.activeProfileId)

    val presets = db.presets().all()
    assertEquals(1, presets.size)
    assertEquals(SonvaPegelRepository.LEGACY_NAME, presets[0].name)

    // Verify all unrelated SONVA keys AND legacy eq_* keys remain intact
    val rawAfter = ds.data.first()
    assertEquals(AppLanguage.EN.code, rawAfter[UserPrefKeys.APP_LANGUAGE])
    assertEquals(SonvaThemeMode.DARK.wireName, rawAfter[UserPrefKeys.THEME_MODE])
    assertEquals(VisualizerStyle.SPECTRUM_BARS.wireName, rawAfter[UserPrefKeys.EQ_VISUALIZER_STYLE])
    assertEquals(setOf("track_1", "track_2"), rawAfter[UserPrefKeys.FAVORITE_IDS])
    assertEquals("[\"Workout\"]", rawAfter[UserPrefKeys.CUSTOM_PLAYLIST_NAMES])
    assertEquals("grid", rawAfter[UserPrefKeys.VIDEO_VIEW_MODE])
    assertEquals(0.85, rawAfter[UserPrefKeys.EQ_MASTER_VOLUME])

    // Also verify UserPreferencesRepository still reads non-EQ prefs cleanly on the same DataStore
    val userRepo = UserPreferencesRepository.createForTesting(context, ds, autoMigrate = false)
    assertEquals(AppLanguage.EN, userRepo.languageFlow.first())
    assertEquals(SonvaThemeMode.DARK, userRepo.themeModeFlow.first())

    // Subsequent call must be a no-op
    assertEquals(LegacyMigrationResult.AlreadyMigrated, repo.migrateLegacyEqIfNeeded())
  }

  @Test
  fun `7 - SoundStateJson round-trips cleanly, normalizes extremes, and rejects invalid JSON`() {
    val original = SoundState(
      eqOn = false,
      gainsDb = listOf(-12f, -6.5f, 0f, 1.5f, 3f, 6f, 8.5f, 10f, 11.5f, 12f),
      presetId = "rock",
      bassOn = true,
      bassStrength = 0.72f,
      loudnessOn = true,
      loudnessStrength = 0.35f,
      virtualizerOn = false,
      virtualizerStrength = 0.25f,
      reverb = ReverbRoom.LARGE_HALL,
      balance = -0.45f,
    )
    val encoded = SoundStateJson.encode(original)
    val decoded = SoundStateJson.decode(encoded)
    assertEquals(original.normalized(), decoded)

    // Tolerant clamping & snapping on partial/corrupted field values
    val dirty = """{"gainsDb":[99,-99,1.24],"bassStrength":3.5,"reverb":"UNKNOWN_ROOM","balance":-2.0}"""
    val sanitized = SoundStateJson.decode(dirty)!!
    assertEquals(12f, sanitized.gainsDb[0], 0.001f)
    assertEquals(-12f, sanitized.gainsDb[1], 0.001f)
    assertEquals(1.0f, sanitized.gainsDb[2], 0.001f)
    assertEquals(1f, sanitized.bassStrength, 0.001f)
    assertEquals(ReverbRoom.NONE, sanitized.reverb)
    assertEquals(-1f, sanitized.balance, 0.001f)

    assertNull(SoundStateJson.decode("not json"))

    // Verify ported Curve.kt preserves monotonic endpoints & no overshoot
    val curve = curveSamples(listOf(0f, 6f, 6f, 0f, -6f, -6f, 0f, 4f, 8f, 4f), 64)
    assertEquals(64, curve.size)
    assertEquals(0f, curve.first(), 0.001f)
    assertEquals(4f, curve.last(), 0.001f)
    assertTrue(curve.all { it in -6f..8f })
  }

  @Test
  fun `8 - headphones_tsv parses cleanly with exact 6028 AutoEq records and valid matching`() {
    val catalog = SonvaHeadphoneCatalog.loadFromAssets(context)
    assertEquals(
      "Expected complete upstream AutoEq catalog count",
      SonvaHeadphoneCatalog.EXPECTED_MODEL_COUNT,
      catalog.models.size,
    )

    val matches = catalog.match("Sony WH-1000XM4")
    assertTrue("Expected Sony WH-1000XM4 match in catalog", matches.isNotEmpty())
    val firstCorrection = matches.first().correctionDb()
    assertEquals(BAND_COUNT, firstCorrection.size)

    val searchResults = catalog.search("Sennheiser HD 650")
    assertTrue("Expected Sennheiser HD 650 search hit", searchResults.isNotEmpty())
  }
}
