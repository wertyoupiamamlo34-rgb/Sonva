package com.example.ui.screens

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.AuthenticationRequest
import androidx.biometric.AuthenticationResult
import androidx.biometric.AuthenticationResultCallback
import androidx.biometric.compose.rememberAuthenticationLauncher
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.data.model.HiddenVaultLockState
import com.example.security.HiddenVaultCrypto
import com.example.ui.components.GlassCard
import com.example.ui.i18n.LocalSonvaStrings
import com.example.ui.theme.LocalSonvaGlass
import com.example.ui.viewmodel.PinChangeResult
import com.example.ui.viewmodel.PinVerifyResult
import kotlinx.coroutines.launch

@Composable
fun HiddenVaultAuthGate(
  lockState: HiddenVaultLockState,
  onVerifyPin: suspend (String) -> PinVerifyResult,
  onSetupPin: suspend (String) -> Boolean,
  onRecoverPinAfterDeviceCredential: suspend (String) -> Boolean,
  onBiometricSucceeded: suspend () -> Unit,
  onSetAuthenticatingPrompt: (Boolean) -> Unit,
  modifier: Modifier = Modifier,
) {
  val strings = LocalSonvaStrings.current
  val glass = LocalSonvaGlass.current
  val accent = MaterialTheme.colorScheme.primary
  val context = LocalContext.current
  val scope = rememberCoroutineScope()

  var pinInput by remember { mutableStateOf("") }
  var firstSetupPin by remember { mutableStateOf<String?>(null) }
  var isRecoveryPinEntry by remember { mutableStateOf(false) }
  var firstRecoveryPin by remember { mutableStateOf<String?>(null) }
  var errorText by remember { mutableStateOf<String?>(null) }
  var isBusy by remember { mutableStateOf(false) }

  val biometricLauncher = rememberAuthenticationLauncher(
    resultCallback = AuthenticationResultCallback { result ->
      onSetAuthenticatingPrompt(false)
      if (result.isSuccess()) {
        scope.launch { onBiometricSucceeded() }
      }
    }
  )

  val credentialAuthLauncher30Plus = rememberAuthenticationLauncher(
    resultCallback = AuthenticationResultCallback { result ->
      onSetAuthenticatingPrompt(false)
      if (result.isSuccess()) {
        pinInput = ""
        firstRecoveryPin = null
        errorText = null
        isRecoveryPinEntry = true
      } else if (result is AuthenticationResult.Error) {
        errorText = strings.vaultDeviceAuthFailed
      }
    }
  )

  @Suppress("DEPRECATION")
  val keyguardLauncherPre30 = rememberLauncherForActivityResult(
    ActivityResultContracts.StartActivityForResult()
  ) { activityResult ->
    onSetAuthenticatingPrompt(false)
    if (activityResult.resultCode == Activity.RESULT_OK) {
      pinInput = ""
      firstRecoveryPin = null
      errorText = null
      isRecoveryPinEntry = true
    } else {
      errorText = strings.vaultDeviceAuthFailed
    }
  }

  val launchBiometricPrompt: () -> Unit = {
    errorText = null
    onSetAuthenticatingPrompt(true)
    val req = AuthenticationRequest.biometricRequest(
      title = strings.hiddenVideosTitle,
      AuthenticationRequest.Biometric.Fallback.CustomOption(strings.cancel),
    ) {
      setSubtitle(strings.vaultUnlockBiometricBtn)
    }
    runCatching { biometricLauncher.launch(req) }
      .onFailure {
        onSetAuthenticatingPrompt(false)
      }
  }

  val launchDeviceCredentialRecovery: () -> Unit = {
    errorText = null
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      onSetAuthenticatingPrompt(true)
      val req = AuthenticationRequest.credentialRequest(
        title = strings.vaultRecoverPinBtn,
      ) {
        setSubtitle(strings.vaultKeystoreCorruptedBody)
      }
      runCatching { credentialAuthLauncher30Plus.launch(req) }
        .onFailure {
          onSetAuthenticatingPrompt(false)
          errorText = strings.vaultDeviceAuthFailed
        }
    } else {
      val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
      @Suppress("DEPRECATION")
      val intent = km?.createConfirmDeviceCredentialIntent(
        strings.vaultRecoverPinBtn,
        strings.vaultKeystoreCorruptedBody,
      )
      if (intent != null) {
        onSetAuthenticatingPrompt(true)
        keyguardLauncherPre30.launch(intent)
      } else {
        errorText = strings.vaultDeviceAuthFailed
      }
    }
  }

  fun onDigitOrAction(nextPin: String) {
    if (isBusy || lockState.lockoutRemainingSec > 0L) return
    pinInput = nextPin.take(HiddenVaultCrypto.PIN_LENGTH)
    if (pinInput.length == HiddenVaultCrypto.PIN_LENGTH) {
      val entered = pinInput
      when {
        isRecoveryPinEntry -> {
          val first = firstRecoveryPin
          if (first == null) {
            firstRecoveryPin = entered
            pinInput = ""
            errorText = null
          } else if (first == entered) {
            isBusy = true
            scope.launch {
              val ok = onRecoverPinAfterDeviceCredential(entered)
              isBusy = false
              pinInput = ""
              if (ok) {
                isRecoveryPinEntry = false
                firstRecoveryPin = null
                errorText = null
              } else {
                firstRecoveryPin = null
                errorText = strings.vaultDeviceAuthFailed
              }
            }
          } else {
            firstRecoveryPin = null
            pinInput = ""
            errorText = strings.vaultPinMismatch
          }
        }
        !lockState.isPinConfigured -> {
          val first = firstSetupPin
          if (first == null) {
            firstSetupPin = entered
            pinInput = ""
            errorText = null
          } else if (first == entered) {
            isBusy = true
            scope.launch {
              onSetupPin(entered)
              isBusy = false
              pinInput = ""
              firstSetupPin = null
              errorText = null
            }
          } else {
            firstSetupPin = null
            pinInput = ""
            errorText = strings.vaultPinMismatch
          }
        }
        else -> {
          isBusy = true
          scope.launch {
            when (val res = onVerifyPin(entered)) {
              is PinVerifyResult.Success -> {
                pinInput = ""
                errorText = null
              }
              is PinVerifyResult.Invalid -> {
                pinInput = ""
                errorText = if (res.lockoutSec > 0L) {
                  String.format(strings.vaultLockoutBanner, res.lockoutSec)
                } else {
                  strings.vaultWrongPin
                }
              }
              is PinVerifyResult.LockedOut -> {
                pinInput = ""
                errorText = String.format(strings.vaultLockoutBanner, res.remainingSec)
              }
              is PinVerifyResult.KeystoreCorrupted -> {
                pinInput = ""
                errorText = null
              }
              is PinVerifyResult.InvalidFormat -> {
                pinInput = ""
              }
            }
            isBusy = false
          }
        }
      }
    }
  }

  LaunchedEffect(lockState.requiresKeystoreRecovery) {
    if (!lockState.requiresKeystoreRecovery && isRecoveryPinEntry) {
      isRecoveryPinEntry = false
      firstRecoveryPin = null
    }
  }

  Column(
    modifier = modifier
      .fillMaxWidth()
      .verticalScroll(rememberScrollState())
      .padding(horizontal = 20.dp, vertical = 16.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    // Structural LTR lock for PIN auth card & keypad regardless of Arabic/English app language
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
      GlassCard(
        modifier = Modifier
          .widthIn(max = 440.dp)
          .fillMaxWidth()
          .testTag("vault_pin_card"),
      ) {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(20.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
        ) {
          Box(
            modifier = Modifier
              .size(56.dp)
              .clip(CircleShape)
              .background(accent.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
          ) {
            Icon(
              imageVector = if (lockState.requiresKeystoreRecovery && !isRecoveryPinEntry) {
                Icons.Rounded.WarningAmber
              } else {
                Icons.Rounded.Lock
              },
              contentDescription = null,
              tint = accent,
              modifier = Modifier.size(28.dp),
            )
          }

          Spacer(Modifier.height(12.dp))

          if (lockState.requiresKeystoreRecovery && !isRecoveryPinEntry) {
            Text(
              text = strings.vaultKeystoreCorruptedTitle,
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.Bold,
              color = glass.textPrimary,
              textAlign = TextAlign.Center,
              modifier = Modifier.testTag("vault_keystore_corrupted_title"),
            )
            Spacer(Modifier.height(8.dp))
            Text(
              text = strings.vaultKeystoreCorruptedBody,
              style = MaterialTheme.typography.bodySmall,
              color = glass.textSecondary,
              textAlign = TextAlign.Center,
            )
            if (errorText != null) {
              Spacer(Modifier.height(8.dp))
              Text(
                text = errorText.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
              )
            }
            Spacer(Modifier.height(16.dp))
            Button(
              onClick = launchDeviceCredentialRecovery,
              colors = ButtonDefaults.buttonColors(containerColor = accent),
              modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("vault_keystore_recover_btn"),
            ) {
              Icon(Icons.Rounded.Key, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(8.dp))
              Text(strings.vaultRecoverPinBtn, fontWeight = FontWeight.Bold)
            }
            return@Column
          }

          val headerTitle = when {
            isRecoveryPinEntry -> strings.vaultSetNewPinTitle
            !lockState.isPinConfigured -> strings.vaultSetupTitle
            else -> strings.hiddenVideosTitle
          }
          val promptSub = when {
            isRecoveryPinEntry && firstRecoveryPin == null -> strings.vaultEnterPinPrompt
            isRecoveryPinEntry && firstRecoveryPin != null -> strings.vaultConfirmPinPrompt
            !lockState.isPinConfigured && firstSetupPin == null -> strings.vaultSetupSubtitle
            !lockState.isPinConfigured && firstSetupPin != null -> strings.vaultConfirmPinPrompt
            else -> strings.vaultEnterPinPrompt
          }

          Text(
            text = headerTitle,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = glass.textPrimary,
            textAlign = TextAlign.Center,
            modifier = Modifier.testTag("vault_pin_header_title"),
          )
          Spacer(Modifier.height(4.dp))
          Text(
            text = promptSub,
            style = MaterialTheme.typography.bodySmall,
            color = glass.textSecondary,
            textAlign = TextAlign.Center,
          )

          Spacer(Modifier.height(18.dp))

          PinDotsIndicator(filledCount = pinInput.length)

          Spacer(Modifier.height(12.dp))

          if (lockState.lockoutRemainingSec > 0L) {
            Surface(
              shape = RoundedCornerShape(10.dp),
              color = MaterialTheme.colorScheme.error.copy(alpha = 0.14f),
              modifier = Modifier
                .fillMaxWidth()
                .testTag("vault_lockout_banner"),
            ) {
              Text(
                text = String.format(strings.vaultLockoutBanner, lockState.lockoutRemainingSec),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.error,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(10.dp),
              )
            }
            Spacer(Modifier.height(10.dp))
          } else if (errorText != null) {
            Text(
              text = errorText.orEmpty(),
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.error,
              textAlign = TextAlign.Center,
              modifier = Modifier.testTag("vault_pin_error_text"),
            )
            Spacer(Modifier.height(10.dp))
          }

          val showBiometric = lockState.isPinConfigured &&
            !isRecoveryPinEntry &&
            lockState.biometricEnabled &&
            lockState.biometricAvailable &&
            lockState.lockoutRemainingSec == 0L

          NumericPinKeypad(
            enabled = !isBusy && lockState.lockoutRemainingSec == 0L,
            showBiometric = showBiometric,
            onDigit = { d -> onDigitOrAction(pinInput + d) },
            onBackspace = {
              if (pinInput.isNotEmpty()) pinInput = pinInput.dropLast(1)
            },
            onBiometricClick = launchBiometricPrompt,
          )

          if (lockState.isPinConfigured && !isRecoveryPinEntry) {
            Spacer(Modifier.height(12.dp))
            TextButton(
              onClick = launchDeviceCredentialRecovery,
              modifier = Modifier
                .heightIn(min = 48.dp)
                .testTag("vault_recover_pin_btn"),
            ) {
              Icon(Icons.Rounded.Key, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(6.dp))
              Text(strings.vaultRecoverPinBtn, style = MaterialTheme.typography.labelLarge)
            }
          }
        }
      }
    }
  }
}

@Composable
private fun PinDotsIndicator(filledCount: Int) {
  val glass = LocalSonvaGlass.current
  val accent = MaterialTheme.colorScheme.primary
  Row(
    horizontalArrangement = Arrangement.spacedBy(12.dp),
    verticalAlignment = Alignment.CenterVertically,
    modifier = Modifier.testTag("vault_pin_dots"),
  ) {
    repeat(HiddenVaultCrypto.PIN_LENGTH) { idx ->
      val filled = idx < filledCount
      Box(
        modifier = Modifier
          .size(16.dp)
          .clip(CircleShape)
          .background(if (filled) accent else Color.Transparent)
          .border(1.5.dp, if (filled) accent else glass.cardBorder, CircleShape),
      )
    }
  }
}

private val PinKeyShape = RoundedCornerShape(16.dp)
private val PinKeySize = 64.dp

@Composable
private fun NumericPinKeypad(
  enabled: Boolean,
  showBiometric: Boolean,
  onDigit: (Char) -> Unit,
  onBackspace: () -> Unit,
  onBiometricClick: () -> Unit,
) {
  val strings = LocalSonvaStrings.current
  val glass = LocalSonvaGlass.current
  val accent = MaterialTheme.colorScheme.primary
  val rows = listOf(
    listOf('1', '2', '3'),
    listOf('4', '5', '6'),
    listOf('7', '8', '9'),
  )

  Column(
    verticalArrangement = Arrangement.spacedBy(12.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    modifier = Modifier.testTag("vault_pin_keypad"),
  ) {
    rows.forEach { row ->
      Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        row.forEach { digit ->
          PinKeyButton(
            label = digit.toString(),
            enabled = enabled,
            onClick = { onDigit(digit) },
            modifier = Modifier.testTag("pin_key_$digit"),
          )
        }
      }
    }

    Row(
      horizontalArrangement = Arrangement.spacedBy(12.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      if (showBiometric) {
        Surface(
          shape = PinKeyShape,
          color = accent.copy(alpha = 0.16f),
          border = BorderStroke(1.dp, accent.copy(alpha = 0.5f)),
          modifier = Modifier
            .size(PinKeySize)
            .clip(PinKeyShape)
            .clickable(enabled = enabled, onClick = onBiometricClick)
            .testTag("vault_biometric_unlock_btn"),
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(
              imageVector = Icons.Rounded.Fingerprint,
              contentDescription = strings.vaultUnlockBiometricBtn,
              tint = accent,
              modifier = Modifier.size(28.dp),
            )
          }
        }
      } else {
        Spacer(
          modifier = Modifier
            .size(PinKeySize)
            .testTag("vault_biometric_slot_empty"),
        )
      }

      PinKeyButton(
        label = "0",
        enabled = enabled,
        onClick = { onDigit('0') },
        modifier = Modifier.testTag("pin_key_0"),
      )

      Surface(
        shape = PinKeyShape,
        color = glass.pillFill,
        border = BorderStroke(1.dp, glass.cardBorder),
        modifier = Modifier
          .size(PinKeySize)
          .clip(PinKeyShape)
          .clickable(enabled = enabled, onClick = onBackspace)
          .testTag("pin_key_backspace"),
      ) {
        Box(contentAlignment = Alignment.Center) {
          Icon(
            imageVector = Icons.AutoMirrored.Rounded.Backspace,
            contentDescription = strings.delete,
            tint = glass.textPrimary,
          )
        }
      }
    }
  }
}

@Composable
private fun PinKeyButton(
  label: String,
  enabled: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val glass = LocalSonvaGlass.current
  Surface(
    shape = PinKeyShape,
    color = glass.pillFill,
    border = BorderStroke(1.dp, glass.cardBorder),
    modifier = modifier
      .size(PinKeySize)
      .clip(PinKeyShape)
      .clickable(enabled = enabled, onClick = onClick),
  ) {
    Box(contentAlignment = Alignment.Center) {
      Text(
        text = label,
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.SemiBold,
        color = if (enabled) glass.textPrimary else glass.textMuted,
      )
    }
  }
}

@Composable
fun ChangePinDialog(
  onDismiss: () -> Unit,
  onChangePin: suspend (currentPin: String, newPin: String) -> PinChangeResult,
) {
  val strings = LocalSonvaStrings.current
  val scope = rememberCoroutineScope()
  var currentPin by remember { mutableStateOf("") }
  var newPin by remember { mutableStateOf("") }
  var confirmPin by remember { mutableStateOf("") }
  var errorMsg by remember { mutableStateOf<String?>(null) }
  var isSubmitting by remember { mutableStateOf(false) }

  AlertDialog(
    onDismissRequest = onDismiss,
    modifier = Modifier.testTag("vault_change_pin_dialog"),
    title = { Text(strings.vaultChangePinTitle, fontWeight = FontWeight.Bold) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
          value = currentPin,
          onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) currentPin = it },
          label = { Text(strings.vaultCurrentPinLabel) },
          singleLine = true,
          visualTransformation = PasswordVisualTransformation(),
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
          modifier = Modifier
            .fillMaxWidth()
            .testTag("vault_change_current_pin"),
        )
        OutlinedTextField(
          value = newPin,
          onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) newPin = it },
          label = { Text(strings.vaultNewPinLabel) },
          singleLine = true,
          visualTransformation = PasswordVisualTransformation(),
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
          modifier = Modifier
            .fillMaxWidth()
            .testTag("vault_change_new_pin"),
        )
        OutlinedTextField(
          value = confirmPin,
          onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) confirmPin = it },
          label = { Text(strings.vaultConfirmNewPinLabel) },
          singleLine = true,
          visualTransformation = PasswordVisualTransformation(),
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
          modifier = Modifier
            .fillMaxWidth()
            .testTag("vault_change_confirm_pin"),
        )
        if (errorMsg != null) {
          Text(
            text = errorMsg.orEmpty(),
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall,
          )
        }
      }
    },
    confirmButton = {
      TextButton(
        enabled = !isSubmitting,
        onClick = {
          if (newPin != confirmPin) {
            errorMsg = strings.vaultPinMismatch
            return@TextButton
          }
          if (!HiddenVaultCrypto.isValidPinFormat(newPin)) {
            errorMsg = strings.vaultSetupSubtitle
            return@TextButton
          }
          isSubmitting = true
          scope.launch {
            when (val res = onChangePin(currentPin, newPin)) {
              is PinChangeResult.Success -> onDismiss()
              is PinChangeResult.CurrentPinInvalid -> {
                errorMsg = if (res.lockoutSec > 0L) {
                  String.format(strings.vaultLockoutBanner, res.lockoutSec)
                } else {
                  strings.vaultWrongPin
                }
              }
              is PinChangeResult.LockedOut -> {
                errorMsg = String.format(strings.vaultLockoutBanner, res.remainingSec)
              }
              is PinChangeResult.InvalidNewPinFormat -> errorMsg = strings.vaultSetupSubtitle
              is PinChangeResult.KeystoreError -> errorMsg = strings.vaultKeystoreCorruptedTitle
            }
            isSubmitting = false
          }
        },
        modifier = Modifier
          .heightIn(min = 48.dp)
          .testTag("vault_change_pin_confirm_btn"),
      ) {
        Text(strings.save, fontWeight = FontWeight.Bold)
      }
    },
    dismissButton = {
      TextButton(
        onClick = onDismiss,
        modifier = Modifier.heightIn(min = 48.dp),
      ) {
        Text(strings.cancel)
      }
    },
  )
}
