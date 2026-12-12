package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.launch
import coil.compose.AsyncImage
import com.example.data.model.BackgroundSettings
import com.example.data.model.NotificationSettings
import com.example.data.model.NotificationToneOption
import com.example.data.model.SonvaThemeMode
import com.example.playback.NewAudioNotificationHelper
import com.example.ui.components.GlassAppBar
import com.example.ui.components.GlassCard
import com.example.ui.components.findActivity
import com.example.ui.components.openAppDetailsSettings
import com.example.ui.i18n.LocalSonvaStrings
import com.example.ui.theme.LocalSonvaGlass
import com.example.ui.theme.SonvaGlassTokens
import java.io.File
import kotlin.math.roundToInt

@Immutable
internal data class SettingsChromePalette(
  val cardFill: Color,
  val innerPillFill: Color,
  val border: Color,
  val textPrimary: Color,
  val textSecondary: Color,
  val accentOnPrimary: Color,
  val dialogSurface: Color,
  val secondaryButtonFill: Color,
)

internal fun resolveSettingsChromePalette(
  glass: SonvaGlassTokens,
  accent: Color,
): SettingsChromePalette {
  val onAccent = if (accent.luminance() > 0.52f) Color(0xFF0F172A) else Color.White
  return when (glass.themeMode) {
    SonvaThemeMode.LIGHT -> SettingsChromePalette(
      cardFill = Color(0xFFFFFFFF).copy(alpha = 0.88f),
      innerPillFill = Color(0xFFF1F5F9),
      border = Color(0xFF0F172A).copy(alpha = 0.12f),
      textPrimary = Color(0xFF0F172A),
      textSecondary = Color(0xFF475569),
      accentOnPrimary = onAccent,
      dialogSurface = Color(0xFFF8FAFC),
      secondaryButtonFill = Color(0xFFE2E8F0),
    )
    SonvaThemeMode.DARK -> SettingsChromePalette(
      cardFill = Color(0xFF0D0E13).copy(alpha = 0.94f),
      innerPillFill = Color(0xFF151821),
      border = Color.White.copy(alpha = 0.12f),
      textPrimary = Color(0xFFF6F8FC),
      textSecondary = Color(0xFFA6B2C7),
      accentOnPrimary = onAccent,
      dialogSurface = Color(0xFF12141C),
      secondaryButtonFill = Color(0xFF202430),
    )
    SonvaThemeMode.COLORFUL -> SettingsChromePalette(
      cardFill = glass.cardFill,
      innerPillFill = glass.pillFill,
      border = glass.cardBorder,
      textPrimary = glass.textPrimary,
      textSecondary = glass.textSecondary,
      accentOnPrimary = onAccent,
      dialogSurface = Color(0xFF151D30),
      secondaryButtonFill = Color.White.copy(alpha = 0.14f),
    )
  }
}

@Composable
fun BackgroundEditorScreen(
  settings: BackgroundSettings,
  onSave: (pickedUri: Uri?, keepExisting: Boolean, opacity: Float, blur: Float, accentArgb: Long) -> Unit,
  onResetDefault: () -> Unit,
  onBack: () -> Unit,
  themeMode: SonvaThemeMode = LocalSonvaGlass.current.themeMode,
  onActivateColorfulMode: () -> Unit = {},
) {
  val strings = LocalSonvaStrings.current
  val glass = LocalSonvaGlass.current
  val accent = MaterialTheme.colorScheme.primary
  val palette = remember(glass.themeMode, accent) { resolveSettingsChromePalette(glass, accent) }

  var pickedUri by remember { mutableStateOf<Uri?>(null) }
  var keepExisting by remember(settings.imagePath) { mutableStateOf(settings.imagePath != null) }
  var opacity by remember(settings.opacity) { mutableFloatStateOf(settings.opacity) }
  var blur by remember(settings.blur) { mutableFloatStateOf(settings.blur) }

  // Zero-permission Android Photo Picker (Google Play policy compliant)
  val photoPickerLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.PickVisualMedia()
  ) { uri ->
    if (uri != null) {
      pickedUri = uri
      keepExisting = true
    }
  }

  val existingFile = remember(settings.imagePath, keepExisting) {
    if (keepExisting) {
      settings.imagePath?.takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf { it.exists() }
    } else null
  }
  val hasCustomImage = pickedUri != null || existingFile != null

  Column(
    modifier = Modifier
      .fillMaxSize()
      .navigationBarsPadding(),
  ) {
    GlassAppBar(
      title = strings.backgroundEditorTitle,
      subtitle = if (themeMode != SonvaThemeMode.COLORFUL) strings.settingsBgColorfulNote else null,
      showBack = true,
      onBackClick = onBack,
    )

    BoxWithConstraints(
      modifier = Modifier
        .weight(1f)
        .fillMaxWidth(),
    ) {
      val useScrollFallback = maxHeight < 440.dp
      Column(
        modifier = if (useScrollFallback) {
          Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
        } else {
          Modifier.fillMaxSize()
        },
      ) {
        Spacer(Modifier.height(6.dp))

        // Large Rounded Background Preview Box (tap to pick image)
        val previewShape = RoundedCornerShape(24.dp)
        Box(
          modifier = Modifier
            .then(
              if (useScrollFallback) Modifier.height(180.dp) else Modifier.weight(1f)
            )
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
        .clip(previewShape)
        .border(1.dp, palette.border, previewShape)
        .clickable {
          photoPickerLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
          )
        }
        .testTag("bg_preview_card"),
      contentAlignment = Alignment.Center,
    ) {
      if (hasCustomImage) {
        val imageModel: Any? = pickedUri ?: existingFile
        AsyncImage(
          model = imageModel,
          contentDescription = strings.backgroundPreviewTitle,
          contentScale = ContentScale.Crop,
          modifier = Modifier
            .fillMaxSize()
            .let { base -> if (blur > 0.5f) base.blur(blur.dp) else base },
        )
        Box(
          modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = opacity.coerceIn(0f, 0.85f))),
        )
        Surface(
          shape = RoundedCornerShape(50),
          color = Color.Black.copy(alpha = 0.60f),
          border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f)),
          modifier = Modifier
            .align(Alignment.BottomCenter)
            .padding(bottom = 16.dp),
        ) {
          Text(
            text = strings.backgroundTapToChange,
            style = MaterialTheme.typography.bodySmall,
            color = Color.White,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
          )
        }
      } else {
        Box(
          modifier = Modifier
            .fillMaxSize()
            .background(
              if (glass.isLight) {
                palette.innerPillFill.copy(alpha = (0.85f - opacity * 0.25f).coerceIn(0.45f, 0.96f))
              } else {
                Color.Black.copy(alpha = (0.58f + opacity * 0.35f).coerceIn(0.45f, 0.92f))
              }
            ),
        )
        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.Center,
          modifier = Modifier.padding(horizontal = 24.dp),
        ) {
          Text(
            text = strings.backgroundPreviewTitle,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = palette.textPrimary,
            textAlign = TextAlign.Center,
          )
          Spacer(Modifier.height(10.dp))
          Text(
            text = strings.backgroundPreviewSubtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = palette.textSecondary,
            textAlign = TextAlign.Center,
          )
        }
      }
    }

    Spacer(Modifier.height(20.dp))

    // Opacity & Blur Sliders with theme-aware contrast
    GlassCard(
      fillColor = palette.cardFill,
      borderColor = palette.border,
      shape = RoundedCornerShape(20.dp),
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 20.dp),
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Text(
            text = strings.opacityShort,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Medium,
            color = palette.textPrimary,
            modifier = Modifier.widthIn(min = 64.dp),
          )
          Slider(
            value = opacity,
            onValueChange = { opacity = it },
            valueRange = 0f..0.85f,
            colors = SliderDefaults.colors(
              thumbColor = accent,
              activeTrackColor = accent,
              inactiveTrackColor = palette.textSecondary.copy(alpha = 0.25f),
            ),
            modifier = Modifier
              .weight(1f)
              .testTag("bg_opacity_slider"),
          )
          Text(
            text = "${(opacity * 100f).roundToInt()}%",
            style = MaterialTheme.typography.bodyMedium,
            color = palette.textPrimary,
            textAlign = TextAlign.End,
            modifier = Modifier.widthIn(min = 42.dp),
          )
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Text(
            text = strings.blurShort,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Medium,
            color = palette.textPrimary,
            modifier = Modifier.widthIn(min = 64.dp),
          )
          Slider(
            value = blur,
            onValueChange = { blur = it },
            valueRange = 0f..20f,
            colors = SliderDefaults.colors(
              thumbColor = accent,
              activeTrackColor = accent,
              inactiveTrackColor = palette.textSecondary.copy(alpha = 0.25f),
            ),
            modifier = Modifier
              .weight(1f)
              .testTag("bg_blur_slider"),
          )
          Text(
            text = "${((blur / 20f) * 100f).roundToInt()}%",
            style = MaterialTheme.typography.bodyMedium,
            color = palette.textPrimary,
            textAlign = TextAlign.End,
            modifier = Modifier.widthIn(min = 42.dp),
          )
        }
      }
    }

    Spacer(Modifier.height(18.dp))

    // Bottom Action Buttons: Save + Remove
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 20.dp)
        .padding(bottom = 20.dp),
      horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Button(
        onClick = {
          onSave(pickedUri, keepExisting, opacity, blur, settings.accentColorArgb)
          if (hasCustomImage && themeMode != SonvaThemeMode.COLORFUL) {
            onActivateColorfulMode()
          }
          onBack()
        },
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(
          containerColor = accent,
          contentColor = palette.accentOnPrimary,
        ),
        contentPadding = PaddingValues(horizontal = 28.dp),
        modifier = Modifier
          .height(48.dp)
          .testTag("bg_save_btn"),
      ) {
        Text(
          text = strings.save,
          style = MaterialTheme.typography.titleSmall,
          fontWeight = FontWeight.Bold,
        )
      }

      Button(
        onClick = {
          pickedUri = null
          keepExisting = false
          opacity = 0.28f
          blur = 0f
          onResetDefault()
        },
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(
          containerColor = palette.secondaryButtonFill,
          contentColor = palette.textPrimary,
        ),
        contentPadding = PaddingValues(horizontal = 28.dp),
        modifier = Modifier
          .height(48.dp)
          .testTag("bg_reset_image_btn"),
      ) {
        Text(
          text = strings.removeShort,
          style = MaterialTheme.typography.titleSmall,
          fontWeight = FontWeight.Bold,
        )
      }
    }
      }
    }
  }
}

@Composable
fun NotificationsSettingsScreen(
  settings: NotificationSettings,
  onUpdate: (NotificationSettings) -> Unit,
  onBack: () -> Unit,
) {
  val strings = LocalSonvaStrings.current
  val glass = LocalSonvaGlass.current
  val accent = MaterialTheme.colorScheme.primary
  val palette = remember(glass.themeMode, accent) { resolveSettingsChromePalette(glass, accent) }
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val snackbarHostState = remember { SnackbarHostState() }
  var showPermSettingsDialog by remember { mutableStateOf(false) }

  var notifPermissionGranted by remember {
    mutableStateOf(
      Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED
    )
  }

  val notifPermLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.RequestPermission()
  ) { granted ->
    notifPermissionGranted = granted
    if (!granted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      val act = context.findActivity()
      if (act != null && !ActivityCompat.shouldShowRequestPermissionRationale(act, Manifest.permission.POST_NOTIFICATIONS)) {
        showPermSettingsDialog = true
      }
    }
  }

  LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
    notifPermissionGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
      ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
      PackageManager.PERMISSION_GRANTED
  }

  if (showPermSettingsDialog) {
    AlertDialog(
      onDismissRequest = { showPermSettingsDialog = false },
      containerColor = palette.dialogSurface,
      titleContentColor = palette.textPrimary,
      textContentColor = palette.textSecondary,
      title = { Text(strings.notificationsTitle, fontWeight = FontWeight.Bold) },
      text = { Text(strings.openAppSettingsHint) },
      confirmButton = {
        TextButton(onClick = {
          showPermSettingsDialog = false
          context.openAppDetailsSettings(strings.actionUnavailableMsg)
        }) {
          Text(strings.openSettings, color = accent, fontWeight = FontWeight.Bold)
        }
      },
      dismissButton = {
        TextButton(onClick = { showPermSettingsDialog = false }) {
          Text(strings.cancel, color = palette.textSecondary)
        }
      },
    )
  }

  Box(modifier = Modifier.fillMaxSize().navigationBarsPadding()) {
  Column(modifier = Modifier.fillMaxSize()) {
    GlassAppBar(
      title = strings.notificationsTitle,
      showBack = true,
      onBackClick = onBack,
    )

    Column(
      modifier = Modifier
        .weight(1f)
        .padding(horizontal = 14.dp)
        .verticalScroll(rememberScrollState()),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      // Live Android 13+ POST_NOTIFICATIONS permission status card
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        GlassCard(
          fillColor = if (notifPermissionGranted) palette.cardFill else accent.copy(alpha = 0.14f),
          borderColor = if (notifPermissionGranted) palette.border else accent.copy(alpha = 0.45f),
          modifier = Modifier.fillMaxWidth().testTag("notif_permission_card"),
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            Icon(
              imageVector = if (notifPermissionGranted) Icons.Rounded.CheckCircle else Icons.Rounded.NotificationsActive,
              contentDescription = null,
              tint = if (notifPermissionGranted) Color(0xFF22C55E) else accent,
              modifier = Modifier.size(24.dp),
            )
            Text(
              text = if (notifPermissionGranted) strings.notifPermGrantedLabel else strings.notifPermMissingLabel,
              style = MaterialTheme.typography.bodyMedium,
              color = palette.textPrimary,
              modifier = Modifier.weight(1f),
            )
            if (!notifPermissionGranted) {
              Button(
                onClick = { notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                colors = ButtonDefaults.buttonColors(
                  containerColor = accent,
                  contentColor = palette.accentOnPrimary,
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                modifier = Modifier.testTag("notif_grant_perm_btn"),
              ) {
                Text(strings.notifPermGrantBtn, style = MaterialTheme.typography.labelLarge)
              }
            }
          }
        }
      }

      GlassCard(
        fillColor = palette.cardFill,
        borderColor = palette.border,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(
          modifier = Modifier.padding(14.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Text(
              strings.enableNewSongNotif,
              style = MaterialTheme.typography.titleSmall,
              color = palette.textPrimary,
              modifier = Modifier.weight(1f),
            )
            Switch(
              checked = settings.enabled,
              onCheckedChange = { onUpdate(settings.copy(enabled = it)) },
              colors = SwitchDefaults.colors(
                checkedThumbColor = palette.accentOnPrimary,
                checkedTrackColor = accent,
              ),
              modifier = Modifier.testTag("notif_enable_switch"),
            )
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Text(
              strings.notifSoundEnabled,
              style = MaterialTheme.typography.titleSmall,
              color = palette.textPrimary,
              modifier = Modifier.weight(1f),
            )
            Switch(
              checked = settings.soundEnabled,
              enabled = settings.enabled,
              onCheckedChange = { onUpdate(settings.copy(soundEnabled = it)) },
              colors = SwitchDefaults.colors(
                checkedThumbColor = palette.accentOnPrimary,
                checkedTrackColor = accent,
              ),
              modifier = Modifier.testTag("notif_sound_switch"),
            )
          }
        }
      }

      Text(
        strings.chooseNotifTone,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        color = palette.textPrimary,
      )

      NotificationToneOption.entries.forEach { option ->
        val selected = settings.toneKey == option.key
        GlassCard(
          fillColor = if (selected) accent.copy(alpha = 0.20f) else palette.cardFill,
          borderColor = if (selected) accent else palette.border,
          onClick = { onUpdate(settings.copy(toneKey = option.key)) },
          modifier = Modifier.fillMaxWidth().testTag("notif_tone_${option.key}"),
        ) {
          Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = option.titleFor(strings.language),
                style = MaterialTheme.typography.titleSmall,
                color = palette.textPrimary,
                fontWeight = FontWeight.Bold,
              )
              Text(
                text = option.subtitleFor(strings.language),
                style = MaterialTheme.typography.bodySmall,
                color = palette.textSecondary,
              )
            }
            IconButton(
              onClick = { NewAudioNotificationHelper.previewTone(context, option.key) },
              modifier = Modifier.size(48.dp).testTag("notif_preview_${option.key}"),
            ) {
              Icon(Icons.Rounded.VolumeUp, contentDescription = strings.testTone, tint = accent)
            }
          }
        }
      }

      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        OutlinedButton(
          onClick = {
            val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
              putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
              addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching {
              context.startActivity(intent)
            }.onFailure {
              scope.launch { snackbarHostState.showSnackbar(strings.actionUnavailableMsg) }
            }
          },
          border = BorderStroke(1.dp, palette.border),
          modifier = Modifier.fillMaxWidth().height(48.dp).testTag("notif_os_settings_btn"),
        ) {
          Text(strings.openSettings, color = palette.textPrimary)
        }
      }

      Spacer(Modifier.height(12.dp))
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
