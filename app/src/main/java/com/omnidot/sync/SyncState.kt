package com.omnidot.sync

import com.omnidot.goals.Goal
import java.time.LocalDate

/** When a goal's parts last changed, in milliseconds since 1970. A tick's own time is the goal's checkInAt, or 0. */
data class GoalStamps(
    val edited: Long = 0,
    val deleted: Long? = null,
    val unticks: Map<LocalDate, Long> = emptyMap(),
    /** Day notes, including removed ones. */
    val notes: Map<LocalDate, Long> = emptyMap(),
)

/**
 * The goals and what is needed to merge them. [trash] holds deleted goals by id: they still take part in merging, so
 * an undo elsewhere brings back every tick.
 */
data class SyncState(
    val goals: List<Goal> = emptyList(),
    val trash: Map<String, Goal> = emptyMap(),
    val stamps: Map<String, GoalStamps> = emptyMap(),
) {
    fun stampsOf(id: String): GoalStamps = stamps[id] ?: GoalStamps()
    fun find(id: String): Goal? = goals.firstOrNull { it.id == id } ?: trash[id]
}

/** Everything about a goal that is edited as one unit, as text the desktop app builds the same way. */
internal fun details(g: Goal): String = listOf(
    g.title, g.emoji, g.tier.name, g.startDate, g.endDate ?: "", g.archived, g.color ?: "", g.icon ?: "", g.note ?: "",
).joinToString("\u0000")

object SyncRecorder {
    /**
     * The state after the user changed the goals to [after]. Every change is stamped later than what it replaces,
     * even if the clock moved back.
     */
    fun record(before: SyncState, after: List<Goal>, now: Long): SyncState {
        val trash = before.trash.toMutableMap()
        val stamps = before.stamps.toMutableMap()
        val kept = after.mapTo(HashSet()) { it.id }
        before.goals.filter { it.id !in kept }.forEach { goal ->
            val s = before.stampsOf(goal.id)
            stamps[goal.id] = s.copy(deleted = maxOf(now, s.edited + 1, (s.deleted ?: 0) + 1))
            trash[goal.id] = goal
        }
        val goals = after.map { changed ->
            var s = before.stampsOf(changed.id)
            val old = before.find(changed.id)
            val restored = trash.remove(changed.id)
            // The other device may have added to a deleted goal since.
            val goal = restored?.let { changed.copy(checkIns = it.checkIns, checkInAt = it.checkInAt, dayNotes = it.dayNotes) } ?: changed
            if (restored != null || old == null || details(old) != details(goal)) {
                s = s.copy(edited = maxOf(now, s.edited + 1, (s.deleted ?: 0) + 1))
            }
            val oldTicks = old?.checkIns.orEmpty()
            val times = goal.checkInAt.toMutableMap()
            val unticks = s.unticks.toMutableMap()
            (goal.checkIns - oldTicks).forEach { day ->
                val at = times[day] ?: now
                times[day] = unticks.remove(day)?.let { maxOf(at, it + 1) } ?: at
            }
            (oldTicks - goal.checkIns).forEach { day -> unticks[day] = maxOf(now, (old?.checkInAt?.get(day) ?: 0) + 1) }
            val oldNotes = old?.dayNotes.orEmpty()
            val notes = s.notes.toMutableMap()
            (oldNotes.keys + goal.dayNotes.keys).filter { oldNotes[it] != goal.dayNotes[it] }
                .forEach { day -> notes[day] = maxOf(now, (notes[day] ?: 0) + 1) }
            stamps[goal.id] = s.copy(unticks = unticks, notes = notes)
            goal.copy(checkInAt = times)
        }
        return SyncState(goals, trash, stamps.withoutEmpty())
    }
}

object SyncMerge {
    /**
     * Combines two copies: for each tick, note, set of details and deletion, the newer change wins. The phone's order
     * is kept, with goals new to it at the end.
     */
    fun merge(phone: SyncState, other: SyncState): SyncState {
        val goals = mutableListOf<Goal>()
        val trash = mutableMapOf<String, Goal>()
        val stamps = mutableMapOf<String, GoalStamps>()
        val ids = LinkedHashSet<String>()
        phone.goals.mapTo(ids) { it.id }
        other.goals.mapTo(ids) { it.id }
        ids += phone.trash.keys
        ids += other.trash.keys
        for (id in ids) {
            val a = phone.find(id)
            val b = other.find(id)
            val (goal, s) = when {
                a != null && b != null -> mergeGoal(a, phone.stampsOf(id), b, other.stampsOf(id))
                a != null -> a to phone.stampsOf(id)
                else -> b!! to other.stampsOf(id)
            }
            if (s.deleted != null && s.deleted >= s.edited) trash[id] = goal else goals += goal
            stamps[id] = s
        }
        return SyncState(goals, trash, stamps.withoutEmpty())
    }

    private fun mergeGoal(a: Goal, sa: GoalStamps, b: Goal, sb: GoalStamps): Pair<Goal, GoalStamps> {
        val newer = if (sb.edited > sa.edited || (sb.edited == sa.edited && compareUtf8(details(b), details(a)) > 0)) b else a

        // A day never touched has time -1. On equal times a tick beats an untick.
        fun tick(g: Goal, s: GoalStamps, day: LocalDate): Pair<Long, Boolean> =
            if (day in g.checkIns) (g.checkInAt[day] ?: 0L) to true else (s.unticks[day] ?: -1L) to false
        val checkIns = mutableSetOf<LocalDate>()
        val times = mutableMapOf<LocalDate, Long>()
        val unticks = mutableMapOf<LocalDate, Long>()
        for (day in a.checkIns + b.checkIns + sa.unticks.keys + sb.unticks.keys) {
            val (time, ticked) = maxOf(tick(a, sa, day), tick(b, sb, day), compareBy({ it.first }, { it.second }))
            if (ticked) {
                checkIns += day
                if (time > 0) times[day] = time
            } else unticks[day] = time
        }

        fun note(g: Goal, s: GoalStamps, day: LocalDate): Pair<Long, String> {
            val text = g.dayNotes[day].orEmpty()
            return (s.notes[day] ?: if (text.isEmpty()) -1L else 0L) to text
        }
        val dayNotes = mutableMapOf<LocalDate, String>()
        val noteTimes = mutableMapOf<LocalDate, Long>()
        for (day in a.dayNotes.keys + b.dayNotes.keys + sa.notes.keys + sb.notes.keys) {
            val x = note(a, sa, day)
            val y = note(b, sb, day)
            val (time, text) = if (y.first > x.first || (y.first == x.first && compareUtf8(y.second, x.second) > 0)) y else x
            if (time > 0) noteTimes[day] = time
            if (text.isNotEmpty()) dayNotes[day] = text
        }
        val deleted = listOfNotNull(sa.deleted, sb.deleted).maxOrNull()
        return newer.copy(checkIns = checkIns, checkInAt = times, dayNotes = dayNotes) to
            GoalStamps(maxOf(sa.edited, sb.edited), deleted, unticks, noteTimes)
    }

    /** The desktop app compares text as UTF-8 bytes; Kotlin's own order differs for some characters. */
    private fun compareUtf8(a: String, b: String): Int {
        val x = a.toByteArray()
        val y = b.toByteArray()
        for (i in 0 until minOf(x.size, y.size)) {
            val difference = (x[i].toInt() and 0xFF) - (y[i].toInt() and 0xFF)
            if (difference != 0) return difference
        }
        return x.size - y.size
    }
}

private fun Map<String, GoalStamps>.withoutEmpty(): Map<String, GoalStamps> = filterValues { it != GoalStamps() }
