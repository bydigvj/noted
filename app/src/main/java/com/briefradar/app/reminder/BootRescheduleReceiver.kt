package com.briefradar.app.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.briefradar.app.data.db.BriefRadarDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Re-registers local AlarmManager alerts after reboot or app update strictly for future,
 * incomplete, unmuted important events using indexed SQL queries inside goAsync().
 */
class BootRescheduleReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }

        val pendingResult = goAsync()
        val appContext = context.applicationContext

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val now = System.currentTimeMillis()
                val items = BriefRadarDatabase.getInstance(appContext)
                    .briefItemDao()
                    .getFutureImportantActive(now)
                EventReminderScheduler.rescheduleAllFuture(appContext, items, now)
                MorningNightBriefReceiver.syncSchedule(appContext)
            } catch (_: SecurityException) {
            } catch (_: Exception) {
            } finally {
                pendingResult.finish()
            }
        }
    }
}
