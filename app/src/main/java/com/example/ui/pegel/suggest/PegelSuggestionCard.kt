package com.example.ui.pegel.suggest

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.playback.MediaEngineHolder
import com.example.playback.device.DeviceKind
import com.example.playback.device.DeviceType
import com.example.playback.device.HeadphoneModel
import com.example.playback.device.OutputDevice
import com.example.playback.device.SonvaHeadphoneCatalog
import com.example.playback.device.startCurveDb
import com.example.ui.pegel.LocalPegelStrings
import com.example.ui.pegel.PegelWrapRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
private fun rememberHeadphoneCatalog(): SonvaHeadphoneCatalog? {
  val context = LocalContext.current
  val catalog by produceState<SonvaHeadphoneCatalog?>(null) {
    value = withContext(Dispatchers.Default) {
      MediaEngineHolder.getHeadphoneCatalog(context)
    }
  }
  return catalog
}

/**
 * Offers a smart AutoEq or starter curve suggestion for the currently active output device
 * until applied or dismissed.
 */
@Composable
fun PegelSuggestionBanner(modifier: Modifier = Modifier) {
  val context = LocalContext.current
  val repo = remember(context) { MediaEngineHolder.ensurePegelRepository(context) }
  val watcher = remember(context) { MediaEngineHolder.ensureDeviceWatcher(context) }
  val connected by watcher.activeDevice.collectAsStateWithLifecycle()
  val devices by repo.devicesFlow.collectAsStateWithLifecycle(initialValue = null)
  val catalog = rememberHeadphoneCatalog()

  val storedList = devices
  val suggestion = if (storedList == null) {
    PegelSuggestion.None
  } else {
    pegelSuggestionFor(connected, storedList.firstOrNull { it.key == connected?.key }, catalog)
  }

  AnimatedVisibility(
    visible = suggestion != PegelSuggestion.None,
    enter = fadeIn() + expandVertically(),
    exit = fadeOut() + shrinkVertically(),
    modifier = modifier,
  ) {
    val shown = remember { arrayOfNulls<PegelSuggestion>(1) }
    if (suggestion != PegelSuggestion.None) shown[0] = suggestion
    val activeSuggestion = shown[0] ?: return@AnimatedVisibility
    Surface(
      color = MaterialTheme.colorScheme.secondaryContainer,
      contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
      shape = MaterialTheme.shapes.large,
      modifier = Modifier
        .fillMaxWidth()
        .testTag("pegel_suggestion_banner"),
    ) {
      Column(Modifier.padding(16.dp)) {
        PegelSuggestionPanel(
          suggestion = activeSuggestion,
          catalog = catalog,
          active = true,
          onDone = {},
        )
      }
    }
  }
}

/** Manual suggestion request dialog opened from any remembered or connected output in Profiles. */
@Composable
fun PegelSuggestionDialog(
  device: OutputDevice,
  active: Boolean,
  onClose: () -> Unit,
) {
  val context = LocalContext.current
  val strings = LocalPegelStrings.current
  val repo = remember(context) { MediaEngineHolder.ensurePegelRepository(context) }
  val devices by repo.devicesFlow.collectAsStateWithLifecycle(initialValue = null)
  val catalog = rememberHeadphoneCatalog()
  val storedList = devices

  AlertDialog(
    onDismissRequest = onClose,
    confirmButton = {
      TextButton(
        onClick = onClose,
        modifier = Modifier.testTag("pegel_suggest_close_btn"),
      ) { Text(strings.suggestClose) }
    },
    text = {
      Column {
        if (storedList != null) {
          val suggestion = pegelSuggestionFor(
            connected = device,
            stored = storedList.firstOrNull { it.key == device.key },
            catalog = catalog,
            askAgain = true,
          )
          PegelSuggestionPanel(
            suggestion = suggestion,
            catalog = catalog,
            active = active,
            onDone = onClose,
            dismissable = false,
          )
        }
      }
    },
  )
}

@Composable
private fun PegelSuggestionPanel(
  suggestion: PegelSuggestion,
  catalog: SonvaHeadphoneCatalog?,
  active: Boolean,
  onDone: () -> Unit,
  dismissable: Boolean = true,
) {
  val context = LocalContext.current
  val strings = LocalPegelStrings.current
  val repo = remember(context) { MediaEngineHolder.ensurePegelRepository(context) }
  val scope = rememberCoroutineScope()
  var searching by rememberSaveable { mutableStateOf(false) }

  val device = when (suggestion) {
    is PegelSuggestion.Headphones -> suggestion.device
    is PegelSuggestion.StartCurve -> suggestion.device
    is PegelSuggestion.AskType -> suggestion.device
    is PegelSuggestion.PickModel -> suggestion.device
    PegelSuggestion.None -> return
  }

  val label = strings.deviceLabel(device.label, device.kind)
  val storedLabel = device.label.trim()

  fun apply(profileName: String, gains: List<Float>, typeOverride: DeviceType? = null) {
    scope.launch {
      repo.applySuggestion(
        deviceKey = device.key,
        label = storedLabel,
        profileName = profileName,
        gainsDb = gains,
        load = active,
        deviceType = typeOverride?.name,
      )
      if (active) {
        MediaEngineHolder.syncFromRepositorySnapshot(repo.store.readSnapshot())
      }
      onDone()
    }
  }

  fun applyModel(model: HeadphoneModel) {
    apply(
      profileName = storedLabel.ifBlank { model.name },
      gains = model.correctionDb(),
      typeOverride = DeviceType.HEADPHONES,
    )
  }

  fun setType(type: DeviceType?) {
    scope.launch {
      repo.setDeviceType(device.key, storedLabel, type?.name)
    }
  }

  fun dismiss() {
    scope.launch {
      repo.dismissSuggestion(device.key, storedLabel)
      onDone()
    }
  }

  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(20.dp))
      Spacer(Modifier.width(8.dp))
      Text(
        text = strings.suggestTitleDevice(label),
        style = MaterialTheme.typography.titleSmall,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
      )
    }
    Text(
      text = when (suggestion) {
        is PegelSuggestion.Headphones -> strings.suggestHeadphonesText(suggestion.model.name, suggestion.model.source)
        is PegelSuggestion.StartCurve -> strings.suggestStartText(strings.deviceTypeName(suggestion.type))
        is PegelSuggestion.AskType -> strings.suggestAskText
        is PegelSuggestion.PickModel -> strings.suggestPickText
        PegelSuggestion.None -> ""
      },
      style = MaterialTheme.typography.bodyMedium,
    )
    PegelWrapRow(
      horizontalSpacing = 8.dp,
      verticalSpacing = 4.dp,
    ) {
      when (suggestion) {
        is PegelSuggestion.Headphones -> {
          Button(
            onClick = { applyModel(suggestion.model) },
            modifier = Modifier.testTag("pegel_suggest_apply_btn"),
          ) { Text(strings.suggestApply) }
          FilledTonalButton(
            onClick = { searching = true },
            modifier = Modifier.testTag("pegel_suggest_other_model_btn"),
          ) { Text(strings.suggestOtherModel) }
        }
        is PegelSuggestion.StartCurve -> {
          val name = if (device.kind == DeviceKind.SPEAKER) {
            strings.deviceTypeName(DeviceType.PHONE_SPEAKER)
          } else {
            storedLabel.ifBlank { strings.deviceTypeName(suggestion.type) }
          }
          Button(
            onClick = { apply(name, startCurveDb(suggestion.type), suggestion.type) },
            modifier = Modifier.testTag("pegel_suggest_apply_btn"),
          ) { Text(strings.suggestApply) }
          if (suggestion.type != DeviceType.PHONE_SPEAKER) {
            FilledTonalButton(
              onClick = { setType(null) },
              modifier = Modifier.testTag("pegel_suggest_other_type_btn"),
            ) { Text(strings.suggestOtherType) }
          }
        }
        is PegelSuggestion.AskType -> {
          listOf(
            DeviceType.HEADPHONES,
            DeviceType.SPEAKER_SMALL,
            DeviceType.SPEAKER_LARGE,
            DeviceType.CAR,
          ).forEach { t ->
            FilledTonalButton(
              onClick = { setType(t) },
              modifier = Modifier.testTag("pegel_suggest_type_${t.name.lowercase()}"),
            ) { Text(strings.deviceTypeName(t)) }
          }
        }
        is PegelSuggestion.PickModel -> {
          Button(
            onClick = { searching = true },
            modifier = Modifier.testTag("pegel_suggest_search_model_btn"),
          ) { Text(strings.suggestSearchModel) }
          FilledTonalButton(
            onClick = { setType(null) },
            modifier = Modifier.testTag("pegel_suggest_other_type_btn"),
          ) { Text(strings.suggestOtherType) }
        }
        PegelSuggestion.None -> Unit
      }
      if (dismissable) {
        TextButton(
          onClick = ::dismiss,
          modifier = Modifier.testTag("pegel_suggest_not_now_btn"),
        ) { Text(strings.suggestNotNow) }
      }
    }
  }

  if (searching && catalog != null) {
    PegelModelSearchDialog(
      catalog = catalog,
      first = (suggestion as? PegelSuggestion.Headphones)?.let { listOf(it.model) + it.alternatives }.orEmpty(),
      onPick = { model -> searching = false; applyModel(model) },
      onClose = { searching = false },
    )
  }
}

@Composable
fun PegelModelSearchDialog(
  catalog: SonvaHeadphoneCatalog,
  first: List<HeadphoneModel>,
  onPick: (HeadphoneModel) -> Unit,
  onClose: () -> Unit,
) {
  val strings = LocalPegelStrings.current
  var query by rememberSaveable { mutableStateOf("") }
  val results = remember(query, first, catalog) {
    if (query.isBlank()) first else catalog.search(query)
  }

  AlertDialog(
    onDismissRequest = onClose,
    title = { Text(strings.suggestSearchTitle) },
    confirmButton = {
      TextButton(
        onClick = onClose,
        modifier = Modifier.testTag("pegel_model_search_close"),
      ) { Text(strings.suggestClose) }
    },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
          value = query,
          onValueChange = { query = it },
          singleLine = true,
          label = { Text(strings.suggestSearchHint) },
          modifier = Modifier
            .fillMaxWidth()
            .testTag("pegel_model_search_input"),
        )
        if (results.isEmpty()) {
          Text(
            text = if (query.isBlank()) strings.suggestSearchStart else strings.suggestSearchEmpty,
            style = MaterialTheme.typography.bodyMedium,
          )
        }
        LazyColumn(Modifier.heightIn(max = 320.dp)) {
          items(results, key = { "${it.name}|${it.source}" }) { model ->
            Column(
              modifier = Modifier
                .fillMaxWidth()
                .clickable { onPick(model) }
                .padding(vertical = 10.dp)
                .testTag("pegel_model_result_${model.name}"),
            ) {
              Text(model.name, style = MaterialTheme.typography.bodyLarge)
              Text(
                text = strings.suggestMeasuredBy(model.source),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }
      }
    },
  )
}
