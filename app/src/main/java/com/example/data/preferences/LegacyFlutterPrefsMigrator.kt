package com.example.data.preferences

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import org.json.JSONArray
import java.io.ByteArrayInputStream
import java.io.ObjectInputStream

/**
 * One-time migrator from Flutter's `FlutterSharedPreferences` into Jetpack DataStore.
 * Handles Flutter's `flutter.` prefix and special encoding prefixes:
 *  - Double: `VGhpcyBpcyB0aGUgcHJlZml4IGZvciBEb3VibGUu`
 *  - JSON List (`shared_preferences` 2.x): `VGhpcyBpcyB0aGUgcHJlZml4IGZvciBhIGxpc3Qu!`
 *  - Legacy Java serialized List: `VGhpcyBpcyB0aGUgcHJlZml4IGZvciBhIGxpc3Qu`
 */
object LegacyFlutterPrefsMigrator {

  const val LEGACY_PREFS_NAME = "FlutterSharedPreferences"
  private const val DOUBLE_PREFIX = "VGhpcyBpcyB0aGUgcHJlZml4IGZvciBEb3VibGUu"
  private const val LIST_PREFIX = "VGhpcyBpcyB0aGUgcHJlZml4IGZvciBhIGxpc3Qu"
  private const val JSON_LIST_PREFIX = "VGhpcyBpcyB0aGUgcHJlZml4IGZvciBhIGxpc3Qu!"

  val KEY_MIGRATED = booleanPreferencesKey("legacy_flutter_migrated_v1")

  fun migrateInto(context: Context, target: MutablePreferences) {
    if (target[KEY_MIGRATED] == true) return

    val legacy = context.applicationContext.getSharedPreferences(
      LEGACY_PREFS_NAME,
      Context.MODE_PRIVATE
    )
    val all = legacy.all
    if (all.isEmpty()) {
      target[KEY_MIGRATED] = true
      return
    }

    migrateBoolean(legacy, "flutter.welcome_shown_v1", UserPrefKeys.WELCOME_SHOWN, target)
    migrateString(legacy, "flutter.sonva_user_name", UserPrefKeys.USER_NAME, target)
    migrateString(legacy, "flutter.sonva_theme_mode", UserPrefKeys.THEME_MODE, target)
    migrateString(legacy, "flutter.background_image_path", UserPrefKeys.BACKGROUND_IMAGE_PATH, target)
    migrateDouble(legacy, "flutter.background_opacity", UserPrefKeys.BACKGROUND_OPACITY, target)
    migrateDouble(legacy, "flutter.background_blur", UserPrefKeys.BACKGROUND_BLUR, target)
    migrateLongOrInt(legacy, "flutter.accent_color", UserPrefKeys.ACCENT_COLOR_ARGB, target)

    migrateStringListAsSet(legacy, "flutter.fav_ids", UserPrefKeys.FAVORITE_IDS, target)
    migrateStringListAsJson(legacy, "flutter.play_counts", UserPrefKeys.PLAY_COUNTS_LIST_JSON, target)
    migrateStringListAsJson(legacy, "flutter.last_played_at", UserPrefKeys.LAST_PLAYED_AT_LIST_JSON, target)
    migrateStringListAsSet(
      legacy,
      "flutter.lyrics_available_tracks_v1",
      UserPrefKeys.LYRICS_AVAILABLE_TRACKS,
      target
    )

    val playlistNames = readFlutterStringList(legacy, "flutter.custom_playlist_names_v1")
    if (playlistNames != null) {
      target[UserPrefKeys.CUSTOM_PLAYLIST_NAMES] = JSONArray(playlistNames).toString()
      playlistNames.forEach { name ->
        val tracks = readFlutterStringList(legacy, "flutter.playlist_tracks_$name")
        if (tracks != null) {
          target[stringPreferencesKey("playlist_tracks_$name")] = JSONArray(tracks).toString()
        }
      }
    }

    // Equalizer settings
    migrateBoolean(legacy, "flutter.eq_enabled", UserPrefKeys.EQ_ENABLED, target)
    migrateDouble(legacy, "flutter.eq_master_volume", UserPrefKeys.EQ_MASTER_VOLUME, target)
    migrateDouble(legacy, "flutter.eq_bass_db", UserPrefKeys.EQ_BASS_DB, target)
    migrateDouble(legacy, "flutter.eq_treble_db", UserPrefKeys.EQ_TREBLE_DB, target)
    migrateBoolean(legacy, "flutter.eq_virtualizer_enabled", UserPrefKeys.EQ_VIRTUALIZER_ENABLED, target)
    migrateDouble(legacy, "flutter.eq_virtual_bass", UserPrefKeys.EQ_VIRTUAL_BASS, target)
    migrateString(legacy, "flutter.eq_selected_preset", UserPrefKeys.EQ_SELECTED_PRESET, target)
    migrateBoolean(legacy, "flutter.eq_has_custom_preset", UserPrefKeys.EQ_HAS_CUSTOM_PRESET, target)

    for (i in 0 until 10) {
      migrateDouble(legacy, "flutter.eq_band_$i", doublePreferencesKey("eq_band_$i"), target)
      migrateDouble(legacy, "flutter.eq_custom_band_$i", doublePreferencesKey("eq_custom_band_$i"), target)
    }

    // New-song notification settings
    migrateBoolean(
      legacy,
      "flutter.new_song_notifications_enabled",
      UserPrefKeys.NEW_SONG_NOTIF_ENABLED,
      target
    )
    migrateBoolean(
      legacy,
      "flutter.new_song_notifications_sound_enabled",
      UserPrefKeys.NEW_SONG_NOTIF_SOUND_ENABLED,
      target
    )
    migrateString(
      legacy,
      "flutter.new_song_notification_tone_key",
      UserPrefKeys.NEW_SONG_NOTIF_TONE_KEY,
      target
    )

    // Migrate custom lyrics and cached waveforms by prefix
    all.keys.forEach { key ->
      if (key.startsWith("flutter.custom_lyrics_")) {
        val raw = all[key] as? String
        if (!raw.isNullOrBlank()) {
          val trackId = key.removePrefix("flutter.custom_lyrics_")
          target[stringPreferencesKey("custom_lyrics_$trackId")] = raw
        }
      } else if (key.startsWith("flutter.waveform_peaks_")) {
        val raw = all[key] as? String
        if (!raw.isNullOrBlank()) {
          val suffix = key.removePrefix("flutter.waveform_peaks_")
          target[stringPreferencesKey("waveform_peaks_$suffix")] = raw
        }
      }
    }

    target[KEY_MIGRATED] = true
  }

  private fun migrateBoolean(
    legacy: SharedPreferences,
    legacyKey: String,
    targetKey: androidx.datastore.preferences.core.Preferences.Key<Boolean>,
    target: MutablePreferences,
  ) {
    if (legacy.contains(legacyKey)) {
      val v = legacy.all[legacyKey]
      if (v is Boolean) target[targetKey] = v
    }
  }

  private fun migrateString(
    legacy: SharedPreferences,
    legacyKey: String,
    targetKey: androidx.datastore.preferences.core.Preferences.Key<String>,
    target: MutablePreferences,
  ) {
    if (legacy.contains(legacyKey)) {
      val v = legacy.all[legacyKey]
      if (v is String) target[targetKey] = v
    }
  }

  private fun migrateLongOrInt(
    legacy: SharedPreferences,
    legacyKey: String,
    targetKey: androidx.datastore.preferences.core.Preferences.Key<Long>,
    target: MutablePreferences,
  ) {
    if (!legacy.contains(legacyKey)) return
    when (val v = legacy.all[legacyKey]) {
      is Long -> target[targetKey] = v
      is Int -> target[targetKey] = v.toLong()
      is String -> v.toLongOrNull()?.let { target[targetKey] = it }
    }
  }

  private fun migrateDouble(
    legacy: SharedPreferences,
    legacyKey: String,
    targetKey: androidx.datastore.preferences.core.Preferences.Key<Double>,
    target: MutablePreferences,
  ) {
    val parsed = readFlutterDouble(legacy, legacyKey) ?: return
    target[targetKey] = parsed
  }

  private fun migrateStringListAsSet(
    legacy: SharedPreferences,
    legacyKey: String,
    targetKey: androidx.datastore.preferences.core.Preferences.Key<Set<String>>,
    target: MutablePreferences,
  ) {
    val list = readFlutterStringList(legacy, legacyKey) ?: return
    target[targetKey] = list.toSet()
  }

  private fun migrateStringListAsJson(
    legacy: SharedPreferences,
    legacyKey: String,
    targetKey: androidx.datastore.preferences.core.Preferences.Key<String>,
    target: MutablePreferences,
  ) {
    val list = readFlutterStringList(legacy, legacyKey) ?: return
    target[targetKey] = JSONArray(list).toString()
  }

  fun readFlutterDouble(legacy: SharedPreferences, key: String): Double? {
    if (!legacy.contains(key)) return null
    return when (val value = legacy.all[key]) {
      is Double -> value
      is Float -> value.toDouble()
      is Long -> value.toDouble()
      is Int -> value.toDouble()
      is String -> {
        val cleaned = if (value.startsWith(DOUBLE_PREFIX)) {
          value.removePrefix(DOUBLE_PREFIX)
        } else {
          value
        }
        cleaned.toDoubleOrNull()
      }
      else -> null
    }
  }

  fun readFlutterStringList(legacy: SharedPreferences, key: String): List<String>? {
    if (!legacy.contains(key)) return null
    val raw = legacy.all[key]
    if (raw is Set<*>) {
      return raw.filterIsInstance<String>()
    }
    if (raw !is String) return null

    if (raw.startsWith(JSON_LIST_PREFIX)) {
      val jsonBody = raw.removePrefix(JSON_LIST_PREFIX)
      return runCatching {
        val arr = JSONArray(jsonBody)
        List(arr.length()) { idx -> arr.optString(idx, "") }
      }.getOrNull()
    }

    if (raw.startsWith(LIST_PREFIX)) {
      val encoded = raw.removePrefix(LIST_PREFIX)
      // Fallback: try JSON first in case of modern storage without '!'
      runCatching {
        val arr = JSONArray(encoded)
        return List(arr.length()) { idx -> arr.optString(idx, "") }
      }
      // Decode legacy Java ObjectInputStream Base64 list
      return runCatching {
        val bytes = Base64.decode(encoded, Base64.DEFAULT)
        ObjectInputStream(ByteArrayInputStream(bytes)).use { ois ->
          val obj = ois.readObject()
          (obj as? List<*>)?.filterIsInstance<String>()
        }
      }.getOrNull()
    }

    return runCatching {
      val arr = JSONArray(raw)
      List(arr.length()) { idx -> arr.optString(idx, "") }
    }.getOrNull()
  }
}

object UserPrefKeys {
  val APP_LAUNCHED_BEFORE = booleanPreferencesKey("app_launched_before")
  val WELCOME_SHOWN = booleanPreferencesKey("welcome_shown_v1")
  val USER_NAME = stringPreferencesKey("sonva_user_name")
  val APP_LANGUAGE = stringPreferencesKey("sonva_app_language")
  val THEME_MODE = stringPreferencesKey("sonva_theme_mode")
  val BACKGROUND_IMAGE_PATH = stringPreferencesKey("background_image_path")
  val BACKGROUND_OPACITY = doublePreferencesKey("background_opacity")
  val BACKGROUND_BLUR = doublePreferencesKey("background_blur")
  val ACCENT_COLOR_ARGB = longPreferencesKey("accent_color")
  val CANVAS_VISUALIZER_STYLE = stringPreferencesKey("canvas_visualizer_style_v1")
  val CANVAS_SMOOTHING = stringPreferencesKey("canvas_smoothing_v1")
  val CANVAS_SENSITIVITY = doublePreferencesKey("canvas_sensitivity_v1")
  val CANVAS_FREQUENCY_TILT = stringPreferencesKey("canvas_frequency_tilt_v1")
  val CANVAS_REFRESH_MODE = stringPreferencesKey("canvas_refresh_mode_v1")

  val AURA_LEARNING_ENABLED = booleanPreferencesKey("aura_learning_enabled_v1")
  val AURA_DISMISSED_SUGGESTIONS = stringPreferencesKey("aura_dismissed_suggestions_v1")

  val FAVORITE_IDS = stringSetPreferencesKey("fav_ids")
  val LEGACY_MEDIA_FAVS_MIGRATED = booleanPreferencesKey("legacy_media_favs_migrated_v1")
  val PLAY_COUNTS_LIST_JSON = stringPreferencesKey("play_counts_json")
  val LAST_PLAYED_AT_LIST_JSON = stringPreferencesKey("last_played_at_json")
  val LYRICS_AVAILABLE_TRACKS = stringSetPreferencesKey("lyrics_available_tracks_v1")
  val VERSE_TRACK_PREFERENCES_JSON = stringPreferencesKey("verse_track_preferences_v1")
  val CUSTOM_PLAYLIST_NAMES = stringPreferencesKey("custom_playlist_names_v1")

  val EQ_ENABLED = booleanPreferencesKey("eq_enabled")
  val EQ_MASTER_VOLUME = doublePreferencesKey("eq_master_volume")
  val EQ_BASS_DB = doublePreferencesKey("eq_bass_db")
  val EQ_BASS_MODE = stringPreferencesKey("eq_bass_mode_v1")
  val EQ_TREBLE_DB = doublePreferencesKey("eq_treble_db")
  val EQ_VIRTUALIZER_ENABLED = booleanPreferencesKey("eq_virtualizer_enabled")
  val EQ_VIRTUAL_BASS = doublePreferencesKey("eq_virtual_bass")
  val EQ_SELECTED_PRESET = stringPreferencesKey("eq_selected_preset")
  val EQ_HAS_CUSTOM_PRESET = booleanPreferencesKey("eq_has_custom_preset")
  val EQ_VISUALIZER_STYLE = stringPreferencesKey("eq_visualizer_style_v1")

  val NEW_SONG_NOTIF_ENABLED = booleanPreferencesKey("new_song_notifications_enabled")
  val NEW_SONG_NOTIF_SOUND_ENABLED = booleanPreferencesKey("new_song_notifications_sound_enabled")
  val NEW_SONG_NOTIF_TONE_KEY = stringPreferencesKey("new_song_notification_tone_key")

  val ALL_TRACKS_ORDER = stringPreferencesKey("all_tracks_custom_order_v1")
  val REORDER_HINT_SHOWN = booleanPreferencesKey("reorder_hint_shown_v1")

  // Video library & Hidden Vault keys (strictly isolated from Music tab keys)
  val VIDEO_VIEW_MODE = stringPreferencesKey("video_view_mode_v1")
  val VIDEO_SORT_FIELD = stringPreferencesKey("video_sort_field_v1")
  val VIDEO_SORT_DIRECTION = stringPreferencesKey("video_sort_direction_v1")
  val VIDEO_MANUAL_ORDER = stringPreferencesKey("video_manual_order_v1")
  val VIDEO_REORDER_HINT_SHOWN = booleanPreferencesKey("video_reorder_hint_shown_v1")
  val HIDDEN_VIDEO_VIEW_MODE = stringPreferencesKey("hidden_video_view_mode_v1")
  val HIDDEN_VIDEO_SORT_FIELD = stringPreferencesKey("hidden_video_sort_field_v1")
  val HIDDEN_VIDEO_SORT_DIRECTION = stringPreferencesKey("hidden_video_sort_direction_v1")
  val HIDDEN_VIDEO_MANUAL_ORDER = stringPreferencesKey("hidden_video_manual_order_v1")
  val HIDDEN_VIDEO_REORDER_HINT_SHOWN = booleanPreferencesKey("hidden_video_reorder_hint_shown_v1")
  val VIDEO_IDENTITY_RECORDS_JSON = stringPreferencesKey("video_identity_records_v1")
  val VIDEO_VOLUME_SYNC_JSON = stringPreferencesKey("video_volume_sync_v1")
  val VIDEO_PLAYBACK_POSITIONS_JSON = stringPreferencesKey("video_playback_positions_v1")
  val HIDDEN_VAULT_PIN_ENVELOPE = stringPreferencesKey("hidden_vault_pin_envelope_v1")
  val HIDDEN_VAULT_BIOMETRIC_ENABLED = booleanPreferencesKey("hidden_vault_biometric_enabled_v1")
  val HIDDEN_VAULT_LOCKOUT_JSON = stringPreferencesKey("hidden_vault_lockout_v1")

  // Settings Pro Preferences
  val PROFILE_AVATAR_PATH = stringPreferencesKey("profile_avatar_path_v1")
  val MIN_AUDIO_DURATION_SEC = androidx.datastore.preferences.core.intPreferencesKey("min_audio_duration_sec_v1")
  val PAUSE_ON_HEADSET_DISCONNECT = booleanPreferencesKey("pause_on_headset_disconnect_v1")
  val REMEMBER_PLAYBACK_POSITION = booleanPreferencesKey("remember_playback_position_v1")
  val DEFAULT_VIDEO_RESIZE_MODE = androidx.datastore.preferences.core.intPreferencesKey("default_video_resize_mode_v1")
  val VIDEO_AUTO_ROTATE_FULLSCREEN = booleanPreferencesKey("video_auto_rotate_fullscreen_v1")
}
