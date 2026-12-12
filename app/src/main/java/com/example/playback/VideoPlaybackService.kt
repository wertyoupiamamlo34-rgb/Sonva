package com.example.playback

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.CacheBitmapLoader
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.example.MainActivity
import com.example.R
import java.util.concurrent.atomic.AtomicInteger

@OptIn(UnstableApi::class)
class VideoPlaybackService : MediaSessionService() {

  companion object {
    const val CHANNEL_ID = "sonva_video_playback_v1"
    const val NOTIFICATION_ID = 1002
    private val nextSessionSeq = AtomicInteger(0)
  }

  private var player: ExoPlayer? = null
  private var mediaSession: MediaSession? = null

  override fun onCreate() {
    super.onCreate()
    createChannel()

    val notificationProvider = DefaultMediaNotificationProvider.Builder(this)
      .setChannelId(CHANNEL_ID)
      .setChannelName(R.string.notification_channel_video)
      .setNotificationId(NOTIFICATION_ID)
      .build()
      .apply {
        setSmallIcon(R.drawable.ic_notification)
      }
    setMediaNotificationProvider(notificationProvider)

    val videoPlayer = VideoPlaybackEngine.getOrCreatePlayer(this)
    player = videoPlayer

    if (!VideoPlaybackEngine.isCurrentSessionHiddenVault()) {
      mediaSession = createAndAttachMediaSession(videoPlayer)
    }
  }

  private fun createAndAttachMediaSession(videoPlayer: ExoPlayer): MediaSession {
    val openIntent = PendingIntent.getActivity(
      this,
      20,
      Intent(this, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
      },
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    val session = MediaSession.Builder(this, videoPlayer)
      .setId("sonva_video_session_${nextSessionSeq.incrementAndGet()}")
      .setSessionActivity(openIntent)
      .setBitmapLoader(CacheBitmapLoader(SonvaMediaBitmapLoader(this)))
      .build()
    addSession(session)
    VideoPlaybackEngine.attachSession(session)
    return session
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    if (VideoPlaybackEngine.isCurrentSessionHiddenVault()) {
      mediaSession?.let { session ->
        VideoPlaybackEngine.detachSession(session)
        if (session in getSessions()) {
          runCatching { removeSession(session) }
        }
        runCatching { session.release() }
      }
      mediaSession = null
      stopSelf()
      return START_NOT_STICKY
    }

    val videoPlayer = VideoPlaybackEngine.getOrCreatePlayer(this)
    player = videoPlayer
    val existingLocal = mediaSession
    val activeEngineSession = VideoPlaybackEngine.mediaSession
    val needsFreshSession = existingLocal == null ||
      activeEngineSession !== existingLocal ||
      existingLocal.player !== videoPlayer
    if (needsFreshSession) {
      existingLocal?.let { stale ->
        VideoPlaybackEngine.detachSession(stale)
        if (stale in getSessions()) {
          runCatching { removeSession(stale) }
        }
        runCatching { stale.release() }
      }
      mediaSession = createAndAttachMediaSession(videoPlayer)
    }

    if (videoPlayer.mediaItemCount == 0) {
      runCatching {
        startForeground(NOTIFICATION_ID, buildStandbyNotification())
      }
    }
    val result = super.onStartCommand(intent, flags, startId)
    mediaSession?.let { session ->
      if (videoPlayer.mediaItemCount > 0) {
        onUpdateNotification(session, videoPlayer.playWhenReady)
      }
    }
    return result
  }

  override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

  override fun onTaskRemoved(rootIntent: Intent?) {
    VideoPlaybackEngine.flushPlaybackPosition(this)
    super.onTaskRemoved(rootIntent)
  }

  override fun onDestroy() {
    VideoPlaybackEngine.flushPlaybackPosition(this)
    val localSession = mediaSession
    VideoPlaybackEngine.detachSession(localSession)
    localSession?.let { session ->
      if (session in getSessions()) {
        runCatching { removeSession(session) }
      }
      runCatching { session.release() }
    }
    mediaSession = null
    player = null
    super.onDestroy()
  }

  private fun buildStandbyNotification(): Notification {
    val openIntent = PendingIntent.getActivity(
      this,
      20,
      Intent(this, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
      },
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
    return NotificationCompat.Builder(this, CHANNEL_ID)
      .setSmallIcon(R.drawable.ic_notification)
      .setContentTitle(getString(R.string.app_name))
      .setContentText(getString(R.string.notification_channel_video))
      .setContentIntent(openIntent)
      .setOnlyAlertOnce(true)
      .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
      .build()
  }

  private fun createChannel() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val ch = NotificationChannel(
        CHANNEL_ID,
        getString(R.string.notification_channel_video),
        NotificationManager.IMPORTANCE_LOW,
      ).apply {
        setShowBadge(false)
      }
      val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
      mgr.createNotificationChannel(ch)
    }
  }
}
