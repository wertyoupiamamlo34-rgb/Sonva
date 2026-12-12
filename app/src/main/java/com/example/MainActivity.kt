package com.example

import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.example.playback.EchoAdaptivePrefs
import com.example.playback.MediaEngineHolder
import com.example.playback.NewAudioNotificationHelper
import com.example.playback.events.SonvaDomainEvent
import com.example.playback.events.SonvaEventBus
import com.example.ui.SonvaApp

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    if (savedInstanceState == null) {
      requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
      handleEchoNotificationIntent(intent)
    }
    enableEdgeToEdge()
    MediaEngineHolder.prepareForAppLaunch(this)
    setContent {
      SonvaApp()
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    handleEchoNotificationIntent(intent)
  }

  private fun handleEchoNotificationIntent(intent: Intent?) {
    if (intent?.getBooleanExtra(NewAudioNotificationHelper.EXTRA_FROM_ECHO_NOTIFICATION, false) == true) {
      intent.removeExtra(NewAudioNotificationHelper.EXTRA_FROM_ECHO_NOTIFICATION)
      if (EchoAdaptivePrefs.isLearningEnabled(this)) {
        EchoAdaptivePrefs.onNotificationOpened(this)
        SonvaEventBus.emit(SonvaDomainEvent.EchoNotificationInteraction(outcome = "opened"))
      }
    }
  }
}
