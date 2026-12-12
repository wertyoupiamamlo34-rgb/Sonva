package com.example

import android.app.Application
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.model.AppLanguage
import com.example.data.model.NotificationToneOption
import com.example.data.pegel.BackupCodec
import com.example.data.pegel.BackupError
import com.example.data.pegel.BackupException
import com.example.data.pegel.PegelNameError
import com.example.data.pegel.PegelSavedDevice
import com.example.data.pegel.PegelSessionPolicy
import com.example.data.pegel.PegelSettings
import com.example.data.pegel.PegelSettingsStore
import com.example.data.pegel.SonvaPegelDatabase
import com.example.data.pegel.SonvaPegelRepository
import com.example.playback.PegelRuntimeStatus
import com.example.playback.PegelSessionStrategy
import com.example.playback.device.DeviceKind
import com.example.playback.device.DeviceType
import com.example.playback.device.OutputDevice
import com.example.playback.device.SonvaHeadphoneCatalog
import com.example.playback.device.startCurveDb
import com.example.playback.pegel.BAND_COUNT
import com.example.playback.pegel.BUILT_IN_PRESETS
import com.example.playback.pegel.ChainStatus
import com.example.playback.pegel.ReverbRoom
import com.example.playback.pegel.SoundState
import com.example.playback.pegel.Target
import com.example.playback.pegel.Tuning
import com.example.ui.i18n.stringsFor
import com.example.ui.pegel.ArabicPegelStrings
import com.example.ui.pegel.EnglishPegelStrings
import com.example.ui.pegel.FrenchPegelStrings
import com.example.ui.pegel.pegelStringsFor
import com.example.ui.pegel.profiles.PegelProfilesViewModel
import com.example.ui.pegel.profiles.buildDeviceRows
import com.example.ui.pegel.profiles.buildProfileRows
import com.example.ui.pegel.sound.PegelActiveEffect
import com.example.ui.pegel.sound.PegelNotice
import com.example.ui.pegel.sound.PegelSoundViewModel
import com.example.ui.pegel.sound.buildPegelSoundUi
import com.example.ui.pegel.suggest.PegelSuggestion
import com.example.ui.pegel.suggest.pegelSuggestionFor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PegelFullIntegrationTest {

  @get:Rule
  val tempFolder = TemporaryFolder()

  @get:Rule
  val composeRule = createComposeRule()

  private lateinit var context: Context
  private lateinit var app: Application
  private lateinit var db: SonvaPegelDatabase
  private val vmStores = mutableListOf<ViewModelStore>()
  private var fakeNow = 1_750_000_000_000L

  @Before
  fun setUp() {
    context = ApplicationProvider.getApplicationContext()
    app = context.applicationContext as Application
    db = SonvaPegelDatabase.inMemory(context)
  }

  @After
  fun tearDown() {
    vmStores.forEach { it.clear() }
    vmStores.clear()
    db.close()
  }

  private fun newVmStore(): ViewModelStoreOwner {
    val store = ViewModelStore()
    vmStores += store
    return object : ViewModelStoreOwner {
      override val viewModelStore: ViewModelStore = store
    }
  }

  private fun newRepository(name: String): SonvaPegelRepository {
    val ds = PreferenceDataStoreFactory.create(
      produceFile = { File(tempFolder.newFolder(), "$name.preferences_pb") }
    )
    return SonvaPegelRepository(db = db, store = PegelSettingsStore(ds), clock = { fakeNow++ })
  }

  private fun <T> awaitUi(
    flow: StateFlow<T>,
    timeoutMs: Long = 3_000,
    predicate: (T) -> Boolean,
  ): T {
    val deadline = System.currentTimeMillis() + timeoutMs
    while (System.currentTimeMillis() < deadline) {
      org.robolectric.shadows.ShadowLooper.idleMainLooper()
      val value = flow.value
      if (predicate(value)) return value
      Thread.sleep(15)
    }
    org.robolectric.shadows.ShadowLooper.idleMainLooper()
    val finalValue = flow.value
    if (!predicate(finalValue)) {
      throw AssertionError("Timed out after ${timeoutMs}ms; last value: $finalValue")
    }
    return finalValue
  }

  @Test
  fun `1 - BackupCodec roundtrips profiles, presets, devices, and SONVA session policy & volume`() = runBlocking {
    val repo = newRepository("backup_roundtrip")
    val tuned = SoundState(
      eqOn = true,
      gainsDb = listOf(2f, 1.5f, 0f, -1f, 0f, 1f, 2f, 3f, 2.5f, 1f),
      presetId = null,
      bassOn = true,
      bassStrength = 0.7f,
      loudnessOn = true,
      loudnessStrength = 0.45f,
      virtualizerOn = true,
      virtualizerStrength = 0.6f,
      reverb = ReverbRoom.MEDIUM_HALL,
      balance = -0.25f,
    )
    val p1 = repo.createProfile("Studio Cans", tuned).getOrThrow()
    repo.createCustomPreset("Late Jazz", listOf(1f, 2f, 0f, 0f, 1f, 2f, 1f, 0f, 1f, 2f)).getOrThrow()
    repo.seeDevice("BLUETOOTH:StudioBT", "StudioBT")
    repo.bindProfileToDevice("BLUETOOTH:StudioBT", "StudioBT", p1.id)
    repo.updateSettings {
      PegelSettings(
        enabled = true,
        sessionPolicy = PegelSessionPolicy.PRIVATE_FIRST,
        tuning = Tuning(bassCutoffHz = 90, bassMaxDb = 20, loudnessMaxDb = 25),
        showReverb = true,
        showBalance = true,
        frameDurationMs = 50,
        masterVolumePercent = 135,
      )
    }

    val backupJson = repo.backupText()
    val decoded = BackupCodec.decode(backupJson).getOrThrow()
    assertEquals(1, decoded.profiles.size)
    assertEquals("Studio Cans", decoded.profiles.first().name)
    assertEquals(tuned.normalized(), decoded.profiles.first().state.normalized())
    assertEquals(1, decoded.presets.size)
    assertEquals("Late Jazz", decoded.presets.first().name)
    assertEquals(PegelSessionPolicy.PRIVATE_FIRST, decoded.settings.sessionPolicy)
    assertEquals(135, decoded.settings.masterVolumePercent)
    assertEquals(90, decoded.settings.tuning.bassCutoffHz)
    assertTrue(decoded.settings.showReverb)
    assertTrue(decoded.settings.showBalance)
    assertEquals(50, decoded.settings.frameDurationMs)
    assertEquals("Studio Cans", decoded.devices.first().profileName)

    val repo2 = newRepository("backup_restore_target")
    repo2.importAll(decoded)
    val restoredSnap = repo2.store.readSnapshot()
    assertEquals(135, restoredSnap.settings.masterVolumePercent)
    assertEquals(PegelSessionPolicy.PRIVATE_FIRST, restoredSnap.settings.sessionPolicy)
    assertEquals("Studio Cans", repo2.profileForDevice("BLUETOOTH:StudioBT")?.name)
    assertEquals(1, repo2.customPresetsFlow.first().size)
  }

  @Test
  fun `2 - BackupCodec error classification covers empty, invalid JSON, wrong kind, and newer format`() {
    assertEquals(BackupError.Empty, (BackupCodec.decode("   ").exceptionOrNull() as BackupException).error)
    assertEquals(BackupError.NotJson, (BackupCodec.decode("{bad").exceptionOrNull() as BackupException).error)
    assertEquals(
      BackupError.NotPegel,
      (BackupCodec.decode(JSONObject().put("app", "other").toString()).exceptionOrNull() as BackupException).error,
    )
    assertEquals(
      BackupError.NewerFormat(99),
      (BackupCodec.decode(JSONObject().put("app", "pegel").put("format", 99).put("kind", "backup").toString()).exceptionOrNull() as BackupException).error,
    )

    val singleProfileJson = BackupCodec.encodeProfile(
      com.example.data.pegel.PegelProfile(1L, "Road Trip", SoundState(), 0L)
    )
    assertEquals(
      BackupError.WrongKind,
      (BackupCodec.decode(singleProfileJson).exceptionOrNull() as BackupException).error,
    )
  }

  @Test
  fun `3 - Repository profile dirty state, saveActiveProfile, discardChanges, and importProfile disambiguation`() = runBlocking {
    val repo = newRepository("profile_ops")
    val base = SoundState(eqOn = true, gainsDb = listOf(1f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f), presetId = null)
    val saved = repo.saveAsProfile("Base").getOrNull()
    assertNotNull(saved)
    val created = repo.createProfile("Commute", base).getOrThrow()

    assertFalse(repo.modifiedFlow.first())
    repo.updateWorkingState { it.withGain(0, 6.5f) }
    assertTrue(repo.modifiedFlow.first())

    val discarded = repo.discardChanges()
    assertNotNull(discarded)
    assertEquals(base.normalized(), repo.store.readSnapshot().working.normalized())
    assertFalse(repo.modifiedFlow.first())

    repo.updateWorkingState { it.withGain(2, -4f) }
    assertTrue(repo.modifiedFlow.first())
    repo.saveActiveProfile()
    assertFalse(repo.modifiedFlow.first())
    assertEquals(-4f, repo.getProfileById(created.id)!!.state.gainsDb[2], 0.01f)

    // Importing duplicate profile name appends " (2)"
    val exported = repo.profileText(created.id)!!
    val imported = repo.importProfile(exported).getOrThrow()
    assertEquals("Commute (2)", imported.name)
  }

  @Test
  fun `4 - PegelSoundUi & PegelSoundViewModel support 22 presets, 7 reverb rooms, headroom, master volume 0-180, detach and notices`() = runBlocking {
    val repo = newRepository("sound_vm")
    val statusFlow = MutableStateFlow(
      PegelRuntimeStatus(
        masterEnabled = true,
        sessionPolicy = PegelSessionPolicy.PRIVATE_FIRST,
        strategy = PegelSessionStrategy.PRIVATE_SESSION,
        target = Target.Players(listOf(context.packageName)),
        chainStatus = ChainStatus(dynamics = true, virtualizer = true, reverb = true),
      )
    )
    var detachCount = 0
    var retryCount = 0
    var lastMasterVolume = -1
    var lastSound: SoundState? = null
    val vm = ViewModelProvider(
      newVmStore(),
      viewModelFactory {
        initializer {
          PegelSoundViewModel(
            application = app,
            repository = repo,
            runtimeStatusFlow = statusFlow,
            onApplySound = { s, _ -> lastSound = s },
            onApplySettings = {},
            onApplyMasterVolume = { pct -> lastMasterVolume = pct },
            onDetachPlayers = { detachCount++ },
            onRetryPrivate = { retryCount++ },
          )
        }
      },
    )[PegelSoundViewModel::class.java]

    assertEquals(22, BUILT_IN_PRESETS.size)
    assertEquals(7, ReverbRoom.entries.size)

    vm.setEnabled(true)
    awaitUi(vm.ui) { it.enabled }
    vm.setMasterVolumePercent(145)
    awaitUi(vm.ui) { it.enabled && it.masterVolumePercent == 145 }
    assertEquals(145, lastMasterVolume)
    assertTrue(vm.ui.value.isOverMaxSafeVolume)

    vm.selectPreset("rock")
    awaitUi(vm.ui) { it.state.presetId == "rock" }
    assertEquals("rock", lastSound?.presetId)

    vm.mutate { it.copy(reverb = ReverbRoom.PLATE, balance = 0.5f, bassOn = true, loudnessOn = true, virtualizerOn = true) }
    val updatedUi = awaitUi(vm.ui) {
      it.state.reverb == ReverbRoom.PLATE && it.effects.containsAll(PegelActiveEffect.entries)
    }
    assertTrue(updatedUi.reverbAvailable)
    assertEquals(ReverbRoom.PLATE, lastSound?.reverb)
    assertEquals(0.5f, updatedUi.state.balance, 0.01f)
    assertTrue(updatedUi.headroomDb > 0f)

    // When native reverb is unavailable in ChainStatus (e.g. Global Mix), REVERB is excluded and marked unavailable
    statusFlow.value = statusFlow.value.copy(
      chainStatus = ChainStatus(dynamics = true, virtualizer = true, reverb = false),
    )
    val unavailableUi = awaitUi(vm.ui) { !it.reverbAvailable }
    assertFalse(unavailableUi.effects.contains(PegelActiveEffect.REVERB))

    // Save custom preset & reject duplicate
    assertNull(vm.saveAsPreset("Club Punch"))
    assertEquals(PegelNameError.Duplicate, vm.saveAsPreset("Club Punch"))
    assertEquals(PegelNameError.Empty, vm.saveAsPreset("   "))

    vm.detachPlayers()
    vm.retryPrivateSession()
    assertEquals(1, detachCount)
    assertEquals(1, retryCount)

    // Notice mapping verification
    val failedUi = buildPegelSoundUi(
      settings = PegelSettings(enabled = true),
      state = SoundState(),
      customPresets = emptyList(),
      activeProfile = null,
      modified = false,
      runtimeStatus = PegelRuntimeStatus(masterEnabled = true, strategy = PegelSessionStrategy.FAILED),
      notificationsAllowed = true,
    )
    assertEquals(PegelNotice.ENGINE_FAILED, failedUi.notice)

    val notifOffUi = buildPegelSoundUi(
      settings = PegelSettings(enabled = true),
      state = SoundState(),
      customPresets = emptyList(),
      activeProfile = null,
      modified = false,
      runtimeStatus = PegelRuntimeStatus(masterEnabled = true, strategy = PegelSessionStrategy.PRIVATE_SESSION),
      notificationsAllowed = false,
    )
    assertEquals(PegelNotice.NOTIFICATIONS_OFF, notifOffUi.notice)
  }

  @Test
  fun `5 - PegelProfilesUi & PegelSuggestionUi handle device sorting, AutoEq catalog lookup, and starter curves`() = runBlocking {
    val bt = OutputDevice(key = "BLUETOOTH:Sony WH-1000XM4", label = "Sony WH-1000XM4", kind = DeviceKind.BLUETOOTH)
    val usb = OutputDevice(key = "USB:FiiO KA3", label = "FiiO KA3", kind = DeviceKind.USB)
    val saved = listOf(
      PegelSavedDevice(key = bt.key, label = bt.label, profileId = 10L, lastSeen = 100L),
      PegelSavedDevice(key = OutputDevice.SPEAKER_KEY, label = "Phone Speaker", profileId = null, lastSeen = 90L),
    )
    val rows = buildDeviceRows(saved, connected = usb)
    assertEquals(3, rows.size)
    // Phone speaker always comes first, then sorted alphabetically
    assertEquals(OutputDevice.SPEAKER_KEY, rows[0].key)
    assertFalse(rows[0].forgettable)
    assertEquals(usb.key, rows[1].key)
    assertTrue(rows[1].connected)
    assertFalse(rows[1].forgettable) // active device cannot be forgotten while connected
    assertEquals(bt.key, rows[2].key)
    assertTrue(rows[2].forgettable)

    val profileRows = buildProfileRows(
      profiles = listOf(com.example.data.pegel.PegelProfile(10L, "XM4 AutoEq", SoundState(), 0L)),
      activeProfileId = 10L,
      modified = true,
      devices = rows,
    )
    assertTrue(profileRows[0].active)
    assertTrue(profileRows[0].modified)
    assertEquals(listOf(bt.key), profileRows[0].boundDevices.map { it.key })

    // Suggestion matching with real bundled 6,028 AutoEq catalog
    val catalog = SonvaHeadphoneCatalog.loadFromAssets(context)
    assertTrue(catalog.models.size > 5000)
    val hpSuggestion = pegelSuggestionFor(bt, stored = null, catalog = catalog)
    assertTrue(hpSuggestion is PegelSuggestion.Headphones)

    val unknownWired = OutputDevice(key = "WIRED:Generic Plug", label = "Wired Headphones", kind = DeviceKind.WIRED)
    val askSuggestion = pegelSuggestionFor(unknownWired, stored = null, catalog = catalog)
    assertTrue(askSuggestion is PegelSuggestion.AskType)

    DeviceType.entries.forEach { type ->
      assertEquals(BAND_COUNT, startCurveDb(type).size)
    }
  }

  @Test
  fun `6 - Arabic, English, and French localizations cover all Pegel & SONVA strings`() {
    assertEquals(3, AppLanguage.entries.size)
    AppLanguage.entries.forEach { lang ->
      val pStr = pegelStringsFor(lang)
      val sStr = stringsFor(lang)
      assertEquals(lang, sStr.language)
      assertTrue(pStr.tabSound.isNotBlank())
      assertTrue(pStr.tabProfiles.isNotBlank())
      assertTrue(pStr.tabSettings.isNotBlank())
      assertTrue(pStr.masterVolumeOver100Warning.isNotBlank())
      BUILT_IN_PRESETS.forEach { preset ->
        assertTrue(pStr.presetName(preset).isNotBlank())
      }
      ReverbRoom.entries.forEach { room ->
        assertTrue(pStr.reverbName(room).isNotBlank())
      }
      DeviceType.entries.forEach { type ->
        assertTrue(pStr.deviceTypeName(type).isNotBlank())
      }
      NotificationToneOption.entries.forEach { tone ->
        assertTrue(tone.titleFor(lang).isNotBlank())
        assertTrue(tone.subtitleFor(lang).isNotBlank())
      }
    }
    assertTrue(ArabicPegelStrings.masterVolumeTitle != EnglishPegelStrings.masterVolumeTitle)
    assertTrue(FrenchPegelStrings.masterVolumeTitle != EnglishPegelStrings.masterVolumeTitle)
  }
}
