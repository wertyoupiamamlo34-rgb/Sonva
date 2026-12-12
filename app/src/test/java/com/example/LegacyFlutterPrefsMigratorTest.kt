package com.example

import android.content.Context
import android.util.Base64
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.AudioTrack
import com.example.data.preferences.LegacyFlutterPrefsMigrator
import com.example.data.preferences.MediaPreferences
import com.example.data.preferences.UserPrefKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.ObjectOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LegacyFlutterPrefsMigratorTest {

  @Test
  fun `migrates flutter doubles, json lists, legacy base64 lists, eq, and notifications`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val legacy = context.getSharedPreferences(
      LegacyFlutterPrefsMigrator.LEGACY_PREFS_NAME,
      Context.MODE_PRIVATE
    )
    legacy.edit().clear().commit()

    // Encode a legacy Java ObjectInputStream list for custom playlists
    val baos = ByteArrayOutputStream()
    ObjectOutputStream(baos).use { it.writeObject(listOf("Gym Mix", "Chill Night")) }
    val legacyListEncoded = "VGhpcyBpcyB0aGUgcHJlZml4IGZvciBhIGxpc3Qu" +
      Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)

    legacy.edit()
      .putBoolean("flutter.welcome_shown_v1", true)
      .putString("flutter.sonva_user_name", "Mazen")
      .putString("flutter.sonva_theme_mode", "colorful")
      .putString("flutter.background_opacity", "VGhpcyBpcyB0aGUgcHJlZml4IGZvciBEb3VibGUu0.42")
      .putString("flutter.background_blur", "VGhpcyBpcyB0aGUgcHJlZml4IGZvciBEb3VibGUu12.5")
      .putLong("flutter.accent_color", 0xFF30E3C5L)
      .putString("flutter.fav_ids", "VGhpcyBpcyB0aGUgcHJlZml4IGZvciBhIGxpc3Qu![\"101\",\"202\"]")
      .putString("flutter.custom_playlist_names_v1", legacyListEncoded)
      .putString("flutter.playlist_tracks_Gym Mix", "VGhpcyBpcyB0aGUgcHJlZml4IGZvciBhIGxpc3Qu![\"101\"]")
      .putBoolean("flutter.eq_enabled", true)
      .putString("flutter.eq_band_2", "VGhpcyBpcyB0aGUgcHJlZml4IGZvciBEb3VibGUu4.5")
      .putString("flutter.eq_selected_preset", "Rock")
      .putBoolean("flutter.new_song_notifications_enabled", false)
      .putString("flutter.new_song_notification_tone_key", "tone_two")
      .commit()

    val target = mutablePreferencesOf()
    LegacyFlutterPrefsMigrator.migrateInto(context, target)

    assertEquals(true, target[LegacyFlutterPrefsMigrator.KEY_MIGRATED])
    assertEquals(true, target[UserPrefKeys.WELCOME_SHOWN])
    assertEquals("Mazen", target[UserPrefKeys.USER_NAME])
    assertEquals("colorful", target[UserPrefKeys.THEME_MODE])
    assertEquals(0.42, target[UserPrefKeys.BACKGROUND_OPACITY] ?: 0.0, 0.001)
    assertEquals(12.5, target[UserPrefKeys.BACKGROUND_BLUR] ?: 0.0, 0.001)
    assertEquals(0xFF30E3C5L, target[UserPrefKeys.ACCENT_COLOR_ARGB])
    assertEquals(setOf("101", "202"), target[UserPrefKeys.FAVORITE_IDS])
    assertEquals("[\"Gym Mix\",\"Chill Night\"]", target[UserPrefKeys.CUSTOM_PLAYLIST_NAMES])
    assertEquals("[\"101\"]", target[stringPreferencesKey("playlist_tracks_Gym Mix")])
    assertEquals(4.5, target[doublePreferencesKey("eq_band_2")] ?: 0.0, 0.001)
    assertEquals("Rock", target[UserPrefKeys.EQ_SELECTED_PRESET])
    assertEquals(false, target[UserPrefKeys.NEW_SONG_NOTIF_ENABLED])
    assertEquals("tone_two", target[UserPrefKeys.NEW_SONG_NOTIF_TONE_KEY])
  }

  @Test
  fun `media preferences saves and restores playback session queue and modes`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val tracks = listOf(
      AudioTrack(
        id = "42",
        uri = "content://media/external/audio/media/42",
        title = "Midnight Echo",
        artist = "Sonva Artist",
        album = "Glass Sessions",
        durationMs = 210_000L,
      )
    )
    MediaPreferences.saveQueue(context, tracks)
    MediaPreferences.saveIndex(context, 0)
    MediaPreferences.savePosition(context, 54_320L)
    MediaPreferences.saveRepeatMode(context, 2)
    MediaPreferences.saveShuffleMode(context, true)
    MediaPreferences.saveFavorites(context, setOf("42", "99"))

    val restored = MediaPreferences.loadQueue(context)
    assertEquals(1, restored.size)
    assertEquals("42", restored[0].id)
    assertEquals("Midnight Echo", restored[0].title)
    assertEquals(0, MediaPreferences.loadIndex(context))
    assertEquals(54_320L, MediaPreferences.loadPosition(context))
    assertEquals(2, MediaPreferences.loadRepeatMode(context))
    assertTrue(MediaPreferences.loadShuffleMode(context))
    assertEquals(setOf("42", "99"), MediaPreferences.loadFavorites(context))
  }
}
