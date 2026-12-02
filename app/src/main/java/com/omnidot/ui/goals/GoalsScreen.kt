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
            if (todays.isNotEmpty()) {
                item { SectionHeader("Today") }
                items(todays, key = { "today-${it.id}" }) { goal ->
                    TodayRow(goal, today, colorsById.getValue(goal.id),
                        onToggle = { vm.toggle(goal.id, today) }, onEdit = { editor = goal; editorOpen = true })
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
    goals.firstOrNull { it.id == detailId }?.let { goal ->
        GoalDetailSheet(
            goal = goal, color = colorsById.getValue(goal.id), onDismiss = { detailId = null },
            onToggle = { vm.toggle(goal.id, it) },
            onEdit = { detailId = null; editor = goal; editorOpen = true },
            onArchive = { detailId = null; archiveGoal(goal) },
            onDelete = { detailId = null; deleteGoal(goal) },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TodayRow(goal: Goal, today: LocalDate, color: Int, onToggle: () -> Unit, onEdit: () -> Unit) {
    val done = today in goal.checkIns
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
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TierShape(goal.tier, 10.dp); Spacer(Modifier.width(6.dp))
                    Text(goal.tier.label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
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
