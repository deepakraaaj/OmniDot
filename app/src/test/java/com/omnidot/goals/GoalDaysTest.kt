package com.omnidot.goals

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class GoalDaysTest {
    private val today = LocalDate.of(2026, 10, 12)
    private fun goal(
        tier: GoalTier,
        start: LocalDate = LocalDate.of(2026, 10, 1),
        end: LocalDate? = null,
        checks: Set<LocalDate> = emptySet(),
        archived: Boolean = false,
    ) = Goal("id-$tier-$start", "g", tier.defaultEmoji, tier, start, end, checks, archived)

    @Test
    fun `toggle only works inside range and not in the future`() {
        val g = goal(GoalTier.SMALL)
        assertTrue(g.toggle(today, today).checkIns.contains(today))
        assertFalse(g.toggle(today, today).toggle(today, today).checkIns.contains(today))
        assertEquals(g, g.toggle(today.plusDays(1), today))
        assertEquals(g, g.toggle(LocalDate.of(2026, 9, 1), today))
        assertTrue(g.withCheckIn(today, true, today).withCheckIn(today, true, today).checkIns == setOf(today))
    }

    @Test
    fun `streak counts back from today or yesterday`() {
        val checks = setOf(today.minusDays(1), today.minusDays(2), today.minusDays(4))
        assertEquals(2, GoalDays.currentStreak(goal(GoalTier.SMALL, checks = checks), today))
        assertEquals(3, GoalDays.currentStreak(goal(GoalTier.SMALL, checks = checks + today), today))
        assertEquals(0, GoalDays.currentStreak(goal(GoalTier.SMALL, checks = setOf(today.minusDays(3))), today))
    }

    @Test
    fun `progress counts check-ins over elapsed active days`() {
        val g = goal(GoalTier.SMALL, start = LocalDate.of(2026, 10, 3), checks = setOf(LocalDate.of(2026, 10, 3), LocalDate.of(2026, 10, 12), LocalDate.of(2026, 9, 1)))
        assertEquals(2 to 10, GoalDays.progress(g, today))
        val notStarted = goal(GoalTier.SMALL, start = today.plusDays(3))
        assertEquals(0 to 0, GoalDays.progress(notStarted, today))
    }

    private fun fg(id: String, start: LocalDate = LocalDate.of(2026, 10, 1), end: LocalDate? = null,
                   checks: Map<LocalDate, Long> = emptyMap(), archived: Boolean = false) =
        Goal(id, id, "🌱", GoalTier.SMALL, start, end, checks.keys, archived, null, checks)

    @Test
    fun `fill is done over active in check-in order`() {
        val d = today
        val a = fg("a", checks = mapOf(d to 200L)); val b = fg("b", checks = mapOf(d to 100L)); val c = fg("c")
        val fill = GoalDays.dayFill(d, listOf(a, b, c), today)!!
        assertEquals(3, fill.active)
        assertEquals(listOf(GoalPalette.colorOf(b, 1), GoalPalette.colorOf(a, 0)), fill.colors)
        assertEquals(2f / 3f, fill.fraction, 1e-6f)
    }

    @Test
    fun `goals with no time come first in list order`() {
        val legacy = Goal("l", "l", "🌱", GoalTier.SMALL, LocalDate.of(2026, 10, 1), null, setOf(today))
        val a = fg("a", checks = mapOf(today to 5L))
        val fill = GoalDays.dayFill(today, listOf(a, legacy), today)!!
        assertEquals(listOf(GoalPalette.colorOf(legacy, 1), GoalPalette.colorOf(a, 0)), fill.colors)
    }

    @Test
    fun `fill tracks goals added today`() {
        val gs = (1..4).map { fg("g$it", checks = if (it <= 2) mapOf(today to it.toLong()) else emptyMap()) }
        assertEquals(0.5f, GoalDays.dayFill(today, gs, today)!!.fraction, 1e-6f)
        val fill = GoalDays.dayFill(today, gs + fg("g5", start = today), today)!!
        assertEquals(5, fill.active); assertEquals(2, fill.done); assertEquals(0.4f, fill.fraction, 1e-6f)
        assertFalse(fill.isFull)
    }

    @Test
    fun `archived goals count on past days only`() {
        val y = today.minusDays(1)
        val arch = fg("x", checks = mapOf(y to 1L), archived = true)
        assertEquals(1, GoalDays.dayFill(y, listOf(arch), today)!!.done)
        assertNull(GoalDays.dayFill(today, listOf(arch), today))
        assertNull(GoalDays.dayFill(today, listOf(fg("e", end = y)), today))
        assertNull(GoalDays.dayFill(today, listOf(fg("s", start = today.plusDays(1))), today))
    }

    @Test
    fun `archived open-ended goal stops counting after its last check-in`() {
        // Four goals; "run" was last checked on Oct 5 and archived. Oct 8 had the other three, all done.
        val oct5 = LocalDate.of(2026, 10, 5); val oct8 = LocalDate.of(2026, 10, 8)
        val run = fg("run", checks = mapOf(LocalDate.of(2026, 10, 3) to 1L, oct5 to 1L), archived = true)
        val others = (1..3).map { fg("o$it", checks = mapOf(oct8 to it.toLong())) }
        val fill = GoalDays.dayFill(oct8, others + run, today)!!
        assertEquals(3, fill.active)
        assertTrue(fill.isFull)
    }

    @Test
    fun `archived goal still counts up to its last check-in, done or not`() {
        val oct3 = LocalDate.of(2026, 10, 3); val oct4 = LocalDate.of(2026, 10, 4); val oct5 = LocalDate.of(2026, 10, 5)
        val run = fg("run", checks = mapOf(oct3 to 1L, oct5 to 1L), archived = true)
        assertEquals(1, GoalDays.dayFill(oct3, listOf(run), today)!!.done)
        val missed = GoalDays.dayFill(oct4, listOf(run), today)!!
        assertEquals(1, missed.active); assertEquals(0, missed.done)
        assertEquals(1, GoalDays.dayFill(oct5, listOf(run), today)!!.done)
        assertNull(GoalDays.dayFill(LocalDate.of(2026, 10, 6), listOf(run), today))
    }

    @Test
    fun `archived goal end date caps its last check-in`() {
        val run = fg("run", end = LocalDate.of(2026, 10, 4), checks = mapOf(LocalDate.of(2026, 10, 6) to 1L), archived = true)
        assertEquals(0, GoalDays.dayFill(LocalDate.of(2026, 10, 4), listOf(run), today)!!.done)
        assertNull(GoalDays.dayFill(LocalDate.of(2026, 10, 5), listOf(run), today))
    }

    @Test
    fun `archived goal with no check-ins never counts`() {
        val run = fg("run", archived = true)
        (0L..11L).forEach { assertNull(GoalDays.dayFill(LocalDate.of(2026, 10, 1).plusDays(it), listOf(run), today)) }
    }

    @Test
    fun `undo removes one layer and keeps order`() {
        val a = fg("a"); val b = fg("b"); val c = fg("c")
        var gs = listOf(a, b, c).mapIndexed { i, g -> g.withCheckIn(today, true, today, at = i + 1L) }
        gs = gs.map { if (it.id == "b") it.withCheckIn(today, false, today) else it }
        assertEquals(listOf(GoalPalette.colorOf(a, 0), GoalPalette.colorOf(c, 2)), GoalDays.dayFill(today, gs, today)!!.colors)
    }

    @Test
    fun `future and goal-less days have no fill`() {
        val g = fg("a")
        assertNull(GoalDays.dayFill(today.plusDays(1), listOf(g), today))
        assertNull(GoalDays.dayFill(g.startDate.minusDays(1), listOf(g), today))
    }

    @Test
    fun `showedUp counts days with at least one done`() {
        val g = fg("a", start = today.minusDays(9), checks = mapOf(today to 1L, today.minusDays(3) to 1L, today.minusDays(9) to 1L))
        // window of 21 includes 10 active days (start..today), 3 done
        assertEquals(3 to 10, GoalDays.showedUp(listOf(g), today))
        assertEquals(1 to 3, GoalDays.showedUp(listOf(g), today, days = 3))
    }

    @Test
    fun `showedUp only counts days that had a goal`() {
        assertEquals(0 to 0, GoalDays.showedUp(emptyList(), today))
        assertEquals(1 to 1, GoalDays.showedUp(listOf(fg("a", start = today, checks = mapOf(today to 1L))), today))
    }

    private fun days(vararg offsets: Long) = offsets.map { today.minusDays(it) }.toSet()

    @Test
    fun `day streak counts consecutive days with any check-in`() {
        val a = fg("a", checks = days(0, 2).associateWith { 1L })
        val b = fg("b", checks = days(1).associateWith { 1L })
        assertEquals(3, GoalDays.dayStreak(listOf(a, b), today))
    }

    @Test
    fun `day streak starts yesterday when today is empty`() {
        val a = fg("a", checks = days(1, 2).associateWith { 1L })
        assertEquals(2, GoalDays.dayStreak(listOf(a), today))
    }

    @Test
    fun `a day with goals and nothing done breaks it`() {
        val a = fg("a", checks = days(0, 2).associateWith { 1L })
        assertEquals(1, GoalDays.dayStreak(listOf(a), today))
    }

    @Test
    fun `days with no active goal neither count nor break`() {
        val a = fg("a", end = today.minusDays(4), checks = days(4).associateWith { 1L })
        val b = fg("b", start = today.minusDays(1), checks = days(0, 1).associateWith { 1L })
        assertEquals(3, GoalDays.dayStreak(listOf(a, b), today))
    }

    @Test
    fun `no goals gives zero`() {
        assertEquals(0, GoalDays.dayStreak(emptyList(), today))
    }

    @Test
    fun `long streaks are counted fully`() {
        val start = today.minusDays(1200)
        val a = fg("a", start = start, checks = (0L..1200L).associate { today.minusDays(it) to 1L })
        assertEquals(1201, GoalDays.dayStreak(listOf(a), today))
    }
}
