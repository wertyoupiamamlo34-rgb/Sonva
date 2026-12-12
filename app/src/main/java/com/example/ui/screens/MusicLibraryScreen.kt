package com.example.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Sort
import androidx.compose.material.icons.rounded.Whatshot
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.example.R
import com.example.data.aura.AuraSuggestion
import com.example.data.model.AudioTrack
import com.example.data.model.PlaylistSummary
import com.example.data.model.QueueSource
import com.example.data.model.SonvaThemeMode
import com.example.data.model.TrackSortOrder
import com.example.playback.QueueReorderResolver
import com.example.ui.components.AddToPlaylistDialog
import com.example.ui.components.AlbumArtImage
import com.example.ui.components.GlassCard
import com.example.ui.components.PlaylistNameDialog
import com.example.ui.components.SongActionsBottomSheet
import com.example.ui.components.SonvaConcavePlayPauseButton
import com.example.ui.components.SonvaLrcBadge
import com.example.ui.components.SonvaPlayShuffleButtons
import com.example.ui.components.formatDurationMs
import com.example.ui.components.hasLyricsForTrack
import com.example.ui.components.shareAudioTrack
import com.example.ui.components.sonvaActionPillFill
import com.example.ui.i18n.LocalSonvaStrings
import com.example.ui.theme.LocalSonvaGlass
import com.example.ui.viewmodel.CustomOrderCommitResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun MusicLibraryScreen(
  tracks: List<AudioTrack>,
  allTracksCount: Int,
  artists: List<Pair<String, List<AudioTrack>>>,
  customPlaylists: List<PlaylistSummary>,
  favoriteIds: Set<String>,
  favoriteTracks: List<AudioTrack>,
  mostPlayedTracks: List<AudioTrack>,
  recentlyPlayedTracks: List<AudioTrack>,
  currentPlayingTrackId: String?,
  isPlaying: Boolean,
  query: String,
  sortOrder: TrackSortOrder,
  hasMediaPermission: Boolean,
  onGrantPermission: () -> Unit,
  onQueryChange: (String) -> Unit,
  onSortOrderChange: (TrackSortOrder) -> Unit,
  onMoveTrack: (Int, Int) -> Unit = { _, _ -> },
  onPlayTrack: (List<AudioTrack>, Int) -> Unit,
  onShuffleAll: (List<AudioTrack>) -> Unit,
  onToggleFavorite: (String) -> Unit,
  onCreatePlaylist: (String) -> Unit,
  onRenamePlaylist: (String, String) -> Unit,
  onDeletePlaylist: (String) -> Unit,
  onAddTrackToPlaylist: (String, String) -> Unit,
  onOpenArtist: (String) -> Unit,
  onOpenPlaylist: (String, Boolean) -> Unit,
  onOpenLyrics: (String) -> Unit,
  onOpenEqualizer: () -> Unit,
  onOpenCutter: (String) -> Unit,
  selectedSubTab: Int? = null,
  onPlayNext: (AudioTrack) -> Unit = {},
  reorderHintShown: Boolean = true,
  onMarkReorderHintShown: () -> Unit = {},
  onMoveTrackOptimistically: ((Int, Int) -> List<String>?)? = null,
  onCancelReorder: () -> Unit = {},
  onCommitReorder: (suspend (movedTrackId: String, finalOrderedIds: List<String>) -> CustomOrderCommitResult)? = null,
  onPlayWithSource: ((List<AudioTrack>, Int, QueueSource) -> Unit)? = null,
  onPlayAllFromLibrary: ((List<AudioTrack>, QueueSource) -> Unit)? = null,
  onShuffleAllWithSource: ((List<AudioTrack>, QueueSource) -> Unit)? = null,
  onAddTracksToPlaylist: ((String, List<String>) -> Unit)? = null,
  auraSuggestions: List<AuraSuggestion> = emptyList(),
  onAcceptAuraSuggestion: (AuraSuggestion) -> Unit = {},
  onDismissAuraSuggestion: (String) -> Unit = {},
  onOpenAuraProfile: () -> Unit = {},
  lyricsAvailableIds: Set<String> = emptySet(),
) {
  val strings = LocalSonvaStrings.current
  val glass = LocalSonvaGlass.current
  val accent = MaterialTheme.colorScheme.primary
  val context = LocalContext.current
  val scope = rememberCoroutineScope()

  var internalSubTab by rememberSaveable { mutableIntStateOf(0) }
  val activeSubTab = selectedSubTab ?: internalSubTab

  var showSortMenu by remember { mutableStateOf(false) }

  var actionTrack by remember { mutableStateOf<AudioTrack?>(null) }
  var actionTrackIndex by remember { mutableIntStateOf(0) }
  var pendingPlaylistTrackIds by remember { mutableStateOf<List<String>?>(null) }
  var showCreatePlaylist by remember { mutableStateOf(false) }
  var renamingPlaylist by remember { mutableStateOf<String?>(null) }

  val currentLibrarySource = QueueReorderResolver.resolveLibraryQueueSource(
    sortOrder = sortOrder,
    query = query,
  )

  fun addBatchToPlaylist(playlistName: String, trackIds: List<String>) {
    if (trackIds.isEmpty()) return
    if (onAddTracksToPlaylist != null) {
      onAddTracksToPlaylist(playlistName, trackIds)
    } else {
      trackIds.forEach { id -> onAddTrackToPlaylist(playlistName, id) }
    }
  }

  actionTrack?.let { selected ->
    SongActionsBottomSheet(
      track = selected,
      isFavorite = favoriteIds.contains(selected.id),
      onDismiss = { actionTrack = null },
      onPlayNow = {
        val idx = tracks.indexOfFirst { it.id == selected.id }.takeIf { it >= 0 } ?: actionTrackIndex
        val playList = if (tracks.isNotEmpty()) tracks else listOf(selected)
        val playIdx = if (tracks.isNotEmpty()) idx else 0
        if (onPlayWithSource != null) {
          onPlayWithSource(playList, playIdx, currentLibrarySource)
        } else {
          onPlayTrack(playList, playIdx)
        }
      },
      onPlayNext = { onPlayNext(selected) },
      onToggleFavorite = { onToggleFavorite(selected.id) },
      onAddToPlaylist = { pendingPlaylistTrackIds = listOf(selected.id) },
      onOpenLyrics = { onOpenLyrics(selected.id) },
      onOpenEqualizer = onOpenEqualizer,
      onOpenCutter = { onOpenCutter(selected.id) },
      onShare = { shareAudioTrack(context, selected, strings.shareFailedMsg) },
    )
  }

  pendingPlaylistTrackIds?.takeIf { it.isNotEmpty() }?.let { trackIds ->
    AddToPlaylistDialog(
      playlistNames = customPlaylists.map { it.name },
      playlistCounts = customPlaylists.associate { it.name to it.tracks.size },
      onDismiss = { pendingPlaylistTrackIds = null },
      onSelectPlaylist = { plName -> addBatchToPlaylist(plName, trackIds) },
      onCreateNewPlaylist = { newName ->
        onCreatePlaylist(newName)
        addBatchToPlaylist(newName, trackIds)
      },
    )
  }

  if (showCreatePlaylist) {
    PlaylistNameDialog(
      title = strings.createPlaylist,
      initialValue = "",
      onDismiss = { showCreatePlaylist = false },
      onConfirm = { name ->
        showCreatePlaylist = false
        onCreatePlaylist(name)
      },
    )
  }

  renamingPlaylist?.let { oldName ->
    PlaylistNameDialog(
      title = strings.renamePlaylist,
      initialValue = oldName,
      onDismiss = { renamingPlaylist = null },
      onConfirm = { newName ->
        renamingPlaylist = null
        onRenamePlaylist(oldName, newName)
      },
    )
  }

  val actionPillFill = sonvaActionPillFill(glass)

  Column(modifier = Modifier.fillMaxSize()) {
    // Only render internal 3-tab capsule bar when standalone (not hosted inside HomeScreen's 4-tab bar)
    if (selectedSubTab == null) {
      Surface(
        shape = RoundedCornerShape(50),
        color = glass.cardFill,
        border = BorderStroke(1.dp, glass.cardBorder),
        tonalElevation = 0.dp,
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 14.dp, vertical = 6.dp),
      ) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(4.dp),
          horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          listOf(
            Triple(0, strings.allTracks, "tab_all_tracks"),
            Triple(1, strings.artists, "tab_artists"),
            Triple(2, strings.playlists, "tab_playlists"),
          ).forEach { (idx, label, tag) ->
            val selected = activeSubTab == idx
            Box(
              modifier = Modifier
                .weight(1f)
                .heightIn(min = 40.dp)
                .clip(RoundedCornerShape(50))
                .background(if (selected) accent else Color.Transparent)
                .clickable { internalSubTab = idx }
                .padding(horizontal = 6.dp, vertical = 8.dp)
                .testTag(tag),
              contentAlignment = Alignment.Center,
            ) {
              Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) Color.White else glass.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
              )
            }
          }
        }
      }
    }

    if (!hasMediaPermission && allTracksCount == 0) {
      Box(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        contentAlignment = Alignment.Center,
      ) {
        GlassCard(modifier = Modifier.fillMaxWidth()) {
          Column(
            modifier = Modifier.padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
          ) {
            Text(
              text = strings.permissionNeededTitle,
              style = MaterialTheme.typography.titleMedium,
              color = glass.textPrimary,
            )
            Spacer(Modifier.height(8.dp))
            Text(
              text = strings.permissionNeededBody,
              style = MaterialTheme.typography.bodySmall,
              color = glass.textSecondary,
            )
            Spacer(Modifier.height(14.dp))
            Button(
              onClick = onGrantPermission,
              colors = ButtonDefaults.buttonColors(containerColor = accent),
              modifier = Modifier.height(48.dp).testTag("library_grant_permission_btn"),
            ) {
              Text(strings.grantPermission)
            }
          }
        }
      }
      return
    }

    when (activeSubTab) {
      0 -> {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
          OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            singleLine = true,
            leadingIcon = {
              Icon(Icons.Rounded.Search, contentDescription = strings.searchHint, tint = glass.textSecondary)
            },
            trailingIcon = {
              if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) {
                  Icon(Icons.Rounded.Close, contentDescription = strings.cancel, tint = glass.textSecondary)
                }
              }
            },
            placeholder = { Text(strings.searchHint, color = glass.textMuted) },
            shape = RoundedCornerShape(18.dp),
            colors = OutlinedTextFieldDefaults.colors(
              focusedContainerColor = actionPillFill,
              unfocusedContainerColor = actionPillFill,
              focusedBorderColor = accent,
              unfocusedBorderColor = glass.cardBorder,
              focusedTextColor = glass.textPrimary,
              unfocusedTextColor = glass.textPrimary,
            ),
            modifier = Modifier
              .fillMaxWidth()
              .testTag("audio_search_input"),
          )

          Spacer(Modifier.height(10.dp))

          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            SonvaPlayShuffleButtons(
              onPlayAll = {
                if (tracks.isNotEmpty()) {
                  if (onPlayAllFromLibrary != null) {
                    onPlayAllFromLibrary(tracks, currentLibrarySource)
                  } else {
                    onPlayTrack(tracks, 0)
                  }
                }
              },
              onShuffleAll = {
                if (tracks.isNotEmpty()) {
                  if (onShuffleAllWithSource != null) {
                    onShuffleAllWithSource(tracks, currentLibrarySource)
                  } else {
                    onShuffleAll(tracks)
                  }
                }
              },
              playTestTag = "play_all_button",
              shuffleTestTag = "shuffle_all_button",
            )

            Box {
              IconButton(
                onClick = { showSortMenu = true },
                modifier = Modifier
                  .size(48.dp)
                  .testTag("sort_menu_button"),
              ) {
                Icon(Icons.Rounded.Sort, contentDescription = strings.sortTitle, tint = glass.textPrimary)
              }
              DropdownMenu(
                expanded = showSortMenu,
                onDismissRequest = { showSortMenu = false },
              ) {
                DropdownMenuItem(
                  text = { Text(strings.sortDefault) },
                  onClick = { onSortOrderChange(TrackSortOrder.DEFAULT); showSortMenu = false },
                )
                DropdownMenuItem(
                  text = { Text(strings.sortTitle) },
                  onClick = { onSortOrderChange(TrackSortOrder.TITLE); showSortMenu = false },
                )
                DropdownMenuItem(
                  text = { Text(strings.sortArtist) },
                  onClick = { onSortOrderChange(TrackSortOrder.ARTIST); showSortMenu = false },
                )
              }
            }
          }
        }

        if (tracks.isEmpty()) {
          Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(strings.noTracksFound, style = MaterialTheme.typography.bodyLarge, color = glass.textSecondary)
          }
        } else {
          val canReorder = sortOrder == TrackSortOrder.DEFAULT && query.isBlank()
          val lazyListState = rememberLazyListState()
          val density = LocalDensity.current
          val haptics = LocalHapticFeedback.current
          val autoScrollThresholdPx = with(density) { 56.dp.toPx() }
          val maxAutoScrollStepPx = with(density) { 18.dp.toPx() }

          val dragDropState = rememberLibraryDragDropState(
            lazyListState = lazyListState,
            autoScrollThresholdPx = autoScrollThresholdPx,
            maxAutoScrollStepPx = maxAutoScrollStepPx,
            currentTrackIdsProvider = { tracks.map { it.id } },
            canReorderProvider = { canReorder },
            onMoveOptimistically = { fromIndex, toIndex ->
              if (onMoveTrackOptimistically != null) {
                onMoveTrackOptimistically(fromIndex, toIndex)
              } else {
                onMoveTrack(fromIndex, toIndex)
                null
              }
            },
            onDragCompleted = { movedTrackId, initialIndex, finalOrderedIds ->
              val finalIndex = movedTrackId?.let { finalOrderedIds.indexOf(it) } ?: -1
              if (movedTrackId == null || initialIndex == null || finalIndex < 0 || finalIndex == initialIndex) {
                onCancelReorder()
              } else if (onCommitReorder != null) {
                scope.launch {
                  onCommitReorder(movedTrackId, finalOrderedIds)
                }
              }
            },
            onDragCancelled = onCancelReorder,
          )

          LaunchedEffect(canReorder, tracks.size) {
            if (dragDropState.isDragging && (!canReorder || tracks.size < 2)) {
              dragDropState.onDragCancel()
            }
          }

          LaunchedEffect(dragDropState.isDragging) {
            while (dragDropState.isDragging) {
              val stepPx = dragDropState.computeCurrentAutoScrollStepPx()
              if (stepPx != 0f) {
                val consumed = lazyListState.scrollBy(stepPx)
                if (consumed != 0f) {
                  dragDropState.onAutoScrolled(consumed)
                }
              }
              delay(16L)
            }
          }

          val hintOffsetY = remember { Animatable(0f) }
          val hintScale = remember { Animatable(1f) }
          var hintCompletedInSession by remember { mutableStateOf(false) }
          var hintTargetTrackId by remember { mutableStateOf<String?>(null) }
          val currentTracksForHint by rememberUpdatedState(tracks)
          val canPlayHint = activeSubTab == 0 &&
            !reorderHintShown &&
            !hintCompletedInSession &&
            canReorder &&
            tracks.size >= 2 &&
            !dragDropState.isDragging &&
            !lazyListState.isScrollInProgress

          LaunchedEffect(canPlayHint) {
            if (!canPlayHint) {
              hintOffsetY.snapTo(0f)
              hintScale.snapTo(1f)
              hintTargetTrackId = null
              return@LaunchedEffect
            }
            delay(450L)
            val layoutInfo = lazyListState.layoutInfo
            val targetId = findMiddleVisibleTrackId(
              visibleItems = layoutInfo.visibleItemsInfo.map {
                VisibleTrackLayoutCandidate(key = it.key, offset = it.offset, size = it.size)
              },
              viewportStartOffset = layoutInfo.viewportStartOffset,
              viewportEndOffset = layoutInfo.viewportEndOffset,
              trackIds = currentTracksForHint.asSequence().map { it.id }.toSet(),
            ) ?: return@LaunchedEffect
            hintTargetTrackId = targetId
            val nudgePx = with(density) { 8.dp.toPx() }
            var completed = false
            try {
              hintScale.animateTo(1.018f, animationSpec = tween(durationMillis = 200))
              hintOffsetY.animateTo(-nudgePx, animationSpec = tween(durationMillis = 220))
              hintOffsetY.animateTo(0f, animationSpec = tween(durationMillis = 240))
              hintScale.animateTo(1f, animationSpec = tween(durationMillis = 180))
              completed = true
            } finally {
              hintOffsetY.snapTo(0f)
              hintScale.snapTo(1f)
              hintTargetTrackId = null
              if (completed) {
                hintCompletedInSession = true
                onMarkReorderHintShown()
              }
            }
          }

          val dragEnabled = canReorder && tracks.size >= 2
          val listGestureModifier = Modifier
            .onGloballyPositioned { coords ->
              dragDropState.updateListCoordinates(coords)
            }
            .pointerInput(Unit) {
              awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                dragDropState.onPointerDownAtRest()
              }
            }
            .let { base ->
              if (dragEnabled) {
                base.pointerInput(dragEnabled) {
                  detectLibraryLongPressDrag(
                    onDragStart = { startOffset ->
                      val started = dragDropState.onDragStart(startOffset)
                      if (started) {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                      }
                      started
                    },
                    onDrag = { deltaY ->
                      dragDropState.onDrag(deltaY)
                    },
                    onDragEnd = {
                      dragDropState.onDragEnd()
                    },
                    onDragCancel = {
                      dragDropState.onDragCancel()
                    },
                  )
                }
              } else {
                base
              }
            }

          LazyColumn(
            state = lazyListState,
            userScrollEnabled = !dragDropState.isDragging,
            modifier = Modifier
              .fillMaxSize()
              .then(listGestureModifier)
              .testTag("all_songs_lazy_column"),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            itemsIndexed(tracks, key = { _, t -> t.id }) { index, track ->
              val isDragged = dragDropState.draggedItemKey == track.id
              val dragElevation by animateDpAsState(
                targetValue = if (isDragged) 10.dp else 0.dp,
                label = "track_drag_elevation_${track.id}",
              )
              val dragScale by animateFloatAsState(
                targetValue = if (isDragged) 1.02f else 1f,
                label = "track_drag_scale_${track.id}",
              )
              val isHintTargetCard = !isDragged && track.id == hintTargetTrackId
              val isHintTarget = isHintTargetCard && hintOffsetY.value != 0f
              val placementModifier = if (isDragged) {
                Modifier.zIndex(1f)
              } else {
                Modifier.animateItem()
              }

              DisposableEffect(track.id) {
                onDispose { dragDropState.clearMoreButtonBounds(track.id) }
              }

              TrackRowCard(
                track = track,
                isCurrent = track.id == currentPlayingTrackId,
                isPlaying = isPlaying,
                isDragged = isDragged,
                hasLyrics = lyricsAvailableIds.hasLyricsForTrack(track.id),
                onClick = {
                  if (!dragDropState.isClickBlocked) {
                    if (onPlayWithSource != null) {
                      onPlayWithSource(tracks, index, currentLibrarySource)
                    } else {
                      onPlayTrack(tracks, index)
                    }
                  }
                },
                onMoreClick = {
                  if (!dragDropState.isClickBlocked) {
                    actionTrackIndex = index
                    actionTrack = track
                  }
                },
                moreButtonModifier = Modifier.onGloballyPositioned { coords ->
                  dragDropState.updateMoreButtonBounds(track.id, coords)
                },
                modifier = placementModifier.graphicsLayer {
                  translationY = when {
                    isDragged -> dragDropState.draggingItemOffsetY
                    isHintTargetCard -> hintOffsetY.value
                    else -> 0f
                  }
                  val activeScale = when {
                    isDragged -> dragScale
                    isHintTarget || (isHintTargetCard && hintScale.value != 1f) -> hintScale.value
                    else -> 1f
                  }
                  scaleX = activeScale
                  scaleY = activeScale
                  shadowElevation = dragElevation.toPx()
                  shape = RoundedCornerShape(18.dp)
                },
              )
            }
          }
        }
      }

      1 -> {
        // Artists tab matching original screenshot
        LazyColumn(
          modifier = Modifier.fillMaxSize(),
          contentPadding = PaddingValues(14.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          items(artists, key = { it.first }) { (artistName, artistTracks) ->
            var showArtistMenu by remember { mutableStateOf(false) }
            GlassCard(
              shape = RoundedCornerShape(22.dp),
              onClick = { onOpenArtist(artistName) },
              modifier = Modifier
                .fillMaxWidth()
                .testTag("artist_card_$artistName"),
            ) {
              Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                val sampleArt = artistTracks.firstOrNull { it.albumArtUri.isNotBlank() }?.albumArtUri
                if (sampleArt != null) {
                  AlbumArtImage(artUri = sampleArt, size = 82.dp, cornerRadius = 16.dp)
                } else {
                  Box(
                    modifier = Modifier
                      .size(82.dp)
                      .clip(RoundedCornerShape(16.dp))
                      .background(accent.copy(alpha = 0.2f)),
                    contentAlignment = Alignment.Center,
                  ) {
                    Icon(Icons.Rounded.Person, contentDescription = artistName, tint = accent, modifier = Modifier.size(34.dp))
                  }
                }
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text = artistName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = glass.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                  Spacer(Modifier.height(4.dp))
                  Text(
                    text = strings.artistRoleLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = glass.textSecondary,
                  )
                  Spacer(Modifier.height(2.dp))
                  Text(
                    text = "${artistTracks.size} ${strings.songCountLabel}",
                    style = MaterialTheme.typography.bodySmall,
                    color = glass.textMuted,
                  )
                }
                Spacer(Modifier.width(8.dp))
                Column(
                  horizontalAlignment = Alignment.CenterHorizontally,
                  verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                  SonvaConcavePlayPauseButton(
                    playing = false,
                    onClick = {
                      if (artistTracks.isNotEmpty()) {
                        if (onPlayWithSource != null) {
                          onPlayWithSource(artistTracks, 0, QueueSource.ARTIST)
                        } else {
                          onPlayTrack(artistTracks, 0)
                        }
                      }
                    },
                    size = 44.dp,
                    iconSize = 24.dp,
                    accent = accent,
                    testTag = "artist_play_$artistName",
                    contentDescription = strings.playAll,
                  )
                  Box {
                    IconButton(
                      onClick = { showArtistMenu = true },
                      modifier = Modifier
                        .size(48.dp)
                        .testTag("artist_more_$artistName"),
                    ) {
                      Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = artistName,
                        tint = glass.textSecondary,
                      )
                    }
                    CollectionQuickMenu(
                      expanded = showArtistMenu,
                      onDismiss = { showArtistMenu = false },
                      hasTracks = artistTracks.isNotEmpty(),
                      onPlayAll = {
                        if (onPlayWithSource != null) {
                          onPlayWithSource(artistTracks, 0, QueueSource.ARTIST)
                        } else {
                          onPlayTrack(artistTracks, 0)
                        }
                      },
                      onShuffleAll = {
                        if (onShuffleAllWithSource != null) {
                          onShuffleAllWithSource(artistTracks, QueueSource.ARTIST)
                        } else {
                          onShuffleAll(artistTracks)
                        }
                      },
                      onAddToPlaylist = {
                        pendingPlaylistTrackIds = artistTracks.map { it.id }
                      },
                      openLabel = strings.openArtistPage,
                      openIcon = Icons.Rounded.Person,
                      onOpen = { onOpenArtist(artistName) },
                    )
                  }
                }
              }
            }
          }
        }
      }

      else -> {
        // Playlists tab matching original screenshot
        LazyColumn(
          modifier = Modifier
            .fillMaxSize()
            .testTag("playlists_lazy_column"),
          contentPadding = PaddingValues(14.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          if (auraSuggestions.isNotEmpty()) {
            item(key = "aura_playlist_suggestions") {
              AuraPlaylistSuggestionStrip(
                suggestions = auraSuggestions,
                onAcceptSuggestion = onAcceptAuraSuggestion,
                onDismissSuggestion = onDismissAuraSuggestion,
                onOpenAuraProfile = onOpenAuraProfile,
              )
            }
          }

          item {
            GlassCard(
              shape = RoundedCornerShape(22.dp),
              borderColor = accent.copy(alpha = 0.55f),
              onClick = { showCreatePlaylist = true },
              modifier = Modifier
                .fillMaxWidth()
                .testTag("create_playlist_button"),
            ) {
              Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Box(
                  modifier = Modifier
                    .size(58.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(accent.copy(alpha = 0.22f)),
                  contentAlignment = Alignment.Center,
                ) {
                  Icon(
                    Icons.Rounded.Add,
                    contentDescription = strings.createPlaylist,
                    tint = accent,
                    modifier = Modifier.size(30.dp),
                  )
                }
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text = strings.createPlaylist,
                    style = MaterialTheme.typography.titleMedium,
                    color = glass.textPrimary,
                    fontWeight = FontWeight.Bold,
                  )
                  Spacer(Modifier.height(2.dp))
                  Text(
                    text = strings.createPlaylistSubtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = glass.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                }
                Icon(
                  imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                  contentDescription = null,
                  tint = glass.textSecondary,
                )
              }
            }
          }

          item {
            var showRecentMenu by remember { mutableStateOf(false) }
            PlaylistFeatureCard(
              title = strings.recentlyPlayedPlaylist,
              subtitle = strings.smartPlaylistSubtitle,
              count = recentlyPlayedTracks.size,
              coverArtUri = recentlyPlayedTracks.firstOrNull { it.albumArtUri.isNotBlank() }?.albumArtUri,
              fallbackIcon = Icons.Rounded.History,
              testTag = "smart_playlist_recent",
              onOpen = { onOpenPlaylist("smart_recently_played", true) },
              onPlay = {
                if (recentlyPlayedTracks.isNotEmpty()) {
                  if (onPlayWithSource != null) {
                    onPlayWithSource(recentlyPlayedTracks, 0, QueueSource.SMART_PLAYLIST)
                  } else {
                    onPlayTrack(recentlyPlayedTracks, 0)
                  }
                } else {
                  onOpenPlaylist("smart_recently_played", true)
                }
              },
              onMoreClick = { showRecentMenu = true },
              moreMenu = {
                CollectionQuickMenu(
                  expanded = showRecentMenu,
                  onDismiss = { showRecentMenu = false },
                  hasTracks = recentlyPlayedTracks.isNotEmpty(),
                  onPlayAll = {
                    if (onPlayWithSource != null) {
                      onPlayWithSource(recentlyPlayedTracks, 0, QueueSource.SMART_PLAYLIST)
                    } else {
                      onPlayTrack(recentlyPlayedTracks, 0)
                    }
                  },
                  onShuffleAll = {
                    if (onShuffleAllWithSource != null) {
                      onShuffleAllWithSource(recentlyPlayedTracks, QueueSource.SMART_PLAYLIST)
                    } else {
                      onShuffleAll(recentlyPlayedTracks)
                    }
                  },
                  onAddToPlaylist = {
                    pendingPlaylistTrackIds = recentlyPlayedTracks.map { it.id }
                  },
                  openLabel = strings.openPlaylistView,
                  openIcon = Icons.AutoMirrored.Rounded.PlaylistPlay,
                  onOpen = { onOpenPlaylist("smart_recently_played", true) },
                )
              },
            )
          }

          item {
            var showFavMenu by remember { mutableStateOf(false) }
            PlaylistFeatureCard(
              title = strings.favoritesPlaylist,
              subtitle = strings.favPlaylistSubtitle,
              count = favoriteTracks.size,
              coverArtUri = favoriteTracks.firstOrNull { it.albumArtUri.isNotBlank() }?.albumArtUri,
              fallbackIcon = Icons.Rounded.Favorite,
              testTag = "smart_playlist_favorites",
              onOpen = { onOpenPlaylist("smart_favorites", true) },
              onPlay = {
                if (favoriteTracks.isNotEmpty()) {
                  if (onPlayWithSource != null) {
                    onPlayWithSource(favoriteTracks, 0, QueueSource.SMART_PLAYLIST)
                  } else {
                    onPlayTrack(favoriteTracks, 0)
                  }
                } else {
                  onOpenPlaylist("smart_favorites", true)
                }
              },
              onMoreClick = { showFavMenu = true },
              moreMenu = {
                CollectionQuickMenu(
                  expanded = showFavMenu,
                  onDismiss = { showFavMenu = false },
                  hasTracks = favoriteTracks.isNotEmpty(),
                  onPlayAll = {
                    if (onPlayWithSource != null) {
                      onPlayWithSource(favoriteTracks, 0, QueueSource.SMART_PLAYLIST)
                    } else {
                      onPlayTrack(favoriteTracks, 0)
                    }
                  },
                  onShuffleAll = {
                    if (onShuffleAllWithSource != null) {
                      onShuffleAllWithSource(favoriteTracks, QueueSource.SMART_PLAYLIST)
                    } else {
                      onShuffleAll(favoriteTracks)
                    }
                  },
                  onAddToPlaylist = {
                    pendingPlaylistTrackIds = favoriteTracks.map { it.id }
                  },
                  openLabel = strings.openPlaylistView,
                  openIcon = Icons.AutoMirrored.Rounded.PlaylistPlay,
                  onOpen = { onOpenPlaylist("smart_favorites", true) },
                )
              },
            )
          }

          item {
            var showMostMenu by remember { mutableStateOf(false) }
            PlaylistFeatureCard(
              title = strings.mostPlayedPlaylist,
              subtitle = strings.smartPlaylistSubtitle,
              count = mostPlayedTracks.size,
              coverArtUri = mostPlayedTracks.firstOrNull { it.albumArtUri.isNotBlank() }?.albumArtUri,
              fallbackIcon = Icons.Rounded.Whatshot,
              testTag = "smart_playlist_most_played",
              onOpen = { onOpenPlaylist("smart_most_played", true) },
              onPlay = {
                if (mostPlayedTracks.isNotEmpty()) {
                  if (onPlayWithSource != null) {
                    onPlayWithSource(mostPlayedTracks, 0, QueueSource.SMART_PLAYLIST)
                  } else {
                    onPlayTrack(mostPlayedTracks, 0)
                  }
                } else {
                  onOpenPlaylist("smart_most_played", true)
                }
              },
              onMoreClick = { showMostMenu = true },
              moreMenu = {
                CollectionQuickMenu(
                  expanded = showMostMenu,
                  onDismiss = { showMostMenu = false },
                  hasTracks = mostPlayedTracks.isNotEmpty(),
                  onPlayAll = {
                    if (onPlayWithSource != null) {
                      onPlayWithSource(mostPlayedTracks, 0, QueueSource.SMART_PLAYLIST)
                    } else {
                      onPlayTrack(mostPlayedTracks, 0)
                    }
                  },
                  onShuffleAll = {
                    if (onShuffleAllWithSource != null) {
                      onShuffleAllWithSource(mostPlayedTracks, QueueSource.SMART_PLAYLIST)
                    } else {
                      onShuffleAll(mostPlayedTracks)
                    }
                  },
                  onAddToPlaylist = {
                    pendingPlaylistTrackIds = mostPlayedTracks.map { it.id }
                  },
                  openLabel = strings.openPlaylistView,
                  openIcon = Icons.AutoMirrored.Rounded.PlaylistPlay,
                  onOpen = { onOpenPlaylist("smart_most_played", true) },
                )
              },
            )
          }

          items(customPlaylists, key = { it.name }) { playlist ->
            var showPlMenu by remember { mutableStateOf(false) }
            PlaylistFeatureCard(
              title = playlist.name,
              subtitle = null,
              count = playlist.tracks.size,
              coverArtUri = playlist.tracks.firstOrNull { it.albumArtUri.isNotBlank() }?.albumArtUri,
              fallbackIcon = Icons.Rounded.QueueMusic,
              testTag = "custom_playlist_${playlist.name}",
              onOpen = { onOpenPlaylist(playlist.name, false) },
              onPlay = {
                if (playlist.tracks.isNotEmpty()) {
                  if (onPlayWithSource != null) {
                    onPlayWithSource(playlist.tracks, 0, QueueSource.CUSTOM_PLAYLIST)
                  } else {
                    onPlayTrack(playlist.tracks, 0)
                  }
                } else {
                  onOpenPlaylist(playlist.name, false)
                }
              },
              onMoreClick = { showPlMenu = true },
              moreMenu = {
                CollectionQuickMenu(
                  expanded = showPlMenu,
                  onDismiss = { showPlMenu = false },
                  hasTracks = playlist.tracks.isNotEmpty(),
                  onPlayAll = {
                    if (onPlayWithSource != null) {
                      onPlayWithSource(playlist.tracks, 0, QueueSource.CUSTOM_PLAYLIST)
                    } else {
                      onPlayTrack(playlist.tracks, 0)
                    }
                  },
                  onShuffleAll = {
                    if (onShuffleAllWithSource != null) {
                      onShuffleAllWithSource(playlist.tracks, QueueSource.CUSTOM_PLAYLIST)
                    } else {
                      onShuffleAll(playlist.tracks)
                    }
                  },
                  onRename = { renamingPlaylist = playlist.name },
                  onDelete = { onDeletePlaylist(playlist.name) },
                )
              },
            )
          }
        }
      }
    }
  }
}

@Composable
private fun CollectionQuickMenu(
  expanded: Boolean,
  onDismiss: () -> Unit,
  hasTracks: Boolean,
  onPlayAll: () -> Unit,
  onShuffleAll: () -> Unit,
  onAddToPlaylist: (() -> Unit)? = null,
  openLabel: String? = null,
  openIcon: ImageVector? = null,
  onOpen: (() -> Unit)? = null,
  onRename: (() -> Unit)? = null,
  onDelete: (() -> Unit)? = null,
) {
  val strings = LocalSonvaStrings.current
  DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
    if (hasTracks) {
      DropdownMenuItem(
        leadingIcon = { Icon(Icons.Rounded.PlayArrow, contentDescription = null) },
        text = { Text(strings.playAll) },
        onClick = { onDismiss(); onPlayAll() },
        modifier = Modifier.testTag("collection_menu_play_all"),
      )
      DropdownMenuItem(
        leadingIcon = { Icon(Icons.Rounded.Shuffle, contentDescription = null) },
        text = { Text(strings.shuffleAll) },
        onClick = { onDismiss(); onShuffleAll() },
        modifier = Modifier.testTag("collection_menu_shuffle_all"),
      )
      if (onAddToPlaylist != null) {
        DropdownMenuItem(
          leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null) },
          text = { Text(strings.addToPlaylist) },
          onClick = { onDismiss(); onAddToPlaylist() },
          modifier = Modifier.testTag("collection_menu_add_playlist"),
        )
      }
    }
    if (openLabel != null && openIcon != null && onOpen != null) {
      DropdownMenuItem(
        leadingIcon = { Icon(openIcon, contentDescription = null) },
        text = { Text(openLabel) },
        onClick = { onDismiss(); onOpen() },
        modifier = Modifier.testTag("collection_menu_open"),
      )
    }
    if (onRename != null) {
      DropdownMenuItem(
        leadingIcon = { Icon(Icons.Rounded.DriveFileRenameOutline, contentDescription = null) },
        text = { Text(strings.renamePlaylist) },
        onClick = { onDismiss(); onRename() },
        modifier = Modifier.testTag("collection_menu_rename"),
      )
    }
    if (onDelete != null) {
      DropdownMenuItem(
        leadingIcon = { Icon(Icons.Rounded.Delete, contentDescription = null) },
        text = { Text(strings.deletePlaylist) },
        onClick = { onDismiss(); onDelete() },
        modifier = Modifier.testTag("collection_menu_delete"),
      )
    }
  }
}

@Composable
private fun PlaylistFeatureCard(
  title: String,
  subtitle: String?,
  count: Int,
  coverArtUri: String?,
  fallbackIcon: ImageVector,
  testTag: String,
  onOpen: () -> Unit,
  onPlay: () -> Unit,
  onMoreClick: () -> Unit = onOpen,
  moreMenu: (@Composable () -> Unit)? = null,
) {
  val glass = LocalSonvaGlass.current
  val accent = MaterialTheme.colorScheme.primary
  val strings = LocalSonvaStrings.current

  GlassCard(
    shape = RoundedCornerShape(22.dp),
    onClick = onOpen,
    modifier = Modifier
      .fillMaxWidth()
      .testTag(testTag),
  ) {
    Row(
      modifier = Modifier.padding(14.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      if (coverArtUri != null) {
        AlbumArtImage(artUri = coverArtUri, size = 82.dp, cornerRadius = 16.dp)
      } else {
        Box(
          modifier = Modifier
            .size(82.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(accent.copy(alpha = 0.2f)),
          contentAlignment = Alignment.Center,
        ) {
          Icon(fallbackIcon, contentDescription = title, tint = accent, modifier = Modifier.size(34.dp))
        }
      }
      Spacer(Modifier.width(14.dp))
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = title,
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.Bold,
          color = glass.textPrimary,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        if (!subtitle.isNullOrBlank()) {
          Spacer(Modifier.height(3.dp))
          Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = glass.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
        Spacer(Modifier.height(3.dp))
        Text(
          text = "$count ${strings.songCountLabel}",
          style = MaterialTheme.typography.bodySmall,
          color = glass.textMuted,
        )
      }
      Spacer(Modifier.width(8.dp))
      Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        SonvaConcavePlayPauseButton(
          playing = false,
          onClick = onPlay,
          size = 44.dp,
          iconSize = 24.dp,
          accent = accent,
          testTag = "${testTag}_play",
          contentDescription = strings.playAll,
        )
        Box {
          IconButton(
            onClick = onMoreClick,
            modifier = Modifier
              .size(48.dp)
              .testTag("${testTag}_more"),
          ) {
            Icon(Icons.Rounded.MoreVert, contentDescription = title, tint = glass.textSecondary)
          }
          moreMenu?.invoke()
        }
      }
    }
  }
}

@Composable
fun TrackRowCard(
  track: AudioTrack,
  isCurrent: Boolean,
  isPlaying: Boolean,
  onClick: () -> Unit,
  onMoreClick: () -> Unit,
  modifier: Modifier = Modifier,
  isDragged: Boolean = false,
  moreButtonModifier: Modifier = Modifier,
  hasLyrics: Boolean = false,
) {
  val glass = LocalSonvaGlass.current
  val accent = MaterialTheme.colorScheme.primary

  GlassCard(
    shape = RoundedCornerShape(18.dp),
    onClick = onClick,
    fillColor = if (isCurrent) accent.copy(alpha = 0.16f) else glass.cardFill,
    borderColor = when {
      isDragged -> accent.copy(alpha = 0.85f)
      isCurrent -> accent.copy(alpha = 0.75f)
      else -> glass.cardBorder
    },
    modifier = modifier
      .fillMaxWidth()
      .testTag("track_card_${track.id}"),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Box(contentAlignment = Alignment.Center) {
        AlbumArtImage(artUri = track.albumArtUri, size = 54.dp, cornerRadius = 12.dp)
        if (isCurrent) {
          Box(
            modifier = Modifier
              .size(24.dp)
              .clip(CircleShape)
              .background(accent.copy(alpha = 0.90f)),
            contentAlignment = Alignment.Center,
          ) {
            Icon(
              imageVector = if (isPlaying) Icons.Rounded.GraphicEq else Icons.Rounded.MusicNote,
              contentDescription = null,
              tint = Color.White,
              modifier = Modifier.size(15.dp),
            )
          }
        }
      }

      Spacer(Modifier.width(12.dp))

      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = track.displayTitle,
          style = MaterialTheme.typography.titleSmall,
          fontWeight = FontWeight.SemiBold,
          color = if (isCurrent) accent else glass.textPrimary,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(3.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
          Text(
            text = formatDurationMs(track.durationMs),
            style = MaterialTheme.typography.bodySmall,
            color = glass.textMuted,
            maxLines = 1,
            softWrap = false,
          )
          Spacer(Modifier.width(8.dp))
          Text(
            text = track.displayArtist,
            style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Content),
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
          )
          if (hasLyrics) {
            Spacer(Modifier.width(6.dp))
            SonvaLrcBadge(modifier = Modifier.testTag("track_lrc_badge_${track.id}"))
          }
        }
      }

      IconButton(
        onClick = onMoreClick,
        modifier = moreButtonModifier
          .size(44.dp)
          .testTag("track_more_${track.id}"),
      ) {
        Icon(
          Icons.Rounded.MoreVert,
          contentDescription = stringResource(R.string.cd_queue),
          tint = glass.textSecondary,
        )
      }
    }
  }
}

private suspend fun PointerInputScope.detectLibraryLongPressDrag(
  onDragStart: (Offset) -> Boolean,
  onDrag: (deltaY: Float) -> Unit,
  onDragEnd: () -> Unit,
  onDragCancel: () -> Unit,
) {
  awaitEachGesture {
    val down = awaitFirstDown(requireUnconsumed = false)
    val longPress = awaitLongPressOrCancellation(down.id)
    if (longPress != null && onDragStart(longPress.position)) {
      var activePointerId = longPress.id
      var lastPosition = longPress.position
      try {
        while (true) {
          val event = awaitPointerEvent(PointerEventPass.Initial)
          val change = event.changes.firstOrNull { it.id == activePointerId }
            ?: event.changes.firstOrNull { it.pressed }
            ?: break
          if (change.id != activePointerId) {
            activePointerId = change.id
            lastPosition = change.position
          }
          if (!change.pressed) {
            change.consume()
            onDragEnd()
            return@awaitEachGesture
          }
          val deltaY = change.position.y - lastPosition.y
          lastPosition = change.position
          if (deltaY != 0f) {
            change.consume()
            onDrag(deltaY)
          }
        }
        onDragCancel()
      } catch (t: CancellationException) {
        onDragCancel()
        throw t
      }
    }
  }
}

internal data class VisibleTrackLayoutCandidate(
  val key: Any,
  val offset: Int,
  val size: Int,
)

internal fun findMiddleVisibleTrackId(
  visibleItems: List<VisibleTrackLayoutCandidate>,
  viewportStartOffset: Int,
  viewportEndOffset: Int,
  trackIds: Set<String>,
): String? {
  val visibleTrackItems = visibleItems
    .asSequence()
    .filter { item ->
      val id = item.key as? String ?: return@filter false
      if (id !in trackIds || item.size <= 0) return@filter false
      val visibleStart = maxOf(item.offset, viewportStartOffset)
      val visibleEnd = minOf(item.offset + item.size, viewportEndOffset)
      visibleEnd > visibleStart
    }
    .sortedBy { it.offset }
    .toList()
  if (visibleTrackItems.isEmpty()) return null

  val groupTop = visibleTrackItems.minOf { maxOf(it.offset, viewportStartOffset) }
  val groupBottom = visibleTrackItems.maxOf { minOf(it.offset + it.size, viewportEndOffset) }
  val groupCenterY = (groupTop + groupBottom) / 2f

  var bestId: String? = null
  var bestDistance = Float.MAX_VALUE
  for (item in visibleTrackItems) {
    val itemCenterY = item.offset + item.size / 2f
    val distance = kotlin.math.abs(itemCenterY - groupCenterY)
    if (distance <= bestDistance) {
      bestDistance = distance
      bestId = item.key as String
    }
  }
  return bestId
}
