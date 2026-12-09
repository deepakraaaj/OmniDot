package com.omnidot.goals

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class CelebrationTest {
    private val today = LocalDate.of(2026, 10, 12)
    private fun goal(id: String, checks: Set<LocalDate> = emptySet()) =
        Goal(id, "g", GoalTier.SMALL.defaultEmoji, GoalTier.SMALL, LocalDate.of(2026, 10, 1), null, checks, false)

    private fun tick(list: List<Goal>, id: String, day: LocalDate) =
        list.map { if (it.id == id) it.copy(checkIns = it.checkIns + day) else it }

    @Test
    fun `ticking today celebrates`() {
        val before = listOf(goal("a"))
        val result = CelebrationRules.after(before, tick(before, "a", today), "a", today, today)
        assertEquals(Celebration("a", today, true, 0, 1), result)
    }

    @Test
    fun `undo does not celebrate`() {
        val after = listOf(goal("a"))
        val before = tick(after, "a", today)
        assertNull(CelebrationRules.after(before, after, "a", today, today))
    }

    @Test
    fun `day complete only when every goal is done`() {
        val start = listOf(goal("a"), goal("b"))
        val one = tick(start, "a", today)
        assertFalse(CelebrationRules.after(start, one, "a", today, today)!!.dayComplete)
        val both = tick(one, "b", today)
        assertTrue(CelebrationRules.after(one, both, "b", today, today)!!.dayComplete)
    }

    @Test
    fun `back-filling yesterday reports the joined streak`() {
        val yesterday = today.minusDays(1)
        val before = listOf(goal("a", setOf(today, today.minusDays(2))))
        val result = CelebrationRules.after(before, tick(before, "a", yesterday), "a", yesterday, today)!!
        assertEquals(yesterday, result.day)
        assertEquals(1, result.streakBefore)
        assertEquals(3, result.streakAfter)
    }

    @Test
    fun `unknown goal id returns null`() {
        val before = listOf(goal("a"))
        assertNull(CelebrationRules.after(before, tick(before, "a", today), "zzz", today, today))
    }
}
