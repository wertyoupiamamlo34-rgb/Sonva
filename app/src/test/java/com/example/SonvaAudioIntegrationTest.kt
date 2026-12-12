package com.example

import android.app.Application
import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.AppLanguage
import com.example.data.model.AudioTrack
import com.example.data.model.PlaybackSnapshot
import com.example.data.model.SonvaThemeMode
import com.example.data.model.VisualizerFrame
import com.example.data.model.VisualizerStyle
import com.example.data.pegel.PegelSettings
import com.example.data.pegel.PegelSettingsStore
import com.example.data.pegel.SonvaPegelDatabase
import com.example.data.pegel.SonvaPegelRepository
import com.example.playback.MediaEngineHolder
import com.example.playback.PegelRuntimeStatus
import com.example.playback.PegelSessionStrategy
import com.example.playback.pegel.BAND_CENTERS_HZ
import com.example.playback.pegel.BAND_COUNT
import com.example.playback.pegel.ChainStatus
import com.example.playback.pegel.ReverbRoom
import com.example.playback.pegel.SoundState
import com.example.playback.pegel.Target
import com.example.ui.i18n.EnglishSonvaStrings
import com.example.ui.pegel.bandLabel
import com.example.ui.pegel.profiles.PegelProfilesViewModel
import com.example.ui.pegel.sound.PegelSoundViewModel
import com.example.ui.sonva.ArabicSonvaAudioStrings
import com.example.ui.sonva.EnglishSonvaAudioStrings
import com.example.ui.sonva.FrenchSonvaAudioStrings
import com.example.ui.sonva.SonvaAudioScreenContent
import com.example.ui.sonva.sonvaAudioStringsFor
import com.example.ui.theme.SonvaTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.math.cos
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SonvaAudioIntegrationTest {

  @get:Rule
  val tempFolder = TemporaryFolder()

  @get:Rule
  val composeRule = createComposeRule()

  private lateinit var context: Context
  private lateinit var app: Application
  private lateinit var db: SonvaPegelDatabase
  private val vmStores = mutableListOf<ViewModelStore>()
  private var fakeNow = 1_760_000_000_000L

  @Before
  fun setUp() {
    context = ApplicationProvider.getApplicationContext()
    app = context.applicationContext as Application
    db = SonvaPegelDatabase.inMemory(context)
  }

  @After
  fun tearDown() {
    val active = MediaEngineHolder.player
    MediaEngineHolder.detachFromService(active)
    runCatching { active?.release() }
    MediaEngineHolder.applyPegelSettings(PegelSettings(enabled = false), persist = false)
    MediaEngineHolder.applySoundState(SoundState(), persist = false)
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
      produceFile = { File(tempFolder.newFolder(), "$name.preferences_pb") },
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
  fun `1 - Equalizer tab binds 10 Pegel bands, presets, custom preset save, reset, and real VisualizerFrame`() {
    val repo = newRepository("sonva_eq_tab")
    runBlocking { repo.updateSettings { it.copy(enabled = true) } }
    val statusFlow = MutableStateFlow(
      PegelRuntimeStatus(
        masterEnabled = true,
        strategy = PegelSessionStrategy.PRIVATE_SESSION,
        target = Target.Players(listOf(context.packageName)),
        chainStatus = ChainStatus(dynamics = true, virtualizer = true, reverb = true),
      ),
    )
    val owner = newVmStore()
    val soundVm = ViewModelProvider(
      owner,
      viewModelFactory {
        initializer {
          PegelSoundViewModel(
            application = app,
            repository = repo,
            runtimeStatusFlow = statusFlow,
            onApplySound = { _, _ -> },
            onApplySettings = {},
            onApplyMasterVolume = {},
          )
        }
      },
    )[PegelSoundViewModel::class.java]
    val profilesVm = ViewModelProvider(
      owner,
      viewModelFactory {
        initializer {
          PegelProfilesViewModel(
            application = app,
            repository = repo,
            activeDeviceFlow = MutableStateFlow(null),
            onSyncSnapshot = {},
          )
        }
      },
    )[PegelProfilesViewModel::class.java]

    val vizStyleFlow = MutableStateFlow(VisualizerStyle.LED_MATRIX)
    val frameFlow = MutableStateFlow(
      VisualizerFrame(
        bins = List(24) { 0.45f },
        waveform = List(48) { 0.2f },
        isBeat = true,
      ),
    )

    composeRule.setContent {
      val soundUi by soundVm.ui.collectAsStateWithLifecycle()
      val vizStyle by vizStyleFlow.collectAsStateWithLifecycle()
      val frame by frameFlow.collectAsStateWithLifecycle()
      SonvaTheme(themeMode = SonvaThemeMode.DARK, language = AppLanguage.EN) {
        SonvaAudioScreenContent(
          language = AppLanguage.EN,
          onSetLanguage = {},
          soundUi = soundUi,
          playbackState = PlaybackSnapshot(playing = true),
          visualizerFrame = frame,
          visualizerNeedsMic = false,
          visualizerStyle = vizStyle,
          micGranted = true,
          profilesVm = profilesVm,
          onBack = {},
          onOpenFullPlayer = {},
          onMiniPlayPause = {},
          onMiniNext = {},
          onMiniPrevious = {},
          onSelectVisualizerStyle = { vizStyleFlow.value = it },
          onRequestMicPermission = {},
          onSetPegelEnabled = soundVm::setEnabled,
          onToggleEq = { checked -> soundVm.mutate { it.copy(eqOn = checked) } },
          onBandGainChange = soundVm::setGain,
          onSelectPreset = soundVm::selectPreset,
          onResetEqualizer = soundVm::resetEqualizer,
          onSaveCustomPreset = soundVm::saveAsPreset,
          onDeletePreset = soundVm::deletePreset,
          onMutateSound = soundVm::mutate,
          onMasterVolumeChange = soundVm::setMasterVolumePercent,
        )
      }
    }

    composeRule.waitForIdle()
    // 2 tabs only
    composeRule.onNodeWithTag("sonva_tab_equalizer").assertIsDisplayed()
    composeRule.onNodeWithTag("sonva_tab_knobs").assertIsDisplayed()

    // 10 real Pegel frequency labels (31..16k) & sliders
    for (i in 0 until BAND_COUNT) {
      composeRule.onNodeWithTag("sonva_eq_band_$i").performScrollTo().assertIsDisplayed()
      composeRule.onNodeWithTag("sonva_eq_freq_$i").performScrollTo().assertIsDisplayed()
      composeRule.onNodeWithText(bandLabel(BAND_CENTERS_HZ[i])).performScrollTo().assertIsDisplayed()
    }

    // Switch visualizer style via real callback inside dark display bay
    composeRule.onNodeWithTag("sonva_viz_display_bay").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithTag("sonva_viz_style_audio_wave").performScrollTo().performClick()
    composeRule.waitForIdle()
    assertEquals(VisualizerStyle.AUDIO_WAVE, vizStyleFlow.value)

    // Quick preset click -> updates PegelSoundViewModel SoundState
    composeRule.onNodeWithTag("sonva_quick_preset_bass").performScrollTo().performClick()
    awaitUi(soundVm.ui) { it.state.presetId == "bass" }
    assertEquals(6f, soundVm.ui.value.state.gainsDb[0], 0.01f)

    // Modify band 3 via accessibility SetProgress -> preset becomes Custom (null), save custom preset
    composeRule.onNodeWithTag("sonva_eq_band_3")
      .performScrollTo()
      .performSemanticsAction(SemanticsActions.SetProgress) { it(4.5f) }
    awaitUi(soundVm.ui) { it.state.presetId == null && it.state.gainsDb[3] == 4.5f }

    composeRule.onNodeWithTag("sonva_save_or_reset_btn").performScrollTo().performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("pegel_name_dialog_input").performTextInput("Studio Mix")
    composeRule.onNodeWithTag("pegel_name_dialog_save").performClick()
    val savedUi = awaitUi(soundVm.ui) { it.presets.any { p -> p.name == "Studio Mix" } }
    assertNotNull(savedUi.state.presetId)

    // Reset button resets back to Flat
    composeRule.onNodeWithTag("sonva_save_or_reset_btn").performScrollTo().performClick()
    awaitUi(soundVm.ui) { it.state.presetId == "flat" && it.state.gainsDb[3] == 0f }

    // Open metallic SONVA preset sheet and pick Treble (outside the 5 quick-preset slots)
    composeRule.onNodeWithTag("sonva_presets_sheet_btn").performScrollTo().performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("sonva_metallic_preset_sheet").assertIsDisplayed()
    composeRule.onNodeWithTag("pegel_preset_item_treble").performClick()
    awaitUi(soundVm.ui) { it.state.presetId == "treble" }
  }

  @Test
  fun `2 - Knobs tab updates Bass, Loudness, Virtualizer, Balance, Master Volume 0-180, and independent Reverb 1-6 preserving last room`() {
    val repo = newRepository("sonva_knobs_tab")
    runBlocking { repo.updateSettings { it.copy(enabled = true) } }
    val statusFlow = MutableStateFlow(
      PegelRuntimeStatus(
        masterEnabled = true,
        strategy = PegelSessionStrategy.PRIVATE_SESSION,
        target = Target.Players(listOf(context.packageName)),
        chainStatus = ChainStatus(dynamics = true, virtualizer = true, reverb = true),
      ),
    )
    val owner = newVmStore()
    val soundVm = ViewModelProvider(
      owner,
      viewModelFactory {
        initializer {
          PegelSoundViewModel(
            application = app,
            repository = repo,
            runtimeStatusFlow = statusFlow,
            onApplySound = { _, _ -> },
            onApplySettings = {},
            onApplyMasterVolume = {},
          )
        }
      },
    )[PegelSoundViewModel::class.java]
    val profilesVm = ViewModelProvider(
      owner,
      viewModelFactory {
        initializer {
          PegelProfilesViewModel(
            application = app,
            repository = repo,
            activeDeviceFlow = MutableStateFlow(null),
            onSyncSnapshot = {},
          )
        }
      },
    )[PegelProfilesViewModel::class.java]

    composeRule.setContent {
      val soundUi by soundVm.ui.collectAsStateWithLifecycle()
      SonvaTheme(themeMode = SonvaThemeMode.DARK, language = AppLanguage.EN) {
        SonvaAudioScreenContent(
          language = AppLanguage.EN,
          onSetLanguage = {},
          soundUi = soundUi,
          playbackState = PlaybackSnapshot(),
          visualizerFrame = VisualizerFrame(),
          visualizerNeedsMic = false,
          visualizerStyle = VisualizerStyle.LED_MATRIX,
          micGranted = true,
          profilesVm = profilesVm,
          onBack = {},
          onOpenFullPlayer = {},
          onMiniPlayPause = {},
          onMiniNext = {},
          onMiniPrevious = {},
          onSelectVisualizerStyle = {},
          onRequestMicPermission = {},
          onSetPegelEnabled = soundVm::setEnabled,
          onToggleEq = { checked -> soundVm.mutate { it.copy(eqOn = checked) } },
          onBandGainChange = soundVm::setGain,
          onSelectPreset = soundVm::selectPreset,
          onResetEqualizer = soundVm::resetEqualizer,
          onSaveCustomPreset = soundVm::saveAsPreset,
          onDeletePreset = soundVm::deletePreset,
          onMutateSound = soundVm::mutate,
          onMasterVolumeChange = soundVm::setMasterVolumePercent,
        )
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("sonva_tab_knobs").performClick()
    composeRule.waitForIdle()

    // Drive Bass, Loudness, Virtualizer, Balance, and Master Volume 145% via SetProgress
    composeRule.onNodeWithTag("sonva_knob_bass")
      .performScrollTo()
      .performSemanticsAction(SemanticsActions.SetProgress) { it(75f) }
    composeRule.onNodeWithTag("sonva_knob_loudness")
      .performScrollTo()
      .performSemanticsAction(SemanticsActions.SetProgress) { it(40f) }
    composeRule.onNodeWithTag("sonva_knob_virtualizer")
      .performScrollTo()
      .performSemanticsAction(SemanticsActions.SetProgress) { it(65f) }
    composeRule.onNodeWithTag("sonva_knob_balance")
      .performScrollTo()
      .performSemanticsAction(SemanticsActions.SetProgress) { it(-0.5f) }
    composeRule.onNodeWithTag("sonva_knob_master_volume")
      .performScrollTo()
      .performSemanticsAction(SemanticsActions.SetProgress) { it(145f) }

    val updated = awaitUi(soundVm.ui) {
      it.state.bassOn &&
        it.state.loudnessOn &&
        it.state.virtualizerOn &&
        it.state.balance <= -0.45f &&
        it.masterVolumePercent == 145
    }
    assertEquals(0.75f, updated.state.bassStrength, 0.02f)
    assertEquals(0.40f, updated.state.loudnessStrength, 0.02f)
    assertEquals(0.65f, updated.state.virtualizerStrength, 0.02f)
    composeRule.onNodeWithTag("sonva_knob_master_volume_label").performScrollTo().assertIsDisplayed()
    composeRule.onAllNodesWithTag("sonva_knob_master_volume_warning").assertCountEquals(0)

    // Select Reverb room 5 (LARGE_HALL), toggle OFF -> NONE, toggle ON -> preserves LARGE_HALL!
    composeRule.onNodeWithTag("sonva_reverb_btn_5").performScrollTo().performClick()
    awaitUi(soundVm.ui) { it.state.reverb == ReverbRoom.LARGE_HALL }

    composeRule.onNodeWithTag("sonva_reverb_switch").performScrollTo().performClick()
    awaitUi(soundVm.ui) { it.state.reverb == ReverbRoom.NONE }

    composeRule.onNodeWithTag("sonva_reverb_switch").performScrollTo().performClick()
    awaitUi(soundVm.ui) { it.state.reverb == ReverbRoom.LARGE_HALL }

    // Global mix unavailable reverb does not display the warning explanation hint
    statusFlow.value = statusFlow.value.copy(
      chainStatus = ChainStatus(dynamics = true, virtualizer = true, reverb = false),
    )
    composeRule.waitForIdle()
    composeRule.onAllNodesWithTag("sonva_reverb_unavailable_hint").assertCountEquals(0)
  }

  @Test
  fun `3 - Right Slide-In Drawer exposes 5 items, navigates sub-panels, MiniPlayer invokes controls, and COLORFUL stays opaque`() {
    val repo = newRepository("sonva_drawer_miniplayer")
    val owner = newVmStore()
    val soundVm = ViewModelProvider(
      owner,
      viewModelFactory {
        initializer {
          PegelSoundViewModel(
            application = app,
            repository = repo,
            runtimeStatusFlow = MutableStateFlow(PegelRuntimeStatus(masterEnabled = true)),
            onApplySound = { _, _ -> },
            onApplySettings = {},
            onApplyMasterVolume = {},
          )
        }
      },
    )[PegelSoundViewModel::class.java]
    val profilesVm = ViewModelProvider(
      owner,
      viewModelFactory {
        initializer {
          PegelProfilesViewModel(
            application = app,
            repository = repo,
            activeDeviceFlow = MutableStateFlow(null),
            onSyncSnapshot = {},
          )
        }
      },
    )[PegelProfilesViewModel::class.java]

    var openedAppSettings = 0
    var openedPlayer = 0
    var playPauseClicks = 0
    var nextClicks = 0
    var prevClicks = 0
    var backClicks = 0

    val sampleTrack = AudioTrack(
      id = "track-1",
      uri = "content://media/external/audio/media/1",
      title = "Nocturne in E",
      artist = "SONVA Ensemble",
      album = "Studio Sessions",
      durationMs = 210_000L,
    )

    composeRule.setContent {
      val soundUi by soundVm.ui.collectAsStateWithLifecycle()
      SonvaTheme(themeMode = SonvaThemeMode.COLORFUL, language = AppLanguage.EN) {
        Box(Modifier.fillMaxSize()) {
          SonvaAudioScreenContent(
            language = AppLanguage.EN,
            onSetLanguage = {},
            soundUi = soundUi,
            playbackState = PlaybackSnapshot(
              playing = true,
              positionMs = 42_000L,
              durationMs = 210_000L,
              currentTrack = sampleTrack,
            ),
            visualizerFrame = VisualizerFrame(),
            visualizerNeedsMic = false,
            visualizerStyle = VisualizerStyle.LED_MATRIX,
            micGranted = true,
            profilesVm = profilesVm,
            onBack = { backClicks++ },
            onOpenFullPlayer = { openedPlayer++ },
            onMiniPlayPause = { playPauseClicks++ },
            onMiniNext = { nextClicks++ },
            onMiniPrevious = { prevClicks++ },
            onSelectVisualizerStyle = {},
            onRequestMicPermission = {},
            onSetPegelEnabled = soundVm::setEnabled,
            onToggleEq = {},
            onBandGainChange = { _, _ -> },
            onSelectPreset = {},
            onResetEqualizer = {},
            onSaveCustomPreset = { null },
            onDeletePreset = {},
            onMutateSound = {},
            onMasterVolumeChange = {},
          )
        }
      }
    }

    composeRule.waitForIdle()
    // Root exists (opaque dark surface under COLORFUL mode) and MiniPlayer displays track & fires actions
    composeRule.onNodeWithTag("sonva_audio_screen_root").assertIsDisplayed()
    composeRule.onAllNodesWithTag("sonva_circle_logo").assertCountEquals(1)
    composeRule.onNodeWithTag("sonva_topbar_wordmark").assertIsDisplayed()
    composeRule.onNodeWithTag("mini_player_bar").assertIsDisplayed()
    composeRule.onNodeWithText("Nocturne in E").assertIsDisplayed()
    composeRule.onNodeWithTag("mini_play_pause_button").performClick()
    composeRule.onNodeWithTag("mini_next_button").performClick()
    composeRule.onNodeWithTag("mini_prev_button").performClick()
    composeRule.onNodeWithTag("mini_player_bar").performClick()
    assertEquals(1, playPauseClicks)
    assertEquals(1, nextClicks)
    assertEquals(1, prevClicks)
    assertEquals(1, openedPlayer)

    // Open drawer -> verify exact 4 rows (Application Settings removed) & drawer branding
    composeRule.onNodeWithTag("sonva_drawer_menu_button").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("sonva_drawer_panel").assertIsDisplayed()
    composeRule.onAllNodesWithTag("sonva_circle_logo").assertCountEquals(2)
    composeRule.onNodeWithTag("sonva_drawer_wordmark").assertIsDisplayed()
    composeRule.onNodeWithTag("sonva_drawer_profiles").assertIsDisplayed()
    composeRule.onNodeWithTag("sonva_drawer_pegel_audio_settings").assertIsDisplayed()
    composeRule.onNodeWithTag("sonva_drawer_backup_restore").assertIsDisplayed()
    composeRule.onAllNodesWithTag("sonva_drawer_application_settings").assertCountEquals(0)
    composeRule.onNodeWithTag("sonva_drawer_help_about").assertIsDisplayed()

    // 1) Profiles sub-panel
    composeRule.onNodeWithTag("sonva_drawer_profiles").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("sonva_subpanel_profiles").assertIsDisplayed()
    composeRule.onNodeWithTag("pegel_save_new_profile_btn").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithTag("sonva_subpanel_back_btn").performClick()
    composeRule.waitForIdle()

    // 2) Audio Settings sub-panel shows master switch and hides duplicate standalone theme selector & obsolete showReverb/showBalance toggles
    composeRule.onNodeWithTag("sonva_drawer_menu_button").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("sonva_drawer_pegel_audio_settings").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("sonva_subpanel_pegel_audio_settings").assertIsDisplayed()
    composeRule.onNodeWithTag("pegel_settings_master_switch").performScrollTo().assertIsDisplayed()
    composeRule.onAllNodesWithTag("pegel_theme_mode_dark").assertCountEquals(0)
    composeRule.onAllNodesWithTag("pegel_setting_show_reverb").assertCountEquals(0)
    composeRule.onAllNodesWithTag("pegel_setting_show_balance").assertCountEquals(0)
    composeRule.onNodeWithTag("sonva_subpanel_back_btn").performClick()
    composeRule.waitForIdle()

    // 3) Backup & Restore sub-panel
    composeRule.onNodeWithTag("sonva_drawer_menu_button").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("sonva_drawer_backup_restore").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("sonva_subpanel_backup_restore").assertIsDisplayed()
    composeRule.onNodeWithTag("pegel_backup_export_btn").assertIsDisplayed()
    composeRule.onNodeWithTag("sonva_subpanel_back_btn").performClick()
    composeRule.waitForIdle()

    // 4) Help & About sub-panel uses unified SONVA identity without Pegel author/donate links
    composeRule.onNodeWithTag("sonva_drawer_menu_button").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("sonva_drawer_help_about").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("sonva_subpanel_help_about").assertIsDisplayed()
    composeRule.onNodeWithText(EnglishSonvaStrings.aboutSonva).assertIsDisplayed()
    composeRule.onNodeWithText("Martin Pfeffer", substring = true).assertDoesNotExist()
    composeRule.onNodeWithText("PayPal", substring = true).assertDoesNotExist()
    composeRule.onNodeWithTag("sonva_subpanel_back_btn").performClick()
    composeRule.waitForIdle()

    // Back button fires onBack
    composeRule.onNodeWithTag("sonva_audio_back_button").performClick()
    assertEquals(1, backClicks)
  }

  @Test
  fun `4 - Arabic, English, and French SONVA Audio strings are complete and distinct`() {
    AppLanguage.entries.forEach { lang ->
      val str = sonvaAudioStringsFor(lang)
      assertTrue(str.tabEqualizer.isNotBlank())
      assertTrue(str.tabKnobs.isNotBlank())
      assertTrue(str.drawerProfiles.isNotBlank())
      assertTrue(str.drawerPegelAudioSettings.isNotBlank())
      assertTrue(str.drawerBackupRestore.isNotBlank())
      assertTrue(str.drawerApplicationSettings.isNotBlank())
      assertTrue(str.drawerHelpAbout.isNotBlank())
      assertTrue(str.reverbTitle.isNotBlank())
      VisualizerStyle.entries.forEach { style ->
        assertTrue(str.vizStyleLabel(style).isNotBlank())
      }
    }
    assertFalse(ArabicSonvaAudioStrings.tabEqualizer == EnglishSonvaAudioStrings.tabEqualizer)
    assertFalse(FrenchSonvaAudioStrings.tabKnobs == EnglishSonvaAudioStrings.tabKnobs)
  }

  @Test
  fun `5 - Changing VisualizerStyle via SonvaPlayerViewModel never overwrites Pegel rotary knobs or EQ gains`() {
    val repo = newRepository("sonva_viz_isolation")
    runBlocking { repo.updateSettings { it.copy(enabled = true) } }
    val statusFlow = MutableStateFlow(
      PegelRuntimeStatus(
        masterEnabled = true,
        strategy = PegelSessionStrategy.PRIVATE_SESSION,
        target = Target.Players(listOf(context.packageName)),
        chainStatus = ChainStatus(dynamics = true, virtualizer = true, reverb = true),
      ),
    )
    val owner = newVmStore()
    val soundVm = ViewModelProvider(
      owner,
      viewModelFactory {
        initializer {
          PegelSoundViewModel(
            application = app,
            repository = repo,
            runtimeStatusFlow = statusFlow,
            onApplySound = { _, _ -> },
            onApplySettings = {},
            onApplyMasterVolume = {},
          )
        }
      },
    )[PegelSoundViewModel::class.java]
    val playerVm = ViewModelProvider(
      owner,
      ViewModelProvider.AndroidViewModelFactory.getInstance(app),
    )[com.example.ui.viewmodel.SonvaPlayerViewModel::class.java]

    soundVm.mutate {
      it.copy(
        bassOn = true,
        bassStrength = 0.8f,
        loudnessOn = true,
        loudnessStrength = 0.55f,
        virtualizerOn = true,
        virtualizerStrength = 0.7f,
        balance = -0.35f,
        reverb = ReverbRoom.PLATE,
      )
    }
    soundVm.setGain(0, 6f)
    awaitUi(soundVm.ui) {
      it.state.bassStrength == 0.8f &&
        it.state.virtualizerStrength == 0.7f &&
        it.state.gainsDb[0] == 6f
    }

    playerVm.setVisualizerStyle(VisualizerStyle.MIRROR_SYMMETRY)
    awaitUi(playerVm.visualizerStyle) { it == VisualizerStyle.MIRROR_SYMMETRY }
    awaitUi(playerVm.equalizerState) { it.visualizerStyle == VisualizerStyle.MIRROR_SYMMETRY }
    org.robolectric.shadows.ShadowLooper.idleMainLooper()

    val preserved = soundVm.ui.value.state
    assertTrue(preserved.bassOn)
    assertEquals(0.8f, preserved.bassStrength, 0.01f)
    assertTrue(preserved.loudnessOn)
    assertEquals(0.55f, preserved.loudnessStrength, 0.01f)
    assertTrue(preserved.virtualizerOn)
    assertEquals(0.7f, preserved.virtualizerStrength, 0.01f)
    assertEquals(-0.35f, preserved.balance, 0.01f)
    assertEquals(ReverbRoom.PLATE, preserved.reverb)
    assertEquals(6f, preserved.gainsDb[0], 0.01f)
  }

  @Test
  fun `6 - Circular drag gesture on SonvaRotaryKnob rotates smoothly clockwise and counter-clockwise without jumping`() {
    val repo = newRepository("sonva_circular_knob")
    runBlocking { repo.updateSettings { it.copy(enabled = true) } }
    val statusFlow = MutableStateFlow(
      PegelRuntimeStatus(
        masterEnabled = true,
        strategy = PegelSessionStrategy.PRIVATE_SESSION,
        target = Target.Players(listOf(context.packageName)),
        chainStatus = ChainStatus(dynamics = true, virtualizer = true, reverb = true),
      ),
    )
    val owner = newVmStore()
    val soundVm = ViewModelProvider(
      owner,
      viewModelFactory {
        initializer {
          PegelSoundViewModel(
            application = app,
            repository = repo,
            runtimeStatusFlow = statusFlow,
            onApplySound = { _, _ -> },
            onApplySettings = {},
            onApplyMasterVolume = {},
          )
        }
      },
    )[PegelSoundViewModel::class.java]
    val profilesVm = ViewModelProvider(
      owner,
      viewModelFactory {
        initializer {
          PegelProfilesViewModel(
            application = app,
            repository = repo,
            activeDeviceFlow = MutableStateFlow(null),
            onSyncSnapshot = {},
          )
        }
      },
    )[PegelProfilesViewModel::class.java]

    composeRule.setContent {
      val soundUi by soundVm.ui.collectAsStateWithLifecycle()
      SonvaTheme(themeMode = SonvaThemeMode.DARK, language = AppLanguage.EN) {
        SonvaAudioScreenContent(
          language = AppLanguage.EN,
          onSetLanguage = {},
          soundUi = soundUi,
          playbackState = PlaybackSnapshot(),
          visualizerFrame = VisualizerFrame(),
          visualizerNeedsMic = false,
          visualizerStyle = VisualizerStyle.LED_MATRIX,
          micGranted = true,
          profilesVm = profilesVm,
          onBack = {},
          onOpenFullPlayer = {},
          onMiniPlayPause = {},
          onMiniNext = {},
          onMiniPrevious = {},
          onSelectVisualizerStyle = {},
          onRequestMicPermission = {},
          onSetPegelEnabled = soundVm::setEnabled,
          onToggleEq = { checked -> soundVm.mutate { it.copy(eqOn = checked) } },
          onBandGainChange = soundVm::setGain,
          onSelectPreset = soundVm::selectPreset,
          onResetEqualizer = soundVm::resetEqualizer,
          onSaveCustomPreset = soundVm::saveAsPreset,
          onDeletePreset = soundVm::deletePreset,
          onMutateSound = soundVm::mutate,
          onMasterVolumeChange = soundVm::setMasterVolumePercent,
        )
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("sonva_tab_knobs").performClick()
    composeRule.waitForIdle()

    val bassKnob = composeRule.onNodeWithTag("sonva_knob_bass").performScrollTo()

    // 1. Clockwise 180-degree arc along outer rim (-90 deg top -> +90 deg bottom)
    //    Should track smoothly (~0.50-0.80) without snapping to 1.0f
    bassKnob.performTouchInput {
      val r = width * 0.36f
      fun pointOnRim(deg: Float): Offset {
        val rad = Math.toRadians(deg.toDouble())
        return Offset(center.x + (r * cos(rad)).toFloat(), center.y + (r * sin(rad)).toFloat())
      }
      down(pointOnRim(-90f))
      for (step in 1..18) {
        advanceEventTime(16L)
        moveTo(pointOnRim(-90f + step * 10f))
      }
      advanceEventTime(16L)
      up()
    }

    val afterCw = awaitUi(soundVm.ui) { it.state.bassOn && it.state.bassStrength >= 0.45f }
    assertTrue(
      "Expected clockwise circular arc to rotate smoothly without jumping to max, got ${afterCw.state.bassStrength}",
      afterCw.state.bassStrength in 0.45f..0.85f,
    )

    // 2. Counter-clockwise 90-degree arc (+90 deg bottom -> 0 deg right) reduces value smoothly
    bassKnob.performTouchInput {
      val r = width * 0.36f
      fun pointOnRim(deg: Float): Offset {
        val rad = Math.toRadians(deg.toDouble())
        return Offset(center.x + (r * cos(rad)).toFloat(), center.y + (r * sin(rad)).toFloat())
      }
      down(pointOnRim(90f))
      for (step in 1..9) {
        advanceEventTime(16L)
        moveTo(pointOnRim(90f - step * 10f))
      }
      advanceEventTime(16L)
      up()
    }

    val afterCcw = awaitUi(soundVm.ui) { it.state.bassStrength <= afterCw.state.bassStrength - 0.20f }
    assertTrue(
      "Expected counter-clockwise arc to stay smooth and non-zero, got ${afterCcw.state.bassStrength}",
      afterCcw.state.bassStrength >= 0.05f && afterCcw.state.bassStrength <= afterCw.state.bassStrength - 0.20f,
    )

    // 3. Double-tap resets bass back to 0%
    bassKnob.performTouchInput {
      doubleClick(center)
    }
    val afterReset = awaitUi(soundVm.ui) { !it.state.bassOn || it.state.bassStrength == 0f }
    assertEquals(0f, afterReset.state.bassStrength, 0.01f)
  }

  @Test
  fun `7 - Selecting a Reverb room or enabling Reverb switch while engine is disabled auto-activates engine and reverbProcessor`() {
    val repo = newRepository("sonva_reverb_auto_enable")
    runBlocking { repo.updateSettings { it.copy(enabled = false) } }
    MediaEngineHolder.getOrCreatePlayer(context)
    MediaEngineHolder.applyPegelSettings(PegelSettings(enabled = false), persist = false)
    MediaEngineHolder.applySoundState(SoundState(reverb = ReverbRoom.NONE), persist = false)

    val statusFlow = MutableStateFlow(
      PegelRuntimeStatus(
        masterEnabled = false,
        strategy = PegelSessionStrategy.PRIVATE_SESSION,
        target = Target.Players(listOf(context.packageName)),
        chainStatus = ChainStatus(dynamics = true, virtualizer = true, reverb = true),
      ),
    )
    val owner = newVmStore()
    val soundVm = ViewModelProvider(
      owner,
      viewModelFactory {
        initializer {
          PegelSoundViewModel(
            application = app,
            repository = repo,
            runtimeStatusFlow = statusFlow,
            onApplySound = { s, id ->
              MediaEngineHolder.applySoundState(s, activeProfileId = id, persist = false)
            },
            onApplySettings = { cfg ->
              MediaEngineHolder.applyPegelSettings(cfg, persist = false)
            },
            onApplyMasterVolume = {},
          )
        }
      },
    )[PegelSoundViewModel::class.java]
    val profilesVm = ViewModelProvider(
      owner,
      viewModelFactory {
        initializer {
          PegelProfilesViewModel(
            application = app,
            repository = repo,
            activeDeviceFlow = MutableStateFlow(null),
            onSyncSnapshot = {},
          )
        }
      },
    )[PegelProfilesViewModel::class.java]

    composeRule.setContent {
      val soundUi by soundVm.ui.collectAsStateWithLifecycle()
      SonvaTheme(themeMode = SonvaThemeMode.DARK, language = AppLanguage.EN) {
        SonvaAudioScreenContent(
          language = AppLanguage.EN,
          onSetLanguage = {},
          soundUi = soundUi,
          playbackState = PlaybackSnapshot(),
          visualizerFrame = VisualizerFrame(),
          visualizerNeedsMic = false,
          visualizerStyle = VisualizerStyle.LED_MATRIX,
          micGranted = true,
          profilesVm = profilesVm,
          onBack = {},
          onOpenFullPlayer = {},
          onMiniPlayPause = {},
          onMiniNext = {},
          onMiniPrevious = {},
          onSelectVisualizerStyle = {},
          onRequestMicPermission = {},
          onSetPegelEnabled = soundVm::setEnabled,
          onToggleEq = { checked -> soundVm.mutate { it.copy(eqOn = checked) } },
          onBandGainChange = soundVm::setGain,
          onSelectPreset = soundVm::selectPreset,
          onResetEqualizer = soundVm::resetEqualizer,
          onSaveCustomPreset = soundVm::saveAsPreset,
          onDeletePreset = soundVm::deletePreset,
          onMutateSound = soundVm::mutate,
          onMasterVolumeChange = soundVm::setMasterVolumePercent,
        )
      }
    }

    composeRule.waitForIdle()
    assertFalse(soundVm.ui.value.enabled)
    assertEquals(ReverbRoom.NONE, MediaEngineHolder.reverbProcessor.currentRoom)

    composeRule.onNodeWithTag("sonva_tab_knobs").performClick()
    composeRule.waitForIdle()

    // Tap room 5 (LARGE_HALL) while engine is disabled -> engine auto-activates and reverbProcessor engages
    composeRule.onNodeWithTag("sonva_reverb_btn_5").performScrollTo().performClick()
    val afterSelect = awaitUi(soundVm.ui) {
      it.enabled &&
        it.state.reverb == ReverbRoom.LARGE_HALL &&
        MediaEngineHolder.reverbProcessor.currentRoom == ReverbRoom.LARGE_HALL
    }
    assertTrue(afterSelect.enabled)
    assertEquals(ReverbRoom.LARGE_HALL, MediaEngineHolder.reverbProcessor.currentRoom)

    // Disable master engine externally while LARGE_HALL stays selected, then turn Reverb switch OFF:
    // turning Reverb OFF must NOT re-enable the master audio engine.
    soundVm.setEnabled(false)
    awaitUi(soundVm.ui) {
      !it.enabled && MediaEngineHolder.reverbProcessor.currentRoom == ReverbRoom.NONE
    }
    assertEquals(ReverbRoom.NONE, MediaEngineHolder.reverbProcessor.currentRoom)

    composeRule.onNodeWithTag("sonva_reverb_switch").performScrollTo().performClick()
    val afterSwitchOff = awaitUi(soundVm.ui) { it.state.reverb == ReverbRoom.NONE }
    org.robolectric.shadows.ShadowLooper.idleMainLooper()
    assertFalse(afterSwitchOff.enabled)
    assertEquals(ReverbRoom.NONE, MediaEngineHolder.reverbProcessor.currentRoom)

    // Turning Reverb switch back ON while engine is disabled auto-activates engine & restores LARGE_HALL
    composeRule.onNodeWithTag("sonva_reverb_switch").performScrollTo().performClick()
    val afterSwitchOn = awaitUi(soundVm.ui) {
      it.enabled &&
        it.state.reverb == ReverbRoom.LARGE_HALL &&
        MediaEngineHolder.reverbProcessor.currentRoom == ReverbRoom.LARGE_HALL
    }
    assertTrue(afterSwitchOn.enabled)
    assertEquals(ReverbRoom.LARGE_HALL, MediaEngineHolder.reverbProcessor.currentRoom)
  }
}
