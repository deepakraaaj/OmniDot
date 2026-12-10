package com.omnidot.goals.reminder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class CheckInNotifierTest {
    @Test
    fun `action uri is unique per notification and goal`() {
        assertEquals("omnidot://checkin/4201/g1/20000", CheckInNotifier.actionUri(4201, "g1", 20000))
        assertNotEquals(CheckInNotifier.actionUri(4201, "g1", 20000), CheckInNotifier.actionUri(4202, "g1", 20000))
        assertNotEquals(CheckInNotifier.actionUri(4201, "g1", 20000), CheckInNotifier.actionUri(4201, "g2", 20000))
    }
}
