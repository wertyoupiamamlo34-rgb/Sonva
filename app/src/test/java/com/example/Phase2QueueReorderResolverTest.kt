package com.example

import androidx.media3.exoplayer.source.ShuffleOrder
import com.example.data.model.AudioTrack
import com.example.data.model.QueueEntry
import com.example.data.model.QueueEntryOrigin
import com.example.data.model.QueueSource
import com.example.data.model.TrackSortOrder
import com.example.playback.QueueReorderResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase2QueueReorderResolverTest {

  private fun track(id: String) = AudioTrack(
    id = id,
    uri = "content://media/external/audio/media/$id",
    title = "Track $id",
    artist = "Artist $id",
    album = "Album $id",
    durationMs = 180_000L,
  )

  private fun sourceEntry(id: String, entryId: String = "e-$id") = QueueEntry(
    entryId = entryId,
    track = track(id),
    origin = QueueEntryOrigin.SOURCE_TRACK,
  )

  private fun playNextEntry(id: String, entryId: String = "pn-$id") = QueueEntry(
    entryId = entryId,
    track = track(id),
    origin = QueueEntryOrigin.PLAY_NEXT_INJECTED,
  )

  private fun unknownEntry(id: String, entryId: String = "unk-$id") = QueueEntry(
    entryId = entryId,
    track = track(id),
    origin = QueueEntryOrigin.UNKNOWN,
  )

  @Test
  fun `starting from beginning or middle of library preserves playing track identity`() {
    val queue = listOf(sourceEntry("1"), sourceEntry("2"), sourceEntry("3"), sourceEntry("4"))

    // Start at index 0 ("1"), move "4" right after "1" -> [1, 4, 2, 3]
    val fromStart = QueueReorderResolver.resolveLibraryTrackMove(
      queueEntries = queue,
      queueSource = QueueSource.ALL_SONGS,
      currentQueueIndex = 0,
      movedTrackId = "4",
      newLibraryOrderIds = listOf("1", "4", "2", "3"),
    ) as QueueReorderResolver.MoveDecision.Move

    assertEquals(3, fromStart.fromIndex)
    assertEquals(1, fromStart.toIndex)
    assertEquals(0, fromStart.expectedCurrentIndex)
    assertEquals("e-1", fromStart.updatedEntries[fromStart.expectedCurrentIndex].entryId)
    assertEquals(listOf("1", "4", "2", "3"), fromStart.updatedEntries.map { it.track.id })

    // Start at middle index 2 ("3"), move "4" to index 0 -> [4, 1, 2, 3]
    val fromMiddle = QueueReorderResolver.resolveLibraryTrackMove(
      queueEntries = queue,
      queueSource = QueueSource.ALL_SONGS,
      currentQueueIndex = 2,
      movedTrackId = "4",
      newLibraryOrderIds = listOf("4", "1", "2", "3"),
    ) as QueueReorderResolver.MoveDecision.Move

    assertEquals(3, fromMiddle.fromIndex)
    assertEquals(0, fromMiddle.toIndex)
    assertEquals(3, fromMiddle.expectedCurrentIndex)
    assertEquals("e-3", fromMiddle.updatedEntries[fromMiddle.expectedCurrentIndex].entryId)
    assertEquals(listOf("4", "1", "2", "3"), fromMiddle.updatedEntries.map { it.track.id })
  }

  @Test
  fun `moving previously played track before current to upcoming section qualifies it under Option A`() {
    // Queue: [1, 2, 3(current), 4]; "1" and "2" were already played in this cycle.
    // Move "1" after "3" -> [2, 3(current at 1), 1(upcoming at 2), 4]
    val queue = listOf(sourceEntry("1"), sourceEntry("2"), sourceEntry("3"), sourceEntry("4"))

    val decision = QueueReorderResolver.resolveLibraryTrackMove(
      queueEntries = queue,
      queueSource = QueueSource.ALL_SONGS,
      currentQueueIndex = 2,
      movedTrackId = "1",
      newLibraryOrderIds = listOf("2", "3", "1", "4"),
    ) as QueueReorderResolver.MoveDecision.Move

    assertEquals(0, decision.fromIndex)
    assertEquals(2, decision.toIndex)
    assertEquals(1, decision.expectedCurrentIndex)
    assertEquals("e-3", decision.updatedEntries[decision.expectedCurrentIndex].entryId)
    // "1" is now immediately after current track "3" in upcoming playback order
    assertEquals("e-1", decision.updatedEntries[decision.expectedCurrentIndex + 1].entryId)
    assertEquals(listOf("2", "3", "1", "4"), decision.updatedEntries.map { it.track.id })
  }

  @Test
  fun `moving track into passed prefix never jumps playback index backward`() {
    // Queue: [1, 2, 3(current), 4]. Move "4" (upcoming) to index 1 -> [1, 4, 2, 3(current)]
    val queue = listOf(sourceEntry("1"), sourceEntry("2"), sourceEntry("3"), sourceEntry("4"))

    val moveUpcomingToPast = QueueReorderResolver.resolveLibraryTrackMove(
      queueEntries = queue,
      queueSource = QueueSource.ALL_SONGS,
      currentQueueIndex = 2,
      movedTrackId = "4",
      newLibraryOrderIds = listOf("1", "4", "2", "3"),
    ) as QueueReorderResolver.MoveDecision.Move

    assertEquals(3, moveUpcomingToPast.fromIndex)
    assertEquals(1, moveUpcomingToPast.toIndex)
    // Current shifts from 2 -> 3 ("3" remains active, index never moves backward to "4")
    assertEquals(3, moveUpcomingToPast.expectedCurrentIndex)
    assertEquals("e-3", moveUpcomingToPast.updatedEntries[moveUpcomingToPast.expectedCurrentIndex].entryId)

    // Reordering within already-passed prefix: move "1" to index 1 -> [2, 1, 3(current), 4]
    val moveWithinPast = QueueReorderResolver.resolveLibraryTrackMove(
      queueEntries = queue,
      queueSource = QueueSource.ALL_SONGS,
      currentQueueIndex = 2,
      movedTrackId = "1",
      newLibraryOrderIds = listOf("2", "1", "3", "4"),
    ) as QueueReorderResolver.MoveDecision.Move

    assertEquals(2, moveWithinPast.expectedCurrentIndex)
    assertEquals("e-3", moveWithinPast.updatedEntries[moveWithinPast.expectedCurrentIndex].entryId)
  }

  @Test
  fun `track finishes mid-drag uses live currentMediaItemIndex at drop time`() {
    val queue = listOf(sourceEntry("1"), sourceEntry("2"), sourceEntry("3"), sourceEntry("4"))
    // Drag started while "3" (index 2) was playing, but "3" finished and live current became "4" (index 3)
    val decision = QueueReorderResolver.resolveLibraryTrackMove(
      queueEntries = queue,
      queueSource = QueueSource.ALL_SONGS,
      currentQueueIndex = 3, // live index at drop time
      movedTrackId = "4",
      newLibraryOrderIds = listOf("1", "4", "2", "3"),
    ) as QueueReorderResolver.MoveDecision.Move

    // Because live index was 3 ("4"), moving "4" to index 1 keeps "4" playing at index 1
    assertEquals(3, decision.fromIndex)
    assertEquals(1, decision.toIndex)
    assertEquals(1, decision.expectedCurrentIndex)
    assertEquals("e-4", decision.updatedEntries[decision.expectedCurrentIndex].entryId)
  }

  @Test
  fun `moving currently playing track forward or backward keeps same entryId playing`() {
    val queue = listOf(sourceEntry("1"), sourceEntry("2"), sourceEntry("3"), sourceEntry("4"))

    // Forward: current "2" (index 1) -> end (index 3)
    val forward = QueueReorderResolver.resolveLibraryTrackMove(
      queueEntries = queue,
      queueSource = QueueSource.ALL_SONGS,
      currentQueueIndex = 1,
      movedTrackId = "2",
      newLibraryOrderIds = listOf("1", "3", "4", "2"),
    ) as QueueReorderResolver.MoveDecision.Move

    assertEquals(1, forward.fromIndex)
    assertEquals(3, forward.toIndex)
    assertEquals(3, forward.expectedCurrentIndex)
    assertEquals("e-2", forward.updatedEntries[forward.expectedCurrentIndex].entryId)
    assertEquals(listOf("1", "3", "4", "2"), forward.updatedEntries.map { it.track.id })

    // Backward: current "3" (index 2) -> start (index 0)
    val backward = QueueReorderResolver.resolveLibraryTrackMove(
      queueEntries = queue,
      queueSource = QueueSource.ALL_SONGS,
      currentQueueIndex = 2,
      movedTrackId = "3",
      newLibraryOrderIds = listOf("3", "1", "2", "4"),
    ) as QueueReorderResolver.MoveDecision.Move

    assertEquals(2, backward.fromIndex)
    assertEquals(0, backward.toIndex)
    assertEquals(0, backward.expectedCurrentIndex)
    assertEquals("e-3", backward.updatedEntries[backward.expectedCurrentIndex].entryId)
    assertEquals(listOf("3", "1", "2", "4"), backward.updatedEntries.map { it.track.id })
  }

  @Test
  fun `protects PLAY_NEXT_INJECTED duplicate trackIds and UNKNOWN origin entries during library reorder`() {
    // Queue has track "1" twice: e-1 (SOURCE_TRACK at 0) and pn-1 (PLAY_NEXT_INJECTED at 2),
    // plus unk-2 (UNKNOWN origin at 3 with track.id="2").
    val queue = listOf(
      sourceEntry("1", "e-1"),
      sourceEntry("2", "e-2"),
      playNextEntry("1", "pn-1"),
      unknownEntry("2", "unk-2"),
      sourceEntry("3", "e-3"),
    )

    // Move library track "1" to end -> [2, 3, 1]
    val decision = QueueReorderResolver.resolveLibraryTrackMove(
      queueEntries = queue,
      queueSource = QueueSource.ALL_SONGS,
      currentQueueIndex = 1,
      movedTrackId = "1",
      newLibraryOrderIds = listOf("2", "3", "1"),
    ) as QueueReorderResolver.MoveDecision.Move

    // Only SOURCE_TRACK e-1 moves from 0 -> 4; pn-1 and unk-2 stay untouched in place!
    assertEquals(0, decision.fromIndex)
    assertEquals(4, decision.toIndex)
    assertEquals(0, decision.expectedCurrentIndex) // e-2 shifted 1 -> 0
    assertEquals(
      listOf("e-2", "pn-1", "unk-2", "e-3", "e-1"),
      decision.updatedEntries.map { it.entryId }
    )

    // If a track exists ONLY as UNKNOWN or PLAY_NEXT_INJECTED, library sync ignores it safely
    val onlyUnknownQueue = listOf(unknownEntry("99", "unk-99"), sourceEntry("2", "e-2"))
    val ignored = QueueReorderResolver.resolveLibraryTrackMove(
      queueEntries = onlyUnknownQueue,
      queueSource = QueueSource.ALL_SONGS,
      currentQueueIndex = 0,
      movedTrackId = "99",
      newLibraryOrderIds = listOf("2", "99"),
    )
    assertTrue(ignored is QueueReorderResolver.MoveDecision.Ignored)
    assertEquals(
      QueueReorderResolver.SyncIgnoreReason.SOURCE_TRACK_NOT_IN_QUEUE,
      (ignored as QueueReorderResolver.MoveDecision.Ignored).reason,
    )
  }

  @Test
  fun `ignores all QueueSource values other than ALL_SONGS`() {
    val queue = listOf(sourceEntry("1"), sourceEntry("2"), sourceEntry("3"))
    val nonLibrarySources = QueueSource.entries.filter { it != QueueSource.ALL_SONGS }

    nonLibrarySources.forEach { source ->
      val decision = QueueReorderResolver.resolveLibraryTrackMove(
        queueEntries = queue,
        queueSource = source,
        currentQueueIndex = 0,
        movedTrackId = "1",
        newLibraryOrderIds = listOf("2", "3", "1"),
      )
      assertTrue("Expected Ignored for source=$source", decision is QueueReorderResolver.MoveDecision.Ignored)
      assertEquals(
        QueueReorderResolver.SyncIgnoreReason.UNSUPPORTED_SOURCE,
        (decision as QueueReorderResolver.MoveDecision.Ignored).reason,
      )
    }
  }

  @Test
  fun `reconciles restored ALL_SONGS queue against newer DataStore order preserving PLAY_NEXT_INJECTED and currentEntryId`() {
    val restored = listOf(
      sourceEntry("1", "e-1"),
      sourceEntry("2", "e-2"),
      playNextEntry("99", "pn-99"),
      unknownEntry("88", "unk-88"),
      sourceEntry("3", "e-3"),
    )
    // Simulate Force Stop after user reordered ALL_SONGS to [2, 3, 1] while playing e-2
    val result = QueueReorderResolver.reconcileRestoredQueueWithLibraryOrder(
      entries = restored,
      source = QueueSource.ALL_SONGS,
      currentEntryId = "e-2",
      libraryOrderIds = listOf("2", "3", "1"),
    ) as QueueReorderResolver.ReconcileResult.Reconciled

    assertEquals(
      listOf("e-2", "pn-99", "unk-88", "e-3", "e-1"),
      result.entries.map { it.entryId }
    )
    assertEquals(0, result.newCurrentIndex)

    // Non-ALL_SONGS queues are never altered on restore
    val nonAllSongs = QueueReorderResolver.reconcileRestoredQueueWithLibraryOrder(
      entries = restored,
      source = QueueSource.SORTED_LIBRARY,
      currentEntryId = "e-2",
      libraryOrderIds = listOf("2", "3", "1"),
    )
    assertTrue(nonAllSongs is QueueReorderResolver.ReconcileResult.Unchanged)
  }

  @Test
  fun `resolvePlayAllModes covers all shuffle and repeat combinations`() {
    // Repeat OFF (0) stays OFF (0), shuffle OFF, startIndex 0
    val r0 = QueueReorderResolver.resolvePlayAllModes(currentRepeatMode = 0)
    assertEquals(0, r0.repeatMode)
    assertFalse(r0.shuffleMode)
    assertEquals(0, r0.startIndex)

    // Repeat ONE (1) transitions to Repeat OFF (0), shuffle OFF, startIndex 0
    val r1 = QueueReorderResolver.resolvePlayAllModes(currentRepeatMode = 1)
    assertEquals(0, r1.repeatMode)
    assertFalse(r1.shuffleMode)
    assertEquals(0, r1.startIndex)

    // Repeat ALL (2) stays Repeat ALL (2), shuffle OFF, startIndex 0
    val r2 = QueueReorderResolver.resolvePlayAllModes(currentRepeatMode = 2)
    assertEquals(2, r2.repeatMode)
    assertFalse(r2.shuffleMode)
    assertEquals(0, r2.startIndex)
  }

  @Test
  fun `resolveLibraryQueueSource distinguishes ALL_SONGS, SORTED_LIBRARY, and SEARCH_FILTERED`() {
    assertEquals(
      QueueSource.ALL_SONGS,
      QueueReorderResolver.resolveLibraryQueueSource(TrackSortOrder.DEFAULT, ""),
    )
    assertEquals(
      QueueSource.ALL_SONGS,
      QueueReorderResolver.resolveLibraryQueueSource(TrackSortOrder.DEFAULT, "   "),
    )
    assertEquals(
      QueueSource.SORTED_LIBRARY,
      QueueReorderResolver.resolveLibraryQueueSource(TrackSortOrder.TITLE, ""),
    )
    assertEquals(
      QueueSource.SORTED_LIBRARY,
      QueueReorderResolver.resolveLibraryQueueSource(TrackSortOrder.ARTIST, " "),
    )
    assertEquals(
      QueueSource.SEARCH_FILTERED,
      QueueReorderResolver.resolveLibraryQueueSource(TrackSortOrder.DEFAULT, "midnight"),
    )
    assertEquals(
      QueueSource.SEARCH_FILTERED,
      QueueReorderResolver.resolveLibraryQueueSource(TrackSortOrder.TITLE, "a"),
    )
    assertEquals(
      QueueSource.SEARCH_FILTERED,
      QueueReorderResolver.resolveLibraryQueueSource(TrackSortOrder.ARTIST, "b"),
    )
  }

  @Test
  fun `resolvePlayAllPlan preserves exact source for ALL_SONGS, SORTED_LIBRARY, and SEARCH_FILTERED while only ALL_SONGS allows reorder sync`() {
    val queue = listOf(sourceEntry("1"), sourceEntry("2"), sourceEntry("3"))
    val librarySources = listOf(
      QueueSource.ALL_SONGS,
      QueueSource.SORTED_LIBRARY,
      QueueSource.SEARCH_FILTERED,
    )

    librarySources.forEach { source ->
      val planRepeatOne = QueueReorderResolver.resolvePlayAllPlan(source = source, currentRepeatMode = 1)
      assertEquals(source, planRepeatOne.source)
      assertFalse(planRepeatOne.modes.shuffleMode)
      assertEquals(0, planRepeatOne.modes.repeatMode)
      assertEquals(0, planRepeatOne.modes.startIndex)

      val planRepeatAll = QueueReorderResolver.resolvePlayAllPlan(source = source, currentRepeatMode = 2)
      assertEquals(source, planRepeatAll.source)
      assertFalse(planRepeatAll.modes.shuffleMode)
      assertEquals(2, planRepeatAll.modes.repeatMode)
      assertEquals(0, planRepeatAll.modes.startIndex)

      val syncDecision = QueueReorderResolver.resolveLibraryTrackMove(
        queueEntries = queue,
        queueSource = planRepeatOne.source,
        currentQueueIndex = 0,
        movedTrackId = "1",
        newLibraryOrderIds = listOf("2", "3", "1"),
      )
      if (source == QueueSource.ALL_SONGS) {
        assertTrue(QueueReorderResolver.canSyncWithLibrary(source))
        assertTrue(syncDecision is QueueReorderResolver.MoveDecision.Move)
      } else {
        assertFalse(QueueReorderResolver.canSyncWithLibrary(source))
        assertTrue(syncDecision is QueueReorderResolver.MoveDecision.Ignored)
      }
    }
  }

  @Test
  fun `Media3 DefaultShuffleOrder preserves valid permutation when items are removed and reinserted for moveMediaItem`() {
    val initial: ShuffleOrder = ShuffleOrder.DefaultShuffleOrder(5, 1234L)
    // Simulate ExoPlayer moveMediaItem(from=1, to=3): remove [1, 2) then insert 1 at index 3
    val afterRemove = initial.cloneAndRemove(1, 2)
    assertEquals(4, afterRemove.length)
    val afterInsert = afterRemove.cloneAndInsert(3, 1)
    assertEquals(5, afterInsert.length)

    // Collect full traversal order from firstIndex -> C.INDEX_UNSET (-1)
    val visited = mutableListOf<Int>()
    var idx = afterInsert.firstIndex
    while (idx != -1) {
      visited.add(idx)
      idx = afterInsert.getNextIndex(idx)
    }
    assertEquals(5, visited.size)
    assertEquals(setOf(0, 1, 2, 3, 4), visited.toSet())
  }

  @Test
  fun `legacy queue upgrade via loadQueueEntriesFromPrefs integrates with QueueReorderResolver reconciliation and saveQueueSessionCommitted`() {
    val legacyJson = """
      [
        {"id": "1", "uri": "u1", "title": "Song 1"},
        {"id": "2", "uri": "u2", "title": "Song 2"},
        {"id": "3", "uri": "u3", "title": "Song 3"}
      ]
    """.trimIndent()
    val map = mutableMapOf<String, Any?>(
      com.example.data.preferences.MediaPreferences.KEY_QUEUE to legacyJson,
      com.example.data.preferences.MediaPreferences.KEY_QUEUE_SOURCE to "ALL_SONGS",
      com.example.data.preferences.MediaPreferences.KEY_INDEX to 1,
      com.example.data.preferences.MediaPreferences.KEY_POSITION to 33_000L,
    )
    val fakePrefs = object : android.content.SharedPreferences {
      override fun getAll(): MutableMap<String, *> = map.toMutableMap()
      override fun getString(key: String?, defValue: String?): String? = (map[key] as? String) ?: defValue
      override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? = defValues
      override fun getInt(key: String?, defValue: Int): Int = (map[key] as? Int) ?: defValue
      override fun getLong(key: String?, defValue: Long): Long = (map[key] as? Long) ?: defValue
      override fun getFloat(key: String?, defValue: Float): Float = defValue
      override fun getBoolean(key: String?, defValue: Boolean): Boolean = defValue
      override fun contains(key: String?): Boolean = map.containsKey(key)
      override fun edit(): android.content.SharedPreferences.Editor = object : android.content.SharedPreferences.Editor {
        private val pending = mutableMapOf<String, Any?>()
        override fun putString(k: String?, v: String?) = apply { if (k != null) pending[k] = v }
        override fun putStringSet(k: String?, v: MutableSet<String>?) = apply { }
        override fun putInt(k: String?, v: Int) = apply { if (k != null) pending[k] = v }
        override fun putLong(k: String?, v: Long) = apply { if (k != null) pending[k] = v }
        override fun putFloat(k: String?, v: Float) = apply { }
        override fun putBoolean(k: String?, v: Boolean) = apply { }
        override fun remove(k: String?) = apply { if (k != null) map.remove(k) }
        override fun clear() = apply { map.clear() }
        override fun commit(): Boolean { map.putAll(pending); return true }
        override fun apply() { commit() }
      }
      override fun registerOnSharedPreferenceChangeListener(l: android.content.SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
      override fun unregisterOnSharedPreferenceChangeListener(l: android.content.SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    }

    val outcome = com.example.data.preferences.MediaPreferences.loadQueueEntriesFromPrefs(fakePrefs, forceCommit = true)
    assertTrue(outcome is com.example.data.preferences.MediaPreferences.QueueLoadOutcome.Ready)
    val ready = outcome as com.example.data.preferences.MediaPreferences.QueueLoadOutcome.Ready
    assertTrue(ready.wasUpgraded)
    val currentEntryId = ready.entries[1].entryId // Song 2

    val reconciled = QueueReorderResolver.reconcileRestoredQueueWithLibraryOrder(
      entries = ready.entries,
      source = QueueSource.ALL_SONGS,
      currentEntryId = currentEntryId,
      libraryOrderIds = listOf("3", "1", "2"),
    ) as QueueReorderResolver.ReconcileResult.Reconciled

    assertEquals(listOf("3", "1", "2"), reconciled.entries.map { it.track.id })
    assertEquals(2, reconciled.newCurrentIndex)
    assertEquals(currentEntryId, reconciled.entries[reconciled.newCurrentIndex].entryId)

    val saved = com.example.data.preferences.MediaPreferences.saveQueueSessionCommittedInternal(
      sharedPreferences = fakePrefs,
      entries = reconciled.entries,
      source = QueueSource.ALL_SONGS,
      index = reconciled.newCurrentIndex,
      positionMs = 33_000L,
    )
    assertTrue(saved)

    val reload = com.example.data.preferences.MediaPreferences.loadQueueEntriesFromPrefs(fakePrefs, forceCommit = true)
      as com.example.data.preferences.MediaPreferences.QueueLoadOutcome.Ready
    assertFalse(reload.wasUpgraded)
    assertEquals(reconciled.entries.map { it.entryId }, reload.entries.map { it.entryId })
    assertEquals(2, fakePrefs.getInt(com.example.data.preferences.MediaPreferences.KEY_INDEX, -1))
    assertEquals(33_000L, fakePrefs.getLong(com.example.data.preferences.MediaPreferences.KEY_POSITION, -1L))
  }
}
