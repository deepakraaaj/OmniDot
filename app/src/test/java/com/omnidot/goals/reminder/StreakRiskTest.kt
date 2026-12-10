package com.omnidot.goals.reminder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalTime

class StreakRiskTest {
    @Test fun `streak of one does not nudge`() = assertFalse(StreakRisk.shouldNudge(1, false, true))
    @Test fun `done today does not nudge`() = assertFalse(StreakRisk.shouldNudge(5, true, true))
    @Test fun `reminder off does not nudge`() = assertFalse(StreakRisk.shouldNudge(5, false, false))
    @Test fun `streak of two with nothing done nudges`() = assertTrue(StreakRisk.shouldNudge(2, false, true))

    @Test fun `nineteen hundred nudges at twenty one hundred`() =
        assertEquals(LocalTime.of(21, 0), StreakRisk.time(LocalTime.of(19, 0)))

    @Test fun `twenty hundred thirty is the latest allowed`() =
        assertEquals(LocalTime.of(22, 30), StreakRisk.time(LocalTime.of(20, 30)))

    @Test fun `twenty one hundred is too late`() = assertNull(StreakRisk.time(LocalTime.of(21, 0)))
    @Test fun `twenty three thirty wraps`() = assertNull(StreakRisk.time(LocalTime.of(23, 30)))
}
