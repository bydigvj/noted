package com.briefradar.app.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import com.briefradar.app.data.db.BriefRadarDatabase
import com.briefradar.app.data.db.BriefStatus
import com.briefradar.app.widget.NotedWidgetUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Handles alarm triggers and notification inline actions ("Mark Done", "Snooze 15m")
 * using indexed Room SQL queries inside goAsync() without ever touching or loading LLMs.
 */
class ReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val eventId = intent.getLongExtra(EXTRA_EVENT_ID, -1L)
        if (eventId <= 0L) return

        val pendingResult = goAsync()
        val appContext = context.applicationContext

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = BriefRadarDatabase.getInstance(appContext)
                val dao = db.briefItemDao()

                when (action) {
                    ACTION_FIRE_REMINDER -> {
                        val item = dao.getById(eventId) ?: return@launch
                        if (!item.isImportant || item.isCompleted || item.reminderMuted) return@launch
                        val typeName = intent.getStringExtra(EXTRA_REMINDER_TYPE)
                        val type = runCatching {
                            typeName?.let { ReminderType.valueOf(it) }
                        }.getOrNull() ?: ReminderType.PRE_EVENT
                        EventReminderScheduler.postImportantNotification(appContext, item, type)
                    }

                    ACTION_MARK_DONE -> {
                        dao.updateStatus(
                            id = eventId,
                            status = BriefStatus.DONE,
                            snoozeUntil = null,
                            isCompleted = true
                        )
                        EventReminderScheduler.cancelForEvent(appContext, eventId)
                        NotificationManagerCompat.from(appContext)
                            .cancel(EventReminderScheduler.notificationIdFor(eventId))
                        NotedWidgetUpdater.updateAll(appContext)
                    }

                    ACTION_SNOOZE_15M -> {
                        NotificationManagerCompat.from(appContext)
                            .cancel(EventReminderScheduler.notificationIdFor(eventId))
                        val item = dao.getById(eventId)
                        if (item != null && !item.isCompleted && !item.reminderMuted) {
                            EventReminderScheduler.scheduleSnooze15m(appContext, eventId)
                        }
                    }
                }
            } catch (_: SecurityException) {
            } catch (_: Exception) {
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_FIRE_REMINDER = "com.briefradar.app.reminder.ACTION_FIRE_REMINDER"
        const val ACTION_MARK_DONE = "com.briefradar.app.reminder.ACTION_MARK_DONE"
        const val ACTION_SNOOZE_15M = "com.briefradar.app.reminder.ACTION_SNOOZE_15M"
        const val EXTRA_EVENT_ID = "extra_event_id"
        const val EXTRA_REMINDER_TYPE = "extra_reminder_type"
    }
}
