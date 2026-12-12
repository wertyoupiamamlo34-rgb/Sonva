package com.example.data.preferences

import android.content.Context
import android.net.Uri
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.AppLanguage
import com.example.data.model.AudioTrack
import com.example.data.model.BackgroundSettings
import com.example.data.model.BassBoostMode
import com.example.data.model.CacheStorageStats
import com.example.data.model.CanvasFrequencyTilt
import com.example.data.model.CanvasRefreshRateMode
import com.example.data.model.CanvasSettings
import com.example.data.model.CanvasSmoothingPreset
import com.example.data.model.EqualizerState
import com.example.data.model.LyricLine
import com.example.data.model.NotificationSettings
import com.example.data.model.NotificationToneOption
import com.example.data.model.PlaybackBehaviorSettings
import com.example.data.model.SonvaThemeMode
import com.example.data.model.SortDirection
import com.example.data.model.VideoIdentityRecord
import com.example.data.model.VideoPlaybackPositionEntry
import com.example.data.model.VideoSortField
import com.example.data.model.VideoSortSpec
import com.example.data.model.VideoViewMode
import com.example.data.model.VerseTrackPreferences
import com.example.data.model.VisualizerStyle
import com.example.data.model.VolumeSyncState
import com.example.playback.EchoAdaptivePrefs
import com.example.playback.EchoNotificationLocalizer
import com.example.playback.MediaEngineHolder
import com.example.security.HiddenVaultCrypto
import com.example.security.VaultLockoutRecord
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

internal val Context.sonvaDataStore: DataStore<Preferences> by preferencesDataStore(name = "sonva_prefs")

enum class StartupDestination {
  SPLASH,
  WELCOME,
  HOME,
}

data class StartupDecision(
  val destination: StartupDestination,
  val welcomeShown: Boolean,
)

data class VideoResumeBootstrapSnapshot(
  val rememberPlaybackPosition: Boolean,
  val positions: Map<String, VideoPlaybackPositionEntry>,
  val hiddenVideoIds: Set<String>,
)

class UserPreferencesRepository private constructor(
  private val appContext: Context,
  private val dataStore: DataStore<Preferences> = appContext.sonvaDataStore,
  autoMigrate: Boolean = true,
) {

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val backgroundWriteMutex = Mutex()
  private val avatarWriteMutex = Mutex()

  init {
    if (autoMigrate) {
      scope.launch {
        ensureMigrated()
      }
    }
  }

  private fun applyInPlaceMigrations(prefs: MutablePreferences) {
    LegacyFlutterPrefsMigrator.migrateInto(appContext, prefs)
    if (prefs[UserPrefKeys.CANVAS_VISUALIZER_STYLE] == null) {
      prefs[UserPrefKeys.EQ_VISUALIZER_STYLE]?.let { legacyStyle ->
        prefs[UserPrefKeys.CANVAS_VISUALIZER_STYLE] = VisualizerStyle.fromWireName(legacyStyle).wireName
      }
    }
    if (prefs[UserPrefKeys.LEGACY_MEDIA_FAVS_MIGRATED] != true) {
      if (prefs[UserPrefKeys.FAVORITE_IDS] == null) {
        MediaPreferences.loadFavoritesIfPresent(appContext)?.let { legacyMediaFavs ->
          prefs[UserPrefKeys.FAVORITE_IDS] = legacyMediaFavs
        }
      }
      prefs[UserPrefKeys.LEGACY_MEDIA_FAVS_MIGRATED] = true
    }
  }

  private fun resolveFavoriteIds(prefs: Preferences): Set<String> {
    prefs[UserPrefKeys.FAVORITE_IDS]?.let { return it }
    if (prefs[UserPrefKeys.LEGACY_MEDIA_FAVS_MIGRATED] == true) return emptySet()
    return MediaPreferences.loadFavoritesIfPresent(appContext) ?: emptySet()
  }

  suspend fun ensureMigrated() {
    try {
      dataStore.edit { prefs ->
        applyInPlaceMigrations(prefs)
      }
    } catch (e: CancellationException) {
      throw e
    } catch (_: Throwable) {
      // Safe fallback: allow app startup to continue even if DataStore migration fails.
    }
  }

  private val safeData: Flow<Preferences> = dataStore.data.catch { e ->
    if (e is IOException) emit(emptyPreferences()) else throw e
  }

  val appLaunchedBeforeFlow: Flow<Boolean> = safeData.map {
    it[UserPrefKeys.APP_LAUNCHED_BEFORE] == true
  }

  val welcomeShownFlow: Flow<Boolean> = safeData.map { it[UserPrefKeys.WELCOME_SHOWN] == true }

  /**
   * Resolves initial app destination from real DataStore state (including legacy migration)
   * and durably records `app_launched_before = true` on first launch before returning.
   * Existing users who already have `welcome_shown_v1 = true` skip Splash cleanly.
   */
  suspend fun resolveAndMarkStartupState(): StartupDecision {
    var destination = StartupDestination.SPLASH
    var welcomeShown = false
    var resolvedFromWrite = false

    try {
      dataStore.edit { prefs ->
        applyInPlaceMigrations(prefs)
        val isWelcomeShown = prefs[UserPrefKeys.WELCOME_SHOWN] == true
        val launchedRaw = prefs[UserPrefKeys.APP_LAUNCHED_BEFORE]
        val launchedBefore = (launchedRaw == true) || (launchedRaw == null && isWelcomeShown)

        if (launchedRaw != true) {
          prefs[UserPrefKeys.APP_LAUNCHED_BEFORE] = true
        }

        welcomeShown = isWelcomeShown
        destination = when {
          !launchedBefore -> StartupDestination.SPLASH
          !isWelcomeShown -> StartupDestination.WELCOME
          else -> StartupDestination.HOME
        }
        resolvedFromWrite = true
      }
    } catch (e: CancellationException) {
      throw e
    } catch (_: Throwable) {
      resolvedFromWrite = false
    }

    if (!resolvedFromWrite) {
      val fallbackPrefs = try {
        safeData.first()
      } catch (e: CancellationException) {
        throw e
      } catch (_: Throwable) {
        emptyPreferences()
      }
      val isWelcomeShown = fallbackPrefs[UserPrefKeys.WELCOME_SHOWN] == true
      val launchedRaw = fallbackPrefs[UserPrefKeys.APP_LAUNCHED_BEFORE]
      val launchedBefore = (launchedRaw == true) || (launchedRaw == null && isWelcomeShown)
      welcomeShown = isWelcomeShown
      destination = when {
        !launchedBefore -> StartupDestination.SPLASH
        !isWelcomeShown -> StartupDestination.WELCOME
        else -> StartupDestination.HOME
      }
    }

    return StartupDecision(
      destination = destination,
      welcomeShown = welcomeShown,
    )
  }

  val userNameFlow: Flow<String> = safeData.map { it[UserPrefKeys.USER_NAME].orEmpty() }

  val languageFlow: Flow<AppLanguage> = safeData.map {
    AppLanguage.fromCode(it[UserPrefKeys.APP_LANGUAGE]).also { resolved ->
      EchoNotificationLocalizer.updateCachedLanguage(appContext, resolved)
    }
  }

  val themeModeFlow: Flow<SonvaThemeMode> = safeData.map {
    SonvaThemeMode.fromWireName(it[UserPrefKeys.THEME_MODE])
  }

  val backgroundSettingsFlow: Flow<BackgroundSettings> = safeData.map { prefs ->
    val path = prefs[UserPrefKeys.BACKGROUND_IMAGE_PATH]?.takeIf { p ->
      p.isNotBlank() && File(p).exists()
    }
    BackgroundSettings(
      imagePath = path,
      opacity = (prefs[UserPrefKeys.BACKGROUND_OPACITY] ?: 0.28).toFloat().coerceIn(0f, 0.85f),
      blur = (prefs[UserPrefKeys.BACKGROUND_BLUR] ?: 0.0).toFloat().coerceIn(0f, 20f),
      accentColorArgb = prefs[UserPrefKeys.ACCENT_COLOR_ARGB] ?: 0xFFFF9D2EL,
    )
  }

  val favoriteIdsFlow: Flow<Set<String>> = safeData.map { prefs ->
    resolveFavoriteIds(prefs)
  }

  val playCountsFlow: Flow<Map<String, Int>> = safeData.map { prefs ->
    decodeKeyCountList(prefs[UserPrefKeys.PLAY_COUNTS_LIST_JSON])
  }

  val lastPlayedAtFlow: Flow<Map<String, Long>> = safeData.map { prefs ->
    decodeKeyLongList(prefs[UserPrefKeys.LAST_PLAYED_AT_LIST_JSON])
  }

  val allTracksCustomOrderFlow: Flow<List<String>> = safeData.map { prefs ->
    decodeJsonStringList(prefs[UserPrefKeys.ALL_TRACKS_ORDER])
  }

  val reorderHintShownFlow: Flow<Boolean> = safeData.map { prefs ->
    prefs[UserPrefKeys.REORDER_HINT_SHOWN] == true
  }

  val customPlaylistNamesFlow: Flow<List<String>> = safeData.map { prefs ->
    decodeJsonStringList(prefs[UserPrefKeys.CUSTOM_PLAYLIST_NAMES])
  }

  val customPlaylistsMapFlow: Flow<Map<String, List<String>>> = safeData.map { prefs ->
    val names = decodeJsonStringList(prefs[UserPrefKeys.CUSTOM_PLAYLIST_NAMES])
    linkedMapOf<String, List<String>>().apply {
      names.forEach { name ->
        val raw = prefs[stringPreferencesKey("playlist_tracks_$name")]
        put(name, decodeJsonStringList(raw))
      }
    }
  }

  val lyricsAvailableTrackIdsFlow: Flow<Set<String>> = safeData.map { prefs ->
    extractLyricsAvailableTrackIds(prefs)
  }.distinctUntilChanged()

  val lyricsAvailableCountFlow: Flow<Int> = lyricsAvailableTrackIdsFlow.map { it.size }

  val verseTrackPreferencesFlow: Flow<Map<String, VerseTrackPreferences>> = safeData.map { prefs ->
    decodeVerseTrackPreferences(prefs[UserPrefKeys.VERSE_TRACK_PREFERENCES_JSON])
  }

  val equalizerStateFlow: Flow<EqualizerState> = safeData.map { prefs ->
    val bands = (0 until 10).map { i ->
      (prefs[doublePreferencesKey("eq_band_$i")] ?: 0.0).toFloat()
    }
    val customBands = (0 until 10).map { i ->
      (prefs[doublePreferencesKey("eq_custom_band_$i")] ?: bands[i].toDouble()).toFloat()
    }
    EqualizerState(
      enabled = prefs[UserPrefKeys.EQ_ENABLED] ?: true,
      masterVolume = (prefs[UserPrefKeys.EQ_MASTER_VOLUME] ?: 0.7).toFloat().coerceIn(0f, 1f),
      bassDb = (prefs[UserPrefKeys.EQ_BASS_DB] ?: 0.0).toFloat().coerceIn(0f, 10f),
      bassMode = BassBoostMode.fromWireName(prefs[UserPrefKeys.EQ_BASS_MODE]),
      trebleDb = (prefs[UserPrefKeys.EQ_TREBLE_DB] ?: 0.0).toFloat().coerceIn(-10f, 10f),
      virtualizerEnabled = prefs[UserPrefKeys.EQ_VIRTUALIZER_ENABLED] ?: false,
      virtualBass = (prefs[UserPrefKeys.EQ_VIRTUAL_BASS] ?: 0.0).toFloat().coerceIn(-10f, 10f),
      selectedPreset = prefs[UserPrefKeys.EQ_SELECTED_PRESET] ?: "Flat",
      hasCustomPreset = prefs[UserPrefKeys.EQ_HAS_CUSTOM_PRESET] ?: false,
      bandsDb = bands,
      customBandsDb = customBands,
      visualizerStyle = VisualizerStyle.fromWireName(
        prefs[UserPrefKeys.CANVAS_VISUALIZER_STYLE] ?: prefs[UserPrefKeys.EQ_VISUALIZER_STYLE],
      ),
    )
  }

  val visualizerStyleFlow: Flow<VisualizerStyle> = safeData.map { prefs ->
    VisualizerStyle.fromWireName(
      prefs[UserPrefKeys.CANVAS_VISUALIZER_STYLE] ?: prefs[UserPrefKeys.EQ_VISUALIZER_STYLE],
    )
  }

  val canvasSettingsFlow: Flow<CanvasSettings> = safeData.map { prefs ->
    CanvasSettings(
      smoothing = CanvasSmoothingPreset.fromWireName(prefs[UserPrefKeys.CANVAS_SMOOTHING]),
      sensitivity = (prefs[UserPrefKeys.CANVAS_SENSITIVITY] ?: 1.0).toFloat(),
      frequencyTilt = CanvasFrequencyTilt.fromWireName(prefs[UserPrefKeys.CANVAS_FREQUENCY_TILT]),
      refreshRateMode = CanvasRefreshRateMode.fromWireName(prefs[UserPrefKeys.CANVAS_REFRESH_MODE]),
    ).normalized()
  }

  val auraLearningEnabledFlow: Flow<Boolean> = safeData.map { prefs ->
    (prefs[UserPrefKeys.AURA_LEARNING_ENABLED] ?: true).also { enabled ->
      EchoAdaptivePrefs.syncLearningEnabled(appContext, enabled)
    }
  }

  val dismissedAuraSuggestionKeysFlow: Flow<Set<String>> = safeData.map { prefs ->
    decodeJsonStringList(prefs[UserPrefKeys.AURA_DISMISSED_SUGGESTIONS]).toSet()
  }

  val notificationSettingsFlow: Flow<NotificationSettings> = safeData.map { prefs ->
    NotificationSettings(
      enabled = prefs[UserPrefKeys.NEW_SONG_NOTIF_ENABLED] ?: true,
      soundEnabled = prefs[UserPrefKeys.NEW_SONG_NOTIF_SOUND_ENABLED] ?: true,
      toneKey = NotificationToneOption.fromKey(prefs[UserPrefKeys.NEW_SONG_NOTIF_TONE_KEY]).key,
    )
  }

  // Video Library & Hidden Vault flows (strictly isolated from Music tab)
  val videoViewModeFlow: Flow<VideoViewMode> = safeData.map { prefs ->
    VideoViewMode.fromWireName(prefs[UserPrefKeys.VIDEO_VIEW_MODE])
  }

  val videoSortSpecFlow: Flow<VideoSortSpec> = safeData.map { prefs ->
    val field = VideoSortField.fromWireName(prefs[UserPrefKeys.VIDEO_SORT_FIELD])
    val dir = SortDirection.fromWireName(
      raw = prefs[UserPrefKeys.VIDEO_SORT_DIRECTION],
      fallback = field.defaultDirection(),
    )
    VideoSortSpec(field = field, direction = dir)
  }

  val videoManualOrderFlow: Flow<List<String>> = safeData.map { prefs ->
    decodeJsonStringList(prefs[UserPrefKeys.VIDEO_MANUAL_ORDER])
  }

  val videoReorderHintShownFlow: Flow<Boolean> = safeData.map { prefs ->
    prefs[UserPrefKeys.VIDEO_REORDER_HINT_SHOWN] == true
  }

  // Hidden Videos view / sort / manual order (strictly isolated from Regular Videos and Music)
  val hiddenVideoViewModeFlow: Flow<VideoViewMode> = safeData.map { prefs ->
    VideoViewMode.fromWireName(prefs[UserPrefKeys.HIDDEN_VIDEO_VIEW_MODE])
  }

  val hiddenVideoSortSpecFlow: Flow<VideoSortSpec> = safeData.map { prefs ->
    val field = VideoSortField.fromWireName(prefs[UserPrefKeys.HIDDEN_VIDEO_SORT_FIELD])
    val dir = SortDirection.fromWireName(
      raw = prefs[UserPrefKeys.HIDDEN_VIDEO_SORT_DIRECTION],
      fallback = field.defaultDirection(),
    )
    VideoSortSpec(field = field, direction = dir)
  }

  val hiddenVideoManualOrderFlow: Flow<List<String>> = safeData.map { prefs ->
    decodeJsonStringList(prefs[UserPrefKeys.HIDDEN_VIDEO_MANUAL_ORDER])
  }

  val hiddenVideoReorderHintShownFlow: Flow<Boolean> = safeData.map { prefs ->
    prefs[UserPrefKeys.HIDDEN_VIDEO_REORDER_HINT_SHOWN] == true
  }

  val videoIdentityRecordsFlow: Flow<List<VideoIdentityRecord>> = safeData.map { prefs ->
    decodeVideoIdentityRecords(prefs[UserPrefKeys.VIDEO_IDENTITY_RECORDS_JSON])
  }

  val videoVolumeSyncStatesFlow: Flow<Map<String, VolumeSyncState>> = safeData.map { prefs ->
    decodeVolumeSyncStates(prefs[UserPrefKeys.VIDEO_VOLUME_SYNC_JSON])
  }

  val videoPlaybackPositionsFlow: Flow<Map<String, VideoPlaybackPositionEntry>> = safeData.map { prefs ->
    if (prefs[UserPrefKeys.REMEMBER_PLAYBACK_POSITION] == false) {
      emptyMap()
    } else {
      val hiddenIds = buildHiddenVideoIds(decodeVideoIdentityRecords(prefs[UserPrefKeys.VIDEO_IDENTITY_RECORDS_JSON]))
      decodeVideoPlaybackPositions(prefs[UserPrefKeys.VIDEO_PLAYBACK_POSITIONS_JSON])
        .filterKeys { it.isNotBlank() && it !in hiddenIds }
    }
  }

  val hiddenVaultPinEnvelopeFlow: Flow<String?> = safeData.map { prefs ->
    prefs[UserPrefKeys.HIDDEN_VAULT_PIN_ENVELOPE]
  }

  val hiddenVaultBiometricEnabledFlow: Flow<Boolean> = safeData.map { prefs ->
    prefs[UserPrefKeys.HIDDEN_VAULT_BIOMETRIC_ENABLED] == true
  }

  val hiddenVaultLockoutFlow: Flow<VaultLockoutRecord> = safeData.map { prefs ->
    HiddenVaultCrypto.decodeLockoutRecord(prefs[UserPrefKeys.HIDDEN_VAULT_LOCKOUT_JSON])
  }

  val profileAvatarPathFlow: Flow<String?> = safeData.map { prefs ->
    prefs[UserPrefKeys.PROFILE_AVATAR_PATH]?.takeIf { it.isNotBlank() && File(it).exists() }
  }

  val minAudioDurationSecFlow: Flow<Int> = safeData.map { prefs ->
    (prefs[UserPrefKeys.MIN_AUDIO_DURATION_SEC] ?: 0).coerceAtLeast(0)
  }

  val playbackBehaviorFlow: Flow<PlaybackBehaviorSettings> = safeData.map { prefs ->
    PlaybackBehaviorSettings(
      pauseOnHeadsetDisconnect = prefs[UserPrefKeys.PAUSE_ON_HEADSET_DISCONNECT] ?: true,
      rememberPlaybackPosition = prefs[UserPrefKeys.REMEMBER_PLAYBACK_POSITION] ?: true,
      defaultVideoResizeMode = (prefs[UserPrefKeys.DEFAULT_VIDEO_RESIZE_MODE] ?: 0).coerceIn(0, 2),
      videoAutoRotateFullscreen = prefs[UserPrefKeys.VIDEO_AUTO_ROTATE_FULLSCREEN] ?: false,
    )
  }

  suspend fun setWelcomeCompleted(userName: String, language: AppLanguage, accentColorArgb: Long) {
    dataStore.edit { prefs ->
      prefs[UserPrefKeys.WELCOME_SHOWN] = true
      prefs[UserPrefKeys.USER_NAME] = userName.trim()
      prefs[UserPrefKeys.APP_LANGUAGE] = language.code
      prefs[UserPrefKeys.ACCENT_COLOR_ARGB] = accentColorArgb
    }
    EchoNotificationLocalizer.updateCachedLanguage(appContext, language)
    EchoNotificationLocalizer.syncExistingAudioChannels(appContext, language)
  }

  suspend fun setUserName(name: String) {
    dataStore.edit { it[UserPrefKeys.USER_NAME] = name.trim() }
  }

  suspend fun setLanguage(language: AppLanguage) {
    dataStore.edit { it[UserPrefKeys.APP_LANGUAGE] = language.code }
    EchoNotificationLocalizer.updateCachedLanguage(appContext, language)
    EchoNotificationLocalizer.syncExistingAudioChannels(appContext, language)
  }

  suspend fun setThemeMode(mode: SonvaThemeMode) {
    dataStore.edit { it[UserPrefKeys.THEME_MODE] = mode.wireName }
  }

  suspend fun setAccentColor(argb: Long) {
    dataStore.edit { it[UserPrefKeys.ACCENT_COLOR_ARGB] = argb }
  }

  suspend fun saveBackgroundSettings(
    pickedImageUri: Uri?,
    keepExistingImage: Boolean,
    opacity: Float,
    blur: Float,
    accentColorArgb: Long,
  ) {
    backgroundWriteMutex.withLock {
      val existingPath = safeData.first()[UserPrefKeys.BACKGROUND_IMAGE_PATH]
      var savedPath: String? = if (keepExistingImage) existingPath else null
      var newTargetFile: File? = null
      val destDir = File(appContext.filesDir, "sonva_backgrounds").apply { mkdirs() }

      if (pickedImageUri != null) {
        val targetFile = File(destDir, "custom_background_${System.currentTimeMillis()}.jpg")
        val copied = runCatching {
          appContext.contentResolver.openInputStream(pickedImageUri)?.use { input ->
            targetFile.outputStream().use { output -> input.copyTo(output) }
          }
          targetFile.exists() && targetFile.length() > 0L
        }.getOrDefault(false)
        if (copied) {
          savedPath = targetFile.absolutePath
          newTargetFile = targetFile
        } else {
          runCatching { targetFile.delete() }
        }
      }

      dataStore.edit { prefs ->
        if (savedPath.isNullOrBlank()) {
          prefs.remove(UserPrefKeys.BACKGROUND_IMAGE_PATH)
        } else {
          prefs[UserPrefKeys.BACKGROUND_IMAGE_PATH] = savedPath!!
        }
        prefs[UserPrefKeys.BACKGROUND_OPACITY] = opacity.coerceIn(0f, 0.85f).toDouble()
        prefs[UserPrefKeys.BACKGROUND_BLUR] = blur.coerceIn(0f, 20f).toDouble()
        prefs[UserPrefKeys.ACCENT_COLOR_ARGB] = accentColorArgb
      }

      if ((newTargetFile != null || !keepExistingImage) && !existingPath.isNullOrBlank() && existingPath != savedPath) {
        val oldFile = File(existingPath)
        if (oldFile.exists() && oldFile.parentFile == destDir) {
          runCatching { oldFile.delete() }
        }
      }
    }
  }

  suspend fun removeBackgroundImage() {
    backgroundWriteMutex.withLock {
      val existingPath = safeData.first()[UserPrefKeys.BACKGROUND_IMAGE_PATH]
      dataStore.edit { prefs ->
        prefs.remove(UserPrefKeys.BACKGROUND_IMAGE_PATH)
        prefs[UserPrefKeys.BACKGROUND_OPACITY] = 0.28
        prefs[UserPrefKeys.BACKGROUND_BLUR] = 0.0
      }
      if (!existingPath.isNullOrBlank()) {
        runCatching { File(existingPath).delete() }
      }
    }
  }

  suspend fun syncFavorites(ids: Set<String>) {
    val clean = ids.filter { it.isNotBlank() }.toSet()
    dataStore.edit { prefs ->
      applyInPlaceMigrations(prefs)
      prefs[UserPrefKeys.FAVORITE_IDS] = clean
      prefs[UserPrefKeys.LEGACY_MEDIA_FAVS_MIGRATED] = true
    }
  }

  suspend fun setFavorite(trackId: String, isFavorite: Boolean): Set<String> {
    val cleanId = trackId.trim()
    var result: Set<String> = emptySet()
    dataStore.edit { prefs ->
      applyInPlaceMigrations(prefs)
      val current = (prefs[UserPrefKeys.FAVORITE_IDS] ?: emptySet()).toMutableSet()
      if (cleanId.isNotEmpty()) {
        if (isFavorite) current.add(cleanId) else current.remove(cleanId)
      }
      val updated = current.toSet()
      prefs[UserPrefKeys.FAVORITE_IDS] = updated
      prefs[UserPrefKeys.LEGACY_MEDIA_FAVS_MIGRATED] = true
      result = updated
    }
    return result
  }

  suspend fun toggleFavorite(trackId: String): Boolean {
    val cleanId = trackId.trim()
    if (cleanId.isEmpty()) return false
    var nowFav = false
    dataStore.edit { prefs ->
      applyInPlaceMigrations(prefs)
      val current = (prefs[UserPrefKeys.FAVORITE_IDS] ?: emptySet()).toMutableSet()
      nowFav = if (current.contains(cleanId)) {
        current.remove(cleanId)
        false
      } else {
        current.add(cleanId)
        true
      }
      prefs[UserPrefKeys.FAVORITE_IDS] = current.toSet()
      prefs[UserPrefKeys.LEGACY_MEDIA_FAVS_MIGRATED] = true
    }
    return nowFav
  }

  suspend fun recordTrackPlayed(trackId: String) {
    if (trackId.isBlank()) return
    dataStore.edit { prefs ->
      val counts = decodeKeyCountList(prefs[UserPrefKeys.PLAY_COUNTS_LIST_JSON]).toMutableMap()
      counts[trackId] = (counts[trackId] ?: 0) + 1
      prefs[UserPrefKeys.PLAY_COUNTS_LIST_JSON] = encodeKeyCountList(counts)

      val playedAt = decodeKeyLongList(prefs[UserPrefKeys.LAST_PLAYED_AT_LIST_JSON]).toMutableMap()
      playedAt[trackId] = System.currentTimeMillis()
      prefs[UserPrefKeys.LAST_PLAYED_AT_LIST_JSON] = encodeKeyLongList(playedAt)
    }
  }

  suspend fun saveAllTracksOrder(orderedIds: List<String>) {
    dataStore.edit { it[UserPrefKeys.ALL_TRACKS_ORDER] = JSONArray(orderedIds).toString() }
  }

  suspend fun markReorderHintShown() {
    dataStore.edit { it[UserPrefKeys.REORDER_HINT_SHOWN] = true }
  }

  suspend fun saveVideoViewMode(mode: VideoViewMode) {
    dataStore.edit { it[UserPrefKeys.VIDEO_VIEW_MODE] = mode.wireName }
  }

  suspend fun saveVideoSortSpec(spec: VideoSortSpec) {
    dataStore.edit { prefs ->
      prefs[UserPrefKeys.VIDEO_SORT_FIELD] = spec.field.wireName
      prefs[UserPrefKeys.VIDEO_SORT_DIRECTION] = spec.direction.wireName
    }
  }

  suspend fun saveVideoManualOrder(orderedKeys: List<String>) {
    dataStore.edit { it[UserPrefKeys.VIDEO_MANUAL_ORDER] = JSONArray(orderedKeys).toString() }
  }

  suspend fun markVideoReorderHintShown() {
    dataStore.edit { it[UserPrefKeys.VIDEO_REORDER_HINT_SHOWN] = true }
  }

  suspend fun saveHiddenVideoViewMode(mode: VideoViewMode) {
    dataStore.edit { it[UserPrefKeys.HIDDEN_VIDEO_VIEW_MODE] = mode.wireName }
  }

  suspend fun saveHiddenVideoSortSpec(spec: VideoSortSpec) {
    dataStore.edit { prefs ->
      prefs[UserPrefKeys.HIDDEN_VIDEO_SORT_FIELD] = spec.field.wireName
      prefs[UserPrefKeys.HIDDEN_VIDEO_SORT_DIRECTION] = spec.direction.wireName
    }
  }

  suspend fun saveHiddenVideoManualOrder(orderedKeys: List<String>) {
    dataStore.edit { it[UserPrefKeys.HIDDEN_VIDEO_MANUAL_ORDER] = JSONArray(orderedKeys).toString() }
  }

  suspend fun markHiddenVideoReorderHintShown() {
    dataStore.edit { it[UserPrefKeys.HIDDEN_VIDEO_REORDER_HINT_SHOWN] = true }
  }

  suspend fun saveVideoIdentityRecords(records: List<VideoIdentityRecord>) {
    val encoded = jsonCodec.encodeToString(records)
    dataStore.edit { it[UserPrefKeys.VIDEO_IDENTITY_RECORDS_JSON] = encoded }
  }

  suspend fun getVideoIdentityRecordsSnapshot(): List<VideoIdentityRecord> {
    val raw = safeData.first()[UserPrefKeys.VIDEO_IDENTITY_RECORDS_JSON]
    return decodeVideoIdentityRecords(raw)
  }

  suspend fun saveVideoVolumeSyncStates(states: Map<String, VolumeSyncState>) {
    val encoded = jsonCodec.encodeToString(states)
    dataStore.edit { it[UserPrefKeys.VIDEO_VOLUME_SYNC_JSON] = encoded }
  }

  suspend fun getVideoVolumeSyncStatesSnapshot(): Map<String, VolumeSyncState> {
    val raw = safeData.first()[UserPrefKeys.VIDEO_VOLUME_SYNC_JSON]
    return decodeVolumeSyncStates(raw)
  }

  suspend fun getVideoResumeBootstrapSnapshot(): VideoResumeBootstrapSnapshot {
    val prefs = safeData.first()
    val remember = prefs[UserPrefKeys.REMEMBER_PLAYBACK_POSITION] ?: true
    val hiddenIds = buildHiddenVideoIds(decodeVideoIdentityRecords(prefs[UserPrefKeys.VIDEO_IDENTITY_RECORDS_JSON]))
    if (!remember) {
      return VideoResumeBootstrapSnapshot(
        rememberPlaybackPosition = false,
        positions = emptyMap(),
        hiddenVideoIds = hiddenIds,
      )
    }
    val positions = decodeVideoPlaybackPositions(prefs[UserPrefKeys.VIDEO_PLAYBACK_POSITIONS_JSON])
      .filterKeys { it.isNotBlank() && it !in hiddenIds }
    return VideoResumeBootstrapSnapshot(
      rememberPlaybackPosition = true,
      positions = positions,
      hiddenVideoIds = hiddenIds,
    )
  }

  suspend fun getVideoPlaybackPositionsSnapshot(): Map<String, VideoPlaybackPositionEntry> {
    return getVideoResumeBootstrapSnapshot().positions
  }

  suspend fun saveVideoPlaybackPositionsSnapshot(positions: Map<String, VideoPlaybackPositionEntry>) {
    dataStore.edit { prefs ->
      if (prefs[UserPrefKeys.REMEMBER_PLAYBACK_POSITION] == false) {
        prefs.remove(UserPrefKeys.VIDEO_PLAYBACK_POSITIONS_JSON)
        return@edit
      }
      val hiddenIds = buildHiddenVideoIds(decodeVideoIdentityRecords(prefs[UserPrefKeys.VIDEO_IDENTITY_RECORDS_JSON]))
      val pruned = pruneVideoPlaybackPositions(positions, hiddenIds)
      if (pruned.isEmpty()) {
        prefs.remove(UserPrefKeys.VIDEO_PLAYBACK_POSITIONS_JSON)
      } else {
        prefs[UserPrefKeys.VIDEO_PLAYBACK_POSITIONS_JSON] = jsonCodec.encodeToString(pruned)
      }
    }
  }

  suspend fun clearVideoPlaybackPositions() {
    dataStore.edit { prefs ->
      prefs.remove(UserPrefKeys.VIDEO_PLAYBACK_POSITIONS_JSON)
    }
  }

  suspend fun removeVideoPlaybackPositions(videoIds: Set<String>) {
    if (videoIds.isEmpty()) return
    dataStore.edit { prefs ->
      val current = decodeVideoPlaybackPositions(prefs[UserPrefKeys.VIDEO_PLAYBACK_POSITIONS_JSON])
      if (current.isEmpty()) return@edit
      val filtered = current.filterKeys { it !in videoIds }
      if (filtered.size == current.size) return@edit
      if (filtered.isEmpty()) {
        prefs.remove(UserPrefKeys.VIDEO_PLAYBACK_POSITIONS_JSON)
      } else {
        prefs[UserPrefKeys.VIDEO_PLAYBACK_POSITIONS_JSON] = jsonCodec.encodeToString(filtered)
      }
    }
  }

  suspend fun saveHiddenVaultPinEnvelope(envelopeJson: String) {
    dataStore.edit { it[UserPrefKeys.HIDDEN_VAULT_PIN_ENVELOPE] = envelopeJson }
  }

  suspend fun getHiddenVaultPinEnvelopeSnapshot(): String? =
    safeData.first()[UserPrefKeys.HIDDEN_VAULT_PIN_ENVELOPE]

  suspend fun setHiddenVaultBiometricEnabled(enabled: Boolean) {
    dataStore.edit { it[UserPrefKeys.HIDDEN_VAULT_BIOMETRIC_ENABLED] = enabled }
  }

  suspend fun saveHiddenVaultLockout(record: VaultLockoutRecord) {
    dataStore.edit {
      it[UserPrefKeys.HIDDEN_VAULT_LOCKOUT_JSON] = HiddenVaultCrypto.encodeLockoutRecord(record)
    }
  }

  suspend fun getHiddenVaultLockoutSnapshot(): VaultLockoutRecord =
    HiddenVaultCrypto.decodeLockoutRecord(safeData.first()[UserPrefKeys.HIDDEN_VAULT_LOCKOUT_JSON])

  suspend fun createPlaylist(name: String): Boolean {
    val trimmed = name.trim()
    if (trimmed.isEmpty()) return false
    dataStore.edit { prefs ->
      val names = decodeJsonStringList(prefs[UserPrefKeys.CUSTOM_PLAYLIST_NAMES]).toMutableList()
      if (!names.contains(trimmed)) {
        names.add(trimmed)
        prefs[UserPrefKeys.CUSTOM_PLAYLIST_NAMES] = JSONArray(names).toString()
      }
      val tracksKey = stringPreferencesKey("playlist_tracks_$trimmed")
      if (prefs[tracksKey] == null) {
        prefs[tracksKey] = "[]"
      }
    }
    return true
  }

  suspend fun renamePlaylist(oldName: String, newName: String): Boolean {
    val trimmedNew = newName.trim()
    if (trimmedNew.isEmpty() || oldName == trimmedNew) return false
    dataStore.edit { prefs ->
      val names = decodeJsonStringList(prefs[UserPrefKeys.CUSTOM_PLAYLIST_NAMES]).toMutableList()
      val idx = names.indexOf(oldName)
      if (idx < 0 || names.contains(trimmedNew)) return@edit
      names[idx] = trimmedNew
      prefs[UserPrefKeys.CUSTOM_PLAYLIST_NAMES] = JSONArray(names).toString()

      val oldKey = stringPreferencesKey("playlist_tracks_$oldName")
      val newKey = stringPreferencesKey("playlist_tracks_$trimmedNew")
      prefs[newKey] = prefs[oldKey] ?: "[]"
      prefs.remove(oldKey)
    }
    return true
  }

  suspend fun deletePlaylist(name: String) {
    dataStore.edit { prefs ->
      val names = decodeJsonStringList(prefs[UserPrefKeys.CUSTOM_PLAYLIST_NAMES])
        .filterNot { it == name }
      prefs[UserPrefKeys.CUSTOM_PLAYLIST_NAMES] = JSONArray(names).toString()
      prefs.remove(stringPreferencesKey("playlist_tracks_$name"))
    }
  }

  suspend fun addTracksToPlaylist(name: String, trackIds: List<String>) {
    val trimmed = name.trim()
    if (trimmed.isEmpty() || trackIds.isEmpty()) return
    dataStore.edit { prefs ->
      val names = decodeJsonStringList(prefs[UserPrefKeys.CUSTOM_PLAYLIST_NAMES]).toMutableList()
      if (!names.contains(trimmed)) {
        names.add(trimmed)
        prefs[UserPrefKeys.CUSTOM_PLAYLIST_NAMES] = JSONArray(names).toString()
      }
      val key = stringPreferencesKey("playlist_tracks_$trimmed")
      val current = decodeJsonStringList(prefs[key]).toMutableList()
      trackIds.forEach { id ->
        if (id.isNotBlank() && !current.contains(id)) current.add(id)
      }
      prefs[key] = JSONArray(current).toString()
    }
  }

  suspend fun updatePlaylistTracks(name: String, orderedIds: List<String>) {
    dataStore.edit { prefs ->
      prefs[stringPreferencesKey("playlist_tracks_$name")] = JSONArray(orderedIds).toString()
    }
  }

  suspend fun removeTrackFromPlaylist(name: String, trackId: String) {
    val trimmed = name.trim()
    if (trimmed.isEmpty() || trackId.isBlank()) return
    dataStore.edit { prefs ->
      val key = stringPreferencesKey("playlist_tracks_$trimmed")
      val current = decodeJsonStringList(prefs[key])
      val updated = current.filterNot { it == trackId }
      if (updated.size != current.size) {
        prefs[key] = JSONArray(updated).toString()
      }
    }
  }

  suspend fun getCustomLyrics(trackId: String): List<LyricLine> {
    if (trackId.isBlank()) return emptyList()
    val raw = safeData.first()[stringPreferencesKey("custom_lyrics_$trackId")] ?: return emptyList()
    return runCatching {
      val arr = JSONArray(raw)
      List(arr.length()) { idx ->
        val obj = arr.getJSONObject(idx)
        LyricLine(
          timeMs = obj.optLong("timeMs", -1L),
          text = obj.optString("text", ""),
        )
      }.filter { it.text.isNotBlank() }
    }.getOrDefault(emptyList())
  }

  suspend fun saveCustomLyrics(trackId: String, lines: List<LyricLine>) {
    if (trackId.isBlank()) return
    val nonBlankLines = lines.filter { it.text.isNotBlank() }
    if (nonBlankLines.isEmpty()) {
      clearCustomLyrics(trackId)
      return
    }
    val arr = JSONArray()
    nonBlankLines.forEach { line ->
      arr.put(JSONObject().apply {
        put("timeMs", line.timeMs)
        put("text", line.text)
      })
    }
    dataStore.edit { prefs ->
      prefs[stringPreferencesKey("custom_lyrics_$trackId")] = arr.toString()
      val avail = (prefs[UserPrefKeys.LYRICS_AVAILABLE_TRACKS] ?: emptySet()).toMutableSet()
      avail.add(trackId.trim().lowercase())
      prefs[UserPrefKeys.LYRICS_AVAILABLE_TRACKS] = avail
    }
  }

  suspend fun clearCustomLyrics(trackId: String) {
    if (trackId.isBlank()) return
    dataStore.edit { prefs ->
      prefs.remove(stringPreferencesKey("custom_lyrics_$trackId"))
      val avail = (prefs[UserPrefKeys.LYRICS_AVAILABLE_TRACKS] ?: emptySet()).toMutableSet()
      if (avail.remove(trackId.trim().lowercase())) {
        prefs[UserPrefKeys.LYRICS_AVAILABLE_TRACKS] = avail
      }
    }
  }

  suspend fun getLyricsAvailableTrackIdsSnapshot(): Set<String> =
    extractLyricsAvailableTrackIds(safeData.first())

  suspend fun markLyricsAvailable(trackKey: String) {
    val cleanKey = trackKey.trim().lowercase()
    if (cleanKey.isEmpty()) return
    dataStore.edit { prefs ->
      val avail = prefs[UserPrefKeys.LYRICS_AVAILABLE_TRACKS] ?: emptySet()
      if (!avail.contains(cleanKey)) {
        prefs[UserPrefKeys.LYRICS_AVAILABLE_TRACKS] = avail + cleanKey
      }
    }
  }

  suspend fun markLyricsAvailableBatch(trackKeys: Collection<String>) {
    val normalized = trackKeys.mapNotNull { key ->
      key.trim().lowercase().takeIf { it.isNotEmpty() }
    }
    if (normalized.isEmpty()) return
    dataStore.edit { prefs ->
      val current = prefs[UserPrefKeys.LYRICS_AVAILABLE_TRACKS] ?: emptySet()
      if (!current.containsAll(normalized)) {
        prefs[UserPrefKeys.LYRICS_AVAILABLE_TRACKS] = current + normalized
      }
    }
  }

  suspend fun unmarkLyricsAvailable(trackKey: String) {
    val cleanKey = trackKey.trim().lowercase()
    if (cleanKey.isEmpty()) return
    dataStore.edit { prefs ->
      val current = prefs[UserPrefKeys.LYRICS_AVAILABLE_TRACKS] ?: emptySet()
      if (current.contains(cleanKey)) {
        prefs[UserPrefKeys.LYRICS_AVAILABLE_TRACKS] = current - cleanKey
      }
    }
  }

  private fun extractLyricsAvailableTrackIds(prefs: Preferences): Set<String> {
    val result = HashSet<String>()
    prefs[UserPrefKeys.LYRICS_AVAILABLE_TRACKS]?.forEach { rawId ->
      val normalized = rawId.trim().lowercase()
      if (normalized.isNotEmpty()) result.add(normalized)
    }
    prefs.asMap().forEach { (key, value) ->
      if (key.name.startsWith("custom_lyrics_") && value is String) {
        val trimmed = value.trim()
        if (trimmed.isNotEmpty() && trimmed != "[]") {
          val trackId = key.name.removePrefix("custom_lyrics_").trim().lowercase()
          if (trackId.isNotEmpty()) result.add(trackId)
        }
      }
    }
    return result
  }

  suspend fun getVerseTrackPreferences(track: AudioTrack?): VerseTrackPreferences {
    val trackKey = VerseTrackPreferences.resolveTrackKey(track) ?: return VerseTrackPreferences()
    return getVerseTrackPreferencesByKey(trackKey)
  }

  suspend fun getVerseTrackPreferencesByKey(trackKey: String): VerseTrackPreferences {
    val cleanKey = trackKey.trim()
    if (cleanKey.isEmpty()) return VerseTrackPreferences()
    val raw = safeData.first()[UserPrefKeys.VERSE_TRACK_PREFERENCES_JSON]
    return decodeVerseTrackPreferences(raw)[cleanKey] ?: VerseTrackPreferences()
  }

  suspend fun updateVerseSyncOffset(track: AudioTrack?, syncOffsetMs: Long) {
    val trackKey = VerseTrackPreferences.resolveTrackKey(track) ?: return
    saveVerseTrackPreferences(trackKey = trackKey, syncOffsetMs = syncOffsetMs)
  }

  suspend fun updateVerseFontScaleLevel(track: AudioTrack?, fontScaleLevel: Int) {
    val trackKey = VerseTrackPreferences.resolveTrackKey(track) ?: return
    saveVerseTrackPreferences(trackKey = trackKey, fontScaleLevel = fontScaleLevel)
  }

  suspend fun saveVerseTrackPreferences(
    trackKey: String,
    syncOffsetMs: Long? = null,
    fontScaleLevel: Int? = null,
  ) {
    val cleanKey = trackKey.trim()
    if (cleanKey.isEmpty()) return
    if (syncOffsetMs == null && fontScaleLevel == null) return

    dataStore.edit { prefs ->
      val current = decodeVerseTrackPreferences(prefs[UserPrefKeys.VERSE_TRACK_PREFERENCES_JSON])
        .toMutableMap()
      val existing = current[cleanKey]
      val base = existing ?: VerseTrackPreferences()
      val merged = VerseTrackPreferences(
        syncOffsetMs = syncOffsetMs ?: base.syncOffsetMs,
        fontScaleLevel = fontScaleLevel ?: base.fontScaleLevel,
        updatedAtMs = base.updatedAtMs,
      ).normalized()

      if (existing != null &&
        existing.syncOffsetMs == merged.syncOffsetMs &&
        existing.fontScaleLevel == merged.fontScaleLevel
      ) {
        return@edit
      }
      if (existing == null && merged.isDefault) {
        return@edit
      }

      if (merged.isDefault) {
        current.remove(cleanKey)
      } else {
        current[cleanKey] = merged.copy(updatedAtMs = System.currentTimeMillis())
      }

      val pruned = pruneVerseTrackPreferences(current)
      if (pruned.isEmpty()) {
        prefs.remove(UserPrefKeys.VERSE_TRACK_PREFERENCES_JSON)
      } else {
        prefs[UserPrefKeys.VERSE_TRACK_PREFERENCES_JSON] = jsonCodec.encodeToString(pruned)
      }
    }
  }

  suspend fun saveEqualizerState(state: EqualizerState) {
    dataStore.edit { prefs ->
      prefs[UserPrefKeys.EQ_ENABLED] = state.enabled
      prefs[UserPrefKeys.EQ_MASTER_VOLUME] = state.masterVolume.toDouble()
      prefs[UserPrefKeys.EQ_BASS_DB] = state.bassDb.toDouble()
      prefs[UserPrefKeys.EQ_BASS_MODE] = state.bassMode.wireName
      prefs[UserPrefKeys.EQ_TREBLE_DB] = state.trebleDb.toDouble()
      prefs[UserPrefKeys.EQ_VIRTUALIZER_ENABLED] = state.virtualizerEnabled
      prefs[UserPrefKeys.EQ_VIRTUAL_BASS] = state.virtualBass.toDouble()
      prefs[UserPrefKeys.EQ_SELECTED_PRESET] = state.selectedPreset
      prefs[UserPrefKeys.EQ_HAS_CUSTOM_PRESET] = state.hasCustomPreset
      prefs[UserPrefKeys.EQ_VISUALIZER_STYLE] = state.visualizerStyle.wireName
      state.bandsDb.take(10).forEachIndexed { idx, value ->
        prefs[doublePreferencesKey("eq_band_$idx")] = value.toDouble()
      }
      if (state.hasCustomPreset) {
        state.customBandsDb.take(10).forEachIndexed { idx, value ->
          prefs[doublePreferencesKey("eq_custom_band_$idx")] = value.toDouble()
        }
      }
    }
  }

  suspend fun saveVisualizerStyle(style: VisualizerStyle) {
    dataStore.edit { prefs ->
      prefs[UserPrefKeys.CANVAS_VISUALIZER_STYLE] = style.wireName
    }
  }

  suspend fun saveCanvasSettings(settings: CanvasSettings) {
    val clean = settings.normalized()
    dataStore.edit { prefs ->
      prefs[UserPrefKeys.CANVAS_SMOOTHING] = clean.smoothing.wireName
      prefs[UserPrefKeys.CANVAS_SENSITIVITY] = clean.sensitivity.toDouble()
      prefs[UserPrefKeys.CANVAS_FREQUENCY_TILT] = clean.frequencyTilt.wireName
      prefs[UserPrefKeys.CANVAS_REFRESH_MODE] = clean.refreshRateMode.wireName
    }
  }

  suspend fun setAuraLearningEnabled(enabled: Boolean) {
    dataStore.edit { prefs ->
      prefs[UserPrefKeys.AURA_LEARNING_ENABLED] = enabled
    }
    EchoAdaptivePrefs.syncLearningEnabled(appContext, enabled)
  }

  suspend fun dismissAuraSuggestion(suggestionKey: String) {
    if (suggestionKey.isBlank()) return
    dataStore.edit { prefs ->
      val current = decodeJsonStringList(prefs[UserPrefKeys.AURA_DISMISSED_SUGGESTIONS]).toMutableList()
      if (!current.contains(suggestionKey)) {
        current.add(suggestionKey)
        if (current.size > 50) current.removeAt(0)
        prefs[UserPrefKeys.AURA_DISMISSED_SUGGESTIONS] = JSONArray(current).toString()
      }
    }
  }

  suspend fun clearAuraPreferences() {
    dataStore.edit { prefs ->
      prefs.remove(UserPrefKeys.AURA_DISMISSED_SUGGESTIONS)
    }
  }

  suspend fun saveNotificationSettings(settings: NotificationSettings) {
    dataStore.edit { prefs ->
      prefs[UserPrefKeys.NEW_SONG_NOTIF_ENABLED] = settings.enabled
      prefs[UserPrefKeys.NEW_SONG_NOTIF_SOUND_ENABLED] = settings.soundEnabled
      prefs[UserPrefKeys.NEW_SONG_NOTIF_TONE_KEY] = settings.toneKey
    }
  }

  suspend fun saveProfileAvatar(pickedImageUri: Uri?): Boolean {
    if (pickedImageUri == null) return false
    return avatarWriteMutex.withLock {
      val existingPath = safeData.first()[UserPrefKeys.PROFILE_AVATAR_PATH]
      val destDir = File(appContext.filesDir, "sonva_avatars").apply { mkdirs() }
      val targetFile = File(destDir, "avatar_${System.currentTimeMillis()}.jpg")
      val copied = runCatching {
        appContext.contentResolver.openInputStream(pickedImageUri)?.use { input ->
          targetFile.outputStream().use { output -> input.copyTo(output) }
        }
        targetFile.exists() && targetFile.length() > 0L
      }.getOrDefault(false)
      if (!copied) {
        runCatching { targetFile.delete() }
        return@withLock false
      }
      dataStore.edit { prefs ->
        prefs[UserPrefKeys.PROFILE_AVATAR_PATH] = targetFile.absolutePath
      }
      if (!existingPath.isNullOrBlank() && existingPath != targetFile.absolutePath) {
        val oldFile = File(existingPath)
        if (oldFile.exists() && oldFile.parentFile == destDir) runCatching { oldFile.delete() }
      }
      true
    }
  }

  suspend fun removeProfileAvatar() {
    avatarWriteMutex.withLock {
      val existingPath = safeData.first()[UserPrefKeys.PROFILE_AVATAR_PATH]
      dataStore.edit { prefs ->
        prefs.remove(UserPrefKeys.PROFILE_AVATAR_PATH)
      }
      if (!existingPath.isNullOrBlank()) {
        runCatching { File(existingPath).delete() }
      }
    }
  }

  suspend fun setMinAudioDurationSec(seconds: Int) {
    dataStore.edit { prefs ->
      prefs[UserPrefKeys.MIN_AUDIO_DURATION_SEC] = seconds.coerceIn(0, 300)
    }
  }

  suspend fun savePlaybackBehavior(settings: PlaybackBehaviorSettings) {
    dataStore.edit { prefs ->
      prefs[UserPrefKeys.PAUSE_ON_HEADSET_DISCONNECT] = settings.pauseOnHeadsetDisconnect
      prefs[UserPrefKeys.REMEMBER_PLAYBACK_POSITION] = settings.rememberPlaybackPosition
      prefs[UserPrefKeys.DEFAULT_VIDEO_RESIZE_MODE] = settings.defaultVideoResizeMode.coerceIn(0, 2)
      prefs[UserPrefKeys.VIDEO_AUTO_ROTATE_FULLSCREEN] = settings.videoAutoRotateFullscreen
      if (!settings.rememberPlaybackPosition) {
        prefs.remove(UserPrefKeys.VIDEO_PLAYBACK_POSITIONS_JSON)
      }
    }
  }

  suspend fun computeCacheStats(): CacheStorageStats {
    val albumArtBytes = directoryBytes(File(appContext.cacheDir, "album_art"))
    val videoThumbBytes = directoryBytes(File(appContext.cacheDir, "video_thumbnails"))
    val trimTempBytes = directoryBytes(File(appContext.cacheDir, "sonva_trim_tmp"))
    val prefs = safeData.first()
    val waveformCount = prefs.asMap().keys.count { it.name.startsWith("waveform_peaks_") }
    return CacheStorageStats(
      totalBytes = albumArtBytes + videoThumbBytes + trimTempBytes,
      albumArtBytes = albumArtBytes,
      videoThumbBytes = videoThumbBytes,
      trimTempBytes = trimTempBytes,
      waveformEntryCount = waveformCount,
    )
  }

  suspend fun clearAppCache(): CacheStorageStats {
    listOf("album_art", "video_thumbnails", "sonva_trim_tmp").forEach { folder ->
      val dir = File(appContext.cacheDir, folder)
      if (dir.exists()) {
        runCatching {
          dir.listFiles()?.forEach { child ->
            if (child.isDirectory) child.deleteRecursively() else child.delete()
          }
        }
      }
    }
    dataStore.edit { prefs ->
      val waveformKeys = prefs.asMap().keys
        .filter { it.name.startsWith("waveform_peaks_") }
        .toList()
      waveformKeys.forEach { key -> prefs.remove(key) }
    }
    return computeCacheStats()
  }

  suspend fun exportFullAppBackupJson(): String {
    val prefs = safeData.first()
    val favs = resolveFavoriteIds(prefs)
    val playlistNames = decodeJsonStringList(prefs[UserPrefKeys.CUSTOM_PLAYLIST_NAMES])

    val root = JSONObject().apply {
      put("schemaVersion", 1)
      put("app", "Sonva")
      put("exportedAtMs", System.currentTimeMillis())
      put("userName", prefs[UserPrefKeys.USER_NAME].orEmpty())
      put("languageCode", AppLanguage.fromCode(prefs[UserPrefKeys.APP_LANGUAGE]).code)
      put("themeMode", SonvaThemeMode.fromWireName(prefs[UserPrefKeys.THEME_MODE]).wireName)
      put("accentColorArgb", prefs[UserPrefKeys.ACCENT_COLOR_ARGB] ?: 0xFFFF9D2EL)
      put("backgroundOpacity", prefs[UserPrefKeys.BACKGROUND_OPACITY] ?: 0.28)
      put("backgroundBlur", prefs[UserPrefKeys.BACKGROUND_BLUR] ?: 0.0)
      put("notificationEnabled", prefs[UserPrefKeys.NEW_SONG_NOTIF_ENABLED] ?: true)
      put("notificationSoundEnabled", prefs[UserPrefKeys.NEW_SONG_NOTIF_SOUND_ENABLED] ?: true)
      put(
        "notificationToneKey",
        NotificationToneOption.fromKey(prefs[UserPrefKeys.NEW_SONG_NOTIF_TONE_KEY]).key,
      )
      put("minAudioDurationSec", (prefs[UserPrefKeys.MIN_AUDIO_DURATION_SEC] ?: 0).coerceAtLeast(0))
      put(
        "playbackBehavior",
        JSONObject().apply {
          put("pauseOnHeadsetDisconnect", prefs[UserPrefKeys.PAUSE_ON_HEADSET_DISCONNECT] ?: true)
          put("rememberPlaybackPosition", prefs[UserPrefKeys.REMEMBER_PLAYBACK_POSITION] ?: true)
          put("defaultVideoResizeMode", (prefs[UserPrefKeys.DEFAULT_VIDEO_RESIZE_MODE] ?: 0).coerceIn(0, 2))
          put("videoAutoRotateFullscreen", prefs[UserPrefKeys.VIDEO_AUTO_ROTATE_FULLSCREEN] ?: false)
        },
      )
      put("favoriteIds", JSONArray(favs.toList()))
      put(
        "customPlaylists",
        JSONObject().apply {
          playlistNames.forEach { name ->
            val trackIds = decodeJsonStringList(prefs[stringPreferencesKey("playlist_tracks_$name")])
            put(name, JSONArray(trackIds))
          }
        },
      )
      put(
        "customLyrics",
        JSONObject().apply {
          prefs.asMap().forEach { (key, value) ->
            if (key.name.startsWith("custom_lyrics_") && value is String && value.isNotBlank()) {
              val trackId = key.name.removePrefix("custom_lyrics_")
              val parsed = runCatching { JSONArray(value) }.getOrNull()
              if (trackId.isNotBlank() && parsed != null) {
                put(trackId, parsed)
              }
            }
          }
        },
      )
    }
    return root.toString(2)
  }

  suspend fun importFullAppBackupJson(rawJson: String): Boolean {
    val root = runCatching { JSONObject(rawJson) }.getOrNull() ?: return false
    if (root.optString("app") != "Sonva" && !root.has("schemaVersion")) return false

    val parsedFavorites = mutableSetOf<String>()
    root.optJSONArray("favoriteIds")?.let { arr ->
      for (i in 0 until arr.length()) {
        val id = arr.optString(i, "")
        if (id.isNotBlank()) parsedFavorites.add(id)
      }
    }

    val parsedPlaylists = linkedMapOf<String, List<String>>()
    root.optJSONObject("customPlaylists")?.let { plObj ->
      val keys = plObj.keys()
      while (keys.hasNext()) {
        val name = keys.next().trim()
        if (name.isEmpty()) continue
        val arr = plObj.optJSONArray(name)
        val ids = if (arr != null) {
          List(arr.length()) { idx -> arr.optString(idx, "") }.filter { it.isNotBlank() }
        } else emptyList()
        parsedPlaylists[name] = ids
      }
    }

    val parsedLyrics = linkedMapOf<String, String>()
    root.optJSONObject("customLyrics")?.let { lyrObj ->
      val keys = lyrObj.keys()
      while (keys.hasNext()) {
        val trackId = keys.next().trim()
        if (trackId.isEmpty()) continue
        val arr = lyrObj.optJSONArray(trackId) ?: continue
        parsedLyrics[trackId] = arr.toString()
      }
    }

    dataStore.edit { prefs ->
      if (root.has("userName")) {
        prefs[UserPrefKeys.USER_NAME] = root.optString("userName", "").trim()
      }
      if (root.has("languageCode")) {
        prefs[UserPrefKeys.APP_LANGUAGE] = AppLanguage.fromCode(root.optString("languageCode")).code
      }
      if (root.has("themeMode")) {
        prefs[UserPrefKeys.THEME_MODE] = SonvaThemeMode.fromWireName(root.optString("themeMode")).wireName
      }
      if (root.has("accentColorArgb")) {
        prefs[UserPrefKeys.ACCENT_COLOR_ARGB] = root.optLong("accentColorArgb", 0xFFFF9D2EL)
      }
      if (root.has("backgroundOpacity")) {
        prefs[UserPrefKeys.BACKGROUND_OPACITY] = root.optDouble("backgroundOpacity", 0.28).coerceIn(0.0, 0.85)
      }
      if (root.has("backgroundBlur")) {
        prefs[UserPrefKeys.BACKGROUND_BLUR] = root.optDouble("backgroundBlur", 0.0).coerceIn(0.0, 20.0)
      }
      if (root.has("notificationEnabled")) {
        prefs[UserPrefKeys.NEW_SONG_NOTIF_ENABLED] = root.optBoolean("notificationEnabled", true)
      }
      if (root.has("notificationSoundEnabled")) {
        prefs[UserPrefKeys.NEW_SONG_NOTIF_SOUND_ENABLED] = root.optBoolean("notificationSoundEnabled", true)
      }
      if (root.has("notificationToneKey")) {
        prefs[UserPrefKeys.NEW_SONG_NOTIF_TONE_KEY] =
          NotificationToneOption.fromKey(root.optString("notificationToneKey")).key
      }
      if (root.has("minAudioDurationSec")) {
        prefs[UserPrefKeys.MIN_AUDIO_DURATION_SEC] = root.optInt("minAudioDurationSec", 0).coerceIn(0, 300)
      }
      root.optJSONObject("playbackBehavior")?.let { pb ->
        prefs[UserPrefKeys.PAUSE_ON_HEADSET_DISCONNECT] = pb.optBoolean("pauseOnHeadsetDisconnect", true)
        prefs[UserPrefKeys.REMEMBER_PLAYBACK_POSITION] = pb.optBoolean("rememberPlaybackPosition", true)
        prefs[UserPrefKeys.DEFAULT_VIDEO_RESIZE_MODE] = pb.optInt("defaultVideoResizeMode", 0).coerceIn(0, 2)
        prefs[UserPrefKeys.VIDEO_AUTO_ROTATE_FULLSCREEN] = pb.optBoolean("videoAutoRotateFullscreen", false)
      }
      if (root.has("favoriteIds")) {
        prefs[UserPrefKeys.FAVORITE_IDS] = parsedFavorites
        prefs[UserPrefKeys.LEGACY_MEDIA_FAVS_MIGRATED] = true
      }
      if (root.has("customPlaylists")) {
        val mergedNames = decodeJsonStringList(prefs[UserPrefKeys.CUSTOM_PLAYLIST_NAMES]).toMutableList()
        parsedPlaylists.forEach { (name, ids) ->
          if (!mergedNames.contains(name)) mergedNames.add(name)
          val key = stringPreferencesKey("playlist_tracks_$name")
          val existingIds = decodeJsonStringList(prefs[key]).toMutableList()
          ids.forEach { id -> if (!existingIds.contains(id)) existingIds.add(id) }
          prefs[key] = JSONArray(existingIds).toString()
        }
        prefs[UserPrefKeys.CUSTOM_PLAYLIST_NAMES] = JSONArray(mergedNames).toString()
      }
      if (parsedLyrics.isNotEmpty()) {
        val avail = (prefs[UserPrefKeys.LYRICS_AVAILABLE_TRACKS] ?: emptySet()).toMutableSet()
        parsedLyrics.forEach { (trackId, encoded) ->
          prefs[stringPreferencesKey("custom_lyrics_$trackId")] = encoded
          avail.add(trackId.lowercase())
        }
        prefs[UserPrefKeys.LYRICS_AVAILABLE_TRACKS] = avail
      }
    }
    if (root.has("languageCode")) {
      val importedLang = AppLanguage.fromCode(root.optString("languageCode"))
      EchoNotificationLocalizer.updateCachedLanguage(appContext, importedLang)
      EchoNotificationLocalizer.syncExistingAudioChannels(appContext, importedLang)
    }
    return true
  }

  private fun directoryBytes(dir: File): Long {
    if (!dir.exists()) return 0L
    return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
  }

  suspend fun getCachedWaveform(sourceKey: String): List<Float>? {
    val hash = stableHash(sourceKey)
    val raw = safeData.first()[stringPreferencesKey("waveform_peaks_$hash")] ?: return null
    return runCatching {
      val arr = JSONArray(raw)
      List(arr.length()) { idx -> arr.optDouble(idx, 0.2).toFloat().coerceIn(0.05f, 1f) }
    }.getOrNull()?.takeIf { it.isNotEmpty() }
  }

  suspend fun saveCachedWaveform(sourceKey: String, peaks: List<Float>) {
    if (peaks.isEmpty()) return
    val hash = stableHash(sourceKey)
    val arr = JSONArray()
    peaks.forEach { arr.put(it.toDouble()) }
    dataStore.edit { prefs ->
      prefs[stringPreferencesKey("waveform_peaks_$hash")] = arr.toString()
    }
  }

  private fun stableHash(input: String): String {
    var h = 0x811c9dc5.toInt()
    input.forEach { ch ->
      h = h xor ch.code
      h *= 0x01000193
    }
    return Integer.toHexString(h)
  }

  private fun decodeJsonStringList(raw: String?): List<String> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching {
      val arr = JSONArray(raw)
      List(arr.length()) { idx -> arr.optString(idx, "") }.filter { it.isNotBlank() }
    }.getOrDefault(emptyList())
  }

  private fun decodeKeyCountList(raw: String?): Map<String, Int> {
    val list = decodeJsonStringList(raw)
    return buildMap {
      list.forEach { entry ->
        val idx = entry.lastIndexOf(':')
        if (idx > 0) {
          val id = entry.substring(0, idx)
          val count = entry.substring(idx + 1).toIntOrNull() ?: 0
          if (id.isNotBlank() && count > 0) put(id, count)
        }
      }
    }
  }

  private fun encodeKeyCountList(map: Map<String, Int>): String {
    val arr = JSONArray()
    map.forEach { (id, count) -> arr.put("$id:$count") }
    return arr.toString()
  }

  private fun decodeKeyLongList(raw: String?): Map<String, Long> {
    val list = decodeJsonStringList(raw)
    return buildMap {
      list.forEach { entry ->
        val idx = entry.lastIndexOf(':')
        if (idx > 0) {
          val id = entry.substring(0, idx)
          val ts = entry.substring(idx + 1).toLongOrNull() ?: 0L
          if (id.isNotBlank() && ts > 0L) put(id, ts)
        }
      }
    }
  }

  private fun encodeKeyLongList(map: Map<String, Long>): String {
    val arr = JSONArray()
    map.forEach { (id, ts) -> arr.put("$id:$ts") }
    return arr.toString()
  }

  private fun decodeVideoIdentityRecords(raw: String?): List<VideoIdentityRecord> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching {
      jsonCodec.decodeFromString<List<VideoIdentityRecord>>(raw)
    }.getOrDefault(emptyList())
  }

  private fun decodeVolumeSyncStates(raw: String?): Map<String, VolumeSyncState> {
    if (raw.isNullOrBlank()) return emptyMap()
    return runCatching {
      jsonCodec.decodeFromString<Map<String, VolumeSyncState>>(raw)
    }.getOrDefault(emptyMap())
  }

  private fun decodeVideoPlaybackPositions(raw: String?): Map<String, VideoPlaybackPositionEntry> {
    if (raw.isNullOrBlank()) return emptyMap()
    return runCatching {
      jsonCodec.decodeFromString<Map<String, VideoPlaybackPositionEntry>>(raw)
    }.getOrDefault(emptyMap())
  }

  private fun buildHiddenVideoIds(records: List<VideoIdentityRecord>): Set<String> {
    if (records.isEmpty()) return emptySet()
    val ids = HashSet<String>()
    records.forEach { rec ->
      if (rec.isHidden) {
        if (rec.recordId.isNotBlank()) ids.add(rec.recordId)
        val mediaIdTail = rec.lastKnownUri.substringAfterLast('/', "").trim()
        if (mediaIdTail.isNotEmpty() && mediaIdTail.all { it.isDigit() }) {
          val vol = rec.volumeName.ifBlank { "external" }
          ids.add("$vol:$mediaIdTail")
        }
      }
    }
    return ids
  }

  private fun pruneVideoPlaybackPositions(
    positions: Map<String, VideoPlaybackPositionEntry>,
    hiddenIds: Set<String>,
  ): Map<String, VideoPlaybackPositionEntry> {
    val valid = positions.entries
      .asSequence()
      .filter { (id, entry) ->
        id.isNotBlank() && id !in hiddenIds && entry.positionMs > 0L
      }
      .sortedByDescending { it.value.updatedAtMs }
      .take(MAX_VIDEO_PLAYBACK_POSITIONS)
      .toList()
    if (valid.isEmpty()) return emptyMap()
    return linkedMapOf<String, VideoPlaybackPositionEntry>().apply {
      valid.forEach { (id, entry) -> put(id, entry) }
    }
  }

  private fun decodeVerseTrackPreferences(raw: String?): Map<String, VerseTrackPreferences> {
    if (raw.isNullOrBlank()) return emptyMap()
    return runCatching {
      jsonCodec.decodeFromString<Map<String, VerseTrackPreferences>>(raw)
        .asSequence()
        .mapNotNull { (key, value) ->
          val cleanKey = key.trim()
          val normalized = value.normalized()
          if (cleanKey.isEmpty() || normalized.isDefault) null else cleanKey to normalized
        }
        .toMap(linkedMapOf())
    }.getOrDefault(emptyMap())
  }

  private fun pruneVerseTrackPreferences(
    entries: Map<String, VerseTrackPreferences>,
  ): Map<String, VerseTrackPreferences> {
    val valid = entries.entries
      .asSequence()
      .mapNotNull { (key, value) ->
        val cleanKey = key.trim()
        val normalized = value.normalized()
        if (cleanKey.isEmpty() || normalized.isDefault) null else cleanKey to normalized
      }
      .sortedByDescending { it.second.updatedAtMs }
      .take(MAX_VERSE_TRACK_PREFERENCES)
      .toList()
    if (valid.isEmpty()) return emptyMap()
    return linkedMapOf<String, VerseTrackPreferences>().apply {
      valid.forEach { (key, value) -> put(key, value) }
    }
  }

  private val jsonCodec = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
  }

  companion object {
    const val MAX_VIDEO_PLAYBACK_POSITIONS = 250
    const val MAX_VERSE_TRACK_PREFERENCES = 500

    @Volatile
    private var INSTANCE: UserPreferencesRepository? = null

    fun getInstance(context: Context): UserPreferencesRepository {
      return INSTANCE ?: synchronized(this) {
        INSTANCE ?: UserPreferencesRepository(context.applicationContext).also { INSTANCE = it }
      }
    }

    internal fun createForTesting(
      appContext: Context,
      dataStore: DataStore<Preferences>,
      autoMigrate: Boolean = false,
    ): UserPreferencesRepository = UserPreferencesRepository(
      appContext = appContext.applicationContext,
      dataStore = dataStore,
      autoMigrate = autoMigrate,
    )

    internal fun setInstanceForTesting(instance: UserPreferencesRepository?) {
      val previous = synchronized(this) {
        val prev = INSTANCE
        INSTANCE = instance
        if (instance == null) {
          EchoNotificationLocalizer.resetForTesting()
          EchoAdaptivePrefs.resetForTesting()
        }
        prev
      }
      if (previous != null && previous !== instance) {
        MediaEngineHolder.cancelPreferencesObserversForTesting(previous)
      }
    }
  }
}
