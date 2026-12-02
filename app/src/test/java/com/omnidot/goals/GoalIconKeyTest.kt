package com.omnidot.goals

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class GoalIconKeyTest {
    private fun goal(emoji: String, tier: GoalTier = GoalTier.SMALL, icon: String? = null) =
        Goal("g", "t", emoji, tier, LocalDate.of(2026, 11, 1), null, emptySet(), icon = icon)

    @Test fun `stored key parses leniently`() {
        assertEquals(GoalIconKey.RUN, GoalIconKey.fromStored("RUN"))
        assertNull(GoalIconKey.fromStored("NOPE")); assertNull(GoalIconKey.fromStored(null)); assertNull(GoalIconKey.fromStored("run"))
    }

    @Test fun `tier defaults`() {
        assertEquals(GoalIconKey.PLANT, GoalIconKey.defaultFor(GoalTier.SMALL))
        assertEquals(GoalIconKey.WAVES, GoalIconKey.defaultFor(GoalTier.MEDIUM))
        assertEquals(GoalIconKey.MOUNTAIN, GoalIconKey.defaultFor(GoalTier.BIG))
    }

    @Test fun `legacy emojis map with or without variation selectors`() {
        assertEquals(GoalIconKey.PLANT, GoalIconKey.fromLegacyEmoji("🌱"))
        assertEquals(GoalIconKey.MOUNTAIN, GoalIconKey.fromLegacyEmoji("⛰️"))
        assertEquals(GoalIconKey.MOUNTAIN, GoalIconKey.fromLegacyEmoji("⛰"))
        assertEquals(GoalIconKey.HEART, GoalIconKey.fromLegacyEmoji("❤️"))
        assertEquals(GoalIconKey.HEART, GoalIconKey.fromLegacyEmoji("🤍"))
        assertEquals(GoalIconKey.WRITE, GoalIconKey.fromLegacyEmoji("✍️"))
        assertEquals(GoalIconKey.SUN, GoalIconKey.fromLegacyEmoji("☀️"))
        assertEquals(GoalIconKey.GYM, GoalIconKey.fromLegacyEmoji("🏋️"))
        assertEquals(GoalIconKey.RUN, GoalIconKey.fromLegacyEmoji("🏃🏽"))
        assertEquals(GoalIconKey.BOOK, GoalIconKey.fromLegacyEmoji(" 📚 "))
    }

    @Test fun `unknown or blank emoji gives null`() {
        assertNull(GoalIconKey.fromLegacyEmoji("")); assertNull(GoalIconKey.fromLegacyEmoji("🦄")); assertNull(GoalIconKey.fromLegacyEmoji("abc"))
    }

    @Test fun `resolve prefers stored then emoji then tier`() {
        assertEquals(GoalIconKey.SWIM, resolveIcon(goal("🏃", icon = "SWIM")))
        assertEquals(GoalIconKey.RUN, resolveIcon(goal("🏃", icon = "BAD")))
        assertEquals(GoalIconKey.WAVES, resolveIcon(goal("🦄", GoalTier.MEDIUM)))
        assertEquals(GoalIconKey.MOUNTAIN, resolveIcon(goal("", GoalTier.BIG)))
    }
}
