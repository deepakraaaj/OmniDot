package com.omnidot

import android.app.Application
import androidx.core.content.ContextCompat
import com.omnidot.automation.AutomationReceiver
import com.omnidot.goals.GoalRepository
import com.omnidot.sync.SyncSession
import com.omnidot.sync.SyncWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class OmniDotApplication : Application() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        // Android 8+ no longer delivers these implicit broadcasts to manifest receivers;
        // a runtime registration receives them for as long as the app process is alive.
        ContextCompat.registerReceiver(
            this,
            AutomationReceiver(),
            AutomationReceiver.deviceEventFilter(),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        // Undispatched, so a tick from a widget that has just started the process is not missed.
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            GoalRepository.localChanges.collect {
                // While the app is open, the session sends changes itself.
                if (!SyncSession.running) SyncWorker.enqueueNow(this@OmniDotApplication)
            }
        }
    }
}
