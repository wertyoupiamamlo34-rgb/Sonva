package com.example

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.AppLanguage
import com.example.data.model.BackgroundSettings
import com.example.data.model.CacheStorageStats
import com.example.data.model.HiddenVaultLockState
import com.example.data.model.LyricLine
import com.example.data.model.NotificationSettings
import com.example.data.model.PlaybackBehaviorSettings
import com.example.data.model.SonvaThemeMode
import com.example.data.preferences.UserPreferencesRepository
import com.example.ui.screens.BackgroundEditorScreen
import com.example.ui.screens.NotificationsSettingsScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.SonvaTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SettingsProAndBackupRobolectricTest {

  @get:Rule
  val composeRule = createComposeRule()

  @get:Rule
  val tempFolder = TemporaryFolder()

  @Test
  fun `settings screen renders across all three theme modes and triggers pro controls`() {
    var themeMode by mutableStateOf(SonvaThemeMode.LIGHT)
    var shortFilterSec by mutableIntStateOf(0)
    var behavior by mutableStateOf(PlaybackBehaviorSettings())
    var clearCacheCalled = false
    var eqOpened = false
    var vaultOpened = false

    composeRule.setContent {
      SonvaTheme(themeMode = themeMode, language = AppLanguage.EN) {
        SettingsScreen(
          userName = "Mazen",
          language = AppLanguage.EN,
          themeMode = themeMode,
          onSetUserName = {},
          onSetLanguage = {},
          onSetThemeMode = { themeMode = it },
          onOpenBackgroundEditor = {},
          onOpenNotificationSettings = {},
          onBack = {},
          audioCount = 42,
          videoCount = 7,
          minAudioDurationSec = shortFilterSec,
          onSetMinAudioDurationSec = { shortFilterSec = it },
          cacheStats = CacheStorageStats(totalBytes = 1024L * 512L),
          onClearCache = { clearCacheCalled = true },
          playbackBehavior = behavior,
          onUpdatePlaybackBehavior = { behavior = it },
          onOpenEqualizer = { eqOpened = true },
          vaultLockState = HiddenVaultLockState(isPinConfigured = false, biometricAvailable = false),
          onOpenHiddenVault = { vaultOpened = true },
          onExportBackupJson = { "{}" },
          onImportBackupJson = { true },
        )
      }
    }

    for (mode in SonvaThemeMode.entries) {
      themeMode = mode
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("appbar_back_button").assertIsDisplayed()
      composeRule.onNodeWithTag("settings_avatar_box").performScrollTo().assertIsDisplayed()
      // Background tile remains accessible in all 3 modes
      composeRule.onNodeWithTag("settings_background_tile").performScrollTo().assertIsDisplayed()
    }

    // Short-track duration filter chip updates to 30s
    composeRule.onNodeWithTag("settings_short_filter_30").performScrollTo().performClick()
    assertEquals(30, shortFilterSec)

    // Playback behavior switches & Equalizer shortcut
    composeRule.onNodeWithTag("settings_eq_shortcut_tile").performScrollTo().performClick()
    assertTrue(eqOpened)

    composeRule.onNodeWithTag("settings_pause_headset_switch").performScrollTo().performClick()
    assertFalse(behavior.pauseOnHeadsetDisconnect)

    composeRule.onNodeWithTag("settings_video_resize_2").performScrollTo().performClick()
    assertEquals(2, behavior.defaultVideoResizeMode)

    // Vault open shortcut
    composeRule.onNodeWithTag("settings_open_vault_tile").performScrollTo().performClick()
    assertTrue(vaultOpened)

    // Backup buttons & About dialog
    composeRule.onNodeWithTag("settings_backup_export_btn").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithTag("settings_backup_import_btn").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithTag("settings_about_tile").performScrollTo().performClick()
    composeRule.onNodeWithTag("settings_about_dialog").assertIsDisplayed()
    composeRule.onNodeWithText("Done").performClick()
    composeRule.waitForIdle()

    // Clear cache button triggers callback and shows snackbar
    composeRule.onNodeWithTag("settings_clear_cache_btn").performScrollTo().performClick()
    assertTrue(clearCacheCalled)
    composeRule.onNodeWithText("App cache cleared").assertIsDisplayed()
  }

  @Test
  fun `background editor and notifications settings adapt cleanly to all three theme modes`() {
    var themeMode by mutableStateOf(SonvaThemeMode.LIGHT)
    var notifSettings by mutableStateOf(NotificationSettings())

    composeRule.setContent {
      SonvaTheme(themeMode = themeMode, language = AppLanguage.EN) {
        androidx.compose.foundation.layout.Column {
          BackgroundEditorScreen(
            settings = BackgroundSettings(),
            onSave = { _, _, _, _, _ -> },
            onResetDefault = {},
            onBack = {},
            themeMode = themeMode,
          )
        }
      }
    }

    for (mode in SonvaThemeMode.entries) {
      themeMode = mode
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("appbar_back_button").assertIsDisplayed()
      composeRule.onNodeWithTag("bg_preview_card").assertIsDisplayed()
      composeRule.onNodeWithTag("bg_save_btn").assertIsDisplayed()
    }
  }

  @Test
  fun `notifications settings screen toggles switches across light dark and colorful`() {
    var themeMode by mutableStateOf(SonvaThemeMode.DARK)
    var notifSettings by mutableStateOf(NotificationSettings())

    composeRule.setContent {
      SonvaTheme(themeMode = themeMode, language = AppLanguage.EN) {
        NotificationsSettingsScreen(
          settings = notifSettings,
          onUpdate = { notifSettings = it },
          onBack = {},
        )
      }
    }

    for (mode in SonvaThemeMode.entries) {
      themeMode = mode
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("appbar_back_button").assertIsDisplayed()
      composeRule.onNodeWithTag("notif_enable_switch").assertIsDisplayed()
    }

    composeRule.onNodeWithTag("notif_tone_tone_two").performScrollTo().performClick()
    assertEquals("tone_two", notifSettings.toneKey)
  }

  @Test
  fun `user preferences repository exports restores full json backup and clears app cache`() = runTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val sourceStore = PreferenceDataStoreFactory.create(scope = backgroundScope) {
      tempFolder.newFile("backup_source.preferences_pb")
    }
    val destStore = PreferenceDataStoreFactory.create(scope = backgroundScope) {
      tempFolder.newFile("backup_dest.preferences_pb")
    }

    val sourceRepo = UserPreferencesRepository.createForTesting(context, sourceStore, autoMigrate = false)
    val destRepo = UserPreferencesRepository.createForTesting(context, destStore, autoMigrate = false)

    // Populate source repository
    sourceRepo.setUserName("Lina")
    sourceRepo.setLanguage(AppLanguage.FR)
    sourceRepo.setThemeMode(SonvaThemeMode.DARK)
    sourceRepo.setAccentColor(0xFF30E3C5L)
    sourceRepo.setMinAudioDurationSec(30)
    sourceRepo.savePlaybackBehavior(
      PlaybackBehaviorSettings(
        pauseOnHeadsetDisconnect = false,
        rememberPlaybackPosition = false,
        defaultVideoResizeMode = 2,
        videoAutoRotateFullscreen = true,
      )
    )
    sourceRepo.syncFavorites(setOf("track_1", "track_2"))
    sourceRepo.addTracksToPlaylist("Night", listOf("track_1", "track_3"))
    sourceRepo.saveCustomLyrics("track_1", listOf(LyricLine(1000L, "Hello world")))
    sourceRepo.saveCachedWaveform("track_1", listOf(0.4f, 0.8f))

    // Seed synthetic cache artifact
    val artCache = File(context.cacheDir, "album_art").apply { mkdirs() }
    val dummyArt = File(artCache, "test_cover.jpg").apply { writeBytes(ByteArray(2048)) }

    val statsBefore = sourceRepo.computeCacheStats()
    assertTrue(statsBefore.albumArtBytes >= 2048L)
    assertTrue(statsBefore.waveformEntryCount >= 1)

    val clearedStats = sourceRepo.clearAppCache()
    assertEquals(0L, clearedStats.albumArtBytes)
    assertEquals(0, clearedStats.waveformEntryCount)
    assertFalse(dummyArt.exists())

    // Export from source and import into clean destination repository
    val json = sourceRepo.exportFullAppBackupJson()
    assertFalse(destRepo.importFullAppBackupJson("{invalid json"))
    assertTrue(destRepo.importFullAppBackupJson(json))

    assertEquals("Lina", destRepo.userNameFlow.first())
    assertEquals(AppLanguage.FR, destRepo.languageFlow.first())
    assertEquals(SonvaThemeMode.DARK, destRepo.themeModeFlow.first())
    assertEquals(0xFF30E3C5L, destRepo.backgroundSettingsFlow.first().accentColorArgb)
    assertEquals(30, destRepo.minAudioDurationSecFlow.first())
    val restoredBehavior = destRepo.playbackBehaviorFlow.first()
    assertFalse(restoredBehavior.pauseOnHeadsetDisconnect)
    assertFalse(restoredBehavior.rememberPlaybackPosition)
    assertEquals(2, restoredBehavior.defaultVideoResizeMode)
    assertTrue(restoredBehavior.videoAutoRotateFullscreen)
    assertEquals(setOf("track_1", "track_2"), destRepo.favoriteIdsFlow.first())
    assertEquals(mapOf("Night" to listOf("track_1", "track_3")), destRepo.customPlaylistsMapFlow.first())
    assertEquals(listOf(LyricLine(1000L, "Hello world")), destRepo.getCustomLyrics("track_1"))
  }
}
