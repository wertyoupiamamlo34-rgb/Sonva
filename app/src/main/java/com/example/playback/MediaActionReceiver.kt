package com.example.playback

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class MediaActionReceiver : BroadcastReceiver() {

  companion object {
    const val ACTION_PLAY_PAUSE = "app.media.PLAY_PAUSE"
    const val ACTION_NEXT = "app.media.NEXT"
    const val ACTION_PREV = "app.media.PREV"
    const val ACTION_FAVORITE = "app.media.FAVORITE"
    const val ACTION_REPEAT = "app.media.REPEAT"
    const val ACTION_SHUFFLE = "app.media.SHUFFLE"
    const val ACTION_CLOSE = "app.media.CLOSE"
    const val ACTION_NOTIFY_REFRESH = "app.media.NOTIFY_REFRESH"
  }

  override fun onReceive(context: Context, intent: Intent) {
    when (intent.action) {
      ACTION_PLAY_PAUSE, ACTION_NEXT, ACTION_PREV -> {
        MediaEngineHolder.prepareForAppLaunch(context)
        MediaEngineHolder.ensureServiceStarted(context)
      }
      ACTION_CLOSE, ACTION_NOTIFY_REFRESH -> Unit
      else -> MediaEngineHolder.prepareForAppLaunch(context)
    }
    when (intent.action) {
      ACTION_PLAY_PAUSE -> MediaEngineHolder.togglePlayPause()
      ACTION_NEXT -> MediaEngineHolder.next()
      ACTION_PREV -> MediaEngineHolder.previous()
      ACTION_FAVORITE -> MediaEngineHolder.toggleFavoriteForCurrent()
      ACTION_REPEAT -> MediaEngineHolder.cycleRepeatMode()
      ACTION_SHUFFLE -> MediaEngineHolder.toggleShuffleMode()
      ACTION_CLOSE -> {
        MediaEngineHolder.pause()
        MediaEngineHolder.persistPlaybackProgress()
        context.stopService(Intent(context, PlaybackService::class.java))
      }
      ACTION_NOTIFY_REFRESH -> MediaEngineHolder.emitPlaybackState()
    }
  }
}
