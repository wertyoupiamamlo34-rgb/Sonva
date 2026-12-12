package com.example.playback

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.CacheBitmapLoader
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaNotification
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.example.MainActivity
import com.example.R
import com.example.data.model.AppLanguage
import com.example.data.preferences.UserPreferencesRepository
import com.example.ui.i18n.stringsFor
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {

  companion object {
    const val CHANNEL_ID = "media_playback_channel_v2"
    const val NOTIFICATION_ID = 1001
    const val ACTION_TOGGLE_FAVORITE = "app.sonva.session.TOGGLE_FAVORITE"
    const val ACTION_CYCLE_REPEAT = "app.sonva.session.CYCLE_REPEAT"
  }

  private lateinit var player: ExoPlayer
  private var mediaSession: MediaSession? = null
  private val handler = Handler(Looper.getMainLooper())
  private val serviceJob = SupervisorJob()
  private val serviceScope = CoroutineScope(serviceJob + Dispatchers.Main.immediate)

  @Volatile
  private var currentLanguage: AppLanguage = AppLanguage.AR
  private var hasPostedStandbyNotification = false

  private var tickCount = 0
  private val ticker = object : Runnable {
    override fun run() {
      MediaEngineHolder.emitPlaybackState()
      tickCount++
      if (tickCount % 4 == 0 && ::player.isInitialized && player.isPlaying) {
        MediaEngineHolder.persistPlaybackProgress()
      }
      handler.postDelayed(this, 500L)
    }
  }

  override fun onCreate() {
    super.onCreate()
    currentLanguage = EchoNotificationLocalizer.resolveLanguageImmediate(this)
    createNotificationChannel()

    val notificationProvider = SonvaAudioMediaNotificationProvider(
      context = this,
      languageProvider = { currentLanguage },
    ).apply {
      setSmallIcon(R.drawable.ic_notification)
    }
    setMediaNotificationProvider(notificationProvider)

    player = MediaEngineHolder.getOrCreatePlayer(this)

    val openAppIntent = PendingIntent.getActivity(
      this,
      10,
      Intent(this, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
      },
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    val session = MediaSession.Builder(this, player)
      .setId("sonva_audio_session")
      .setSessionActivity(openAppIntent)
      .setBitmapLoader(CacheBitmapLoader(SonvaMediaBitmapLoader(this)))
      .setCallback(SonvaAudioSessionCallback())
      .setMediaButtonPreferences(buildMediaButtonPreferences())
      .build()
    mediaSession = session
    addSession(session)

    MediaEngineHolder.attachServiceSession(
      context = this,
      exoPlayer = player,
      session = session,
      notificationUpdater = ::refreshSessionNotification,
    )

    serviceScope.launch {
      UserPreferencesRepository.getInstance(this@PlaybackService)
        .languageFlow
        .distinctUntilChanged()
        .collect { lang ->
          EchoNotificationLocalizer.updateCachedLanguage(this@PlaybackService, lang)
          if (lang != currentLanguage) {
            currentLanguage = lang
            createNotificationChannel()
            refreshNotificationForLanguageChange()
          }
        }
    }

    handler.post(ticker)
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    if (::player.isInitialized && player.mediaItemCount == 0) {
      val promoted = tryStartForegroundStandby()
      if (!promoted) {
        stopSelf(startId)
        return START_NOT_STICKY
      }
    }
    val result = super.onStartCommand(intent, flags, startId)
    refreshSessionNotification()
    return result
  }

  private fun tryStartForegroundStandby(): Boolean {
    return runCatching {
      val fgType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
      } else {
        0
      }
      ServiceCompat.startForeground(
        this,
        NOTIFICATION_ID,
        buildStandbyNotification(),
        fgType,
      )
      hasPostedStandbyNotification = true
      true
    }.getOrDefault(false)
  }

  override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

  override fun onTaskRemoved(rootIntent: Intent?) {
    MediaEngineHolder.persistPlaybackProgress()
    if (!isPlaybackOngoing) {
      pauseAllPlayersAndStopSelf()
    }
    super.onTaskRemoved(rootIntent)
  }

  override fun onDestroy() {
    serviceJob.cancel()
    handler.removeCallbacks(ticker)
    val attachedPlayer = if (::player.isInitialized) player else null
    MediaEngineHolder.detachFromService(attachedPlayer)
    runCatching {
      mediaSession?.let {
        removeSession(it)
        it.release()
      }
    }
    mediaSession = null
    runCatching { attachedPlayer?.release() }
    super.onDestroy()
  }

  private fun refreshNotificationForLanguageChange() {
    val session = mediaSession ?: return
    session.setMediaButtonPreferences(buildMediaButtonPreferences())
    if (::player.isInitialized && player.mediaItemCount > 0) {
      hasPostedStandbyNotification = false
      onUpdateNotification(session, player.playWhenReady)
    } else if (hasPostedStandbyNotification) {
      val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
      mgr?.notify(NOTIFICATION_ID, buildStandbyNotification())
    }
  }

  private fun refreshSessionNotification() {
    val postRefresh = Runnable {
      val session = mediaSession ?: return@Runnable
      session.setMediaButtonPreferences(buildMediaButtonPreferences())
      if (::player.isInitialized && player.mediaItemCount > 0) {
        hasPostedStandbyNotification = false
        onUpdateNotification(session, player.playWhenReady)
      }
    }
    if (Looper.myLooper() == Looper.getMainLooper()) {
      postRefresh.run()
    } else {
      handler.post(postRefresh)
    }
  }

  private fun buildMediaButtonPreferences(): ImmutableList<CommandButton> {
    val snapshot = MediaEngineHolder.playbackState.value
    val lang = currentLanguage
    val favIcon = if (snapshot.isFavorite) {
      CommandButton.ICON_HEART_FILLED
    } else {
      CommandButton.ICON_HEART_UNFILLED
    }
    val repeatIcon = when (snapshot.repeatMode) {
      1 -> CommandButton.ICON_REPEAT_ONE
      2 -> CommandButton.ICON_REPEAT_ALL
      else -> CommandButton.ICON_REPEAT_OFF
    }
    val favButton = CommandButton.Builder(favIcon)
      .setDisplayName(EchoNotificationLocalizer.favoriteActionLabel(snapshot.isFavorite, lang))
      .setSessionCommand(SessionCommand(ACTION_TOGGLE_FAVORITE, Bundle.EMPTY))
      .setSlots(CommandButton.SLOT_BACK_SECONDARY)
      .build()
    val repeatButton = CommandButton.Builder(repeatIcon)
      .setDisplayName(EchoNotificationLocalizer.repeatActionLabel(snapshot.repeatMode, lang))
      .setSessionCommand(SessionCommand(ACTION_CYCLE_REPEAT, Bundle.EMPTY))
      .setSlots(CommandButton.SLOT_FORWARD_SECONDARY)
      .build()
    return ImmutableList.of(favButton, repeatButton)
  }

  private inner class SonvaAudioSessionCallback : MediaSession.Callback {

    override fun onConnect(
      session: MediaSession,
      controller: MediaSession.ControllerInfo,
    ): MediaSession.ConnectionResult {
      val sessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
        .add(SessionCommand(ACTION_TOGGLE_FAVORITE, Bundle.EMPTY))
        .add(SessionCommand(ACTION_CYCLE_REPEAT, Bundle.EMPTY))
        .build()
      return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
        .setAvailableSessionCommands(sessionCommands)
        .setMediaButtonPreferences(buildMediaButtonPreferences())
        .build()
    }

    override fun onCustomCommand(
      session: MediaSession,
      controller: MediaSession.ControllerInfo,
      customCommand: SessionCommand,
      args: Bundle,
    ): ListenableFuture<SessionResult> {
      return when (customCommand.customAction) {
        ACTION_TOGGLE_FAVORITE -> {
          MediaEngineHolder.toggleFavoriteForCurrent()
          refreshSessionNotification()
          Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }
        ACTION_CYCLE_REPEAT -> {
          MediaEngineHolder.cycleRepeatMode()
          refreshSessionNotification()
          Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }
        else -> super.onCustomCommand(session, controller, customCommand, args)
      }
    }
  }

  internal fun buildStandbyNotification(): Notification {
    val lang = currentLanguage
    val openAppIntent = PendingIntent.getActivity(
      this,
      0,
      Intent(this, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
      },
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
    return NotificationCompat.Builder(this, CHANNEL_ID)
      .setSmallIcon(R.drawable.ic_notification)
      .setContentTitle(EchoNotificationLocalizer.standbyTitle(lang))
      .setContentText(EchoNotificationLocalizer.standbyStatus(lang))
      .setContentIntent(openAppIntent)
      .setOnlyAlertOnce(true)
      .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
      .build()
  }

  private fun createNotificationChannel() {
    EchoNotificationLocalizer.ensureAudioPlaybackChannel(this, currentLanguage)
  }

  private class SonvaAudioMediaNotificationProvider(
    context: Context,
    private val languageProvider: () -> AppLanguage,
  ) : DefaultMediaNotificationProvider(
    context,
    NotificationIdProvider { NOTIFICATION_ID },
    CHANNEL_ID,
    R.string.notification_channel_audio,
  ) {

    override fun getMediaButtons(
      session: MediaSession,
      playerCommands: Player.Commands,
      customLayout: ImmutableList<CommandButton>,
      showPauseButton: Boolean,
    ): ImmutableList<CommandButton> {
      val baseButtons = super.getMediaButtons(session, playerCommands, customLayout, showPauseButton)
      val strings = stringsFor(languageProvider())
      val localized = ImmutableList.builder<CommandButton>()
      for (button in baseButtons) {
        if (button.sessionCommand != null) {
          localized.add(button)
          continue
        }
        val localizedName = when (button.playerCommand) {
          Player.COMMAND_PLAY_PAUSE ->
            if (showPauseButton) strings.notifActionPause else strings.notifActionPlay
          Player.COMMAND_SEEK_TO_PREVIOUS,
          Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> strings.notifActionPrevious
          Player.COMMAND_SEEK_TO_NEXT,
          Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> strings.notifActionNext
          else -> button.displayName
        }
        val builder = CommandButton.Builder(button.icon)
          .setPlayerCommand(button.playerCommand)
          .setDisplayName(localizedName)
          .setEnabled(button.isEnabled)
          .setExtras(button.extras)
        val slotArr = button.slots.toArray()
        if (slotArr.isNotEmpty()) {
          builder.setSlots(*slotArr)
        }
        localized.add(builder.build())
      }
      return localized.build()
    }

    override fun addNotificationActions(
      mediaSession: MediaSession,
      mediaButtons: ImmutableList<CommandButton>,
      builder: NotificationCompat.Builder,
      actionFactory: MediaNotification.ActionFactory,
    ): IntArray {
      val lang = languageProvider()
      val player = mediaSession.player
      builder.setSubText(
        EchoNotificationLocalizer.playbackStatus(
          isPlaying = player.isPlaying,
          playWhenReady = player.playWhenReady,
          playbackState = player.playbackState,
          language = lang,
        )
      )
      return super.addNotificationActions(mediaSession, mediaButtons, builder, actionFactory)
    }

    override fun getNotificationContentTitle(metadata: MediaMetadata): CharSequence {
      return EchoNotificationLocalizer.resolveMediaTitle(metadata.title, languageProvider())
    }

    override fun getNotificationContentText(metadata: MediaMetadata): CharSequence {
      return EchoNotificationLocalizer.resolveMediaArtist(metadata.artist, languageProvider())
    }
  }
}

