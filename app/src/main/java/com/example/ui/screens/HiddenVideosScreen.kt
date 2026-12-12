package com.example.ui.screens

import android.app.Activity
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.HiddenVaultLockState
import com.example.data.model.VideoAccessState
import com.example.data.model.VideoItem
import com.example.data.model.VideoSortField
import com.example.data.model.VideoSortSpec
import com.example.data.model.VideoViewMode
import com.example.ui.components.GlassAppBar
import com.example.ui.i18n.LocalSonvaStrings
import com.example.ui.theme.LocalSonvaGlass
import com.example.ui.viewmodel.PinChangeResult
import com.example.ui.viewmodel.PinVerifyResult
import com.example.ui.viewmodel.VideoOrderCommitResult

@Composable
fun FlagSecureEffect(
  enabled: Boolean,
  manageStandalone: Boolean = true,
) {
  val context = LocalContext.current
  val activity = context as? Activity
  if (manageStandalone && activity != null) {
    DisposableEffect(activity, enabled) {
      val window = activity.window
      if (enabled) {
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
      } else {
        window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
      }
      onDispose {
        if (enabled) {
          window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
      }
    }
  }
}

@Composable
fun HiddenVideosScreen(
  hiddenVideos: List<VideoItem>,
  lockState: HiddenVaultLockState,
  videoAccessState: VideoAccessState,
  selectionMode: Boolean,
  selectedUris: Set<String>,
  onBack: () -> Unit,
  onGrantPermission: () -> Unit,
  onPlayHiddenVideo: (VideoItem) -> Unit,
  onUnhideVideos: (Set<String>) -> Unit,
  onExcludeVideosFromApp: (Set<String>) -> Unit,
  onEnterSelectionMode: () -> Unit,
  onExitSelectionMode: () -> Unit,
  onToggleSelection: (String) -> Unit,
  onSelectAll: () -> Unit,
  onVerifyPin: suspend (String) -> PinVerifyResult,
  onSetupPin: suspend (String) -> Boolean,
  onChangePin: suspend (String, String) -> PinChangeResult,
  onRecoverPinAfterDeviceCredential: suspend (String) -> Boolean,
  onBiometricSucceeded: suspend () -> Unit,
  onToggleBiometric: (Boolean) -> Unit,
  onSetAuthenticatingPrompt: (Boolean) -> Unit,
  onLockNow: () -> Unit,
  query: String = "",
  viewMode: VideoViewMode = VideoViewMode.LIST,
  sortSpec: VideoSortSpec = VideoSortSpec(),
  reorderHintShown: Boolean = true,
  onQueryChange: (String) -> Unit = {},
  onCycleViewMode: () -> Unit = {},
  onSelectSortField: (VideoSortField) -> Unit = {},
  onMarkReorderHintShown: () -> Unit = {},
  onMoveVideoOptimistically: ((Int, Int) -> List<String>?)? = null,
  onCancelVideoReorder: () -> Unit = {},
  onCommitVideoOrder: (suspend (List<String>) -> VideoOrderCommitResult)? = null,
  manageFlagSecureLocally: Boolean = true,
) {
  val strings = LocalSonvaStrings.current
  val glass = LocalSonvaGlass.current

  if (manageFlagSecureLocally) {
    FlagSecureEffect(enabled = true, manageStandalone = true)
  }

  var showVaultMenu by remember { mutableStateOf(false) }
  var showChangePinDialog by remember { mutableStateOf(false) }

  BackHandler {
    if (selectionMode && lockState.isUnlocked) {
      onExitSelectionMode()
    } else {
      onBack()
    }
  }

  if (showChangePinDialog) {
    ChangePinDialog(
      onDismiss = { showChangePinDialog = false },
      onChangePin = onChangePin,
    )
  }

  Column(
    modifier = Modifier
      .fillMaxSize()
      .navigationBarsPadding()
      .testTag("hidden_videos_screen"),
  ) {
    GlassAppBar(
      title = strings.hiddenVideosTitle,
      subtitle = strings.hiddenVaultSubtitle,
      showBack = true,
      onBackClick = onBack,
      actions = {
        if (lockState.isUnlocked) {
          Box {
            IconButton(
              onClick = { showVaultMenu = true },
              modifier = Modifier
                .size(48.dp)
                .testTag("hidden_vault_menu_btn"),
            ) {
              Icon(Icons.Rounded.MoreVert, contentDescription = null, tint = glass.textPrimary)
            }

            DropdownMenu(
              expanded = showVaultMenu,
              onDismissRequest = { showVaultMenu = false },
              modifier = Modifier.testTag("hidden_vault_menu"),
            ) {
              DropdownMenuItem(
                text = { Text(strings.vaultChangePinTitle) },
                leadingIcon = { Icon(Icons.Rounded.Key, contentDescription = null) },
                onClick = {
                  showVaultMenu = false
                  showChangePinDialog = true
                },
                modifier = Modifier.testTag("hidden_menu_change_pin"),
              )

              if (lockState.biometricAvailable) {
                DropdownMenuItem(
                  text = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                      Column(modifier = Modifier.weight(1f)) {
                        Text(strings.vaultBiometricToggle)
                      }
                      Spacer(Modifier.width(8.dp))
                      Switch(
                        checked = lockState.biometricEnabled,
                        onCheckedChange = { onToggleBiometric(it) },
                        modifier = Modifier.testTag("hidden_biometric_switch"),
                      )
                    }
                  },
                  leadingIcon = { Icon(Icons.Rounded.Fingerprint, contentDescription = null) },
                  onClick = { onToggleBiometric(!lockState.biometricEnabled) },
                  modifier = Modifier.testTag("hidden_menu_biometric"),
                )
              }

              DropdownMenuItem(
                text = { Text(stringResource(R.string.cd_lock_vault)) },
                leadingIcon = { Icon(Icons.Rounded.Lock, contentDescription = null) },
                onClick = {
                  showVaultMenu = false
                  onLockNow()
                },
                modifier = Modifier.testTag("hidden_menu_lock_now"),
              )
            }
          }
        }
      },
    )

    if (!lockState.isUnlocked) {
      Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
      ) {
        HiddenVaultAuthGate(
          lockState = lockState,
          onVerifyPin = onVerifyPin,
          onSetupPin = onSetupPin,
          onRecoverPinAfterDeviceCredential = onRecoverPinAfterDeviceCredential,
          onBiometricSucceeded = onBiometricSucceeded,
          onSetAuthenticatingPrompt = onSetAuthenticatingPrompt,
        )
      }
      return
    }

    VideoLibraryCollectionContent(
      videos = hiddenVideos,
      query = query,
      videoAccessState = videoAccessState,
      viewMode = viewMode,
      sortSpec = sortSpec,
      reorderHintShown = reorderHintShown,
      selectionMode = selectionMode,
      selectedUris = selectedUris,
      isHiddenVault = true,
      testTagPrefix = "hidden",
      onGrantPermission = onGrantPermission,
      onQueryChange = onQueryChange,
      onVideoClick = onPlayHiddenVideo,
      onCycleViewMode = onCycleViewMode,
      onSelectSortField = onSelectSortField,
      onMarkReorderHintShown = onMarkReorderHintShown,
      onMoveVideoOptimistically = onMoveVideoOptimistically,
      onCancelVideoReorder = onCancelVideoReorder,
      onCommitVideoOrder = onCommitVideoOrder,
      onEnterSelectionMode = onEnterSelectionMode,
      onExitSelectionMode = onExitSelectionMode,
      onToggleVideoSelection = onToggleSelection,
      onSelectAllVideos = onSelectAll,
      onUnhideVideos = onUnhideVideos,
      onExcludeUrisFromApp = onExcludeVideosFromApp,
      onOpenHiddenVideos = null,
    )
  }
}
