package com.example.ui.pegel.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.pegel.BackupCodec
import com.example.data.pegel.BackupData
import com.example.data.pegel.backupFileName
import com.example.data.pegel.readDocument
import com.example.data.pegel.writeDocument
import com.example.playback.MediaEngineHolder
import com.example.ui.pegel.LocalPegelStrings
import com.example.ui.pegel.PegelSectionCard
import kotlinx.coroutines.launch

@Composable
fun PegelBackupSection(
  index: Int,
  notify: (String) -> Unit,
) {
  val context = LocalContext.current
  val strings = LocalPegelStrings.current
  val repo = remember(context) { MediaEngineHolder.ensurePegelRepository(context) }
  val scope = rememberCoroutineScope()

  var pendingRestore by remember { mutableStateOf<BackupData?>(null) }
  var error by remember { mutableStateOf<String?>(null) }

  val exportLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.CreateDocument("application/json"),
  ) { uri ->
    if (uri == null) return@rememberLauncherForActivityResult
    scope.launch {
      val text = repo.backupText()
      val ok = writeDocument(context, uri, text)
      notify(if (ok) strings.backupExported else strings.backupExportFailed)
    }
  }

  val importLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.OpenDocument(),
  ) { uri ->
    if (uri == null) return@rememberLauncherForActivityResult
    scope.launch {
      val text = readDocument(context, uri)
      if (text == null) {
        error = strings.backupErrorRead
        return@launch
      }
      BackupCodec.decode(text).fold(
        onSuccess = { pendingRestore = it },
        onFailure = { error = strings.backupErrorText(it, expectingBackup = true) },
      )
    }
  }

  PegelSectionCard(title = strings.settingsBackup, icon = Icons.Rounded.SaveAlt, index = index) {
    Text(
      text = strings.backupHint,
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      Button(
        onClick = { exportLauncher.launch(backupFileName()) },
        modifier = Modifier.testTag("pegel_backup_export_btn"),
      ) { Text(strings.backupExport) }
      OutlinedButton(
        onClick = { importLauncher.launch(arrayOf("*/*")) },
        modifier = Modifier.testTag("pegel_backup_restore_btn"),
      ) { Text(strings.backupRestore) }
    }
  }

  pendingRestore?.let { data ->
    AlertDialog(
      onDismissRequest = { pendingRestore = null },
      title = { Text(strings.backupConfirmTitle) },
      text = { Text(strings.backupConfirmText(data.profiles.size, data.presets.size)) },
      confirmButton = {
        TextButton(
          onClick = {
            pendingRestore = null
            scope.launch {
              repo.importAll(data)
              MediaEngineHolder.syncFromRepositorySnapshot(repo.store.readSnapshot())
              notify(strings.backupRestored)
            }
          },
          modifier = Modifier.testTag("pegel_backup_restore_confirm_btn"),
        ) { Text(strings.backupConfirmAction) }
      },
      dismissButton = {
        TextButton(onClick = { pendingRestore = null }) { Text(strings.dialogCancel) }
      },
    )
  }

  error?.let { msg ->
    AlertDialog(
      onDismissRequest = { error = null },
      text = { Text(msg) },
      confirmButton = {
        TextButton(onClick = { error = null }) { Text(strings.dialogOk) }
      },
    )
  }
}
