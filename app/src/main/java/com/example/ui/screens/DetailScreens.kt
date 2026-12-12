package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Whatshot
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.AudioTrack
import com.example.data.model.PlaybackSnapshot
import com.example.ui.components.AddToPlaylistDialog
import com.example.ui.components.AlbumArtImage
import com.example.ui.components.MiniPlayer
import com.example.ui.components.SongActionsBottomSheet
import com.example.ui.components.SonvaLrcBadge
import com.example.ui.components.SonvaPlayShuffleButtons
import com.example.ui.components.formatDurationMs
import com.example.ui.components.hasLyricsForTrack
import com.example.ui.components.shareAudioTrack
import com.example.ui.i18n.LocalSonvaStrings
import com.example.ui.theme.LocalSonvaGlass

@Composable
fun ArtistDetailScreen(
  artistName: String,
  tracks: List<AudioTrack>,
  favoriteIds: Set<String>,
  customPlaylistNames: List<String>,
  playbackState: PlaybackSnapshot,
  onBack: () -> Unit,
  onPlayQueue: (List<AudioTrack>, Int) -> Unit,
  onShuffleAll: (List<AudioTrack>) -> Unit,
  onToggleFavorite: (String) -> Unit,
  onAddTrackToPlaylist: (String, String) -> Unit,
  onCreatePlaylist: (String) -> Unit,
  onOpenLyrics: (String) -> Unit,
  onOpenEqualizer: () -> Unit,
  onOpenCutter: (String) -> Unit,
  onOpenPlayer: () -> Unit,
  onMiniPlayPause: () -> Unit,
  onMiniNext: () -> Unit,
  onMiniPrevious: () -> Unit,
  onPlayNext: (AudioTrack) -> Unit = {},
  lyricsAvailableIds: Set<String> = emptySet(),
) {
  val strings = LocalSonvaStrings.current
  CollectionDetailContent(
    title = artistName,
    roleSubtitle = strings.artistRoleLabel,
    fallbackIcon = Icons.Rounded.Person,
    tracks = tracks,
    favoriteIds = favoriteIds,
    lyricsAvailableIds = lyricsAvailableIds,
    customPlaylistNames = customPlaylistNames,
    playbackState = playbackState,
    playTestTag = "artist_play_all",
    shuffleTestTag = "artist_shuffle",
    showRemoveTrack = false,
    onBack = onBack,
    onPlayQueue = onPlayQueue,
    onShuffleAll = onShuffleAll,
    onToggleFavorite = onToggleFavorite,
    onAddTrackToPlaylist = onAddTrackToPlaylist,
    onCreatePlaylist = onCreatePlaylist,
    onRemoveFromPlaylist = {},
    onOpenLyrics = onOpenLyrics,
    onOpenEqualizer = onOpenEqualizer,
    onOpenCutter = onOpenCutter,
    onOpenPlayer = onOpenPlayer,
    onMiniPlayPause = onMiniPlayPause,
    onMiniNext = onMiniNext,
    onMiniPrevious = onMiniPrevious,
    onPlayNext = onPlayNext,
  )
}

@Composable
fun PlaylistDetailScreen(
  playlistKeyOrName: String,
  isSmart: Boolean,
  tracks: List<AudioTrack>,
  favoriteIds: Set<String>,
  playbackState: PlaybackSnapshot,
  onBack: () -> Unit,
  onPlayQueue: (List<AudioTrack>, Int) -> Unit,
  onShuffleAll: (List<AudioTrack>) -> Unit,
  onToggleFavorite: (String) -> Unit,
  onRemoveFromPlaylist: (String) -> Unit,
  onOpenLyrics: (String) -> Unit,
  onOpenEqualizer: () -> Unit,
  onOpenCutter: (String) -> Unit,
  onOpenPlayer: () -> Unit,
  onMiniPlayPause: () -> Unit,
  onMiniNext: () -> Unit,
  onMiniPrevious: () -> Unit,
  onPlayNext: (AudioTrack) -> Unit = {},
  customPlaylistNames: List<String> = emptyList(),
  onAddTrackToPlaylist: (String, String) -> Unit = { _, _ -> },
  onCreatePlaylist: (String) -> Unit = {},
  lyricsAvailableIds: Set<String> = emptySet(),
) {
  val strings = LocalSonvaStrings.current

  val displayTitle = when (playlistKeyOrName) {
    "smart_favorites" -> strings.favoritesPlaylist
    "smart_most_played" -> strings.mostPlayedPlaylist
    "smart_recently_played" -> strings.recentlyPlayedPlaylist
    else -> playlistKeyOrName
  }

  val roleSubtitle = when (playlistKeyOrName) {
    "smart_favorites" -> strings.favPlaylistSubtitle
    "smart_most_played", "smart_recently_played" -> strings.smartPlaylistSubtitle
    else -> strings.queueSheetTitle
  }

  val fallbackIcon = when (playlistKeyOrName) {
    "smart_favorites" -> Icons.Rounded.Favorite
    "smart_most_played" -> Icons.Rounded.Whatshot
    "smart_recently_played" -> Icons.Rounded.History
    else -> Icons.AutoMirrored.Rounded.QueueMusic
  }

  CollectionDetailContent(
    title = displayTitle,
    roleSubtitle = roleSubtitle,
    fallbackIcon = fallbackIcon,
    tracks = tracks,
    favoriteIds = favoriteIds,
    lyricsAvailableIds = lyricsAvailableIds,
    customPlaylistNames = customPlaylistNames,
    playbackState = playbackState,
    playTestTag = "playlist_play_all",
    shuffleTestTag = "playlist_shuffle_all",
    showRemoveTrack = !isSmart,
    onBack = onBack,
    onPlayQueue = onPlayQueue,
    onShuffleAll = onShuffleAll,
    onToggleFavorite = onToggleFavorite,
    onAddTrackToPlaylist = onAddTrackToPlaylist,
    onCreatePlaylist = onCreatePlaylist,
    onRemoveFromPlaylist = onRemoveFromPlaylist,
    onOpenLyrics = onOpenLyrics,
    onOpenEqualizer = onOpenEqualizer,
    onOpenCutter = onOpenCutter,
    onOpenPlayer = onOpenPlayer,
    onMiniPlayPause = onMiniPlayPause,
    onMiniNext = onMiniNext,
    onMiniPrevious = onMiniPrevious,
    onPlayNext = onPlayNext,
  )
}

@Composable
private fun CollectionDetailContent(
  title: String,
  roleSubtitle: String,
  fallbackIcon: ImageVector,
  tracks: List<AudioTrack>,
  favoriteIds: Set<String>,
  lyricsAvailableIds: Set<String>,
  customPlaylistNames: List<String>,
  playbackState: PlaybackSnapshot,
  playTestTag: String,
  shuffleTestTag: String,
  showRemoveTrack: Boolean,
  onBack: () -> Unit,
  onPlayQueue: (List<AudioTrack>, Int) -> Unit,
  onShuffleAll: (List<AudioTrack>) -> Unit,
  onToggleFavorite: (String) -> Unit,
  onAddTrackToPlaylist: (String, String) -> Unit,
  onCreatePlaylist: (String) -> Unit,
  onRemoveFromPlaylist: (String) -> Unit,
  onOpenLyrics: (String) -> Unit,
  onOpenEqualizer: () -> Unit,
  onOpenCutter: (String) -> Unit,
  onOpenPlayer: () -> Unit,
  onMiniPlayPause: () -> Unit,
  onMiniNext: () -> Unit,
  onMiniPrevious: () -> Unit,
  onPlayNext: (AudioTrack) -> Unit,
) {
  val strings = LocalSonvaStrings.current
  val glass = LocalSonvaGlass.current
  val accent = MaterialTheme.colorScheme.primary
  val context = LocalContext.current

  var actionTrack by remember { mutableStateOf<AudioTrack?>(null) }
  var addPlaylistTrack by remember { mutableStateOf<AudioTrack?>(null) }
  var showHeroMenu by remember { mutableStateOf(false) }

  actionTrack?.let { selected ->
    SongActionsBottomSheet(
      track = selected,
      isFavorite = favoriteIds.contains(selected.id),
      onDismiss = { actionTrack = null },
      onPlayNow = {
        val idx = tracks.indexOfFirst { it.id == selected.id }.coerceAtLeast(0)
        onPlayQueue(tracks, idx)
      },
      onPlayNext = { onPlayNext(selected) },
      onToggleFavorite = { onToggleFavorite(selected.id) },
      onAddToPlaylist = { addPlaylistTrack = selected },
      onOpenLyrics = { onOpenLyrics(selected.id) },
      onOpenEqualizer = onOpenEqualizer,
      onOpenCutter = { onOpenCutter(selected.id) },
      onShare = { shareAudioTrack(context, selected, strings.shareFailedMsg) },
    )
  }

  addPlaylistTrack?.let { selected ->
    AddToPlaylistDialog(
      playlistNames = customPlaylistNames,
      onDismiss = { addPlaylistTrack = null },
      onSelectPlaylist = { onAddTrackToPlaylist(it, selected.id) },
      onCreateNewPlaylist = { name ->
        onCreatePlaylist(name)
        onAddTrackToPlaylist(name, selected.id)
      },
    )
  }

  val listState = rememberLazyListState()
  val showCollapsedTitle by remember {
    derivedStateOf { listState.firstVisibleItemIndex > 0 }
  }
  val heroArt = remember(tracks) {
    tracks.firstOrNull { it.albumArtUri.isNotBlank() }?.albumArtUri
  }
  val totalDurationMs = remember(tracks) {
    tracks.sumOf { it.durationMs.coerceAtLeast(0L) }
  }

  Column(
    modifier = Modifier
      .fillMaxSize()
      .windowInsetsPadding(
        WindowInsets.navigationBars
          .union(WindowInsets.displayCutout)
          .only(WindowInsetsSides.Horizontal)
      ),
  ) {
    // Minimal YouTube Music-style top bar with back arrow and scroll-revealed title
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .statusBarsPadding()
        .padding(horizontal = 8.dp, vertical = 4.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      IconButton(
        onClick = onBack,
        modifier = Modifier
          .size(48.dp)
          .clip(CircleShape)
          .testTag("appbar_back_button"),
      ) {
        Icon(
          imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
          contentDescription = stringResource(R.string.cd_back),
          tint = glass.textPrimary,
          modifier = Modifier.size(24.dp),
        )
      }

      AnimatedVisibility(
        visible = showCollapsedTitle,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = Modifier.weight(1f),
      ) {
        Text(
          text = title,
          style = MaterialTheme.typography.titleMedium.copy(textDirection = TextDirection.Content),
          fontWeight = FontWeight.Bold,
          color = glass.textPrimary,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.padding(horizontal = 6.dp),
        )
      }
    }

    Box(
      modifier = Modifier
        .weight(1f)
        .fillMaxWidth(),
      contentAlignment = Alignment.TopCenter,
    ) {
      LazyColumn(
        state = listState,
        modifier = Modifier
          .fillMaxHeight()
          .fillMaxWidth()
          .widthIn(max = 720.dp),
        contentPadding = PaddingValues(bottom = 16.dp),
      ) {
        item(key = "detail_hero_header") {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 16.dp, vertical = 8.dp)
              .testTag("detail_hero_header"),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            val artShape = RoundedCornerShape(16.dp)
            if (heroArt != null) {
              AlbumArtImage(
                artUri = heroArt,
                size = 148.dp,
                cornerRadius = 16.dp,
                modifier = Modifier.border(1.dp, glass.cardBorder, artShape),
              )
            } else {
              Box(
                modifier = Modifier
                  .size(148.dp)
                  .clip(artShape)
                  .background(
                    Brush.linearGradient(
                      colors = listOf(
                        accent.copy(alpha = 0.28f),
                        accent.copy(alpha = 0.10f),
                      ),
                    ),
                  )
                  .border(1.dp, glass.cardBorder, artShape),
                contentAlignment = Alignment.Center,
              ) {
                Icon(
                  imageVector = fallbackIcon,
                  contentDescription = title,
                  tint = accent,
                  modifier = Modifier.size(54.dp),
                )
              }
            }

            Spacer(Modifier.width(16.dp))

            Column(
              modifier = Modifier.weight(1f),
              verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              Text(
                text = title,
                style = MaterialTheme.typography.titleLarge.copy(textDirection = TextDirection.Content),
                fontWeight = FontWeight.Bold,
                color = glass.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
              )
              Text(
                text = roleSubtitle,
                style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Content),
                color = glass.textSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
              )
              val countText = if (tracks.isNotEmpty()) {
                "${tracks.size} ${strings.tracksCountLabel} • ${formatDurationMs(totalDurationMs)}"
              } else {
                "${tracks.size} ${strings.tracksCountLabel}"
              }
              Text(
                text = countText,
                style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Content),
                color = glass.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )

              if (tracks.isNotEmpty()) {
                Box {
                  IconButton(
                    onClick = { showHeroMenu = true },
                    modifier = Modifier
                      .size(48.dp)
                      .testTag("detail_hero_more_button"),
                  ) {
                    Icon(
                      imageVector = Icons.Rounded.MoreVert,
                      contentDescription = title,
                      tint = glass.textPrimary,
                      modifier = Modifier.size(22.dp),
                    )
                  }
                  DropdownMenu(
                    expanded = showHeroMenu,
                    onDismissRequest = { showHeroMenu = false },
                  ) {
                    DropdownMenuItem(
                      leadingIcon = { Icon(Icons.Rounded.PlayArrow, contentDescription = null) },
                      text = { Text(strings.playAll) },
                      onClick = {
                        showHeroMenu = false
                        onPlayQueue(tracks, 0)
                      },
                    )
                    DropdownMenuItem(
                      leadingIcon = { Icon(Icons.Rounded.Shuffle, contentDescription = null) },
                      text = { Text(strings.shuffleAll) },
                      onClick = {
                        showHeroMenu = false
                        onShuffleAll(tracks)
                      },
                    )
                  }
                }
              }
            }
          }
        }

        if (tracks.isNotEmpty()) {
          item(key = "detail_actions_row") {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              SonvaPlayShuffleButtons(
                onPlayAll = { onPlayQueue(tracks, 0) },
                onShuffleAll = { onShuffleAll(tracks) },
                playTestTag = playTestTag,
                shuffleTestTag = shuffleTestTag,
              )
            }
          }
        }

        if (tracks.isEmpty()) {
          item(key = "detail_empty_state") {
            Box(
              modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 48.dp),
              contentAlignment = Alignment.Center,
            ) {
              Text(
                text = strings.noTracksFound,
                style = MaterialTheme.typography.bodyLarge,
                color = glass.textSecondary,
              )
            }
          }
        } else {
          itemsIndexed(tracks, key = { _, t -> t.id }) { index, track ->
            DetailTrackRow(
              track = track,
              isCurrent = track.id == playbackState.currentTrackId,
              isPlaying = playbackState.playing,
              showRemove = showRemoveTrack,
              hasLyrics = lyricsAvailableIds.hasLyricsForTrack(track.id),
              onClick = { onPlayQueue(tracks, index) },
              onMoreClick = { actionTrack = track },
              onRemoveClick = { onRemoveFromPlaylist(track.id) },
            )
          }
        }
      }
    }

    if (playbackState.currentTrack != null) {
      MiniPlayer(
        playbackState = playbackState,
        onOpenPlayer = onOpenPlayer,
        onPlayPause = onMiniPlayPause,
        onNext = onMiniNext,
        onPrevious = onMiniPrevious,
        modifier = Modifier
          .padding(horizontal = 12.dp, vertical = 8.dp)
          .navigationBarsPadding(),
      )
    } else {
      Spacer(Modifier.navigationBarsPadding())
    }
  }
}

@Composable
private fun DetailTrackRow(
  track: AudioTrack,
  isCurrent: Boolean,
  isPlaying: Boolean,
  showRemove: Boolean,
  onClick: () -> Unit,
  onMoreClick: () -> Unit,
  onRemoveClick: () -> Unit,
  hasLyrics: Boolean = false,
) {
  val strings = LocalSonvaStrings.current
  val glass = LocalSonvaGlass.current
  val accent = MaterialTheme.colorScheme.primary

  Row(
    modifier = Modifier
      .fillMaxWidth()
      .padding(horizontal = 8.dp, vertical = 2.dp)
      .clip(RoundedCornerShape(14.dp))
      .background(if (isCurrent) accent.copy(alpha = 0.14f) else Color.Transparent)
      .clickable(onClick = onClick)
      .heightIn(min = 64.dp)
      .padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)
      .testTag("track_card_${track.id}"),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Box(contentAlignment = Alignment.Center) {
      AlbumArtImage(artUri = track.albumArtUri, size = 48.dp, cornerRadius = 10.dp)
      if (isCurrent) {
        Box(
          modifier = Modifier
            .size(22.dp)
            .clip(CircleShape)
            .background(accent.copy(alpha = 0.90f)),
          contentAlignment = Alignment.Center,
        ) {
          Icon(
            imageVector = if (isPlaying) Icons.Rounded.GraphicEq else Icons.Rounded.MusicNote,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(14.dp),
          )
        }
      }
    }

    Spacer(Modifier.width(14.dp))

    Column(modifier = Modifier.weight(1f)) {
      Text(
        text = track.displayTitle,
        style = MaterialTheme.typography.titleSmall.copy(textDirection = TextDirection.Content),
        fontWeight = FontWeight.SemiBold,
        color = if (isCurrent) accent else glass.textPrimary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      Spacer(Modifier.height(3.dp))
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
          text = track.displayArtist,
          style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Content),
          color = glass.textSecondary,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f, fill = false),
        )
        if (hasLyrics) {
          Spacer(Modifier.width(6.dp))
          SonvaLrcBadge(modifier = Modifier.testTag("track_lrc_badge_${track.id}"))
        }
        Text(
          text = " • ${formatDurationMs(track.durationMs)}",
          style = MaterialTheme.typography.bodySmall,
          color = glass.textSecondary,
          maxLines = 1,
          softWrap = false,
        )
      }
    }

    if (showRemove) {
      IconButton(
        onClick = onRemoveClick,
        modifier = Modifier
          .size(48.dp)
          .testTag("remove_from_playlist_${track.id}"),
      ) {
        Icon(
          imageVector = Icons.Rounded.DeleteOutline,
          contentDescription = strings.delete,
          tint = glass.textSecondary,
        )
      }
    }

    IconButton(
      onClick = onMoreClick,
      modifier = Modifier
        .size(48.dp)
        .testTag("track_more_${track.id}"),
    ) {
      Icon(
        imageVector = Icons.Rounded.MoreVert,
        contentDescription = stringResource(R.string.cd_queue),
        tint = glass.textSecondary,
      )
    }
  }
}
