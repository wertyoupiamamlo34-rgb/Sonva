package com.example.playback

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.MainActivity
import com.example.R
import com.example.data.media.MediaStoreRepository
import com.example.data.model.AppLanguage
import com.example.data.model.AudioTrack
import com.example.data.preferences.UserPreferencesRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * Local-only responsiveness tracker for Echo new-audio notifications.
 *
 * Counts **explicit** notification dismissals received via `setDeleteIntent`
 * ([EchoNotificationActionReceiver.ACTION_ECHO_DISMISSED]). Unopened notifications left
 * untouched in the system shade are NOT treated as confirmed dismissals.
 * Opening an Echo notification resets the consecutive-dismissal streak.
 */
object EchoAdaptivePrefs {
  const val PREFS_NAME = "sonva_echo_adaptive_v1"
  private const val KEY_SHOWN = "echo_shown_count"
  private const val KEY_OPENED = "echo_opened_count"
  private const val KEY_DISMISSED = "echo_dismissed_count"
  private const val KEY_CONSECUTIVE_DISMISS = "echo_consecutive_dismiss"
  private const val KEY_LEARNING_ENABLED_MIRROR = "aura_learning_enabled_mirror_v1"

  @Volatile
  private var cachedLearningEnabled: Boolean? = null

  internal fun syncLearningEnabled(context: Context?, enabled: Boolean) {
    cachedLearningEnabled = enabled
    context?.applicationContext
      ?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      ?.edit()
      ?.putBoolean(KEY_LEARNING_ENABLED_MIRROR, enabled)
      ?.apply()
  }

  fun isLearningEnabled(context: Context): Boolean {
    cachedLearningEnabled?.let { return it }
    val persisted = runCatching {
      context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .getBoolean(KEY_LEARNING_ENABLED_MIRROR, true)
    }.getOrDefault(true)
    cachedLearningEnabled = persisted
    return persisted
  }

  fun shouldDeliverQuietly(context: Context): Boolean {
    if (!isLearningEnabled(context)) return false
    val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val consecutive = sp.getInt(KEY_CONSECUTIVE_DISMISS, 0)
    val dismissed = sp.getInt(KEY_DISMISSED, 0)
    val opened = sp.getInt(KEY_OPENED, 0)
    return consecutive >= 3 || (dismissed >= 4 && opened == 0)
  }

  fun shownCount(context: Context): Int =
    context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getInt(KEY_SHOWN, 0)

  fun openedCount(context: Context): Int =
    context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getInt(KEY_OPENED, 0)

  fun dismissedCount(context: Context): Int =
    context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getInt(KEY_DISMISSED, 0)

  fun consecutiveDismissCount(context: Context): Int =
    context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getInt(KEY_CONSECUTIVE_DISMISS, 0)

  fun onNotificationShown(context: Context) {
    if (!isLearningEnabled(context)) return
    val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    sp.edit().putInt(KEY_SHOWN, sp.getInt(KEY_SHOWN, 0) + 1).apply()
  }

  fun onNotificationOpened(context: Context) {
    if (!isLearningEnabled(context)) return
    val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    sp.edit()
      .putInt(KEY_OPENED, sp.getInt(KEY_OPENED, 0) + 1)
      .putInt(KEY_CONSECUTIVE_DISMISS, 0)
      .apply()
  }

  fun onNotificationDismissed(context: Context) {
    if (!isLearningEnabled(context)) return
    val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    sp.edit()
      .putInt(KEY_DISMISSED, sp.getInt(KEY_DISMISSED, 0) + 1)
      .putInt(KEY_CONSECUTIVE_DISMISS, sp.getInt(KEY_CONSECUTIVE_DISMISS, 0) + 1)
      .apply()
  }

  fun reset(context: Context) {
    context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      .edit()
      .remove(KEY_SHOWN)
      .remove(KEY_OPENED)
      .remove(KEY_DISMISSED)
      .remove(KEY_CONSECUTIVE_DISMISS)
      .apply()
  }

  internal fun resetForTesting(context: Context? = null) {
    cachedLearningEnabled = null
    context?.applicationContext
      ?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      ?.edit()
      ?.clear()
      ?.commit()
  }
}

object NewAudioNotificationHelper {

  private const val PREFS_NAME = "sonva_audio_baseline_v1"
  private const val KEY_KNOWN_TRACKS = "known_audio_tracks_v1"
  private const val KEY_BASELINE_READY = "audio_library_baseline_ready_v1"
  internal const val SUMMARY_NOTIFICATION_ID = 4100
  const val EXTRA_FROM_ECHO_NOTIFICATION = "com.example.echo.EXTRA_FROM_NOTIFICATION"
  private val baselineMutex = Mutex()

  suspend fun syncAndNotifyIfNeeded(context: Context, tracks: List<AudioTrack>) {
    val prefsRepo = UserPreferencesRepository.getInstance(context)
    val settings = prefsRepo.notificationSettingsFlow.first()
    val auraEnabled = runCatching { prefsRepo.auraLearningEnabledFlow.first() }.getOrDefault(true)
    val language = EchoNotificationLocalizer.resolveLanguage(context)
    val appCtx = context.applicationContext
    EchoAdaptivePrefs.syncLearningEnabled(appCtx, auraEnabled)

    val newTracks: List<AudioTrack> = withContext(Dispatchers.IO) {
      baselineMutex.withLock {
        val sp = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val currentKeys = tracks.map { trackKey(it) }.toSet()
        val baselineReady = sp.getBoolean(KEY_BASELINE_READY, false)
        val knownKeys = sp.getStringSet(KEY_KNOWN_TRACKS, emptySet()) ?: emptySet()

        if (!baselineReady) {
          sp.edit()
            .putBoolean(KEY_BASELINE_READY, true)
            .putStringSet(KEY_KNOWN_TRACKS, currentKeys)
            .apply()
          return@withLock emptyList()
        }

        EchoNotificationLocalizer.syncExistingAudioChannels(appCtx, language)

        val discovered = tracks.filter { !knownKeys.contains(trackKey(it)) }
        sp.edit().putStringSet(KEY_KNOWN_TRACKS, currentKeys).apply()
        discovered
      }
    }

    if (newTracks.isEmpty() || !settings.enabled || !hasPostNotificationPermission(appCtx)) {
      return
    }

    val quietByAura = auraEnabled && EchoAdaptivePrefs.shouldDeliverQuietly(appCtx)
    val effectiveSoundEnabled = settings.soundEnabled && !quietByAura

    showNotification(
      context = appCtx,
      newTracks = newTracks,
      soundEnabled = effectiveSoundEnabled,
      toneKey = settings.toneKey,
      language = language,
      auraLearningEnabled = auraEnabled,
    )
  }

  fun previewTone(context: Context, toneKey: String): MediaPlayer? {
    return runCatching {
      MediaPlayer.create(context, EchoNotificationLocalizer.rawResForTone(toneKey))?.apply {
        setOnCompletionListener { runCatching { release() } }
        start()
      }
    }.getOrNull()
  }

  internal fun showNotification(
    context: Context,
    newTracks: List<AudioTrack>,
    soundEnabled: Boolean,
    toneKey: String,
    language: AppLanguage = EchoNotificationLocalizer.resolveLanguageImmediate(context),
    auraLearningEnabled: Boolean = EchoAdaptivePrefs.isLearningEnabled(context),
  ) {
    val appCtx = context.applicationContext
    val mgr = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    val channelId = EchoNotificationLocalizer.ensureEchoAlertChannel(
      context = appCtx,
      soundEnabled = soundEnabled,
      toneKey = toneKey,
      language = language,
    )

    val openIntent = PendingIntent.getActivity(
      appCtx,
      4100,
      Intent(appCtx, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        putExtra(EXTRA_FROM_ECHO_NOTIFICATION, true)
      },
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    val dismissIntent = PendingIntent.getBroadcast(
      appCtx,
      4101,
      Intent(appCtx, EchoNotificationActionReceiver::class.java).apply {
        action = EchoNotificationActionReceiver.ACTION_ECHO_DISMISSED
      },
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    val content = EchoNotificationLocalizer.buildNewAudioContent(newTracks, language)

    val builder = NotificationCompat.Builder(appCtx, channelId)
      .setSmallIcon(R.drawable.ic_notification)
      .setContentTitle(content.title)
      .setContentText(content.text)
      .setAutoCancel(true)
      .setContentIntent(openIntent)
      .setDeleteIntent(dismissIntent)
    if (!content.subText.isNullOrBlank()) {
      builder.setSubText(content.subText)
    }

    mgr.notify(SUMMARY_NOTIFICATION_ID, builder.build())
    if (auraLearningEnabled) {
      EchoAdaptivePrefs.onNotificationShown(appCtx)
      com.example.playback.events.SonvaEventBus.emit(
        com.example.playback.events.SonvaDomainEvent.EchoNotificationInteraction(
          outcome = "shown",
          trackCount = newTracks.size,
        )
      )
    }
  }

  private fun trackKey(track: AudioTrack): String = "${track.id}:${track.sizeBytes}"

  private fun hasPostNotificationPermission(context: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED
    } else true
  }
}

class NewAudioMonitorWorker(
  appContext: Context,
  params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

  override suspend fun doWork(): Result {
    val repo = UserPreferencesRepository.getInstance(applicationContext)
    val settings = repo.notificationSettingsFlow.first()
    if (!settings.enabled || !MediaStoreRepository.hasAudioPermission(applicationContext)) {
      return Result.success()
    }
    val tracks = MediaStoreRepository.scanAudio(applicationContext)
    NewAudioNotificationHelper.syncAndNotifyIfNeeded(applicationContext, tracks)
    return Result.success()
  }
}

object NewAudioMonitorScheduler {

  private const val WORK_NAME = "sonva_new_audio_monitor_work"

  fun syncSchedule(context: Context, enabled: Boolean) {
    val wm = WorkManager.getInstance(context.applicationContext)
    if (!enabled) {
      wm.cancelUniqueWork(WORK_NAME)
      return
    }
    val request = PeriodicWorkRequestBuilder<NewAudioMonitorWorker>(15, TimeUnit.MINUTES)
      .build()
    wm.enqueueUniquePeriodicWork(
      WORK_NAME,
      ExistingPeriodicWorkPolicy.UPDATE,
      request,
    )
  }
}
