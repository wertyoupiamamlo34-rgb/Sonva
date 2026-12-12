package com.example.playback

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.playback.events.SonvaDomainEvent
import com.example.playback.events.SonvaEventBus

/**
 * Receives explicit dismissal actions (`setDeleteIntent`) from Echo new-music notifications so Aura
 * can learn responsiveness locally. Unopened notifications left untouched in the notification shade
 * do not trigger this receiver and are not treated as confirmed dismissals.
 */
class EchoNotificationActionReceiver : BroadcastReceiver() {

  override fun onReceive(context: Context, intent: Intent?) {
    if (intent?.action != ACTION_ECHO_DISMISSED) return
    val appCtx = context.applicationContext
    if (!EchoAdaptivePrefs.isLearningEnabled(appCtx)) return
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
