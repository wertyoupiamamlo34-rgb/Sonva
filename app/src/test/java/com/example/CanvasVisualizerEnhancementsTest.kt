package com.example

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.AppLanguage
import com.example.data.model.AudioTrack
import com.example.data.model.CanvasFrequencyTilt
import com.example.data.model.CanvasRefreshRateMode
import com.example.data.model.CanvasSettings
import com.example.data.model.CanvasSmoothingPreset
import com.example.data.model.PlaybackSnapshot
import com.example.data.model.VisualizerFrame
import com.example.data.model.VisualizerStyle
import com.example.data.pegel.PegelSettingsStore
import com.example.data.pegel.SonvaPegelDatabase
import com.example.data.pegel.SonvaPegelRepository
import com.example.data.preferences.UserPreferencesRepository
import com.example.playback.AndroidVisualizerEngine
import com.example.ui.pegel.profiles.PegelProfilesViewModel
import com.example.ui.pegel.sound.PegelSoundUi
import com.example.ui.sonva.SonvaAudioScreenContent
import com.example.ui.theme.SonvaTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.math.PI
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CanvasVisualizerEnhancementsTest {

  @get:Rule
  val tempFolder = TemporaryFolder()

  @get:Rule
  val composeRule = createComposeRule()

  private lateinit var context: Context
  private lateinit var db: SonvaPegelDatabase
  private lateinit var vmStore: ViewModelStore

  @Before
  fun setUp() {
    context = ApplicationProvider.getApplicationContext()
    db = SonvaPegelDatabase.inMemory(context)
    vmStore = ViewModelStore()
  }

  @After
  fun tearDown() {
    vmStore.clear()
    db.close()
  }

  private fun sineWave(freqHz: Float, sampleRateHz: Int = 44100, count: Int = 1024, amplitude: Float = 0.7f): FloatArray =
    FloatArray(count) { i ->
      (amplitude * sin(2.0 * PI * freqHz * i / sampleRateHz)).toFloat()
    }

  @Test
  fun `refresh rate throttle 30Hz vs 60Hz skips frames accurately and updates telemetry`() {
    val engine = AndroidVisualizerEngine().apply {
      hasPcmPipeline = true
      setActive(true)
    }
    val wave = sineWave(220f)

    // At 60Hz (16ms interval): stepping 20ms apart should process every frame
    engine.updateConfig(CanvasSettings(refreshRateMode = CanvasRefreshRateMode.STANDARD_60HZ))
    var t = 1_000L
    repeat(5) {
      engine.onPcmSamples(wave, 44100, nowMs = t)
      t += 20L
    }
    val snap60 = engine.telemetry.value
    assertEquals(5L, snap60.framesProcessed)
    assertEquals(0L, snap60.framesSkippedThrottle)

    // Switch to ECO 30Hz (33ms interval): stepping 20ms apart will skip alternating frames
    engine.updateConfig(CanvasSettings(refreshRateMode = CanvasRefreshRateMode.ECO_30HZ))
    repeat(6) {
      t += 20L
      engine.onPcmSamples(wave, 44100, nowMs = t)
    }
    val snap30 = engine.telemetry.value
    assertTrue("Expected processed count > 5, got ${snap30.framesProcessed}", snap30.framesProcessed > 5L)
    assertTrue("Expected throttled skips under ECO 30Hz, got ${snap30.framesSkippedThrottle}", snap30.framesSkippedThrottle > 0L)
    assertTrue(snap30.isActive)
    assertTrue(snap30.usingDirectPcm)
  }

  @Test
  fun `frequency tilt profiles and sensitivity amplify target bands measurably`() {
    val bassWave = sineWave(80f, amplitude = 0.6f)
    val trebleWave = sineWave(7500f, amplitude = 0.6f)

    fun captureAvg(tilt: CanvasFrequencyTilt, sensitivity: Float, samples: FloatArray, range: IntRange): Float {
      val eng = AndroidVisualizerEngine().apply {
        hasPcmPipeline = true
        setActive(true)
        updateConfig(
          CanvasSettings(
            smoothing = CanvasSmoothingPreset.SNAPPY,
            sensitivity = sensitivity,
            frequencyTilt = tilt,
            refreshRateMode = CanvasRefreshRateMode.STANDARD_60HZ,
          )
        )
      }
      var frame = VisualizerFrame()
      repeat(4) { i ->
        eng.onPcmSamples(samples, 44100, nowMs = 5_000L + i * 30L)
        frame = eng.frame.value
      }
      return range.map { frame.bins.getOrElse(it) { 0f } }.average().toFloat()
    }

    val neutralBass = captureAvg(CanvasFrequencyTilt.NEUTRAL, 1.0f, bassWave, 0..5)
    val boostedBass = captureAvg(CanvasFrequencyTilt.BASS_FOCUS, 1.5f, bassWave, 0..5)
    assertTrue("BASS_FOCUS + 1.5x should exceed NEUTRAL bass ($boostedBass vs $neutralBass)", boostedBass > neutralBass)

    val neutralTreble = captureAvg(CanvasFrequencyTilt.NEUTRAL, 1.0f, trebleWave, 19..31)
    val airyTreble = captureAvg(CanvasFrequencyTilt.AIRY_TREBLE, 1.4f, trebleWave, 19..31)
    assertTrue("AIRY_TREBLE + 1.4x should exceed NEUTRAL treble ($airyTreble vs $neutralTreble)", airyTreble > neutralTreble)
  }

  @Test
  fun `smoothing presets produce faster drop with SNAPPY than SILKY`() {
    val loud = sineWave(440f, amplitude = 0.75f)
    val silence = FloatArray(1024) { 0f }

    fun measureAfterSilence(preset: CanvasSmoothingPreset): Float {
      val eng = AndroidVisualizerEngine().apply {
        hasPcmPipeline = true
        setActive(true)
        updateConfig(CanvasSettings(smoothing = preset))
      }
      var t = 10_000L
      repeat(4) {
        eng.onPcmSamples(loud, 44100, nowMs = t)
        t += 25L
      }
      eng.onPcmSamples(silence, 44100, nowMs = t + 25L)
      return eng.frame.value.bins.maxOrNull() ?: 0f
    }

    val snappyAfterDrop = measureAfterSilence(CanvasSmoothingPreset.SNAPPY)
    val silkyAfterDrop = measureAfterSilence(CanvasSmoothingPreset.SILKY)
    assertTrue("SILKY should decay slower than SNAPPY ($silkyAfterDrop vs $snappyAfterDrop)", silkyAfterDrop > snappyAfterDrop)
  }

  @Test
  fun `CanvasSettings persists cleanly in UserPreferencesRepository DataStore`() = runTest {
    val file = File(tempFolder.root, "canvas_prefs.preferences_pb")
    val ds = PreferenceDataStoreFactory.create(scope = this, produceFile = { file })
    val repo = UserPreferencesRepository.createForTesting(context, ds)

    val initial = repo.canvasSettingsFlow.first()
    assertEquals(CanvasSettings(), initial)

    val custom = CanvasSettings(
      smoothing = CanvasSmoothingPreset.SILKY,
      sensitivity = 1.45f,
      frequencyTilt = CanvasFrequencyTilt.VOCAL_CLEAR,
      refreshRateMode = CanvasRefreshRateMode.ECO_30HZ,
    )
    repo.saveCanvasSettings(custom)

    val restoredRepo = UserPreferencesRepository.createForTesting(context, ds)
    val restored = restoredRepo.canvasSettingsFlow.first()
    assertEquals(custom.normalized(), restored)
  }

  @Test
  fun `SonvaAudioScreenContent opens CanvasTuningSheet and gates visualizer visibility across tabs and lifecycle`() {
    val store = PegelSettingsStore(
      PreferenceDataStoreFactory.create(produceFile = { File(tempFolder.root, "pegel_settings.preferences_pb") }),
    )
    val pegelRepo = SonvaPegelRepository(db = db, store = store)
    val profilesVm = PegelProfilesViewModel(context.applicationContext as Application, pegelRepo)
    var settingsState by mutableStateOf(CanvasSettings())
    var lifecycleStarted by mutableStateOf(true)
    val visibilityHistory = mutableListOf<Boolean>()

    composeRule.setContent {
      SonvaTheme(language = AppLanguage.EN) {
        SonvaAudioScreenContent(
          language = AppLanguage.EN,
          onSetLanguage = {},
          soundUi = PegelSoundUi(enabled = true),
          playbackState = PlaybackSnapshot(
            currentTrack = AudioTrack(
              id = "t1",
              uri = "content://a/1",
              title = "Track One",
              artist = "Artist One",
              album = "",
              albumId = "",
              albumArtUri = "",
              durationMs = 180_000L,
              displayName = "t1.mp3",
              path = null,
            ),
            playing = true,
          ),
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
          onSetPegelEnabled = {},
          onToggleEq = {},
          onBandGainChange = { _, _ -> },
          onSelectPreset = {},
          onResetEqualizer = {},
          onSaveCustomPreset = { null },
          onDeletePreset = {},
          onMutateSound = {},
          onMasterVolumeChange = {},
          canvasSettings = settingsState,
          isLifecycleStarted = lifecycleStarted,
          onVisualizerVisibilityChanged = { visible -> visibilityHistory.add(visible) },
          onUpdateCanvasSettings = { transform -> settingsState = transform(settingsState).normalized() },
          onResetCanvasSettings = { settingsState = CanvasSettings() },
        )
      }
    }

    composeRule.waitForIdle()
    assertTrue("Visualizer should start visible", visibilityHistory.lastOrNull() == true)

    // Open Canvas tuning bottom sheet via sonva_canvas_tune_btn
    composeRule.onNodeWithTag("sonva_canvas_tune_btn").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("sonva_canvas_tuning_sheet").assertIsDisplayed()

    composeRule.onNodeWithTag("canvas_smoothing_silky").performScrollTo().performClick()
    composeRule.onNodeWithTag("canvas_tilt_bass_focus").performScrollTo().performClick()
    composeRule.onNodeWithTag("canvas_refresh_eco_30hz").performScrollTo().performClick()
    composeRule.waitForIdle()

    assertEquals(CanvasSmoothingPreset.SILKY, settingsState.smoothing)
    assertEquals(CanvasFrequencyTilt.BASS_FOCUS, settingsState.frequencyTilt)
    assertEquals(CanvasRefreshRateMode.ECO_30HZ, settingsState.refreshRateMode)

    composeRule.onNodeWithTag("sonva_canvas_reset_btn").performClick()
    composeRule.waitForIdle()
    assertEquals(CanvasSettings(), settingsState)

    // Dismiss modal sheet cleanly via back or verify tab & lifecycle gating
    composeRule.runOnUiThread { lifecycleStarted = false }
    composeRule.waitForIdle()
    assertFalse("Lifecycle stop must deactivate visualizer visibility", visibilityHistory.last())

    composeRule.runOnUiThread { lifecycleStarted = true }
    composeRule.waitForIdle()
    assertTrue(visibilityHistory.last())
  }
}
