package com.omnidot.ui.goals

import android.app.DatePickerDialog
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.omnidot.goals.GoalIconKey
import com.omnidot.goals.resolveIcon
import com.omnidot.goals.Goal
import com.omnidot.goals.GoalPalette
import com.omnidot.goals.GoalTier
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import com.omnidot.ui.theme.extras
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import com.omnidot.ui.components.RaisedButton
import com.omnidot.ui.components.RaisedCard
import com.omnidot.ui.components.RaisedOutlineButton
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.UUID

private val dateFormat = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun GoalEditorSheet(initial: Goal?, goals: List<Goal>, onDismiss: () -> Unit, onArchive: () -> Unit, onDelete: () -> Unit, onSave: (Goal) -> Unit) {
    val context = LocalContext.current
    var title by remember { mutableStateOf(initial?.title.orEmpty()) }
    var tier by remember { mutableStateOf(initial?.tier ?: GoalTier.SMALL) }
    var icon by remember { mutableStateOf(initial?.let { resolveIcon(it) } ?: GoalIconKey.defaultFor(tier)) }
    var iconTouched by remember { mutableStateOf(initial != null) }
    var start by remember { mutableStateOf(initial?.startDate ?: LocalDate.now()) }
    var color by remember {
        mutableStateOf(
            if (initial != null) GoalPalette.colorOf(initial, goals.indexOfFirst { it.id == initial.id })
            else GoalPalette.nextFree(goals.mapIndexed { i, g -> g.copy(color = GoalPalette.colorOf(g, i)) })
        )
    }
    var end by remember { mutableStateOf(initial?.endDate) }
    var note by remember { mutableStateOf(initial?.note.orEmpty()) }
    var iconsExpanded by remember { mutableStateOf(false) }

    fun pick(current: LocalDate, min: LocalDate?, onPicked: (LocalDate) -> Unit) {
        DatePickerDialog(context, { _, y, m, d -> onPicked(LocalDate.of(y, m + 1, d)) }, current.year, current.monthValue - 1, current.dayOfMonth).apply {
            min?.let { datePicker.minDate = it.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli() }
        }.show()
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(if (initial == null) "New goal" else "Edit goal", style = MaterialTheme.typography.titleLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(56.dp).background(Color(color).copy(alpha = .16f), RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) {
                    GoalIcon(icon, Color(color), 28.dp)
                }
                OutlinedTextField(title, { title = it.take(60) }, label = { Text("Goal") }, placeholder = { Text("Run 5 km") }, singleLine = true, modifier = Modifier.weight(1f))
            }
            OutlinedTextField(note, { note = it.take(Goal.NOTE_MAX) }, label = { Text("Note") },
                placeholder = { Text("What counts, when, why it matters") }, minLines = 2, maxLines = 5, modifier = Modifier.fillMaxWidth())
            Text("Size", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GoalTier.entries.forEach { t ->
                    val selected = tier == t
                    RaisedCard(
                        modifier = Modifier.weight(1f)
                            .then(if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(24.dp)) else Modifier),
                        onClick = {
                            if (!iconTouched) icon = GoalIconKey.defaultFor(t)
                            tier = t
                        },
                        role = Role.RadioButton,
                        semantics = { this.selected = selected },
                        contentPadding = PaddingValues(12.dp),
                    ) {
                        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                            GoalIcon(GoalIconKey.defaultFor(t), t.color(), 28.dp)
                            TierShape(t, 14.dp, Modifier.padding(vertical = 6.dp))
                            Text(t.label, style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
            ) {
                Column {
                    Row(
                        Modifier.fillMaxWidth().clickable { iconsExpanded = !iconsExpanded }.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        GoalIcon(icon, Color(color), 24.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Icon", style = MaterialTheme.typography.labelLarge)
                            Text(icon.label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Icon(
                            if (iconsExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = if (iconsExpanded) "Collapse icons" else "Choose icon",
                        )
                    }
                    if (iconsExpanded) {
                        FlowRow(
                            Modifier.fillMaxWidth().selectableGroup().padding(start = 8.dp, end = 8.dp, bottom = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            GoalIconKey.entries.forEach { key ->
                                val selected = key == icon
                                Box(
                                    Modifier.size(48.dp).clip(CircleShape)
                                        .background(if (selected) Color(color).copy(alpha = .22f) else Color.Transparent)
                                        .then(if (selected) Modifier.border(2.dp, Color(color), CircleShape) else Modifier)
                                        .selectable(selected = selected, role = Role.RadioButton) {
                                            icon = key
                                            iconTouched = true
                                            iconsExpanded = false
                                        }
                                        .semantics { contentDescription = key.label },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    GoalIcon(key, if (selected) Color(color) else MaterialTheme.colorScheme.onSurfaceVariant, 24.dp)
                                }
                            }
                        }
                    }
                }
            }
            Text("Colour", style = MaterialTheme.typography.labelLarge)
            // Two rows of four keep every swatch a full 48dp touch target on narrow phones.
            GoalPalette.colors.zip(GoalPalette.names).chunked(4).forEach { row ->
                Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    row.forEach { (c, name) ->
                        val selected = c == color
                        Box(
                            Modifier.minimumInteractiveComponentSize()
                                .selectable(selected = selected, role = Role.RadioButton) { color = c }
                                .semantics { contentDescription = name },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                Modifier.size(36.dp).clip(CircleShape)
                                    .then(if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier)
                                    .padding(5.dp).clip(CircleShape).background(Color(c)),
                            )
                        }
                    }
                }
            }
            RaisedOutlineButton(onClick = { pick(start, null) { start = it; if (end?.isBefore(it) == true) end = it } }, modifier = Modifier.fillMaxWidth()) {
                Text("Starts ${start.format(dateFormat)}")
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                RaisedOutlineButton(onClick = { pick(end ?: start.plusDays(29), start) { end = it } }, modifier = Modifier.weight(1f)) {
                    Text(end?.let { "Ends ${it.format(dateFormat)}" } ?: "No end date")
                }
                if (end != null) TextButton(onClick = { end = null }) { Text("Clear") }
            }
            RaisedButton(
                onClick = {
                    onSave((initial ?: Goal(UUID.randomUUID().toString(), "", "", tier, start, null, emptySet()))
                        .copy(title = title.trim(), icon = icon.name, tier = tier, startDate = start, endDate = end, color = color,
                            note = note.trim().ifEmpty { null }))
                },
                enabled = title.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Save goal") }
            if (initial != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RaisedOutlineButton(
                        onClick = onArchive,
                        modifier = Modifier.weight(1f),
                    ) { Text("Archive") }
                    RaisedButton(
                        onClick = onDelete,
                        color = MaterialTheme.extras.coral,
                        edgeColor = androidx.compose.ui.graphics.lerp(MaterialTheme.extras.coral, Color.Black, 0.3f),
                        modifier = Modifier.weight(1f),
                    ) { Text("Delete goal") }
                }
            }
        }
    }
}
