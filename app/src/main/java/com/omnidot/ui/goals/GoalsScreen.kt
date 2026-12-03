package com.omnidot.ui.goals

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.omnidot.goals.Goal
import com.omnidot.goals.GoalDays
import com.omnidot.goals.GoalPalette
import com.omnidot.ui.components.SectionHeader
import kotlinx.coroutines.launch
import java.time.LocalDate

@Composable
fun GoalsScreen(padding: PaddingValues, snackbar: SnackbarHostState, vm: GoalsViewModel = viewModel()) {
    val goals by vm.goals.collectAsStateWithLifecycle()
    val prefs by vm.preferences.collectAsStateWithLifecycle()
    val status by vm.applyStatus.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val today = LocalDate.now()
    var editor by remember { mutableStateOf<Goal?>(null) }
    var editorOpen by remember { mutableStateOf(false) }
    var detailId by remember { mutableStateOf<String?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        vm.firstGoalCreated.collect {
            if (Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            snackbar.showSnackbar("We'll ask at 9 pm how it went. Change this in Settings.")
        }
    }
    val active = remember(goals) { goals.filter { !it.archived } }
    val todays = remember(active, today) { active.filter { it.activeOn(today) } }
    // Opens on today each time; stepping back catches up on any earlier day that was not ticked in time. Days before
    // a goal started are reachable too (up to a year back), with a one-tap offer to start those goals from that day.
    val earliest = today.minusYears(1)
    var pickedDay by remember { mutableStateOf(today) }
    val day = pickedDay.coerceIn(earliest, today)
    val dayGoals = remember(active, day, todays) { if (day == today) todays else active.filter { it.activeOn(day) } }
    val notStarted = remember(active, day) { active.filter { day.isBefore(it.startDate) } }
    val context = LocalContext.current
    var noteFor by remember { mutableStateOf<Pair<String, LocalDate>?>(null) }
    val archived = remember(goals) { goals.filter { it.archived } }
    val colorsById = remember(goals) {
        goals.withIndex().associate { (index, goal) -> goal.id to GoalPalette.colorOf(goal, index) }
    }
    val listState = rememberLazyListState()

    Box(Modifier.fillMaxSize().padding(padding)) {
        LazyColumn(state = listState, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Text("Goals", style = MaterialTheme.typography.headlineMedium)
                Text("Mark the days you showed up. Your lock screen keeps count.", style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            item {
                ProgressCard(goals, active.isNotEmpty(), today, prefs.vesselShape, prefs.profileVariant,
                    animateVessel = !listState.isScrollInProgress)
            }
            if (active.isNotEmpty()) {
                item {
                    Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { pickedDay = day.minusDays(1) }, enabled = day > earliest) {
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = "Previous day")
                        }
                        TextButton(
                            onClick = {
                                android.app.DatePickerDialog(context, { _, y, m, d -> pickedDay = LocalDate.of(y, m + 1, d) },
                                    day.year, day.monthValue - 1, day.dayOfMonth).apply {
                                    val zone = java.time.ZoneId.systemDefault()
                                    datePicker.minDate = earliest.atStartOfDay(zone).toInstant().toEpochMilli()
                                    datePicker.maxDate = today.atStartOfDay(zone).toInstant().toEpochMilli()
                                }.show()
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text(dayLabel(day, today), style = MaterialTheme.typography.titleMedium) }
                        IconButton(onClick = { pickedDay = day.plusDays(1) }, enabled = day < today) {
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = "Next day")
                        }
                    }
                }
                if (notStarted.isNotEmpty()) {
                    item { StartFromCard(notStarted, day) { vm.startFrom(notStarted.map { it.id }.toSet(), day) } }
                }
                items(dayGoals, key = { "day-${it.id}" }) { goal ->
                    TodayRow(goal, day, colorsById.getValue(goal.id),
                        onToggle = { vm.toggle(goal.id, day) }, onNote = { noteFor = goal.id to day },
                        onEdit = { editor = goal; editorOpen = true })
                }
            }
            item { SectionHeader("All goals") }
            if (active.isEmpty()) {
                item {
                    Text("No goals yet. Add a small habit, a medium goal, or a big dream.", style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            items(active, key = { it.id }) { goal -> GoalRow(goal, today, colorsById.getValue(goal.id), onClick = { detailId = goal.id }, onEdit = { editor = goal; editorOpen = true }) }
            if (archived.isNotEmpty()) {
                item { SectionHeader("Archived") }
                items(archived, key = { "archived-${it.id}" }) { goal ->
                    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface) {
                        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            GoalIconBadge(goal, colorsById.getValue(goal.id))
                            Spacer(Modifier.width(12.dp))
                            Text(goal.title, style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f),
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            TextButton(onClick = { vm.restore(goal.copy(archived = false)) }) { Text("Restore") }
                        }
                    }
                }
            }
            item { LockscreenSection(prefs, goals, status, vm) }
        }
        ExtendedFloatingActionButton(
            onClick = { editor = null; editorOpen = true },
            icon = { Icon(Icons.Rounded.Add, contentDescription = null) }, text = { Text("New goal") },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        )
    }

    fun archiveGoal(goal: Goal) {
        vm.archive(goal)
        scope.launch {
            if (snackbar.showSnackbar("Goal archived", actionLabel = "Undo", withDismissAction = true) == SnackbarResult.ActionPerformed) vm.restore(goal)
        }
    }
    fun deleteGoal(goal: Goal) {
        vm.delete(goal)
        scope.launch {
            if (snackbar.showSnackbar("Goal deleted", actionLabel = "Undo", withDismissAction = true) == SnackbarResult.ActionPerformed) vm.restore(goal)
        }
    }

    if (editorOpen) GoalEditorSheet(
        editor, goals, onDismiss = { editorOpen = false },
        onArchive = { editorOpen = false; editor?.let { archiveGoal(it) } },
        onDelete = { editorOpen = false; editor?.let { deleteGoal(it) } },
    ) { vm.save(it); editorOpen = false }
    noteFor?.let { (id, date) ->
        goals.firstOrNull { it.id == id }?.let { goal ->
            NoteDialog(goal.title, noteLabel(date, today), goal.dayNotes[date].orEmpty(), onDismiss = { noteFor = null }) {
                vm.setDayNote(id, date, it); noteFor = null
            }
        }
    }
    goals.firstOrNull { it.id == detailId }?.let { goal ->
        GoalDetailSheet(
            goal = goal, color = colorsById.getValue(goal.id), onDismiss = { detailId = null },
            onToggle = { vm.toggle(goal.id, it) },
            onNote = { noteFor = goal.id to it },
            onEdit = { detailId = null; editor = goal; editorOpen = true },
            onArchive = { detailId = null; archiveGoal(goal) },
            onDelete = { detailId = null; deleteGoal(goal) },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TodayRow(goal: Goal, day: LocalDate, color: Int, onToggle: () -> Unit, onNote: () -> Unit, onEdit: () -> Unit) {
    val done = day in goal.checkIns
    val note = goal.dayNotes[day]
    val dot = Color(color)
    Surface(
        Modifier.fillMaxWidth()
            .combinedClickable(onClickLabel = "Toggle ${goal.title}", onLongClickLabel = "Edit ${goal.title}", onClick = onToggle, onLongClick = onEdit)
            .semantics { stateDescription = if (done) "Done" else "Not done" },
        shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(16.dp).clip(CircleShape).then(if (done) Modifier.background(dot) else Modifier.border(2.dp, dot, CircleShape)))
            Spacer(Modifier.width(12.dp))
            GoalIconBadge(goal, color)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(goal.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (note != null) {
                    Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                } else Row(verticalAlignment = Alignment.CenterVertically) {
                    TierShape(goal.tier, 10.dp); Spacer(Modifier.width(6.dp))
                    Text(goal.tier.label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            IconButton(onClick = onNote) {
                Icon(Icons.Rounded.EditNote, contentDescription = if (note == null) "Add note to ${goal.title}" else "Edit note on ${goal.title}",
                    tint = if (note == null) MaterialTheme.colorScheme.onSurfaceVariant else dot)
            }
            IconButton(onClick = onEdit) { Icon(Icons.Rounded.Edit, contentDescription = "Edit ${goal.title}") }
        }
    }
}

@Composable
private fun GoalRow(goal: Goal, today: LocalDate, color: Int, onClick: () -> Unit, onEdit: () -> Unit) {
    val (done, elapsed) = GoalDays.progress(goal, today)
    Surface(Modifier.fillMaxWidth().clickable(onClick = onClick), shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface) {
        Row(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            TierShape(goal.tier, 14.dp)
            Spacer(Modifier.width(12.dp))
            GoalIconBadge(goal, color)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(goal.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (elapsed == 0) "Starts ${goal.startDate}" else "$done of $elapsed days",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = onEdit) { Icon(Icons.Rounded.Edit, contentDescription = "Edit ${goal.title}") }
        }
    }
}

@Composable
private fun StartFromCard(goals: List<Goal>, day: LocalDate, onStart: () -> Unit) {
    val first = goals.minOf { it.startDate }
    val what = if (goals.size == 1) "${goals.single().title} starts" else "${goals.size} goals start"
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text("$what on ${first.format(dayFormat)}.", style = MaterialTheme.typography.bodyMedium)
            Text("Start ${if (goals.size == 1) "it" else "them"} from ${day.format(dayFormat)} to tick this day.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FilledTonalButton(onClick = onStart, modifier = Modifier.padding(top = 12.dp)) { Text("Start from ${day.format(dayFormat)}") }
        }
    }
}

private val dayFormat = java.time.format.DateTimeFormatter.ofPattern("EEE, d MMM")

/** The day stepper's label: "Today", "Yesterday" or e.g. "Mon, 1 Dec". */
private fun dayLabel(date: LocalDate, today: LocalDate): String = when (date) {
    today -> "Today"
    today.minusDays(1) -> "Yesterday"
    else -> date.format(dayFormat)
}

/** "Today", "Yesterday" or the date, for the note dialog's field label. */
internal fun noteLabel(date: LocalDate, today: LocalDate): String = when (date) {
    today -> "Today's note"
    today.minusDays(1) -> "Yesterday's note"
    else -> "Note for ${date.format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM))}"
}
