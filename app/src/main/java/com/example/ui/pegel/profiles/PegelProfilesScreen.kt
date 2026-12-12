package com.example.ui.pegel.profiles

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.pegel.PegelProfile
import com.example.data.pegel.readDocument
import com.example.data.pegel.shareProfileIntent
import com.example.playback.device.DeviceKind
import com.example.playback.device.OutputDevice
import com.example.ui.pegel.LocalPegelStrings
import com.example.ui.pegel.PegelNameDialog
import com.example.ui.pegel.PegelSectionCard
import com.example.ui.pegel.PegelWrapRow
import com.example.ui.pegel.suggest.PegelSuggestionDialog
import kotlinx.coroutines.launch

@Composable
fun PegelProfilesScreen(
  vm: PegelProfilesViewModel,
) {
  val context = LocalContext.current
  val strings = LocalPegelStrings.current
  val ui by vm.ui.collectAsStateWithLifecycle()

  val scope = rememberCoroutineScope()
  val snackbar = remember { SnackbarHostState() }

  var askNew by rememberSaveable { mutableStateOf(false) }
  var renaming by remember { mutableStateOf<PegelProfile?>(null) }
  var deleting by remember { mutableStateOf<PegelProfile?>(null) }
  var suggestingFor by remember { mutableStateOf<DeviceRow?>(null) }
  var importError by remember { mutableStateOf<String?>(null) }

  val importLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.OpenDocument(),
  ) { uri ->
    if (uri == null) return@rememberLauncherForActivityResult
    scope.launch {
      val text = readDocument(context, uri)
      if (text == null) {
        importError = strings.backupErrorRead
        return@launch
      }
      vm.importProfile(text).fold(
        onSuccess = { snackbar.showSnackbar(strings.profilesImported) },
        onFailure = { importError = strings.backupErrorText(it, expectingBackup = false) },
      )
    }
  }

  Scaffold(
    snackbarHost = { SnackbarHost(snackbar) },
    contentWindowInsets = WindowInsets(0, 0, 0, 0),
    containerColor = Color.Transparent,
  ) { innerPadding ->
    Column(
      modifier = Modifier
        .fillMaxSize()
        .verticalScroll(rememberScrollState())
        .padding(innerPadding)
        .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      val modifiedRow = ui.activeModified
      val lastChangedName = remember { arrayOf("") }
      if (modifiedRow != null) lastChangedName[0] = modifiedRow.profile.name

      AnimatedVisibility(
        visible = modifiedRow != null,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically(),
      ) {
        PegelChangedBanner(
          name = modifiedRow?.profile?.name ?: lastChangedName[0],
          onSave = vm::save,
          onDiscard = vm::discard,
        )
      }

      PegelSectionCard(
        title = strings.profilesSection,
        icon = Icons.Rounded.BookmarkBorder,
        index = 0,
      ) {
        if (ui.profiles.isEmpty()) {
          Text(
            text = strings.profilesEmpty,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
              .padding(vertical = 4.dp)
              .testTag("pegel_profiles_empty"),
          )
        } else {
          ui.profiles.forEachIndexed { idx, row ->
            if (idx > 0) {
              HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
            PegelProfileItem(
              row = row,
              onSelect = { vm.load(row.profile.id) },
              onRename = { renaming = row.profile },
              onDelete = { deleting = row.profile },
              onShare = {
                scope.launch {
                  val text = vm.profileText(row.profile.id) ?: return@launch
                  val intent = Intent.createChooser(
                    shareProfileIntent(context, row.profile.name, text),
                    strings.profilesShareTitle,
                  )
                  runCatching { context.startActivity(intent) }
                }
              },
            )
          }
        }
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          FilledTonalButton(
            onClick = { askNew = true },
            modifier = Modifier.testTag("pegel_save_new_profile_btn"),
          ) {
            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(strings.profilesSaveNew, maxLines = 1, overflow = TextOverflow.Ellipsis)
          }
        }
        TextButton(
          onClick = { importLauncher.launch(arrayOf("*/*")) },
          modifier = Modifier.testTag("pegel_import_profile_btn"),
        ) {
          Icon(Icons.Rounded.FileDownload, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text(strings.profilesImport)
        }
      }

      PegelSectionCard(
        title = strings.devicesSection,
        icon = Icons.Rounded.Headphones,
        index = 1,
      ) {
        Text(
          text = strings.devicesHint,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ui.devices.forEachIndexed { idx, dev ->
          if (idx > 0) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
          }
          PegelDeviceItem(
            row = dev,
            profiles = ui.rawProfiles,
            onBind = { profileId -> vm.bind(dev, profileId) },
            onForget = { vm.forget(dev.key) },
            onSuggest = { suggestingFor = dev },
          )
        }
        val duplicateLabels = ui.devices
          .map { strings.deviceLabel(it.label, it.kind) }
          .groupingBy { it }
          .eachCount()
          .any { it.value > 1 }
        if (duplicateLabels) {
          Text(
            text = strings.devicesSameNameHint,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
          )
        }
      }
    }
  }

  if (askNew) {
    PegelNameDialog(
      title = strings.profilesSaveAsTitle,
      onDismiss = { askNew = false },
      onConfirm = vm::saveAs,
    )
  }

  renaming?.let { profile ->
    PegelNameDialog(
      title = strings.profilesRenameTitle,
      initial = profile.name,
      onDismiss = { renaming = null },
      onConfirm = { newName -> vm.rename(profile.id, newName) },
    )
  }

  deleting?.let { profile ->
    AlertDialog(
      onDismissRequest = { deleting = null },
      title = { Text(strings.profilesDeleteTitle(profile.name)) },
      text = { Text(strings.profilesDeleteText) },
      confirmButton = {
        TextButton(
          onClick = { vm.delete(profile.id); deleting = null },
          modifier = Modifier.testTag("pegel_delete_profile_confirm"),
        ) { Text(strings.profilesDelete) }
      },
      dismissButton = {
        TextButton(onClick = { deleting = null }) { Text(strings.dialogCancel) }
      },
    )
  }

  suggestingFor?.let { row ->
    PegelSuggestionDialog(
      device = OutputDevice(
        key = row.key,
        label = row.label,
        kind = row.kind,
        productName = row.label.takeIf { row.kind != DeviceKind.SPEAKER },
        isDefaultSpeaker = row.key == OutputDevice.SPEAKER_KEY,
      ),
      active = row.connected,
      onClose = { suggestingFor = null },
    )
  }

  importError?.let { msg ->
    AlertDialog(
      onDismissRequest = { importError = null },
      text = { Text(msg) },
      confirmButton = {
        TextButton(onClick = { importError = null }) { Text(strings.dialogOk) }
      },
    )
  }
}

@Composable
private fun PegelChangedBanner(
  name: String,
  onSave: () -> Unit,
  onDiscard: () -> Unit,
) {
  val strings = LocalPegelStrings.current
  Surface(
    color = MaterialTheme.colorScheme.tertiaryContainer,
    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
    shape = MaterialTheme.shapes.large,
    modifier = Modifier
      .fillMaxWidth()
      .testTag("pegel_dirty_profile_banner"),
  ) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Text(
        text = strings.profilesChangedTitle(name),
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
      )
      Text(
        text = strings.profilesChangedText,
        style = MaterialTheme.typography.bodyMedium,
      )
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
          onClick = onSave,
          modifier = Modifier.testTag("pegel_profile_save_changes_btn"),
        ) { Text(strings.profilesSave) }
        TextButton(
          onClick = onDiscard,
          modifier = Modifier.testTag("pegel_profile_discard_changes_btn"),
        ) { Text(strings.profilesDiscard) }
      }
    }
  }
}

@Composable
private fun PegelProfileItem(
  row: ProfileRow,
  onSelect: () -> Unit,
  onRename: () -> Unit,
  onDelete: () -> Unit,
  onShare: () -> Unit,
) {
  val strings = LocalPegelStrings.current
  var menuOpen by rememberSaveable { mutableStateOf(false) }

  Row(
    modifier = Modifier
      .fillMaxWidth()
      .clickable(onClick = onSelect)
      .padding(vertical = 8.dp)
      .testTag("pegel_profile_item_${row.profile.id}"),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Icon(
      imageVector = Icons.Rounded.Check,
      contentDescription = null,
      tint = if (row.active) MaterialTheme.colorScheme.primary else Color.Transparent,
    )
    Spacer(Modifier.width(12.dp))
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
          text = row.profile.name,
          style = MaterialTheme.typography.bodyLarge,
          fontWeight = if (row.active) FontWeight.SemiBold else FontWeight.Normal,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f, fill = false),
        )
        if (row.active) {
          PegelStatusChip(
            text = strings.profilesActive,
            bg = MaterialTheme.colorScheme.primaryContainer,
            fg = MaterialTheme.colorScheme.onPrimaryContainer,
          )
        }
        if (row.modified) {
          PegelStatusChip(
            text = strings.profilesModified,
            bg = MaterialTheme.colorScheme.tertiaryContainer,
            fg = MaterialTheme.colorScheme.onTertiaryContainer,
          )
        }
      }
      if (row.boundDevices.isNotEmpty()) {
        val deviceNames = row.boundDevices.joinToString(", ") { strings.deviceLabel(it.label, it.kind) }
        Text(
          text = strings.profilesBoundTo(deviceNames),
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
    Box {
      IconButton(
        onClick = { menuOpen = true },
        modifier = Modifier.testTag("pegel_profile_menu_${row.profile.id}"),
      ) {
        Icon(Icons.Rounded.MoreVert, contentDescription = strings.profilesMore(row.profile.name))
      }
      DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
        DropdownMenuItem(
          text = { Text(strings.profilesShare) },
          leadingIcon = { Icon(Icons.Rounded.Share, contentDescription = null) },
          onClick = { menuOpen = false; onShare() },
          modifier = Modifier.testTag("pegel_profile_share_${row.profile.id}"),
        )
        DropdownMenuItem(
          text = { Text(strings.profilesRename) },
          leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
          onClick = { menuOpen = false; onRename() },
          modifier = Modifier.testTag("pegel_profile_rename_${row.profile.id}"),
        )
        DropdownMenuItem(
          text = { Text(strings.profilesDelete) },
          leadingIcon = { Icon(Icons.Rounded.DeleteOutline, contentDescription = null) },
          onClick = { menuOpen = false; onDelete() },
          modifier = Modifier.testTag("pegel_profile_delete_${row.profile.id}"),
        )
      }
    }
  }
}

@Composable
private fun PegelDeviceItem(
  row: DeviceRow,
  profiles: List<PegelProfile>,
  onBind: (Long?) -> Unit,
  onForget: () -> Unit,
  onSuggest: () -> Unit,
) {
  val strings = LocalPegelStrings.current
  var pickOpen by rememberSaveable { mutableStateOf(false) }

  val icon = when (row.kind) {
    DeviceKind.SPEAKER -> Icons.Rounded.Smartphone
    DeviceKind.WIRED -> Icons.Rounded.Headphones
    DeviceKind.USB -> Icons.Rounded.Usb
    DeviceKind.BLUETOOTH -> Icons.Rounded.BluetoothAudio
    DeviceKind.OTHER -> Icons.Rounded.Speaker
  }
  val label = strings.deviceLabel(row.label, row.kind)
  val boundName = profiles.firstOrNull { it.id == row.profileId }?.name

  Column(
    modifier = Modifier
      .fillMaxWidth()
      .padding(vertical = 8.dp)
      .testTag("pegel_device_item_${row.key}"),
    verticalArrangement = Arrangement.spacedBy(4.dp),
  ) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Icon(
        imageVector = icon,
        contentDescription = null,
        tint = if (row.connected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Spacer(Modifier.width(12.dp))
      Text(
        text = label,
        style = MaterialTheme.typography.bodyLarge,
        fontWeight = if (row.connected) FontWeight.SemiBold else FontWeight.Normal,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f),
      )
      if (row.connected) {
        Icon(
          imageVector = Icons.Rounded.Check,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.primary,
          modifier = Modifier.size(18.dp),
        )
      }
    }
    PegelWrapRow(
      horizontalSpacing = 4.dp,
      verticalSpacing = 2.dp,
    ) {
      Box {
        TextButton(
          onClick = { pickOpen = true },
          modifier = Modifier.testTag("pegel_device_bind_btn_${row.key}"),
        ) {
          Text(boundName ?: strings.devicesNoProfile)
          Spacer(Modifier.width(4.dp))
          Icon(Icons.Rounded.ExpandMore, contentDescription = null, modifier = Modifier.size(18.dp))
        }
        DropdownMenu(expanded = pickOpen, onDismissRequest = { pickOpen = false }) {
          DropdownMenuItem(
            text = { Text(strings.devicesNoProfile) },
            onClick = { pickOpen = false; onBind(null) },
          )
          profiles.forEach { profile ->
            DropdownMenuItem(
              text = { Text(profile.name) },
              leadingIcon = if (profile.id == row.profileId) {
                { Icon(Icons.Rounded.Check, contentDescription = null) }
              } else {
                null
              },
              onClick = { pickOpen = false; onBind(profile.id) },
            )
          }
        }
      }
      TextButton(
        onClick = onSuggest,
        modifier = Modifier.testTag("pegel_device_suggest_btn_${row.key}"),
      ) {
        Text(strings.devicesSuggest)
      }
      if (row.forgettable) {
        TextButton(
          onClick = onForget,
          modifier = Modifier.testTag("pegel_device_forget_btn_${row.key}"),
        ) {
          Text(strings.devicesForget)
        }
      }
    }
  }
}

@Composable
private fun PegelStatusChip(text: String, bg: Color, fg: Color) {
  Surface(
    color = bg,
    contentColor = fg,
    shape = MaterialTheme.shapes.small,
  ) {
    Text(
      text = text,
      style = MaterialTheme.typography.labelSmall,
      modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
    )
  }
}
