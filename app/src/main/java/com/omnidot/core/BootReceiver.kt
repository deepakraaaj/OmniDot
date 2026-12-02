package com.omnidot.core

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.omnidot.alarm.AlarmScheduler
import com.omnidot.data.PreferencesManager
import com.omnidot.goals.reminder.CheckInReminderWorker
import com.omnidot.widget.WidgetRefresher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_TIME_CHANGED,
            -> {
                MatrixSyncWorker.scheduleNext(context)
                val pending = goAsync()
                CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                    try {
                        AlarmScheduler.rescheduleAll(context)
                        val settings = PreferencesManager(context).current()
                        if (settings.reminderEnabled) CheckInReminderWorker.schedule(context, settings.reminderMinuteOfDay)
                        // A midnight missed while the phone was off (or a date jump) leaves yesterday's matrix up.
                        if (settings.automaticUpdates) runCatching { WallpaperRefresher.refreshIfEnabled(context) }
                        WidgetRefresher.refresh(context)
                    } finally {
                        pending.finish()
                    }
                }
            }
        }
    }
}
