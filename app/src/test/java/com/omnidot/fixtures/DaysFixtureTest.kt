package com.omnidot.fixtures

import com.omnidot.goals.GoalCodec
import com.omnidot.goals.GoalDays
import com.omnidot.goals.VesselCopy
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

/** The same files run in the desktop app's tests, so the two copies of the goal rules cannot drift apart. */
class DaysFixtureTest {
    @Test
    fun `every shared example matches`() {
        val files = File("../fixtures/days").listFiles { f -> f.extension == "json" }.orEmpty()
        assertTrue(files.isNotEmpty())
        files.forEach { file ->
            val json = JSONObject(file.readText())
            val expect = json.getJSONObject("expect")
            val goals = GoalCodec.decode(json.getJSONArray("goals").toString())
            val today = LocalDate.parse(json.getString("today"))
            val fill = GoalDays.dayFill(LocalDate.parse(json.getString("date")), goals, today)
            val colors = expect.getJSONArray("colors").let { c -> List(c.length()) { c.getInt(it) } }
            val showedUp = expect.getJSONArray("showedUp").let { it.getInt(0) to it.getInt(1) }
            assertEquals(file.name, if (expect.isNull("active")) null else expect.getInt("active"), fill?.active)
            assertEquals(file.name, colors, fill?.colors.orEmpty())
            assertEquals(file.name, showedUp, GoalDays.showedUp(goals, today))
            assertEquals(file.name, expect.getInt("dayStreak"), GoalDays.dayStreak(goals, today))
            assertEquals(file.name, expect.getString("count"),
                fill?.let(VesselCopy::count) ?: VesselCopy.emptyState(goals.any { !it.archived }))
            assertEquals(file.name, expect.getString("line"), fill?.let(VesselCopy::line).orEmpty())
        }
    }
}
