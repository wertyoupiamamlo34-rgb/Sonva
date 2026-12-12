package com.example.ui.pegel

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.data.pegel.PegelNameError
import com.example.data.pegel.SonvaPegelRepository
import kotlinx.coroutines.launch

/** Numbers that change in place keep their width (tabular figures). */
val TextStyle.pegelTabular: TextStyle get() = copy(fontFeatureSettings = "tnum")

@Immutable
data class PegelMetallicStyle(
  val cardTop: Color,
  val cardMid: Color,
  val cardBottom: Color,
  val highlight: Color,
  val lowlight: Color,
)

val LocalPegelMetallicStyle = staticCompositionLocalOf<PegelMetallicStyle?> { null }

/** A titled Pegel card; [trailing] sits at the end of the title row. */
@Composable
fun PegelSectionCard(
  title: String,
  icon: ImageVector,
  index: Int,
  modifier: Modifier = Modifier,
  trailing: (@Composable () -> Unit)? = null,
  content: @Composable ColumnScope.() -> Unit,
) {
  val metallic = LocalPegelMetallicStyle.current
  val body: @Composable () -> Unit = {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
          icon,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.primary,
          modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(10.dp))
        Text(
          text = title,
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.SemiBold,
          color = MaterialTheme.colorScheme.primary,
          modifier = Modifier.weight(1f),
        )
        trailing?.invoke()
      }
      content()
    }
  }

  if (metallic != null) {
    val cardShape = RoundedCornerShape(18.dp)
    Box(
      modifier = modifier
        .fillMaxWidth()
        .pegelSpringEntrance(index)
        .shadow(6.dp, cardShape, ambientColor = Color.Black, spotColor = Color.Black)
        .clip(cardShape)
        .background(
          Brush.verticalGradient(
            0.0f to metallic.cardTop,
            0.48f to metallic.cardMid,
            1.0f to metallic.cardBottom,
          ),
        )
        .drawWithCache {
          val l1 = Color.White.copy(alpha = 0.08f)
          val l2 = Color.Black.copy(alpha = 0.035f)
          onDrawBehind {
            val step = 2.5.dp.toPx()
            var y = 0f
            var i = 0
            while (y < size.height) {
              drawLine(if (i % 2 == 0) l1 else l2, Offset(0f, y), Offset(size.width, y), 1f)
              y += step
              i++
            }
          }
        }
        .border(
          BorderStroke(1.2.dp, Brush.verticalGradient(listOf(metallic.highlight, metallic.lowlight))),
          shape = cardShape,
        ),
    ) {
      body()
    }
  } else {
    Surface(
      color = MaterialTheme.colorScheme.surfaceContainerLow,
      shape = MaterialTheme.shapes.large,
      modifier = modifier
        .fillMaxWidth()
        .pegelSpringEntrance(index),
    ) {
      body()
    }
  }
}

/** A whole row that toggles: label (and optional hint) on the left, the switch on the right. */
@Composable
fun PegelSwitchRow(
  title: String,
  hint: String?,
  checked: Boolean,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
  switchTestTag: String? = null,
  onChange: (Boolean) -> Unit,
) {
  Row(
    modifier = modifier
      .fillMaxWidth()
      .heightIn(min = 48.dp)
      .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
      .padding(vertical = 6.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Column(Modifier.weight(1f)) {
      Text(title, style = MaterialTheme.typography.bodyLarge)
      if (hint != null) {
        Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
    }
    Spacer(Modifier.width(12.dp))
    Switch(
      checked = checked,
      onCheckedChange = null,
      enabled = enabled,
      modifier = if (switchTestTag != null) Modifier.testTag(switchTestTag) else Modifier,
    )
  }
}

/**
 * Asks for a name. [onConfirm] returns the [PegelNameError] to show, or null when accepted —
 * then the dialog closes.
 */
@Composable
fun PegelNameDialog(
  title: String,
  initial: String = "",
  onDismiss: () -> Unit,
  onConfirm: suspend (String) -> PegelNameError?,
) {
  val strings = LocalPegelStrings.current
  var text by rememberSaveable { mutableStateOf(initial) }
  var error by rememberSaveable { mutableStateOf<PegelNameError?>(null) }
  val scope = rememberCoroutineScope()
  val focus = remember { FocusRequester() }
  LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

  fun submit() {
    scope.launch {
      error = onConfirm(text)
      if (error == null) onDismiss()
    }
  }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = {
      OutlinedTextField(
        value = text,
        onValueChange = { text = it.take(SonvaPegelRepository.NAME_MAX); error = null },
        label = { Text(strings.dialogNameLabel) },
        singleLine = true,
        modifier = Modifier
          .fillMaxWidth()
          .focusRequester(focus)
          .testTag("pegel_name_dialog_input"),
        keyboardOptions = KeyboardOptions(
          capitalization = KeyboardCapitalization.Sentences,
          imeAction = ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(onDone = { submit() }),
        isError = error != null,
        supportingText = strings.nameError(error)?.let { msg -> { Text(msg) } },
      )
    },
    confirmButton = {
      TextButton(
        onClick = ::submit,
        modifier = Modifier.testTag("pegel_name_dialog_save"),
      ) { Text(strings.dialogSave) }
    },
    dismissButton = {
      TextButton(
        onClick = onDismiss,
        modifier = Modifier.testTag("pegel_name_dialog_cancel"),
      ) { Text(strings.dialogCancel) }
    },
  )
}

fun pegelAppLabel(context: Context, packageName: String): String = try {
  val pm = context.packageManager
  pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
} catch (_: Exception) {
  packageName
}

/**
 * Version-independent wrapping row layout (avoids Compose BOM vs runtime FlowRow signature skew).
 */
@Composable
fun PegelWrapRow(
  modifier: Modifier = Modifier,
  horizontalSpacing: Dp = 8.dp,
  verticalSpacing: Dp = 4.dp,
  content: @Composable () -> Unit,
) {
  Layout(content = content, modifier = modifier) { measurables, constraints ->
    val hGap = horizontalSpacing.roundToPx()
    val vGap = verticalSpacing.roundToPx()
    val maxWidth = if (constraints.hasBoundedWidth) constraints.maxWidth else Int.MAX_VALUE
    val childConstraints = constraints.copy(minWidth = 0, minHeight = 0)

    val rows = mutableListOf<List<Placeable>>()
    val rowHeights = mutableListOf<Int>()
    var currentRow = mutableListOf<Placeable>()
    var currentWidth = 0
    var currentHeight = 0

    measurables.forEach { measurable ->
      val placeable = measurable.measure(childConstraints)
      val needed = if (currentRow.isEmpty()) placeable.width else hGap + placeable.width
      if (currentRow.isNotEmpty() && currentWidth + needed > maxWidth) {
        rows += currentRow
        rowHeights += currentHeight
        currentRow = mutableListOf(placeable)
        currentWidth = placeable.width
        currentHeight = placeable.height
      } else {
        currentRow += placeable
        currentWidth += needed
        if (placeable.height > currentHeight) currentHeight = placeable.height
      }
    }
    if (currentRow.isNotEmpty()) {
      rows += currentRow
      rowHeights += currentHeight
    }

    val layoutWidth = if (constraints.hasBoundedWidth) {
      constraints.maxWidth
    } else {
      rows.maxOfOrNull { row -> row.sumOf { it.width } + (row.size - 1).coerceAtLeast(0) * hGap }
        ?.coerceIn(constraints.minWidth, constraints.maxWidth) ?: constraints.minWidth
    }
    val totalHeight = (rowHeights.sum() + (rows.size - 1).coerceAtLeast(0) * vGap)
      .coerceIn(constraints.minHeight, constraints.maxHeight)

    layout(layoutWidth, totalHeight) {
      var y = 0
      val isRtl = layoutDirection == LayoutDirection.Rtl
      rows.forEachIndexed { idx, row ->
        val rowHeight = rowHeights[idx]
        var x = if (isRtl) layoutWidth else 0
        row.forEach { placeable ->
          val childY = y + (rowHeight - placeable.height) / 2
          if (isRtl) {
            x -= placeable.width
            placeable.place(x, childY)
            x -= hGap
          } else {
            placeable.place(x, childY)
            x += placeable.width + hGap
          }
        }
        y += rowHeight + vGap
      }
    }
  }
}
