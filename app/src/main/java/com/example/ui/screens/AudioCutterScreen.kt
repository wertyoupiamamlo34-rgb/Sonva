package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.TrendingDown
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.example.R
import com.example.data.media.AudioTrimActionMode
import com.example.data.media.AudioTrimResult
import com.example.data.media.AudioTrimmer
import com.example.data.media.WaveformExtractor
import com.example.data.model.AudioTrack
import com.example.data.model.SonvaThemeMode
import com.example.data.preferences.UserPreferencesRepository
import com.example.ui.components.AlbumArtImage
import com.example.ui.components.GlassCard
import com.example.ui.components.findActivity
import com.example.ui.components.formatDurationTenthsMs
import com.example.ui.components.openAppDetailsSettings
import com.example.ui.i18n.LocalSonvaStrings
import com.example.ui.theme.LocalSonvaGlass
import com.example.ui.theme.SonvaGlassTokens
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@Immutable
private data class CutterPalette(
  val cardFill: Color,
  val controlFill: Color,
  val cardBorder: Color,
  val waveformBg: Color,
  val waveformInactiveBar: Color,
  val bubbleBg: Color,
  val bubbleText: Color,
  val sheetBg: Color,
  val playheadColor: Color,
  val primaryText: Color,
  val secondaryText: Color,
)

private fun resolveCutterPalette(glass: SonvaGlassTokens): CutterPalette = when (glass.themeMode) {
  SonvaThemeMode.LIGHT -> CutterPalette(
    cardFill = Color(0xFFFFFFFF).copy(alpha = 0.88f),
    controlFill = Color(0xFFFFFFFF).copy(alpha = 0.94f),
    cardBorder = Color(0xFF0F172A).copy(alpha = 0.11f),
    waveformBg = Color(0xFFE7ECF5),
    waveformInactiveBar = Color(0xFF0F172A).copy(alpha = 0.22f),
    bubbleBg = Color(0xFF0F172A).copy(alpha = 0.88f),
    bubbleText = Color.White,
    sheetBg = Color(0xFFFDFEFF),
    playheadColor = Color(0xFF0F172A),
    primaryText = Color(0xFF0F172A),
    secondaryText = Color(0xFF475569),
  )

  SonvaThemeMode.DARK -> CutterPalette(
    cardFill = Color(0xFF0B0B0D),
    controlFill = Color(0xFF151518),
    cardBorder = Color.White.copy(alpha = 0.12f),
    waveformBg = Color(0xFF111216),
    waveformInactiveBar = Color.White.copy(alpha = 0.22f),
    bubbleBg = Color.Black.copy(alpha = 0.86f),
    bubbleText = Color.White,
    sheetBg = Color(0xFF0B0B0D),
    playheadColor = Color.White,
    primaryText = Color(0xFFF6F8FC),
    secondaryText = Color(0xFFB5C0D2),
  )

  SonvaThemeMode.COLORFUL -> CutterPalette(
    cardFill = Color(0xFF101725).copy(alpha = 0.56f),
    controlFill = Color(0xFF131D30).copy(alpha = 0.68f),
    cardBorder = Color.White.copy(alpha = 0.22f),
    waveformBg = Color(0xFF0C1422).copy(alpha = 0.70f),
    waveformInactiveBar = Color.White.copy(alpha = 0.26f),
    bubbleBg = Color(0xFF0A101B).copy(alpha = 0.86f),
    bubbleText = Color.White,
    sheetBg = Color(0xFF141B29),
    playheadColor = Color.White,
    primaryText = Color.White,
    secondaryText = Color(0xFFDDE5F4),
  )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioCutterScreen(
  track: AudioTrack?,
  onBack: () -> Unit,
) {
  val context = LocalContext.current
  val strings = LocalSonvaStrings.current
  val glass = LocalSonvaGlass.current
  val palette = remember(glass) { resolveCutterPalette(glass) }
  val accent = MaterialTheme.colorScheme.primary
  val onAccent = MaterialTheme.colorScheme.onPrimary
  val scope = rememberCoroutineScope()
  val prefs = remember { UserPreferencesRepository.getInstance(context) }

  if (track == null) {
    Column(
      modifier = Modifier
        .fillMaxSize()
        .statusBarsPadding()
        .navigationBarsPadding()
        .testTag("cutter_screen_root_${glass.themeMode.wireName}"),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        IconButton(onClick = onBack, modifier = Modifier.size(48.dp).testTag("appbar_back_button")) {
          Icon(
            Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
            contentDescription = stringResource(R.string.cd_back),
            tint = palette.primaryText,
            modifier = Modifier.size(28.dp),
          )
        }
        Text(strings.cutterTitle, style = MaterialTheme.typography.titleLarge, color = palette.primaryText)
      }
      Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(strings.noTracksFound, color = palette.primaryText)
      }
    }
    return
  }

  val totalMs = track.durationMs.coerceAtLeast(1000L)
  var peaks by remember(track.id) { mutableStateOf<List<Float>>(emptyList()) }
  var loadingWaveform by remember(track.id) { mutableStateOf(true) }

  var startMs by remember(track.id) { mutableLongStateOf(0L) }
  var endMs by remember(track.id) { mutableLongStateOf(totalMs) }
  var previewing by remember { mutableStateOf(false) }
  var previewCursorMs by remember { mutableLongStateOf(0L) }

  var loopEnabled by remember(track.id) { mutableStateOf(false) }
  var fadeInEnabled by remember(track.id) { mutableStateOf(false) }
  var fadeOutEnabled by remember(track.id) { mutableStateOf(false) }
  var zoomFactor by remember(track.id) { mutableIntStateOf(1) }

  var clipTitle by remember(track.id) { mutableStateOf("${track.displayTitle} (Clip)") }
  var isSaving by remember { mutableStateOf(false) }
  var statusMessage by remember { mutableStateOf<String?>(null) }
  var exportErrorMessage by remember(track.id) { mutableStateOf<String?>(null) }
  var pendingTrimMode by remember(track.id) { mutableStateOf<AudioTrimActionMode?>(null) }
  var showWriteSettingsDialog by remember { mutableStateOf(false) }
  var showExportSheet by remember { mutableStateOf(false) }
  var showStoragePermSettingsDialog by remember { mutableStateOf(false) }

  val fadeInMs = if (fadeInEnabled) 1500L else 0L
  val fadeOutMs = if (fadeOutEnabled) 2000L else 0L

  // Compute zoomed window bounds centered around current selection midpoint
  val windowSpanMs = (totalMs / zoomFactor.coerceAtLeast(1)).coerceAtLeast(min(totalMs, 2000L))
  val selectionMidMs = (startMs + endMs) / 2L
  val windowStartMs = if (zoomFactor <= 1 || windowSpanMs >= totalMs) {
    0L
  } else {
    (selectionMidMs - windowSpanMs / 2L).coerceIn(0L, totalMs - windowSpanMs)
  }
  val windowEndMs = (windowStartMs + windowSpanMs).coerceAtMost(totalMs)
  val visibleSpanMs = (windowEndMs - windowStartMs).coerceAtLeast(1L)

  LaunchedEffect(track.id) {
    loadingWaveform = true
    val cached = prefs.getCachedWaveform(track.sourceForPlayback)
    if (cached != null) {
      peaks = cached
      loadingWaveform = false
    } else {
      val extracted = WaveformExtractor.extractPeaks(
        context = context,
        source = track.sourceForPlayback,
        durationMs = totalMs,
        targetBins = 128,
      )
      peaks = extracted
      prefs.saveCachedWaveform(track.sourceForPlayback, extracted)
      loadingWaveform = false
    }
  }

  DisposableEffect(Unit) {
    onDispose {
      AudioTrimmer.stopPreview()
    }
  }

  if (showWriteSettingsDialog) {
    AlertDialog(
      onDismissRequest = { showWriteSettingsDialog = false },
      containerColor = palette.sheetBg,
      titleContentColor = palette.primaryText,
      textContentColor = palette.secondaryText,
      title = { Text(strings.audioCutter, fontWeight = FontWeight.Bold) },
      text = { Text(strings.writeSettingsNeeded) },
      confirmButton = {
        TextButton(onClick = {
          showWriteSettingsDialog = false
          runCatching {
            context.startActivity(AudioTrimmer.buildWriteSettingsIntent(context))
          }.onFailure {
            statusMessage = strings.actionUnavailableMsg
          }
        }) {
          Text(strings.openSettings, color = accent, fontWeight = FontWeight.Bold)
        }
      },
      dismissButton = {
        TextButton(onClick = { showWriteSettingsDialog = false }) {
          Text(strings.cancel, color = palette.primaryText)
        }
      },
    )
  }

  if (showStoragePermSettingsDialog) {
    AlertDialog(
      onDismissRequest = { showStoragePermSettingsDialog = false },
      containerColor = palette.sheetBg,
      titleContentColor = palette.primaryText,
      textContentColor = palette.secondaryText,
      title = { Text(strings.permissionNeededTitle, fontWeight = FontWeight.Bold) },
      text = { Text(strings.openAppSettingsHint) },
      confirmButton = {
        TextButton(onClick = {
          showStoragePermSettingsDialog = false
          context.openAppDetailsSettings(strings.actionUnavailableMsg)
        }) {
          Text(strings.openSettings, color = accent, fontWeight = FontWeight.Bold)
        }
      },
      dismissButton = {
        TextButton(onClick = { showStoragePermSettingsDialog = false }) {
          Text(strings.cancel, color = palette.primaryText)
        }
      },
    )
  }

  fun executeTrim(mode: AudioTrimActionMode) {
    if (isSaving) return
    AudioTrimmer.stopPreview()
    previewing = false
    isSaving = true
    statusMessage = null
    exportErrorMessage = null
    scope.launch {
      val result = AudioTrimmer.trimAndSave(
        context = context,
        track = track,
        startMs = startMs,
        endMs = endMs,
        clipTitle = clipTitle,
        mode = mode,
        fadeInMs = fadeInMs,
        fadeOutMs = fadeOutMs,
      )
      isSaving = false
      when (result) {
        is AudioTrimResult.Success -> {
          showExportSheet = false
          exportErrorMessage = null
          if (result.requiresWriteSettingsPermission) {
            showWriteSettingsDialog = true
            statusMessage = strings.clipSavedSuccess
          } else if (result.assignedAsSystemTone) {
            statusMessage = strings.systemToneUpdated
          } else {
            statusMessage = "${strings.clipSavedSuccess} (${result.displayPath})"
          }
        }
        is AudioTrimResult.Error -> {
          exportErrorMessage = result.message
          statusMessage = result.message
        }
      }
    }
  }

  val writePermissionLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.RequestPermission()
  ) { granted ->
    val queuedMode = pendingTrimMode
    pendingTrimMode = null
    if (queuedMode != null) {
      if (granted || queuedMode == AudioTrimActionMode.SAVE) {
        executeTrim(queuedMode)
      } else {
        val act = context.findActivity()
        val permanentlyDenied = act != null && !ActivityCompat.shouldShowRequestPermissionRationale(
          act,
          Manifest.permission.WRITE_EXTERNAL_STORAGE,
        )
        if (permanentlyDenied) {
          showStoragePermSettingsDialog = true
        } else {
          statusMessage = strings.permissionNeededBody
        }
      }
    }
  }

  fun triggerTrim(mode: AudioTrimActionMode) {
    if (isSaving) return
    if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
      ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
      PackageManager.PERMISSION_GRANTED
    ) {
      pendingTrimMode = mode
      writePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
      return
    }
    executeTrim(mode)
  }

  if (showExportSheet) {
    ModalBottomSheet(
      onDismissRequest = { if (!isSaving) showExportSheet = false },
      containerColor = palette.sheetBg,
      contentColor = palette.primaryText,
      shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .navigationBarsPadding()
          .imePadding()
          .verticalScroll(rememberScrollState())
          .padding(horizontal = 20.dp)
          .padding(bottom = 26.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Text(
          text = strings.saveClip,
          style = MaterialTheme.typography.titleLarge,
          fontWeight = FontWeight.Bold,
          color = palette.primaryText,
        )

        OutlinedTextField(
          value = clipTitle,
          onValueChange = { clipTitle = it },
          singleLine = true,
          label = { Text(strings.saveClip) },
          colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = palette.controlFill,
            unfocusedContainerColor = palette.controlFill,
            focusedTextColor = palette.primaryText,
            unfocusedTextColor = palette.primaryText,
            focusedBorderColor = accent,
            unfocusedBorderColor = palette.cardBorder,
          ),
          modifier = Modifier.fillMaxWidth().testTag("cutter_clip_title_input"),
        )

        if (!exportErrorMessage.isNullOrBlank()) {
          Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.error.copy(alpha = 0.14f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f)),
            modifier = Modifier.fillMaxWidth().testTag("cutter_export_error_banner"),
          ) {
            Text(
              text = exportErrorMessage.orEmpty(),
              color = MaterialTheme.colorScheme.error,
              style = MaterialTheme.typography.bodySmall,
              modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            )
          }
        }

        if (isSaving) {
          Box(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = accent)
          }
        }

        CutterExportButton(
          icon = Icons.Rounded.Save,
          label = strings.saveClip,
          enabled = !isSaving,
          palette = palette,
          testTag = "cutter_save_btn",
          onClick = { triggerTrim(AudioTrimActionMode.SAVE) },
        )
        CutterExportButton(
          icon = Icons.Rounded.PhoneAndroid,
          label = strings.setAsRingtone,
          enabled = !isSaving,
          palette = palette,
          testTag = "cutter_ringtone_btn",
          onClick = { triggerTrim(AudioTrimActionMode.RINGTONE) },
        )
        CutterExportButton(
          icon = Icons.Rounded.NotificationsActive,
          label = strings.setAsNotification,
          enabled = !isSaving,
          palette = palette,
          testTag = "cutter_notification_btn",
          onClick = { triggerTrim(AudioTrimActionMode.NOTIFICATION) },
        )
        CutterExportButton(
          icon = Icons.Rounded.Alarm,
          label = strings.setAsAlarm,
          enabled = !isSaving,
          palette = palette,
          testTag = "cutter_alarm_btn",
          onClick = { triggerTrim(AudioTrimActionMode.ALARM) },
        )
      }
    }
  }

  Column(
    modifier = Modifier
      .fillMaxSize()
      .statusBarsPadding()
      .navigationBarsPadding()
      .padding(horizontal = 16.dp, vertical = 10.dp)
      .testTag("cutter_screen_root_${glass.themeMode.wireName}"),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    // Unified Header
    Box(modifier = Modifier.fillMaxWidth()) {
      IconButton(
        onClick = onBack,
        modifier = Modifier
          .align(Alignment.CenterStart)
          .size(48.dp)
          .testTag("appbar_back_button"),
      ) {
        Icon(
          Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
          contentDescription = stringResource(R.string.cd_back),
          tint = palette.primaryText,
          modifier = Modifier.size(28.dp),
        )
      }
      Text(
        text = strings.cutterTitle,
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold,
        color = palette.primaryText,
        modifier = Modifier.align(Alignment.Center),
      )
      Surface(
        shape = RoundedCornerShape(50),
        color = palette.controlFill,
        border = BorderStroke(1.dp, if (zoomFactor > 1) accent else palette.cardBorder),
        onClick = { zoomFactor = when (zoomFactor) { 1 -> 2; 2 -> 4; else -> 1 } },
        modifier = Modifier
          .align(Alignment.CenterEnd)
          .testTag("cutter_zoom_btn"),
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
          Icon(
            imageVector = Icons.Rounded.ZoomIn,
            contentDescription = strings.cutterZoomLabel,
            tint = if (zoomFactor > 1) accent else palette.primaryText,
            modifier = Modifier.size(16.dp),
          )
          Spacer(Modifier.width(4.dp))
          Text(
            text = "${zoomFactor}x",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = if (zoomFactor > 1) accent else palette.primaryText,
          )
        }
      }
    }

    Spacer(Modifier.height(8.dp))

    Text(
      text = track.displayTitle,
      style = MaterialTheme.typography.titleMedium,
      fontWeight = FontWeight.Bold,
      color = palette.primaryText,
      textAlign = TextAlign.Center,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
    )
    Spacer(Modifier.height(2.dp))
    Text(
      text = track.displayArtist,
      style = MaterialTheme.typography.bodyMedium,
      color = accent,
      fontWeight = FontWeight.SemiBold,
      textAlign = TextAlign.Center,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
    )

    Spacer(Modifier.height(12.dp))

    // Center 3-Mode Glass Artwork Card
    Surface(
      shape = RoundedCornerShape(22.dp),
      color = palette.cardFill,
      border = BorderStroke(1.dp, palette.cardBorder),
      modifier = Modifier
        .fillMaxWidth()
        .weight(1f, fill = true)
        .heightIn(min = 84.dp),
    ) {
      Box(modifier = Modifier.fillMaxSize().padding(8.dp), contentAlignment = Alignment.Center) {
        if (track.albumArtUri.isNotBlank()) {
          AlbumArtImage(
            artUri = track.albumArtUri,
            size = 180.dp,
            cornerRadius = 20.dp,
          )
        } else {
          Icon(
            imageVector = Icons.Rounded.GraphicEq,
            contentDescription = null,
            tint = accent.copy(alpha = 0.75f),
            modifier = Modifier.size(64.dp),
          )
        }
      }
    }

    if (!statusMessage.isNullOrBlank()) {
      Spacer(Modifier.height(8.dp))
      GlassCard(fillColor = accent.copy(alpha = 0.18f), borderColor = accent, modifier = Modifier.fillMaxWidth()) {
        Text(
          text = statusMessage.orEmpty(),
          color = palette.primaryText,
          style = MaterialTheme.typography.bodySmall,
          modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        )
      }
    }

    Spacer(Modifier.height(10.dp))

    // Selection Timestamp Summary Row
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text = "${strings.selectedDurationLabel} ${formatDurationTenthsMs(endMs - startMs)}",
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Bold,
        color = accent,
        modifier = Modifier.testTag("cutter_selected_duration"),
      )
      Text(
        text = "${formatDurationTenthsMs(startMs)} - ${formatDurationTenthsMs(endMs)}",
        style = MaterialTheme.typography.labelMedium,
        color = palette.secondaryText,
      )
    }

    Spacer(Modifier.height(6.dp))

    // Accent-Harmonized PCM Waveform Strip with Zoom & Dual Handle Bubbles
    BoxWithConstraints(
      modifier = Modifier
        .fillMaxWidth()
        .height(98.dp)
        .clip(RoundedCornerShape(16.dp))
        .background(palette.waveformBg)
        .testTag("cutter_range_slider"),
    ) {
      val widthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
      val startFrac = ((startMs - windowStartMs).toFloat() / visibleSpanMs.toFloat()).coerceIn(0f, 1f)
      val endFrac = ((endMs - windowStartMs).toFloat() / visibleSpanMs.toFloat()).coerceIn(0f, 1f)
      val cursorFrac = ((previewCursorMs - windowStartMs).toFloat() / visibleSpanMs.toFloat()).coerceIn(0f, 1f)

      if (loadingWaveform) {
        CircularProgressIndicator(color = accent, modifier = Modifier.align(Alignment.Center))
      } else {
        var draggingStart by remember { mutableStateOf(true) }

        Canvas(
          modifier = Modifier
            .fillMaxSize()
            .pointerInput(totalMs, windowStartMs, visibleSpanMs) {
              detectDragGestures(
                onDragStart = { down ->
                  val frac = (down.x / size.width.toFloat()).coerceIn(0f, 1f)
                  val curStartFrac = (startMs - windowStartMs).toFloat() / visibleSpanMs.toFloat()
                  val curEndFrac = (endMs - windowStartMs).toFloat() / visibleSpanMs.toFloat()
                  draggingStart = abs(frac - curStartFrac) <= abs(frac - curEndFrac)
                },
                onDrag = { change, _ ->
                  change.consume()
                  val frac = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                  val ms = (windowStartMs + (frac * visibleSpanMs)).toLong()
                  if (draggingStart) {
                    startMs = min(ms, endMs - 1000L).coerceAtLeast(0L)
                  } else {
                    endMs = max(ms, startMs + 1000L).coerceAtMost(totalMs)
                  }
                },
              )
            },
        ) {
          val count = peaks.size.coerceAtLeast(1)
          val startPeakIdx = ((windowStartMs.toFloat() / totalMs.toFloat()) * count).toInt().coerceIn(0, count - 1)
          val endPeakIdx = ((windowEndMs.toFloat() / totalMs.toFloat()) * count).toInt().coerceIn(startPeakIdx + 1, count)
          val visibleCount = (endPeakIdx - startPeakIdx).coerceAtLeast(1)
          val gap = 2.2f
          val barW = ((size.width - (visibleCount - 1) * gap) / visibleCount).coerceAtLeast(1.8f)

          for (idx in 0 until visibleCount) {
            val peakIdx = (startPeakIdx + idx).coerceIn(0, count - 1)
            val barTimeMs = (peakIdx.toFloat() / count.toFloat()) * totalMs.toFloat()
            val inside = barTimeMs >= startMs.toFloat() && barTimeMs <= endMs.toFloat()
            val amp = peaks[peakIdx].coerceIn(0.14f, 1f)
            val barH = size.height * 0.80f * amp
            val x = idx * (barW + gap)
            val y = (size.height - barH) / 2f
            drawRoundRect(
              color = if (inside) accent.copy(alpha = 0.88f) else palette.waveformInactiveBar,
              topLeft = Offset(x, y),
              size = Size(barW, barH),
              cornerRadius = CornerRadius(2f, 2f),
            )
          }

          val sx = (startFrac * size.width).coerceIn(6f, size.width - 6f)
          val ex = (endFrac * size.width).coerceIn(6f, size.width - 6f)

          // Shaded selection highlight & optional Fade-In/Out ramps
          if (ex > sx) {
            drawRect(
              color = accent.copy(alpha = 0.10f),
              topLeft = Offset(sx, 0f),
              size = Size(ex - sx, size.height),
            )
            if (fadeInEnabled) {
              val fadeW = ((fadeInMs.toFloat() / visibleSpanMs.toFloat()) * size.width).coerceIn(12f, ex - sx)
              val path = Path().apply {
                moveTo(sx, 0f)
                lineTo(sx + fadeW, 0f)
                lineTo(sx, size.height)
                close()
              }
              drawPath(path, color = palette.waveformBg.copy(alpha = 0.62f))
            }
            if (fadeOutEnabled) {
              val fadeW = ((fadeOutMs.toFloat() / visibleSpanMs.toFloat()) * size.width).coerceIn(12f, ex - sx)
              val path = Path().apply {
                moveTo(ex, 0f)
                lineTo(ex - fadeW, 0f)
                lineTo(ex, size.height)
                close()
              }
              drawPath(path, color = palette.waveformBg.copy(alpha = 0.62f))
            }
          }

          drawLine(accent, Offset(sx, 0f), Offset(sx, size.height), strokeWidth = 5f)
          drawLine(accent, Offset(ex, 0f), Offset(ex, size.height), strokeWidth = 5f)
          drawCircle(accent, radius = 12f, center = Offset(sx, size.height * 0.78f))
          drawCircle(palette.bubbleText, radius = 4.5f, center = Offset(sx, size.height * 0.78f))
          drawCircle(accent, radius = 12f, center = Offset(ex, size.height * 0.78f))
          drawCircle(palette.bubbleText, radius = 4.5f, center = Offset(ex, size.height * 0.78f))

          if (previewing) {
            val cx = (cursorFrac * size.width).coerceIn(0f, size.width)
            drawLine(palette.playheadColor, Offset(cx, 0f), Offset(cx, size.height), strokeWidth = 4f)
          }
        }

        // Dual non-overlapping Start & End floating bubbles
        val startBubbleX = (startFrac * widthPx).roundToInt().coerceIn(8, (widthPx - 250).roundToInt().coerceAtLeast(8))
        val endBubbleX = (endFrac * widthPx - 110f).roundToInt()
          .coerceIn(startBubbleX + 92, (widthPx - 118).roundToInt().coerceAtLeast(8))

        Surface(
          shape = RoundedCornerShape(10.dp),
          color = palette.bubbleBg,
          border = BorderStroke(1.dp, accent.copy(alpha = 0.65f)),
          modifier = Modifier.offset { IntOffset(startBubbleX, 6) },
        ) {
          Text(
            text = formatDurationTenthsMs(startMs),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = palette.bubbleText,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
          )
        }

        Surface(
          shape = RoundedCornerShape(10.dp),
          color = palette.bubbleBg,
          border = BorderStroke(1.dp, accent.copy(alpha = 0.65f)),
          modifier = Modifier.offset { IntOffset(endBubbleX, 6) },
        ) {
          Text(
            text = formatDurationTenthsMs(endMs),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = palette.bubbleText,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
          )
        }
      }
    }

    Spacer(Modifier.height(10.dp))

    // Fine-Tune Precision Start / End Stepper Cards (-0.5s / +0.5s)
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      PrecisionBoundaryStepper(
        label = strings.cutterStartLabel,
        valueText = formatDurationTenthsMs(startMs),
        palette = palette,
        accent = accent,
        minusTag = "cutter_start_minus_btn",
        plusTag = "cutter_start_plus_btn",
        onMinus = { startMs = (startMs - 500L).coerceAtLeast(0L) },
        onPlus = { startMs = (startMs + 500L).coerceAtMost(endMs - 1000L) },
        modifier = Modifier.weight(1f),
      )
      PrecisionBoundaryStepper(
        label = strings.cutterEndLabel,
        valueText = formatDurationTenthsMs(endMs),
        palette = palette,
        accent = accent,
        minusTag = "cutter_end_minus_btn",
        plusTag = "cutter_end_plus_btn",
        onMinus = { endMs = (endMs - 500L).coerceAtLeast(startMs + 1000L) },
        onPlus = { endMs = (endMs + 500L).coerceAtMost(totalMs) },
        modifier = Modifier.weight(1f),
      )
    }

    Spacer(Modifier.height(10.dp))

    // Pro Audio Cutter Tools Strip: Loop | Fade In | Fade Out | 30s Preset | Reset
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .horizontalScroll(rememberScrollState()),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      CutterToolToggleChip(
        icon = Icons.Rounded.Repeat,
        label = strings.cutterLoopLabel,
        active = loopEnabled,
        palette = palette,
        accent = accent,
        testTag = "cutter_loop_btn",
        onClick = { loopEnabled = !loopEnabled },
      )
      CutterToolToggleChip(
        icon = Icons.Rounded.TrendingUp,
        label = strings.cutterFadeInLabel,
        active = fadeInEnabled,
        palette = palette,
        accent = accent,
        testTag = "cutter_fade_in_btn",
        onClick = { fadeInEnabled = !fadeInEnabled },
      )
      CutterToolToggleChip(
        icon = Icons.Rounded.TrendingDown,
        label = strings.cutterFadeOutLabel,
        active = fadeOutEnabled,
        palette = palette,
        accent = accent,
        testTag = "cutter_fade_out_btn",
        onClick = { fadeOutEnabled = !fadeOutEnabled },
      )
      CutterToolToggleChip(
        icon = Icons.Rounded.Timer,
        label = strings.cutterPreset30s,
        active = abs((endMs - startMs) - min(totalMs, 30_000L)) < 200L,
        palette = palette,
        accent = accent,
        testTag = "cutter_preset_30s_btn",
        onClick = {
          val targetLen = min(totalMs, 30_000L)
          if (startMs + targetLen <= totalMs) {
            endMs = startMs + targetLen
          } else {
            endMs = totalMs
            startMs = (totalMs - targetLen).coerceAtLeast(0L)
          }
        },
      )
      CutterToolToggleChip(
        icon = Icons.Rounded.Refresh,
        label = strings.cutterResetRange,
        active = false,
        palette = palette,
        accent = accent,
        testTag = "cutter_reset_btn",
        onClick = {
          startMs = 0L
          endMs = totalMs
          zoomFactor = 1
          fadeInEnabled = false
          fadeOutEnabled = false
        },
      )
    }

    Spacer(Modifier.height(14.dp))

    // Bottom Side-by-Side Preview & Primary Save Action Buttons
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(bottom = 6.dp),
      horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Surface(
        shape = RoundedCornerShape(16.dp),
        color = palette.controlFill,
        border = BorderStroke(1.dp, if (previewing) accent else palette.cardBorder),
        onClick = {
          if (previewing) {
            AudioTrimmer.stopPreview()
            previewing = false
          } else {
            statusMessage = null
            previewing = true
            previewCursorMs = startMs
            AudioTrimmer.startPreview(
              context = context,
              track = track,
              startMs = startMs,
              endMs = endMs,
              scope = scope,
              onProgressMs = { previewCursorMs = it },
              onCompleted = { previewing = false },
              onError = {
                previewing = false
                statusMessage = strings.previewFailedMsg
              },
              loop = loopEnabled,
              fadeInMs = fadeInMs,
              fadeOutMs = fadeOutMs,
            )
          }
        },
        modifier = Modifier
          .weight(1f)
          .height(54.dp)
          .testTag("cutter_preview_button"),
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.Center,
        ) {
          Box(
            modifier = Modifier
              .size(24.dp)
              .clip(CircleShape)
              .background(if (previewing) accent else palette.primaryText),
            contentAlignment = Alignment.Center,
          ) {
            Icon(
              imageVector = if (previewing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
              contentDescription = null,
              tint = if (previewing) onAccent else if (glass.isLight) Color.White else Color.Black,
              modifier = Modifier.size(16.dp),
            )
          }
          Spacer(Modifier.width(10.dp))
          Text(
            text = if (previewing) strings.stopPreview else strings.previewShort,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = palette.primaryText,
          )
        }
      }

      Surface(
        shape = RoundedCornerShape(16.dp),
        color = accent,
        border = BorderStroke(1.dp, accent),
        onClick = {
          exportErrorMessage = null
          showExportSheet = true
        },
        modifier = Modifier
          .weight(1f)
          .height(54.dp)
          .testTag("cutter_save_sheet_btn"),
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.Center,
        ) {
          Icon(
            imageVector = Icons.Rounded.Download,
            contentDescription = null,
            tint = onAccent,
            modifier = Modifier.size(22.dp),
          )
          Spacer(Modifier.width(10.dp))
          Text(
            text = strings.saveShort,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = onAccent,
          )
        }
      }
    }
  }
}

@Composable
private fun PrecisionBoundaryStepper(
  label: String,
  valueText: String,
  palette: CutterPalette,
  accent: Color,
  minusTag: String,
  plusTag: String,
  onMinus: () -> Unit,
  onPlus: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Surface(
    shape = RoundedCornerShape(16.dp),
    color = palette.cardFill,
    border = BorderStroke(1.dp, palette.cardBorder),
    modifier = modifier,
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 6.dp, vertical = 4.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      IconButton(
        onClick = onMinus,
        modifier = Modifier.size(40.dp).testTag(minusTag),
      ) {
        Icon(
          imageVector = Icons.Rounded.Remove,
          contentDescription = "-0.5s",
          tint = palette.primaryText,
          modifier = Modifier.size(18.dp),
        )
      }

      Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
          text = label,
          style = MaterialTheme.typography.labelSmall,
          color = palette.secondaryText,
        )
        Text(
          text = valueText,
          style = MaterialTheme.typography.labelLarge,
          fontWeight = FontWeight.Bold,
          color = accent,
        )
      }

      IconButton(
        onClick = onPlus,
        modifier = Modifier.size(40.dp).testTag(plusTag),
      ) {
        Icon(
          imageVector = Icons.Rounded.Add,
          contentDescription = "+0.5s",
          tint = palette.primaryText,
          modifier = Modifier.size(18.dp),
        )
      }
    }
  }
}

@Composable
private fun CutterToolToggleChip(
  icon: ImageVector,
  label: String,
  active: Boolean,
  palette: CutterPalette,
  accent: Color,
  testTag: String,
  onClick: () -> Unit,
) {
  Surface(
    shape = RoundedCornerShape(50),
    color = if (active) accent.copy(alpha = 0.16f) else palette.controlFill,
    border = BorderStroke(1.dp, if (active) accent else palette.cardBorder),
    onClick = onClick,
    modifier = Modifier
      .height(38.dp)
      .testTag(testTag),
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      modifier = Modifier.padding(horizontal = 12.dp),
    ) {
      Icon(
        imageVector = icon,
        contentDescription = null,
        tint = if (active) accent else palette.secondaryText,
        modifier = Modifier.size(16.dp),
      )
      Spacer(Modifier.width(6.dp))
      Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
        color = if (active) accent else palette.primaryText,
      )
    }
  }
}

@Composable
private fun CutterExportButton(
  icon: ImageVector,
  label: String,
  enabled: Boolean,
  palette: CutterPalette,
  testTag: String,
  onClick: () -> Unit,
) {
  val accent = MaterialTheme.colorScheme.primary
  OutlinedButton(
    onClick = onClick,
    enabled = enabled,
    shape = RoundedCornerShape(16.dp),
    border = BorderStroke(1.dp, palette.cardBorder),
    modifier = Modifier
      .fillMaxWidth()
      .height(50.dp)
      .testTag(testTag),
  ) {
    Icon(icon, contentDescription = null, tint = accent)
    Spacer(Modifier.width(10.dp))
    Text(label, color = palette.primaryText, style = MaterialTheme.typography.titleSmall)
  }
}
