package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.aura.AuraShiftType
import com.example.data.aura.AuraStatsSnapshot
import com.example.data.aura.AuraSuggestion
import com.example.data.aura.AuraSuggestionKind
import com.example.data.aura.AuraTimeBucket
import com.example.ui.components.GlassAppBar
import com.example.ui.components.GlassCard
import com.example.ui.i18n.LocalSonvaStrings
import com.example.ui.i18n.SonvaStrings
import com.example.ui.theme.LocalSonvaGlass
import kotlinx.coroutines.launch

@Composable
fun AuraProfileScreen(
  learningEnabled: Boolean,
  stats: AuraStatsSnapshot,
  suggestions: List<AuraSuggestion>,
  feedbackKey: String? = null,
  onConsumeFeedbackKey: () -> Unit = {},
  onSetLearningEnabled: (Boolean) -> Unit,
  onAcceptSuggestion: (AuraSuggestion) -> Unit,
  onDismissSuggestion: (String) -> Unit,
  onClearAllData: () -> Unit,
  onBack: () -> Unit,
) {
  val strings = LocalSonvaStrings.current
  val glass = LocalSonvaGlass.current
  val accent = MaterialTheme.colorScheme.primary
  val palette = remember(glass.themeMode, accent) { resolveSettingsChromePalette(glass, accent) }
  val snackbarHostState = remember { SnackbarHostState() }
  val scope = rememberCoroutineScope()

  var showResetDialog by remember { mutableStateOf(false) }

  LaunchedEffect(feedbackKey) {
    when (feedbackKey) {
      "cleared" -> {
        snackbarHostState.showSnackbar(strings.auraResetSuccessMsg)
        onConsumeFeedbackKey()
      }
      "applied_mix", "applied_profile", "applied_canvas" -> {
        snackbarHostState.showSnackbar(strings.auraSuggestionAppliedMsg)
        onConsumeFeedbackKey()
      }
    }
  }

  if (showResetDialog) {
    AlertDialog(
      onDismissRequest = { showResetDialog = false },
      containerColor = palette.dialogSurface,
      titleContentColor = palette.textPrimary,
      textContentColor = palette.textSecondary,
      modifier = Modifier.testTag("aura_reset_confirm_dialog"),
      title = { Text(strings.auraResetConfirmTitle, fontWeight = FontWeight.Bold) },
      text = { Text(strings.auraResetConfirmBody) },
      confirmButton = {
        Button(
          onClick = {
            showResetDialog = false
            onClearAllData()
          },
          colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD9383A), contentColor = Color.White),
          modifier = Modifier.testTag("aura_reset_confirm_btn"),
        ) {
          Text(strings.auraResetBtn)
        }
      },
      dismissButton = {
        TextButton(onClick = { showResetDialog = false }) {
          Text(strings.cancel, color = palette.textPrimary)
        }
      },
    )
  }

  Box(modifier = Modifier.fillMaxSize()) {
    Column(modifier = Modifier.fillMaxSize()) {
      GlassAppBar(title = strings.auraScreenTitle, showBack = true, onBackClick = onBack)

      Column(
        modifier = Modifier
          .weight(1f)
          .fillMaxWidth()
          .widthIn(max = 640.dp)
          .align(Alignment.CenterHorizontally)
          .verticalScroll(rememberScrollState())
          .padding(horizontal = 16.dp, vertical = 10.dp)
          .navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
      ) {
        // Privacy & Adaptive Learning Toggle Card
        GlassCard(
          fillColor = palette.cardFill,
          borderColor = accent.copy(alpha = 0.45f),
          shape = RoundedCornerShape(24.dp),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = accent, modifier = Modifier.size(24.dp))
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = strings.auraLearningToggleTitle,
                  style = MaterialTheme.typography.titleMedium,
                  fontWeight = FontWeight.Bold,
                  color = palette.textPrimary,
                )
                Text(
                  text = strings.auraLearningToggleSubtitle,
                  style = MaterialTheme.typography.bodySmall,
                  color = palette.textSecondary,
                )
              }
              Switch(
                checked = learningEnabled,
                onCheckedChange = onSetLearningEnabled,
                colors = SwitchDefaults.colors(
                  checkedThumbColor = palette.accentOnPrimary,
                  checkedTrackColor = accent,
                ),
                modifier = Modifier.testTag("aura_learning_switch"),
              )
            }

            Surface(
              color = palette.innerPillFill,
              shape = RoundedCornerShape(14.dp),
              border = BorderStroke(1.dp, palette.border.copy(alpha = 0.6f)),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
              ) {
                Icon(Icons.Rounded.PrivacyTip, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text = strings.auraPrivacyBadgeTitle,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary,
                  )
                  Text(
                    text = strings.auraPrivacyBadgeBody,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary,
                  )
                }
              }
            }
          }
        }

        // Explainable Suggestions Section
        if (suggestions.isNotEmpty()) {
          Text(
            text = strings.auraSuggestionsTitle,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = palette.textSecondary,
            modifier = Modifier.padding(horizontal = 4.dp),
          )
          suggestions.forEach { suggestion ->
            AuraSuggestionCard(
              suggestion = suggestion,
              palette = palette,
              accent = accent,
              strings = strings,
              onAccept = { onAcceptSuggestion(suggestion) },
              onDismiss = { onDismissSuggestion(suggestion.key) },
            )
          }
        }

        // Time-of-Day Distribution & Stats Card
        GlassCard(
          fillColor = palette.cardFill,
          borderColor = palette.border,
          shape = RoundedCornerShape(24.dp),
          modifier = Modifier.fillMaxWidth().testTag("aura_stats_card"),
        ) {
          Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              Icon(Icons.Rounded.Schedule, contentDescription = null, tint = accent, modifier = Modifier.size(22.dp))
              Text(
                text = strings.auraTimeProfileTitle,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = palette.textPrimary,
              )
            }

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              AuraStatPill(
                label = String.format(strings.auraListeningMinutesFmt, stats.totalListeningMinutes),
                palette = palette,
                modifier = Modifier.weight(1f),
              )
              AuraStatPill(
                label = String.format(strings.auraSessionsCountFmt, stats.totalSessions),
                palette = palette,
                modifier = Modifier.weight(1f),
              )
            }
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              AuraStatPill(
                label = String.format(strings.auraCompletedSkipsFmt, stats.completedTracksCount, stats.skippedTracksCount),
                palette = palette,
                modifier = Modifier.weight(1f),
              )
              AuraStatPill(
                label = String.format(strings.auraVideoMinutesFmt, stats.totalVideoMinutes),
                palette = palette,
                modifier = Modifier.weight(1f),
              )
            }

            if (stats.totalSessions == 0 && stats.totalListeningMinutes == 0 && stats.totalVideoMinutes == 0) {
              Text(
                text = strings.auraNoDataYet,
                style = MaterialTheme.typography.bodySmall,
                color = palette.textSecondary,
                modifier = Modifier.testTag("aura_empty_state_text"),
              )
            } else {
              val buckets = listOf(
                AuraTimeBucket.MORNING to strings.auraBucketMorning,
                AuraTimeBucket.AFTERNOON to strings.auraBucketAfternoon,
                AuraTimeBucket.EVENING to strings.auraBucketEvening,
                AuraTimeBucket.NIGHT to strings.auraBucketNight,
              )
              val maxMin = buckets.maxOfOrNull { (b, _) -> stats.bucketMinutes[b] ?: 0 }?.coerceAtLeast(1) ?: 1

              Canvas(
                modifier = Modifier
                  .fillMaxWidth()
                  .height(92.dp)
                  .padding(top = 6.dp),
              ) {
                val barCount = buckets.size
                val slotW = size.width / barCount
                val barW = slotW * 0.44f
                val maxBarH = size.height * 0.86f
                buckets.forEachIndexed { idx, (bucket, _) ->
                  val mins = (stats.bucketMinutes[bucket] ?: 0).coerceAtLeast(0)
                  val frac = (mins.toFloat() / maxMin.toFloat()).coerceIn(0.06f, 1f)
                  val h = maxBarH * frac
                  val left = slotW * idx + (slotW - barW) / 2f
                  val top = size.height - h
                  val isPeak = stats.peakTimeBucket == bucket && mins > 0
                  drawRoundRect(
                    color = if (isPeak) accent else accent.copy(alpha = 0.35f),
                    topLeft = Offset(left, top),
                    size = Size(barW, h),
                    cornerRadius = CornerRadius(10f, 10f),
                  )
                }
              }

              Row(modifier = Modifier.fillMaxWidth()) {
                buckets.forEach { (bucket, label) ->
                  val mins = stats.bucketMinutes[bucket] ?: 0
                  Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                  ) {
                    Text(
                      text = label,
                      style = MaterialTheme.typography.labelSmall,
                      color = palette.textSecondary,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                      text = "${mins}m",
                      style = MaterialTheme.typography.labelMedium,
                      fontWeight = FontWeight.Bold,
                      color = palette.textPrimary,
                    )
                  }
                }
              }

              HorizontalDivider(color = palette.border.copy(alpha = 0.5f))

              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Text(
                  text = String.format(strings.auraWeekdayLabel, stats.weekdayMinutes),
                  style = MaterialTheme.typography.bodySmall,
                  color = palette.textSecondary,
                )
                Text(
                  text = String.format(strings.auraWeekendLabel, stats.weekendMinutes),
                  style = MaterialTheme.typography.bodySmall,
                  color = palette.textSecondary,
                )
              }

              stats.peakTimeBucket?.let { peak ->
                Text(
                  text = String.format(strings.auraPeakTimeFmt, timeBucketLabel(peak, strings)),
                  style = MaterialTheme.typography.labelLarge,
                  fontWeight = FontWeight.SemiBold,
                  color = accent,
                )
              }
            }
          }
        }

        // Top Artists Card
        if (stats.topArtists.isNotEmpty()) {
          GlassCard(
            fillColor = palette.cardFill,
            borderColor = palette.border,
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
              Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.Person, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
                Text(
                  text = strings.auraTopArtistsTitle,
                  style = MaterialTheme.typography.titleSmall,
                  fontWeight = FontWeight.Bold,
                  color = palette.textPrimary,
                )
              }
              stats.topArtists.forEach { artist ->
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Text(
                    text = artist.artist,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                  )
                  Text(
                    text = "${artist.completedPlays} • ${artist.totalMinutes}m",
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.textSecondary,
                  )
                }
              }
            }
          }
        }

        // Top Tracks Card
        if (stats.topTracks.isNotEmpty()) {
          GlassCard(
            fillColor = palette.cardFill,
            borderColor = palette.border,
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
              Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
                Text(
                  text = strings.auraTopTracksTitle,
                  style = MaterialTheme.typography.titleSmall,
                  fontWeight = FontWeight.Bold,
                  color = palette.textPrimary,
                )
              }
              stats.topTracks.take(5).forEach { tr ->
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text(
                      text = tr.title,
                      style = MaterialTheme.typography.bodyMedium,
                      fontWeight = FontWeight.Medium,
                      color = palette.textPrimary,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                      text = tr.artist,
                      style = MaterialTheme.typography.bodySmall,
                      color = palette.textSecondary,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                  }
                  Text(
                    text = "${tr.completedPlays} • ${tr.totalMinutes}m",
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.textSecondary,
                  )
                }
              }
            }
          }
        }

        // Recent Sessions Card
        if (stats.recentSessions.isNotEmpty()) {
          GlassCard(
            fillColor = palette.cardFill,
            borderColor = palette.border,
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
              Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.History, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
                Text(
                  text = strings.auraRecentSessionsTitle,
                  style = MaterialTheme.typography.titleSmall,
                  fontWeight = FontWeight.Bold,
                  color = palette.textPrimary,
                )
              }
              stats.recentSessions.take(5).forEach { sess ->
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Text(
                    text = "${timeBucketLabel(sess.timeBucket, strings)} • ${String.format(strings.auraSessionTracksFmt, sess.tracksPlayed, sess.tracksCompleted)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textPrimary,
                    modifier = Modifier.weight(1f),
                  )
                  Text(
                    text = "${sess.totalMinutes}m",
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.textSecondary,
                  )
                }
              }
            }
          }
        }

        // Evolving Understanding & Taste Shifts Card
        val hasEvolvingData = stats.overallConfidencePercent > 0 ||
          stats.longTermArtists.isNotEmpty() ||
          stats.emergingArtists.isNotEmpty() ||
          stats.behavioralShifts.isNotEmpty()
        if (hasEvolvingData) {
          GlassCard(
            fillColor = palette.cardFill,
            borderColor = accent.copy(alpha = 0.35f),
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.fillMaxWidth().testTag("aura_evolving_card"),
          ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                  Icon(Icons.Rounded.TrendingUp, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
                  Text(
                    text = strings.auraEvolvingTitle,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = palette.textPrimary,
                  )
                }
                Text(
                  text = String.format(strings.auraConfidenceLabelFmt, stats.overallConfidencePercent),
                  style = MaterialTheme.typography.labelMedium,
                  fontWeight = FontWeight.SemiBold,
                  color = accent,
                )
              }

              if (stats.longTermArtists.isNotEmpty()) {
                Text(
                  text = "${strings.auraLongTermAnchorsLabel}: ${stats.longTermArtists.joinToString(" • ")}",
                  style = MaterialTheme.typography.bodySmall,
                  color = palette.textPrimary,
                )
              }
              if (stats.emergingArtists.isNotEmpty()) {
                Text(
                  text = "${strings.auraEmergingInterestsLabel}: ${stats.emergingArtists.joinToString(" • ")}",
                  style = MaterialTheme.typography.bodySmall,
                  color = accent,
                )
              }
              stats.behavioralShifts.take(3).forEach { shift ->
                val line = when (shift.type) {
                  AuraShiftType.TIME_WINDOW_SHIFT -> String.format(
                    strings.auraShiftTimeFmt,
                    localizedShiftLabel(shift.fromLabel, strings),
                    localizedShiftLabel(shift.toLabel, strings),
                  )
                  AuraShiftType.ARTIST_SHIFT -> String.format(
                    strings.auraShiftArtistFmt,
                    shift.fromLabel,
                    shift.toLabel,
                  )
                  AuraShiftType.MEDIA_BALANCE_SHIFT,
                  AuraShiftType.SOUND_STYLE_SHIFT -> String.format(
                    strings.auraShiftVideoFmt,
                    localizedShiftLabel(shift.fromLabel, strings),
                    localizedShiftLabel(shift.toLabel, strings),
                  )
                }
                Text(
                  text = "$line (${shift.confidencePercent}%)",
                  style = MaterialTheme.typography.bodySmall,
                  color = palette.textSecondary,
                )
              }
            }
          }
        }

        // Cross-App Behavioral Habits Card (Video, App Navigation, Resonance, Canvas, Verse, Echo)
        val hasCrossAppData = stats.topVideos.isNotEmpty() ||
          stats.topFeatures.isNotEmpty() ||
          stats.soundInsight != null ||
          stats.canvasInsight != null ||
          stats.verseInsight != null ||
          stats.echoAdaptivity.shownCount > 0 ||
          stats.echoAdaptivity.dismissedCount > 0 ||
          stats.echoAdaptivity.openedCount > 0
        if (hasCrossAppData) {
          GlassCard(
            fillColor = palette.cardFill,
            borderColor = palette.border,
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.fillMaxWidth().testTag("aura_cross_app_card"),
          ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
              Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.Insights, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
                Text(
                  text = strings.auraCrossAppTitle,
                  style = MaterialTheme.typography.titleSmall,
                  fontWeight = FontWeight.Bold,
                  color = palette.textPrimary,
                )
              }

              if (stats.topVideos.isNotEmpty()) {
                Text(
                  text = "${strings.auraTopVideosLabel}: ${
                    stats.topVideos.take(2).joinToString(" • ") { "${it.title} (${it.watchCount}x)" }
                  }",
                  style = MaterialTheme.typography.bodySmall,
                  color = palette.textPrimary,
                )
              }

              if (stats.topFeatures.isNotEmpty()) {
                Text(
                  text = "${strings.auraTopAreasLabel}: ${
                    stats.topFeatures.take(3).joinToString(" • ") {
                      "${localizedAreaLabel(it.routeName, strings)} (${it.visitCount})"
                    }
                  }",
                  style = MaterialTheme.typography.bodySmall,
                  color = palette.textSecondary,
                )
              }

              stats.soundInsight?.let { sound ->
                Text(
                  text = String.format(strings.auraSoundHabitFmt, sound.dominantReverb.name.lowercase(), sound.sampleCount),
                  style = MaterialTheme.typography.bodySmall,
                  color = palette.textPrimary,
                )
              }

              stats.canvasInsight?.let { canvas ->
                Text(
                  text = String.format(
                    strings.auraCanvasHabitFmt,
                    canvas.preferredStyle.name.lowercase().replace('_', ' '),
                    canvas.preferredRefreshMode.name.lowercase().replace('_', ' '),
                  ),
                  style = MaterialTheme.typography.bodySmall,
                  color = palette.textPrimary,
                )
              }

              stats.verseInsight?.let { verse ->
                val sizeLabel = when (verse.preferredFontScaleLevel) {
                  0 -> "S"
                  2 -> "L"
                  else -> "M"
                }
                Text(
                  text = String.format(strings.auraVerseHabitFmt, verse.lyricsOpenCount, sizeLabel),
                  style = MaterialTheme.typography.bodySmall,
                  color = palette.textSecondary,
                )
              }

              if (stats.echoAdaptivity.shownCount > 0 ||
                stats.echoAdaptivity.openedCount > 0 ||
                stats.echoAdaptivity.dismissedCount > 0
              ) {
                val modeLabel = if (stats.echoAdaptivity.deliverQuietly) {
                  strings.auraEchoQuietMode
                } else {
                  strings.auraEchoNormalMode
                }
                Text(
                  text = String.format(
                    strings.auraEchoHabitFmt,
                    modeLabel,
                    stats.echoAdaptivity.responsivenessPercent,
                  ),
                  style = MaterialTheme.typography.bodySmall,
                  color = palette.textSecondary,
                )
              }
            }
          }
        }

        // Reset Aura Data Card
        GlassCard(
          fillColor = palette.cardFill,
          borderColor = Color(0xFFD9383A).copy(alpha = 0.45f),
          shape = RoundedCornerShape(24.dp),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            Icon(Icons.Rounded.DeleteSweep, contentDescription = null, tint = Color(0xFFD9383A), modifier = Modifier.size(24.dp))
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = strings.auraResetTitle,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = palette.textPrimary,
              )
              Text(
                text = strings.auraResetSubtitle,
                style = MaterialTheme.typography.bodySmall,
                color = palette.textSecondary,
              )
            }
            OutlinedButton(
              onClick = { showResetDialog = true },
              border = BorderStroke(1.dp, Color(0xFFD9383A).copy(alpha = 0.7f)),
              contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
              modifier = Modifier
                .heightIn(min = 48.dp)
                .testTag("aura_reset_btn"),
            ) {
              Text(strings.auraResetBtn, color = Color(0xFFD9383A), style = MaterialTheme.typography.labelLarge)
            }
          }
        }

        Spacer(Modifier.height(16.dp))
      }
    }

    SnackbarHost(
      hostState = snackbarHostState,
      modifier = Modifier
        .align(Alignment.BottomCenter)
        .padding(bottom = 14.dp),
    )
  }
}

@Composable
internal fun AuraPlaylistSuggestionStrip(
  suggestions: List<AuraSuggestion>,
  onAcceptSuggestion: (AuraSuggestion) -> Unit,
  onDismissSuggestion: (String) -> Unit,
  onOpenAuraProfile: () -> Unit,
) {
  if (suggestions.isEmpty()) return
  val strings = LocalSonvaStrings.current
  val glass = LocalSonvaGlass.current
  val accent = MaterialTheme.colorScheme.primary
  val palette = remember(glass.themeMode, accent) { resolveSettingsChromePalette(glass, accent) }

  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .clip(RoundedCornerShape(10.dp))
        .clickable(onClick = onOpenAuraProfile)
        .padding(horizontal = 4.dp, vertical = 4.dp)
        .testTag("aura_playlist_strip_header"),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
      Text(
        text = strings.auraPlaylistStripTitle,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Bold,
        color = glass.textPrimary,
      )
    }

    suggestions.forEach { suggestion ->
      AuraSuggestionCard(
        suggestion = suggestion,
        palette = palette,
        accent = accent,
        strings = strings,
        onAccept = { onAcceptSuggestion(suggestion) },
        onDismiss = { onDismissSuggestion(suggestion.key) },
      )
    }
  }
}

@Composable
private fun AuraSuggestionCard(
  suggestion: AuraSuggestion,
  palette: SettingsChromePalette,
  accent: Color,
  strings: SonvaStrings,
  onAccept: () -> Unit,
  onDismiss: () -> Unit,
) {
  val (title, reason, actionLabel, icon) = when (suggestion.kind) {
    AuraSuggestionKind.CONTEXTUAL_TIME_MIX -> {
      val bucketLabel = timeBucketLabel(suggestion.timeBucket ?: AuraTimeBucket.EVENING, strings)
      Tuple4(
        String.format(strings.auraTimeMixTitleFmt, bucketLabel),
        String.format(strings.auraTimeMixReasonFmt, suggestion.evidenceCount, suggestion.confidencePercent),
        strings.auraPlayMixBtn,
        Icons.Rounded.PlayArrow,
      )
    }
    AuraSuggestionKind.SOUND_PROFILE_MATCH -> {
      val name = suggestion.targetProfileName ?: "SONVA"
      Tuple4(
        String.format(strings.auraProfileMatchTitleFmt, name),
        String.format(strings.auraProfileMatchReasonFmt, suggestion.evidenceCount, suggestion.confidencePercent),
        strings.auraApplyBtn,
        Icons.Rounded.GraphicEq,
      )
    }
    AuraSuggestionKind.ARTIST_FOCUS -> {
      val artist = suggestion.targetArtist ?: ""
      Tuple4(
        String.format(strings.auraArtistFocusTitleFmt, artist),
        String.format(strings.auraArtistFocusReasonFmt, suggestion.evidenceCount, suggestion.confidencePercent),
        strings.auraOpenArtistBtn,
        Icons.Rounded.Person,
      )
    }
    AuraSuggestionKind.EMERGING_TASTE_MIX -> {
      val label = suggestion.targetArtist?.takeIf { it.isNotBlank() }
        ?: timeBucketLabel(suggestion.timeBucket ?: AuraTimeBucket.EVENING, strings)
      Tuple4(
        String.format(strings.auraEmergingMixTitleFmt, label),
        String.format(strings.auraEmergingMixReasonFmt, suggestion.evidenceCount, suggestion.confidencePercent),
        strings.auraPlayMixBtn,
        Icons.Rounded.AutoAwesome,
      )
    }
  }

  GlassCard(
    fillColor = palette.cardFill,
    borderColor = accent.copy(alpha = 0.5f),
    shape = RoundedCornerShape(20.dp),
    modifier = Modifier
      .fillMaxWidth()
      .testTag("aura_suggestion_card_${suggestion.key}"),
  ) {
    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Box(
          modifier = Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(accent.copy(alpha = 0.18f)),
          contentAlignment = Alignment.Center,
        ) {
          Icon(icon, contentDescription = title, tint = accent, modifier = Modifier.size(22.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = palette.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Text(
            text = reason,
            style = MaterialTheme.typography.bodySmall,
            color = palette.textSecondary,
          )
        }
        IconButton(
          onClick = onDismiss,
          modifier = Modifier
            .size(48.dp)
            .testTag("aura_dismiss_${suggestion.key}"),
        ) {
          Icon(
            imageVector = Icons.Rounded.Close,
            contentDescription = strings.auraDismissBtn,
            tint = palette.textSecondary,
          )
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
      ) {
        Button(
          onClick = onAccept,
          colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = palette.accentOnPrimary),
          shape = RoundedCornerShape(12.dp),
          contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
          modifier = Modifier
            .heightIn(min = 48.dp)
            .testTag("aura_apply_${suggestion.key}"),
        ) {
          Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text(actionLabel, style = MaterialTheme.typography.labelLarge)
        }
      }
    }
  }
}

@Composable
private fun AuraStatPill(
  label: String,
  palette: SettingsChromePalette,
  modifier: Modifier = Modifier,
) {
  Surface(
    color = palette.innerPillFill,
    shape = RoundedCornerShape(12.dp),
    border = BorderStroke(1.dp, palette.border.copy(alpha = 0.55f)),
    modifier = modifier,
  ) {
    Text(
      text = label,
      style = MaterialTheme.typography.labelLarge,
      fontWeight = FontWeight.SemiBold,
      color = palette.textPrimary,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
    )
  }
}

private fun timeBucketLabel(bucket: AuraTimeBucket, strings: SonvaStrings): String = when (bucket) {
  AuraTimeBucket.MORNING -> strings.auraBucketMorning
  AuraTimeBucket.AFTERNOON -> strings.auraBucketAfternoon
  AuraTimeBucket.EVENING -> strings.auraBucketEvening
  AuraTimeBucket.NIGHT -> strings.auraBucketNight
}

private fun localizedShiftLabel(raw: String, strings: SonvaStrings): String = when (raw) {
  "MORNING" -> strings.auraBucketMorning
  "AFTERNOON" -> strings.auraBucketAfternoon
  "EVENING" -> strings.auraBucketEvening
  "NIGHT" -> strings.auraBucketNight
  "Audio" -> strings.allTracks
  "Video" -> strings.videos
  else -> raw
}

private fun localizedAreaLabel(routeName: String, strings: SonvaStrings): String = when (routeName) {
  "home_videos" -> strings.videos
  "home_songs" -> strings.allTracks
  "home_artists" -> strings.artists
  "home_playlists" -> strings.playlists
  "equalizer" -> "Resonance"
  "lyrics" -> "Verse"
  "settings" -> strings.settings
  "aura" -> "Aura"
  else -> routeName
}

private data class Tuple4<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)
