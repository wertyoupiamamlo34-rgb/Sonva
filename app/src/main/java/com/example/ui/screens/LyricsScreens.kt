package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FormatSize
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import kotlinx.coroutines.launch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import coil.compose.SubcomposeAsyncImage
import com.example.R
import com.example.data.aura.AuraVerseRecommendation
import com.example.data.lyrics.LyricsParser
import com.example.data.model.AudioTrack
import com.example.data.model.PlaybackSnapshot
import com.example.data.model.SonvaThemeMode
import com.example.data.model.VerseTrackPreferences
import com.example.ui.components.AlbumArtImage
import com.example.ui.components.GlassAppBar
import com.example.ui.components.GlassCard
import com.example.ui.components.SonvaConcavePlayPauseButton
import com.example.ui.components.formatDurationMs
import com.example.ui.i18n.LocalSonvaStrings
import com.example.ui.theme.LocalSonvaGlass
import com.example.ui.theme.SonvaGlassTokens
import com.example.ui.viewmodel.LyricsUiState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale
import kotlin.math.PI
import kotlin.math.sin

@Immutable
private data class LyricsPalette(
  val artAlpha: Float,
  val washBrush: Brush,
  val outerCardFill: Color,
  val bodyCardFill: Color,
  val bottomBarFill: Color,
  val detailCardFill: Color,
  val cardBorder: Color,
  val pillFill: Color,
  val pillBorder: Color,
  val primaryText: Color,
  val secondaryText: Color,
  val mutedText: Color,
  val trackInactive: Color,
  val menuSurface: Color,
  val floatingPillBg: Color,
  val floatingPillText: Color,
)

private fun resolveLyricsPalette(glass: SonvaGlassTokens): LyricsPalette = when (glass.themeMode) {
  SonvaThemeMode.LIGHT -> LyricsPalette(
    artAlpha = 0.14f,
    washBrush = Brush.verticalGradient(
      colors = listOf(
        Color(0xFFF6F8FC).copy(alpha = 0.72f),
        Color(0xFFEDF2FA).copy(alpha = 0.80f),
        Color(0xFFE7EEF8).copy(alpha = 0.88f),
      )
    ),
    outerCardFill = Color(0xFFFFFFFF).copy(alpha = 0.86f),
    bodyCardFill = Color(0xFFFFFFFF).copy(alpha = 0.94f),
    bottomBarFill = Color(0xFFFFFFFF).copy(alpha = 0.92f),
    detailCardFill = Color(0xFFF3F6FB),
    cardBorder = Color(0xFF0F172A).copy(alpha = 0.10f),
    pillFill = Color(0xFF0F172A).copy(alpha = 0.06f),
    pillBorder = Color(0xFF0F172A).copy(alpha = 0.14f),
    primaryText = Color(0xFF0F172A),
    secondaryText = Color(0xFF475569),
    mutedText = Color(0xFF64748B),
    trackInactive = Color(0xFF0F172A).copy(alpha = 0.14f),
    menuSurface = Color(0xFFFFFFFF),
    floatingPillBg = Color(0xFF0F172A).copy(alpha = 0.90f),
    floatingPillText = Color.White,
  )

  SonvaThemeMode.DARK -> LyricsPalette(
    artAlpha = 0.22f,
    washBrush = Brush.verticalGradient(
      colors = listOf(
        Color.Black.copy(alpha = 0.78f),
        Color.Black.copy(alpha = 0.86f),
        Color.Black.copy(alpha = 0.94f),
      )
    ),
    outerCardFill = Color(0xFF0B0B0D).copy(alpha = 0.86f),
    bodyCardFill = Color(0xFF111115).copy(alpha = 0.92f),
    bottomBarFill = Color(0xFF0E0E12).copy(alpha = 0.94f),
    detailCardFill = Color(0xFF17171B),
    cardBorder = Color.White.copy(alpha = 0.12f),
    pillFill = Color.White.copy(alpha = 0.08f),
    pillBorder = Color.White.copy(alpha = 0.16f),
    primaryText = Color(0xFFF6F8FC),
    secondaryText = Color(0xFFB5C0D2),
    mutedText = Color(0xFF7D899E),
    trackInactive = Color.White.copy(alpha = 0.16f),
    menuSurface = Color(0xFF141418),
    floatingPillBg = Color(0xFF1C1C22).copy(alpha = 0.94f),
    floatingPillText = Color.White,
  )

  SonvaThemeMode.COLORFUL -> LyricsPalette(
    artAlpha = 0.26f,
    washBrush = Brush.verticalGradient(
      colors = listOf(
        Color(0xFF090D16).copy(alpha = 0.28f),
        Color(0xFF0B111E).copy(alpha = 0.36f),
        Color(0xFF070A12).copy(alpha = 0.54f),
      )
    ),
    outerCardFill = Color(0xFF0F1624).copy(alpha = 0.52f),
    bodyCardFill = Color(0xFF121A2B).copy(alpha = 0.62f),
    bottomBarFill = Color(0xFF0E1422).copy(alpha = 0.72f),
    detailCardFill = Color.White.copy(alpha = 0.10f),
    cardBorder = Color.White.copy(alpha = 0.20f),
    pillFill = Color.White.copy(alpha = 0.12f),
    pillBorder = Color.White.copy(alpha = 0.22f),
    primaryText = Color.White,
    secondaryText = Color(0xFFDDE5F4),
    mutedText = Color(0xFFAEBBD1),
    trackInactive = Color.White.copy(alpha = 0.20f),
    menuSurface = Color(0xFF151C2C),
    floatingPillBg = Color(0xFF131A29).copy(alpha = 0.92f),
    floatingPillText = Color.White,
  )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun LyricsScreen(
  track: AudioTrack?,
  playbackState: PlaybackSnapshot,
  lyricsState: LyricsUiState,
  onFetchOnline: (AudioTrack) -> Unit,
  onSeekTo: (Long) -> Unit,
  onOpenEdit: (String) -> Unit,
  onBack: () -> Unit,
  onPlayPause: () -> Unit = {},
  onNext: () -> Unit = {},
  onPrevious: () -> Unit = {},
  persistedPrefs: VerseTrackPreferences? = null,
  onSyncOffsetChange: ((AudioTrack, Long) -> Unit)? = null,
  onFontScaleChange: ((AudioTrack, Int) -> Unit)? = null,
  auraVerseRecommendation: AuraVerseRecommendation? = null,
  onAcceptAuraVerse: (AuraVerseRecommendation) -> Unit = {},
  onDismissAuraVerse: (String) -> Unit = {},
  onVerseAction: ((AudioTrack?, String) -> Unit)? = null,
) {
  val strings = LocalSonvaStrings.current
  val glass = LocalSonvaGlass.current
  val palette = remember(glass) { resolveLyricsPalette(glass) }
  val accent = MaterialTheme.colorScheme.primary
  val context = LocalContext.current
  val clipboard = LocalClipboardManager.current
  val scope = rememberCoroutineScope()
  val snackbarHostState = remember { SnackbarHostState() }

  fun launchExternalIntent(intent: Intent) {
    runCatching {
      context.startActivity(intent)
    }.onFailure {
      scope.launch {
        snackbarHostState.showSnackbar(strings.actionUnavailableMsg)
      }
    }
  }

  val trackKey = remember(
    track?.id,
    track?.uri,
    track?.path,
    track?.title,
    track?.displayName,
    track?.artist,
    track?.durationMs,
  ) {
    VerseTrackPreferences.resolveTrackKey(track)
  }
  val hasExternalPersistence = persistedPrefs != null || onSyncOffsetChange != null || onFontScaleChange != null
  val resolvedPersisted = persistedPrefs ?: remember(
    track?.id,
    lyricsState.trackId,
    lyricsState.syncOffsetMs,
    lyricsState.fontScaleLevel,
  ) {
    if (track != null && lyricsState.trackId == track.id) {
      VerseTrackPreferences(
        syncOffsetMs = lyricsState.syncOffsetMs,
        fontScaleLevel = lyricsState.fontScaleLevel,
      ).normalized()
    } else {
      VerseTrackPreferences()
    }
  }

  var activeTab by remember { mutableIntStateOf(0) } // 0 = Lyrics, 1 = Details
  var showMoreMenu by remember { mutableStateOf(false) }
  var syncOffsetMs by remember(trackKey) { mutableLongStateOf(resolvedPersisted.syncOffsetMs) }
  var fontScaleLevel by remember(trackKey) { mutableIntStateOf(resolvedPersisted.fontScaleLevel) } // 0 = Compact, 1 = Normal, 2 = Large
  var manualScrollPaused by remember(trackKey) { mutableStateOf(false) }
  var copiedToastVisible by remember { mutableStateOf(false) }
  var onlineAttempted by remember(trackKey) { mutableStateOf(false) }

  LaunchedEffect(trackKey, resolvedPersisted.syncOffsetMs, resolvedPersisted.fontScaleLevel, hasExternalPersistence) {
    if (hasExternalPersistence) {
      syncOffsetMs = resolvedPersisted.syncOffsetMs
      fontScaleLevel = resolvedPersisted.fontScaleLevel
    }
  }

  LaunchedEffect(trackKey) {
    if (track != null) {
      onVerseAction?.invoke(track, "opened")
    }
  }

  fun openExternalTranslation(targetTrack: AudioTrack) {
    onVerseAction?.invoke(targetTrack, "translate")
    val allText = lyricsState.lines.joinToString("\n") { it.text }.take(1800)
      .ifBlank { "${targetTrack.displayTitle} ${targetTrack.displayArtist}" }
    val targetLang = if (strings.isArabic) "ar" else "en"
    val url = "https://translate.google.com/?sl=auto&tl=$targetLang&text=${Uri.encode(allText)}"
    launchExternalIntent(
      Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )
  }

  val listState = rememberLazyListState()
  val hasSyncedLines = remember(lyricsState.lines) { lyricsState.lines.any { it.isSynced } }

  val activeLineIdx = remember(
    lyricsState.lines,
    playbackState.positionMs,
    syncOffsetMs,
    track?.id,
    playbackState.currentTrackId,
  ) {
    if (track != null && track.id == playbackState.currentTrackId) {
      LyricsParser.findActiveLineIndex(
        lyricsState.lines,
        (playbackState.positionMs + syncOffsetMs).coerceAtLeast(0L),
      )
    } else -1
  }

  LaunchedEffect(listState.isScrollInProgress, hasSyncedLines) {
    if (listState.isScrollInProgress && hasSyncedLines && activeTab == 0) {
      manualScrollPaused = true
    }
  }

  LaunchedEffect(activeLineIdx, manualScrollPaused, activeTab) {
    if (activeLineIdx >= 0 && activeTab == 0 && !manualScrollPaused) {
      listState.animateScrollToItem((activeLineIdx - 2).coerceAtLeast(0))
    }
  }

  LaunchedEffect(copiedToastVisible) {
    if (copiedToastVisible) {
      delay(1800L)
      copiedToastVisible = false
    }
  }

  val infinite = rememberInfiniteTransition(label = "lyric_wave")
  val wavePhase by infinite.animateFloat(
    initialValue = 0f,
    targetValue = 360f,
    animationSpec = infiniteRepeatable(tween(2200, easing = LinearEasing), RepeatMode.Restart),
    label = "wave",
  )

  val scrollFraction by remember {
    derivedStateOf {
      val total = listState.layoutInfo.totalItemsCount
      if (total <= 1) 0f else (listState.firstVisibleItemIndex.toFloat() / (total - 1).coerceAtLeast(1)).coerceIn(0f, 1f)
    }
  }

  Box(
    modifier = Modifier
      .fillMaxSize()
      .testTag("lyrics_screen_root_${glass.themeMode.wireName}"),
  ) {
    val artModel: Any? = remember(track?.albumArtUri) {
      val clean = track?.albumArtUri?.trim().orEmpty()
      when {
        clean.isEmpty() -> null
        clean.startsWith("/") -> File(clean)
        else -> Uri.parse(clean)
      }
    }
    if (artModel != null) {
      SubcomposeAsyncImage(
        model = artModel,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = Modifier
          .fillMaxSize()
          .alpha(palette.artAlpha)
          .blur(34.dp),
      )
    }
    Box(
      modifier = Modifier
        .fillMaxSize()
        .background(palette.washBrush)
    )

    Column(
      modifier = Modifier
        .fillMaxSize()
        .statusBarsPadding()
        .navigationBarsPadding()
        .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
      // Top Navigation Bar: Back Chevron | Title | 3-dot menu
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        IconButton(
          onClick = onBack,
          modifier = Modifier.size(48.dp).testTag("appbar_back_button"),
        ) {
          Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
            contentDescription = stringResource(R.string.cd_back),
            tint = palette.primaryText,
            modifier = Modifier.size(28.dp),
          )
        }

        Text(
          text = strings.songLyricsTitle,
          style = MaterialTheme.typography.titleLarge,
          fontWeight = FontWeight.Bold,
          color = palette.primaryText,
          textAlign = TextAlign.Center,
          modifier = Modifier.weight(1f),
        )

        Box {
          IconButton(
            onClick = { showMoreMenu = true },
            modifier = Modifier.size(48.dp).testTag("lyrics_more_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.MoreVert,
              contentDescription = strings.editLyrics,
              tint = palette.primaryText,
            )
          }
          DropdownMenu(
            expanded = showMoreMenu,
            onDismissRequest = { showMoreMenu = false },
            containerColor = palette.menuSurface,
          ) {
            if (track != null) {
              DropdownMenuItem(
                text = { Text(strings.editLyrics, color = palette.primaryText) },
                leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null, tint = palette.primaryText) },
                onClick = {
                  showMoreMenu = false
                  onOpenEdit(track.id)
                },
                modifier = Modifier.testTag("lyrics_edit_button"),
              )
              DropdownMenuItem(
                text = { Text(strings.searchOnlineLyrics, color = palette.primaryText) },
                leadingIcon = { Icon(Icons.Rounded.CloudDownload, contentDescription = null, tint = accent) },
                onClick = {
                  showMoreMenu = false
                  onlineAttempted = true
                  onFetchOnline(track)
                },
                modifier = Modifier.testTag("lyrics_refresh_online_btn"),
              )
              DropdownMenuItem(
                text = { Text(strings.searchGoogle, color = palette.primaryText) },
                leadingIcon = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, tint = palette.mutedText) },
                onClick = {
                  showMoreMenu = false
                  onVerseAction?.invoke(track, "search_external")
                  val q = Uri.encode("${track.displayTitle} ${track.displayArtist} lyrics")
                  launchExternalIntent(
                    Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=$q"))
                      .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                  )
                },
              )
              DropdownMenuItem(
                text = { Text(strings.searchGenius, color = palette.primaryText) },
                leadingIcon = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, tint = palette.mutedText) },
                onClick = {
                  showMoreMenu = false
                  onVerseAction?.invoke(track, "search_external")
                  val q = Uri.encode("${track.displayTitle} ${track.displayArtist}")
                  launchExternalIntent(
                    Intent(Intent.ACTION_VIEW, Uri.parse("https://genius.com/search?q=$q"))
                      .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                  )
                },
              )
              DropdownMenuItem(
                text = { Text(strings.translateLyrics, color = palette.primaryText) },
                leadingIcon = { Icon(Icons.Rounded.Translate, contentDescription = null, tint = palette.mutedText) },
                onClick = {
                  showMoreMenu = false
                  openExternalTranslation(track)
                },
                modifier = Modifier.testTag("lyrics_menu_translate_btn"),
              )
            }
          }
        }
      }

      if (track == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
          Text(strings.noTracksFound, color = palette.primaryText)
        }
        return@Column
      }

      // Outer Framed Glass Container
      Surface(
        shape = RoundedCornerShape(26.dp),
        color = palette.outerCardFill,
        border = BorderStroke(1.dp, palette.cardBorder),
        modifier = Modifier
          .fillMaxWidth()
          .weight(1f),
      ) {
        Column(
          modifier = Modifier
            .fillMaxSize()
            .padding(12.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          // Track Artwork + Title + Artist + Duration + [Lyrics | Details] Tabs
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Box {
              AlbumArtImage(
                artUri = track.albumArtUri,
                size = 108.dp,
                cornerRadius = 18.dp,
              )
              Surface(
                shape = RoundedCornerShape(8.dp),
                color = Color.Black.copy(alpha = 0.58f),
                modifier = Modifier
                  .align(Alignment.BottomEnd)
                  .padding(6.dp)
                  .size(24.dp),
              ) {
                Box(contentAlignment = Alignment.Center) {
                  Icon(
                    imageVector = Icons.Rounded.GraphicEq,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(15.dp),
                  )
                }
              }
            }

            Spacer(Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = track.displayTitle,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = palette.primaryText,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
              )
              Spacer(Modifier.height(3.dp))
              Text(
                text = track.displayArtist,
                style = MaterialTheme.typography.titleSmall,
                color = accent,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Spacer(Modifier.height(3.dp))
              Text(
                text = formatDurationMs(track.durationMs),
                style = MaterialTheme.typography.bodySmall,
                color = palette.mutedText,
              )

              Spacer(Modifier.height(10.dp))

              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                LyricsModePillTab(
                  selected = activeTab == 0,
                  icon = Icons.Rounded.ChatBubbleOutline,
                  label = strings.lyrics,
                  accent = accent,
                  palette = palette,
                  testTag = "lyrics_tab_text",
                  onClick = { activeTab = 0 },
                  modifier = Modifier.weight(1f),
                )
                LyricsModePillTab(
                  selected = activeTab == 1,
                  icon = Icons.Rounded.MusicNote,
                  label = strings.lyricsDetailsTab,
                  accent = accent,
                  palette = palette,
                  testTag = "lyrics_tab_details",
                  onClick = { activeTab = 1 },
                  modifier = Modifier.weight(1f),
                )
              }
            }
          }

          // Main Glass Lyrics / Track Info Body
          Surface(
            shape = RoundedCornerShape(22.dp),
            color = palette.bodyCardFill,
            border = BorderStroke(1.dp, palette.cardBorder),
            modifier = Modifier
              .fillMaxWidth()
              .weight(1f),
          ) {
            Box(modifier = Modifier.fillMaxSize()) {
              Canvas(modifier = Modifier.fillMaxSize()) {
                drawCircle(
                  brush = Brush.radialGradient(
                    colors = listOf(
                      accent.copy(alpha = if (glass.isLight) 0.08f else 0.14f),
                      Color.Transparent,
                    ),
                    center = Offset(size.width * 0.5f, size.height * 0.45f),
                    radius = size.maxDimension * 0.45f,
                  )
                )
              }

              if (activeTab == 1) {
                Column(
                  modifier = Modifier
                    .fillMaxSize()
                    .padding(14.dp)
                    .verticalScroll(rememberScrollState()),
                  verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                  DetailInfoCard(strings.artistLabel, track.displayArtist, palette)
                  DetailInfoCard(strings.albumLabel, track.album.ifBlank { "-" }, palette)
                  DetailInfoCard(strings.durationLabel, formatDurationMs(track.durationMs), palette)
                  DetailInfoCard(strings.sizeLabel, "${(track.sizeBytes / (1024.0 * 1024.0)).let { "%.2f".format(it) }} MB", palette)
                  DetailInfoCard(strings.folderLabel, track.path ?: track.uri, palette)
                }
              } else {
                when {
                  lyricsState.isLoading -> {
                    CircularProgressIndicator(
                      color = accent,
                      modifier = Modifier.align(Alignment.Center),
                    )
                  }

                  lyricsState.lines.isEmpty() -> {
                    Column(
                      modifier = Modifier
                        .fillMaxSize()
                        .padding(20.dp),
                      horizontalAlignment = Alignment.CenterHorizontally,
                      verticalArrangement = Arrangement.Center,
                    ) {
                      Text(
                        text = strings.noLyricsFound,
                        style = MaterialTheme.typography.titleMedium,
                        color = palette.primaryText,
                        textAlign = TextAlign.Center,
                      )
                      if (onlineAttempted) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                          text = strings.lyricsNotFoundOnlineMsg,
                          style = MaterialTheme.typography.bodySmall,
                          color = palette.mutedText,
                          textAlign = TextAlign.Center,
                        )
                      }
                      Spacer(Modifier.height(14.dp))
                      Button(
                        onClick = {
                          onlineAttempted = true
                          onFetchOnline(track)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = accent),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.height(48.dp).testTag("fetch_online_lyrics_btn"),
                      ) {
                        Icon(Icons.Rounded.CloudDownload, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(strings.searchOnlineLyrics, fontWeight = FontWeight.Bold)
                      }
                      Spacer(Modifier.height(12.dp))
                      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                          onClick = {
                            onVerseAction?.invoke(track, "search_external")
                            val q = Uri.encode("${track.displayTitle} ${track.displayArtist} lyrics")
                            launchExternalIntent(
                              Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=$q"))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                          },
                          border = BorderStroke(1.dp, palette.pillBorder),
                          modifier = Modifier.height(44.dp).testTag("lyrics_google_btn"),
                        ) {
                          Icon(
                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                            contentDescription = null,
                            tint = palette.primaryText,
                            modifier = Modifier.size(16.dp),
                          )
                          Spacer(Modifier.width(6.dp))
                          Text(strings.searchGoogle, color = palette.primaryText)
                        }
                        OutlinedButton(
                          onClick = { onOpenEdit(track.id) },
                          border = BorderStroke(1.dp, palette.pillBorder),
                          modifier = Modifier.height(44.dp),
                        ) {
                          Text(strings.editLyrics, color = palette.primaryText)
                        }
                      }
                    }
                  }

                  else -> {
                    Column(modifier = Modifier.fillMaxSize()) {
                      // Compact Lyrics Pro Utility Strip (Format badge + Sync Offset + Font size)
                      Row(
                        modifier = Modifier
                          .fillMaxWidth()
                          .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                      ) {
                        Surface(
                          shape = RoundedCornerShape(50),
                          color = accent.copy(alpha = 0.14f),
                          border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
                          modifier = Modifier.testTag("lyrics_format_badge"),
                        ) {
                          Text(
                            text = if (hasSyncedLines) strings.lyricsSyncedBadge else strings.lyricsPlainBadge,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = accent,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                          )
                        }

                        Row(
                          verticalAlignment = Alignment.CenterVertically,
                          horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                          if (hasSyncedLines) {
                            Surface(
                              shape = RoundedCornerShape(50),
                              color = palette.pillFill,
                              border = BorderStroke(1.dp, palette.pillBorder),
                            ) {
                              Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                              ) {
                                IconButton(
                                  onClick = {
                                    val next = (syncOffsetMs - 500L).coerceAtLeast(VerseTrackPreferences.MIN_SYNC_OFFSET_MS)
                                    syncOffsetMs = next
                                    onSyncOffsetChange?.invoke(track, next)
                                  },
                                  modifier = Modifier.size(30.dp).testTag("lyrics_offset_minus_btn"),
                                ) {
                                  Icon(
                                    imageVector = Icons.Rounded.Remove,
                                    contentDescription = "-0.5s",
                                    tint = palette.primaryText,
                                    modifier = Modifier.size(16.dp),
                                  )
                                }
                                Text(
                                  text = formatOffsetSec(syncOffsetMs),
                                  style = MaterialTheme.typography.labelSmall,
                                  fontWeight = FontWeight.Bold,
                                  color = if (syncOffsetMs == 0L) palette.secondaryText else accent,
                                  modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                      syncOffsetMs = VerseTrackPreferences.DEFAULT_SYNC_OFFSET_MS
                                      onSyncOffsetChange?.invoke(track, VerseTrackPreferences.DEFAULT_SYNC_OFFSET_MS)
                                    }
                                    .padding(horizontal = 4.dp, vertical = 2.dp)
                                    .testTag("lyrics_offset_reset_btn"),
                                )
                                IconButton(
                                  onClick = {
                                    val next = (syncOffsetMs + 500L).coerceAtMost(VerseTrackPreferences.MAX_SYNC_OFFSET_MS)
                                    syncOffsetMs = next
                                    onSyncOffsetChange?.invoke(track, next)
                                  },
                                  modifier = Modifier.size(30.dp).testTag("lyrics_offset_plus_btn"),
                                ) {
                                  Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = "+0.5s",
                                    tint = palette.primaryText,
                                    modifier = Modifier.size(16.dp),
                                  )
                                }
                              }
                            }
                          }

                          Surface(
                            shape = RoundedCornerShape(50),
                            color = palette.pillFill,
                            border = BorderStroke(1.dp, palette.pillBorder),
                            onClick = {
                              val next = (fontScaleLevel + 1) % 3
                              fontScaleLevel = next
                              onFontScaleChange?.invoke(track, next)
                            },
                            modifier = Modifier.testTag("lyrics_font_size_btn"),
                          ) {
                            Row(
                              verticalAlignment = Alignment.CenterVertically,
                              modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            ) {
                              Icon(
                                imageVector = Icons.Rounded.FormatSize,
                                contentDescription = null,
                                tint = palette.primaryText,
                                modifier = Modifier.size(15.dp),
                              )
                              Spacer(Modifier.width(4.dp))
                              Text(
                                text = when (fontScaleLevel) {
                                  0 -> "S"
                                  2 -> "L"
                                  else -> "M"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = palette.primaryText,
                              )
                            }
                          }
                        }
                      }

                      if (auraVerseRecommendation != null &&
                        auraVerseRecommendation.targetFontScaleLevel != fontScaleLevel
                      ) {
                        val sizeLabel = when (auraVerseRecommendation.targetFontScaleLevel) {
                          0 -> "S"
                          2 -> "L"
                          else -> "M"
                        }
                        Surface(
                          shape = RoundedCornerShape(14.dp),
                          color = accent.copy(alpha = 0.14f),
                          border = BorderStroke(1.dp, accent.copy(alpha = 0.42f)),
                          modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp)
                            .testTag("verse_aura_tip_pill"),
                        ) {
                          Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                          ) {
                            Icon(
                              imageVector = Icons.Rounded.AutoAwesome,
                              contentDescription = null,
                              tint = accent,
                              modifier = Modifier.size(16.dp),
                            )
                            Text(
                              text = String.format(
                                strings.auraVerseTipFmt,
                                sizeLabel,
                                auraVerseRecommendation.confidencePercent,
                              ),
                              style = MaterialTheme.typography.labelMedium,
                              color = palette.primaryText,
                              modifier = Modifier.weight(1f),
                              maxLines = 2,
                              overflow = TextOverflow.Ellipsis,
                            )
                            TextButton(
                              onClick = {
                                val nextScale = auraVerseRecommendation.targetFontScaleLevel
                                fontScaleLevel = nextScale
                                onFontScaleChange?.invoke(track, nextScale)
                                onAcceptAuraVerse(auraVerseRecommendation)
                              },
                              modifier = Modifier
                                .heightIn(min = 38.dp)
                                .testTag("verse_aura_apply_btn"),
                            ) {
                              Text(strings.auraApplyBtn, fontWeight = FontWeight.Bold, color = accent)
                            }
                            IconButton(
                              onClick = { onDismissAuraVerse(auraVerseRecommendation.key) },
                              modifier = Modifier
                                .size(34.dp)
                                .testTag("verse_aura_dismiss_btn"),
                            ) {
                              Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = strings.auraDismissBtn,
                                tint = palette.mutedText,
                                modifier = Modifier.size(16.dp),
                              )
                            }
                          }
                        }
                      }

                      Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        val activeFontSp = when (fontScaleLevel) {
                          0 -> 18.sp
                          2 -> 24.sp
                          else -> 20.sp
                        }
                        val inactiveFontSp = when (fontScaleLevel) {
                          0 -> 14.sp
                          2 -> 19.sp
                          else -> 16.sp
                        }

                        Row(modifier = Modifier.fillMaxSize()) {
                          LazyColumn(
                            state = listState,
                            modifier = Modifier
                              .weight(1f)
                              .fillMaxHeight(),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 18.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                          ) {
                            itemsIndexed(lyricsState.lines) { idx, line ->
                              val isActive = idx == activeLineIdx
                              if (isActive) {
                                Column(
                                  modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .combinedClickable(
                                      onClick = {
                                        if (line.isSynced) {
                                          manualScrollPaused = false
                                          onSeekTo((line.timeMs - syncOffsetMs).coerceAtLeast(0L))
                                        }
                                      },
                                      onLongClick = {
                                        clipboard.setText(AnnotatedString(line.text))
                                        copiedToastVisible = true
                                      },
                                    )
                                    .padding(vertical = 8.dp),
                                  horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                  Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                  ) {
                                    SyncedLyricSideWave(
                                      accent = accent,
                                      phaseDeg = wavePhase,
                                      playing = playbackState.playing,
                                    )
                                    Text(
                                      text = line.text,
                                      style = MaterialTheme.typography.titleLarge.copy(
                                        fontSize = activeFontSp,
                                        lineHeight = (activeFontSp.value + 7f).sp,
                                      ),
                                      fontWeight = FontWeight.Bold,
                                      color = palette.primaryText,
                                      textAlign = TextAlign.Center,
                                      modifier = Modifier
                                        .weight(1f, fill = false)
                                        .padding(horizontal = 10.dp),
                                    )
                                    SyncedLyricSideWave(
                                      accent = accent,
                                      phaseDeg = wavePhase + 90f,
                                      playing = playbackState.playing,
                                    )
                                  }
                                  Spacer(Modifier.height(10.dp))
                                  Row(
                                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                  ) {
                                    Box(
                                      modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(palette.primaryText.copy(alpha = 0.25f))
                                    )
                                    Box(
                                      modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(accent)
                                    )
                                    Box(
                                      modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(palette.primaryText.copy(alpha = 0.25f))
                                    )
                                  }
                                }
                              } else {
                                Text(
                                  text = line.text,
                                  style = MaterialTheme.typography.bodyLarge.copy(
                                    fontSize = inactiveFontSp,
                                    lineHeight = (inactiveFontSp.value + 7f).sp,
                                  ),
                                  color = palette.secondaryText.copy(alpha = 0.72f),
                                  textAlign = TextAlign.Center,
                                  modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .combinedClickable(
                                      onClick = {
                                        if (line.isSynced) {
                                          manualScrollPaused = false
                                          onSeekTo((line.timeMs - syncOffsetMs).coerceAtLeast(0L))
                                        } else {
                                          clipboard.setText(AnnotatedString(line.text))
                                          copiedToastVisible = true
                                        }
                                      },
                                      onLongClick = {
                                        clipboard.setText(AnnotatedString(line.text))
                                        copiedToastVisible = true
                                      },
                                    )
                                    .padding(vertical = 4.dp, horizontal = 8.dp),
                                )
                              }
                            }
                          }

                          // Vertical right-edge progress/scroll indicator bar
                          Canvas(
                            modifier = Modifier
                              .width(10.dp)
                              .fillMaxHeight()
                              .padding(vertical = 18.dp, horizontal = 3.5.dp),
                          ) {
                            drawRoundRect(
                              color = palette.trackInactive,
                              cornerRadius = CornerRadius(4f, 4f),
                            )
                            val thumbH = (size.height * 0.24f).coerceAtLeast(28f)
                            val thumbY = (size.height - thumbH) * scrollFraction
                            drawRoundRect(
                              color = accent,
                              topLeft = Offset(0f, thumbY),
                              size = Size(size.width, thumbH),
                              cornerRadius = CornerRadius(4f, 4f),
                            )
                          }
                        }

                        // Floating "Resume Sync" button when user scrolls manually
                        androidx.compose.animation.AnimatedVisibility(
                          visible = manualScrollPaused && activeLineIdx >= 0,
                          enter = fadeIn(),
                          exit = fadeOut(),
                          modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 12.dp),
                        ) {
                          Surface(
                            shape = RoundedCornerShape(50),
                            color = palette.floatingPillBg,
                            border = BorderStroke(1.dp, accent.copy(alpha = 0.55f)),
                            onClick = {
                              manualScrollPaused = false
                              scope.launch {
                                listState.animateScrollToItem((activeLineIdx - 2).coerceAtLeast(0))
                              }
                            },
                            modifier = Modifier.testTag("lyrics_resume_sync_btn"),
                          ) {
                            Row(
                              verticalAlignment = Alignment.CenterVertically,
                              modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            ) {
                              Icon(
                                imageVector = Icons.Rounded.MyLocation,
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(16.dp),
                              )
                              Spacer(Modifier.width(6.dp))
                              Text(
                                text = strings.lyricsResumeSync,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = palette.floatingPillText,
                              )
                            }
                          }
                        }

                        // Subtle Copy Confirmation Banner
                        androidx.compose.animation.AnimatedVisibility(
                          visible = copiedToastVisible,
                          enter = fadeIn(),
                          exit = fadeOut(),
                          modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 8.dp),
                        ) {
                          Surface(
                            shape = RoundedCornerShape(50),
                            color = palette.floatingPillBg,
                            border = BorderStroke(1.dp, accent.copy(alpha = 0.5f)),
                          ) {
                            Row(
                              verticalAlignment = Alignment.CenterVertically,
                              modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                            ) {
                              Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(14.dp),
                              )
                              Spacer(Modifier.width(6.dp))
                              Text(
                                text = strings.lyricsCopiedMsg,
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.floatingPillText,
                              )
                            }
                          }
                        }
                      }
                    }
                  }
                }
              }
            }
          }

          // Bottom Glass Playback & Quick Actions Bar
          val isCurrentTrack = track.id == playbackState.currentTrackId
          val durMs = (if (isCurrentTrack && playbackState.durationMs > 0L) playbackState.durationMs else track.durationMs)
            .coerceAtLeast(1L)
          val posMs = if (isCurrentTrack) playbackState.positionMs.coerceIn(0L, durMs) else 0L
          var draggingSlider by remember { mutableStateOf(false) }
          var dragFrac by remember { mutableFloatStateOf(0f) }
          val liveFrac = (posMs.toFloat() / durMs.toFloat()).coerceIn(0f, 1f)
          val shownFrac = if (draggingSlider) dragFrac else liveFrac
          val shownMs = if (draggingSlider) (dragFrac * durMs).toLong() else posMs

          Surface(
            shape = RoundedCornerShape(22.dp),
            color = palette.bottomBarFill,
            border = BorderStroke(1.dp, palette.cardBorder),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(
              modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
              CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Text(
                    text = formatDurationMs(shownMs),
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.secondaryText,
                  )
                  LyricsSlimSeekBar(
                    value = shownFrac,
                    accent = accent,
                    inactiveTrackColor = palette.trackInactive,
                    onValueChange = {
                      draggingSlider = true
                      dragFrac = it
                    },
                    onValueChangeFinished = {
                      draggingSlider = false
                      onSeekTo((dragFrac * durMs).toLong())
                    },
                    modifier = Modifier
                      .weight(1f)
                      .padding(horizontal = 8.dp),
                  )
                  Text(
                    text = formatDurationMs(durMs),
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.secondaryText,
                  )
                }
              }

              Spacer(Modifier.height(6.dp))

              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                // Translate Lyrics Button
                Surface(
                  shape = CircleShape,
                  color = palette.pillFill,
                  border = BorderStroke(1.dp, palette.pillBorder),
                  onClick = { openExternalTranslation(track) },
                  modifier = Modifier.size(48.dp).testTag("lyrics_translate_btn"),
                ) {
                  Box(contentAlignment = Alignment.Center) {
                    Icon(
                      imageVector = Icons.Rounded.Translate,
                      contentDescription = strings.translateLyrics,
                      tint = palette.primaryText,
                      modifier = Modifier.size(20.dp),
                    )
                  }
                }

                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                  Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                  ) {
                    IconButton(
                      onClick = onPrevious,
                      modifier = Modifier.size(48.dp).testTag("lyrics_prev_btn"),
                    ) {
                      Icon(
                        imageVector = Icons.Rounded.SkipPrevious,
                        contentDescription = null,
                        tint = palette.primaryText,
                        modifier = Modifier.size(30.dp),
                      )
                    }

                    SonvaConcavePlayPauseButton(
                      playing = playbackState.playing,
                      onClick = onPlayPause,
                      size = 58.dp,
                      iconSize = 30.dp,
                      accent = accent,
                      testTag = "lyrics_play_pause_btn",
                    )

                    IconButton(
                      onClick = onNext,
                      modifier = Modifier.size(48.dp).testTag("lyrics_next_btn"),
                    ) {
                      Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = null,
                        tint = palette.primaryText,
                        modifier = Modifier.size(30.dp),
                      )
                    }
                  }
                }

                // Share Lyrics Button
                Surface(
                  shape = CircleShape,
                  color = palette.pillFill,
                  border = BorderStroke(1.dp, palette.pillBorder),
                  onClick = {
                    val body = if (lyricsState.lines.isNotEmpty()) {
                      "${track.displayTitle} - ${track.displayArtist}\n\n" +
                        lyricsState.lines.joinToString("\n") { it.text }.take(2000)
                    } else {
                      "${track.displayTitle} - ${track.displayArtist}"
                    }
                    val intent = Intent(Intent.ACTION_SEND).apply {
                      type = "text/plain"
                      putExtra(Intent.EXTRA_TEXT, body)
                    }
                    launchExternalIntent(
                      Intent.createChooser(intent, strings.shareLyrics).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                  },
                  modifier = Modifier.size(48.dp).testTag("lyrics_share_btn"),
                ) {
                  Box(contentAlignment = Alignment.Center) {
                    Icon(
                      imageVector = Icons.Rounded.Share,
                      contentDescription = strings.shareLyrics,
                      tint = palette.primaryText,
                      modifier = Modifier.size(20.dp),
                    )
                  }
                }
              }
            }
          }
        }
      }
    }

    SnackbarHost(
      hostState = snackbarHostState,
      modifier = Modifier
        .align(Alignment.BottomCenter)
        .navigationBarsPadding()
        .padding(bottom = 12.dp),
    )
  }
}

private fun formatOffsetSec(offsetMs: Long): String {
  if (offsetMs == 0L) return "0.0s"
  val sec = offsetMs / 1000.0
  return if (sec > 0) String.format(Locale.US, "+%.1fs", sec) else String.format(Locale.US, "%.1fs", sec)
}

private fun formatLrcTimestampTag(ms: Long): String {
  val safe = ms.coerceAtLeast(0L)
  val totalSec = safe / 1000L
  val min = totalSec / 60L
  val sec = totalSec % 60L
  val centi = (safe % 1000L) / 10L
  return String.format(Locale.US, "[%02d:%02d.%02d]", min, sec, centi)
}

@Composable
private fun LyricsModePillTab(
  selected: Boolean,
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  label: String,
  accent: Color,
  palette: LyricsPalette,
  testTag: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Surface(
    shape = RoundedCornerShape(50),
    color = if (selected) accent.copy(alpha = 0.16f) else palette.pillFill,
    border = BorderStroke(
      width = 1.dp,
      color = if (selected) accent else palette.pillBorder,
    ),
    onClick = onClick,
    modifier = modifier
      .height(38.dp)
      .testTag(testTag),
  ) {
    Row(
      modifier = Modifier
        .fillMaxSize()
        .padding(horizontal = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.Center,
    ) {
      Icon(
        imageVector = icon,
        contentDescription = null,
        tint = if (selected) accent else palette.secondaryText,
        modifier = Modifier.size(16.dp),
      )
      Spacer(Modifier.width(6.dp))
      Text(
        text = label,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        color = if (selected) accent else palette.secondaryText,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

@Composable
private fun SyncedLyricSideWave(
  accent: Color,
  phaseDeg: Float,
  playing: Boolean,
) {
  val baseHeights = listOf(0.28f, 0.55f, 0.82f, 1.0f, 0.72f, 0.45f, 0.25f)
  Canvas(modifier = Modifier.width(34.dp).height(26.dp)) {
    val barCount = baseHeights.size
    val barW = 3.dp.toPx()
    val step = (size.width - barW) / (barCount - 1).coerceAtLeast(1)
    for (i in 0 until barCount) {
      val osc = if (playing) {
        0.55f + 0.45f * ((sin((phaseDeg + i * 48f) * PI / 180.0).toFloat() + 1f) * 0.5f)
      } else {
        1f
      }
      val h = (size.height * baseHeights[i] * osc).coerceAtLeast(4f)
      val y = (size.height - h) * 0.5f
      drawRoundRect(
        color = accent,
        topLeft = Offset(i * step, y),
        size = Size(barW, h),
        cornerRadius = CornerRadius(barW / 2f, barW / 2f),
      )
    }
  }
}

@Composable
private fun DetailInfoCard(
  label: String,
  value: String,
  palette: LyricsPalette,
) {
  GlassCard(
    fillColor = palette.detailCardFill,
    borderColor = palette.cardBorder,
    modifier = Modifier.fillMaxWidth(),
  ) {
    Column(modifier = Modifier.padding(14.dp)) {
      Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
      Spacer(Modifier.height(4.dp))
      Text(value, style = MaterialTheme.typography.bodyLarge, color = palette.primaryText)
    }
  }
}

@Composable
fun EditLyricsScreen(
  track: AudioTrack?,
  initialRawText: String,
  onSave: (AudioTrack, String) -> Unit,
  onClear: (AudioTrack) -> Unit,
  onBack: () -> Unit,
  currentPositionMs: Long = 0L,
) {
  val strings = LocalSonvaStrings.current
  val glass = LocalSonvaGlass.current
  val accent = MaterialTheme.colorScheme.primary
  var fieldValue by remember(track?.id, initialRawText) {
    mutableStateOf(
      TextFieldValue(
        text = initialRawText,
        selection = TextRange(initialRawText.length),
      )
    )
  }
  var showClearConfirm by remember { mutableStateOf(false) }

  val nonEmptyLineCount = remember(fieldValue.text) {
    fieldValue.text.lineSequence().count { it.isNotBlank() }
  }
  val hasSyncedFormat = remember(fieldValue.text) {
    LyricsParser.parseSmart(fieldValue.text).any { it.isSynced }
  }

  if (showClearConfirm && track != null) {
    val dialogContainer = when (glass.themeMode) {
      SonvaThemeMode.LIGHT -> Color(0xFFFFFFFF)
      SonvaThemeMode.DARK -> Color(0xFF141418)
      SonvaThemeMode.COLORFUL -> Color(0xFF141B29)
    }
    AlertDialog(
      onDismissRequest = { showClearConfirm = false },
      containerColor = dialogContainer,
      titleContentColor = glass.textPrimary,
      textContentColor = glass.textSecondary,
      title = { Text(strings.clearLyrics, fontWeight = FontWeight.Bold) },
      text = { Text(track.displayTitle) },
      confirmButton = {
        TextButton(
          onClick = {
            showClearConfirm = false
            onClear(track)
            onBack()
          },
          modifier = Modifier.testTag("confirm_clear_lyrics_btn"),
        ) {
          Text(strings.delete, color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
        }
      },
      dismissButton = {
        TextButton(onClick = { showClearConfirm = false }) {
          Text(strings.cancel, color = glass.textPrimary)
        }
      },
    )
  }

  Column(
    modifier = Modifier
      .fillMaxSize()
      .navigationBarsPadding()
      .imePadding()
      .testTag("edit_lyrics_root_${glass.themeMode.wireName}"),
  ) {
    GlassAppBar(
      title = strings.editLyrics,
      subtitle = track?.displayTitle,
      showBack = true,
      onBackClick = onBack,
      actions = {
        if (track != null) {
          IconButton(
            onClick = { showClearConfirm = true },
            modifier = Modifier.size(48.dp).testTag("edit_lyrics_clear_btn"),
          ) {
            Icon(Icons.Rounded.Delete, contentDescription = strings.clearLyrics, tint = glass.textPrimary)
          }
        }
      },
    )

    if (track == null) {
      Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(strings.noTracksFound, color = glass.textPrimary)
      }
      return
    }

    Column(
      modifier = Modifier
        .weight(1f)
        .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
      // Pro Lyrics Editor Toolbar: Format badge + line count + [mm:ss.xx] timestamp insertion
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Surface(
            shape = RoundedCornerShape(50),
            color = accent.copy(alpha = 0.14f),
            border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
          ) {
            Text(
              text = if (hasSyncedFormat) strings.lyricsSyncedBadge else strings.lyricsPlainBadge,
              style = MaterialTheme.typography.labelSmall,
              fontWeight = FontWeight.SemiBold,
              color = accent,
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            )
          }
          Text(
            text = String.format(Locale.US, strings.lyricsLineCountFmt, nonEmptyLineCount),
            style = MaterialTheme.typography.labelMedium,
            color = glass.textSecondary,
          )
        }

        Surface(
          shape = RoundedCornerShape(50),
          color = glass.pillFill,
          border = BorderStroke(1.dp, glass.cardBorder),
          onClick = {
            val tag = formatLrcTimestampTag(currentPositionMs)
            val txt = fieldValue.text
            val cursor = fieldValue.selection.start.coerceIn(0, txt.length)
            val lineStart = (txt.lastIndexOf('\n', startIndex = (cursor - 1).coerceAtLeast(0)) + 1)
              .coerceIn(0, txt.length)
            val insertion = if (lineStart == 0 && txt.isEmpty()) "$tag " else "$tag "
            val newText = txt.substring(0, lineStart) + insertion + txt.substring(lineStart)
            val nextCursor = (lineStart + insertion.length).coerceAtMost(newText.length)
            fieldValue = TextFieldValue(
              text = newText,
              selection = TextRange(nextCursor),
            )
          },
          modifier = Modifier.testTag("edit_lyrics_insert_ts_btn"),
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
          ) {
            Icon(
              imageVector = Icons.Rounded.Schedule,
              contentDescription = null,
              tint = accent,
              modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
              text = strings.lyricsInsertTimestamp,
              style = MaterialTheme.typography.labelMedium,
              fontWeight = FontWeight.SemiBold,
              color = glass.textPrimary,
            )
          }
        }
      }

      OutlinedTextField(
        value = fieldValue,
        onValueChange = { fieldValue = it },
        label = { Text("[00:12.50] ... / Plain text") },
        colors = OutlinedTextFieldDefaults.colors(
          focusedContainerColor = glass.cardFill,
          unfocusedContainerColor = glass.cardFill,
          focusedTextColor = glass.textPrimary,
          unfocusedTextColor = glass.textPrimary,
          focusedBorderColor = accent,
          unfocusedBorderColor = glass.cardBorder,
        ),
        modifier = Modifier
          .weight(1f)
          .fillMaxWidth()
          .testTag("edit_lyrics_field"),
      )

      Spacer(Modifier.height(14.dp))

      Button(
        onClick = {
          onSave(track, fieldValue.text)
          onBack()
        },
        colors = ButtonDefaults.buttonColors(containerColor = accent),
        modifier = Modifier
          .fillMaxWidth()
          .height(50.dp)
          .testTag("edit_lyrics_save_btn"),
      ) {
        Text(strings.save, fontWeight = FontWeight.Bold)
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LyricsSlimSeekBar(
  value: Float,
  accent: Color,
  inactiveTrackColor: Color,
  onValueChange: (Float) -> Unit,
  onValueChangeFinished: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val interactionSource = remember { MutableInteractionSource() }
  val isDragged by interactionSource.collectIsDraggedAsState()
  val isPressed by interactionSource.collectIsPressedAsState()
  val isInteracting = isDragged || isPressed

  Slider(
    value = value,
    onValueChange = onValueChange,
    onValueChangeFinished = onValueChangeFinished,
    interactionSource = interactionSource,
    colors = SliderDefaults.colors(
      thumbColor = accent,
      activeTrackColor = accent,
      inactiveTrackColor = inactiveTrackColor,
    ),
    thumb = {
      Box(
        modifier = Modifier
          .width(18.dp)
          .height(48.dp),
        contentAlignment = Alignment.Center,
      ) {
        Box(
          modifier = Modifier
            .size(18.dp)
            .testTag("lyrics_seek_thumb"),
          contentAlignment = Alignment.Center,
        ) {
          if (isInteracting) {
            Box(
              modifier = Modifier
                .size(18.dp)
                .clip(CircleShape)
                .background(accent.copy(alpha = 0.28f)),
            )
          }
          Box(
            modifier = Modifier
              .size(if (isInteracting) 12.dp else 10.dp)
              .clip(CircleShape)
              .background(lerp(accent, Color.White, 0.18f))
              .border(0.75.dp, Color.White.copy(alpha = 0.45f), CircleShape),
          )
        }
      }
    },
    track = { sliderState ->
      val rangeSpan = sliderState.valueRange.endInclusive - sliderState.valueRange.start
      val activeFraction = if (rangeSpan > 0f) {
        ((sliderState.value - sliderState.valueRange.start) / rangeSpan).coerceIn(0f, 1f)
      } else 0f

      Canvas(
        modifier = Modifier
          .fillMaxWidth()
          .height(2.8.dp)
          .testTag("lyrics_seek_track"),
      ) {
        val trackH = size.height
        val corner = CornerRadius(trackH / 2f, trackH / 2f)
        drawRoundRect(
          color = inactiveTrackColor,
          topLeft = Offset.Zero,
          size = Size(size.width, trackH),
          cornerRadius = corner,
        )
        val activeW = (size.width * activeFraction).coerceIn(0f, size.width)
        if (activeW > 0f) {
          drawRoundRect(
            brush = Brush.horizontalGradient(
              colors = listOf(
                accent.copy(alpha = 0.80f),
                accent,
                lerp(accent, Color.White, 0.25f),
              ),
              startX = 0f,
              endX = activeW.coerceAtLeast(1f),
            ),
            topLeft = Offset.Zero,
            size = Size(activeW, trackH),
            cornerRadius = corner,
          )
        }
      }
    },
    modifier = modifier
      .heightIn(min = 48.dp)
      .testTag("lyrics_seek_slider"),
  )
}
