package com.example.ui.screens

import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.positionInRoot

/**
 * LazyColumn-level drag-and-drop state holder for All Songs custom reordering.
 * Keeps transient drag position, MoreVert touch exclusion, click suppression after drag,
 * swap hysteresis, and auto-scroll velocity decoupled from individual song cards.
 */
@Stable
class LibraryDragDropState(
  val lazyListState: LazyListState,
  private val autoScrollThresholdPx: Float,
  private val maxAutoScrollStepPx: Float,
  private val currentTrackIdsProvider: () -> List<String>,
  private val canReorderProvider: () -> Boolean,
  private val onMoveOptimistically: (fromIndex: Int, toIndex: Int) -> List<String>?,
  private val onDragCompleted: (movedTrackId: String?, initialIndex: Int?, finalOrderedIds: List<String>) -> Unit,
  private val onDragCancelled: () -> Unit,
) {
  var draggedItemKey by mutableStateOf<String?>(null)
    private set

  var draggingItemOffsetY by mutableFloatStateOf(0f)
    private set

  val isDragging: Boolean
    get() = draggedItemKey != null

  private var draggedItemInitialIndex: Int? = null
  private var pendingSwapTargetIndex: Int? = null
  private var lastMovedOrderedIds: List<String>? = null
  private var currentPointerYInList: Float = 0f
  private var listRootTopLeft: Offset? = null
  private val moreButtonRootBounds = HashMap<String, Rect>()

  @Volatile
  private var suppressClickUntilNextDown: Boolean = false

  val isClickBlocked: Boolean
    get() = isDragging || suppressClickUntilNextDown

  fun onPointerDownAtRest() {
    if (!isDragging) {
      suppressClickUntilNextDown = false
    }
  }

  fun updateListCoordinates(coordinates: LayoutCoordinates) {
    if (coordinates.isAttached) {
      listRootTopLeft = coordinates.positionInRoot()
    }
  }

  fun updateMoreButtonBounds(trackId: String, coordinates: LayoutCoordinates) {
    if (coordinates.isAttached) {
      moreButtonRootBounds[trackId] = coordinates.boundsInRoot()
    }
  }

  fun clearMoreButtonBounds(trackId: String) {
    moreButtonRootBounds.remove(trackId)
  }

  fun isPointInMoreButton(trackId: String, localOffset: Offset): Boolean {
    val moreBounds = moreButtonRootBounds[trackId] ?: return false
    val rootTopLeft = listRootTopLeft ?: return false
    val rootPoint = rootTopLeft + localOffset
    return moreBounds.contains(rootPoint)
  }

  fun onDragStart(startOffset: Offset): Boolean {
    if (!canReorderProvider()) return false
    val trackIds = currentTrackIdsProvider()
    if (trackIds.size < 2) return false

    val hitItem = lazyListState.layoutInfo.visibleItemsInfo.firstOrNull { item ->
      startOffset.y >= item.offset && startOffset.y <= item.offset + item.size
    } ?: return false

    val key = hitItem.key as? String ?: return false
    if (isPointInMoreButton(key, startOffset)) {
      return false
    }

    val initialIdx = trackIds.indexOf(key).takeIf { it >= 0 } ?: hitItem.index
    draggedItemKey = key
    draggedItemInitialIndex = initialIdx
    draggingItemOffsetY = 0f
    pendingSwapTargetIndex = null
    lastMovedOrderedIds = null
    currentPointerYInList = startOffset.y
    suppressClickUntilNextDown = true
    return true
  }

  fun onDrag(deltaY: Float) {
    val activeKey = draggedItemKey ?: return
    draggingItemOffsetY += deltaY
    currentPointerYInList += deltaY
    performSwapIfNeeded(activeKey)
  }

  fun onAutoScrolled(consumedY: Float) {
    val activeKey = draggedItemKey ?: return
    draggingItemOffsetY += consumedY
    performSwapIfNeeded(activeKey)
  }

  fun computeCurrentAutoScrollStepPx(): Float {
    if (!isDragging) return 0f
    val layoutInfo = lazyListState.layoutInfo
    val viewportHeight = (layoutInfo.viewportEndOffset - layoutInfo.viewportStartOffset).toFloat()
    return computeAutoScrollStepPx(
      pointerYInViewport = currentPointerYInList,
      viewportHeightPx = viewportHeight,
      thresholdPx = autoScrollThresholdPx,
      maxSpeedPxPerFrame = maxAutoScrollStepPx,
      canScrollBackward = lazyListState.canScrollBackward,
      canScrollForward = lazyListState.canScrollForward,
    )
  }

  fun onDragEnd() {
    val movedKey = draggedItemKey ?: return
    val initialIdx = draggedItemInitialIndex
    val finalOrderedIds = lastMovedOrderedIds ?: currentTrackIdsProvider()
    resetVisualDragState()
    onDragCompleted(movedKey, initialIdx, finalOrderedIds)
  }

  fun onDragCancel() {
    if (!isDragging) return
    resetVisualDragState()
    onDragCancelled()
  }

  private fun resetVisualDragState() {
    draggedItemKey = null
    draggedItemInitialIndex = null
    draggingItemOffsetY = 0f
    pendingSwapTargetIndex = null
    lastMovedOrderedIds = null
  }

  private fun performSwapIfNeeded(activeKey: String) {
    val layoutInfo = lazyListState.layoutInfo
    val visible = layoutInfo.visibleItemsInfo
    val draggedItem = visible.firstOrNull { it.key == activeKey } ?: return

    val pendingIdx = pendingSwapTargetIndex
    if (pendingIdx != null) {
      if (draggedItem.index != pendingIdx) {
        return
      }
      pendingSwapTargetIndex = null
    }

    val currentIds = currentTrackIdsProvider()
    val currentIndex = currentIds.indexOf(activeKey)
    if (currentIndex < 0 || draggedItem.index != currentIndex) {
      return
    }

    val draggedCenter = draggedItem.offset + draggingItemOffsetY + draggedItem.size / 2f
    val swap = findSwapTarget(
      currentIndex = currentIndex,
      draggedItem = draggedItem,
      draggedCenterY = draggedCenter,
      visibleItems = visible,
    ) ?: return

    val updated = onMoveOptimistically(currentIndex, swap.targetIndex)
    if (updated != null) {
      draggingItemOffsetY -= swap.slotShiftPx
      pendingSwapTargetIndex = swap.targetIndex
      lastMovedOrderedIds = updated
    }
  }

  data class SwapDecision(
    val targetIndex: Int,
    val slotShiftPx: Float,
  )

  companion object {
    fun findSwapTarget(
      currentIndex: Int,
      draggedItem: LazyListItemInfo,
      draggedCenterY: Float,
      visibleItems: List<LazyListItemInfo>,
    ): SwapDecision? {
      val downwardTarget = visibleItems.lastOrNull { candidate ->
        candidate.index > currentIndex &&
          draggedCenterY > candidate.offset + candidate.size / 2f
      }
      if (downwardTarget != null) {
        val newTop = downwardTarget.offset + downwardTarget.size - draggedItem.size
        return SwapDecision(
          targetIndex = downwardTarget.index,
          slotShiftPx = (newTop - draggedItem.offset).toFloat(),
        )
      }

      val upwardTarget = visibleItems.firstOrNull { candidate ->
        candidate.index < currentIndex &&
          draggedCenterY < candidate.offset + candidate.size / 2f
      }
      if (upwardTarget != null) {
        return SwapDecision(
          targetIndex = upwardTarget.index,
          slotShiftPx = (upwardTarget.offset - draggedItem.offset).toFloat(),
        )
      }

      return null
    }

    fun computeAutoScrollStepPx(
      pointerYInViewport: Float,
      viewportHeightPx: Float,
      thresholdPx: Float,
      maxSpeedPxPerFrame: Float,
      canScrollBackward: Boolean,
      canScrollForward: Boolean,
    ): Float {
      if (viewportHeightPx <= 0f || thresholdPx <= 0f || maxSpeedPxPerFrame <= 0f) return 0f

      if (pointerYInViewport < thresholdPx && canScrollBackward) {
        val fraction = ((thresholdPx - pointerYInViewport) / thresholdPx).coerceIn(0f, 1f)
        return -maxSpeedPxPerFrame * (0.25f + 0.75f * fraction)
      }

      val bottomStart = (viewportHeightPx - thresholdPx).coerceAtLeast(0f)
      if (pointerYInViewport > bottomStart && canScrollForward) {
        val fraction = ((pointerYInViewport - bottomStart) / thresholdPx).coerceIn(0f, 1f)
        return maxSpeedPxPerFrame * (0.25f + 0.75f * fraction)
      }

      return 0f
    }
  }
}

@Composable
fun rememberLibraryDragDropState(
  lazyListState: LazyListState,
  autoScrollThresholdPx: Float,
  maxAutoScrollStepPx: Float,
  currentTrackIdsProvider: () -> List<String>,
  canReorderProvider: () -> Boolean,
  onMoveOptimistically: (fromIndex: Int, toIndex: Int) -> List<String>?,
  onDragCompleted: (movedTrackId: String?, initialIndex: Int?, finalOrderedIds: List<String>) -> Unit,
  onDragCancelled: () -> Unit,
): LibraryDragDropState {
  val latestTrackIdsProvider by rememberUpdatedState(currentTrackIdsProvider)
  val latestCanReorderProvider by rememberUpdatedState(canReorderProvider)
  val latestMoveOptimistically by rememberUpdatedState(onMoveOptimistically)
  val latestDragCompleted by rememberUpdatedState(onDragCompleted)
  val latestDragCancelled by rememberUpdatedState(onDragCancelled)

  return remember(lazyListState, autoScrollThresholdPx, maxAutoScrollStepPx) {
    LibraryDragDropState(
      lazyListState = lazyListState,
      autoScrollThresholdPx = autoScrollThresholdPx,
      maxAutoScrollStepPx = maxAutoScrollStepPx,
      currentTrackIdsProvider = { latestTrackIdsProvider() },
      canReorderProvider = { latestCanReorderProvider() },
      onMoveOptimistically = { from, to -> latestMoveOptimistically(from, to) },
      onDragCompleted = { id, initialIdx, ids -> latestDragCompleted(id, initialIdx, ids) },
      onDragCancelled = { latestDragCancelled() },
    )
  }
}
