package com.omnidot.fixtures

import com.omnidot.goals.GoalCodec
import com.omnidot.goals.GoalDays
import com.omnidot.goals.VesselCopy
import com.omnidot.widget.WidgetModel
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
            val rows = WidgetModel.from(goals, today).goals.map { listOf(it.id, it.done) }
            val stats = goals.map { g ->
                val (done, of) = GoalDays.progress(g, today)
                listOf(done, of, GoalDays.currentStreak(g, today))
            }
            assertEquals(file.name, expect.getJSONArray("rows").toList(), rows)
            assertEquals(file.name, expect.getString("empty"), VesselCopy.emptyState(goals.any { !it.archived }))
            assertEquals(file.name, expect.getJSONArray("stats").toList(), stats)
        }
    }
}
