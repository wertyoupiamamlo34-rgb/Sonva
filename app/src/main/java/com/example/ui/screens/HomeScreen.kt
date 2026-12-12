package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.aura.AuraHomeInsight
import com.example.data.aura.AuraQuickDestination
import com.example.data.aura.AuraSuggestion
import com.example.data.aura.AuraVideoRecommendation
import com.example.data.model.AmbiguousVideoMatch
import com.example.data.model.AudioTrack
import com.example.data.model.PlaybackSnapshot
import com.example.data.model.PlaylistSummary
import com.example.data.model.QueueSource
import com.example.data.model.SonvaThemeMode
import com.example.data.model.TrackSortOrder
import com.example.data.model.VideoAccessState
import com.example.data.model.VideoItem
import com.example.data.model.VideoSortField
import com.example.data.model.VideoSortSpec
import com.example.data.model.VideoViewMode
import com.example.ui.components.MiniPlayer
import com.example.ui.components.SonvaActionPillShape
import com.example.ui.components.SonvaBrandHeader
import com.example.ui.components.rememberSonvaBevelGlassStyle
import com.example.ui.i18n.LocalSonvaStrings
import com.example.ui.theme.LocalSonvaGlass
import com.example.ui.viewmodel.CustomOrderCommitResult
import com.example.ui.viewmodel.VideoOrderCommitResult

@Composable
fun HomeScreen(
  userName: String,
  allTracks: List<AudioTrack>,
  filteredTracks: List<AudioTrack>,
  artists: List<Pair<String, List<AudioTrack>>>,
  customPlaylists: List<PlaylistSummary>,
  favoriteIds: Set<String>,
  favoriteTracks: List<AudioTrack>,
  mostPlayedTracks: List<AudioTrack>,
  recentlyPlayedTracks: List<AudioTrack>,
  videos: List<VideoItem>,
  audioQuery: String,
  videoQuery: String,
  sortOrder: TrackSortOrder,
  hasMediaPermission: Boolean,
  playbackState: PlaybackSnapshot,
  onGrantPermission: () -> Unit,
  onAudioQueryChange: (String) -> Unit,
  onVideoQueryChange: (String) -> Unit,
  onSortOrderChange: (TrackSortOrder) -> Unit,
  onMoveTrack: (Int, Int) -> Unit = { _, _ -> },
  onPlayQueue: (List<AudioTrack>, Int) -> Unit,
  onShuffleAll: (List<AudioTrack>) -> Unit,
  onPlayNext: (AudioTrack) -> Unit = {},
  onToggleFavorite: (String) -> Unit,
  onCreatePlaylist: (String) -> Unit,
  onRenamePlaylist: (String, String) -> Unit,
  onDeletePlaylist: (String) -> Unit,
  onAddTrackToPlaylist: (String, String) -> Unit,
  onOpenArtist: (String) -> Unit,
  onOpenPlaylist: (String, Boolean) -> Unit,
  onOpenVideo: (VideoItem) -> Unit,
  onOpenFullPlayer: () -> Unit,
  onOpenLyrics: (String) -> Unit,
  onOpenEqualizer: () -> Unit,
  onOpenCutter: (String) -> Unit,
  onOpenSettings: () -> Unit,
  onMiniPlayPause: () -> Unit,
  onMiniNext: () -> Unit,
  onMiniPrevious: () -> Unit,
  reorderHintShown: Boolean = true,
  onMarkReorderHintShown: () -> Unit = {},
  onMoveTrackOptimistically: ((Int, Int) -> List<String>?)? = null,
  onCancelReorder: () -> Unit = {},
  onCommitReorder: (suspend (movedTrackId: String, finalOrderedIds: List<String>) -> CustomOrderCommitResult)? = null,
  onPlayQueueWithSource: ((List<AudioTrack>, Int, QueueSource) -> Unit)? = null,
  onPlayAllFromLibrary: ((List<AudioTrack>, QueueSource) -> Unit)? = null,
  onShuffleAllWithSource: ((List<AudioTrack>, QueueSource) -> Unit)? = null,
  onAddTracksToPlaylist: ((String, List<String>) -> Unit)? = null,
  videoAccessState: VideoAccessState = if (hasMediaPermission) VideoAccessState.FULL else VideoAccessState.DENIED,
  videoViewMode: VideoViewMode = VideoViewMode.LIST,
  videoSortSpec: VideoSortSpec = VideoSortSpec(),
  videoReorderHintShown: Boolean = true,
  videoSelectionMode: Boolean = false,
  selectedVideoUris: Set<String> = emptySet(),
  ambiguousVideoMatches: List<AmbiguousVideoMatch> = emptyList(),
  onGrantVideoPermission: () -> Unit = onGrantPermission,
  onCycleVideoViewMode: () -> Unit = {},
  onSelectVideoSortField: (VideoSortField) -> Unit = {},
  onMarkVideoReorderHintShown: () -> Unit = {},
  onMoveVideoOptimistically: ((Int, Int) -> List<String>?)? = null,
  onCancelVideoReorder: () -> Unit = {},
  onCommitVideoOrder: (suspend (List<String>) -> VideoOrderCommitResult)? = null,
  onEnterVideoSelectionMode: () -> Unit = {},
  onExitVideoSelectionMode: () -> Unit = {},
  onToggleVideoSelection: (String) -> Unit = {},
  onSelectAllVisibleVideos: () -> Unit = {},
  onHideSelectedVideos: () -> Unit = {},
  onExcludeSelectedVideos: () -> Unit = {},
  onOpenHiddenVideos: () -> Unit = {},
  onResolveAmbiguousVideoMatch: (String, String) -> Unit = { _, _ -> },
  auraSuggestions: List<AuraSuggestion> = emptyList(),
  onAcceptAuraSuggestion: (AuraSuggestion) -> Unit = {},
  onDismissAuraSuggestion: (String) -> Unit = {},
  onOpenAuraProfile: () -> Unit = {},
  lyricsAvailableIds: Set<String> = emptySet(),
  auraHomeInsight: AuraHomeInsight? = null,
  auraVideoRecommendations: List<AuraVideoRecommendation> = emptyList(),
  onAcceptAuraVideo: (VideoItem) -> Unit = onOpenVideo,
  onDismissAuraVideo: (String) -> Unit = {},
  onTabVisited: (Int) -> Unit = {},
) {
  val strings = LocalSonvaStrings.current
  val glass = LocalSonvaGlass.current
  val accent = MaterialTheme.colorScheme.primary
  // 0 = Videos, 1 = All Songs, 2 = Artists, 3 = Playlists
  var selectedTopTab by rememberSaveable { mutableIntStateOf(0) }

  LaunchedEffect(selectedTopTab) {
    onTabVisited(selectedTopTab)
  }

  val greetingText = if (userName.isNotBlank()) {
    "${strings.greetingHello}، $userName"
  } else {
    null
  }

  Column(
    modifier = Modifier
      .fillMaxSize()
      .windowInsetsPadding(
        WindowInsets.navigationBars
          .union(WindowInsets.displayCutout)
          .only(WindowInsetsSides.Horizontal)
      )
      .imePadding(),
  ) {
    SonvaBrandHeader(
      subtitle = strings.yourPersonalPlayer,
      greeting = greetingText,
      trailingIcon = Icons.Rounded.Settings,
      trailingContentDescription = stringResource(R.string.cd_settings),
      trailingTestTag = "settings_button",
      onTrailingClick = onOpenSettings,
    )

    // Top 4-Tab Pill Bar (Videos | All Songs | Artists | Playlists)
    val tabs = listOf(
      Triple(0, strings.videos, "tab_videos"),
      Triple(1, strings.allTracks, "tab_all_tracks"),
      Triple(2, strings.artists, "tab_artists"),
      Triple(3, strings.playlists, "tab_playlists"),
    )

    val topBarGlassStyle = rememberSonvaBevelGlassStyle(glass)

    Surface(
      shape = SonvaActionPillShape,
      color = topBarGlassStyle.baseFill,
      border = BorderStroke(1.dp, topBarGlassStyle.borderBrush),
      shadowElevation = 0.dp,
      tonalElevation = 0.dp,
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 14.dp, vertical = 4.dp)
        .clip(SonvaActionPillShape),
    ) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .background(topBarGlassStyle.bevelBrush)
          .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        tabs.forEach { (idx, label, tag) ->
          val selected = selectedTopTab == idx
          Box(
            modifier = Modifier
              .weight(1f)
              .heightIn(min = 42.dp)
              .clip(SonvaActionPillShape)
              .background(if (selected) accent else Color.Transparent)
              .clickable { selectedTopTab = idx }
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

    if (auraHomeInsight?.hasMeaningfulSignal == true) {
      val preferred = auraHomeInsight.preferredDestination
      val topSug = auraHomeInsight.topSuggestion
      Surface(
        shape = RoundedCornerShape(18.dp),
        color = topBarGlassStyle.baseFill,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.42f)),
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 14.dp, vertical = 2.dp)
          .testTag("home_aura_banner"),
      ) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenAuraProfile)
            .padding(horizontal = 12.dp, vertical = 6.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Icon(
            imageVector = Icons.Rounded.AutoAwesome,
            contentDescription = strings.auraHomeBannerTitle,
            tint = accent,
            modifier = Modifier.size(18.dp),
          )
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = strings.auraHomeBannerTitle,
              style = MaterialTheme.typography.labelLarge,
              fontWeight = FontWeight.Bold,
              color = glass.textPrimary,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            if (preferred != null) {
              val destLabel = when (preferred) {
                AuraQuickDestination.VIDEOS -> strings.videos
                AuraQuickDestination.SONGS -> strings.allTracks
                AuraQuickDestination.ARTISTS -> strings.artists
                AuraQuickDestination.PLAYLISTS -> strings.playlists
                AuraQuickDestination.RESONANCE -> strings.equalizer
              }
              Text(
                text = String.format(strings.auraHomeShortcutPrefix, destLabel),
                style = MaterialTheme.typography.bodySmall,
                color = glass.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
          if (preferred != null) {
            val destShortLabel = when (preferred) {
              AuraQuickDestination.VIDEOS -> strings.videos
              AuraQuickDestination.SONGS -> strings.allTracks
              AuraQuickDestination.ARTISTS -> strings.artists
              AuraQuickDestination.PLAYLISTS -> strings.playlists
              AuraQuickDestination.RESONANCE -> "Resonance"
            }
            TextButton(
              onClick = {
                when (preferred) {
                  AuraQuickDestination.VIDEOS -> selectedTopTab = 0
                  AuraQuickDestination.SONGS -> selectedTopTab = 1
                  AuraQuickDestination.ARTISTS -> selectedTopTab = 2
                  AuraQuickDestination.PLAYLISTS -> selectedTopTab = 3
                  AuraQuickDestination.RESONANCE -> onOpenEqualizer()
                }
              },
              modifier = Modifier
                .heightIn(min = 40.dp)
                .testTag("home_aura_shortcut_btn"),
            ) {
              Text(
                text = destShortLabel,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = accent,
                maxLines = 1,
              )
            }
          }
          if (topSug != null) {
            IconButton(
              onClick = { onAcceptAuraSuggestion(topSug) },
              modifier = Modifier
                .size(40.dp)
                .testTag("home_aura_top_apply_btn"),
            ) {
              Icon(
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = strings.auraApplyBtn,
                tint = accent,
                modifier = Modifier.size(20.dp),
              )
            }
            IconButton(
              onClick = { onDismissAuraSuggestion(topSug.key) },
              modifier = Modifier
                .size(40.dp)
                .testTag("home_aura_top_dismiss_btn"),
            ) {
              Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = strings.auraDismissBtn,
                tint = glass.textSecondary,
                modifier = Modifier.size(16.dp),
              )
            }
          }
        }
      }
    }

    // Outer Rounded Glass Frame containing the active tab content
    Surface(
      shape = RoundedCornerShape(28.dp),
      color = when (glass.themeMode) {
        SonvaThemeMode.LIGHT -> Color(0xFFF1F3F7)
        SonvaThemeMode.DARK -> Color(0xFF040405)
        SonvaThemeMode.COLORFUL -> Color(0xFF0A0F1A).copy(alpha = 0.48f)
      },
      border = BorderStroke(1.dp, glass.cardBorder),
      tonalElevation = 0.dp,
      modifier = Modifier
        .weight(1f)
        .fillMaxWidth()
        .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
      if (selectedTopTab == 0) {
        VideosScreen(
          videos = videos,
          query = videoQuery,
          hasPermission = videoAccessState != VideoAccessState.DENIED,
          onGrantPermission = onGrantVideoPermission,
          onQueryChange = onVideoQueryChange,
          onVideoClick = onOpenVideo,
          videoAccessState = videoAccessState,
          viewMode = videoViewMode,
          sortSpec = videoSortSpec,
          reorderHintShown = videoReorderHintShown,
          selectionMode = videoSelectionMode,
          selectedUris = selectedVideoUris,
          ambiguousMatches = ambiguousVideoMatches,
          onCycleViewMode = onCycleVideoViewMode,
          onSelectSortField = onSelectVideoSortField,
          onMarkReorderHintShown = onMarkVideoReorderHintShown,
          onMoveVideoOptimistically = onMoveVideoOptimistically,
          onCancelVideoReorder = onCancelVideoReorder,
          onCommitVideoOrder = onCommitVideoOrder,
          onEnterSelectionMode = onEnterVideoSelectionMode,
          onExitSelectionMode = onExitVideoSelectionMode,
          onToggleVideoSelection = onToggleVideoSelection,
          onSelectAllVideos = onSelectAllVisibleVideos,
          onHideSelectedVideos = onHideSelectedVideos,
          onExcludeSelectedVideos = onExcludeSelectedVideos,
          onOpenHiddenVideos = onOpenHiddenVideos,
          onResolveAmbiguousMatch = onResolveAmbiguousVideoMatch,
          auraVideoRecommendations = auraVideoRecommendations,
          onAcceptAuraVideo = onAcceptAuraVideo,
          onDismissAuraVideo = onDismissAuraVideo,
        )
      } else {
        MusicLibraryScreen(
          tracks = filteredTracks,
          allTracksCount = allTracks.size,
          artists = artists,
          customPlaylists = customPlaylists,
          favoriteIds = favoriteIds,
          favoriteTracks = favoriteTracks,
          lyricsAvailableIds = lyricsAvailableIds,
          mostPlayedTracks = mostPlayedTracks,
          recentlyPlayedTracks = recentlyPlayedTracks,
          currentPlayingTrackId = playbackState.currentTrackId,
          isPlaying = playbackState.playing,
          query = audioQuery,
          sortOrder = sortOrder,
          hasMediaPermission = hasMediaPermission,
          selectedSubTab = selectedTopTab - 1,
          onGrantPermission = onGrantPermission,
          onQueryChange = onAudioQueryChange,
          onSortOrderChange = onSortOrderChange,
          onMoveTrack = onMoveTrack,
          onPlayTrack = onPlayQueue,
          onShuffleAll = onShuffleAll,
          onPlayNext = onPlayNext,
          onToggleFavorite = onToggleFavorite,
          onCreatePlaylist = onCreatePlaylist,
          onRenamePlaylist = onRenamePlaylist,
          onDeletePlaylist = onDeletePlaylist,
          onAddTrackToPlaylist = onAddTrackToPlaylist,
          onOpenArtist = onOpenArtist,
          onOpenPlaylist = onOpenPlaylist,
          onOpenLyrics = onOpenLyrics,
          onOpenEqualizer = onOpenEqualizer,
          onOpenCutter = onOpenCutter,
          reorderHintShown = reorderHintShown,
          onMarkReorderHintShown = onMarkReorderHintShown,
          onMoveTrackOptimistically = onMoveTrackOptimistically,
          onCancelReorder = onCancelReorder,
          onCommitReorder = onCommitReorder,
          onPlayWithSource = onPlayQueueWithSource,
          onPlayAllFromLibrary = onPlayAllFromLibrary,
          onShuffleAllWithSource = onShuffleAllWithSource,
          onAddTracksToPlaylist = onAddTracksToPlaylist,
          auraSuggestions = auraSuggestions,
          onAcceptAuraSuggestion = onAcceptAuraSuggestion,
          onDismissAuraSuggestion = onDismissAuraSuggestion,
          onOpenAuraProfile = onOpenAuraProfile,
        )
      }
    }

    if (playbackState.currentTrack != null) {
      MiniPlayer(
        playbackState = playbackState,
        onOpenPlayer = onOpenFullPlayer,
        onPlayPause = onMiniPlayPause,
        onNext = onMiniNext,
        onPrevious = onMiniPrevious,
        modifier = Modifier
          .padding(horizontal = 8.dp)
          .padding(bottom = 4.dp)
          .navigationBarsPadding(),
      )
    } else {
      Spacer(Modifier.navigationBarsPadding())
    }
  }
}
