package com.example

import android.content.SharedPreferences
import com.example.data.model.AudioTrack
import com.example.data.model.QueueEntry
import com.example.data.model.QueueEntryOrigin
import com.example.data.model.QueueSource
import com.example.data.preferences.MediaPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase1QueuePersistenceJvmTest {

  private fun sampleTrack(
    id: String,
    title: String = "Track $id",
    artist: String = "Artist $id",
    path: String? = "/music/track_$id.mp3",
  ) = AudioTrack(
    id = id,
    uri = "content://media/external/audio/media/$id",
    title = title,
    artist = artist,
    album = "Album $id",
    albumId = "alb_$id",
    albumArtUri = "content://media/external/audio/albumart/$id",
    durationMs = 180_000L + id.toLongOrNull().let { (it ?: 0L) * 1000L },
    displayName = "track_$id.mp3",
    path = path,
    dateAddedSec = 1_700_000_000L,
    sizeBytes = 4_000_000L,
  )

  private class InMemorySharedPreferences(
    initial: Map<String, Any?> = emptyMap(),
    var commitShouldSucceed: Boolean = true,
  ) : SharedPreferences {
    val store: MutableMap<String, Any?> = initial.toMutableMap()

    override fun getAll(): MutableMap<String, *> = store.toMutableMap()
    override fun getString(key: String?, defValue: String?): String? = (store[key] as? String) ?: defValue
    override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
      @Suppress("UNCHECKED_CAST")
      ((store[key] as? Set<String>)?.toMutableSet() ?: defValues)

    override fun getInt(key: String?, defValue: Int): Int = (store[key] as? Int) ?: defValue
    override fun getLong(key: String?, defValue: Long): Long = (store[key] as? Long) ?: defValue
    override fun getFloat(key: String?, defValue: Float): Float = (store[key] as? Float) ?: defValue
    override fun getBoolean(key: String?, defValue: Boolean): Boolean = (store[key] as? Boolean) ?: defValue
    override fun contains(key: String?): Boolean = store.containsKey(key)

    override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
      private val pending = mutableMapOf<String, Any?>()
      private val removals = mutableSetOf<String>()
      private var clearAll = false

      override fun putString(key: String?, value: String?): SharedPreferences.Editor = apply {
        if (key != null) pending[key] = value
      }

      override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor = apply {
        if (key != null) pending[key] = values?.toSet()
      }

      override fun putInt(key: String?, value: Int): SharedPreferences.Editor = apply {
        if (key != null) pending[key] = value
      }

      override fun putLong(key: String?, value: Long): SharedPreferences.Editor = apply {
        if (key != null) pending[key] = value
      }

      override fun putFloat(key: String?, value: Float): SharedPreferences.Editor = apply {
        if (key != null) pending[key] = value
      }

      override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor = apply {
        if (key != null) pending[key] = value
      }

      override fun remove(key: String?): SharedPreferences.Editor = apply {
        if (key != null) removals.add(key)
      }

      override fun clear(): SharedPreferences.Editor = apply { clearAll = true }

      override fun commit(): Boolean {
        if (!commitShouldSucceed) return false
        if (clearAll) store.clear()
        removals.forEach { store.remove(it) }
        store.putAll(pending)
        return true
      }

      override fun apply() {
        commit()
      }
    }

    override fun registerOnSharedPreferenceChangeListener(
      listener: SharedPreferences.OnSharedPreferenceChangeListener?,
    ) = Unit

    override fun unregisterOnSharedPreferenceChangeListener(
      listener: SharedPreferences.OnSharedPreferenceChangeListener?,
    ) = Unit
  }

  @Test
  fun `queue entry generates independent entryId from track id even for duplicates`() {
    val track = sampleTrack("42")
    val sourceEntry = QueueEntry.fromTrack(track, origin = QueueEntryOrigin.SOURCE_TRACK)
    val injectedEntry = QueueEntry.fromTrack(track, origin = QueueEntryOrigin.PLAY_NEXT_INJECTED)

    assertTrue(sourceEntry.entryId.isNotBlank())
    assertTrue(injectedEntry.entryId.isNotBlank())
    assertNotEquals(track.id, sourceEntry.entryId)
    assertNotEquals(track.id, injectedEntry.entryId)
    assertNotEquals(sourceEntry.entryId, injectedEntry.entryId)
  }

  @Test
  fun `encodes and decodes QueueEntry list preserving entryId, origin, track fields, and order`() {
    val trackA = sampleTrack("10", title = "Dawn", path = "/sdcard/Music/dawn.mp3")
    val trackB = sampleTrack("20", title = "Dusk", path = null)
    val entries = listOf(
      QueueEntry(entryId = "entry-uuid-1", track = trackA, origin = QueueEntryOrigin.SOURCE_TRACK),
      QueueEntry(entryId = "entry-uuid-2", track = trackB, origin = QueueEntryOrigin.PLAY_NEXT_INJECTED),
      QueueEntry(entryId = "entry-uuid-3", track = trackA, origin = QueueEntryOrigin.UNKNOWN),
    )

    val json = MediaPreferences.encodeQueueEntriesJson(entries)
    val restored = MediaPreferences.decodeQueueEntriesJson(json)

    assertEquals(3, restored.size)
    assertEquals(listOf("entry-uuid-1", "entry-uuid-2", "entry-uuid-3"), restored.map { it.entryId })
    assertEquals(
      listOf(
        QueueEntryOrigin.SOURCE_TRACK,
        QueueEntryOrigin.PLAY_NEXT_INJECTED,
        QueueEntryOrigin.UNKNOWN,
      ),
      restored.map { it.origin }
    )
    assertEquals(trackA, restored[0].track)
    assertEquals(trackB, restored[1].track)
    assertNull(restored[1].track.path)
    assertEquals(trackA, restored[2].track)
  }

  @Test
  fun `distinguishes missing origin, known origin, empty origin, null origin, and unknown origin without turning UNKNOWN into SOURCE_TRACK`() {
    assertEquals(QueueEntryOrigin.UNKNOWN, QueueEntryOrigin.fromRaw(null))
    assertEquals(QueueEntryOrigin.UNKNOWN, QueueEntryOrigin.fromRaw(""))
    assertEquals(QueueEntryOrigin.UNKNOWN, QueueEntryOrigin.fromRaw("   "))
    assertEquals(QueueEntryOrigin.UNKNOWN, QueueEntryOrigin.fromRaw("FUTURE_CUSTOM"))
    assertEquals(QueueEntryOrigin.UNKNOWN, QueueEntryOrigin.fromRaw("UNKNOWN"))
    assertEquals(QueueEntryOrigin.SOURCE_TRACK, QueueEntryOrigin.fromRaw("source_track"))
    assertEquals(QueueEntryOrigin.PLAY_NEXT_INJECTED, QueueEntryOrigin.fromRaw("PLAY_NEXT_INJECTED"))

    val json = """
      [
        {"id": "1", "uri": "u1", "title": "Legacy Missing Origin"},
        {"id": "2", "uri": "u2", "title": "Known Source", "entryId": "e2", "origin": "SOURCE_TRACK"},
        {"id": "3", "uri": "u3", "title": "Known PlayNext", "entryId": "e3", "origin": "PLAY_NEXT_INJECTED"},
        {"id": "4", "uri": "u4", "title": "Unknown Value", "entryId": "e4", "origin": "EXTERNAL_SHARE"},
        {"id": "5", "uri": "u5", "title": "Empty Origin", "entryId": "e5", "origin": ""},
        {"id": "6", "uri": "u6", "title": "Null Origin", "entryId": "e6", "origin": null},
        {"id": "7", "uri": "u7", "title": "Explicit Unknown", "entryId": "e7", "origin": "UNKNOWN"}
      ]
    """.trimIndent()

    val decoded = MediaPreferences.decodeQueueEntriesJson(json)
    assertEquals(7, decoded.size)
    assertEquals(QueueEntryOrigin.SOURCE_TRACK, decoded[0].origin) // absent origin in legacy record
    assertEquals(QueueEntryOrigin.SOURCE_TRACK, decoded[1].origin)
    assertEquals(QueueEntryOrigin.PLAY_NEXT_INJECTED, decoded[2].origin)
    assertEquals(QueueEntryOrigin.UNKNOWN, decoded[3].origin)
    assertEquals(QueueEntryOrigin.UNKNOWN, decoded[4].origin)
    assertEquals(QueueEntryOrigin.UNKNOWN, decoded[5].origin)
    assertEquals(QueueEntryOrigin.UNKNOWN, decoded[6].origin)
    assertNotEquals(QueueEntryOrigin.SOURCE_TRACK, decoded[3].origin)
    assertNotEquals(QueueEntryOrigin.SOURCE_TRACK, decoded[4].origin)
    assertNotEquals(QueueEntryOrigin.SOURCE_TRACK, decoded[5].origin)
    assertNotEquals(QueueEntryOrigin.SOURCE_TRACK, decoded[6].origin)
  }

  @Test
  fun `resolves all QueueSource values and safely falls back to UNKNOWN`() {
    QueueSource.entries.forEach { source ->
      assertEquals(source, QueueSource.fromRaw(source.name))
      assertEquals(source, QueueSource.fromRaw(source.name.lowercase()))
    }
    assertEquals(QueueSource.UNKNOWN, QueueSource.fromRaw(null))
    assertEquals(QueueSource.UNKNOWN, QueueSource.fromRaw(""))
    assertEquals(QueueSource.UNKNOWN, QueueSource.fromRaw("NON_EXISTENT_SOURCE"))
  }

  @Test
  fun `reading legacy session twice and after simulated restart yields identical entryIds and preserves track order and fields`() {
    val legacyJson = """
      [
        {
          "id": "301",
          "uri": "content://media/external/audio/media/301",
          "title": "First Legacy",
          "artist": "Artist One",
          "album": "Album One",
          "albumId": "11",
          "albumArtUri": "content://art/11",
          "duration": 215000,
          "displayName": "first.mp3",
          "path": "/music/first.mp3",
          "dateAdded": 1690000111,
          "size": 5120000
        },
        {
          "id": "102",
          "uri": "content://media/external/audio/media/102",
          "title": "Second Legacy",
          "artist": "Artist Two",
          "album": "Album Two",
          "duration": 140000,
          "path": null
        }
      ]
    """.trimIndent()

    val prefs = InMemorySharedPreferences(mapOf(MediaPreferences.KEY_QUEUE to legacyJson))

    val firstOutcome = MediaPreferences.loadQueueEntriesFromPrefs(prefs, forceCommit = true)
    assertTrue(firstOutcome is MediaPreferences.QueueLoadOutcome.Ready)
    val firstReady = firstOutcome as MediaPreferences.QueueLoadOutcome.Ready
    assertTrue(firstReady.wasUpgraded)

    val secondOutcome = MediaPreferences.loadQueueEntriesFromPrefs(prefs, forceCommit = true)
    assertTrue(secondOutcome is MediaPreferences.QueueLoadOutcome.Ready)
    val secondReady = secondOutcome as MediaPreferences.QueueLoadOutcome.Ready
    assertFalse(secondReady.wasUpgraded)
    assertEquals(firstReady.entries.map { it.entryId }, secondReady.entries.map { it.entryId })

    // Simulate app restart reading persisted store snapshot into a fresh SharedPreferences instance
    val restartedPrefs = InMemorySharedPreferences(prefs.store.toMap())
    val restartedOutcome = MediaPreferences.loadQueueEntriesFromPrefs(restartedPrefs, forceCommit = true)
    val restartedReady = restartedOutcome as MediaPreferences.QueueLoadOutcome.Ready
    assertFalse(restartedReady.wasUpgraded)
    assertEquals(firstReady.entries.map { it.entryId }, restartedReady.entries.map { it.entryId })

    assertEquals(listOf("301", "102"), restartedReady.entries.map { it.track.id })
    assertEquals(QueueEntryOrigin.SOURCE_TRACK, restartedReady.entries[0].origin)
    assertEquals("First Legacy", restartedReady.entries[0].track.title)
    assertEquals(215_000L, restartedReady.entries[0].track.durationMs)
    assertEquals("/music/first.mp3", restartedReady.entries[0].track.path)
    assertNull(restartedReady.entries[1].track.path)
  }

  @Test
  fun `corrupt json or commit failure preserves original last_queue without data loss`() {
    val corruptRaw = "{corrupt-not-json-array"
    val corruptPrefs = InMemorySharedPreferences(mapOf(MediaPreferences.KEY_QUEUE to corruptRaw))

    val corruptOutcome = MediaPreferences.loadQueueEntriesFromPrefs(corruptPrefs, forceCommit = true)
    assertTrue(corruptOutcome is MediaPreferences.QueueLoadOutcome.CorruptPreserved)
    assertEquals(corruptRaw, corruptPrefs.getString(MediaPreferences.KEY_QUEUE, null))

    val legacyRaw = """[{"id":"9","uri":"u9","title":"Valid"}]"""
    val failingPrefs = InMemorySharedPreferences(
      initial = mapOf(MediaPreferences.KEY_QUEUE to legacyRaw),
      commitShouldSucceed = false,
    )
    val failOutcome = MediaPreferences.loadQueueEntriesFromPrefs(failingPrefs, forceCommit = true)
    assertTrue(failOutcome is MediaPreferences.QueueLoadOutcome.PersistenceFailed)
    assertEquals(legacyRaw, failingPrefs.getString(MediaPreferences.KEY_QUEUE, null))
  }

  @Test
  fun `saveQueueSessionCommitted saves all four session keys and reports commit failure`() {
    val entries = listOf(QueueEntry(entryId = "e1", track = sampleTrack("1")))
    val okPrefs = InMemorySharedPreferences(commitShouldSucceed = true)

    val saved = MediaPreferences.saveQueueSessionCommittedInternal(
      sharedPreferences = okPrefs,
      entries = entries,
      source = QueueSource.ALL_SONGS,
      index = 0,
      positionMs = 12_345L,
    )
    assertTrue(saved)
    assertEquals("ALL_SONGS", okPrefs.getString(MediaPreferences.KEY_QUEUE_SOURCE, null))
    assertEquals(0, okPrefs.getInt(MediaPreferences.KEY_INDEX, -1))
    assertEquals(12_345L, okPrefs.getLong(MediaPreferences.KEY_POSITION, -1L))
    assertEquals(listOf("e1"), MediaPreferences.decodeQueueEntriesJson(okPrefs.getString(MediaPreferences.KEY_QUEUE, null)).map { it.entryId })

    val failingPrefs = InMemorySharedPreferences(commitShouldSucceed = false)
    val failed = MediaPreferences.saveQueueSessionCommittedInternal(
      sharedPreferences = failingPrefs,
      entries = entries,
      source = QueueSource.ALL_SONGS,
      index = 0,
      positionMs = 12_345L,
    )
    assertFalse(failed)
  }
}
