package com.example.playback

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.net.Uri
import android.os.Build
import androidx.annotation.RequiresApi
import com.example.R
import com.example.data.model.AppLanguage
import com.example.data.model.AudioTrack
import com.example.data.model.NotificationToneOption
import com.example.data.preferences.UserPreferencesRepository
import com.example.ui.i18n.stringsFor
import kotlinx.coroutines.flow.first
import java.util.Locale

data class LocalizedNotificationContent(
  val title: String,
  val text: String,
  val subText: String?,
)

/**
 * Shared localization and non-destructive NotificationChannel coordinator for SONVA's
 * audio notifications (PlaybackService media session & Echo new-audio alerts).
 */
object EchoNotificationLocalizer {

  const val AUDIO_PLAYBACK_CHANNEL_ID = PlaybackService.CHANNEL_ID
  const val ECHO_SILENT_CHANNEL_ID = "sonva_new_audio_silent"

  private const val LANG_CACHE_PREFS = "sonva_notif_lang_cache_v1"
  private const val KEY_LANG_CODE = "app_language_code"

  @Volatile
  private var cachedLanguage: AppLanguage? = null

  fun updateCachedLanguage(context: Context?, language: AppLanguage) {
    cachedLanguage = language
    context?.applicationContext
      ?.getSharedPreferences(LANG_CACHE_PREFS, Context.MODE_PRIVATE)
      ?.edit()
      ?.putString(KEY_LANG_CODE, language.code)
      ?.apply()
  }

  fun resolveLanguageImmediate(context: Context): AppLanguage {
    cachedLanguage?.let { return it }
    val persistedCode = runCatching {
      context.applicationContext
        .getSharedPreferences(LANG_CACHE_PREFS, Context.MODE_PRIVATE)
        .getString(KEY_LANG_CODE, null)
    }.getOrNull()
    return AppLanguage.fromCode(persistedCode).also { cachedLanguage = it }
  }

  suspend fun resolveLanguage(context: Context): AppLanguage {
    val resolved = runCatching {
      UserPreferencesRepository.getInstance(context.applicationContext).languageFlow.first()
    }.getOrDefault(resolveLanguageImmediate(context))
    updateCachedLanguage(context, resolved)
    return resolved
  }

  internal fun resetForTesting(context: Context? = null) {
    cachedLanguage = null
    context?.applicationContext
      ?.getSharedPreferences(LANG_CACHE_PREFS, Context.MODE_PRIVATE)
      ?.edit()
      ?.clear()
      ?.commit()
  }

  fun rawResForTone(toneKey: String): Int = when (NotificationToneOption.fromKey(toneKey)) {
    NotificationToneOption.TONE_ONE -> R.raw.sonva_energy_aura_0
    NotificationToneOption.TONE_TWO -> R.raw.sonva_energy_aura_1
    NotificationToneOption.TONE_THREE -> R.raw.sonva_energy_aura_2
  }

  fun channelIdForTone(toneKey: String): String = when (NotificationToneOption.fromKey(toneKey)) {
    NotificationToneOption.TONE_ONE -> "sonva_new_audio_aura_0"
    NotificationToneOption.TONE_TWO -> "sonva_new_audio_aura_1"
    NotificationToneOption.TONE_THREE -> "sonva_new_audio_aura_2"
  }

  fun audioChannelName(language: AppLanguage): String = stringsFor(language).notifAudioChannelName

  fun audioChannelDescription(language: AppLanguage): String = stringsFor(language).notifAudioChannelDesc

  fun echoChannelName(soundEnabled: Boolean, toneKey: String, language: AppLanguage): String {
    val strings = stringsFor(language)
    return if (soundEnabled) {
      val toneTitle = NotificationToneOption.fromKey(toneKey).titleFor(language)
      String.format(Locale.US, strings.notifEchoChannelNameWithToneFmt, toneTitle)
    } else {
      strings.notifEchoSilentChannelName
    }
  }

  fun echoChannelDescription(soundEnabled: Boolean, language: AppLanguage): String {
    val strings = stringsFor(language)
    return if (soundEnabled) strings.notifEchoChannelDesc else strings.notifEchoSilentChannelDesc
  }

  /**
   * Ensures the MediaSession audio playback channel exists and updates its localized name and
   * description in place without deleting the channel or resetting user importance/preferences.
   */
  fun ensureAudioPlaybackChannel(context: Context, language: AppLanguage): String {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
      if (mgr != null) {
        createOrUpdateChannelInPlace(
          mgr = mgr,
          channelId = AUDIO_PLAYBACK_CHANNEL_ID,
          name = audioChannelName(language),
          descriptionText = audioChannelDescription(language),
          defaultImportance = NotificationManager.IMPORTANCE_LOW,
        ) {
          setShowBadge(false)
        }
      }
    }
    return AUDIO_PLAYBACK_CHANNEL_ID
  }

  /**
   * Ensures the Echo new-audio notification channel exists for the selected tone/sound mode and
   * updates its localized name and description in place without resetting user overrides.
   */
  fun ensureEchoAlertChannel(
    context: Context,
    soundEnabled: Boolean,
    toneKey: String,
    language: AppLanguage,
  ): String {
    val channelId = if (soundEnabled) channelIdForTone(toneKey) else ECHO_SILENT_CHANNEL_ID
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
      if (mgr != null) {
        createOrUpdateChannelInPlace(
          mgr = mgr,
          channelId = channelId,
          name = echoChannelName(soundEnabled, toneKey, language),
          descriptionText = echoChannelDescription(soundEnabled, language),
          defaultImportance = NotificationManager.IMPORTANCE_DEFAULT,
        ) {
          if (soundEnabled) {
            val uri = Uri.parse("android.resource://${context.packageName}/${rawResForTone(toneKey)}")
            setSound(
              uri,
              AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build(),
            )
          } else {
            setSound(null, null)
          }
        }
      }
    }
    return channelId
  }

  /**
   * Updates only already-created audio notification channels to reflect [language] in place,
   * never creating unused channels, deleting existing channels, or posting notifications.
   */
  fun syncExistingAudioChannels(context: Context, language: AppLanguage) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
    val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

    if (mgr.getNotificationChannel(AUDIO_PLAYBACK_CHANNEL_ID) != null) {
      ensureAudioPlaybackChannel(context, language)
    }
    if (mgr.getNotificationChannel(ECHO_SILENT_CHANNEL_ID) != null) {
      ensureEchoAlertChannel(
        context = context,
        soundEnabled = false,
        toneKey = NotificationToneOption.TONE_ONE.key,
        language = language,
      )
    }
    NotificationToneOption.entries.forEach { tone ->
      val toneChannelId = channelIdForTone(tone.key)
      if (mgr.getNotificationChannel(toneChannelId) != null) {
        ensureEchoAlertChannel(
          context = context,
          soundEnabled = true,
          toneKey = tone.key,
          language = language,
        )
      }
    }
  }

  @RequiresApi(Build.VERSION_CODES.O)
  private inline fun createOrUpdateChannelInPlace(
    mgr: NotificationManager,
    channelId: String,
    name: String,
    descriptionText: String,
    defaultImportance: Int,
    initialSetup: NotificationChannel.() -> Unit,
  ) {
    val existing = mgr.getNotificationChannel(channelId)
    if (existing != null) {
      val currentName = existing.name?.toString()
      val currentDesc = existing.description
      if (currentName == name && currentDesc == descriptionText) {
        return
      }
      val updated = NotificationChannel(channelId, name, existing.importance).apply {
        description = descriptionText
        setShowBadge(existing.canShowBadge())
        setSound(existing.sound, existing.audioAttributes)
        enableLights(existing.shouldShowLights())
        lightColor = existing.lightColor
        enableVibration(existing.shouldVibrate())
        existing.vibrationPattern?.let { vibrationPattern = it }
        lockscreenVisibility = existing.lockscreenVisibility
        setBypassDnd(existing.canBypassDnd())
      }
      mgr.createNotificationChannel(updated)
      return
    }

    val created = NotificationChannel(channelId, name, defaultImportance).apply {
      description = descriptionText
      initialSetup()
    }
    mgr.createNotificationChannel(created)
  }

  fun buildNewAudioContent(
    newTracks: List<AudioTrack>,
    language: AppLanguage,
  ): LocalizedNotificationContent {
    val strings = stringsFor(language)
    if (newTracks.isEmpty()) {
      return LocalizedNotificationContent(
        title = strings.notifEchoChannelName,
        text = strings.notifEchoNewTrackLabel,
        subText = null,
      )
    }
    val first = newTracks.first()
    val firstTitle = resolveTrackTitle(first, language)
    if (newTracks.size == 1) {
      return LocalizedNotificationContent(
        title = firstTitle,
        text = resolveTrackArtist(first, language),
        subText = strings.notifEchoNewTrackLabel,
      )
    }

    val count = newTracks.size
    val title = when {
      count == 2 -> strings.notifEchoNewTracksTwoTitle
      language == AppLanguage.AR && count >= 11 ->
        String.format(Locale.US, strings.notifEchoNewTracksMoreFmt, count)
      else ->
        String.format(Locale.US, strings.notifEchoNewTracksTitleFmt, count)
    }
    val text = String.format(Locale.US, strings.notifEchoTrackAndMoreFmt, firstTitle)
    return LocalizedNotificationContent(
      title = title,
      text = text,
      subText = strings.notifEchoChannelName,
    )
  }

  fun resolveTrackTitle(track: AudioTrack, language: AppLanguage): String =
    resolveMediaTitle(track.displayTitle, language)

  fun resolveTrackArtist(track: AudioTrack, language: AppLanguage): String =
    resolveMediaArtist(track.displayArtist, language)

  fun resolveMediaTitle(rawTitle: CharSequence?, language: AppLanguage): String {
    val trimmed = rawTitle?.toString()?.trim().orEmpty()
    return if (trimmed.isEmpty() || trimmed == "Unknown Track" || trimmed == "<unknown>") {
      stringsFor(language).notifUnknownTrack
    } else {
      trimmed
    }
  }

  fun resolveMediaArtist(rawArtist: CharSequence?, language: AppLanguage): String {
    val trimmed = rawArtist?.toString()?.trim().orEmpty()
    return if (trimmed.isEmpty() || trimmed == "Unknown Artist" || trimmed == "<unknown>") {
      stringsFor(language).notifUnknownArtist
    } else {
      trimmed
    }
  }

  fun standbyTitle(language: AppLanguage): String = stringsFor(language).appName

  fun standbyStatus(language: AppLanguage): String = stringsFor(language).notifAudioStandbyStatus

  fun playbackStatus(
    isPlaying: Boolean,
    playWhenReady: Boolean,
    playbackState: Int,
    language: AppLanguage,
  ): String {
    val strings = stringsFor(language)
    return when {
      isPlaying -> strings.nowPlaying
      playWhenReady && playbackState == androidx.media3.common.Player.STATE_BUFFERING ->
        strings.notifPlaybackStatusBuffering
      playWhenReady -> strings.nowPlaying
      else -> strings.notifPlaybackStatusPaused
    }
  }

  fun favoriteActionLabel(isFavorite: Boolean, language: AppLanguage): String {
    val strings = stringsFor(language)
    return if (isFavorite) strings.removeFromFavorites else strings.addToFavorites
  }

  fun repeatActionLabel(repeatMode: Int, language: AppLanguage): String {
    val strings = stringsFor(language)
    return when (repeatMode) {
      1 -> strings.repeatOne
      2 -> strings.repeatAll
      else -> strings.repeatOff
    }
  }
}
