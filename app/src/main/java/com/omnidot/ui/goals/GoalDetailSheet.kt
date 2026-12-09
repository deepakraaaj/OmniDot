package com.omnidot.ui.goals

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.ui.unit.dp
import com.omnidot.goals.Goal
import com.omnidot.goals.GoalDays
import android.view.HapticFeedbackConstants
import androidx.compose.ui.platform.LocalView
import com.omnidot.ui.components.RaisedOutlineButton
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun GoalDetailSheet(
    goal: Goal,
    color: Int,
    onDismiss: () -> Unit,
    onToggle: (LocalDate) -> Unit,
    onNote: (LocalDate) -> Unit,
    onEdit: () -> Unit,
    onArchive: () -> Unit,
    onDelete: () -> Unit,
) {
    val today = LocalDate.now()
    val view = LocalView.current
    var month by remember { mutableStateOf(YearMonth.from(today)) }
    val (done, elapsed) = GoalDays.progress(goal, today)
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GoalIconBadge(goal, color)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(goal.title, style = MaterialTheme.typography.titleLarge)
                    Text("$done of $elapsed days",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TierShape(goal.tier, 16.dp)
            }
            goal.note?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 12.dp))
            }
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { month = month.minusMonths(1) }) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Previous month") }
                Text("${month.month.getDisplayName(TextStyle.FULL, Locale.getDefault())} ${month.year}",
                    style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                IconButton(onClick = { month = month.plusMonths(1) }, enabled = month < YearMonth.from(today)) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Next month")
                }
            }
            val lead = month.atDay(1).dayOfWeek.value - 1
            val cells = List<LocalDate?>(lead) { null } + (1..month.lengthOfMonth()).map { month.atDay(it) }
            cells.chunked(7).forEach { week ->
                Row(Modifier.fillMaxWidth()) {
                    (0 until 7).forEach { i ->
                        val date = week.getOrNull(i)
                        Box(Modifier.weight(1f).aspectRatio(1f).padding(4.dp), contentAlignment = Alignment.Center) {
                            if (date != null) {
                                val checked = date in goal.checkIns && goal.activeOn(date)
                                val enabled = goal.canCheckIn(date, today)
                                Box(
                                    Modifier.fillMaxSize().clip(CircleShape)
                                        .then(if (checked) Modifier.background(androidx.compose.ui.graphics.Color(color)) else Modifier)
                                        .then(if (date == today && !checked) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, CircleShape) else Modifier)
                                        .combinedClickable(
                                            enabled = enabled,
                                            onLongClickLabel = "Note for ${date.dayOfMonth}",
                                            onLongClick = { onNote(date) },
                                        ) {
                                            view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                                            onToggle(date)
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text("${date.dayOfMonth}", style = MaterialTheme.typography.bodyMedium,
                                        color = when {
                                            checked -> androidx.compose.ui.graphics.Color(0xFF121417)
                                            enabled -> MaterialTheme.colorScheme.onSurface
                                            else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .4f)
                                        })
                                    if (date in goal.dayNotes) {
                                        Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp).size(4.dp).clip(CircleShape)
                                            .background(if (checked) androidx.compose.ui.graphics.Color(0xFF121417) else androidx.compose.ui.graphics.Color(color)))
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Text("Long-press a day to add a note.", style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
            val monthNotes = goal.dayNotes.filterKeys { YearMonth.from(it) == month }.toSortedMap(reverseOrder())
            monthNotes.forEach { (date, text) ->
                Row(
                    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable { onNote(date) }.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(Icons.Rounded.EditNote, contentDescription = null, tint = androidx.compose.ui.graphics.Color(color), modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Text("${date.dayOfMonth} ${date.month.getDisplayName(TextStyle.SHORT, Locale.getDefault())}",
                        style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(56.dp))
                    Text(text, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RaisedOutlineButton(onClick = onEdit, modifier = Modifier.weight(1f)) { Text("Edit") }
                RaisedOutlineButton(onClick = onArchive, modifier = Modifier.weight(1f)) { Text("Archive") }
                RaisedOutlineButton(onClick = onDelete, modifier = Modifier.weight(1f)) { Text("Delete") }
            }
        }
    }
}
