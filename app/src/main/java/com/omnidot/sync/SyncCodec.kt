package com.omnidot.sync

import com.omnidot.goals.Goal
import com.omnidot.goals.GoalCodec
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

object SyncCodec {
    fun encode(state: SyncState): String = toJson(state).toString()

    fun toJson(state: SyncState): JSONObject = metaJson(state).put("goals", JSONArray(GoalCodec.encode(state.goals)))

    /** Everything but the goals, which the phone keeps under their own key in their original format. */
    fun encodeMeta(state: SyncState): String = metaJson(state).toString()

    private fun metaJson(state: SyncState): JSONObject {
        val stamps = JSONObject()
        state.stamps.forEach { (id, s) ->
            stamps.put(id, JSONObject().put("edited", s.edited).put("unticks", times(s.unticks)).put("notes", times(s.notes))
                .apply { s.deleted?.let { put("deleted", it) } })
        }
        return JSONObject().put("v", 1).put("trash", JSONArray(GoalCodec.encode(state.trash.values.toList()))).put("stamps", stamps)
    }

    /** Null if any goal or time cannot be read: half a state must never be merged. */
    fun decode(raw: String): SyncState? = runCatching { fromJson(JSONObject(raw)) }.getOrNull()

    fun fromJson(json: JSONObject): SyncState? = runCatching {
        val goals = goals(json.getJSONArray("goals"))
        fromMeta(json, goals)
    }.getOrNull()

    /** The phone's own [goals] with their stored meta; unreadable or missing meta counts as none. */
    fun withMeta(goals: List<Goal>, meta: String?): SyncState {
        if (meta == null) return SyncState(goals)
        return runCatching {
            val json = JSONObject(meta)
            // A goal in both places (an older app version restored it) is live.
            val live = goals.mapTo(HashSet()) { it.id }
            fromMeta(json, emptyList()).let { it.copy(goals = goals, trash = it.trash - live) }
        }.getOrDefault(SyncState(goals))
    }

    private fun fromMeta(json: JSONObject, goals: List<Goal>): SyncState {
        require(json.getInt("v") == 1)
        val trash = goals(json.getJSONArray("trash"))
        require((goals + trash).distinctBy { it.id }.size == goals.size + trash.size)
        val stamps = json.getJSONObject("stamps").let { all ->
            all.keys().asSequence().associateWith { id ->
                val s = all.getJSONObject(id)
                GoalStamps(s.getLong("edited"), if (s.has("deleted")) s.getLong("deleted") else null,
                    readTimes(s.getJSONObject("unticks")), readTimes(s.getJSONObject("notes")))
            }
        }
        return SyncState(goals, trash.associateBy { it.id }, stamps.filterValues { it != GoalStamps() })
    }

    private fun goals(array: JSONArray): List<Goal> =
        GoalCodec.decode(array.toString()).also { require(it.size == array.length()) }

    private fun times(times: Map<LocalDate, Long>) = JSONObject().apply { times.forEach { (day, t) -> put(day.toString(), t) } }

    private fun readTimes(json: JSONObject): Map<LocalDate, Long> =
        json.keys().asSequence().associate { LocalDate.parse(it) to json.getLong(it) }
}
