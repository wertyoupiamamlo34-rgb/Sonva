package com.example.ui.viewmodel

import com.example.data.model.AudioTrack
import com.example.data.model.TrackSortOrder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class CustomOrderRejectReason {
  NOT_DEFAULT_SORT,
  SEARCH_ACTIVE,
  INVALID_TRACK_SET,
  NO_OP,
}

sealed interface CustomOrderCommitResult {
  val finalOrderedIds: List<String>

  data class Saved(
    override val finalOrderedIds: List<String>,
  ) : CustomOrderCommitResult

  data class Rejected(
    val reason: CustomOrderRejectReason,
    override val finalOrderedIds: List<String>,
  ) : CustomOrderCommitResult

  data class Failed(
    override val finalOrderedIds: List<String>,
    val error: Throwable?,
  ) : CustomOrderCommitResult
}

/**
 * Pure Kotlin state holder and Mutex-serialized commit coordinator for library custom order.
 * Decoupled from playback engine and UI components; manages optimistic drag order in memory
 * and performs a single DataStore persistence call on drop.
 */
class LibraryOrderCoordinator(
  private val persistOrder: suspend (List<String>) -> Unit,
) {
  private val saveMutex = Mutex()
  private val _optimisticOrderIds = MutableStateFlow<List<String>?>(null)
  val optimisticOrderIds: StateFlow<List<String>?> = _optimisticOrderIds.asStateFlow()

  private val stateLock = Any()

  @Volatile
  private var latestObservedSavedOrder: List<String> = emptyList()

  @Volatile
  private var lastConfirmedSavedOrder: List<String> = emptyList()

  @Volatile
  private var activeSavesCount: Int = 0

  @Volatile
  private var interactionSeq: Long = 0L

  private fun nextSeqLocked(): Long {
    val next = interactionSeq + 1L
    interactionSeq = next
    return next
  }

  private fun restoreOptimisticToConfirmedSavedLocked() {
    _optimisticOrderIds.value =
      if (lastConfirmedSavedOrder.isNotEmpty() && lastConfirmedSavedOrder != latestObservedSavedOrder) {
        lastConfirmedSavedOrder
      } else {
        null
      }
  }

  fun onSavedOrderObserved(savedOrder: List<String>) {
    synchronized(stateLock) {
      latestObservedSavedOrder = savedOrder
      if (activeSavesCount == 0) {
        val currentOptimistic = _optimisticOrderIds.value
        if (currentOptimistic == null) {
          lastConfirmedSavedOrder = savedOrder
        } else if (currentOptimistic == savedOrder) {
          lastConfirmedSavedOrder = savedOrder
          _optimisticOrderIds.value = null
        }
      }
    }
  }

  fun computeDisplayedTracks(
    tracks: List<AudioTrack>,
    query: String,
    sortOrder: TrackSortOrder,
    savedOrder: List<String>,
    optimisticOrder: List<String>?,
    filterAndSort: (List<AudioTrack>, String, TrackSortOrder, List<String>) -> List<AudioTrack>,
  ): List<AudioTrack> {
    val cleanQuery = query.trim()
    val effectiveOrder = if (sortOrder == TrackSortOrder.DEFAULT && cleanQuery.isEmpty()) {
      val baseOrder = optimisticOrder ?: savedOrder
      resolveOrderedTrackIds(tracks = tracks, preferredOrderIds = baseOrder)
    } else {
      savedOrder
    }
    return filterAndSort(tracks, query, sortOrder, effectiveOrder)
  }

  fun updateOptimisticOrder(
    orderedIds: List<String>,
    tracks: List<AudioTrack>,
    sortOrder: TrackSortOrder,
    query: String,
  ): Boolean {
    if (sortOrder != TrackSortOrder.DEFAULT || query.isNotBlank()) {
      synchronized(stateLock) {
        nextSeqLocked()
        restoreOptimisticToConfirmedSavedLocked()
      }
      return false
    }
    if (!isExactTrackIdSet(orderedIds, tracks)) {
      return false
    }
    synchronized(stateLock) {
      nextSeqLocked()
      _optimisticOrderIds.value = orderedIds.toList()
    }
    return true
  }

  fun moveOptimistically(
    fromIndex: Int,
    toIndex: Int,
    currentDisplayedTracks: List<AudioTrack>,
    allTracks: List<AudioTrack>,
    sortOrder: TrackSortOrder,
    query: String,
  ): List<String>? {
    if (sortOrder != TrackSortOrder.DEFAULT || query.isNotBlank()) {
      synchronized(stateLock) {
        nextSeqLocked()
        restoreOptimisticToConfirmedSavedLocked()
      }
      return null
    }
    if (fromIndex !in currentDisplayedTracks.indices ||
      toIndex !in currentDisplayedTracks.indices ||
      fromIndex == toIndex
    ) {
      return null
    }
    val mutableIds = currentDisplayedTracks.map { it.id }.toMutableList()
    val moved = mutableIds.removeAt(fromIndex)
    mutableIds.add(toIndex, moved)
    if (!isExactTrackIdSet(mutableIds, allTracks)) {
      return null
    }
    synchronized(stateLock) {
      nextSeqLocked()
      _optimisticOrderIds.value = mutableIds
    }
    return mutableIds
  }

  fun cancelOptimisticOrder() {
    synchronized(stateLock) {
      nextSeqLocked()
      if (activeSavesCount == 0) {
        restoreOptimisticToConfirmedSavedLocked()
      }
    }
  }

  suspend fun commitCustomOrder(
    finalOrderedIds: List<String>,
    tracksProvider: () -> List<AudioTrack>,
    sortOrderProvider: () -> TrackSortOrder,
    queryProvider: () -> String,
    savedOrderProvider: () -> List<String>,
  ): CustomOrderCommitResult {
    val mySeq = synchronized(stateLock) { nextSeqLocked() }
    return saveMutex.withLock {
      val tracks = tracksProvider()
      val sortOrder = sortOrderProvider()
      val query = queryProvider()
      val observedSaved = savedOrderProvider()
      val currentSaved = synchronized(stateLock) {
        if (lastConfirmedSavedOrder.isNotEmpty() && latestObservedSavedOrder != lastConfirmedSavedOrder) {
          lastConfirmedSavedOrder
        } else {
          observedSaved.ifEmpty { lastConfirmedSavedOrder }
        }
      }
      val fallbackEffective = resolveOrderedTrackIds(tracks, currentSaved)

      if (sortOrder != TrackSortOrder.DEFAULT) {
        synchronized(stateLock) {
          if (mySeq == interactionSeq) restoreOptimisticToConfirmedSavedLocked()
        }
        return@withLock CustomOrderCommitResult.Rejected(
          reason = CustomOrderRejectReason.NOT_DEFAULT_SORT,
          finalOrderedIds = fallbackEffective,
        )
      }
      if (query.isNotBlank()) {
        synchronized(stateLock) {
          if (mySeq == interactionSeq) restoreOptimisticToConfirmedSavedLocked()
        }
        return@withLock CustomOrderCommitResult.Rejected(
          reason = CustomOrderRejectReason.SEARCH_ACTIVE,
          finalOrderedIds = fallbackEffective,
        )
      }
      if (!isExactTrackIdSet(finalOrderedIds, tracks)) {
        synchronized(stateLock) {
          if (mySeq == interactionSeq) restoreOptimisticToConfirmedSavedLocked()
        }
        return@withLock CustomOrderCommitResult.Rejected(
          reason = CustomOrderRejectReason.INVALID_TRACK_SET,
          finalOrderedIds = fallbackEffective,
        )
      }

      val committedTarget = finalOrderedIds.toList()
      if (committedTarget == fallbackEffective && lastConfirmedSavedOrder == committedTarget) {
        synchronized(stateLock) {
          if (mySeq == interactionSeq) restoreOptimisticToConfirmedSavedLocked()
        }
        return@withLock CustomOrderCommitResult.Rejected(
          reason = CustomOrderRejectReason.NO_OP,
          finalOrderedIds = committedTarget,
        )
      }

      synchronized(stateLock) {
        activeSavesCount++
        if (mySeq == interactionSeq) {
          _optimisticOrderIds.value = committedTarget
        }
      }
      try {
        persistOrder(committedTarget)
        synchronized(stateLock) {
          lastConfirmedSavedOrder = committedTarget
        }
        CustomOrderCommitResult.Saved(finalOrderedIds = committedTarget)
      } catch (t: Throwable) {
        synchronized(stateLock) {
          if (mySeq == interactionSeq) {
            restoreOptimisticToConfirmedSavedLocked()
          }
        }
        val reverted = resolveOrderedTrackIds(tracksProvider(), lastConfirmedSavedOrder)
        CustomOrderCommitResult.Failed(
          finalOrderedIds = reverted,
          error = t,
        )
      } finally {
        synchronized(stateLock) {
          activeSavesCount = (activeSavesCount - 1).coerceAtLeast(0)
        }
      }
    }
  }

  companion object {
    fun resolveOrderedTrackIds(
      tracks: List<AudioTrack>,
      preferredOrderIds: List<String>,
    ): List<String> {
      if (tracks.isEmpty()) return emptyList()
      val uniqueTrackIds = LinkedHashSet<String>(tracks.size)
      tracks.forEach { if (it.id.isNotBlank()) uniqueTrackIds.add(it.id) }
      if (preferredOrderIds.isEmpty()) return uniqueTrackIds.toList()

      val ordered = ArrayList<String>(uniqueTrackIds.size)
      val seen = HashSet<String>(uniqueTrackIds.size)
      preferredOrderIds.forEach { id ->
        if (id in uniqueTrackIds && seen.add(id)) {
          ordered.add(id)
        }
      }
      uniqueTrackIds.forEach { id ->
        if (seen.add(id)) {
          ordered.add(id)
        }
      }
      return ordered
    }

    fun isExactTrackIdSet(
      candidateIds: List<String>,
      tracks: List<AudioTrack>,
    ): Boolean {
      if (tracks.isEmpty()) return candidateIds.isEmpty()
      val expectedIds = LinkedHashSet<String>(tracks.size).apply {
        tracks.forEach { if (it.id.isNotBlank()) add(it.id) }
      }
      if (candidateIds.size != expectedIds.size) return false
      val seen = HashSet<String>(candidateIds.size)
      for (id in candidateIds) {
        if (id !in expectedIds || !seen.add(id)) return false
      }
      return seen.size == expectedIds.size
    }
  }
}
