package com.omnidot.sync

import com.omnidot.goals.Goal
import com.omnidot.goals.GoalListOps
import com.omnidot.goals.GoalTier
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import kotlin.random.Random

class SyncTest {
    private val today = LocalDate.of(2026, 10, 12)
    private fun goal(id: String) = Goal(id, id.uppercase(), "x", GoalTier.SMALL, LocalDate.of(2026, 10, 1), null, emptySet())

    @Test
    fun `every shared example matches`() {
        val files = File("../fixtures/merge").listFiles { f -> f.extension == "json" }.orEmpty()
        assertTrue(files.isNotEmpty())
        files.forEach { file ->
            val json = JSONObject(file.readText())
            fun read(key: String) = requireNotNull(SyncCodec.fromJson(json.getJSONObject(key))) { "$key in $file" }
            assertEquals(file.name, read("expect"), SyncMerge.merge(read("phone"), read("other")))
        }
    }

    @Test
    fun `each change stamps only itself`() {
        val start = SyncState(listOf(goal("a"), goal("b")))
        assertEquals(start, SyncRecorder.record(start, start.goals, 50))

        val ticked = SyncRecorder.record(start, GoalListOps.toggle(start.goals, "a", today, today, 50), 50)
        assertEquals(50L, ticked.goals[0].checkInAt[today])
        assertTrue(ticked.stamps.isEmpty())

        val noted = SyncRecorder.record(start, GoalListOps.setDayNote(start.goals, "a", today, "Hi", today), 50)
        assertEquals(mapOf("a" to GoalStamps(notes = mapOf(today to 50L))), noted.stamps)

        val renamed = SyncRecorder.record(start, GoalListOps.upsert(start.goals, goal("a").copy(title = "New")), 50)
        assertEquals(mapOf("a" to GoalStamps(edited = 50)), renamed.stamps)

        val deleted = SyncRecorder.record(start, GoalListOps.remove(start.goals, "a"), 50)
        assertEquals(mapOf("a" to GoalStamps(deleted = 50)), deleted.stamps)
        assertEquals(mapOf("a" to goal("a")), deleted.trash)
        val restored = SyncRecorder.record(deleted, start.goals, 40)
        assertEquals(GoalStamps(edited = 51, deleted = 50), restored.stamps["a"])
        assertTrue(restored.trash.isEmpty())
    }

    @Test
    fun `undoing a delete keeps what arrived meanwhile`() {
        val start = SyncState(listOf(goal("a")))
        val deleted = SyncRecorder.record(start, emptyList(), 50)
        val ticked = GoalListOps.setDayNote(GoalListOps.toggle(start.goals, "a", today, today, 40), "a", today, "Hi", today)
        val computer = SyncRecorder.record(start, ticked, 40)
        val restored = SyncRecorder.record(SyncMerge.merge(deleted, computer), start.goals, 60)
        assertEquals(computer.goals, restored.goals)
        assertTrue(restored.stampsOf("a").unticks.isEmpty())
    }

    @Test
    fun `clock moved back still wins`() {
        val ticked = SyncRecorder.record(SyncState(listOf(goal("a"))), GoalListOps.toggle(listOf(goal("a")), "a", today, today, 1000), 1000)
        val unticked = SyncRecorder.record(ticked, GoalListOps.toggle(ticked.goals, "a", today, today, 500), 500)
        assertEquals(1001L, unticked.stampsOf("a").unticks[today])
        assertTrue(SyncMerge.merge(ticked, unticked).goals[0].checkIns.isEmpty())
        val again = SyncRecorder.record(unticked, GoalListOps.toggle(unticked.goals, "a", today, today, 400), 400)
        assertEquals(1002L, again.goals[0].checkInAt[today])
        assertTrue(today in SyncMerge.merge(unticked, again).goals[0].checkIns)
    }

    @Test
    fun `unreadable states are rejected whole`() {
        val good = SyncCodec.encode(SyncState(listOf(goal("a"), goal("b"))))
        assertNotNull(SyncCodec.decode(good))
        fun broken(change: (JSONObject) -> Unit) = SyncCodec.decode(JSONObject(good).also(change).toString())
        assertNull(broken { it.put("v", 2) })
        assertNull(broken { it.getJSONArray("goals").getJSONObject(1).put("start", "soon") })
        assertNull(broken { it.getJSONArray("goals").getJSONObject(1).put("id", "a") })
        assertNull(broken { it.put("stamps", JSONObject("""{"a":{"edited":"x"}}""")) })
        assertNull(SyncCodec.decode("{broken"))
    }

    @Test
    fun `stored meta comes back and bad meta never loses goals`() {
        val state = randomState(Random(3))
        assertEquals(state, SyncCodec.withMeta(state.goals, SyncCodec.encodeMeta(state)))
        assertEquals(SyncState(state.goals), SyncCodec.withMeta(state.goals, null))
        assertEquals(SyncState(state.goals), SyncCodec.withMeta(state.goals, "{broken"))
    }

    private fun randomState(r: Random): SyncState {
        var s = SyncState()
        repeat(12) {
            val id = listOf("a", "b", "c").random(r)
            val now = r.nextLong(1, 7)
            val date = today.minusDays(r.nextLong(1, 3))
            val after = when (r.nextInt(5)) {
                0 -> GoalListOps.remove(s.goals, id)
                1 -> GoalListOps.setDayNote(s.goals, id, date, listOf("", "x", "y").random(r), today)
                2 -> GoalListOps.upsert(s.goals, (s.find(id) ?: goal(id)).copy(title = "T${r.nextInt(3)}"))
                else -> GoalListOps.toggle(s.goals, id, date, today, now)
            }
            s = SyncRecorder.record(s, after, now)
        }
        return s
    }

    @Test
    fun `any order and repeats give the same result`() {
        fun sorted(s: SyncState) = s.copy(goals = s.goals.sortedBy { it.id })
        fun merge(a: SyncState, b: SyncState) = SyncMerge.merge(a, b)
        val r = Random(7)
        repeat(1000) {
            val (a, b, c) = List(3) { randomState(r) }
            val expected = sorted(merge(merge(a, b), c))
            assertEquals(expected, sorted(merge(a, merge(b, c))))
            assertEquals(expected, sorted(merge(merge(c, a), b)))
            assertEquals(expected, sorted(merge(expected, b)))
            assertEquals(expected, SyncCodec.decode(SyncCodec.encode(expected)))
        }
    }
}
