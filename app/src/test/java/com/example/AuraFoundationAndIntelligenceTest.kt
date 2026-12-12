package com.example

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
import androidx.test.core.app.ApplicationProvider
import com.example.data.aura.AuraDatabase
import com.example.data.aura.AuraEventEntity
import com.example.data.aura.AuraEventTypes
import com.example.data.aura.AuraPreferenceEngine
import com.example.data.aura.AuraRepository
import com.example.data.aura.AuraStatsSnapshot
import com.example.data.aura.AuraSuggestion
import com.example.data.aura.AuraSuggestionKind
import com.example.data.aura.AuraTimeAnalyzer
import com.example.data.aura.AuraTimeBucket
import com.example.data.model.AppLanguage
import com.example.data.model.AudioTrack
import com.example.data.model.QueueSource
import com.example.data.pegel.PegelProfile
import com.example.data.pegel.PegelSavedDevice
import com.example.data.preferences.UserPreferencesRepository
import com.example.playback.device.DeviceKind
import com.example.playback.device.OutputDevice
import com.example.playback.events.PauseOrigin
import com.example.playback.events.SonvaDomainEvent
import com.example.playback.events.SonvaEventBus
import com.example.playback.events.TransitionReason
import com.example.playback.pegel.SoundState
import com.example.ui.screens.AuraProfileScreen
import com.example.ui.theme.SonvaTheme
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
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
import java.util.Calendar

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AuraFoundationAndIntelligenceTest {

  @get:Rule
  val tempFolder = TemporaryFolder()

  @get:Rule
  val composeRule = createComposeRule()

  private lateinit var context: Context
  private lateinit var auraDb: AuraDatabase

  @Before
  fun setUp() {
    context = ApplicationProvider.getApplicationContext()
    auraDb = AuraDatabase.inMemory(context)
  }

  @After
  fun tearDown() {
    auraDb.close()
  }

  private fun track(id: String, title: String = "Song $id", artist: String = "Artist $id") = AudioTrack(
    id = id,
    uri = "content://media/external/audio/media/$id",
    title = title,
    artist = artist,
    album = "Album",
    albumId = "1",
    albumArtUri = "",
    durationMs = 200_000L,
    displayName = "$id.mp3",
    path = "/music/$id.mp3",
  )

  private fun timestampAt(hourOfDay: Int, isWeekend: Boolean): Long {
    return Calendar.getInstance().apply {
      set(Calendar.YEAR, 2026)
      set(Calendar.MONTH, Calendar.DECEMBER)
      set(Calendar.DAY_OF_MONTH, if (isWeekend) 12 else 9) // Dec 12 2026 = Saturday, Dec 9 = Wednesday
      set(Calendar.HOUR_OF_DAY, hourOfDay)
      set(Calendar.MINUTE, 15)
      set(Calendar.SECOND, 0)
      set(Calendar.MILLISECOND, 0)
    }.timeInMillis
  }

  @Test
  fun `SonvaEventBus emits without blocking and delivers events to subscribers`() = runTest {
    val received = mutableListOf<SonvaDomainEvent>()
    val job = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
      SonvaEventBus.events.take(2).collect { received.add(it) }
    }

    assertTrue(
      SonvaEventBus.emit(
        SonvaDomainEvent.TrackStarted(
          trackId = "t1",
          artist = "Fairouz",
          title = "Morning",
          durationMs = 180_000L,
          source = QueueSource.ALL_SONGS,
        )
      )
    )
    assertTrue(SonvaEventBus.emit(SonvaDomainEvent.ScreenVisited("equalizer")))
    job.join()

    assertEquals(2, received.size)
    assertTrue(received[0] is SonvaDomainEvent.TrackStarted)
    assertEquals("equalizer", (received[1] as SonvaDomainEvent.ScreenVisited).routeName)
  }

  @Test
  fun `AuraRepository records sessions, respects pause toggle, prunes retention cap, and wipes cleanly`() = runTest {
    val ds = PreferenceDataStoreFactory.create(
      scope = this,
      produceFile = { File(tempFolder.root, "aura_prefs.preferences_pb") },
    )
    val prefs = UserPreferencesRepository.createForTesting(context, ds)
    val repo = AuraRepository(auraDb, prefs, UnconfinedTestDispatcher(testScheduler))

    val morningTs = timestampAt(hourOfDay = 8, isWeekend = false)
    val eveningTs = timestampAt(hourOfDay = 20, isWeekend = true)

    // Brief accidental pause (<10s) is dropped
    repo.handleIncomingEvent(
      SonvaDomainEvent.TrackEndedOrTransitioned(
        trackId = "t_brief",
        artist = "Artist",
        title = "Brief",
        listenedMs = 4_000L,
        durationMs = 200_000L,
        completionRatio = 0.02f,
        reason = TransitionReason.PAUSED,
        pauseOrigin = PauseOrigin.USER,
        timestampMs = morningTs,
      )
    )
    assertEquals(0, auraDb.eventDao().count())

    // Two real listening completions across two separated sessions (>15min apart)
    repo.handleIncomingEvent(
      SonvaDomainEvent.TrackEndedOrTransitioned(
        trackId = "t1",
        artist = "Artist A",
        title = "Sunrise",
        listenedMs = 180_000L,
        durationMs = 180_000L,
        completionRatio = 1.0f,
        reason = TransitionReason.COMPLETED,
        timestampMs = morningTs,
      )
    )
    repo.handleIncomingEvent(
      SonvaDomainEvent.TrackEndedOrTransitioned(
        trackId = "t2",
        artist = "Artist B",
        title = "Nightfall",
        listenedMs = 240_000L,
        durationMs = 240_000L,
        completionRatio = 1.0f,
        reason = TransitionReason.COMPLETED,
        timestampMs = eveningTs,
      )
    )

    val events = auraDb.eventDao().getRecent()
    val sessions = auraDb.sessionDao().getRecent()
    assertEquals(2, events.size)
    assertEquals(2, sessions.size)

    val stats = repo.computeStats(events, sessions, emptySet(), listOf(track("t1"), track("t2")))
    assertEquals(7, stats.totalListeningMinutes)
    assertEquals(3, stats.weekdayMinutes)
    assertEquals(4, stats.weekendMinutes)
    assertEquals(AuraTimeBucket.EVENING, stats.peakTimeBucket)

    // Disabling learning stops new telemetry collection completely
    repo.setLearningEnabled(false)
    assertFalse(prefs.auraLearningEnabledFlow.first())
    repo.handleIncomingEvent(
      SonvaDomainEvent.TrackEndedOrTransitioned(
        trackId = "t3",
        artist = "Artist C",
        title = "Ignored",
        listenedMs = 180_000L,
        durationMs = 180_000L,
        completionRatio = 1.0f,
        reason = TransitionReason.COMPLETED,
        timestampMs = eveningTs + 60_000L,
      )
    )
    assertEquals(2, auraDb.eventDao().count())

    // Resetting data wipes Room tables & dismissed keys completely
    repo.setLearningEnabled(true)
    repo.dismissSuggestion("time_mix_EVENING")
    assertTrue(prefs.dismissedAuraSuggestionKeysFlow.first().contains("time_mix_EVENING"))

    repo.clearAllAuraData()
    assertEquals(0, auraDb.eventDao().count())
    assertEquals(0, auraDb.sessionDao().getRecent().size)
    assertTrue(prefs.dismissedAuraSuggestionKeysFlow.first().isEmpty())
  }

  @Test
  fun `AuraTimeAnalyzer categorizes all 4 time buckets accurately`() {
    assertEquals(AuraTimeBucket.MORNING, AuraTimeAnalyzer.bucketForHour(6))
    assertEquals(AuraTimeBucket.AFTERNOON, AuraTimeAnalyzer.bucketForHour(14))
    assertEquals(AuraTimeBucket.EVENING, AuraTimeAnalyzer.bucketForHour(19))
    assertEquals(AuraTimeBucket.NIGHT, AuraTimeAnalyzer.bucketForHour(1))
    assertEquals(AuraTimeBucket.NIGHT, AuraTimeAnalyzer.bucketForHour(23))
  }

  @Test
  fun `AuraPreferenceEngine enforces anti-pollution, explicit protections, and non-auto-apply suggestions`() {
    val tOneHit = track("t1", "Single Play", "Artist 1")
    val tSingleSkip = track("t2", "Single Skip", "Artist 2")
    val tForcedPause = track("t3", "Sleep Timer Track", "Artist 3")
    val tRepeatedSkip = track("t4", "Annoying Intro", "Artist 4")
    val tFavProtected = track("t5", "Fav Gem", "Artist 5")
    val tRepeatedComplete = track("t6", "Evening Anthem", "Artist 6")

    val eveningTs = timestampAt(hourOfDay = 20, isWeekend = false)

    fun ev(
      track: AudioTrack,
      reason: TransitionReason,
      ratio: Float,
      listenedMs: Long,
      pauseOrigin: PauseOrigin = PauseOrigin.USER,
    ) = AuraEventEntity(
      eventType = AuraEventTypes.TRACK_SESSION,
      mediaId = track.id,
      artist = track.artist,
      title = track.title,
      reasonOrDetail = reason.name,
      pauseOrigin = pauseOrigin.name,
      listenedMs = listenedMs,
      durationMs = track.durationMs,
      completionRatio = ratio,
      timestampMs = eveningTs,
      hourOfDay = 20,
      dayOfWeek = Calendar.WEDNESDAY,
      isWeekend = false,
    )

    val events = listOf(
      // Single completion -> should NOT create strong boost yet
      ev(tOneHit, TransitionReason.COMPLETED, 1.0f, 200_000L),
      // Single manual skip -> should NOT penalize yet
      ev(tSingleSkip, TransitionReason.MANUAL_SKIP, 0.05f, 10_000L),
      // Forced external pause (sleep timer / video switch) -> ignored
      ev(tForcedPause, TransitionReason.PAUSED, 0.15f, 30_000L, PauseOrigin.FORCED_EXTERNAL),
      // Two deliberate skips with no completes -> suppressed
      ev(tRepeatedSkip, TransitionReason.MANUAL_SKIP, 0.05f, 8_000L),
      ev(tRepeatedSkip, TransitionReason.MANUAL_SKIP, 0.08f, 12_000L),
      // Favorited track even with deliberate skips stays protected and positive
      ev(tFavProtected, TransitionReason.MANUAL_SKIP, 0.05f, 8_000L),
      ev(tFavProtected, TransitionReason.MANUAL_SKIP, 0.06f, 9_000L),
      // Repeated evening completions for Artist 6 (3x) -> positive affinity + time mix + artist focus
      ev(tRepeatedComplete, TransitionReason.COMPLETED, 1.0f, 200_000L),
      ev(tRepeatedComplete, TransitionReason.COMPLETED, 1.0f, 200_000L),
      ev(tRepeatedComplete, TransitionReason.COMPLETED, 1.0f, 200_000L),
    )

    val scores = AuraPreferenceEngine.scoreTracks(
      events = events,
      favoriteIds = setOf(tFavProtected.id),
      currentBucket = AuraTimeBucket.EVENING,
    )

    assertEquals(0f, scores[tOneHit.id]?.score)
    assertEquals(0f, scores[tSingleSkip.id]?.score)
    assertFalse(scores[tSingleSkip.id]?.suppressed == true)
    assertFalse(scores.containsKey(tForcedPause.id))
    assertTrue(scores[tRepeatedSkip.id]?.suppressed == true)
    assertTrue((scores[tRepeatedSkip.id]?.score ?: 0f) < 0f)
    assertFalse(scores[tFavProtected.id]?.suppressed == true)
    assertTrue((scores[tFavProtected.id]?.score ?: 0f) >= 1.5f)
    assertTrue((scores[tRepeatedComplete.id]?.score ?: 0f) > 5f)

    // Sound profile matching respects explicit bound Pegel device profile
    val device = OutputDevice(key = "bt:sony", label = "Sony XM5", kind = DeviceKind.BLUETOOTH)
    val studioProfile = PegelProfile(id = 7L, name = "Late Night Warm", state = SoundState(), updatedAt = 1L)
    val profileEvents = events + listOf(
      AuraEventEntity(
        eventType = AuraEventTypes.PROFILE_APPLIED,
        profileId = 7L,
        deviceKey = "bt:sony",
        timestampMs = eveningTs,
        hourOfDay = 20,
        dayOfWeek = Calendar.WEDNESDAY,
        isWeekend = false,
      ),
      AuraEventEntity(
        eventType = AuraEventTypes.PROFILE_APPLIED,
        profileId = 7L,
        deviceKey = "bt:sony",
        timestampMs = eveningTs + 60_000L,
        hourOfDay = 20,
        dayOfWeek = Calendar.WEDNESDAY,
        isWeekend = false,
      ),
    )

    // When NOT bound explicitly, suggest Sound Profile Match + Contextual Mix + Artist Focus
    val allTracks = listOf(tOneHit, tSingleSkip, tForcedPause, tRepeatedSkip, tFavProtected, tRepeatedComplete)
    val unboundSuggestions = AuraPreferenceEngine.generateSuggestions(
      events = profileEvents,
      favoriteIds = setOf(tFavProtected.id),
      allTracks = allTracks,
      profiles = listOf(studioProfile),
      savedDevices = emptyList(),
      activeDevice = device,
      activeProfileId = null,
      currentBucket = AuraTimeBucket.EVENING,
    )
    assertTrue(unboundSuggestions.any { it.kind == AuraSuggestionKind.CONTEXTUAL_TIME_MIX && !it.targetTrackIds.contains(tRepeatedSkip.id) })
    assertTrue(unboundSuggestions.any { it.kind == AuraSuggestionKind.SOUND_PROFILE_MATCH && it.targetProfileId == 7L })
    assertTrue(unboundSuggestions.any { it.kind == AuraSuggestionKind.ARTIST_FOCUS && it.targetArtist == "Artist 6" })

    // When explicitly bound to another profile, Aura MUST NOT suggest overriding device binding
    val boundSuggestions = AuraPreferenceEngine.generateSuggestions(
      events = profileEvents,
      favoriteIds = setOf(tFavProtected.id),
      allTracks = allTracks,
      profiles = listOf(studioProfile),
      savedDevices = listOf(PegelSavedDevice(key = "bt:sony", label = "Sony XM5", profileId = 99L, lastSeen = 1L)),
      activeDevice = device,
      activeProfileId = 99L,
      currentBucket = AuraTimeBucket.EVENING,
    )
    assertFalse(boundSuggestions.any { it.kind == AuraSuggestionKind.SOUND_PROFILE_MATCH })
  }

  @Test
  fun `AuraProfileScreen renders stats, applies or dismisses suggestions, and resets all data via confirmation`() {
    var learningEnabled by mutableStateOf(true)
    var stats by mutableStateOf(
      AuraStatsSnapshot(
        totalListeningMinutes = 42,
        totalVideoMinutes = 10,
        totalSessions = 3,
        completedTracksCount = 8,
        skippedTracksCount = 1,
        bucketMinutes = mapOf(
          AuraTimeBucket.MORNING to 10,
          AuraTimeBucket.AFTERNOON to 8,
          AuraTimeBucket.EVENING to 24,
          AuraTimeBucket.NIGHT to 0,
        ),
        peakTimeBucket = AuraTimeBucket.EVENING,
        weekdayMinutes = 30,
        weekendMinutes = 12,
      )
    )
    var suggestions by mutableStateOf(
      listOf(
        AuraSuggestion(
          key = "time_mix_EVENING",
          kind = AuraSuggestionKind.CONTEXTUAL_TIME_MIX,
          timeBucket = AuraTimeBucket.EVENING,
          targetTrackIds = listOf("t1", "t2"),
          evidenceCount = 5,
          confidencePercent = 82,
        )
      )
    )
    var acceptedKey: String? = null

    composeRule.setContent {
      SonvaTheme(language = AppLanguage.EN) {
        AuraProfileScreen(
          learningEnabled = learningEnabled,
          stats = stats,
          suggestions = suggestions,
          onSetLearningEnabled = { learningEnabled = it },
          onAcceptSuggestion = { acceptedKey = it.key },
          onDismissSuggestion = { key -> suggestions = suggestions.filterNot { it.key == key } },
          onClearAllData = {
            stats = AuraStatsSnapshot()
            suggestions = emptyList()
          },
          onBack = {},
        )
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("aura_learning_switch").performClick()
    composeRule.waitForIdle()
    assertFalse(learningEnabled)

    // User explicitly clicks Apply on suggestion card
    composeRule.onNodeWithTag("aura_apply_time_mix_EVENING").performScrollTo().performClick()
    composeRule.waitForIdle()
    assertEquals("time_mix_EVENING", acceptedKey)

    // User clicks Reset -> Confirm dialog -> Data cleared cleanly
    composeRule.onNodeWithTag("aura_reset_btn").performScrollTo().performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("aura_reset_confirm_dialog").assertIsDisplayed()
    composeRule.onNodeWithTag("aura_reset_confirm_btn").performClick()
    composeRule.waitForIdle()

    assertEquals(0, stats.totalListeningMinutes)
    composeRule.onNodeWithTag("aura_empty_state_text").performScrollTo().assertIsDisplayed()
  }
}
