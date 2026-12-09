package com.omnidot.ui.goals

import android.app.DatePickerDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.omnidot.lockwords.LinePin
import com.omnidot.lockwords.LockLine
import com.omnidot.ui.components.RaisedButton
import com.omnidot.ui.components.RaisedChip
import com.omnidot.ui.components.RaisedOutlineButton
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import java.util.UUID

private enum class PinKind(val label: String) { ANY("Any day"), WEEKDAYS("Weekdays"), DATE("A date") }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun LineEditorSheet(initial: LockLine?, onDismiss: () -> Unit, onSave: (LockLine) -> Unit) {
    val context = LocalContext.current
    var text by remember { mutableStateOf(initial?.text.orEmpty()) }
    var kind by remember {
        mutableStateOf(when (initial?.pin) { is LinePin.Weekdays -> PinKind.WEEKDAYS; is LinePin.OnDate -> PinKind.DATE; else -> PinKind.ANY })
    }
    var days by remember { mutableStateOf((initial?.pin as? LinePin.Weekdays)?.days ?: emptySet()) }
    var date by remember { mutableStateOf((initial?.pin as? LinePin.OnDate)?.date ?: LocalDate.now()) }
    val canSave = LockLine.clean(text).isNotBlank() && (kind != PinKind.WEEKDAYS || days.isNotEmpty())

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(if (initial == null) "New line" else "Edit line", style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(
                text, { text = it.take(LockLine.MAX) },
                label = { Text("Line") },
                supportingText = { Text("${text.length}/${LockLine.MAX}", Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.End) },
                modifier = Modifier.fillMaxWidth(),
            )
            Text("Show on", style = MaterialTheme.typography.labelLarge)
            FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PinKind.entries.forEach { RaisedChip(it == kind, { kind = it }, it.label) }
            }
            if (kind == PinKind.WEEKDAYS) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    DayOfWeek.entries.forEach { day ->
                        RaisedChip(day in days, { days = if (day in days) days - day else days + day }, day.getDisplayName(TextStyle.SHORT, Locale.getDefault()))
                    }
                }
            }
            if (kind == PinKind.DATE) {
                RaisedOutlineButton(onClick = {
                    DatePickerDialog(context, { _, y, m, d -> date = LocalDate.of(y, m + 1, d) }, date.year, date.monthValue - 1, date.dayOfMonth)
                        .apply { datePicker.minDate = System.currentTimeMillis() - 1000 }.show()
                }, modifier = Modifier.fillMaxWidth()) { Text(pinLabel(LinePin.OnDate(date))) }
            }
            RaisedButton(onClick = {
                val pin = when (kind) { PinKind.ANY -> LinePin.Any; PinKind.WEEKDAYS -> LinePin.Weekdays(days); PinKind.DATE -> LinePin.OnDate(date) }
                onSave(LockLine(initial?.id ?: UUID.randomUUID().toString(), LockLine.clean(text), pin))
            }, enabled = canSave, modifier = Modifier.fillMaxWidth()) { Text("Save") }
        }
    }
}
