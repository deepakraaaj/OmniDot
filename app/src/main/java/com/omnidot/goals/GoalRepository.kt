package com.omnidot.goals

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.time.LocalDate

private val Context.goalDataStore by preferencesDataStore(name = "omnidot_goals")

class GoalRepository(private val context: Context) {
    private val key = stringPreferencesKey("goals_json")

    val goals: Flow<List<Goal>> = context.goalDataStore.data.map { GoalCodec.decode(it[key].orEmpty()) }

    suspend fun current(): List<Goal> = goals.first()
    suspend fun save(goal: Goal) = update { GoalListOps.upsert(it, goal) }
    /** Saves an edit made in the goal editor; keeps the stored check-ins. */
    suspend fun saveEdit(goal: Goal) = update { GoalListOps.mergeEdit(it, goal) }
    suspend fun delete(id: String) = update { GoalListOps.remove(it, id) }
    suspend fun toggle(id: String, date: LocalDate, today: LocalDate = LocalDate.now(), at: Long = System.currentTimeMillis()) =
        update { GoalListOps.toggle(it, id, date, today, at) }
    suspend fun setCheckIn(id: String, date: LocalDate, done: Boolean, today: LocalDate = LocalDate.now(), at: Long = System.currentTimeMillis()) =
        update { GoalListOps.setCheckIn(it, id, date, done, today, at) }

    suspend fun setDayNote(id: String, date: LocalDate, text: String, today: LocalDate = LocalDate.now()) =
        update { GoalListOps.setDayNote(it, id, date, text, today) }

    suspend fun startFrom(ids: Set<String>, date: LocalDate) = update { GoalListOps.startFrom(it, ids, date) }

    private suspend fun update(transform: (List<Goal>) -> List<Goal>) {
        context.goalDataStore.edit { values ->
            val raw = values[key].orEmpty()
            // Keep an unreadable blob aside instead of silently overwriting it with an empty list.
            if (GoalCodec.isCorrupt(raw)) values[stringPreferencesKey("goals_json_corrupt_${System.currentTimeMillis()}")] = raw
            values[key] = GoalCodec.encode(transform(GoalCodec.decode(raw)))
        }
    }
}
