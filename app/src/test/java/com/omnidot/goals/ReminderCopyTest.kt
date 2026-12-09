package com.omnidot.goals

import com.omnidot.goals.reminder.ReminderCopy
import com.omnidot.goals.reminder.ReminderText
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class ReminderCopyTest {
    private fun goal(title: String) =
        Goal(title, title, "", GoalTier.SMALL, LocalDate.of(2026, 10, 1), null, emptySet())

    private val one = listOf(goal("Read"))
    private val two = listOf(goal("Read"), goal("Run"))

    @Test
    fun `one pending without streak asks about the goal`() {
        assertEquals(ReminderText("Did you do Read today?", null), ReminderCopy.of(one, 0, false))
    }

    @Test
    fun `several pending with streak 1 lists them`() {
        assertEquals(ReminderText("2 goals to check in", "Read · Run"), ReminderCopy.of(two, 1, false))
    }

    @Test
    fun `one pending with streak and nothing done keeps the streak`() {
        assertEquals(
            ReminderText("Keep your 5-day streak going", "Did you do Read today?"),
            ReminderCopy.of(one, 5, false),
        )
    }

    @Test
    fun `several pending with streak and nothing done keeps the streak`() {
        assertEquals(
            ReminderText("Keep your 5-day streak going", "Read · Run"),
            ReminderCopy.of(two, 5, false),
        )
    }

    @Test
    fun `streak with something done today uses plain copy`() {
        assertEquals(ReminderCopy.of(one, 0, true), ReminderCopy.of(one, 5, true))
        assertEquals(ReminderCopy.of(two, 0, true), ReminderCopy.of(two, 5, true))
    }
}
