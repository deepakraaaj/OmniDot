package com.omnidot.sync

import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import com.omnidot.core.WallpaperRefresher
import com.omnidot.goals.GoalRepository
import com.omnidot.widget.WidgetRefresher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** This phone's goals for [SyncClient]. A merge that changes them refreshes the widgets and lock screen, as a tick does. */
private class PhoneGoals(private val context: Context) : SyncedGoals {
    private val repository = GoalRepository(context)

    override suspend fun state(): SyncState = repository.syncState()

    override suspend fun merge(other: SyncState): SyncState {
        // Over Bluetooth this can arrive while the phone sleeps.
        val awake = context.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "omnidot:sync")
        awake.acquire(10_000)
        try {
            // Never only half: a later sync would find nothing new and leave the widgets as they were.
            return withContext(NonCancellable) { mergeAwake(other) }
        } finally {
            if (awake.isHeld) awake.release()
        }
    }

    private suspend fun mergeAwake(other: SyncState): SyncState {
        val result = repository.mergeRemote(other)
        if (result.changed) {
            WidgetRefresher.refresh(context)
            // A wallpaper that cannot be drawn must not stop the sync.
            runCatching { WallpaperRefresher.refreshIfEnabled(context) }
        }
        return result.merged
    }
}

fun syncClient(context: Context): SyncClient {
    val app = context.applicationContext
    val name = Settings.Global.getString(app.contentResolver, Settings.Global.DEVICE_NAME)?.ifBlank { null } ?: Build.MODEL
    return SyncClient(PhoneGoals(app), ComputerStore.get(app).device, name)
}

/** Keeps a connection to every paired computer while the app is open. */
object SyncSession {
    private val retryMs = listOf(1_000L, 2_000L, 5_000L, 15_000L)
    private val online = MutableStateFlow(emptySet<String>())

    /** The ids of the computers connected now. */
    val connected: StateFlow<Set<String>> = online

    @Volatile
    var running = false
        private set

    suspend fun run(context: Context) = withContext(Dispatchers.IO) {
        val store = ComputerStore.get(context)
        val client = syncClient(context)
        running = true
        try {
            launch { while (true) { Nearby.connect(context); delay(30_000) } }
            store.computers.map { list -> list.map { it.id } }.distinctUntilChanged().collectLatest { ids ->
                coroutineScope { ids.forEach { id -> launch { keepConnected(context, id, store, client) } } }
            }
        } finally {
            running = false
            // Sends anything that was still on its way when the app closed.
            SyncWorker.enqueueNow(context)
        }
    }

    private suspend fun keepConnected(context: Context, id: String, store: ComputerStore, client: SyncClient) {
        var failures = 0
        while (true) {
            val computer = store.computers.value.firstOrNull { it.id == id } ?: return
            val result = try {
                client.stay(computer, GoalRepository.localChanges) {
                    failures = 0
                    online.update { ids -> ids + id }
                    store.update(it)
                }
            } finally {
                online.update { ids -> ids - id }
            }
            if (result == SyncResult.Forgotten) {
                store.remove(id)
                return Nearby.turnOff(context, computer)
            }
            delay(retryMs[minOf(failures++, retryMs.lastIndex)])
        }
    }
}
