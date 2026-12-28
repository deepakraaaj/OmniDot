package com.omnidot.goals

import android.content.Context
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.omnidot.sync.SyncCodec
import com.omnidot.sync.SyncMerge
import com.omnidot.sync.SyncRecorder
import com.omnidot.sync.SyncState
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException
import java.time.LocalDate

private val Context.goalDataStore by preferencesDataStore(name = "omnidot_goals")

class GoalRepository(private val context: Context) {
    private val key = stringPreferencesKey("goals_json")
    private val syncKey = stringPreferencesKey("goals_sync")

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
            val before = stored(values)
            // Keep an unreadable blob aside instead of silently overwriting it with an empty list.
            if (GoalCodec.isCorrupt(raw)) values[stringPreferencesKey("goals_json_corrupt_${System.currentTimeMillis()}")] = raw
            write(values, SyncRecorder.record(before, transform(before.goals), System.currentTimeMillis()))
        }
        changes.tryEmit(Unit)
    }

    private fun stored(values: Preferences) = SyncCodec.withMeta(GoalCodec.decode(values[key].orEmpty()), values[syncKey])

    /** Goals and their change times go in one edit, so they can never separate. */
    private fun write(values: MutablePreferences, state: SyncState) {
        values[key] = GoalCodec.encode(state.goals)
        values[syncKey] = SyncCodec.encodeMeta(state)
    }

    suspend fun syncState(): SyncState = stored(context.goalDataStore.data.first())

    /** Combines a computer's goals with these. [merged] is the result; [changed] says whether any goal here changed. */
    suspend fun mergeRemote(other: SyncState): Merged {
        var result = Merged(SyncState(), false)
        context.goalDataStore.edit { values ->
            // An unreadable blob waits for the next local change to be set aside.
            if (GoalCodec.isCorrupt(values[key].orEmpty())) throw IOException("The stored goals cannot be read")
            val before = stored(values)
            val merged = SyncMerge.merge(before, other)
            if (merged != before) write(values, merged)
            result = Merged(merged, merged.goals != before.goals)
        }
        return result
    }

    data class Merged(val merged: SyncState, val changed: Boolean)

    companion object {
        private val changes = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

        /** Emits after each change made on this phone, from any instance, and never after a merge. */
        val localChanges: SharedFlow<Unit> = changes
    }
}
