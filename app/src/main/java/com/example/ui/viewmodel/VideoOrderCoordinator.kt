package com.example.ui.viewmodel

import com.example.data.model.SortDirection
import com.example.data.model.VideoItem
import com.example.data.model.VideoSortField
import com.example.data.model.VideoSortSpec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class VideoOrderRejectReason {
  NOT_MANUAL_SORT,
  SEARCH_ACTIVE,
  SELECTION_ACTIVE,
  INVALID_VIDEO_SET,
  NO_OP,
}

sealed interface VideoOrderCommitResult {
  val finalOrderedKeys: List<String>

  data class Saved(
    override val finalOrderedKeys: List<String>,
  ) : VideoOrderCommitResult

  data class Rejected(
    val reason: VideoOrderRejectReason,
    override val finalOrderedKeys: List<String>,
  ) : VideoOrderCommitResult

  data class Failed(
    override val finalOrderedKeys: List<String>,
    val error: Throwable?,
  ) : VideoOrderCommitResult
}

/**
 * Independent state holder and Mutex-serialized commit coordinator for Videos tab ordering.
 * Strictly isolated from Music tab's `LibraryOrderCoordinator`.
 * Preserves manual custom order untouched across sort field/direction switches and never blocks
 * drag-and-drop on background SHA-256 computation.
 */
class VideoOrderCoordinator(
  private val persistOrder: suspend (List<String>) -> Unit,
) {
  private val saveMutex = Mutex()
  private val _optimisticOrderKeys = MutableStateFlow<List<String>?>(null)
  val optimisticOrderKeys: StateFlow<List<String>?> = _optimisticOrderKeys.asStateFlow()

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
    _optimisticOrderKeys.value =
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
        val currentOptimistic = _optimisticOrderKeys.value
        if (currentOptimistic == null) {
          lastConfirmedSavedOrder = savedOrder
        } else if (currentOptimistic == savedOrder) {
          lastConfirmedSavedOrder = savedOrder
          _optimisticOrderKeys.value = null
        }
      }
    }
  }

  fun computeDisplayedVideos(
    videos: List<VideoItem>,
    query: String,
    sortSpec: VideoSortSpec,
    savedOrder: List<String>,
    optimisticOrder: List<String>?,
  ): List<VideoItem> {
    val cleanQuery = query.trim()
    val effectiveManualOrder = if (sortSpec.field == VideoSortField.MANUAL_DEFAULT && cleanQuery.isEmpty()) {
      val base = optimisticOrder ?: savedOrder
      resolveOrderedVideoKeys(videos = videos, preferredOrderKeys = base)
    } else {
      savedOrder
    }
    return filterAndSortVideos(
      videos = videos,
      query = query,
      sortSpec = sortSpec,
      savedManualOrder = effectiveManualOrder,
    )
  }

  fun moveOptimistically(
    fromIndex: Int,
    toIndex: Int,
    currentDisplayedVideos: List<VideoItem>,
    allVisibleVideos: List<VideoItem>,
    sortSpec: VideoSortSpec,
    query: String,
    selectionMode: Boolean,
  ): List<String>? {
    if (sortSpec.field != VideoSortField.MANUAL_DEFAULT || query.isNotBlank() || selectionMode) {
      synchronized(stateLock) {
        nextSeqLocked()
        restoreOptimisticToConfirmedSavedLocked()
      }
      return null
    }
    if (fromIndex !in currentDisplayedVideos.indices ||
      toIndex !in currentDisplayedVideos.indices ||
      fromIndex == toIndex
    ) {
      return null
    }
    val mutableKeys = currentDisplayedVideos.map { it.identityKey }.toMutableList()
    val moved = mutableKeys.removeAt(fromIndex)
    mutableKeys.add(toIndex, moved)
    if (!isExactVideoKeySet(mutableKeys, allVisibleVideos)) {
      return null
    }
    synchronized(stateLock) {
      nextSeqLocked()
      _optimisticOrderKeys.value = mutableKeys
    }
    return mutableKeys
  }

  fun cancelOptimisticOrder() {
    synchronized(stateLock) {
      nextSeqLocked()
      if (activeSavesCount == 0) {
        restoreOptimisticToConfirmedSavedLocked()
      }
    }
  }

  suspend fun commitManualOrder(
    finalOrderedKeys: List<String>,
    videosProvider: () -> List<VideoItem>,
    sortSpecProvider: () -> VideoSortSpec,
    queryProvider: () -> String,
    selectionModeProvider: () -> Boolean,
    savedOrderProvider: () -> List<String>,
  ): VideoOrderCommitResult {
    val mySeq = synchronized(stateLock) { nextSeqLocked() }
    return saveMutex.withLock {
      val videos = videosProvider()
      val sortSpec = sortSpecProvider()
      val query = queryProvider()
      val selectionMode = selectionModeProvider()
      val observedSaved = savedOrderProvider()
      val currentSaved = synchronized(stateLock) {
        if (lastConfirmedSavedOrder.isNotEmpty() && latestObservedSavedOrder != lastConfirmedSavedOrder) {
          lastConfirmedSavedOrder
        } else {
          observedSaved.ifEmpty { lastConfirmedSavedOrder }
        }
      }
      val fallbackEffective = resolveOrderedVideoKeys(videos, currentSaved)

      if (sortSpec.field != VideoSortField.MANUAL_DEFAULT) {
        synchronized(stateLock) {
          if (mySeq == interactionSeq) restoreOptimisticToConfirmedSavedLocked()
        }
        return@withLock VideoOrderCommitResult.Rejected(
          reason = VideoOrderRejectReason.NOT_MANUAL_SORT,
          finalOrderedKeys = fallbackEffective,
        )
      }
      if (query.isNotBlank()) {
        synchronized(stateLock) {
          if (mySeq == interactionSeq) restoreOptimisticToConfirmedSavedLocked()
        }
        return@withLock VideoOrderCommitResult.Rejected(
          reason = VideoOrderRejectReason.SEARCH_ACTIVE,
          finalOrderedKeys = fallbackEffective,
        )
      }
      if (selectionMode) {
        synchronized(stateLock) {
          if (mySeq == interactionSeq) restoreOptimisticToConfirmedSavedLocked()
        }
        return@withLock VideoOrderCommitResult.Rejected(
          reason = VideoOrderRejectReason.SELECTION_ACTIVE,
          finalOrderedKeys = fallbackEffective,
        )
      }
      if (!isExactVideoKeySet(finalOrderedKeys, videos)) {
        synchronized(stateLock) {
          if (mySeq == interactionSeq) restoreOptimisticToConfirmedSavedLocked()
        }
        return@withLock VideoOrderCommitResult.Rejected(
          reason = VideoOrderRejectReason.INVALID_VIDEO_SET,
          finalOrderedKeys = fallbackEffective,
        )
      }

      val committedTarget = finalOrderedKeys.toList()
      if (committedTarget == fallbackEffective && lastConfirmedSavedOrder == committedTarget) {
        synchronized(stateLock) {
          if (mySeq == interactionSeq) restoreOptimisticToConfirmedSavedLocked()
        }
        return@withLock VideoOrderCommitResult.Rejected(
          reason = VideoOrderRejectReason.NO_OP,
          finalOrderedKeys = committedTarget,
        )
      }

      synchronized(stateLock) {
        activeSavesCount++
        if (mySeq == interactionSeq) {
          _optimisticOrderKeys.value = committedTarget
        }
      }
      try {
        persistOrder(committedTarget)
        synchronized(stateLock) {
          lastConfirmedSavedOrder = committedTarget
        }
        VideoOrderCommitResult.Saved(finalOrderedKeys = committedTarget)
      } catch (t: Throwable) {
        synchronized(stateLock) {
          if (mySeq == interactionSeq) {
            restoreOptimisticToConfirmedSavedLocked()
          }
        }
        val reverted = resolveOrderedVideoKeys(videosProvider(), lastConfirmedSavedOrder)
        VideoOrderCommitResult.Failed(
          finalOrderedKeys = reverted,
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
    fun filterAndSortVideos(
      videos: List<VideoItem>,
      query: String,
      sortSpec: VideoSortSpec,
      savedManualOrder: List<String>,
    ): List<VideoItem> {
      val clean = query.trim()
      val filtered = if (clean.isEmpty()) {
        videos
      } else {
        videos.filter {
          it.displayTitle.contains(clean, ignoreCase = true) ||
            it.bucketName.contains(clean, ignoreCase = true) ||
            it.displayName.contains(clean, ignoreCase = true)
        }
      }
      val n = filtered.size
      if (n <= 1) return filtered

      if (sortSpec.field == VideoSortField.MANUAL_DEFAULT) {
        if (savedManualOrder.isEmpty()) return filtered
        val rank = HashMap<String, Int>(savedManualOrder.size * 2)
        for (idx in savedManualOrder.indices) {
          rank.putIfAbsent(savedManualOrder[idx], idx)
        }
        val ranks = IntArray(n)
        var alreadyStrictlyRanked = true
        var prevRank = -1
        for (i in 0 until n) {
          val r = rank[filtered[i].identityKey] ?: Int.MAX_VALUE
          ranks[i] = r
          if (r == Int.MAX_VALUE || r <= prevRank) {
            alreadyStrictlyRanked = false
          }
          prevRank = r
        }
        if (alreadyStrictlyRanked) return filtered

        val titleLower = Array(n) { i -> filtered[i].displayTitle.lowercase() }
        val indices = Array(n) { it }
        java.util.Arrays.sort(indices) { a, b ->
          val rc = ranks[a].compareTo(ranks[b])
          if (rc != 0) return@sort rc
          val va = filtered[a]
          val vb = filtered[b]
          val dc = vb.dateAddedSec.compareTo(va.dateAddedSec)
          if (dc != 0) return@sort dc
          val tc = titleLower[a].compareTo(titleLower[b])
          if (tc != 0) return@sort tc
          va.identityKey.compareTo(vb.identityKey)
        }
        return ArrayList<VideoItem>(n).apply {
          for (i in indices) add(filtered[i])
        }
      }

      val titleLower = Array(n) { i -> filtered[i].displayTitle.lowercase() }
      val descending = sortSpec.direction == SortDirection.DESCENDING
      val indices = Array(n) { it }
      java.util.Arrays.sort(indices) { a, b ->
        val va = filtered[a]
        val vb = filtered[b]
        when (sortSpec.field) {
          VideoSortField.DATE_ADDED -> {
            val primary = if (descending) {
              vb.dateAddedSec.compareTo(va.dateAddedSec)
            } else {
              va.dateAddedSec.compareTo(vb.dateAddedSec)
            }
            if (primary != 0) return@sort primary
            val tc = titleLower[a].compareTo(titleLower[b])
            if (tc != 0) return@sort tc
            va.identityKey.compareTo(vb.identityKey)
          }
          VideoSortField.TITLE -> {
            val primary = if (descending) {
              titleLower[b].compareTo(titleLower[a])
            } else {
              titleLower[a].compareTo(titleLower[b])
            }
            if (primary != 0) return@sort primary
            val dc = vb.dateAddedSec.compareTo(va.dateAddedSec)
            if (dc != 0) return@sort dc
            va.identityKey.compareTo(vb.identityKey)
          }
          VideoSortField.DURATION -> {
            val primary = if (descending) {
              vb.durationMs.compareTo(va.durationMs)
            } else {
              va.durationMs.compareTo(vb.durationMs)
            }
            if (primary != 0) return@sort primary
            val tc = titleLower[a].compareTo(titleLower[b])
            if (tc != 0) return@sort tc
            va.identityKey.compareTo(vb.identityKey)
          }
          VideoSortField.SIZE -> {
            val primary = if (descending) {
              vb.sizeBytes.compareTo(va.sizeBytes)
            } else {
              va.sizeBytes.compareTo(vb.sizeBytes)
            }
            if (primary != 0) return@sort primary
            val tc = titleLower[a].compareTo(titleLower[b])
            if (tc != 0) return@sort tc
            va.identityKey.compareTo(vb.identityKey)
          }
          VideoSortField.MANUAL_DEFAULT -> 0
        }
      }
      return ArrayList<VideoItem>(n).apply {
        for (i in indices) add(filtered[i])
      }
    }

    fun resolveOrderedVideoKeys(
      videos: List<VideoItem>,
      preferredOrderKeys: List<String>,
    ): List<String> {
      if (videos.isEmpty()) return emptyList()
      val uniqueKeys = LinkedHashSet<String>(videos.size)
      videos.forEach { keyItem ->
        val key = keyItem.identityKey
        if (key.isNotBlank()) uniqueKeys.add(key)
      }
      if (preferredOrderKeys.isEmpty()) return uniqueKeys.toList()

      val ordered = ArrayList<String>(uniqueKeys.size)
      val seen = HashSet<String>(uniqueKeys.size)
      preferredOrderKeys.forEach { key ->
        if (key in uniqueKeys && seen.add(key)) {
          ordered.add(key)
        }
      }
      uniqueKeys.forEach { key ->
        if (seen.add(key)) {
          ordered.add(key)
        }
      }
      return ordered
    }

    fun isExactVideoKeySet(
      candidateKeys: List<String>,
      videos: List<VideoItem>,
    ): Boolean {
      if (videos.isEmpty()) return candidateKeys.isEmpty()
      val expectedKeys = LinkedHashSet<String>(videos.size).apply {
        videos.forEach {
          val key = it.identityKey
          if (key.isNotBlank()) add(key)
        }
      }
      if (candidateKeys.size != expectedKeys.size) return false
      val seen = HashSet<String>(candidateKeys.size)
      for (key in candidateKeys) {
        if (key !in expectedKeys || !seen.add(key)) return false
      }
      return seen.size == expectedKeys.size
    }
  }
}
