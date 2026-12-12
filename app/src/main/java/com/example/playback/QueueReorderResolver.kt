package com.example.playback

import com.example.data.model.QueueEntry
import com.example.data.model.QueueEntryOrigin
import com.example.data.model.QueueSource
import com.example.data.model.TrackSortOrder

/**
 * Pure JVM-testable logic for resolving library-to-queue reorder synchronization,
 * startup crash-recovery reconciliation, and Play All mode transitions.
 */
object QueueReorderResolver {

  enum class SyncIgnoreReason {
    UNSUPPORTED_SOURCE,
    QUEUE_TOO_SMALL,
    TRACK_NOT_IN_LIBRARY_ORDER,
    SOURCE_TRACK_NOT_IN_QUEUE,
    NO_OP,
  }

  sealed interface MoveDecision {
    data class Move(
      val fromIndex: Int,
      val toIndex: Int,
      val updatedEntries: List<QueueEntry>,
      val expectedCurrentIndex: Int,
    ) : MoveDecision

    data class Ignored(val reason: SyncIgnoreReason) : MoveDecision
  }

  sealed interface ReconcileResult {
    data object Unchanged : ReconcileResult
    data class Reconciled(
      val entries: List<QueueEntry>,
      val newCurrentIndex: Int,
    ) : ReconcileResult
  }

  data class PlayAllModeResult(
    val repeatMode: Int,
    val shuffleMode: Boolean,
    val startIndex: Int = 0,
  )

  data class PlayAllPlan(
    val source: QueueSource,
    val modes: PlayAllModeResult,
  )

  fun canSyncWithLibrary(source: QueueSource): Boolean = source == QueueSource.ALL_SONGS

  fun resolveLibraryQueueSource(
    sortOrder: TrackSortOrder,
    query: String,
  ): QueueSource = when {
    query.isNotBlank() -> QueueSource.SEARCH_FILTERED
    sortOrder == TrackSortOrder.DEFAULT -> QueueSource.ALL_SONGS
    else -> QueueSource.SORTED_LIBRARY
  }

  fun resolvePlayAllModes(currentRepeatMode: Int): PlayAllModeResult {
    val nextRepeat = when (currentRepeatMode.coerceIn(0, 2)) {
      1 -> 0 // REPEAT_MODE_ONE -> REPEAT_MODE_OFF
      2 -> 2 // REPEAT_MODE_ALL -> REPEAT_MODE_ALL
      else -> 0 // REPEAT_MODE_OFF -> REPEAT_MODE_OFF
    }
    return PlayAllModeResult(
      repeatMode = nextRepeat,
      shuffleMode = false,
      startIndex = 0,
    )
  }

  fun resolvePlayAllPlan(
    source: QueueSource,
    currentRepeatMode: Int,
  ): PlayAllPlan = PlayAllPlan(
    source = source,
    modes = resolvePlayAllModes(currentRepeatMode),
  )

  /**
   * Resolves a single moved track in `ALL_SONGS` into an exact `(fromIndex, toIndex)` move
   * against the live [queueEntries] and live [currentQueueIndex] captured at drop time.
   *
   * Guarantees:
   * - Non-`ALL_SONGS` queues (including `SORTED_LIBRARY`, `SEARCH_FILTERED`, `ARTIST`,
   *   `CUSTOM_PLAYLIST`, `SMART_PLAYLIST`, `UNKNOWN`) are ignored.
   * - Only `QueueEntryOrigin.SOURCE_TRACK` entries participate in sync; `PLAY_NEXT_INJECTED`
   *   and `UNKNOWN` entries remain untouched even if they share the same `track.id`.
   * - Option A: moving a previously played track from `< currentQueueIndex` to after the current
   *   track makes it eligible to play in its new upcoming slot; moving any track into
   *   `< currentQueueIndex` never triggers backward playback.
   */
  fun resolveLibraryTrackMove(
    queueEntries: List<QueueEntry>,
    queueSource: QueueSource,
    currentQueueIndex: Int,
    movedTrackId: String,
    newLibraryOrderIds: List<String>,
  ): MoveDecision {
    if (!canSyncWithLibrary(queueSource)) {
      return MoveDecision.Ignored(SyncIgnoreReason.UNSUPPORTED_SOURCE)
    }
    if (queueEntries.size < 2) {
      return MoveDecision.Ignored(SyncIgnoreReason.QUEUE_TOO_SMALL)
    }
    val targetLibPos = newLibraryOrderIds.indexOf(movedTrackId)
    if (targetLibPos < 0) {
      return MoveDecision.Ignored(SyncIgnoreReason.TRACK_NOT_IN_LIBRARY_ORDER)
    }

    val fromQIdx = queueEntries.indexOfFirst {
      it.origin == QueueEntryOrigin.SOURCE_TRACK && it.track.id == movedTrackId
    }
    if (fromQIdx < 0) {
      return MoveDecision.Ignored(SyncIgnoreReason.SOURCE_TRACK_NOT_IN_QUEUE)
    }

    val libPosById = HashMap<String, Int>(newLibraryOrderIds.size).apply {
      newLibraryOrderIds.forEachIndexed { idx, id -> putIfAbsent(id, idx) }
    }

    val movedEntry = queueEntries[fromQIdx]
    val remaining = queueEntries.toMutableList().also { it.removeAt(fromQIdx) }

    var nextSourceIdxInRemaining = -1
    var prevSourceIdxInRemaining = -1

    for (i in remaining.indices) {
      val entry = remaining[i]
      if (entry.origin != QueueEntryOrigin.SOURCE_TRACK) continue
      val pos = libPosById[entry.track.id] ?: continue
      if (pos < targetLibPos) {
        prevSourceIdxInRemaining = i
      } else if (pos > targetLibPos && nextSourceIdxInRemaining < 0) {
        nextSourceIdxInRemaining = i
        break
      }
    }

    val toQIdx = when {
      nextSourceIdxInRemaining >= 0 -> nextSourceIdxInRemaining
      prevSourceIdxInRemaining >= 0 -> remaining.size
      else -> fromQIdx
    }

    if (toQIdx == fromQIdx) {
      return MoveDecision.Ignored(SyncIgnoreReason.NO_OP)
    }

    val updated = remaining.also { it.add(toQIdx, movedEntry) }
    val expectedCurrentIndex = computeNewIndexAfterMove(
      currentIndex = currentQueueIndex,
      fromIndex = fromQIdx,
      toIndex = toQIdx,
      size = updated.size,
    )

    return MoveDecision.Move(
      fromIndex = fromQIdx,
      toIndex = toQIdx,
      updatedEntries = updated,
      expectedCurrentIndex = expectedCurrentIndex,
    )
  }

  fun computeNewIndexAfterMove(
    currentIndex: Int,
    fromIndex: Int,
    toIndex: Int,
    size: Int,
  ): Int {
    if (currentIndex !in 0 until size) return currentIndex
    return when {
      currentIndex == fromIndex -> toIndex
      fromIndex < currentIndex && toIndex >= currentIndex -> currentIndex - 1
      fromIndex > currentIndex && toIndex <= currentIndex -> currentIndex + 1
      else -> currentIndex
    }
  }

  /**
   * Startup reconciliation used when the app restarts after a Force Stop between saving
   * `ALL_TRACKS_ORDER` (DataStore) and `last_queue` (MediaPreferences).
   * Aligns `SOURCE_TRACK` entries matching [libraryOrderIds] while preserving `PLAY_NEXT_INJECTED`
   * and `UNKNOWN` entries anchored right after their preceding `SOURCE_TRACK`, and keeps
   * [currentEntryId] as the active track.
   */
  fun reconcileRestoredQueueWithLibraryOrder(
    entries: List<QueueEntry>,
    source: QueueSource,
    currentEntryId: String?,
    libraryOrderIds: List<String>,
  ): ReconcileResult {
    if (!canSyncWithLibrary(source) || entries.size < 2 || libraryOrderIds.isEmpty()) {
      return ReconcileResult.Unchanged
    }

    val libRank = HashMap<String, Int>(libraryOrderIds.size).apply {
      libraryOrderIds.forEachIndexed { idx, id -> putIfAbsent(id, idx) }
    }

    val leadingPinned = mutableListOf<QueueEntry>()
    val anchoredAfterSourceEntry = LinkedHashMap<String, MutableList<QueueEntry>>()
    val reorderableSources = mutableListOf<Pair<Int, QueueEntry>>()
    var lastSourceEntryId: String? = null

    entries.forEachIndexed { originalIdx, entry ->
      val rank = if (entry.origin == QueueEntryOrigin.SOURCE_TRACK) libRank[entry.track.id] else null
      if (rank != null) {
        reorderableSources.add(originalIdx to entry)
        lastSourceEntryId = entry.entryId
      } else {
        val anchor = lastSourceEntryId
        if (anchor == null) {
          leadingPinned.add(entry)
        } else {
          anchoredAfterSourceEntry.getOrPut(anchor) { mutableListOf() }.add(entry)
        }
      }
    }

    if (reorderableSources.size < 2) {
      return ReconcileResult.Unchanged
    }

    val sortedSources = reorderableSources
      .sortedWith(compareBy<Pair<Int, QueueEntry>> { (_, e) -> libRank[e.track.id] ?: Int.MAX_VALUE }.thenBy { it.first })
      .map { it.second }

    val rebuilt = ArrayList<QueueEntry>(entries.size).apply {
      addAll(leadingPinned)
      sortedSources.forEach { src ->
        add(src)
        anchoredAfterSourceEntry[src.entryId]?.let { addAll(it) }
      }
    }

    if (rebuilt.map { it.entryId } == entries.map { it.entryId }) {
      return ReconcileResult.Unchanged
    }

    val newCurrentIndex = if (!currentEntryId.isNullOrBlank()) {
      rebuilt.indexOfFirst { it.entryId == currentEntryId }.takeIf { it >= 0 } ?: 0
    } else {
      0
    }

    return ReconcileResult.Reconciled(
      entries = rebuilt,
      newCurrentIndex = newCurrentIndex,
    )
  }
}
