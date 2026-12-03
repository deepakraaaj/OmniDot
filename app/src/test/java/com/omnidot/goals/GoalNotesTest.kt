package com.omnidot.goals

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class GoalNotesTest {
    private val today = LocalDate.of(2026, 12, 3)
    private val yesterday = today.minusDays(1)
    private val goal = Goal("g1", "Run", "🌱", GoalTier.SMALL, today.minusDays(10), null, emptySet())

    @Test
    fun `notes round trip through the codec`() {
        val noted = goal.copy(note = "Before 8 am", dayNotes = mapOf(yesterday to "Rainy", today to "Easy"))
        assertEquals(listOf(noted), GoalCodec.decode(GoalCodec.encode(listOf(noted))))
    }

    @Test
    fun `old data without note fields still decodes`() {
        val decoded = GoalCodec.decode("""[{"id":"a","title":"Read","tier":"SMALL","start":"2026-10-01"}]""").single()
        assertNull(decoded.note)
        assertTrue(decoded.dayNotes.isEmpty())
    }

    @Test
    fun `day note sets, trims, caps and blank removes`() {
        val set = goal.withDayNote(yesterday, "  Rainy  ", today)
        assertEquals("Rainy", set.dayNotes[yesterday])
        assertEquals(Goal.DAY_NOTE_MAX, goal.withDayNote(today, "x".repeat(900), today).dayNotes[today]?.length)
        assertTrue(set.withDayNote(yesterday, "   ", today).dayNotes.isEmpty())
    }

    @Test
    fun `day note for a future day or before the start is refused`() {
        assertEquals(goal, goal.withDayNote(today.plusDays(1), "later", today))
        assertEquals(goal, goal.withDayNote(goal.startDate.minusDays(1), "early", today))
    }

    @Test
    fun `day note needs no check-in`() {
        val noted = goal.withDayNote(yesterday, "Sick", today)
        assertTrue(noted.checkIns.isEmpty())
        assertEquals("Sick", noted.dayNotes[yesterday])
    }

    @Test
    fun `editor save keeps day notes written meanwhile but takes the goal note`() {
        val stored = goal.copy(dayNotes = mapOf(yesterday to "Rainy"))
        val edited = goal.copy(title = "Run 5 km", note = "Before 8 am")
        val saved = GoalListOps.mergeEdit(listOf(stored), edited).single()
        assertEquals(mapOf(yesterday to "Rainy"), saved.dayNotes)
        assertEquals("Before 8 am", saved.note)
        assertEquals("Run 5 km", saved.title)
    }

    @Test
    fun `start from moves only later starts back and keeps check-ins and notes`() {
        val later = goal.copy(id = "late", startDate = today, checkIns = setOf(today), dayNotes = mapOf(today to "Hi"))
        val earlier = goal.copy(id = "early")
        val result = GoalListOps.startFrom(listOf(later, earlier), setOf("late", "early"), yesterday)
        assertEquals(yesterday, result[0].startDate)
        assertEquals(setOf(today), result[0].checkIns)
        assertEquals(mapOf(today to "Hi"), result[0].dayNotes)
        assertEquals(earlier.startDate, result[1].startDate)
    }

    @Test
    fun `set day note touches only the target goal`() {
        val other = goal.copy(id = "g2")
        val result = GoalListOps.setDayNote(listOf(goal, other), "g2", today, "Done early", today)
        assertTrue(result[0].dayNotes.isEmpty())
        assertEquals("Done early", result[1].dayNotes[today])
    }
}
