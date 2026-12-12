package com.example

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Bundle
import android.os.Looper
import androidx.annotation.OptIn
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.AppLanguage
import com.example.data.model.AudioTrack
import com.example.data.model.NotificationSettings
import com.example.data.model.NotificationToneOption
import com.example.data.model.QueueSource
import com.example.data.preferences.UserPreferencesRepository
import com.example.playback.EchoNotificationLocalizer
import com.example.playback.MediaEngineHolder
import com.example.playback.NewAudioNotificationHelper
import com.example.playback.PlaybackService
import com.example.ui.i18n.stringsFor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@OptIn(UnstableApi::class)
class EchoNotificationLocalizationTest {

  @get:Rule
  val tempFolder = TemporaryFolder()

  private lateinit var app: Application
  private lateinit var repo: UserPreferencesRepository
  private lateinit var storeJob: Job

  @Before
  fun setUp() {
    app = ApplicationProvider.getApplicationContext()
    clearTestPrefs()
    MediaEngineHolder.resetForTesting()
    EchoNotificationLocalizer.resetForTesting(app)

    storeJob = SupervisorJob()
    val dataStore = PreferenceDataStoreFactory.create(
      scope = CoroutineScope(storeJob + Dispatchers.IO),
      produceFile = { tempFolder.newFile("echo_localization_prefs.preferences_pb") },
    )
    repo = UserPreferencesRepository.createForTesting(
      appContext = app,
      dataStore = dataStore,
      autoMigrate = false,
    )
    UserPreferencesRepository.setInstanceForTesting(repo)
    Shadows.shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    MediaEngineHolder.prepareForAppLaunch(app)
    Shadows.shadowOf(Looper.getMainLooper()).idle()
  }

  @After
  fun tearDown() {
    MediaEngineHolder.resetForTesting()
    UserPreferencesRepository.setInstanceForTesting(null)
    EchoNotificationLocalizer.resetForTesting(app)
    Shadows.shadowOf(Looper.getMainLooper()).idle()
    runBlocking {
      withTimeoutOrNull(3_000L) {
        storeJob.cancelAndJoin()
      }
    }
    clearTestPrefs()
  }

  private fun clearTestPrefs() {
    listOf(
      "media_prefs",
      "sonva_audio_baseline_v1",
      "sonva_notif_lang_cache_v1",
    ).forEach { name ->
      app.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
    }
  }

  private fun resetEchoBaseline() {
    app.getSharedPreferences("sonva_audio_baseline_v1", Context.MODE_PRIVATE)
      .edit()
      .clear()
      .commit()
  }

  private fun track(
    id: String,
    title: String = "Track $id",
    artist: String = "Artist $id",
    displayName: String = if (title.isBlank()) "" else "$title.mp3",
  ) = AudioTrack(
    id = id,
    uri = "content://media/external/audio/media/$id",
    title = title,
    artist = artist,
    album = "Album $id",
    durationMs = 180_000L,
    displayName = displayName,
    sizeBytes = 4_096L,
  )

  @Test
  fun `Echo single and multi-track notifications localize across AR, EN, and FR using selected language`() = runBlocking {
    val mgr = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    val shadowMgr = Shadows.shadowOf(mgr)

    repo.saveNotificationSettings(
      NotificationSettings(
        enabled = true,
        soundEnabled = true,
        toneKey = NotificationToneOption.TONE_ONE.key,
      )
    )

    // 1. Arabic single track + unknown metadata fallback + 2 tracks + 3 tracks + 12 tracks
    repo.setLanguage(AppLanguage.AR)
    resetEchoBaseline()
    val seed = track("seed", "Seed", "Seed Artist")
    NewAudioNotificationHelper.syncAndNotifyIfNeeded(app, listOf(seed))
    assertNull(shadowMgr.getNotification(NewAudioNotificationHelper.SUMMARY_NOTIFICATION_ID))

    val singleKnown = track("10", "سكون الليل", "أم كلثوم")
    NewAudioNotificationHelper.syncAndNotifyIfNeeded(app, listOf(seed, singleKnown))
    val arSingle = shadowMgr.getNotification(NewAudioNotificationHelper.SUMMARY_NOTIFICATION_ID)!!
    assertEquals("سكون الليل", arSingle.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString())
    assertEquals("أم كلثوم", arSingle.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString())
    assertEquals("تمت إضافة مقطع جديد", arSingle.extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString())
    assertNotNull(arSingle.contentIntent)
    assertEquals("sonva_new_audio_aura_0", arSingle.channelId)

    val arUnknown = track("11", title = "", artist = "<unknown>", displayName = "")
    NewAudioNotificationHelper.syncAndNotifyIfNeeded(app, listOf(seed, singleKnown, arUnknown))
    val arUnknownNotif = shadowMgr.getNotification(NewAudioNotificationHelper.SUMMARY_NOTIFICATION_ID)!!
    assertEquals("مقطع غير معروف", arUnknownNotif.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString())
    assertEquals("فنان غير معروف", arUnknownNotif.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString())

    val arTwo = (12..13).map { track(it.toString(), "مقطوعة $it", "فنان $it") }
    NewAudioNotificationHelper.syncAndNotifyIfNeeded(app, listOf(seed, singleKnown, arUnknown) + arTwo)
    val arTwoNotif = shadowMgr.getNotification(NewAudioNotificationHelper.SUMMARY_NOTIFICATION_ID)!!
    assertEquals("تمت إضافة مقطعين جديدين", arTwoNotif.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString())
    assertEquals("مقطوعة 12 ومقاطع أخرى", arTwoNotif.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString())

    val arTwelve = (20..31).map { track(it.toString(), "لحن $it", "فنان $it") }
    NewAudioNotificationHelper.syncAndNotifyIfNeeded(app, listOf(seed, singleKnown, arUnknown) + arTwo + arTwelve)
    val arTwelveNotif = shadowMgr.getNotification(NewAudioNotificationHelper.SUMMARY_NOTIFICATION_ID)!!
    assertEquals("تمت إضافة 12 مقطعاً جديداً", arTwelveNotif.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString())

    // 2. English
    repo.setLanguage(AppLanguage.EN)
    resetEchoBaseline()
    NewAudioNotificationHelper.syncAndNotifyIfNeeded(app, listOf(seed))
    val enUnknown = track("40", title = "", artist = "", displayName = "")
    NewAudioNotificationHelper.syncAndNotifyIfNeeded(app, listOf(seed, enUnknown))
    val enSingleNotif = shadowMgr.getNotification(NewAudioNotificationHelper.SUMMARY_NOTIFICATION_ID)!!
    assertEquals("Unknown Track", enSingleNotif.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString())
    assertEquals("Unknown Artist", enSingleNotif.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString())
    assertEquals("New track added", enSingleNotif.extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString())

    val enThree = (41..43).map { track(it.toString(), "Midnight Echo $it", "Sonva Band") }
    NewAudioNotificationHelper.syncAndNotifyIfNeeded(app, listOf(seed, enUnknown) + enThree)
    val enMultiNotif = shadowMgr.getNotification(NewAudioNotificationHelper.SUMMARY_NOTIFICATION_ID)!!
    assertEquals("3 New Tracks Added", enMultiNotif.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString())
    assertEquals("Midnight Echo 41 & more", enMultiNotif.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString())

    // 3. French
    repo.setLanguage(AppLanguage.FR)
    resetEchoBaseline()
    NewAudioNotificationHelper.syncAndNotifyIfNeeded(app, listOf(seed))
    val frUnknown = track("50", title = "", artist = "<unknown>", displayName = "")
    NewAudioNotificationHelper.syncAndNotifyIfNeeded(app, listOf(seed, frUnknown))
    val frSingleNotif = shadowMgr.getNotification(NewAudioNotificationHelper.SUMMARY_NOTIFICATION_ID)!!
    assertEquals("Piste inconnue", frSingleNotif.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString())
    assertEquals("Artiste inconnu", frSingleNotif.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString())
    assertEquals("Nouveau titre ajouté", frSingleNotif.extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString())

    val frTwo = (51..52).map { track(it.toString(), "Écho Nocturne $it", "Artiste FR") }
    NewAudioNotificationHelper.syncAndNotifyIfNeeded(app, listOf(seed, frUnknown) + frTwo)
    val frMultiNotif = shadowMgr.getNotification(NewAudioNotificationHelper.SUMMARY_NOTIFICATION_ID)!!
    assertEquals("2 nouveaux titres ajoutés", frMultiNotif.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString())
    assertEquals("Écho Nocturne 51 et plus", frMultiNotif.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString())
  }

  @Test
  fun `Echo channel updates across language switches preserve user settings and avoid duplicates`() = runBlocking {
    val mgr = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    repo.setLanguage(AppLanguage.AR)
    val soundChannelId = EchoNotificationLocalizer.ensureEchoAlertChannel(
      context = app,
      soundEnabled = true,
      toneKey = NotificationToneOption.TONE_ONE.key,
      language = AppLanguage.AR,
    )
    val silentChannelId = EchoNotificationLocalizer.ensureEchoAlertChannel(
      context = app,
      soundEnabled = false,
      toneKey = NotificationToneOption.TONE_ONE.key,
      language = AppLanguage.AR,
    )

    assertEquals("sonva_new_audio_aura_0", soundChannelId)
    assertEquals("sonva_new_audio_silent", silentChannelId)
    val arSound = mgr.getNotificationChannel(soundChannelId)!!
    assertEquals("تنبيهات الأغاني الجديدة • نبضة الأورا", arSound.name.toString())
    assertEquals(stringsFor(AppLanguage.AR).notifEchoChannelDesc, arSound.description)
    val arSilent = mgr.getNotificationChannel(silentChannelId)!!
    assertEquals("تنبيهات الأغاني الجديدة (صامت)", arSilent.name.toString())
    assertEquals(stringsFor(AppLanguage.AR).notifEchoSilentChannelDesc, arSilent.description)

    // Simulate user customizing channel importance and badge settings in Android System Settings.
    arSound.importance = NotificationManager.IMPORTANCE_LOW
    arSound.setShowBadge(false)

    // Switch to English -> existing channels update in-place; unused tone channels are not created.
    repo.setLanguage(AppLanguage.EN)
    val enSound = mgr.getNotificationChannel(soundChannelId)!!
    assertEquals("New Music Alerts • Aura Pulse", enSound.name.toString())
    assertEquals(stringsFor(AppLanguage.EN).notifEchoChannelDesc, enSound.description)
    assertEquals(NotificationManager.IMPORTANCE_LOW, enSound.importance)
    assertEquals(false, enSound.canShowBadge())
    assertNull(mgr.getNotificationChannel("sonva_new_audio_aura_2"))

    val enSilent = mgr.getNotificationChannel(silentChannelId)!!
    assertEquals("New Music Alerts (Silent)", enSilent.name.toString())
    assertEquals(stringsFor(AppLanguage.EN).notifEchoSilentChannelDesc, enSilent.description)

    // Switch to French -> existing channels update in-place again with zero duplicates.
    repo.setLanguage(AppLanguage.FR)
    val frSound = mgr.getNotificationChannel(soundChannelId)!!
    assertEquals("Alertes nouveaux titres • Impulsion Aura", frSound.name.toString())
    assertEquals(stringsFor(AppLanguage.FR).notifEchoChannelDesc, frSound.description)
    assertEquals(NotificationManager.IMPORTANCE_LOW, frSound.importance)
    assertEquals(false, frSound.canShowBadge())
    assertEquals(1, mgr.notificationChannels.count { it.id == soundChannelId })
    assertEquals(1, mgr.notificationChannels.count { it.id == silentChannelId })
  }

  @Test
  fun `PlaybackService localizes channel, standby, action labels, and transport buttons in AR, EN, and FR`() = runBlocking {
    val mgr = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    val shadowMgr = Shadows.shadowOf(mgr)

    val expectedTransportTitles = mapOf(
      AppLanguage.AR to listOf("السابق", "تشغيل", "التالي"),
      AppLanguage.EN to listOf("Previous", "Play", "Next"),
      AppLanguage.FR to listOf("Précédent", "Lire", "Suivant"),
    )
    val expectedFavTitles = mapOf(
      AppLanguage.AR to "إضافة إلى المفضلة",
      AppLanguage.EN to "Add to Favorites",
      AppLanguage.FR to "Ajouter aux favoris",
    )
    val expectedRepeatTitles = mapOf(
      AppLanguage.AR to "بدون تكرار",
      AppLanguage.EN to "Repeat Off",
      AppLanguage.FR to "Répétition désactivée",
    )

    for (language in AppLanguage.entries) {
      repo.setLanguage(language)
      MediaEngineHolder.resetForTesting()
      MediaEngineHolder.prepareForAppLaunch(app)
      val activeTrack = track("101", title = "", artist = "", displayName = "")
      val secondTrack = track("102", title = "Second", artist = "Artist 2")
      MediaEngineHolder.loadQueue(listOf(activeTrack, secondTrack), QueueSource.ALL_SONGS, 0, autoPlay = false)
      Shadows.shadowOf(Looper.getMainLooper()).idle()

      val controller = Robolectric.buildService(PlaybackService::class.java).create().startCommand(0, 0)
      try {
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val service = controller.get()
        val session = service.getSessions().first()

        // Channel localized
        val channel = mgr.getNotificationChannel(PlaybackService.CHANNEL_ID)!!
        val strings = stringsFor(language)
        assertEquals(strings.notifAudioChannelName, channel.name.toString())
        assertEquals(strings.notifAudioChannelDesc, channel.description)

        // Standby notification localized
        val standby = service.buildStandbyNotification()
        assertEquals(strings.appName, standby.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString())
        assertEquals(strings.notifAudioStandbyStatus, standby.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString())

        // Custom MediaButtonPreferences preserve icons & commands while localizing displayName
        val buttonPrefs = session.mediaButtonPreferences
        assertEquals(2, buttonPrefs.size)
        assertEquals(CommandButton.ICON_HEART_UNFILLED, buttonPrefs[0].icon)
        assertEquals(PlaybackService.ACTION_TOGGLE_FAVORITE, buttonPrefs[0].sessionCommand?.customAction)
        assertEquals(expectedFavTitles.getValue(language), buttonPrefs[0].displayName.toString())
        assertEquals(CommandButton.ICON_REPEAT_OFF, buttonPrefs[1].icon)
        assertEquals(PlaybackService.ACTION_CYCLE_REPEAT, buttonPrefs[1].sessionCommand?.customAction)
        assertEquals(expectedRepeatTitles.getValue(language), buttonPrefs[1].displayName.toString())

        // Posted Media3 notification has localized transport buttons, unknown fallbacks, and status
        val posted = shadowMgr.getNotification(PlaybackService.NOTIFICATION_ID)!!
        assertEquals(strings.notifUnknownTrack, posted.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString())
        assertEquals(strings.notifUnknownArtist, posted.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString())
        assertEquals(strings.notifPlaybackStatusPaused, posted.extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString())
        val actionTitles = posted.actions?.mapNotNull { it.title?.toString() }.orEmpty()
        expectedTransportTitles.getValue(language).forEach { expected ->
          assertTrue(
            "Expected action title '$expected' for $language in $actionTitles",
            actionTitles.contains(expected),
          )
        }
        assertTrue(actionTitles.contains(expectedFavTitles.getValue(language)))
        assertTrue(actionTitles.contains(expectedRepeatTitles.getValue(language)))
      } finally {
        controller.destroy()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
      }
    }
  }

  @Test
  fun `PlaybackService live language change updates active notification without duplicates or spurious idle posts`() = runBlocking {
    val mgr = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    val shadowMgr = Shadows.shadowOf(mgr)

    // Case 1: Idle service created without startCommand updates channel in-place but never posts standby notification.
    repo.setLanguage(AppLanguage.AR)
    val idleController = Robolectric.buildService(PlaybackService::class.java).create()
    try {
      Shadows.shadowOf(Looper.getMainLooper()).idle()
      assertNull(shadowMgr.getNotification(PlaybackService.NOTIFICATION_ID))

      repo.setLanguage(AppLanguage.FR)
      Shadows.shadowOf(Looper.getMainLooper()).idle()
      assertNull(shadowMgr.getNotification(PlaybackService.NOTIFICATION_ID))
      val frChannel = mgr.getNotificationChannel(PlaybackService.CHANNEL_ID)!!
      assertEquals(stringsFor(AppLanguage.FR).notifAudioChannelName, frChannel.name.toString())
      assertEquals(stringsFor(AppLanguage.FR).notifAudioChannelDesc, frChannel.description)
    } finally {
      idleController.destroy()
      Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    // Case 2: Active session live-updates channel, button prefs, and notification on AR -> EN switch.
    repo.setLanguage(AppLanguage.AR)
    MediaEngineHolder.loadQueue(
      listOf(
        track("202", "Desert Pulse", "Sonva Artist"),
        track("203", "Oasis Horizon", "Sonva Artist"),
      ),
      QueueSource.ALL_SONGS,
      0,
      autoPlay = false,
    )
    val activeController = Robolectric.buildService(PlaybackService::class.java).create().startCommand(0, 0)
    try {
      Shadows.shadowOf(Looper.getMainLooper()).idle()
      val service = activeController.get()
      val session = service.getSessions().first()

      assertEquals("إضافة إلى المفضلة", session.mediaButtonPreferences[0].displayName.toString())

      repo.setLanguage(AppLanguage.EN)
      Shadows.shadowOf(Looper.getMainLooper()).idle()

      val updatedChannel = mgr.getNotificationChannel(PlaybackService.CHANNEL_ID)!!
      assertEquals(stringsFor(AppLanguage.EN).notifAudioChannelName, updatedChannel.name.toString())
      assertEquals(stringsFor(AppLanguage.EN).notifAudioChannelDesc, updatedChannel.description)
      assertEquals(1, mgr.notificationChannels.count { it.id == PlaybackService.CHANNEL_ID })

      assertEquals("Add to Favorites", session.mediaButtonPreferences[0].displayName.toString())
      assertEquals("Repeat Off", session.mediaButtonPreferences[1].displayName.toString())

      val updatedNotif = shadowMgr.getNotification(PlaybackService.NOTIFICATION_ID)!!
      assertEquals("Desert Pulse", updatedNotif.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString())
      assertEquals("Sonva Artist", updatedNotif.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString())
      assertEquals("Paused", updatedNotif.extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString())
      val updatedActionTitles = updatedNotif.actions?.mapNotNull { it.title?.toString() }.orEmpty()
      assertTrue(updatedActionTitles.containsAll(listOf("Previous", "Play", "Next", "Add to Favorites", "Repeat Off")))
    } finally {
      activeController.destroy()
      Shadows.shadowOf(Looper.getMainLooper()).idle()
    }
  }

  @Test
  fun `Favorite, Repeat, Pause states localize cleanly and disabled Echo skips posting`() = runBlocking {
    val mgr = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    val shadowMgr = Shadows.shadowOf(mgr)

    // 1. Disabled Echo setting never posts notification even when new tracks appear.
    repo.setLanguage(AppLanguage.FR)
    repo.saveNotificationSettings(NotificationSettings(enabled = false, soundEnabled = true))
    resetEchoBaseline()
    val first = track("301", "Première", "Artiste")
    NewAudioNotificationHelper.syncAndNotifyIfNeeded(app, listOf(first))
    val added = track("302", "Deuxième", "Artiste")
    NewAudioNotificationHelper.syncAndNotifyIfNeeded(app, listOf(first, added))
    assertNull(shadowMgr.getNotification(NewAudioNotificationHelper.SUMMARY_NOTIFICATION_ID))

    // 2. Playing / Pause / Favorite / Repeat state transitions localize in EN, FR, AR.
    MediaEngineHolder.loadQueue(
      listOf(
        track("303", "Horizon", "Sonva"),
        track("304", "Dusk", "Sonva"),
      ),
      QueueSource.ALL_SONGS,
      0,
      autoPlay = true,
    )
    val controller = Robolectric.buildService(PlaybackService::class.java).create().startCommand(0, 0)
    try {
      Shadows.shadowOf(Looper.getMainLooper()).idle()
      val service = controller.get()
      val session = service.getSessions().first()

      MediaEngineHolder.toggleFavoriteForCurrent()
      MediaEngineHolder.cycleRepeatMode()
      Shadows.shadowOf(Looper.getMainLooper()).idle()

      assertEquals("Retirer des favoris", session.mediaButtonPreferences[0].displayName.toString())
      assertEquals("Répéter ce titre", session.mediaButtonPreferences[1].displayName.toString())

      val frPlaying = shadowMgr.getNotification(PlaybackService.NOTIFICATION_ID)!!
      val frActions = frPlaying.actions?.mapNotNull { it.title?.toString() }.orEmpty()
      assertTrue(frActions.contains("Pause"))
      assertTrue(frActions.contains("Retirer des favoris"))
      assertTrue(frActions.contains("Répéter ce titre"))
      val frSubText = frPlaying.extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()
      assertTrue(
        frSubText == stringsFor(AppLanguage.FR).nowPlaying ||
          frSubText == stringsFor(AppLanguage.FR).notifPlaybackStatusBuffering
      )

      repo.setLanguage(AppLanguage.AR)
      Shadows.shadowOf(Looper.getMainLooper()).idle()
      assertEquals("إزالة من المفضلة", session.mediaButtonPreferences[0].displayName.toString())
      assertEquals("تكرار المقطع", session.mediaButtonPreferences[1].displayName.toString())
      val arPlaying = shadowMgr.getNotification(PlaybackService.NOTIFICATION_ID)!!
      val arActions = arPlaying.actions?.mapNotNull { it.title?.toString() }.orEmpty()
      assertTrue(arActions.contains("إيقاف مؤقت"))
      assertTrue(arActions.contains("إزالة من المفضلة"))
      assertTrue(arActions.contains("تكرار المقطع"))

      repo.setLanguage(AppLanguage.EN)
      MediaEngineHolder.cycleRepeatMode()
      Shadows.shadowOf(Looper.getMainLooper()).idle()
      assertEquals("Remove from Favorites", session.mediaButtonPreferences[0].displayName.toString())
      assertEquals("Repeat All", session.mediaButtonPreferences[1].displayName.toString())
    } finally {
      controller.destroy()
      Shadows.shadowOf(Looper.getMainLooper()).idle()
    }
  }
}
