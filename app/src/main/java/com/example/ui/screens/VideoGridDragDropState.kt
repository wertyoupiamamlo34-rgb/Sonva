package com.example.ui.screens

import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridItemInfo
import androidx.compose.foundation.lazy.grid.LazyGridState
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
import kotlin.math.hypot

data class GridCellBounds(
  val key: String,
  val index: Int,
  val left: Float,
  val top: Float,
  val width: Float,
  val height: Float,
)

object VideoDragDropGeometry {

  fun findGridSwapIndex(
    activeKey: String,
    currentIndex: Int,
    draggedCenterX: Float,
    draggedCenterY: Float,
    cells: List<GridCellBounds>,
  ): GridCellBounds? {
    if (cells.size < 2 || currentIndex < 0) return null
    // Prefer a cell whose bounding box contains the dragged center (excluding activeKey)
    val containing = cells.firstOrNull { cell ->
      cell.key != activeKey &&
        draggedCenterX >= cell.left &&
        draggedCenterX <= cell.left + cell.width &&
        draggedCenterY >= cell.top &&
        draggedCenterY <= cell.top + cell.height
    }
    if (containing != null) return containing

    // Otherwise allow near-center overlap with hysteresis (45% of min cell dimension)
    return cells
      .asSequence()
      .filter { it.key != activeKey }
      .map { cell ->
        val cx = cell.left + cell.width / 2f
        val cy = cell.top + cell.height / 2f
        val dist = hypot(draggedCenterX - cx, draggedCenterY - cy)
        cell to dist
      }
      .filter { (cell, dist) ->
        val threshold = minOf(cell.width, cell.height) * 0.45f
        dist <= threshold
      }
      .minByOrNull { it.second }
      ?.first
  }
}

@Stable
class VideoListDragDropState(
  val lazyListState: LazyListState,
  private val autoScrollThresholdPx: Float,
  private val maxAutoScrollStepPx: Float,
  private val currentVideoKeysProvider: () -> List<String>,
  private val canReorderProvider: () -> Boolean,
  private val onMoveOptimistically: (fromIndex: Int, toIndex: Int) -> List<String>?,
  private val onDragCompleted: (movedKey: String?, finalOrderedKeys: List<String>) -> Unit,
  private val onDragCancelled: () -> Unit,
) {
  var draggedItemKey by mutableStateOf<String?>(null)
    private set

  var draggingItemOffsetY by mutableFloatStateOf(0f)
    private set

  val isDragging: Boolean
    get() = draggedItemKey != null

  private var pendingSwapTargetIndex: Int? = null
  private var lastMovedOrderedKeys: List<String>? = null
  private var currentPointerYInList: Float = 0f
  private var listRootTopLeft: Offset? = null
  private val excludedControlBounds = HashMap<String, Rect>()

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

  fun updateExcludedControlBounds(key: String, coordinates: LayoutCoordinates) {
    if (coordinates.isAttached) {
      excludedControlBounds[key] = coordinates.boundsInRoot()
    }
  }

  fun clearExcludedControlBounds(key: String) {
    excludedControlBounds.remove(key)
  }

  private fun isPointInExcludedControl(key: String, localOffset: Offset): Boolean {
    val bounds = excludedControlBounds[key] ?: return false
    val rootTopLeft = listRootTopLeft ?: return false
    return bounds.contains(rootTopLeft + localOffset)
  }

  fun onDragStart(startOffset: Offset): Boolean {
    if (!canReorderProvider()) return false
    val keys = currentVideoKeysProvider()
    if (keys.size < 2) return false

    val hitItem = lazyListState.layoutInfo.visibleItemsInfo.firstOrNull { item ->
      startOffset.y >= item.offset && startOffset.y <= item.offset + item.size
    } ?: return false

    val key = hitItem.key as? String ?: return false
    if (key !in keys || isPointInExcludedControl(key, startOffset)) {
      return false
    }

    draggedItemKey = key
    draggingItemOffsetY = 0f
    pendingSwapTargetIndex = null
    lastMovedOrderedKeys = null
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
    val info = lazyListState.layoutInfo
    val viewportHeight = (info.viewportEndOffset - info.viewportStartOffset).toFloat()
    return LibraryDragDropState.computeAutoScrollStepPx(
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
    val finalKeys = lastMovedOrderedKeys ?: currentVideoKeysProvider()
    resetVisualState()
    onDragCompleted(movedKey, finalKeys)
  }

  fun onDragCancel() {
    if (!isDragging) return
    resetVisualState()
    onDragCancelled()
  }

  private fun resetVisualState() {
    draggedItemKey = null
    draggingItemOffsetY = 0f
    pendingSwapTargetIndex = null
    lastMovedOrderedKeys = null
  }

  private fun performSwapIfNeeded(activeKey: String) {
    val visible = lazyListState.layoutInfo.visibleItemsInfo
    val draggedItem = visible.firstOrNull { it.key == activeKey } ?: return
    val currentKeys = currentVideoKeysProvider()
    val firstVideoOffsetIndex = visible.firstOrNull { (it.key as? String) in currentKeys }?.let { item ->
      item.index - currentKeys.indexOf(item.key as String)
    } ?: 0

    val draggedListIndex = draggedItem.index - firstVideoOffsetIndex
    val pendingIdx = pendingSwapTargetIndex
    if (pendingIdx != null) {
      if (draggedListIndex != pendingIdx) return
      pendingSwapTargetIndex = null
    }

    val currentIndex = currentKeys.indexOf(activeKey)
    if (currentIndex < 0 || draggedListIndex != currentIndex) return

    val videoItems = visible.filter { (it.key as? String) in currentKeys }
    val draggedCenter = draggedItem.offset + draggingItemOffsetY + draggedItem.size / 2f

    val swap = findListSwapTarget(
      currentIndex = currentIndex,
      firstVideoOffsetIndex = firstVideoOffsetIndex,
      draggedItem = draggedItem,
      draggedCenterY = draggedCenter,
      visibleVideoItems = videoItems,
    ) ?: return

    val updated = onMoveOptimistically(currentIndex, swap.targetIndex)
    if (updated != null) {
      draggingItemOffsetY -= swap.slotShiftPx
      pendingSwapTargetIndex = swap.targetIndex
      lastMovedOrderedKeys = updated
    }
  }

  private fun findListSwapTarget(
    currentIndex: Int,
    firstVideoOffsetIndex: Int,
    draggedItem: LazyListItemInfo,
    draggedCenterY: Float,
    visibleVideoItems: List<LazyListItemInfo>,
  ): LibraryDragDropState.SwapDecision? {
    val down = visibleVideoItems.lastOrNull { cand ->
      (cand.index - firstVideoOffsetIndex) > currentIndex &&
        draggedCenterY > cand.offset + cand.size / 2f
    }
    if (down != null) {
      val newTop = down.offset + down.size - draggedItem.size
      return LibraryDragDropState.SwapDecision(
        targetIndex = down.index - firstVideoOffsetIndex,
        slotShiftPx = (newTop - draggedItem.offset).toFloat(),
      )
    }
    val up = visibleVideoItems.firstOrNull { cand ->
      (cand.index - firstVideoOffsetIndex) < currentIndex &&
        draggedCenterY < cand.offset + cand.size / 2f
    }
    if (up != null) {
      return LibraryDragDropState.SwapDecision(
        targetIndex = up.index - firstVideoOffsetIndex,
        slotShiftPx = (up.offset - draggedItem.offset).toFloat(),
      )
    }
    return null
  }
}

@Stable
class VideoGridDragDropState(
  val lazyGridState: LazyGridState,
  private val autoScrollThresholdPx: Float,
  private val maxAutoScrollStepPx: Float,
  private val currentVideoKeysProvider: () -> List<String>,
  private val canReorderProvider: () -> Boolean,
  private val onMoveOptimistically: (fromIndex: Int, toIndex: Int) -> List<String>?,
  private val onDragCompleted: (movedKey: String?, finalOrderedKeys: List<String>) -> Unit,
  private val onDragCancelled: () -> Unit,
) {
  var draggedItemKey by mutableStateOf<String?>(null)
    private set

  var draggingOffsetX by mutableFloatStateOf(0f)
    private set

  var draggingOffsetY by mutableFloatStateOf(0f)
    private set

  val isDragging: Boolean
    get() = draggedItemKey != null

  private var pendingSwapTargetIndex: Int? = null
  private var lastMovedOrderedKeys: List<String>? = null
  private var currentPointerYInGrid: Float = 0f
  private var gridRootTopLeft: Offset? = null
  private val excludedControlBounds = HashMap<String, Rect>()

  @Volatile
  private var suppressClickUntilNextDown: Boolean = false

  val isClickBlocked: Boolean
    get() = isDragging || suppressClickUntilNextDown

  fun onPointerDownAtRest() {
    if (!isDragging) {
      suppressClickUntilNextDown = false
    }
  }

  fun updateGridCoordinates(coordinates: LayoutCoordinates) {
    if (coordinates.isAttached) {
      gridRootTopLeft = coordinates.positionInRoot()
    }
  }

  fun updateExcludedControlBounds(key: String, coordinates: LayoutCoordinates) {
    if (coordinates.isAttached) {
      excludedControlBounds[key] = coordinates.boundsInRoot()
    }
  }

  fun clearExcludedControlBounds(key: String) {
    excludedControlBounds.remove(key)
  }

  private fun isPointInExcludedControl(key: String, localOffset: Offset): Boolean {
    val bounds = excludedControlBounds[key] ?: return false
    val rootTopLeft = gridRootTopLeft ?: return false
    return bounds.contains(rootTopLeft + localOffset)
  }

  fun onDragStart(startOffset: Offset): Boolean {
    if (!canReorderProvider()) return false
    val keys = currentVideoKeysProvider()
    if (keys.size < 2) return false

    val hitItem = lazyGridState.layoutInfo.visibleItemsInfo.firstOrNull { item ->
      val key = item.key as? String ?: return@firstOrNull false
      if (key !in keys) return@firstOrNull false
      startOffset.x >= item.offset.x &&
        startOffset.x <= item.offset.x + item.size.width &&
        startOffset.y >= item.offset.y &&
        startOffset.y <= item.offset.y + item.size.height
    } ?: return false

    val key = hitItem.key as? String ?: return false
    if (isPointInExcludedControl(key, startOffset)) {
      return false
    }

    draggedItemKey = key
    draggingOffsetX = 0f
    draggingOffsetY = 0f
    pendingSwapTargetIndex = null
    lastMovedOrderedKeys = null
    currentPointerYInGrid = startOffset.y
    suppressClickUntilNextDown = true
    return true
  }

  fun onDrag(dragAmount: Offset) {
    val activeKey = draggedItemKey ?: return
    draggingOffsetX += dragAmount.x
    draggingOffsetY += dragAmount.y
    currentPointerYInGrid += dragAmount.y
    perform2DSwapIfNeeded(activeKey)
  }

  fun onAutoScrolled(consumedY: Float) {
    val activeKey = draggedItemKey ?: return
    draggingOffsetY += consumedY
    perform2DSwapIfNeeded(activeKey)
  }

  fun computeCurrentAutoScrollStepPx(): Float {
    if (!isDragging) return 0f
    val info = lazyGridState.layoutInfo
    val viewportHeight = (info.viewportEndOffset - info.viewportStartOffset).toFloat()
    return LibraryDragDropState.computeAutoScrollStepPx(
      pointerYInViewport = currentPointerYInGrid,
      viewportHeightPx = viewportHeight,
      thresholdPx = autoScrollThresholdPx,
      maxSpeedPxPerFrame = maxAutoScrollStepPx,
      canScrollBackward = lazyGridState.canScrollBackward,
      canScrollForward = lazyGridState.canScrollForward,
    )
  }

  fun onDragEnd() {
    val movedKey = draggedItemKey ?: return
    val finalKeys = lastMovedOrderedKeys ?: currentVideoKeysProvider()
    resetVisualState()
    onDragCompleted(movedKey, finalKeys)
  }

  fun onDragCancel() {
    if (!isDragging) return
    resetVisualState()
    onDragCancelled()
  }

  private fun resetVisualState() {
    draggedItemKey = null
    draggingOffsetX = 0f
    draggingOffsetY = 0f
    pendingSwapTargetIndex = null
    lastMovedOrderedKeys = null
  }

  private fun perform2DSwapIfNeeded(activeKey: String) {
    val visible = lazyGridState.layoutInfo.visibleItemsInfo
    val keys = currentVideoKeysProvider()
    val draggedItem = visible.firstOrNull { it.key == activeKey } ?: return

    val currentIndex = keys.indexOf(activeKey)
    if (currentIndex < 0) return

    val videoVisible: List<LazyGridItemInfo> = visible.filter { (it.key as? String) in keys }
    val layoutVideoIndex = keys.indexOf(activeKey)
    val firstGridBaseOffset = videoVisible.firstOrNull()?.let { firstItem ->
      firstItem.index - keys.indexOf(firstItem.key as String)
    } ?: 0
    val actualDraggedVideoIndex = draggedItem.index - firstGridBaseOffset

    val pendingIdx = pendingSwapTargetIndex
    if (pendingIdx != null) {
      if (actualDraggedVideoIndex != pendingIdx) return
      pendingSwapTargetIndex = null
    }
    if (actualDraggedVideoIndex != layoutVideoIndex) return

    val draggedCenterX = draggedItem.offset.x + draggingOffsetX + draggedItem.size.width / 2f
    val draggedCenterY = draggedItem.offset.y + draggingOffsetY + draggedItem.size.height / 2f

    val cells = videoVisible.mapNotNull { item ->
      val key = item.key as? String ?: return@mapNotNull null
      val listIdx = keys.indexOf(key)
      if (listIdx < 0) return@mapNotNull null
      GridCellBounds(
        key = key,
        index = listIdx,
        left = item.offset.x.toFloat(),
        top = item.offset.y.toFloat(),
        width = item.size.width.toFloat(),
        height = item.size.height.toFloat(),
      )
    }

    val targetCell = VideoDragDropGeometry.findGridSwapIndex(
      activeKey = activeKey,
      currentIndex = currentIndex,
      draggedCenterX = draggedCenterX,
      draggedCenterY = draggedCenterY,
      cells = cells,
    ) ?: return

    val updated = onMoveOptimistically(currentIndex, targetCell.index)
    if (updated != null) {
      draggingOffsetX -= (targetCell.left - draggedItem.offset.x)
      draggingOffsetY -= (targetCell.top - draggedItem.offset.y)
      pendingSwapTargetIndex = targetCell.index
      lastMovedOrderedKeys = updated
    }
  }
}

@Composable
fun rememberVideoListDragDropState(
  lazyListState: LazyListState,
  autoScrollThresholdPx: Float,
  maxAutoScrollStepPx: Float,
  currentVideoKeysProvider: () -> List<String>,
  canReorderProvider: () -> Boolean,
  onMoveOptimistically: (fromIndex: Int, toIndex: Int) -> List<String>?,
  onDragCompleted: (movedKey: String?, finalOrderedKeys: List<String>) -> Unit,
  onDragCancelled: () -> Unit,
): VideoListDragDropState {
  val latestKeys by rememberUpdatedState(currentVideoKeysProvider)
  val latestCanReorder by rememberUpdatedState(canReorderProvider)
  val latestMove by rememberUpdatedState(onMoveOptimistically)
  val latestComplete by rememberUpdatedState(onDragCompleted)
  val latestCancel by rememberUpdatedState(onDragCancelled)

  return remember(lazyListState, autoScrollThresholdPx, maxAutoScrollStepPx) {
    VideoListDragDropState(
      lazyListState = lazyListState,
      autoScrollThresholdPx = autoScrollThresholdPx,
      maxAutoScrollStepPx = maxAutoScrollStepPx,
      currentVideoKeysProvider = { latestKeys() },
      canReorderProvider = { latestCanReorder() },
      onMoveOptimistically = { from, to -> latestMove(from, to) },
      onDragCompleted = { key, keys -> latestComplete(key, keys) },
      onDragCancelled = { latestCancel() },
    )
  }
}

@Composable
fun rememberVideoGridDragDropState(
  lazyGridState: LazyGridState,
  autoScrollThresholdPx: Float,
  maxAutoScrollStepPx: Float,
  currentVideoKeysProvider: () -> List<String>,
  canReorderProvider: () -> Boolean,
  onMoveOptimistically: (fromIndex: Int, toIndex: Int) -> List<String>?,
  onDragCompleted: (movedKey: String?, finalOrderedKeys: List<String>) -> Unit,
  onDragCancelled: () -> Unit,
): VideoGridDragDropState {
  val latestKeys by rememberUpdatedState(currentVideoKeysProvider)
  val latestCanReorder by rememberUpdatedState(canReorderProvider)
  val latestMove by rememberUpdatedState(onMoveOptimistically)
  val latestComplete by rememberUpdatedState(onDragCompleted)
  val latestCancel by rememberUpdatedState(onDragCancelled)

  return remember(lazyGridState, autoScrollThresholdPx, maxAutoScrollStepPx) {
    VideoGridDragDropState(
      lazyGridState = lazyGridState,
      autoScrollThresholdPx = autoScrollThresholdPx,
      maxAutoScrollStepPx = maxAutoScrollStepPx,
      currentVideoKeysProvider = { latestKeys() },
      canReorderProvider = { latestCanReorder() },
      onMoveOptimistically = { from, to -> latestMove(from, to) },
      onDragCompleted = { key, keys -> latestComplete(key, keys) },
      onDragCancelled = { latestCancel() },
    )
  }
}
