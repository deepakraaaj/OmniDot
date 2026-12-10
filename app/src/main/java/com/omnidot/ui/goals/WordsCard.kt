package com.omnidot.ui.goals

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import com.omnidot.data.OmniDotPreferences
import com.omnidot.lockwords.DailyLine
import com.omnidot.lockwords.LineFont
import com.omnidot.lockwords.LineSize
import com.omnidot.lockwords.LinePin
import com.omnidot.lockwords.LockLine
import com.omnidot.lockwords.Watermark
import com.omnidot.ui.components.RaisedOutlineButton
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

@Composable
internal fun WordsCard(prefs: OmniDotPreferences, vm: GoalsViewModel, snackbar: SnackbarHostState) {
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<LockLine?>(null) }
    var adding by remember { mutableStateOf(false) }
    GroupCard("Words", Icons.Rounded.FormatQuote) {
        SwitchRow("Daily line", prefs.dailyLineEnabled, vm::setDailyLineEnabled)
        if (prefs.dailyLineEnabled) {
            val today = remember(prefs.lockLines) { DailyLine.pick(prefs.lockLines, LocalDate.now()) }
            if (today != null) {
                Text("Today: “${today.text}”", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
            }
            Text(
                "Changes at midnight when Update every midnight is on.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
            ChipRow("Style", LineFont.entries, prefs.lineFont, { it.label }, vm::setLineFont)
            ChipRow("Size", LineSize.entries, prefs.lineSize, { it.label }, vm::setLineSize)
            Spacer(Modifier.height(12.dp))
            if (prefs.lockLines.isEmpty()) {
                Text("Empty: OmniDot picks a quote for you.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            prefs.lockLines.forEachIndexed { index, line ->
                LineRow(line, onEdit = { editing = line }, onDelete = {
                    vm.deleteLine(line)
                    scope.launch {
                        if (snackbar.showSnackbar("Line deleted", actionLabel = "Undo", withDismissAction = true) == SnackbarResult.ActionPerformed) {
                            vm.restoreLine(line, index)
                        }
                    }
                })
            }
            RaisedOutlineButton(onClick = { adding = true }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) { Text("Add a line") }
        }
        Spacer(Modifier.height(8.dp))
        SwitchRow("Watermark", prefs.watermarkEnabled, vm::setWatermarkEnabled)
        if (prefs.watermarkEnabled) WatermarkField(prefs.watermarkText, vm::setWatermarkText, vm::refreshWords)
    }
    if (adding) LineEditorSheet(null, onDismiss = { adding = false }, onSave = { vm.saveLine(it); adding = false })
    editing?.let { line -> LineEditorSheet(line, onDismiss = { editing = null }, onSave = { vm.saveLine(it); editing = null }) }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(checked, onChange, modifier = Modifier.semantics { contentDescription = label })
    }
}

@Composable
private fun LineRow(line: LockLine, onEdit: () -> Unit, onDelete: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(line.text, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(pinLabel(line.pin), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        }
        IconButton(onEdit, Modifier.size(48.dp)) { Icon(Icons.Rounded.Edit, "Edit line: ${line.text}") }
        IconButton(onDelete, Modifier.size(48.dp)) { Icon(Icons.Rounded.Close, "Delete line: ${line.text}") }
    }
}

private val dayMonth = DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())

internal fun pinLabel(pin: LinePin): String = when (pin) {
    LinePin.Any -> "Any day"
    is LinePin.Weekdays -> pin.days.sorted().joinToString(", ") { it.getDisplayName(TextStyle.SHORT, Locale.getDefault()) }
    is LinePin.OnDate -> pin.date.format(dayMonth)
}

/** Saves 600 ms after typing stops; the wallpaper refreshes on IME Done or focus loss. */
@Composable
private fun WatermarkField(saved: String, onSave: (String) -> Unit, onSettled: () -> Unit) {
    var text by remember { mutableStateOf(saved) }
    val focus = LocalFocusManager.current
    var hadFocus by remember { mutableStateOf(false) }
    var unapplied by remember { mutableStateOf(false) }
    // While typing only the pref is saved; the applied wallpaper refreshes once, when typing settles.
    fun commit(settled: Boolean = false) {
        if (Watermark.clean(text) != saved) { onSave(text); unapplied = true }
        if (settled && unapplied) { unapplied = false; onSettled() }
    }
    LaunchedEffect(saved) { if (!hadFocus) text = saved }
    LaunchedEffect(text) { delay(600); commit() }
    OutlinedTextField(
        text, { text = it.take(Watermark.MAX) },
        label = { Text("Watermark text") },
        placeholder = { Text("Type a word or two") },
        supportingText = { Text("${text.length}/${Watermark.MAX}", Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.End) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { commit(true); focus.clearFocus() }),
        modifier = Modifier.fillMaxWidth().onFocusChanged { if (hadFocus && !it.isFocused) commit(true); hadFocus = it.isFocused },
    )
}
