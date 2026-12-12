package com.example

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import android.content.Intent
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import org.xmlpull.v1.XmlPullParser
import com.example.data.aura.AuraArtistStat
import com.example.data.aura.AuraBehavioralShift
import com.example.data.aura.AuraCanvasPreferenceInsight
import com.example.data.aura.AuraCanvasRecommendation
import com.example.data.aura.AuraDatabase
import com.example.data.aura.AuraEchoAdaptivity
import com.example.data.aura.AuraEventEntity
import com.example.data.aura.AuraEventTypes
import com.example.data.aura.AuraFeatureStat
import com.example.data.aura.AuraFeedbackEntity
import com.example.data.aura.AuraFeedbackOutcome
import com.example.data.aura.AuraHomeInsight
import com.example.data.aura.AuraPreferenceEngine
import com.example.data.aura.AuraQuickDestination
import com.example.data.aura.AuraRepository
import com.example.data.aura.AuraShiftType
import com.example.data.aura.AuraSoundPreferenceInsight
import com.example.data.aura.AuraSoundRecommendation
import com.example.data.aura.AuraStatsSnapshot
import com.example.data.aura.AuraSuggestion
import com.example.data.aura.AuraSuggestionKind
import com.example.data.aura.AuraTimeAnalyzer
import com.example.data.aura.AuraTimeBucket
import com.example.data.aura.AuraVersePreferenceInsight
import com.example.data.aura.AuraVerseRecommendation
import com.example.data.aura.AuraVideoRecommendation
import com.example.data.aura.AuraVideoStat
import com.example.data.model.AppLanguage
import com.example.data.model.AudioTrack
import com.example.data.model.CanvasRefreshRateMode
import com.example.data.model.CanvasSettings
import com.example.data.model.HiddenVaultLockState
import com.example.data.model.LyricLine
import com.example.data.model.NotificationSettings
import com.example.data.model.NotificationToneOption
import com.example.data.model.PlaybackSnapshot
import com.example.data.model.SonvaThemeMode
import com.example.data.model.TrackSortOrder
import com.example.data.model.VideoAccessState
import com.example.data.model.VideoItem
import com.example.data.model.VisualizerFrame
import com.example.data.model.VisualizerStyle
import com.example.data.pegel.PegelSettingsStore
import com.example.data.pegel.SonvaPegelDatabase
import com.example.data.pegel.SonvaPegelRepository
import com.example.data.preferences.UserPreferencesRepository
import com.example.playback.EchoAdaptivePrefs
import com.example.playback.EchoNotificationActionReceiver
import com.example.playback.EchoNotificationLocalizer
import com.example.playback.NewAudioNotificationHelper
import com.example.playback.PegelRuntimeStatus
import com.example.playback.device.DeviceKind
import com.example.playback.device.OutputDevice
import com.example.playback.events.SonvaDomainEvent
import com.example.playback.events.TransitionReason
import com.example.playback.pegel.ReverbRoom
import com.example.playback.pegel.SoundState
import com.example.ui.pegel.profiles.PegelProfilesViewModel
import com.example.ui.pegel.sound.PegelSoundViewModel
import com.example.ui.screens.AuraProfileScreen
import com.example.ui.screens.HiddenVideosScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.LyricsScreen
import com.example.ui.sonva.SonvaAudioScreenContent
import com.example.ui.theme.SonvaTheme
import com.example.ui.viewmodel.LyricsUiState
import com.example.ui.viewmodel.PinChangeResult
import com.example.ui.viewmodel.PinVerifyResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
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
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import java.util.Calendar
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AuraUnifiedIntegrationTest {

  @get:Rule
  val tempFolder = TemporaryFolder()

  @get:Rule
  val composeRule = createComposeRule()

  private lateinit var app: Application
  private lateinit var auraDb: AuraDatabase
  private val vmStores = mutableListOf<ViewModelStore>()

  @Before
  fun setUp() {
    app = ApplicationProvider.getApplicationContext()
    auraDb = AuraDatabase.inMemory(app)
    EchoAdaptivePrefs.resetForTesting(app)
  }

  @After
  fun tearDown() {
    vmStores.forEach { it.clear() }
    vmStores.clear()
    UserPreferencesRepository.setInstanceForTesting(null)
    EchoAdaptivePrefs.resetForTesting(app)
    auraDb.close()
  }

  private fun track(id: String, title: String = "Track $id", artist: String = "Artist $id") = AudioTrack(
    id = id,
    uri = "content://media/external/audio/media/$id",
    title = title,
    artist = artist,
    album = "Album $id",
    albumId = "1",
    albumArtUri = "",
    durationMs = 200_000L,
    displayName = "$id.mp3",
    path = "/music/$id.mp3",
    sizeBytes = 4_096L,
  )

  private fun video(id: String, title: String = "Video $id") = VideoItem(
    id = id,
    uri = "content://media/external/video/media/$id",
    title = title,
    displayName = "$title.mp4",
    durationMs = 120_000L,
    sizeBytes = 10_000_000L,
    width = 1280,
    height = 720,
    bucketName = "Clips",
    path = "/videos/$title.mp4",
  )

  private fun timestampDaysAgo(daysAgo: Long, hourOfDay: Int): Long {
    val base = Calendar.getInstance().apply {
      set(Calendar.YEAR, 2026)
      set(Calendar.MONTH, Calendar.DECEMBER)
      set(Calendar.DAY_OF_MONTH, 12)
      set(Calendar.HOUR_OF_DAY, hourOfDay)
      set(Calendar.MINUTE, 10)
      set(Calendar.SECOND, 0)
      set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    return base - TimeUnit.DAYS.toMillis(daysAgo)
  }

  @Test
  fun `AuraRepository ingests multi-domain telemetry, coalesces noisy sliders, and detects replays and rewatches`() = runTest {
    val ds = PreferenceDataStoreFactory.create(
      scope = this,
      produceFile = { File(tempFolder.root, "unified_ingest.preferences_pb") },
    )
    val prefs = UserPreferencesRepository.createForTesting(app, ds)
    val repo = AuraRepository(auraDb, prefs, UnconfinedTestDispatcher(testScheduler))
    val now = timestampDaysAgo(0, 20)

    // 1. Track replay within 30min window
    repo.handleIncomingEvent(
      SonvaDomainEvent.TrackEndedOrTransitioned(
        trackId = "t1",
        artist = "Fairuz",
        title = "Li Beirut",
        listenedMs = 200_000L,
        durationMs = 200_000L,
        completionRatio = 1.0f,
        reason = TransitionReason.COMPLETED,
        timestampMs = now - 600_000L,
      )
    )
    repo.handleIncomingEvent(
      SonvaDomainEvent.TrackEndedOrTransitioned(
        trackId = "t1",
        artist = "Fairuz",
        title = "Li Beirut",
        listenedMs = 200_000L,
        durationMs = 200_000L,
        completionRatio = 1.0f,
        reason = TransitionReason.COMPLETED,
        timestampMs = now - 100_000L,
      )
    )

    // 2. Rapid duplicate sound adjustments should coalesce within 1.5s
    repo.handleIncomingEvent(
      SonvaDomainEvent.SoundEffectAdjusted(
        reverbRoom = ReverbRoom.MEDIUM_HALL.name,
        bassStrength = 0.6f,
        loudnessStrength = 0.3f,
        virtualizerStrength = 0.2f,
        timestampMs = now - 50_000L,
      )
    )
    repo.handleIncomingEvent(
      SonvaDomainEvent.SoundEffectAdjusted(
        reverbRoom = ReverbRoom.MEDIUM_HALL.name,
        bassStrength = 0.6f,
        loudnessStrength = 0.3f,
        virtualizerStrength = 0.2f,
        timestampMs = now - 49_500L,
      )
    )

    // 3. Playlist, Canvas, Verse, Echo, Video rewatch
    repo.handleIncomingEvent(
      SonvaDomainEvent.PlaylistInteraction(
        playlistName = "Evening Gold",
        isSmart = false,
        action = "open",
        trackCount = 12,
        timestampMs = now - 40_000L,
      )
    )
    repo.handleIncomingEvent(
      SonvaDomainEvent.CanvasPreferenceUpdated(
        visualizerStyle = "radial_pulse",
        smoothing = "silky",
        frequencyTilt = "bass_focus",
        sensitivity = 1.2f,
        refreshRateMode = "eco_30hz",
        trigger = "tuning",
        timestampMs = now - 30_000L,
      )
    )
    repo.handleIncomingEvent(
      SonvaDomainEvent.VerseActionRecorded(
        trackKey = "t1",
        action = "font_scale",
        fontScaleLevel = 2,
        timestampMs = now - 20_000L,
      )
    )
    repo.handleIncomingEvent(
      SonvaDomainEvent.EchoNotificationInteraction(
        outcome = "dismissed",
        trackCount = 2,
        timestampMs = now - 15_000L,
      )
    )
    repo.handleIncomingEvent(
      SonvaDomainEvent.VideoSessionRecorded(
        videoId = "v1",
        title = "Live Concert",
        watchedMs = 90_000L,
        durationMs = 100_000L,
        completed = false,
        bucketName = "Clips",
        isRewatch = false,
        timestampMs = now - 10_000L,
      )
    )
    repo.handleIncomingEvent(
      SonvaDomainEvent.VideoSessionRecorded(
        videoId = "v1",
        title = "Live Concert",
        watchedMs = 95_000L,
        durationMs = 100_000L,
        completed = false,
        bucketName = "Clips",
        isRewatch = false,
        timestampMs = now - 5_000L,
      )
    )

    val events = auraDb.eventDao().getRecent()
    val soundEvents = events.filter { it.eventType == AuraEventTypes.SOUND_ADJUSTED }
    val trackEvents = events.filter { it.eventType == AuraEventTypes.TRACK_SESSION }
    val videoEvents = events.filter { it.eventType == AuraEventTypes.VIDEO_SESSION }

    assertEquals(1, soundEvents.size)
    assertEquals(2, trackEvents.size)
    assertTrue(trackEvents.any { it.deviceKey == "REPLAY" })
    assertEquals(2, videoEvents.size)
    assertTrue(videoEvents.any { it.pauseOrigin == "REWATCH" })
    assertNotNull(auraDb.habitStateDao().find("artist", "Fairuz"))
    assertEquals(1, events.count { it.eventType == AuraEventTypes.PLAYLIST_ACTION })
    assertEquals(1, events.count { it.eventType == AuraEventTypes.CANVAS_UPDATED })
    assertEquals(1, events.count { it.eventType == AuraEventTypes.VERSE_ACTION })
    assertEquals(1, events.count { it.eventType == AuraEventTypes.ECHO_INTERACTION })
  }

  @Test
  fun `AuraDatabase MIGRATION_1_2 upgrades schema cleanly and clearAllAuraData wipes all four tables`() = runTest {
    val dbFile = File(tempFolder.root, "aura_v1_upgrade.db")
    val factory = FrameworkSQLiteOpenHelperFactory()
    val config = SupportSQLiteOpenHelper.Configuration.builder(app)
      .name(dbFile.absolutePath)
      .callback(object : SupportSQLiteOpenHelper.Callback(1) {
        override fun onCreate(db: SupportSQLiteDatabase) {
          db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `aura_events` (
              `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
              `eventType` TEXT NOT NULL,
              `mediaId` TEXT NOT NULL,
              `artist` TEXT NOT NULL,
              `title` TEXT NOT NULL,
              `reasonOrDetail` TEXT NOT NULL,
              `pauseOrigin` TEXT NOT NULL,
              `listenedMs` INTEGER NOT NULL,
              `durationMs` INTEGER NOT NULL,
              `completionRatio` REAL NOT NULL,
              `timestampMs` INTEGER NOT NULL,
              `hourOfDay` INTEGER NOT NULL,
              `dayOfWeek` INTEGER NOT NULL,
              `isWeekend` INTEGER NOT NULL,
              `deviceKey` TEXT NOT NULL,
              `profileId` INTEGER
            )
            """.trimIndent()
          )
          db.execSQL("CREATE INDEX IF NOT EXISTS `index_aura_events_timestampMs` ON `aura_events` (`timestampMs`)")
          db.execSQL("CREATE INDEX IF NOT EXISTS `index_aura_events_eventType` ON `aura_events` (`eventType`)")
          db.execSQL("CREATE INDEX IF NOT EXISTS `index_aura_events_mediaId` ON `aura_events` (`mediaId`)")
          db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `aura_sessions` (
              `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
              `startedAtMs` INTEGER NOT NULL,
              `endedAtMs` INTEGER NOT NULL,
              `totalListenedMs` INTEGER NOT NULL,
              `tracksPlayed` INTEGER NOT NULL,
              `tracksCompleted` INTEGER NOT NULL,
              `tracksSkipped` INTEGER NOT NULL,
              `hourOfDay` INTEGER NOT NULL,
              `isWeekend` INTEGER NOT NULL
            )
            """.trimIndent()
          )
          db.execSQL("CREATE INDEX IF NOT EXISTS `index_aura_sessions_startedAtMs` ON `aura_sessions` (`startedAtMs`)")
          db.execSQL(
            """
            INSERT INTO `aura_events` (
              eventType, mediaId, artist, title, reasonOrDetail, pauseOrigin,
              listenedMs, durationMs, completionRatio, timestampMs, hourOfDay, dayOfWeek, isWeekend, deviceKey, profileId
            ) VALUES ('TRACK_SESSION', 'v1_track', 'Classic Artist', 'Classic', 'COMPLETED', 'USER', 180000, 180000, 1.0, 1000, 9, 3, 0, '', NULL)
            """.trimIndent()
          )
          db.execSQL(
            """
            INSERT INTO `aura_sessions` (
              startedAtMs, endedAtMs, totalListenedMs, tracksPlayed, tracksCompleted, tracksSkipped, hourOfDay, isWeekend
            ) VALUES (820000, 1000000, 180000, 1, 1, 0, 9, 0)
            """.trimIndent()
          )
        }

        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
      })
      .build()

    val v1Helper = factory.create(config)
    v1Helper.writableDatabase.close()
    v1Helper.close()

    val migratedRoomDb = Room.databaseBuilder(app, AuraDatabase::class.java, dbFile.absolutePath)
      .addMigrations(AuraDatabase.MIGRATION_1_2)
      .allowMainThreadQueries()
      .build()
    try {
      val preservedEvents = migratedRoomDb.eventDao().getRecent()
      assertEquals(1, preservedEvents.size)
      assertEquals("v1_track", preservedEvents.first().mediaId)
      assertEquals("Classic Artist", preservedEvents.first().artist)
      assertEquals(180_000L, preservedEvents.first().listenedMs)

      val preservedSessions = migratedRoomDb.sessionDao().getRecent()
      assertEquals(1, preservedSessions.size)
      assertEquals(820_000L, preservedSessions.first().startedAtMs)
      assertEquals(1_000_000L, preservedSessions.first().endedAtMs)
      assertEquals(180_000L, preservedSessions.first().totalListenedMs)
      assertEquals(1, preservedSessions.first().tracksCompleted)

      migratedRoomDb.openHelper.writableDatabase
        .query("SELECT name FROM sqlite_master WHERE type='table' AND name IN ('aura_feedback', 'aura_habit_states')")
        .use { tables ->
          assertEquals(2, tables.count)
        }
      assertTrue(migratedRoomDb.feedbackDao().getRecent().isEmpty())
      assertTrue(migratedRoomDb.habitStateDao().getAll().isEmpty())
    } finally {
      migratedRoomDb.close()
    }

    val ds = PreferenceDataStoreFactory.create(
      scope = this,
      produceFile = { File(tempFolder.root, "wipe_all.preferences_pb") },
    )
    val prefs = UserPreferencesRepository.createForTesting(app, ds)
    val repo = AuraRepository(auraDb, prefs, UnconfinedTestDispatcher(testScheduler))
    repo.handleIncomingEvent(
      SonvaDomainEvent.TrackEndedOrTransitioned(
        trackId = "t1",
        artist = "Artist",
        title = "Song",
        listenedMs = 180_000L,
        durationMs = 180_000L,
        completionRatio = 1.0f,
        reason = TransitionReason.COMPLETED,
        timestampMs = timestampDaysAgo(0, 18),
      )
    )
    repo.recordSuggestionFeedback("time_mix_EVENING", AuraSuggestionKind.CONTEXTUAL_TIME_MIX.name, AuraFeedbackOutcome.ACCEPTED)

    assertTrue(auraDb.eventDao().count() > 0)
    assertTrue(auraDb.feedbackDao().getRecent().isNotEmpty())
    assertTrue(auraDb.habitStateDao().getAll().isNotEmpty())

    repo.clearAllAuraData()
    assertEquals(0, auraDb.eventDao().count())
    assertEquals(0, auraDb.sessionDao().getRecent().size)
    assertEquals(0, auraDb.feedbackDao().getRecent().size)
    assertEquals(0, auraDb.habitStateDao().getAll().size)
  }

  @Test
  fun `AuraTimeAnalyzer and AuraPreferenceEngine evolve taste anchors, detect shifts, and adapt confidence from feedback`() {
    val olderTsMorning = timestampDaysAgo(12, 8)
    val recentTsEvening = timestampDaysAgo(1, 20)
    val allTracks = listOf(
      track("a1", "Morning Song 1", "Anchor Artist"),
      track("a2", "Morning Song 2", "Anchor Artist"),
      track("e1", "Night Song 1", "Emerging Artist"),
      track("e2", "Night Song 2", "Emerging Artist"),
      track("e3", "Night Song 3", "Emerging Artist"),
    )

    val events = listOf(
      AuraEventEntity(eventType = AuraEventTypes.TRACK_SESSION, mediaId = "a1", artist = "Anchor Artist", title = "Morning Song 1", reasonOrDetail = TransitionReason.COMPLETED.name, listenedMs = 180_000L, durationMs = 180_000L, completionRatio = 1.0f, timestampMs = olderTsMorning, hourOfDay = 8, dayOfWeek = 2, isWeekend = false),
      AuraEventEntity(eventType = AuraEventTypes.TRACK_SESSION, mediaId = "a1", artist = "Anchor Artist", title = "Morning Song 1", reasonOrDetail = TransitionReason.COMPLETED.name, listenedMs = 180_000L, durationMs = 180_000L, completionRatio = 1.0f, timestampMs = olderTsMorning + 300_000L, hourOfDay = 8, dayOfWeek = 2, isWeekend = false),
      AuraEventEntity(eventType = AuraEventTypes.TRACK_SESSION, mediaId = "a2", artist = "Anchor Artist", title = "Morning Song 2", reasonOrDetail = TransitionReason.COMPLETED.name, listenedMs = 180_000L, durationMs = 180_000L, completionRatio = 1.0f, timestampMs = olderTsMorning + 600_000L, hourOfDay = 9, dayOfWeek = 3, isWeekend = false),
      AuraEventEntity(eventType = AuraEventTypes.TRACK_SESSION, mediaId = "a2", artist = "Anchor Artist", title = "Morning Song 2", reasonOrDetail = TransitionReason.COMPLETED.name, listenedMs = 180_000L, durationMs = 180_000L, completionRatio = 1.0f, timestampMs = olderTsMorning + 900_000L, hourOfDay = 9, dayOfWeek = 3, isWeekend = false),
      AuraEventEntity(eventType = AuraEventTypes.TRACK_SESSION, mediaId = "e1", artist = "Emerging Artist", title = "Night Song 1", reasonOrDetail = TransitionReason.COMPLETED.name, listenedMs = 180_000L, durationMs = 180_000L, completionRatio = 1.0f, timestampMs = recentTsEvening, hourOfDay = 20, dayOfWeek = 6, isWeekend = true),
      AuraEventEntity(eventType = AuraEventTypes.TRACK_SESSION, mediaId = "e2", artist = "Emerging Artist", title = "Night Song 2", reasonOrDetail = TransitionReason.COMPLETED.name, listenedMs = 180_000L, durationMs = 180_000L, completionRatio = 1.0f, timestampMs = recentTsEvening + 200_000L, hourOfDay = 20, dayOfWeek = 6, isWeekend = true),
      AuraEventEntity(eventType = AuraEventTypes.TRACK_SESSION, mediaId = "e3", artist = "Emerging Artist", title = "Night Song 3", reasonOrDetail = TransitionReason.COMPLETED.name, listenedMs = 180_000L, durationMs = 180_000L, completionRatio = 1.0f, timestampMs = recentTsEvening + 400_000L, hourOfDay = 21, dayOfWeek = 6, isWeekend = true),
      AuraEventEntity(eventType = AuraEventTypes.TRACK_SESSION, mediaId = "e1", artist = "Emerging Artist", title = "Night Song 1", reasonOrDetail = TransitionReason.COMPLETED.name, listenedMs = 180_000L, durationMs = 180_000L, completionRatio = 1.0f, timestampMs = recentTsEvening + 600_000L, hourOfDay = 21, dayOfWeek = 6, isWeekend = true, deviceKey = "REPLAY"),
    )

    val stats = AuraTimeAnalyzer.analyzeStats(events, emptyList(), emptySet(), allTracks, nowMs = recentTsEvening + 1_000_000L)
    assertTrue(stats.longTermArtists.contains("Anchor Artist"))
    assertTrue(stats.emergingArtists.contains("Emerging Artist"))
    assertTrue(stats.behavioralShifts.any { it.type == AuraShiftType.TIME_WINDOW_SHIFT && it.fromLabel == "MORNING" && it.toLabel == "EVENING" })
    assertTrue(stats.behavioralShifts.any { it.type == AuraShiftType.ARTIST_SHIFT })
    assertTrue(stats.overallConfidencePercent > 0)

    val baseSuggestions = AuraPreferenceEngine.generateSuggestions(
      events = events,
      favoriteIds = emptySet(),
      allTracks = allTracks,
      currentBucket = AuraTimeBucket.EVENING,
      nowMs = recentTsEvening + 1_000_000L,
    )
    assertTrue(baseSuggestions.any { it.kind == AuraSuggestionKind.EMERGING_TASTE_MIX })
    val baseTimeConf = baseSuggestions.first { it.kind == AuraSuggestionKind.CONTEXTUAL_TIME_MIX }.confidencePercent

    val acceptedFeedback = listOf(
      AuraFeedbackEntity(suggestionKey = "time_mix_EVENING", suggestionKind = AuraSuggestionKind.CONTEXTUAL_TIME_MIX.name, outcome = AuraFeedbackOutcome.ACCEPTED.name, timestampMs = recentTsEvening),
      AuraFeedbackEntity(suggestionKey = "time_mix_MORNING", suggestionKind = AuraSuggestionKind.CONTEXTUAL_TIME_MIX.name, outcome = AuraFeedbackOutcome.ACCEPTED.name, timestampMs = recentTsEvening),
    )
    val boostedConf = AuraPreferenceEngine.generateSuggestions(
      events = events,
      favoriteIds = emptySet(),
      allTracks = allTracks,
      currentBucket = AuraTimeBucket.EVENING,
      feedback = acceptedFeedback,
      nowMs = recentTsEvening + 1_000_000L,
    ).first { it.kind == AuraSuggestionKind.CONTEXTUAL_TIME_MIX }.confidencePercent

    val dismissedFeedback = listOf(
      AuraFeedbackEntity(suggestionKey = "time_mix_NIGHT", suggestionKind = AuraSuggestionKind.CONTEXTUAL_TIME_MIX.name, outcome = AuraFeedbackOutcome.DISMISSED.name, timestampMs = recentTsEvening),
      AuraFeedbackEntity(suggestionKey = "time_mix_AFTERNOON", suggestionKind = AuraSuggestionKind.CONTEXTUAL_TIME_MIX.name, outcome = AuraFeedbackOutcome.DISMISSED.name, timestampMs = recentTsEvening),
    )
    val reducedConf = AuraPreferenceEngine.generateSuggestions(
      events = events,
      favoriteIds = emptySet(),
      allTracks = allTracks,
      currentBucket = AuraTimeBucket.EVENING,
      feedback = dismissedFeedback,
      nowMs = recentTsEvening + 1_000_000L,
    ).first { it.kind == AuraSuggestionKind.CONTEXTUAL_TIME_MIX }.confidencePercent

    assertTrue(boostedConf >= baseTimeConf)
    assertTrue(reducedConf < baseTimeConf)
  }

  @Test
  fun `synthesizeUnifiedInsights strictly excludes hidden vault videos and generates cross-app guidance`() {
    val now = timestampDaysAgo(0, 20)
    val visible = video("v_pub", "Public Live Clip")
    val hidden = video("v_secret", "Secret Clip")

    val events = listOf(
      AuraEventEntity(eventType = AuraEventTypes.SCREEN_VISIT, reasonOrDetail = "equalizer", timestampMs = now, hourOfDay = 20, dayOfWeek = 6, isWeekend = true),
      AuraEventEntity(eventType = AuraEventTypes.SCREEN_VISIT, reasonOrDetail = "equalizer", timestampMs = now - 5_000L, hourOfDay = 20, dayOfWeek = 6, isWeekend = true),
      AuraEventEntity(eventType = AuraEventTypes.SCREEN_VISIT, reasonOrDetail = "equalizer", timestampMs = now - 10_000L, hourOfDay = 20, dayOfWeek = 6, isWeekend = true),
      AuraEventEntity(eventType = AuraEventTypes.VIDEO_SESSION, mediaId = "v_pub", title = "Public Live Clip", reasonOrDetail = "COMPLETED", pauseOrigin = "REWATCH", listenedMs = 100_000L, durationMs = 120_000L, completionRatio = 0.85f, timestampMs = now, hourOfDay = 20, dayOfWeek = 6, isWeekend = true),
      AuraEventEntity(eventType = AuraEventTypes.VIDEO_SESSION, mediaId = "v_secret", title = "Secret Clip", reasonOrDetail = "COMPLETED", pauseOrigin = "REWATCH", listenedMs = 100_000L, durationMs = 120_000L, completionRatio = 0.85f, timestampMs = now, hourOfDay = 20, dayOfWeek = 6, isWeekend = true),
      AuraEventEntity(eventType = AuraEventTypes.SOUND_ADJUSTED, reasonOrDetail = "none|0.50|0.20|0.10|0.00|100|${ReverbRoom.PLATE.name}|reverb", listenedMs = 50L, durationMs = 20L, completionRatio = 0.1f, deviceKey = "bt_1", timestampMs = now, hourOfDay = 20, dayOfWeek = 6, isWeekend = true),
      AuraEventEntity(eventType = AuraEventTypes.SOUND_ADJUSTED, reasonOrDetail = "none|0.55|0.20|0.10|0.00|100|${ReverbRoom.PLATE.name}|reverb", listenedMs = 55L, durationMs = 20L, completionRatio = 0.1f, deviceKey = "bt_1", timestampMs = now - 2_000L, hourOfDay = 20, dayOfWeek = 6, isWeekend = true),
      AuraEventEntity(eventType = AuraEventTypes.SOUND_ADJUSTED, reasonOrDetail = "none|0.60|0.20|0.10|0.00|100|${ReverbRoom.PLATE.name}|reverb", listenedMs = 60L, durationMs = 20L, completionRatio = 0.1f, deviceKey = "bt_1", timestampMs = now - 4_000L, hourOfDay = 20, dayOfWeek = 6, isWeekend = true),
      AuraEventEntity(eventType = AuraEventTypes.CANVAS_UPDATED, reasonOrDetail = "radial_pulse|silky|bass_focus|1.20|eco_30hz|style", timestampMs = now, hourOfDay = 20, dayOfWeek = 6, isWeekend = true),
      AuraEventEntity(eventType = AuraEventTypes.CANVAS_UPDATED, reasonOrDetail = "radial_pulse|silky|bass_focus|1.20|eco_30hz|style", timestampMs = now - 3_000L, hourOfDay = 20, dayOfWeek = 6, isWeekend = true),
      AuraEventEntity(eventType = AuraEventTypes.VERSE_ACTION, mediaId = "t1", reasonOrDetail = "font_scale|2", timestampMs = now, hourOfDay = 20, dayOfWeek = 6, isWeekend = true),
      AuraEventEntity(eventType = AuraEventTypes.VERSE_ACTION, mediaId = "t1", reasonOrDetail = "font_scale|2", timestampMs = now - 2_000L, hourOfDay = 20, dayOfWeek = 6, isWeekend = true),
      AuraEventEntity(eventType = AuraEventTypes.ECHO_INTERACTION, reasonOrDetail = "dismissed", timestampMs = now, hourOfDay = 20, dayOfWeek = 6, isWeekend = true),
      AuraEventEntity(eventType = AuraEventTypes.ECHO_INTERACTION, reasonOrDetail = "dismissed", timestampMs = now - 2_000L, hourOfDay = 20, dayOfWeek = 6, isWeekend = true),
      AuraEventEntity(eventType = AuraEventTypes.ECHO_INTERACTION, reasonOrDetail = "dismissed", timestampMs = now - 4_000L, hourOfDay = 20, dayOfWeek = 6, isWeekend = true),
    )

    val stats = AuraTimeAnalyzer.analyzeStats(events, emptyList(), emptySet(), emptyList(), nowMs = now)
    val unified = AuraPreferenceEngine.synthesizeUnifiedInsights(
      events = events,
      stats = stats,
      suggestions = emptyList(),
      visibleVideos = listOf(visible, hidden),
      hiddenVideoIds = setOf("v_secret"),
      activeDevice = OutputDevice("bt_1", "WH-1000XM5", DeviceKind.BLUETOOTH),
      savedDevices = emptyList(),
      currentSoundState = SoundState(reverb = ReverbRoom.NONE, bassStrength = 0f),
      activeProfileId = null,
      currentVisualizerStyle = VisualizerStyle.LED_MATRIX,
      currentCanvasSettings = CanvasSettings(),
      currentVerseFontScale = 1,
      dismissedKeys = emptySet(),
      learningEnabled = true,
      currentBucket = AuraTimeBucket.EVENING,
    )

    assertTrue(unified.homeInsight.hasMeaningfulSignal)
    assertEquals(AuraQuickDestination.RESONANCE, unified.homeInsight.preferredDestination)
    assertEquals(1, unified.videoRecommendations.size)
    assertEquals("v_pub", unified.videoRecommendations.first().videoId)
    assertFalse(unified.videoRecommendations.any { it.videoId == "v_secret" })
    assertNotNull(unified.soundRecommendation)
    assertEquals(ReverbRoom.PLATE, unified.soundRecommendation?.reverbRoom)
    assertEquals(VisualizerStyle.RADIAL_PULSE, unified.canvasRecommendation?.targetStyle)
    assertEquals(2, unified.verseRecommendation?.targetFontScaleLevel)
    assertTrue(unified.echoAdaptivity.deliverQuietly)
  }

  @Test
  fun `Home and Videos UI screens surface cross-app insights and gate hidden vault`() {
    var acceptedSuggestion: AuraSuggestion? = null
    var acceptedVideo: VideoItem? = null
    var eqOpened = false
    val v1 = video("v1", "Stage Live")

    composeRule.setContent {
      SonvaTheme(themeMode = SonvaThemeMode.DARK, language = AppLanguage.EN) {
        HomeScreen(
          userName = "Ali",
          allTracks = listOf(track("t1")),
          filteredTracks = listOf(track("t1")),
          artists = emptyList(),
          customPlaylists = emptyList(),
          favoriteIds = emptySet(),
          favoriteTracks = emptyList(),
          mostPlayedTracks = emptyList(),
          recentlyPlayedTracks = emptyList(),
          videos = listOf(v1),
          audioQuery = "",
          videoQuery = "",
          sortOrder = TrackSortOrder.DEFAULT,
          hasMediaPermission = true,
          playbackState = PlaybackSnapshot(),
          onGrantPermission = {},
          onAudioQueryChange = {},
          onVideoQueryChange = {},
          onSortOrderChange = {},
          onPlayQueue = { _, _ -> },
          onShuffleAll = {},
          onToggleFavorite = {},
          onCreatePlaylist = {},
          onRenamePlaylist = { _, _ -> },
          onDeletePlaylist = {},
          onAddTrackToPlaylist = { _, _ -> },
          onOpenArtist = {},
          onOpenPlaylist = { _, _ -> },
          onOpenVideo = {},
          onOpenFullPlayer = {},
          onOpenLyrics = {},
          onOpenEqualizer = { eqOpened = true },
          onOpenCutter = {},
          onOpenSettings = {},
          onMiniPlayPause = {},
          onMiniNext = {},
          onMiniPrevious = {},
          auraHomeInsight = AuraHomeInsight(
            hasMeaningfulSignal = true,
            preferredDestination = AuraQuickDestination.RESONANCE,
            topSuggestion = AuraSuggestion(
              key = "time_mix_EVENING",
              kind = AuraSuggestionKind.CONTEXTUAL_TIME_MIX,
              timeBucket = AuraTimeBucket.EVENING,
              targetTrackIds = listOf("t1"),
              evidenceCount = 3,
              confidencePercent = 82,
            ),
          ),
          auraVideoRecommendations = listOf(
            AuraVideoRecommendation("video_rec_v1", "v1", "Stage Live", 3, 85, true)
          ),
          onAcceptAuraSuggestion = { acceptedSuggestion = it },
          onAcceptAuraVideo = { acceptedVideo = it },
        )
      }
    }

    composeRule.onNodeWithTag("home_aura_banner").assertIsDisplayed()
    composeRule.onNodeWithTag("videos_aura_strip").assertIsDisplayed()
    composeRule.onNodeWithTag("videos_aura_rec_v1").performClick()
    assertEquals("v1", acceptedVideo?.id)

    composeRule.onNodeWithTag("home_aura_top_apply_btn").performClick()
    assertEquals("time_mix_EVENING", acceptedSuggestion?.key)

    composeRule.onNodeWithTag("home_aura_shortcut_btn").performClick()
    assertTrue(eqOpened)
  }

  @Test
  fun `HiddenVideosScreen never displays Aura recommendation strip`() {
    val hiddenClip = video("vh1", "Private Clip")
    composeRule.setContent {
      SonvaTheme(themeMode = SonvaThemeMode.DARK, language = AppLanguage.EN) {
        HiddenVideosScreen(
          hiddenVideos = listOf(hiddenClip),
          lockState = HiddenVaultLockState(isPinConfigured = true, isUnlocked = true),
          videoAccessState = VideoAccessState.FULL,
          selectionMode = false,
          selectedUris = emptySet(),
          onBack = {},
          onGrantPermission = {},
          onPlayHiddenVideo = {},
          onUnhideVideos = {},
          onExcludeVideosFromApp = {},
          onEnterSelectionMode = {},
          onExitSelectionMode = {},
          onToggleSelection = {},
          onSelectAll = {},
          onVerifyPin = { PinVerifyResult.Success },
          onSetupPin = { true },
          onChangePin = { _, _ -> PinChangeResult.Success },
          onRecoverPinAfterDeviceCredential = { true },
          onBiometricSucceeded = {},
          onToggleBiometric = {},
          onSetAuthenticatingPrompt = {},
          onLockNow = {},
        )
      }
    }
    assertTrue(composeRule.onAllNodesWithTag("videos_aura_strip").fetchSemanticsNodes().isEmpty())
  }

  @Test
  fun `Resonance and Canvas apply learned recommendations only on explicit click`() {
    val pegelDb = SonvaPegelDatabase.inMemory(app)
    val ds = PreferenceDataStoreFactory.create(
      produceFile = { File(tempFolder.newFolder(), "pegel_ui_aura.preferences_pb") },
    )
    val pegelRepo = SonvaPegelRepository(db = pegelDb, store = PegelSettingsStore(ds))
    val store = ViewModelStore()
    vmStores += store
    val soundVm = ViewModelProvider(
      store,
      viewModelFactory {
        initializer {
          PegelSoundViewModel(app, pegelRepo, MutableStateFlow(PegelRuntimeStatus()), { _, _ -> }, {}, {})
        }
      },
    )[PegelSoundViewModel::class.java]
    val profilesVm = ViewModelProvider(
      store,
      viewModelFactory {
        initializer { PegelProfilesViewModel(app, pegelRepo, MutableStateFlow(null), {}) }
      },
    )[PegelProfilesViewModel::class.java]

    var soundAccepted = false
    var canvasAccepted = false

    composeRule.setContent {
      SonvaTheme(themeMode = SonvaThemeMode.DARK, language = AppLanguage.EN) {
        SonvaAudioScreenContent(
          language = AppLanguage.EN,
          onSetLanguage = {},
          soundUi = soundVm.ui.value,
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
          onSetPegelEnabled = {},
          onToggleEq = {},
          onBandGainChange = { _, _ -> },
          onSelectPreset = {},
          onResetEqualizer = {},
          onSaveCustomPreset = { null },
          onDeletePreset = {},
          onMutateSound = {},
          onMasterVolumeChange = {},
          auraSoundRecommendation = AuraSoundRecommendation(
            key = "sound_rec_test",
            deviceLabel = "Studio Cans",
            reverbRoom = ReverbRoom.MEDIUM_HALL,
            evidenceCount = 4,
            confidencePercent = 88,
          ),
          auraCanvasRecommendation = AuraCanvasRecommendation(
            key = "canvas_rec_test",
            targetStyle = VisualizerStyle.RADIAL_PULSE,
            evidenceCount = 3,
            confidencePercent = 81,
          ),
          onAcceptAuraSound = { soundAccepted = true },
          onAcceptAuraCanvas = { canvasAccepted = true },
        )
      }
    }

    composeRule.onNodeWithTag("resonance_aura_suggestion_banner").performScrollTo().assertIsDisplayed()
    assertFalse(soundAccepted)
    composeRule.onNodeWithTag("resonance_aura_apply_btn").performClick()
    assertTrue(soundAccepted)

    composeRule.onNodeWithTag("canvas_aura_inline_banner").performScrollTo().assertIsDisplayed()
    assertFalse(canvasAccepted)
    composeRule.onNodeWithTag("canvas_aura_inline_apply_btn").performClick()
    assertTrue(canvasAccepted)
    pegelDb.close()
  }

  @Test
  @Config(qualifiers = "w411dp-h915dp")
  fun `LyricsScreen shows Verse Aura tip and applies font scale only when user clicks Apply`() {
    val sampleTrack = track("tv1", "Poetic Track", "Lyricist")
    var appliedScale: Int? = null
    var acceptedVerseRec: AuraVerseRecommendation? = null
    val eventsLogged = mutableListOf<String>()

    composeRule.setContent {
      SonvaTheme(themeMode = SonvaThemeMode.DARK, language = AppLanguage.EN) {
        LyricsScreen(
          track = sampleTrack,
          playbackState = PlaybackSnapshot(currentTrack = sampleTrack),
          lyricsState = LyricsUiState(
            trackId = sampleTrack.id,
            lines = listOf(LyricLine(0L, "First verse line")),
            fontScaleLevel = 1,
          ),
          onFetchOnline = {},
          onSeekTo = {},
          onOpenEdit = {},
          onBack = {},
          onFontScaleChange = { _, scale -> appliedScale = scale },
          auraVerseRecommendation = AuraVerseRecommendation(
            key = "verse_font_2",
            targetFontScaleLevel = 2,
            evidenceCount = 3,
            confidencePercent = 84,
          ),
          onAcceptAuraVerse = { acceptedVerseRec = it },
          onVerseAction = { _, action -> eventsLogged.add(action) },
        )
      }
    }

    composeRule.onNodeWithTag("verse_aura_tip_pill").assertIsDisplayed()
    assertNull(appliedScale)
    composeRule.onNodeWithTag("verse_aura_apply_btn").performClick()
    assertEquals(2, appliedScale)
    assertEquals("verse_font_2", acceptedVerseRec?.key)
    assertTrue(eventsLogged.contains("opened"))
  }

  @Test
  fun `AuraProfileScreen renders evolving understanding card, cross-app habits card, and EMERGING_TASTE_MIX`() {
    var acceptedKey: String? = null
    val stats = AuraStatsSnapshot(
      totalListeningMinutes = 42,
      totalVideoMinutes = 15,
      totalSessions = 6,
      completedTracksCount = 12,
      skippedTracksCount = 1,
      topArtists = listOf(AuraArtistStat("Fairuz", 8, 25, 0)),
      topVideos = listOf(AuraVideoStat("v1", "Stage Live", 3, 2, 1, 12, 1000L)),
      topFeatures = listOf(AuraFeatureStat("equalizer", 5, 1000L)),
      longTermArtists = listOf("Fairuz"),
      emergingArtists = listOf("Cairokee"),
      behavioralShifts = listOf(
        AuraBehavioralShift("shift_time", AuraShiftType.TIME_WINDOW_SHIFT, "MORNING", "EVENING", 78)
      ),
      soundInsight = AuraSoundPreferenceInsight(dominantReverb = ReverbRoom.MEDIUM_HALL, sampleCount = 4, confidencePercent = 80),
      canvasInsight = AuraCanvasPreferenceInsight(preferredStyle = VisualizerStyle.RADIAL_PULSE, preferredRefreshMode = CanvasRefreshRateMode.ECO_30HZ, sampleCount = 3, confidencePercent = 76),
      verseInsight = AuraVersePreferenceInsight(preferredFontScaleLevel = 2, lyricsOpenCount = 4, confidencePercent = 82),
      echoAdaptivity = AuraEchoAdaptivity(shownCount = 3, openedCount = 0, dismissedCount = 3, consecutiveDismissOrIgnore = 3, responsivenessPercent = 0, deliverQuietly = true),
      overallConfidencePercent = 79,
    )
    val emerging = AuraSuggestion(
      key = "emerging_taste_cairokee",
      kind = AuraSuggestionKind.EMERGING_TASTE_MIX,
      targetArtist = "Cairokee",
      targetTrackIds = listOf("t1"),
      evidenceCount = 3,
      confidencePercent = 82,
      isEmergingSignal = true,
    )

    composeRule.setContent {
      SonvaTheme(themeMode = SonvaThemeMode.DARK, language = AppLanguage.EN) {
        AuraProfileScreen(
          learningEnabled = true,
          stats = stats,
          suggestions = listOf(emerging),
          onSetLearningEnabled = {},
          onAcceptSuggestion = { acceptedKey = it.key },
          onDismissSuggestion = {},
          onClearAllData = {},
          onBack = {},
        )
      }
    }

    composeRule.onNodeWithTag("aura_apply_emerging_taste_cairokee").performScrollTo().performClick()
    assertEquals("emerging_taste_cairokee", acceptedKey)

    composeRule.onNodeWithTag("aura_evolving_card").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithTag("aura_cross_app_card").performScrollTo().assertIsDisplayed()
  }

  @Test
  fun `EchoAdaptivePrefs transitions to quiet delivery after 3 consecutive dismissals and recovers when opened`() = runBlocking {
    val storeJob = SupervisorJob()
    val ds = PreferenceDataStoreFactory.create(
      scope = CoroutineScope(storeJob + Dispatchers.IO),
      produceFile = { File(tempFolder.root, "echo_adaptive_prefs.preferences_pb") },
    )
    val repo = UserPreferencesRepository.createForTesting(app, ds, autoMigrate = false)
    UserPreferencesRepository.setInstanceForTesting(repo)
    EchoNotificationLocalizer.resetForTesting(app)
    Shadows.shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    app.getSharedPreferences("sonva_audio_baseline_v1", Context.MODE_PRIVATE).edit().clear().commit()

    repo.setAuraLearningEnabled(true)
    repo.saveNotificationSettings(
      NotificationSettings(
        enabled = true,
        soundEnabled = true,
        toneKey = NotificationToneOption.TONE_ONE.key,
      )
    )

    val receiver = EchoNotificationActionReceiver()
    val dismissIntent = Intent(EchoNotificationActionReceiver.ACTION_ECHO_DISMISSED)

    assertFalse(EchoAdaptivePrefs.shouldDeliverQuietly(app))
    receiver.onReceive(app, dismissIntent)
    receiver.onReceive(app, dismissIntent)
    receiver.onReceive(app, dismissIntent)
    assertEquals(3, EchoAdaptivePrefs.dismissedCount(app))
    assertEquals(3, EchoAdaptivePrefs.consecutiveDismissCount(app))
    assertTrue(EchoAdaptivePrefs.shouldDeliverQuietly(app))

    // Establish baseline, then discover new track -> quiet notification should post on silent channel
    NewAudioNotificationHelper.syncAndNotifyIfNeeded(app, listOf(track("b1")))
    NewAudioNotificationHelper.syncAndNotifyIfNeeded(app, listOf(track("b1"), track("b2", "New Drop")))
    Shadows.shadowOf(Looper.getMainLooper()).idle()

    val mgr = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    val quietNotif = Shadows.shadowOf(mgr).getNotification(NewAudioNotificationHelper.SUMMARY_NOTIFICATION_ID)
    assertNotNull(quietNotif)
    assertEquals(EchoNotificationLocalizer.ECHO_SILENT_CHANNEL_ID, quietNotif!!.channelId)

    // Opening notification restores responsive non-quiet delivery on the user's tone channel
    EchoAdaptivePrefs.onNotificationOpened(app)
    assertFalse(EchoAdaptivePrefs.shouldDeliverQuietly(app))
    assertEquals(0, EchoAdaptivePrefs.consecutiveDismissCount(app))

    NewAudioNotificationHelper.syncAndNotifyIfNeeded(app, listOf(track("b1"), track("b2"), track("b3", "Fresh Drop")))
    Shadows.shadowOf(Looper.getMainLooper()).idle()
    val restoredNotif = Shadows.shadowOf(mgr).getNotification(NewAudioNotificationHelper.SUMMARY_NOTIFICATION_ID)
    assertNotNull(restoredNotif)
    assertEquals(
      EchoNotificationLocalizer.channelIdForTone(NotificationToneOption.TONE_ONE.key),
      restoredNotif!!.channelId,
    )

    withTimeoutOrNull(3_000L) { storeJob.cancelAndJoin() }
    Unit
  }

  @Test
  fun `Disabling Aura learning stops behavioral and Echo recording, preserves history, and respects user notification settings`() = runBlocking {
    val storeJob = SupervisorJob()
    val ds = PreferenceDataStoreFactory.create(
      scope = CoroutineScope(storeJob + Dispatchers.IO),
      produceFile = { File(tempFolder.root, "aura_switch_respect.preferences_pb") },
    )
    val repo = UserPreferencesRepository.createForTesting(app, ds, autoMigrate = false)
    UserPreferencesRepository.setInstanceForTesting(repo)
    EchoNotificationLocalizer.resetForTesting(app)
    Shadows.shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    app.getSharedPreferences("sonva_audio_baseline_v1", Context.MODE_PRIVATE).edit().clear().commit()

    val auraRepo = AuraRepository(auraDb, repo, Dispatchers.Unconfined)
    repo.setAuraLearningEnabled(true)
    repo.saveNotificationSettings(
      NotificationSettings(
        enabled = true,
        soundEnabled = true,
        toneKey = NotificationToneOption.TONE_TWO.key,
      )
    )

    // Seed prior Aura history & 3 explicit Echo dismissals while learning is enabled
    val baseTs = timestampDaysAgo(0, 19)
    auraRepo.handleIncomingEvent(
      SonvaDomainEvent.TrackEndedOrTransitioned(
        trackId = "seed_t1",
        artist = "Seed Artist",
        title = "Seed Song",
        listenedMs = 180_000L,
        durationMs = 180_000L,
        completionRatio = 1.0f,
        reason = TransitionReason.COMPLETED,
        timestampMs = baseTs,
      )
    )
    val receiver = EchoNotificationActionReceiver()
    val dismissIntent = Intent(EchoNotificationActionReceiver.ACTION_ECHO_DISMISSED)
    repeat(3) { receiver.onReceive(app, dismissIntent) }
    assertEquals(1, auraDb.eventDao().count())
    assertEquals(1, auraDb.sessionDao().getRecent().size)
    assertEquals(3, EchoAdaptivePrefs.dismissedCount(app))
    assertTrue(EchoAdaptivePrefs.shouldDeliverQuietly(app))

    // Turn OFF Aura learning switch
    repo.setAuraLearningEnabled(false)

    // 1. Existing history must NOT be deleted when disabling Aura learning
    assertEquals(1, auraDb.eventDao().count())
    assertEquals(1, auraDb.sessionDao().getRecent().size)
    assertEquals(3, EchoAdaptivePrefs.dismissedCount(app))

    // 2. New behavioral events & feedback must NOT be recorded while disabled
    auraRepo.handleIncomingEvent(
      SonvaDomainEvent.TrackEndedOrTransitioned(
        trackId = "blocked_t2",
        artist = "Blocked Artist",
        title = "Blocked Song",
        listenedMs = 180_000L,
        durationMs = 180_000L,
        completionRatio = 1.0f,
        reason = TransitionReason.COMPLETED,
        timestampMs = baseTs + 60_000L,
      )
    )
    auraRepo.recordSuggestionFeedback("time_mix_EVENING", AuraSuggestionKind.CONTEXTUAL_TIME_MIX.name, AuraFeedbackOutcome.ACCEPTED)
    assertEquals(1, auraDb.eventDao().count())
    assertTrue(auraDb.feedbackDao().getRecent().isEmpty())

    // 3. Echo behavioral counters must NOT increment and adaptive quieting must NOT apply
    receiver.onReceive(app, dismissIntent)
    EchoAdaptivePrefs.onNotificationOpened(app)
    EchoAdaptivePrefs.onNotificationShown(app)
    assertEquals(3, EchoAdaptivePrefs.dismissedCount(app))
    assertEquals(3, EchoAdaptivePrefs.consecutiveDismissCount(app))
    assertEquals(0, EchoAdaptivePrefs.openedCount(app))
    assertEquals(0, EchoAdaptivePrefs.shownCount(app))
    assertFalse(EchoAdaptivePrefs.shouldDeliverQuietly(app))

    // Posting new-audio notification preserves normal sound & selected TONE_TWO channel
    NewAudioNotificationHelper.syncAndNotifyIfNeeded(app, listOf(track("s1")))
    NewAudioNotificationHelper.syncAndNotifyIfNeeded(app, listOf(track("s1"), track("s2", "Loud Drop")))
    Shadows.shadowOf(Looper.getMainLooper()).idle()

    val mgr = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    val normalNotif = Shadows.shadowOf(mgr).getNotification(NewAudioNotificationHelper.SUMMARY_NOTIFICATION_ID)
    assertNotNull(normalNotif)
    assertEquals(
      EchoNotificationLocalizer.channelIdForTone(NotificationToneOption.TONE_TWO.key),
      normalNotif!!.channelId,
    )
    assertEquals(0, EchoAdaptivePrefs.shownCount(app))

    // 4. Explicit clearAllAuraData deletes history cleanly while keeping Aura learning disabled
    auraRepo.clearAllAuraData()
    EchoAdaptivePrefs.reset(app)
    assertEquals(0, auraDb.eventDao().count())
    assertEquals(0, auraDb.sessionDao().getRecent().size)
    assertEquals(0, EchoAdaptivePrefs.dismissedCount(app))
    assertFalse(EchoAdaptivePrefs.isLearningEnabled(app))

    withTimeoutOrNull(3_000L) { storeJob.cancelAndJoin() }
    Unit
  }

  @Test
  fun `Notification settings soundEnabled false is respected independently of Aura learning switch`() = runBlocking {
    val storeJob = SupervisorJob()
    val ds = PreferenceDataStoreFactory.create(
      scope = CoroutineScope(storeJob + Dispatchers.IO),
      produceFile = { File(tempFolder.root, "echo_sound_disabled.preferences_pb") },
    )
    val repo = UserPreferencesRepository.createForTesting(app, ds, autoMigrate = false)
    UserPreferencesRepository.setInstanceForTesting(repo)
    EchoNotificationLocalizer.resetForTesting(app)
    Shadows.shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    val mgr = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    repo.saveNotificationSettings(
      NotificationSettings(
        enabled = true,
        soundEnabled = false,
        toneKey = NotificationToneOption.TONE_THREE.key,
      )
    )

    // Case A: Aura learning enabled with zero dismissals -> user's soundEnabled=false forces silent channel
    repo.setAuraLearningEnabled(true)
    app.getSharedPreferences("sonva_audio_baseline_v1", Context.MODE_PRIVATE).edit().clear().commit()
    NewAudioNotificationHelper.syncAndNotifyIfNeeded(app, listOf(track("x1")))
    NewAudioNotificationHelper.syncAndNotifyIfNeeded(app, listOf(track("x1"), track("x2", "Quiet User Choice A")))
    Shadows.shadowOf(Looper.getMainLooper()).idle()
    val notifAuraOn = Shadows.shadowOf(mgr).getNotification(NewAudioNotificationHelper.SUMMARY_NOTIFICATION_ID)
    assertNotNull(notifAuraOn)
    assertEquals(EchoNotificationLocalizer.ECHO_SILENT_CHANNEL_ID, notifAuraOn!!.channelId)

    // Case B: Aura learning disabled -> user's soundEnabled=false still routes to silent channel
    repo.setAuraLearningEnabled(false)
    app.getSharedPreferences("sonva_audio_baseline_v1", Context.MODE_PRIVATE).edit().clear().commit()
    NewAudioNotificationHelper.syncAndNotifyIfNeeded(app, listOf(track("x1"), track("x2")))
    NewAudioNotificationHelper.syncAndNotifyIfNeeded(app, listOf(track("x1"), track("x2"), track("x3", "Quiet User Choice B")))
    Shadows.shadowOf(Looper.getMainLooper()).idle()
    val notifAuraOff = Shadows.shadowOf(mgr).getNotification(NewAudioNotificationHelper.SUMMARY_NOTIFICATION_ID)
    assertNotNull(notifAuraOff)
    assertEquals(EchoNotificationLocalizer.ECHO_SILENT_CHANNEL_ID, notifAuraOff!!.channelId)

    withTimeoutOrNull(3_000L) { storeJob.cancelAndJoin() }
    Unit
  }

  @Test
  fun `Android backup rules exclude Aura raw database and Echo adaptive preferences across cloud and device transfer`() {
    val expectedExcluded = setOf(
      "database:sonva_aura.db",
      "database:sonva_aura.db-wal",
      "database:sonva_aura.db-shm",
      "database:sonva_aura.db-journal",
      "sharedpref:${EchoAdaptivePrefs.PREFS_NAME}.xml",
    )

    val fullBackupExcludes = mutableSetOf<String>()
    app.resources.getXml(R.xml.backup_rules).use { parser ->
      var eventType = parser.eventType
      while (eventType != XmlPullParser.END_DOCUMENT) {
        if (eventType == XmlPullParser.START_TAG && parser.name == "exclude") {
          val domain = parser.getAttributeValue(null, "domain").orEmpty()
          val path = parser.getAttributeValue(null, "path").orEmpty()
          fullBackupExcludes.add("$domain:$path")
        }
        eventType = parser.next()
      }
    }
    assertTrue(fullBackupExcludes.containsAll(expectedExcluded))

    val cloudExcludes = mutableSetOf<String>()
    val transferExcludes = mutableSetOf<String>()
    app.resources.getXml(R.xml.data_extraction_rules).use { parser ->
      var section: String? = null
      var eventType = parser.eventType
      while (eventType != XmlPullParser.END_DOCUMENT) {
        when (eventType) {
          XmlPullParser.START_TAG -> when (parser.name) {
            "cloud-backup", "device-transfer" -> section = parser.name
            "exclude" -> {
              val entry = "${parser.getAttributeValue(null, "domain").orEmpty()}:${parser.getAttributeValue(null, "path").orEmpty()}"
              when (section) {
                "cloud-backup" -> cloudExcludes.add(entry)
                "device-transfer" -> transferExcludes.add(entry)
              }
            }
          }
          XmlPullParser.END_TAG -> if (parser.name == "cloud-backup" || parser.name == "device-transfer") {
            section = null
          }
        }
        eventType = parser.next()
      }
    }
    assertTrue(cloudExcludes.containsAll(expectedExcluded))
    assertTrue(transferExcludes.containsAll(expectedExcluded))
  }
}
