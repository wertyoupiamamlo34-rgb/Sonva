package com.example.playback

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.playback.events.SonvaDomainEvent
import com.example.playback.events.SonvaEventBus

/**
 * Receives dismiss actions from Echo new-music notifications so Aura learns
 * notification responsiveness locally without requiring background polling.
 */
class EchoNotificationActionReceiver : BroadcastReceiver() {

  override fun onReceive(context: Context, intent: Intent?) {
    if (intent?.action != ACTION_ECHO_DISMISSED) return
    val appCtx = context.applicationContext
    EchoAdaptivePrefs.onNotificationDismissed(appCtx)
    SonvaEventBus.emit(
      SonvaDomainEvent.EchoNotificationInteraction(
        outcome = "dismissed",
      )
    )
  }

  companion object {
    const val ACTION_ECHO_DISMISSED = "com.example.echo.ACTION_DISMISSED"
  }
}
