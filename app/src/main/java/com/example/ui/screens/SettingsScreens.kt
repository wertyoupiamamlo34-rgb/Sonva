package com.example.ui.screens

import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HeadsetOff
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.BuildConfig
import com.example.R
import com.example.data.media.AppApkShareHelper
import com.example.data.model.AppLanguage
import com.example.data.model.CacheStorageStats
import com.example.data.model.HiddenVaultLockState
import com.example.data.model.PlaybackBehaviorSettings
import com.example.data.model.SonvaThemeMode
import com.example.security.HiddenVaultCrypto
import com.example.ui.components.AccentSwatchRow
import com.example.ui.components.GlassAppBar
import com.example.ui.components.GlassCard
import com.example.ui.i18n.LocalSonvaStrings
import com.example.ui.pegel.PegelWrapRow
import com.example.ui.theme.LocalSonvaGlass
import com.example.ui.viewmodel.PinChangeResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun SettingsScreen(
  userName: String,
  language: AppLanguage,
  themeMode: SonvaThemeMode,
  onSetUserName: (String) -> Unit,
  onSetLanguage: (AppLanguage) -> Unit,
  onSetThemeMode: (SonvaThemeMode) -> Unit,
  onOpenBackgroundEditor: () -> Unit,
  onOpenNotificationSettings: () -> Unit,
  onBack: () -> Unit,
  accentColorArgb: Long = 0xFFFF9D2EL,
  onSelectAccentColor: (Long) -> Unit = {},
  avatarPath: String? = null,
  onPickAvatar: (Uri?) -> Unit = {},
  onRemoveAvatar: () -> Unit = {},
  audioCount: Int = 0,
  videoCount: Int = 0,
  isRescanning: Boolean = false,
  onRescanLibrary: () -> Unit = {},
  minAudioDurationSec: Int = 0,
  onSetMinAudioDurationSec: (Int) -> Unit = {},
  cacheStats: CacheStorageStats = CacheStorageStats(),
  onClearCache: () -> Unit = {},
  playbackBehavior: PlaybackBehaviorSettings = PlaybackBehaviorSettings(),
  onUpdatePlaybackBehavior: (PlaybackBehaviorSettings) -> Unit = {},
  onOpenEqualizer: () -> Unit = {},
  vaultLockState: HiddenVaultLockState = HiddenVaultLockState(),
  onSetupVaultPin: suspend (String) -> Boolean = { false },
  onChangeVaultPin: suspend (String, String) -> PinChangeResult = { _, _ -> PinChangeResult.KeystoreError },
  onToggleVaultBiometric: (Boolean) -> Unit = {},
  onOpenHiddenVault: () -> Unit = {},
  onExportBackupJson: (suspend () -> String)? = null,
  onImportBackupJson: (suspend (String) -> Boolean)? = null,
  onOpenAura: (() -> Unit)? = null,
) {
  val strings = LocalSonvaStrings.current
  val glass = LocalSonvaGlass.current
  val accent = MaterialTheme.colorScheme.primary
  val palette = remember(glass.themeMode, accent) { resolveSettingsChromePalette(glass, accent) }
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val snackbarHostState = remember { SnackbarHostState() }

  var showNameDialog by remember { mutableStateOf(false) }
  var showAvatarSheet by remember { mutableStateOf(false) }
  var showAboutDialog by remember { mutableStateOf(false) }
  var showSetupPinDialog by remember { mutableStateOf(false) }
  var showChangePinDialog by remember { mutableStateOf(false) }
  var isPreparingApkShare by remember { mutableStateOf(false) }

  fun launchApkShare() {
    if (isPreparingApkShare) return
    isPreparingApkShare = true
    scope.launch {
      val ok = runCatching {
        val chooserIntent = AppApkShareHelper.prepareShareApkIntent(
          context = context,
          chooserTitle = strings.shareApp,
          versionName = BuildConfig.VERSION_NAME,
        )
        context.startActivity(chooserIntent)
      }.isSuccess
      isPreparingApkShare = false
      if (!ok) {
        snackbarHostState.showSnackbar(strings.settingsBackupErrorMsg)
      }
    }
  }

  val avatarPickerLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.PickVisualMedia()
  ) { uri ->
    if (uri != null) onPickAvatar(uri)
  }

  val exportBackupLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.CreateDocument("application/json")
  ) { uri ->
    if (uri != null && onExportBackupJson != null) {
      scope.launch {
        val ok = runCatching {
          val payload = onExportBackupJson()
          withContext(Dispatchers.IO) {
            context.contentResolver.openOutputStream(uri)?.use { out ->
              out.write(payload.toByteArray(Charsets.UTF_8))
            }
          }
          true
        }.getOrDefault(false)
        snackbarHostState.showSnackbar(
          if (ok) strings.settingsBackupExportSuccess else strings.settingsBackupErrorMsg
        )
      }
    }
  }

  val importBackupLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.OpenDocument()
  ) { uri ->
    if (uri != null && onImportBackupJson != null) {
      scope.launch {
        val ok = runCatching {
          val raw = withContext(Dispatchers.IO) {
            context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
          }
          !raw.isNullOrBlank() && onImportBackupJson(raw)
        }.getOrDefault(false)
        snackbarHostState.showSnackbar(
          if (ok) strings.settingsBackupImportSuccess else strings.settingsBackupErrorMsg
        )
      }
    }
  }

  val avatarFile = remember(avatarPath) {
    avatarPath?.takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf { it.exists() }
  }

  if (showNameDialog) {
    var editedName by remember(userName) { mutableStateOf(userName) }
    AlertDialog(
      onDismissRequest = { showNameDialog = false },
      containerColor = palette.dialogSurface,
      titleContentColor = palette.textPrimary,
      textContentColor = palette.textSecondary,
      title = { Text(strings.profileName, fontWeight = FontWeight.Bold) },
      text = {
        OutlinedTextField(
          value = editedName,
          onValueChange = { editedName = it },
          singleLine = true,
          label = { Text(strings.yourNameLabel) },
          modifier = Modifier.fillMaxWidth().testTag("settings_name_input"),
        )
      },
      confirmButton = {
        TextButton(
          onClick = {
            onSetUserName(editedName)
            showNameDialog = false
          },
          modifier = Modifier.testTag("settings_name_save"),
        ) { Text(strings.save, color = accent, fontWeight = FontWeight.Bold) }
      },
      dismissButton = {
        TextButton(onClick = { showNameDialog = false }) { Text(strings.cancel, color = palette.textSecondary) }
      },
    )
  }

  if (showAvatarSheet) {
    AlertDialog(
      onDismissRequest = { showAvatarSheet = false },
      containerColor = palette.dialogSurface,
      titleContentColor = palette.textPrimary,
      textContentColor = palette.textSecondary,
      title = { Text(strings.settingsAvatarChange, fontWeight = FontWeight.Bold) },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Button(
            onClick = {
              showAvatarSheet = false
              avatarPickerLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
              )
            },
            colors = ButtonDefaults.buttonColors(
              containerColor = accent,
              contentColor = palette.accentOnPrimary,
            ),
            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("settings_avatar_pick_btn"),
          ) {
            Text(strings.settingsAvatarChange, fontWeight = FontWeight.SemiBold)
          }
          if (avatarFile != null) {
            OutlinedButton(
              onClick = {
                onRemoveAvatar()
                showAvatarSheet = false
              },
              border = BorderStroke(1.dp, palette.border),
              modifier = Modifier.fillMaxWidth().height(48.dp).testTag("settings_avatar_remove_btn"),
            ) {
              Text(strings.settingsAvatarRemove, color = palette.textPrimary)
            }
          }
        }
      },
      confirmButton = {
        TextButton(onClick = { showAvatarSheet = false }) {
          Text(strings.cancel, color = palette.textSecondary)
        }
      },
    )
  }

  if (showSetupPinDialog) {
    SetupVaultPinDialog(
      palette = palette,
      accent = accent,
      onDismiss = { showSetupPinDialog = false },
      onConfirmPin = { pin ->
        val ok = onSetupVaultPin(pin)
        if (ok) {
          showSetupPinDialog = false
          snackbarHostState.showSnackbar(strings.vaultPinUpdatedMsg)
        }
        ok
      },
    )
  }

  if (showChangePinDialog) {
    ChangePinDialog(
      onDismiss = { showChangePinDialog = false },
      onChangePin = onChangeVaultPin,
    )
  }

  if (showAboutDialog) {
    AlertDialog(
      onDismissRequest = { showAboutDialog = false },
      containerColor = palette.dialogSurface,
      titleContentColor = palette.textPrimary,
      textContentColor = palette.textSecondary,
      modifier = Modifier.testTag("settings_about_dialog"),
      title = {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Image(
            painter = painterResource(R.drawable.circle_logo),
            contentDescription = strings.appName,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(40.dp).clip(CircleShape),
          )
          Column {
            Text(strings.appName, fontWeight = FontWeight.Bold)
            Text(
              text = String.format(
                strings.settingsAboutVersionFmt,
                BuildConfig.VERSION_NAME,
                BuildConfig.VERSION_CODE,
              ),
              style = MaterialTheme.typography.bodySmall,
              color = accent,
            )
          }
        }
      },
      text = {
        Text(
          text = strings.settingsAboutBody,
          style = MaterialTheme.typography.bodyMedium,
          color = palette.textSecondary,
        )
      },
      confirmButton = {
        TextButton(
          onClick = {
            showAboutDialog = false
            launchApkShare()
          },
        ) { Text(strings.shareApp, color = accent, fontWeight = FontWeight.Bold) }
      },
      dismissButton = {
        TextButton(onClick = { showAboutDialog = false }) {
          Text(strings.done, color = palette.textSecondary)
        }
      },
    )
  }

  Box(modifier = Modifier.fillMaxSize().navigationBarsPadding()) {
    Column(modifier = Modifier.fillMaxSize()) {
      GlassAppBar(
        title = strings.settings,
        showBack = true,
        onBackClick = onBack,
      )

      Column(
        modifier = Modifier
          .weight(1f)
          .padding(horizontal = 14.dp)
          .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp),
      ) {
        // Profile Avatar + Display Name Card
        GlassCard(
          fillColor = palette.cardFill,
          borderColor = palette.border,
          shape = RoundedCornerShape(24.dp),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            modifier = Modifier.fillMaxWidth().padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
          ) {
            Box(
              modifier = Modifier
                .size(112.dp)
                .clickable {
                  if (avatarFile != null) {
                    showAvatarSheet = true
                  } else {
                    avatarPickerLauncher.launch(
                      PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                  }
                }
                .testTag("settings_avatar_box"),
              contentAlignment = Alignment.Center,
            ) {
              Box(
                modifier = Modifier
                  .size(106.dp)
                  .clip(CircleShape)
                  .background(accent.copy(alpha = 0.18f))
                  .border(2.5.dp, accent, CircleShape),
                contentAlignment = Alignment.Center,
              ) {
                if (avatarFile != null) {
                  AsyncImage(
                    model = avatarFile,
                    contentDescription = strings.profileName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                  )
                } else {
                  val initial = userName.trim().firstOrNull()?.uppercaseChar()?.toString()
                  if (initial != null) {
                    Text(
                      text = initial,
                      style = MaterialTheme.typography.headlineLarge,
                      fontWeight = FontWeight.Bold,
                      color = accent,
                    )
                  } else {
                    Icon(
                      imageVector = Icons.Rounded.Person,
                      contentDescription = strings.profileName,
                      tint = accent,
                      modifier = Modifier.size(54.dp),
                    )
                  }
                }
              }

              Surface(
                shape = CircleShape,
                color = accent,
                border = BorderStroke(2.dp, palette.cardFill),
                modifier = Modifier
                  .align(Alignment.BottomEnd)
                  .size(34.dp),
              ) {
                Box(contentAlignment = Alignment.Center) {
                  Icon(
                    imageVector = Icons.Rounded.CameraAlt,
                    contentDescription = strings.settingsAvatarChange,
                    tint = palette.accentOnPrimary,
                    modifier = Modifier.size(18.dp),
                  )
                }
              }
            }

            Spacer(Modifier.height(14.dp))

            Surface(
              shape = RoundedCornerShape(16.dp),
              color = palette.innerPillFill,
              border = BorderStroke(1.dp, palette.border),
              onClick = { showNameDialog = true },
              modifier = Modifier.fillMaxWidth().testTag("settings_profile_tile"),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp, horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
              ) {
                Text(
                  text = userName.ifBlank { strings.yourNameHint },
                  style = MaterialTheme.typography.titleMedium,
                  fontWeight = FontWeight.Bold,
                  color = palette.textPrimary,
                  textAlign = TextAlign.Center,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                  modifier = Modifier.weight(1f),
                )
                Icon(
                  imageVector = Icons.Rounded.Edit,
                  contentDescription = strings.settingsEditNameAction,
                  tint = accent,
                  modifier = Modifier.size(18.dp),
                )
              }
            }

            Spacer(Modifier.height(6.dp))
            Text(
              text = strings.settingsAvatarTapHint,
              style = MaterialTheme.typography.bodySmall,
              color = palette.textSecondary,
              textAlign = TextAlign.Center,
            )
          }
        }

        // Section 1: Appearance & Language
        SettingsSectionLabel(strings.settingsSecAppearance, palette.textSecondary)
        GlassCard(
          fillColor = palette.cardFill,
          borderColor = palette.border,
          shape = RoundedCornerShape(24.dp),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              listOf(
                Triple(SonvaThemeMode.DARK, strings.themeDark to Icons.Rounded.Bedtime, "theme_dark"),
                Triple(SonvaThemeMode.LIGHT, strings.themeLight to Icons.Rounded.WbSunny, "theme_light"),
                Triple(SonvaThemeMode.COLORFUL, strings.themeColorfulShort to Icons.Rounded.Palette, "theme_colorful"),
              ).forEach { (mode, labelIcon, tag) ->
                val (label, icon) = labelIcon
                val selected = themeMode == mode
                Surface(
                  shape = RoundedCornerShape(14.dp),
                  color = if (selected) accent else palette.innerPillFill,
                  border = BorderStroke(1.dp, if (selected) accent else palette.border),
                  onClick = { onSetThemeMode(mode) },
                  modifier = Modifier.weight(1f).height(46.dp).testTag(tag),
                ) {
                  Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier.padding(horizontal = 6.dp),
                  ) {
                    Icon(
                      imageVector = icon,
                      contentDescription = null,
                      tint = if (selected) palette.accentOnPrimary else palette.textPrimary,
                      modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                      text = label,
                      style = MaterialTheme.typography.labelLarge,
                      fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                      color = if (selected) palette.accentOnPrimary else palette.textPrimary,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                  }
                }
              }
            }

            Surface(
              shape = RoundedCornerShape(18.dp),
              color = palette.innerPillFill,
              border = BorderStroke(1.dp, palette.border),
              modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_colors_card"),
            ) {
              Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                  Icon(Icons.Rounded.Palette, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
                  Spacer(Modifier.width(10.dp))
                  Text(
                    text = strings.choosePreferredColor,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary,
                  )
                }
                Spacer(Modifier.height(10.dp))
                AccentSwatchRow(
                  selectedAccentArgb = accentColorArgb,
                  onSelectAccent = onSelectAccentColor,
                  tagPrefix = "settings_accent_",
                  ringBorderColor = palette.border,
                  modifier = Modifier.testTag("settings_accent_row"),
                )
              }
            }

            SettingsRowItem(
              icon = Icons.Rounded.Image,
              title = strings.backgroundRowTitle,
              subtitle = if (themeMode == SonvaThemeMode.COLORFUL) strings.backgroundRowSubtitle else strings.settingsBgColorfulNote,
              palette = palette,
              testTag = "settings_background_tile",
              onClick = onOpenBackgroundEditor,
            )

            HorizontalDivider(color = palette.border.copy(alpha = 0.55f))

            Column(
              modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Language, contentDescription = null, tint = accent, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                  Text(strings.languageSetting, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                  Text(language.displayLabel, style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                }
              }
              PegelWrapRow(horizontalSpacing = 8.dp, verticalSpacing = 6.dp) {
                AppLanguage.entries.forEach { lang ->
                  val selected = language == lang
                  FilterChip(
                    selected = selected,
                    onClick = { onSetLanguage(lang) },
                    label = { Text(lang.displayLabel, style = MaterialTheme.typography.labelMedium) },
                    colors = FilterChipDefaults.filterChipColors(
                      selectedContainerColor = accent.copy(alpha = 0.22f),
                      selectedLabelColor = palette.textPrimary,
                      containerColor = palette.innerPillFill,
                      labelColor = palette.textSecondary,
                    ),
                    modifier = Modifier.testTag("settings_lang_${lang.code}"),
                  )
                }
              }
            }
          }
        }

        // Section 2: Library & Storage Cache
        SettingsSectionLabel(strings.settingsSecLibraryStorage, palette.textSecondary)
        GlassCard(
          fillColor = palette.cardFill,
          borderColor = palette.border,
          shape = RoundedCornerShape(24.dp),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              Icon(Icons.Rounded.Refresh, contentDescription = null, tint = accent, modifier = Modifier.size(22.dp))
              Column(modifier = Modifier.weight(1f)) {
                Text(strings.settingsRescanLibrary, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                Text(
                  text = String.format(strings.settingsLibraryCountsFmt, audioCount, videoCount),
                  style = MaterialTheme.typography.bodySmall,
                  color = palette.textSecondary,
                )
              }
              Button(
                enabled = !isRescanning,
                onClick = {
                  onRescanLibrary()
                  scope.launch { snackbarHostState.showSnackbar(strings.settingsRescanSuccess) }
                },
                colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = palette.accentOnPrimary),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                modifier = Modifier.height(40.dp).testTag("settings_rescan_btn"),
              ) {
                if (isRescanning) {
                  CircularProgressIndicator(
                    color = palette.accentOnPrimary,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(16.dp),
                  )
                } else {
                  Text(strings.retryBtn, style = MaterialTheme.typography.labelLarge)
                }
              }
            }

            HorizontalDivider(color = palette.border.copy(alpha = 0.55f))

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
              Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Timer, contentDescription = null, tint = accent, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(12.dp))
                Text(
                  text = strings.settingsShortFilterTitle,
                  style = MaterialTheme.typography.titleSmall,
                  fontWeight = FontWeight.SemiBold,
                  color = palette.textPrimary,
                )
              }
              PegelWrapRow(horizontalSpacing = 8.dp, verticalSpacing = 6.dp) {
                listOf(0, 15, 30, 60).forEach { sec ->
                  val selected = minAudioDurationSec == sec
                  FilterChip(
                    selected = selected,
                    onClick = { onSetMinAudioDurationSec(sec) },
                    label = {
                      Text(
                        text = if (sec == 0) strings.settingsShortFilterOff else String.format(strings.settingsShortFilterSecFmt, sec),
                        style = MaterialTheme.typography.labelMedium,
                      )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                      selectedContainerColor = accent.copy(alpha = 0.22f),
                      selectedLabelColor = palette.textPrimary,
                      containerColor = palette.innerPillFill,
                      labelColor = palette.textSecondary,
                    ),
                    modifier = Modifier.testTag("settings_short_filter_$sec"),
                  )
                }
              }
            }

            HorizontalDivider(color = palette.border.copy(alpha = 0.55f))

            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              Icon(Icons.Rounded.CleaningServices, contentDescription = null, tint = accent, modifier = Modifier.size(22.dp))
              Column(modifier = Modifier.weight(1f)) {
                Text(strings.settingsCacheTitle, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                val formattedSize = remember(cacheStats.totalBytes) {
                  Formatter.formatShortFileSize(context, cacheStats.totalBytes)
                }
                Text(
                  text = String.format(strings.settingsCacheSizeFmt, formattedSize),
                  style = MaterialTheme.typography.bodySmall,
                  color = palette.textSecondary,
                )
              }
              OutlinedButton(
                onClick = {
                  onClearCache()
                  scope.launch { snackbarHostState.showSnackbar(strings.settingsCacheClearedMsg) }
                },
                border = BorderStroke(1.dp, palette.border),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                modifier = Modifier.height(40.dp).testTag("settings_clear_cache_btn"),
              ) {
                Text(strings.settingsClearCacheBtn, color = palette.textPrimary, style = MaterialTheme.typography.labelLarge)
              }
            }
          }
        }

        // Section 3: Audio, Playback & Video
        SettingsSectionLabel(strings.settingsSecPlaybackVideo, palette.textSecondary)
        GlassCard(
          fillColor = palette.cardFill,
          borderColor = palette.border,
          shape = RoundedCornerShape(24.dp),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SettingsRowItem(
              icon = Icons.Rounded.GraphicEq,
              title = strings.settingsEqShortcutTitle,
              subtitle = strings.settingsEqShortcutSubtitle,
              palette = palette,
              testTag = "settings_eq_shortcut_tile",
              onClick = onOpenEqualizer,
            )

            HorizontalDivider(color = palette.border.copy(alpha = 0.55f))

            SettingsSwitchRow(
              icon = Icons.Rounded.HeadsetOff,
              title = strings.settingsPauseHeadsetTitle,
              subtitle = strings.settingsPauseHeadsetSubtitle,
              checked = playbackBehavior.pauseOnHeadsetDisconnect,
              palette = palette,
              accent = accent,
              testTag = "settings_pause_headset_switch",
              onCheckedChange = { checked ->
                onUpdatePlaybackBehavior(playbackBehavior.copy(pauseOnHeadsetDisconnect = checked))
              },
            )

            HorizontalDivider(color = palette.border.copy(alpha = 0.55f))

            SettingsSwitchRow(
              icon = Icons.Rounded.History,
              title = strings.settingsRememberPosTitle,
              subtitle = strings.settingsRememberPosSubtitle,
              checked = playbackBehavior.rememberPlaybackPosition,
              palette = palette,
              accent = accent,
              testTag = "settings_remember_pos_switch",
              onCheckedChange = { checked ->
                onUpdatePlaybackBehavior(playbackBehavior.copy(rememberPlaybackPosition = checked))
              },
            )

            HorizontalDivider(color = palette.border.copy(alpha = 0.55f))

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
              Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.AspectRatio, contentDescription = null, tint = accent, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(12.dp))
                Text(strings.settingsVideoResizeTitle, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
              }
              PegelWrapRow(horizontalSpacing = 8.dp, verticalSpacing = 6.dp) {
                listOf(
                  0 to strings.videoResizeFit,
                  1 to strings.videoResizeFill,
                  2 to strings.videoResizeZoom,
                ).forEach { (idx, label) ->
                  FilterChip(
                    selected = playbackBehavior.defaultVideoResizeMode == idx,
                    onClick = { onUpdatePlaybackBehavior(playbackBehavior.copy(defaultVideoResizeMode = idx)) },
                    label = { Text(label, style = MaterialTheme.typography.labelMedium) },
                    colors = FilterChipDefaults.filterChipColors(
                      selectedContainerColor = accent.copy(alpha = 0.22f),
                      selectedLabelColor = palette.textPrimary,
                      containerColor = palette.innerPillFill,
                      labelColor = palette.textSecondary,
                    ),
                    modifier = Modifier.testTag("settings_video_resize_$idx"),
                  )
                }
              }
            }

            HorizontalDivider(color = palette.border.copy(alpha = 0.55f))

            SettingsSwitchRow(
              icon = Icons.Rounded.ScreenRotation,
              title = strings.settingsVideoAutoRotateTitle,
              subtitle = strings.settingsVideoAutoRotateSubtitle,
              checked = playbackBehavior.videoAutoRotateFullscreen,
              palette = palette,
              accent = accent,
              testTag = "settings_video_autorotate_switch",
              onCheckedChange = { checked ->
                onUpdatePlaybackBehavior(playbackBehavior.copy(videoAutoRotateFullscreen = checked))
              },
            )
          }
        }

        // Section 4: Privacy & Hidden Vault
        SettingsSectionLabel(strings.settingsSecPrivacyVault, palette.textSecondary)
        GlassCard(
          fillColor = palette.cardFill,
          borderColor = palette.border,
          shape = RoundedCornerShape(24.dp),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              Icon(Icons.Rounded.Key, contentDescription = null, tint = accent, modifier = Modifier.size(22.dp))
              Column(modifier = Modifier.weight(1f)) {
                Text(strings.hiddenVideosTitle, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                Text(
                  text = if (vaultLockState.isPinConfigured) strings.settingsVaultStatusConfigured else strings.settingsVaultStatusUnset,
                  style = MaterialTheme.typography.bodySmall,
                  color = palette.textSecondary,
                )
              }
              OutlinedButton(
                onClick = {
                  if (vaultLockState.isPinConfigured) showChangePinDialog = true else showSetupPinDialog = true
                },
                border = BorderStroke(1.dp, palette.border),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                modifier = Modifier.height(40.dp).testTag("settings_vault_pin_btn"),
              ) {
                Text(
                  text = if (vaultLockState.isPinConfigured) strings.vaultChangePinTitle else strings.settingsVaultSetupPinBtn,
                  color = palette.textPrimary,
                  style = MaterialTheme.typography.labelLarge,
                )
              }
            }

            if (vaultLockState.biometricAvailable && vaultLockState.isPinConfigured) {
              HorizontalDivider(color = palette.border.copy(alpha = 0.55f))
              SettingsSwitchRow(
                icon = Icons.Rounded.Fingerprint,
                title = strings.vaultBiometricToggle,
                subtitle = strings.vaultBiometricSubtitle,
                checked = vaultLockState.biometricEnabled,
                palette = palette,
                accent = accent,
                testTag = "settings_vault_biometric_switch",
                onCheckedChange = onToggleVaultBiometric,
              )
            }

            HorizontalDivider(color = palette.border.copy(alpha = 0.55f))

            SettingsRowItem(
              icon = Icons.Rounded.Lock,
              title = strings.settingsVaultOpenBtn,
              subtitle = strings.hiddenVaultSubtitle,
              palette = palette,
              testTag = "settings_open_vault_tile",
              onClick = onOpenHiddenVault,
            )

            if (onOpenAura != null) {
              HorizontalDivider(color = palette.border.copy(alpha = 0.55f))
              SettingsRowItem(
                icon = Icons.Rounded.AutoAwesome,
                title = strings.auraSettingsTitle,
                subtitle = strings.auraSettingsSubtitle,
                palette = palette,
                testTag = "settings_aura_tile",
                onClick = onOpenAura,
              )
            }
          }
        }

        // Section 5: Backup, Notifications & About
        SettingsSectionLabel(strings.settingsSecSystemAbout, palette.textSecondary)
        GlassCard(
          fillColor = palette.cardFill,
          borderColor = palette.border,
          shape = RoundedCornerShape(24.dp),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SettingsRowItem(
              icon = Icons.Rounded.Notifications,
              title = strings.notificationsTitle,
              subtitle = strings.chooseNotifTone,
              palette = palette,
              testTag = "settings_notifications_tile",
              onClick = onOpenNotificationSettings,
            )

            HorizontalDivider(color = palette.border.copy(alpha = 0.55f))

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
              Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Backup, contentDescription = null, tint = accent, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                  Text(strings.settingsBackupTitle, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                  Text(strings.settingsBackupSubtitle, style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                }
              }
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
              ) {
                Button(
                  enabled = onExportBackupJson != null,
                  onClick = {
                    val fileName = "sonva_backup_${System.currentTimeMillis()}.json"
                    exportBackupLauncher.launch(fileName)
                  },
                  colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = palette.accentOnPrimary),
                  shape = RoundedCornerShape(12.dp),
                  contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                  modifier = Modifier.weight(1f).height(46.dp).testTag("settings_backup_export_btn"),
                ) {
                  Icon(Icons.Rounded.Upload, contentDescription = null, modifier = Modifier.size(16.dp))
                  Spacer(Modifier.width(6.dp))
                  Text(strings.settingsExportBackupBtn, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
                }
                OutlinedButton(
                  enabled = onImportBackupJson != null,
                  onClick = {
                    importBackupLauncher.launch(arrayOf("application/json", "text/plain"))
                  },
                  border = BorderStroke(1.dp, palette.border),
                  shape = RoundedCornerShape(12.dp),
                  contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                  modifier = Modifier.weight(1f).height(46.dp).testTag("settings_backup_import_btn"),
                ) {
                  Icon(Icons.Rounded.Download, contentDescription = null, tint = palette.textPrimary, modifier = Modifier.size(16.dp))
                  Spacer(Modifier.width(6.dp))
                  Text(strings.settingsImportBackupBtn, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
                }
              }
            }

            HorizontalDivider(color = palette.border.copy(alpha = 0.55f))

            SettingsRowItem(
              icon = Icons.Rounded.Share,
              title = strings.shareApp,
              subtitle = "SONVA • APK",
              palette = palette,
              testTag = "settings_share_app_tile",
              isBusy = isPreparingApkShare,
              onClick = { launchApkShare() },
            )

            HorizontalDivider(color = palette.border.copy(alpha = 0.55f))

            SettingsRowItem(
              icon = Icons.Rounded.Info,
              title = strings.aboutSonva,
              subtitle = String.format(
                strings.settingsAboutVersionFmt,
                BuildConfig.VERSION_NAME,
                BuildConfig.VERSION_CODE,
              ),
              palette = palette,
              testTag = "settings_about_tile",
              onClick = { showAboutDialog = true },
            )
          }
        }

        Spacer(Modifier.height(16.dp))
      }
    }

    SnackbarHost(
      hostState = snackbarHostState,
      modifier = Modifier
        .align(Alignment.BottomCenter)
        .padding(bottom = 12.dp),
    )
  }
}

@Composable
private fun SettingsSectionLabel(title: String, color: Color) {
  Text(
    text = title,
    style = MaterialTheme.typography.labelLarge,
    fontWeight = FontWeight.Bold,
    color = color,
    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
  )
}

@Composable
private fun SettingsSwitchRow(
  icon: ImageVector,
  title: String,
  subtitle: String,
  checked: Boolean,
  palette: SettingsChromePalette,
  accent: Color,
  testTag: String,
  onCheckedChange: (Boolean) -> Unit,
) {
  Row(
    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(22.dp))
    Column(modifier = Modifier.weight(1f)) {
      Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
      Text(subtitle, style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
    }
    Switch(
      checked = checked,
      onCheckedChange = onCheckedChange,
      colors = SwitchDefaults.colors(
        checkedThumbColor = palette.accentOnPrimary,
        checkedTrackColor = accent,
      ),
      modifier = Modifier.testTag(testTag),
    )
  }
}

@Composable
private fun SettingsRowItem(
  icon: ImageVector,
  title: String,
  subtitle: String,
  palette: SettingsChromePalette,
  testTag: String,
  isBusy: Boolean = false,
  onClick: () -> Unit,
) {
  val accent = MaterialTheme.colorScheme.primary
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(14.dp))
      .clickable(enabled = !isBusy, onClick = onClick)
      .padding(vertical = 8.dp, horizontal = 4.dp)
      .testTag(testTag),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Icon(icon, contentDescription = title, tint = accent, modifier = Modifier.size(22.dp))
    Spacer(Modifier.width(12.dp))
    Column(modifier = Modifier.weight(1f)) {
      Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
      Text(subtitle, style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
    }
    if (isBusy) {
      CircularProgressIndicator(
        color = accent,
        strokeWidth = 2.dp,
        modifier = Modifier.size(18.dp),
      )
    } else {
      Icon(
        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
        contentDescription = null,
        tint = palette.textSecondary,
      )
    }
  }
}

@Composable
private fun SetupVaultPinDialog(
  palette: SettingsChromePalette,
  accent: Color,
  onDismiss: () -> Unit,
  onConfirmPin: suspend (String) -> Boolean,
) {
  val strings = LocalSonvaStrings.current
  val scope = rememberCoroutineScope()
  var newPin by remember { mutableStateOf("") }
  var confirmPin by remember { mutableStateOf("") }
  var errorMsg by remember { mutableStateOf<String?>(null) }
  var busy by remember { mutableStateOf(false) }

  AlertDialog(
    onDismissRequest = onDismiss,
    containerColor = palette.dialogSurface,
    titleContentColor = palette.textPrimary,
    textContentColor = palette.textSecondary,
    modifier = Modifier.testTag("settings_setup_pin_dialog"),
    title = { Text(strings.vaultSetupTitle, fontWeight = FontWeight.Bold) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(strings.vaultSetupSubtitle, style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
        OutlinedTextField(
          value = newPin,
          onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) newPin = it },
          label = { Text(strings.vaultNewPinLabel) },
          singleLine = true,
          visualTransformation = PasswordVisualTransformation(),
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
          modifier = Modifier.fillMaxWidth().testTag("settings_setup_pin_input"),
        )
        OutlinedTextField(
          value = confirmPin,
          onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) confirmPin = it },
          label = { Text(strings.vaultConfirmNewPinLabel) },
          singleLine = true,
          visualTransformation = PasswordVisualTransformation(),
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
          modifier = Modifier.fillMaxWidth().testTag("settings_setup_pin_confirm"),
        )
        if (errorMsg != null) {
          Text(errorMsg.orEmpty(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
      }
    },
    confirmButton = {
      TextButton(
        enabled = !busy,
        onClick = {
          if (!HiddenVaultCrypto.isValidPinFormat(newPin)) {
            errorMsg = strings.vaultSetupSubtitle
            return@TextButton
          }
          if (newPin != confirmPin) {
            errorMsg = strings.vaultPinMismatch
            return@TextButton
          }
          busy = true
          scope.launch {
            val ok = onConfirmPin(newPin)
            busy = false
            if (!ok) errorMsg = strings.vaultKeystoreCorruptedTitle
          }
        },
        modifier = Modifier.heightIn(min = 48.dp).testTag("settings_setup_pin_save"),
      ) {
        Text(strings.save, color = accent, fontWeight = FontWeight.Bold)
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
        Text(strings.cancel, color = palette.textSecondary)
      }
    },
  )
}
