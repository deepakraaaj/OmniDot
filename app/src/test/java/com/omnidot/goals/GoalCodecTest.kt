package com.omnidot.goals

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class GoalCodecTest {
    private val goal = Goal("g1", "Run 5 km", "🏃", GoalTier.BIG, LocalDate.of(2026, 10, 1), LocalDate.of(2026, 12, 31),
        setOf(LocalDate.of(2026, 10, 2), LocalDate.of(2026, 10, 5)), archived = false)

    @Test
    fun `round trip preserves every field`() {
        val open = goal.copy(id = "g2", endDate = null, archived = true, checkIns = emptySet())
        assertEquals(listOf(goal, open), GoalCodec.decode(GoalCodec.encode(listOf(goal, open))))
    }

    @Test
    fun `blank or garbage input yields empty list`() {
        assertEquals(emptyList<Goal>(), GoalCodec.decode(""))
        assertEquals(emptyList<Goal>(), GoalCodec.decode("not json"))
    }

    @Test
    fun `bad entries are dropped while good ones survive`() {
        val raw = """[
          {"id":"bad","title":"x","tier":"BIG","start":"not-a-date"},
          {"id":"","title":"no id","start":"2026-10-01"},
          {"id":"ok","title":"Read","tier":"WHAT","start":"2026-10-01","checkIns":["2026-10-02","oops"]}
        ]"""
        val decoded = GoalCodec.decode(raw)
        assertEquals(1, decoded.size)
        assertEquals("ok", decoded[0].id)
        assertEquals(GoalTier.SMALL, decoded[0].tier)
        assertEquals("🌱", decoded[0].emoji)
        assertEquals(setOf(LocalDate.of(2026, 10, 2)), decoded[0].checkIns)
    }

    @Test
    fun `only unparseable non-empty blobs count as corrupt`() {
        assertEquals(false, GoalCodec.isCorrupt(""))
        assertEquals(false, GoalCodec.isCorrupt("[]"))
        assertEquals(true, GoalCodec.isCorrupt("{broken"))
    }

    @Test
    fun `colour and check-in times round trip`() {
        val g = goal.copy(color = 0xFF6ED48A.toInt(), checkInAt = mapOf(LocalDate.of(2026, 10, 2) to 1764583200000L))
        assertEquals(listOf(g), GoalCodec.decode(GoalCodec.encode(listOf(g))))
    }

    @Test
    fun `old json without colour or times still loads`() {
        val raw = """[{"id":"a","title":"Read","emoji":"📖","tier":"SMALL","start":"2026-11-01","checkIns":["2026-11-02"]}]"""
        val g = GoalCodec.decode(raw).single()
        assertNull(g.color); assertTrue(g.checkInAt.isEmpty()); assertEquals(setOf(LocalDate.of(2026, 11, 2)), g.checkIns)
    }

    @Test
    fun `icon round trips and unknown or missing icon decodes to null`() {
        val g = goal.copy(icon = "RUN")
        assertEquals("RUN", GoalCodec.decode(GoalCodec.encode(listOf(g))).single().icon)
        assertTrue(!GoalCodec.encode(listOf(goal)).contains("\"icon\""))
        assertNull(GoalCodec.decode("""[{"id":"a","title":"x","tier":"SMALL","start":"2026-11-01","icon":"BOGUS"}]""").single().icon)
        assertNull(GoalCodec.decode("""[{"id":"a","title":"x","tier":"SMALL","start":"2026-11-01"}]""").single().icon)
    }

    @Test
    fun `bad check-in time entries are skipped`() {
        val raw = """[{"id":"a","title":"Read","tier":"SMALL","start":"2026-11-01","checkInAt":{"2026-11-02":5,"oops":6,"2026-11-03":"x"}}]"""
        assertEquals(mapOf(LocalDate.of(2026, 11, 2) to 5L), GoalCodec.decode(raw).single().checkInAt)
    }
}
