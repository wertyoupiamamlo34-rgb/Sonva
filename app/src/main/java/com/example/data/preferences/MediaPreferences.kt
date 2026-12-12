package com.example.data.preferences

import android.content.Context
import android.content.SharedPreferences
import android.os.Looper
import com.example.data.model.AudioTrack
import com.example.data.model.QueueEntry
import com.example.data.model.QueueEntryOrigin
import com.example.data.model.QueueSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * Persistent playback session and transport storage (`media_prefs`).
 *
 * Ownership boundary (RM-10):
 * - Authoritative owner of fast playback session/transport state:
 *   `last_queue`, `last_queue_source`, `last_index`, `last_position_ms`, `repeat_mode`, `shuffle_mode`.
 * - Legacy `favorites_ids` is retained strictly as a read-only one-time migration source for
 *   [UserPreferencesRepository]; all new favorite reads and writes belong exclusively to DataStore.
 */
object MediaPreferences {

  private const val PREF_NAME = "media_prefs"

  internal const val KEY_QUEUE = "last_queue"
  internal const val KEY_QUEUE_SOURCE = "last_queue_source"
  internal const val KEY_INDEX = "last_index"
  internal const val KEY_POSITION = "last_position_ms"
  private const val KEY_FAVORITES = "favorites_ids"
  private const val KEY_REPEAT = "repeat_mode"
  private const val KEY_SHUFFLE = "shuffle_mode"

  private val queueMigrationLock = Any()
  private val queueIoMutex = Mutex()
  @Volatile
  internal var beforeSessionCommitLockForTesting: (() -> Unit)? = null
  @Volatile
  internal var afterSessionCommitAttemptForTesting: ((Boolean) -> Unit)? = null

  sealed interface QueueLoadOutcome {
    data class Ready(
      val entries: List<QueueEntry>,
      val wasUpgraded: Boolean,
    ) : QueueLoadOutcome

    data class CorruptPreserved(
      val rawLength: Int,
    ) : QueueLoadOutcome

    data class PersistenceFailed(
      val rawLength: Int,
    ) : QueueLoadOutcome
  }

  data class PlaybackSessionSnapshot(
    val queueOutcome: QueueLoadOutcome,
    val source: QueueSource,
    val index: Int,
    val positionMs: Long,
    val repeatMode: Int,
    val shuffleMode: Boolean,
  )

  internal sealed interface QueueDecodeResult {
    data object Empty : QueueDecodeResult
    data class Corrupt(val rawLength: Int) : QueueDecodeResult
    data class Decoded(
      val entries: List<QueueEntry>,
      val needsEntryIdUpgrade: Boolean,
      val hasStructuralSkip: Boolean,
    ) : QueueDecodeResult
  }

  private fun prefs(context: Context): SharedPreferences =
    context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

  private fun isMainThread(): Boolean =
    runCatching { Looper.myLooper() == Looper.getMainLooper() }.getOrDefault(false)

  fun saveQueue(context: Context, items: List<AudioTrack>) {
    saveQueueEntries(context, items.map { QueueEntry.fromTrack(it) })
  }

  fun loadQueue(context: Context): List<AudioTrack> =
    loadQueueEntries(context).map { it.track }

  fun saveQueueEntries(context: Context, entries: List<QueueEntry>) {
    synchronized(queueMigrationLock) {
      prefs(context).edit().putString(KEY_QUEUE, encodeQueueEntriesJson(entries)).apply()
    }
  }

  /**
   * Synchronous queue loader. If legacy records lack `entryId`, upgrades them once under
   * [queueMigrationLock] and persists the generated IDs back to `SharedPreferences` without
   * blocking the Main Thread with `commit()` (uses `apply()` on Main Thread, `commit()` on
   * background threads). Corrupt JSON is never overwritten.
   */
  fun loadQueueEntries(context: Context): List<QueueEntry> =
    loadQueueEntriesInternal(prefs(context), forceCommit = false).let { outcome ->
      when (outcome) {
        is QueueLoadOutcome.Ready -> outcome.entries
        is QueueLoadOutcome.CorruptPreserved,
        is QueueLoadOutcome.PersistenceFailed,
        -> emptyList()
      }
    }

  /**
   * Suspend IO-safe loader/upgrader for playback session restoration (Phase 2+).
   * Runs on [Dispatchers.IO] under [queueIoMutex], commits any legacy `entryId` upgrade
   * synchronously to disk before returning [QueueLoadOutcome.Ready], and preserves original
   * `last_queue` untouched if JSON is corrupt or disk commit fails.
   */
  suspend fun loadQueueEntriesReady(context: Context): QueueLoadOutcome =
    withContext(Dispatchers.IO) {
      queueIoMutex.withLock {
        loadQueueEntriesInternal(prefs(context), forceCommit = true)
      }
    }

  /**
   * Atomically loads the complete playback session snapshot (queue, source, index, position,
   * repeat, shuffle) under [queueIoMutex] and [queueMigrationLock] on [Dispatchers.IO].
   */
  suspend fun loadPlaybackSessionReady(context: Context): PlaybackSessionSnapshot =
    withContext(Dispatchers.IO) {
      queueIoMutex.withLock {
        val sp = prefs(context)
        synchronized(queueMigrationLock) {
          PlaybackSessionSnapshot(
            queueOutcome = loadQueueEntriesInternal(sp, forceCommit = true),
            source = QueueSource.fromRaw(sp.getString(KEY_QUEUE_SOURCE, null)),
            index = sp.getInt(KEY_INDEX, 0).coerceAtLeast(0),
            positionMs = sp.getLong(KEY_POSITION, 0L).coerceAtLeast(0L),
            repeatMode = sp.getInt(KEY_REPEAT, 0).coerceIn(0, 2),
            shuffleMode = sp.getBoolean(KEY_SHUFFLE, false),
          )
        }
      }
    }

  internal fun loadQueueEntriesFromPrefs(
    sharedPreferences: SharedPreferences,
    forceCommit: Boolean,
  ): QueueLoadOutcome = loadQueueEntriesInternal(sharedPreferences, forceCommit)

  private fun loadQueueEntriesInternal(
    sharedPreferences: SharedPreferences,
    forceCommit: Boolean,
  ): QueueLoadOutcome = synchronized(queueMigrationLock) {
    val raw = sharedPreferences.getString(KEY_QUEUE, null)
    when (val decoded = decodeQueueEntriesWithStatus(raw)) {
      is QueueDecodeResult.Empty -> QueueLoadOutcome.Ready(emptyList(), wasUpgraded = false)
      is QueueDecodeResult.Corrupt -> QueueLoadOutcome.CorruptPreserved(decoded.rawLength)
      is QueueDecodeResult.Decoded -> {
        if (!decoded.needsEntryIdUpgrade || decoded.hasStructuralSkip) {
          return@synchronized QueueLoadOutcome.Ready(decoded.entries, wasUpgraded = false)
        }
        val upgradedJson = encodeQueueEntriesJson(decoded.entries)
        val editor = sharedPreferences.edit().putString(KEY_QUEUE, upgradedJson)
        val useCommit = forceCommit || !isMainThread()
        if (useCommit) {
          val ok = runCatching { editor.commit() }.getOrDefault(false)
          if (ok) {
            QueueLoadOutcome.Ready(decoded.entries, wasUpgraded = true)
          } else {
            QueueLoadOutcome.PersistenceFailed(rawLength = raw?.length ?: 0)
          }
        } else {
          editor.apply()
          QueueLoadOutcome.Ready(decoded.entries, wasUpgraded = true)
        }
      }
    }
  }

  fun saveQueueSource(context: Context, source: QueueSource) {
    synchronized(queueMigrationLock) {
      prefs(context).edit().putString(KEY_QUEUE_SOURCE, source.name).apply()
    }
  }

  fun loadQueueSource(context: Context): QueueSource = synchronized(queueMigrationLock) {
    val raw = prefs(context).getString(KEY_QUEUE_SOURCE, null)
    QueueSource.fromRaw(raw)
  }

  /**
   * Atomically batches the four queue session keys (`last_queue`, `last_queue_source`,
   * `last_index`, `last_position_ms`) into a single `SharedPreferences.Editor` transaction
   * using `apply()` (non-blocking for Main Thread callers).
   */
  fun saveQueueSession(
    context: Context,
    entries: List<QueueEntry>,
    source: QueueSource,
    index: Int,
    positionMs: Long,
  ) {
    synchronized(queueMigrationLock) {
      buildSessionEditor(prefs(context), entries, source, index, positionMs).apply()
    }
  }

  /**
   * IO-thread committed variant of [saveQueueSession]. Uses `commit()` inside [queueIoMutex]
   * and returns `true` only when [shouldCommit] holds under [queueMigrationLock] and all four
   * session keys are persisted cleanly to disk.
   */
  suspend fun saveQueueSessionCommitted(
    context: Context,
    entries: List<QueueEntry>,
    source: QueueSource,
    index: Int,
    positionMs: Long,
    shouldCommit: () -> Boolean = { true },
  ): Boolean = withContext(Dispatchers.IO) {
    queueIoMutex.withLock {
      beforeSessionCommitLockForTesting?.invoke()
      val committed = saveQueueSessionCommittedInternal(
        sharedPreferences = prefs(context),
        entries = entries,
        source = source,
        index = index,
        positionMs = positionMs,
        shouldCommit = shouldCommit,
      )
      afterSessionCommitAttemptForTesting?.invoke(committed)
      committed
    }
  }

  internal fun saveQueueSessionCommittedInternal(
    sharedPreferences: SharedPreferences,
    entries: List<QueueEntry>,
    source: QueueSource,
    index: Int,
    positionMs: Long,
    shouldCommit: () -> Boolean = { true },
  ): Boolean = synchronized(queueMigrationLock) {
    if (!shouldCommit()) return@synchronized false
    runCatching {
      buildSessionEditor(sharedPreferences, entries, source, index, positionMs).commit()
    }.getOrDefault(false)
  }

  private fun buildSessionEditor(
    sharedPreferences: SharedPreferences,
    entries: List<QueueEntry>,
    source: QueueSource,
    index: Int,
    positionMs: Long,
  ): SharedPreferences.Editor = sharedPreferences.edit()
    .putString(KEY_QUEUE, encodeQueueEntriesJson(entries))
    .putString(KEY_QUEUE_SOURCE, source.name)
    .putInt(KEY_INDEX, index.coerceAtLeast(0))
    .putLong(KEY_POSITION, positionMs.coerceAtLeast(0L))

  internal fun encodeQueueEntriesJson(entries: List<QueueEntry>): String {
    val array = buildJsonArray {
      entries.forEach { entry ->
        val track = entry.track
        val safeEntryId = entry.entryId.ifBlank { QueueEntry.newEntryId() }
        add(
          buildJsonObject {
            put("entryId", safeEntryId)
            put("origin", entry.origin.name)
            put("id", track.id)
            put("uri", track.uri)
            put("title", track.title)
            put("artist", track.artist)
            put("album", track.album)
            put("albumId", track.albumId)
            put("albumArtUri", track.albumArtUri)
            put("duration", track.durationMs)
            put("displayName", track.displayName)
            if (track.path != null) {
              put("path", track.path)
            } else {
              put("path", JsonNull)
            }
            put("dateAdded", track.dateAddedSec)
            put("size", track.sizeBytes)
          }
        )
      }
    }
    return array.toString()
  }

  internal fun decodeQueueEntriesJson(raw: String?): List<QueueEntry> =
    when (val decoded = decodeQueueEntriesWithStatus(raw)) {
      is QueueDecodeResult.Decoded -> decoded.entries
      is QueueDecodeResult.Empty,
      is QueueDecodeResult.Corrupt,
      -> emptyList()
    }

  internal fun decodeQueueEntriesWithStatus(raw: String?): QueueDecodeResult {
    if (raw.isNullOrBlank()) return QueueDecodeResult.Empty
    val parsedArray = runCatching {
      Json.parseToJsonElement(raw) as? JsonArray
    }.getOrNull() ?: return QueueDecodeResult.Corrupt(raw.length)

    val result = mutableListOf<QueueEntry>()
    var needsEntryIdUpgrade = false
    var hasStructuralSkip = false

    for (element in parsedArray) {
      val obj = element as? JsonObject
      if (obj == null) {
        hasStructuralSkip = true
        continue
      }
      val track = AudioTrack(
        id = obj.optString("id", ""),
        uri = obj.optString("uri", ""),
        title = obj.optString("title", ""),
        artist = obj.optString("artist", ""),
        album = obj.optString("album", ""),
        albumId = obj.optString("albumId", ""),
        albumArtUri = obj.optString("albumArtUri", ""),
        durationMs = obj.optLong("duration", 0L),
        displayName = obj.optString("displayName", ""),
        path = obj.optNullableString("path")?.ifBlank { null },
        dateAddedSec = obj.optLong("dateAdded", 0L),
        sizeBytes = obj.optLong("size", 0L),
      )

      val rawEntryId = obj.optNullableString("entryId")?.takeIf { it.isNotBlank() }
      val entryId = if (rawEntryId != null) {
        rawEntryId
      } else {
        needsEntryIdUpgrade = true
        QueueEntry.newEntryId()
      }

      val origin = if (!obj.containsKey("origin")) {
        QueueEntryOrigin.SOURCE_TRACK
      } else {
        val originEl = obj["origin"]
        if (originEl == null || originEl is JsonNull || originEl !is JsonPrimitive) {
          QueueEntryOrigin.UNKNOWN
        } else {
          QueueEntryOrigin.fromRaw(originEl.contentOrNull)
        }
      }

      result.add(
        QueueEntry(
          entryId = entryId,
          track = track,
          origin = origin,
        )
      )
    }

    if (result.isEmpty() && hasStructuralSkip) {
      return QueueDecodeResult.Corrupt(raw.length)
    }
    return QueueDecodeResult.Decoded(
      entries = result,
      needsEntryIdUpgrade = needsEntryIdUpgrade,
      hasStructuralSkip = hasStructuralSkip,
    )
  }

  private fun JsonObject.optNullableString(key: String): String? {
    val el = this[key] ?: return null
    if (el is JsonNull || el !is JsonPrimitive) return null
    return el.contentOrNull
  }

  private fun JsonObject.optString(key: String, default: String): String =
    optNullableString(key) ?: default

  private fun JsonObject.optLong(key: String, default: Long): Long {
    val el = this[key] ?: return default
    if (el is JsonNull || el !is JsonPrimitive) return default
    return el.longOrNull ?: el.contentOrNull?.toLongOrNull() ?: default
  }

  fun saveIndex(context: Context, index: Int) {
    synchronized(queueMigrationLock) {
      prefs(context).edit().putInt(KEY_INDEX, index.coerceAtLeast(0)).apply()
    }
  }

  fun loadIndex(context: Context): Int = synchronized(queueMigrationLock) {
    prefs(context).getInt(KEY_INDEX, 0).coerceAtLeast(0)
  }

  fun savePosition(context: Context, positionMs: Long) {
    synchronized(queueMigrationLock) {
      prefs(context).edit().putLong(KEY_POSITION, positionMs.coerceAtLeast(0L)).apply()
    }
  }

  fun loadPosition(context: Context): Long = synchronized(queueMigrationLock) {
    prefs(context).getLong(KEY_POSITION, 0L).coerceAtLeast(0L)
  }

  /**
   * Atomically persists both [KEY_INDEX] and [KEY_POSITION] in one SharedPreferences transaction.
   */
  fun savePlaybackProgress(context: Context, index: Int, positionMs: Long) {
    synchronized(queueMigrationLock) {
      prefs(context).edit()
        .putInt(KEY_INDEX, index.coerceAtLeast(0))
        .putLong(KEY_POSITION, positionMs.coerceAtLeast(0L))
        .apply()
    }
  }

  /**
   * Legacy read-only migration helper: returns `null` when `favorites_ids` has never been
   * written to `media_prefs`, or an immutable copy of the stored set when present.
   */
  fun loadFavoritesIfPresent(context: Context): Set<String>? = synchronized(queueMigrationLock) {
    val sp = prefs(context)
    if (!sp.contains(KEY_FAVORITES)) return@synchronized null
    val stored = sp.getStringSet(KEY_FAVORITES, emptySet()) ?: emptySet()
    stored.toSet()
  }

  @Deprecated("Favorites are owned exclusively by UserPreferencesRepository.")
  fun saveFavorites(context: Context, ids: Set<String>) {
    synchronized(queueMigrationLock) {
      prefs(context).edit().putStringSet(KEY_FAVORITES, ids.toSet()).apply()
    }
  }

  @Deprecated("Favorites are owned exclusively by UserPreferencesRepository.")
  fun loadFavorites(context: Context): MutableSet<String> = synchronized(queueMigrationLock) {
    val stored = prefs(context).getStringSet(KEY_FAVORITES, emptySet()) ?: emptySet()
    stored.toMutableSet()
  }

  fun saveRepeatMode(context: Context, mode: Int) {
    synchronized(queueMigrationLock) {
      prefs(context).edit().putInt(KEY_REPEAT, mode.coerceIn(0, 2)).apply()
    }
  }

  fun loadRepeatMode(context: Context): Int = synchronized(queueMigrationLock) {
    prefs(context).getInt(KEY_REPEAT, 0).coerceIn(0, 2)
  }

  fun saveShuffleMode(context: Context, on: Boolean) {
    synchronized(queueMigrationLock) {
      prefs(context).edit().putBoolean(KEY_SHUFFLE, on).apply()
    }
  }

  fun loadShuffleMode(context: Context): Boolean = synchronized(queueMigrationLock) {
    prefs(context).getBoolean(KEY_SHUFFLE, false)
  }
}

