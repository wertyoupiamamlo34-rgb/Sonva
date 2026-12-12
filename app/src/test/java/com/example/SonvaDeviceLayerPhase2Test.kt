package com.example

import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.pegel.PegelSettingsStore
import com.example.data.pegel.SonvaPegelDatabase
import com.example.data.pegel.SonvaPegelRepository
import com.example.playback.device.AudioDeviceDescriptor
import com.example.playback.device.DeviceCurveSuggestion
import com.example.playback.device.DeviceKind
import com.example.playback.device.DeviceSuggestionDecision
import com.example.playback.device.DeviceSuggestionStatus
import com.example.playback.device.OutputDevice
import com.example.playback.device.OutputDeviceResolver
import com.example.playback.device.SonvaAutoApply
import com.example.playback.device.SonvaDeviceWatcher
import com.example.playback.device.SonvaHeadphoneCatalog
import com.example.playback.device.SonvaStartCurves
import com.example.playback.device.StartCurveKind
import com.example.playback.pegel.ReverbRoom
import com.example.playback.pegel.SoundState
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
class SonvaDeviceLayerPhase2Test {

  @get:Rule
  val tempFolder = TemporaryFolder()

  private lateinit var context: Context
  private lateinit var db: SonvaPegelDatabase
  private var fakeNow = 1_800_000_000_000L

  @Before
  fun setUp() {
    context = ApplicationProvider.getApplicationContext()
    db = SonvaPegelDatabase.inMemory(context)
  }

  @After
  fun tearDown() {
    db.close()
  }

  private fun newRepo(name: String): SonvaPegelRepository {
    val ds = PreferenceDataStoreFactory.create(
      produceFile = { File(tempFolder.newFolder(), "$name.preferences_pb") }
    )
    return SonvaPegelRepository(db, PegelSettingsStore(ds), clock = { fakeNow++ })
  }

  @Test
  fun `classifies SPEAKER WIRED USB BLUETOOTH OTHER and ignores call routes without Bluetooth permissions`() {
    // Verify no Bluetooth permissions were added to AndroidManifest
    val pkgInfo = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
    val perms = pkgInfo.requestedPermissions?.toList().orEmpty()
    assertFalse(perms.contains("android.permission.BLUETOOTH"))
    assertFalse(perms.contains("android.permission.BLUETOOTH_CONNECT"))
    assertFalse(perms.contains("android.permission.BLUETOOTH_SCAN"))

    val watcher = SonvaDeviceWatcher(context)
    watcher.updateFromDescriptors(
      listOf(
        AudioDeviceDescriptor(1, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, isSink = true, productName = "Phone"),
        AudioDeviceDescriptor(2, AudioDeviceInfo.TYPE_BUILTIN_EARPIECE, isSink = true, productName = "Earpiece"),
        AudioDeviceDescriptor(3, AudioDeviceInfo.TYPE_TELEPHONY, isSink = true, productName = "Call"),
        AudioDeviceDescriptor(4, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, isSink = true, productName = "HandsFree SCO"),
        AudioDeviceDescriptor(5, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, isSink = true, productName = "HD 650"),
        AudioDeviceDescriptor(6, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, isSink = true, productName = "WH-1000XM5"),
        AudioDeviceDescriptor(7, AudioDeviceInfo.TYPE_USB_HEADSET, isSink = true, productName = "FiiO KA13"),
        AudioDeviceDescriptor(8, AudioDeviceInfo.TYPE_HDMI, isSink = true, productName = "Living Room TV"),
        AudioDeviceDescriptor(9, AudioDeviceInfo.TYPE_USB_HEADSET, isSink = false, productName = "Mic Only"),
      )
    )

    val connected = watcher.connectedDevices.value
    assertEquals(5, connected.size)
    assertTrue(connected.any { it.kind == DeviceKind.SPEAKER })
    assertTrue(connected.any { it.kind == DeviceKind.WIRED })
    assertTrue(connected.any { it.kind == DeviceKind.BLUETOOTH })
    assertTrue(connected.any { it.kind == DeviceKind.USB })
    assertTrue(connected.any { it.kind == DeviceKind.OTHER })
    assertFalse("Call routes must be excluded", connected.any { it.label.contains("Earpiece") || it.label.contains("SCO") || it.label.contains("Call") })
    assertFalse("Source-only devices must be excluded", connected.any { it.label.contains("Mic Only") })

    // USB outranks BT/WIRED/OTHER/SPEAKER
    assertEquals(DeviceKind.USB, watcher.activeDevice.value?.kind)
    assertEquals("USB:FiiO KA13", watcher.activeDevice.value?.key)

    // Only call routes -> null active media device
    assertNull(
      OutputDeviceResolver.fromDescriptor(
        AudioDeviceDescriptor(10, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, isSink = true, productName = "SCO")
      )
    )
    assertNull(
      OutputDeviceResolver.fromDescriptor(
        AudioDeviceDescriptor(11, AudioDeviceInfo.TYPE_BUILTIN_EARPIECE, isSink = true, productName = "Earpiece")
      )
    )
  }

  @Test
  fun `StartCurves handles unmatched speakers car audio and headphones while AutoEq catalog matches known models`() {
    val catalog = SonvaHeadphoneCatalog.loadFromAssets(context)
    assertEquals(SonvaHeadphoneCatalog.EXPECTED_MODEL_COUNT, catalog.models.size)

    // Catalog match
    val xm4 = OutputDevice("BLUETOOTH:WH-1000XM4", "Sony WH-1000XM4", DeviceKind.BLUETOOTH)
    val xm4Suggestion = SonvaStartCurves.suggestForDevice(xm4, catalog)
    assertTrue(xm4Suggestion is DeviceCurveSuggestion.AutoEqMatches)
    assertTrue((xm4Suggestion as DeviceCurveSuggestion.AutoEqMatches).matches.isNotEmpty())

    // Phone speaker -> StartCurveKind.PHONE_SPEAKER
    val speaker = OutputDevice("SPEAKER:Phone Speaker", "Phone Speaker", DeviceKind.SPEAKER, isDefaultSpeaker = true)
    val speakerSuggestion = SonvaStartCurves.suggestForDevice(speaker, catalog) as DeviceCurveSuggestion.StartCurves
    assertEquals(StartCurveKind.PHONE_SPEAKER, speakerSuggestion.recommended)

    // Car audio -> StartCurveKind.CAR_AUDIO
    val car = OutputDevice("BLUETOOTH:Toyota Car Audio", "Toyota Car Audio", DeviceKind.BLUETOOTH)
    val carSuggestion = SonvaStartCurves.suggestForDevice(car, catalog) as DeviceCurveSuggestion.StartCurves
    assertEquals(StartCurveKind.CAR_AUDIO, carSuggestion.recommended)

    // External speaker -> StartCurveKind.EXTERNAL_SPEAKER
    val soundbar = OutputDevice("OTHER:Living Room Soundbar", "Living Room Soundbar", DeviceKind.OTHER)
    val barSuggestion = SonvaStartCurves.suggestForDevice(soundbar, catalog) as DeviceCurveSuggestion.StartCurves
    assertEquals(StartCurveKind.EXTERNAL_SPEAKER, barSuggestion.recommended)

    // Unknown headphone -> StartCurveKind.GENERIC_HEADPHONES
    val unknownCan = OutputDevice("WIRED:Unknown Studio 9999", "Unknown Studio 9999", DeviceKind.WIRED)
    val canSuggestion = SonvaStartCurves.suggestForDevice(unknownCan, catalog) as DeviceCurveSuggestion.StartCurves
    assertEquals(StartCurveKind.GENERIC_HEADPHONES, canSuggestion.recommended)
  }

  @Test
  fun `AutoApply manages accept dismiss ask-again saves dirty outgoing profile and skips redundant applies`() = runTest(UnconfinedTestDispatcher()) {
    val repo = newRepo("auto_apply")
    val catalog = SonvaHeadphoneCatalog.loadFromAssets(context)
    val appliedEvents = mutableListOf<Pair<SoundState, Long?>>()

    val autoApply = SonvaAutoApply(
      repository = repo,
      catalogProvider = { catalog },
      onApplySoundState = { st, id -> appliedEvents += st to id },
    )

    val btDevice = OutputDevice("BLUETOOTH:Sony WH-1000XM4", "Sony WH-1000XM4", DeviceKind.BLUETOOTH)
    val speakerDevice = OutputDevice("SPEAKER:Phone Speaker", "Phone Speaker", DeviceKind.SPEAKER, isDefaultSpeaker = true)

    // 1. First connection offers AutoEq suggestion
    val initial = autoApply.onActiveDeviceChanged(btDevice)
    assertTrue(initial.suggestionDecision is DeviceSuggestionDecision.Offer)

    // 2. Dismiss stops prompting across reconnects until Ask Again
    autoApply.dismissSuggestion(btDevice)
    val afterDismiss = autoApply.onActiveDeviceChanged(btDevice)
    assertTrue(afterDismiss.suggestionDecision is DeviceSuggestionDecision.Suppressed)
    assertEquals(DeviceSuggestionStatus.DISMISSED, (afterDismiss.suggestionDecision as DeviceSuggestionDecision.Suppressed).status)

    // 3. Request suggestion again re-enables Offer
    val askAgain = autoApply.requestSuggestionAgain(btDevice)
    assertTrue(askAgain is DeviceSuggestionDecision.Offer)
    assertEquals(DeviceSuggestionStatus.ASK_AGAIN, (askAgain as DeviceSuggestionDecision.Offer).status)

    // 4. Accept suggestion creates profile, binds to device, marks ACCEPTED, and applies
    val btState = SoundState(eqOn = true, gainsDb = listOf(2f, 1f, 0f, 0f, 0f, 1f, 2f, 2f, 1f, 0f))
    val btProfile = autoApply.acceptSuggestion(btDevice, "Sony XM4", btState).getOrThrow()
    assertEquals(1, appliedEvents.size)
    assertEquals(btProfile.id, appliedEvents.last().second)

    // 5. Create & bind a Speaker profile, then simulate dirty edit on BT profile before switching to Speaker
    val speakerState = StartCurveKind.PHONE_SPEAKER.soundState
    val speakerProfile = repo.createProfile("Phone Speaker", speakerState).getOrThrow()
    repo.bindProfileToDevice(speakerDevice.key, speakerDevice.label, speakerProfile.id)
    // Reload BT profile as active and make an unsaved tweak in working store
    repo.loadProfile(btProfile.id)
    val tweakedBtState = btState.copy(reverb = ReverbRoom.SMALL_ROOM, balance = 0.2f).normalized()
    repo.store.writeWorking(tweakedBtState, btProfile.id)

    // Switch device -> Speaker: must auto-save tweakedBtState into btProfile BEFORE loading speakerProfile!
    val onSpeaker = autoApply.onActiveDeviceChanged(speakerDevice)
    assertEquals(speakerProfile.id, onSpeaker.activeProfile?.id)
    assertEquals(tweakedBtState, repo.getProfileById(btProfile.id)?.state)
    val countAfterSpeakerSwitch = appliedEvents.size

    // 6. Redundant re-evaluation of the exact same active device/profile/state MUST NOT re-apply!
    val redundant = autoApply.onActiveDeviceChanged(speakerDevice)
    assertEquals(countAfterSpeakerSwitch, appliedEvents.size)
    assertEquals(onSpeaker.autoApplyCount, redundant.autoApplyCount)

    // Switch back to BT device -> restores tweakedBtState automatically
    val backToBt = autoApply.onActiveDeviceChanged(btDevice)
    assertNotNull(backToBt.activeProfile)
    assertEquals(btProfile.id, backToBt.activeProfile?.id)
    assertEquals(tweakedBtState, backToBt.activeProfile?.state)
    assertEquals(btProfile.id, appliedEvents.last().second)
    assertEquals(tweakedBtState, appliedEvents.last().first)
  }

  @Test
  fun `DeviceWatcher start and stop handle AudioDeviceCallback cleanly and MediaEngineHolder validates Master Volume`() {
    val watcher = SonvaDeviceWatcher(context)
    watcher.start()
    // Safe idempotent restart/stop without leaking or throwing
    watcher.start()
    watcher.stop()
    watcher.stop()

    // Verify catalog search returns matching models without modifying catalog records
    val catalog = SonvaHeadphoneCatalog.loadFromAssets(context)
    val hd650 = catalog.search("Sennheiser HD 650")
    assertTrue(hd650.isNotEmpty())
    assertEquals(SonvaHeadphoneCatalog.EXPECTED_MODEL_COUNT, catalog.models.size)

    // Verify MediaEngineHolder rejects >180% or <0% and updates processor live for valid values
    assertTrue(runCatching { com.example.playback.MediaEngineHolder.setMasterVolumePercent(181, persist = false) }.isFailure)
    assertTrue(runCatching { com.example.playback.MediaEngineHolder.setMasterVolumePercent(-1, persist = false) }.isFailure)
    com.example.playback.MediaEngineHolder.setMasterVolumePercent(160, persist = false)
    assertEquals(160, com.example.playback.MediaEngineHolder.masterVolumePercent.value)
    assertEquals(160, com.example.playback.MediaEngineHolder.masterVolumeProcessor.currentTargetPercent)
    com.example.playback.MediaEngineHolder.setMasterVolumePercent(100, persist = false)
  }
}
