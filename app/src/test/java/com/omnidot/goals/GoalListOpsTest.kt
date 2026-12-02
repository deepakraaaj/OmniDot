package com.omnidot.goals

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class GoalListOpsTest {
    private val today = LocalDate.of(2026, 10, 12)
    private val a = Goal("a", "A", "🌱", GoalTier.SMALL, LocalDate.of(2026, 10, 1), null, emptySet())
    private val b = a.copy(id = "b", title = "B")

    @Test
    fun `upsert replaces in place and appends new`() {
        val updated = GoalListOps.upsert(listOf(a, b), a.copy(title = "A2"))
        assertEquals(listOf("A2", "B"), updated.map { it.title })
        assertEquals(3, GoalListOps.upsert(updated, a.copy(id = "c")).size)
    }

    @Test
    fun `edit keeps check-ins made while the editor was open`() {
        val stored = a.withCheckIn(today, true, today, at = 42L)
        val edited = a.copy(title = "A2", tier = GoalTier.BIG, endDate = today.plusDays(30), color = 7, archived = true)
        val merged = GoalListOps.mergeEdit(listOf(stored, b), edited)
        assertEquals(listOf("a", "b"), merged.map { it.id })
        val m = merged.first()
        assertEquals(edited.copy(checkIns = setOf(today), checkInAt = mapOf(today to 42L)), m)
    }

    @Test
    fun `edit cannot remove a check-in either`() {
        val stored = a.withCheckIn(today, true, today, at = 1L)
        val edited = stored.copy(title = "A2", checkIns = emptySet(), checkInAt = emptyMap())
        assertEquals(setOf(today), GoalListOps.mergeEdit(listOf(stored), edited).single().checkIns)
    }

    @Test
    fun `edit of a new goal appends it as is`() {
        val c = a.copy(id = "c", checkIns = setOf(today))
        assertEquals(listOf(a, c), GoalListOps.mergeEdit(listOf(a), c))
    }

    @Test
    fun `check-in for a missing or archived goal is a no-op`() {
        val list = listOf(a, b.copy(archived = true))
        assertEquals(list, GoalListOps.setCheckIn(list, "gone", today, true, today))
        assertEquals(list, GoalListOps.setCheckIn(list, "b", today, true, today))
    }

    @Test
    fun `set check-in and toggle update only the target goal`() {
        val done = GoalListOps.setCheckIn(listOf(a, b), "a", today, true, today)
        assertTrue(today in done[0].checkIns)
        assertTrue(done[1].checkIns.isEmpty())
        assertTrue(GoalListOps.toggle(done, "a", today, today)[0].checkIns.isEmpty())
        assertEquals(listOf(b), GoalListOps.remove(done, "a"))
    }

    @Test
    fun `checking in records the time and undoing clears it`() {
        val on = GoalListOps.setCheckIn(listOf(a), "a", today, true, today, at = 42L).single()
        assertEquals(42L, on.checkInAt[today])
        val off = GoalListOps.setCheckIn(listOf(on), "a", today, false, today, at = 99L).single()
        assertFalse(today in off.checkIns); assertNull(off.checkInAt[today])
    }

    @Test
    fun `toggle records the time`() {
        assertEquals(7L, GoalListOps.toggle(listOf(a), "a", today, today, at = 7L).single().checkInAt[today])
    }

    @Test
    fun `redundant check-in keeps the original time`() {
        val first = a.withCheckIn(today, true, today, at = 10L)
        assertEquals(10L, first.withCheckIn(today, true, today, at = 99L).checkInAt[today])
    }
}
