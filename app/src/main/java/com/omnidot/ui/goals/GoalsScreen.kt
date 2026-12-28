package com.omnidot.ui.goals

import android.Manifest
import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.omnidot.goals.Goal
import com.omnidot.goals.GoalDays
import com.omnidot.goals.GoalPalette
import com.omnidot.ui.components.Flame
import com.omnidot.ui.components.ParticleBurstLayer
import com.omnidot.ui.components.RaisedButton
import com.omnidot.ui.components.RaisedCard
import com.omnidot.ui.components.RaisedIconButton
import com.omnidot.ui.components.SectionHeader
import com.omnidot.ui.components.StreakFlame
import com.omnidot.ui.components.rememberBurstState
import com.omnidot.ui.components.rememberReducedMotion
import com.omnidot.ui.theme.extras
import com.omnidot.ui.update.UpdateCard
import com.omnidot.ui.update.UpdateSheet
import com.omnidot.ui.update.WhatsNewSheet
import com.omnidot.update.Updates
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
    val update by Updates.state.collectAsStateWithLifecycle()
    var updateOpen by remember { mutableStateOf(false) }
    var newsOpen by remember { mutableStateOf(Updates.justUpdated(context)) }
    LifecycleResumeEffect(Unit) {
        val looking = scope.launch { Updates.look() }
        onPauseOrDispose { looking.cancel() }
    }
    var noteFor by remember { mutableStateOf<Pair<String, LocalDate>?>(null) }
    val archived = remember(goals) { goals.filter { it.archived } }
    val colorsById = remember(goals) {
        goals.withIndex().associate { (index, goal) -> goal.id to GoalPalette.colorOf(goal, index) }
    }
    val listState = rememberLazyListState()
    val lockscreenVisible by remember { derivedStateOf {
        val info = listState.layoutInfo
        info.visibleItemsInfo.firstOrNull { it.key == "lockscreen-pinned" }?.let { it.offset < info.viewportEndOffset / 2 } == true
    } }
    val dayStreak = remember(goals, today) { GoalDays.dayStreak(goals, today) }
    val todayFill = remember(goals, today) { GoalDays.dayFill(today, goals, today) }

    // Celebration: bubble centres (root coordinates) and the overlay box, kept out of state; read only on a check-in.
    val bubbleCentres = remember { mutableMapOf<String, Offset>() }
    val boxBounds = remember { arrayOf(Rect.Zero) }
    val burst = rememberBurstState()
    val bigBurst = rememberBurstState()
    val reduced = rememberReducedMotion()
    val view = LocalView.current
    val gold by rememberUpdatedState(MaterialTheme.extras.gold)
    val flame by rememberUpdatedState(MaterialTheme.extras.flame)
    val reducedNow by rememberUpdatedState(reduced)
    val currentColors by rememberUpdatedState(colorsById)
    var flameBounce by remember { mutableIntStateOf(0) }
    var bannerText by remember { mutableStateOf("") }
    var bannerStreak by remember { mutableIntStateOf(0) }
    var bannerVisible by remember { mutableStateOf(false) }
    LaunchedEffect(vm) {
        vm.celebrations.collect { c ->
            view.performHapticFeedback(
                if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY,
            )
            if (c.streakAfter > c.streakBefore) flameBounce++
            val box = boxBounds[0]
            val goalColor = currentColors[c.goalId]?.let { Color(it) } ?: gold
            if (!reducedNow) {
                bubbleCentres[c.goalId]?.let { burst.fire(it - box.topLeft, listOf(goalColor, gold), 16) }
            }
            if (c.dayComplete) {
                if (!reducedNow) bigBurst.fire(Offset(box.width / 2f, 0f), listOf(goalColor, gold, flame), 60)
                val now = LocalDate.now()
                bannerText = when (c.day) {
                    now -> "All done today"
                    now.minusDays(1) -> "Yesterday's all done"
                    else -> "${c.day.format(dayFormat)} all done"
                }
                bannerStreak = c.streakAfter
                bannerVisible = true
            }
        }
    }

    Box(Modifier.fillMaxSize().padding(padding).onGloballyPositioned { boxBounds[0] = it.boundsInRoot() }) {
        LazyColumn(state = listState, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 0.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item(key = "top-spacer") { Spacer(Modifier.height(4.dp)) }
            if (update.version != null) item(key = "update") { UpdateCard(update) { updateOpen = true } }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StreakFlame(dayStreak, bounceKey = flameBounce)
                    Spacer(Modifier.width(8.dp))
                    Text("day streak", style = MaterialTheme.typography.titleLarge)
                }
                todayFill?.let {
                    Text("Today: ${it.done} of ${it.active} done", style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item {
                ProgressCard(goals, active.isNotEmpty(), today, prefs.vesselShape, prefs.profileVariant,
                    animateVessel = !listState.isScrollInProgress)
            }
            if (active.isNotEmpty()) {
                item {
                    Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (day > earliest) {
                            RaisedIconButton({ pickedDay = day.minusDays(1) }, Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Previous day",
                                Modifier.minimumInteractiveComponentSize(), size = 40.dp)
                        } else Spacer(Modifier.size(48.dp))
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
                        if (day < today) {
                            RaisedIconButton({ pickedDay = day.plusDays(1) }, Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Next day",
                                Modifier.minimumInteractiveComponentSize(), size = 40.dp)
                        } else Spacer(Modifier.size(48.dp))
                    }
                }
                if (notStarted.isNotEmpty()) {
                    item { StartFromCard(notStarted, day) { vm.startFrom(notStarted.map { it.id }.toSet(), day) } }
                }
                items(dayGoals, key = { "day-${it.id}" }) { goal ->
                    TodayRow(goal, day, colorsById.getValue(goal.id), bubbleCentres,
                        onToggle = { vm.checkIn(goal.id, day) }, onNote = { noteFor = goal.id to day },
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
                    RaisedCard(contentPadding = PaddingValues(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 10.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            GoalIconBadge(goal, colorsById.getValue(goal.id))
                            Spacer(Modifier.width(12.dp))
                            Text(goal.title, style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f),
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            RaisedButton(onClick = { vm.restore(goal.copy(archived = false)) }) { Text("Restore") }
                        }
                    }
                }
            }
            lockscreenItems(prefs, goals, status, vm, snackbar)
        }
        AnimatedVisibility(
            !lockscreenVisible, Modifier.align(Alignment.BottomEnd),
            enter = scaleIn() + fadeIn(), exit = scaleOut() + fadeOut(),
        ) {
            RaisedIconButton({ editor = null; editorOpen = true }, Icons.Rounded.Add, "New goal", Modifier.padding(16.dp))
        }
        ParticleBurstLayer(burst, Modifier.matchParentSize())
        ParticleBurstLayer(bigBurst, Modifier.matchParentSize())
        Box(Modifier.align(Alignment.TopCenter)) {
            AllDoneBanner(bannerText, bannerStreak, bannerVisible, onDismiss = { bannerVisible = false })
        }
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

    if (updateOpen) UpdateSheet { updateOpen = false }
    if (newsOpen) WhatsNewSheet { Updates.markSeen(context); newsOpen = false }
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

@Composable
private fun TodayRow(
    goal: Goal, day: LocalDate, color: Int, bubbleCentres: MutableMap<String, Offset>,
    onToggle: () -> Unit, onNote: () -> Unit, onEdit: () -> Unit,
) {
    val done = day in goal.checkIns
    val note = goal.dayNotes[day]
    val dot = Color(color)
    val goalId = goal.id
    // The row is the one toggle for TalkBack; the bubble is decorative to it but still tappable.
    RaisedCard(
        Modifier.fillMaxWidth(),
        onClick = onToggle, onLongClick = onEdit,
        role = Role.Checkbox, onClickLabel = "Toggle ${goal.title}", onLongClickLabel = "Edit ${goal.title}",
        semantics = { stateDescription = if (done) "Done" else "Not done" },
        contentPadding = PaddingValues(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CheckBubble(done, dot, onClick = onToggle, contentDescription = goal.title,
                modifier = Modifier.clearAndSetSemantics {}.onGloballyPositioned {
                    bubbleCentres[goalId] = it.positionInRoot() + Offset(it.size.width / 2f, it.size.height / 2f)
                })
            Spacer(Modifier.width(8.dp))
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
    val streak = remember(goal, today) { GoalDays.currentStreak(goal, today) }
    RaisedCard(Modifier.fillMaxWidth(), onClick = onClick, contentPadding = PaddingValues(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TierShape(goal.tier, 14.dp)
            Spacer(Modifier.width(12.dp))
            GoalIconBadge(goal, color)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(goal.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (elapsed == 0) "Starts ${goal.startDate}" else "$done of $elapsed days",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (streak >= 2) {
                Row(
                    Modifier.clip(CircleShape).border(2.dp, MaterialTheme.colorScheme.outline, CircleShape)
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                        .semantics(mergeDescendants = true) { contentDescription = "$streak day streak" },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Flame, contentDescription = null, tint = MaterialTheme.extras.flame, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("$streak", style = MaterialTheme.typography.labelLarge)
                }
            }
            IconButton(onClick = onEdit) { Icon(Icons.Rounded.Edit, contentDescription = "Edit ${goal.title}") }
        }
    }
}

@Composable
private fun StartFromCard(goals: List<Goal>, day: LocalDate, onStart: () -> Unit) {
    val first = goals.minOf { it.startDate }
    val what = if (goals.size == 1) "${goals.single().title} starts" else "${goals.size} goals start"
    RaisedCard(Modifier.fillMaxWidth()) {
        Text("$what on ${first.format(dayFormat)}.", style = MaterialTheme.typography.bodyMedium)
        Text("Start ${if (goals.size == 1) "it" else "them"} from ${day.format(dayFormat)} to tick this day.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        RaisedButton(onClick = onStart, modifier = Modifier.padding(top = 12.dp)) { Text("Start from ${day.format(dayFormat)}") }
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
