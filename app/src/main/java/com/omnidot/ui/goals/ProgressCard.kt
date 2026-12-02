package com.omnidot.ui.goals

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.omnidot.goals.DayFill
import com.omnidot.goals.Goal
import com.omnidot.goals.GoalDays
import com.omnidot.goals.ProgressRange
import com.omnidot.goals.ProgressView
import com.omnidot.goals.VesselCopy
import com.omnidot.ui.vessel.DayVessel
import com.omnidot.vessel.ProfileVariant
import com.omnidot.vessel.VesselShape
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

@Composable
fun ProgressCard(goals: List<Goal>, hasActiveGoals: Boolean, today: LocalDate, shape: VesselShape, variant: ProfileVariant, animateVessel: Boolean) {
    var view by rememberSaveable { mutableStateOf(ProgressView.DAY) }
    val (done, of) = remember(goals, today) { GoalDays.showedUp(goals, today, 21) }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (of > 0) {
            Text(VesselCopy.showedUp(done, of, 21), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
        }
        val views = ProgressView.entries
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            views.forEachIndexed { i, v ->
                SegmentedButton(
                    selected = view == v, onClick = { view = v },
                    shape = SegmentedButtonDefaults.itemShape(i, views.size),
                ) { Text(v.name.lowercase().replaceFirstChar { it.uppercase() }) }
            }
        }
        Spacer(Modifier.height(12.dp))
        when (view) {
            ProgressView.DAY -> DayTab(remember(goals, today) { GoalDays.dayFill(today, goals, today) }, hasActiveGoals, shape, variant, animateVessel)
            ProgressView.WEEK -> WeekTab(goals, today, shape, variant)
            ProgressView.MONTH -> MonthTab(goals, today, shape, variant)
        }
    }
}

@Composable
private fun DayTab(fill: DayFill?, hasActiveGoals: Boolean, shape: VesselShape, variant: ProfileVariant, animateVessel: Boolean) {
    if (fill == null) {
        Text(VesselCopy.emptyState(hasActiveGoals), style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
            modifier = Modifier.padding(vertical = 24.dp))
    } else {
        DayVessel(fill, shape, variant, Modifier.fillMaxWidth().height(240.dp), animated = animateVessel)
        Spacer(Modifier.height(8.dp))
        Text(VesselCopy.count(fill), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Text(VesselCopy.line(fill), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

@Composable
private fun WeekTab(goals: List<Goal>, today: LocalDate, shape: VesselShape, variant: ProfileVariant) {
    val days = remember(goals, today) { ProgressRange.week(today).map { it to GoalDays.dayFill(it, goals, today) } }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        days.forEach { (date, fill) ->
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(44.dp)) {
                DayCell(date, fill, today, 40.dp, shape, variant)
                // The cell already speaks the day and count; keep these labels visual only.
                Text(date.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.getDefault()), style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.clearAndSetSemantics {})
                // Reserve the line so the row stays level when a day has no count.
                Text(if (fill != null) "${fill.done}/${fill.active}" else " ", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.clearAndSetSemantics {})
            }
        }
    }
}

@Composable
private fun MonthTab(goals: List<Goal>, today: LocalDate, shape: VesselShape, variant: ProfileVariant) {
    val rows = remember(goals, today) {
        ProgressRange.month(today).map { date -> date?.let { it to GoalDays.dayFill(it, goals, today) } }.chunked(7)
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        rows.forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                for (i in 0 until 7) {
                    val day = row.getOrNull(i)
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        if (day != null) DayCell(day.first, day.second, today, 28.dp, shape, variant)
                        else Spacer(Modifier.size(32.dp))
                    }
                }
            }
        }
    }
}

/** One day: a vessel, a faint dot for the future, nothing for a day with no goal. Today gets a ring. */
@Composable
private fun DayCell(date: LocalDate, fill: DayFill?, today: LocalDate, size: Dp, shape: VesselShape, variant: ProfileVariant) {
    val ring = if (date == today) Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(size / 3)) else Modifier
    val label = VesselCopy.dayCell(date, fill, today)
    Box(Modifier.size(size + 4.dp).then(ring).padding(2.dp).clearAndSetSemantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        when {
            date.isAfter(today) -> Box(Modifier.size(6.dp).clip(CircleShape).background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f)))
            fill != null -> DayVessel(fill, shape, variant, Modifier.size(size), animated = false)
        }
    }
}
