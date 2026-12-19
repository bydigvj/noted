package com.briefradar.app.reminder

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.briefradar.app.R
import com.briefradar.app.data.db.BriefItemEntity
import com.briefradar.app.flow.TaskExtractor
import com.briefradar.app.ui.MainActivity
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

enum class ReminderType(val offset: Int) {
    NIGHT_BEFORE(1),
    PRE_EVENT(2),
    MORNING_OF(3),
    SNOOZE_15M(4),
    IMMEDIATE_ALERT(5)
}

object EventReminderScheduler {

    const val CHANNEL_ID = "briefradar_important_events"
    const val EXTRA_OPEN_TAB = "briefradar_open_tab"
    const val EXTRA_CALENDAR_SUBTAB = "briefradar_calendar_subtab"
    const val EXTRA_EVENT_ID = "briefradar_event_id"

    private const val NOTIFICATION_BASE_ID = 9000

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Noted Important Alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "High-priority alerts for exams, deadlines, conflicts, and schedule shifts."
                enableVibration(true)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            manager.createNotificationChannel(channel)
        }
    }

    fun canScheduleExactAlarms(context: Context): Boolean {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            am.canScheduleExactAlarms()
        } else {
            true
        }
    }

    fun reminderRequestCode(eventId: Long, type: ReminderType): Int {
        val safeBase = (eventId.toInt() and 0x07FFFFFF).coerceAtLeast(1)
        return safeBase * 10 + type.offset
    }

    fun notificationIdFor(eventId: Long): Int =
        NOTIFICATION_BASE_ID + (eventId.toInt() and 0x00FFFFFF)

    /**
     * Pure trigger planner so cadence logic can be unit tested deterministically.
     */
    fun computeReminderPlan(
        eventMillis: Long,
        hasSpecificClockTime: Boolean,
        settings: EventReminderSettings,
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): List<Pair<ReminderType, Long>> {
        if (!settings.alertsEnabled) return emptyList()

        val eventZdt = Instant.ofEpochMilli(eventMillis).atZone(zoneId)
        val eventDate = eventZdt.toLocalDate()
        val nightBeforeMs = ZonedDateTime.of(
            eventDate.minusDays(1),
            LocalTime.of(settings.nightBeforeHour, settings.nightBeforeMinute),
            zoneId
        ).toInstant().toEpochMilli()

        val out = mutableListOf<Pair<ReminderType, Long>>()
        if (nightBeforeMs > nowMillis + 10_000L && nightBeforeMs < eventMillis) {
            out += ReminderType.NIGHT_BEFORE to nightBeforeMs
        }

        if (hasSpecificClockTime) {
            val preMs = eventMillis - settings.leadMinutes.toLong() * 60_000L
            if (preMs > nowMillis + 5_000L) {
                out += ReminderType.PRE_EVENT to preMs
            }
        } else {
            val morningOfMs = ZonedDateTime.of(
                eventDate,
                LocalTime.of(7, 30),
                zoneId
            ).toInstant().toEpochMilli()
            if (morningOfMs > nowMillis + 5_000L) {
                out += ReminderType.MORNING_OF to morningOfMs
            }
        }

        return out
    }

    fun scheduleForEvent(
        context: Context,
        item: BriefItemEntity,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        cancelForEvent(context, item.id)

        if ((!item.isImportant && item.bucket != com.briefradar.app.data.db.BriefBucket.REMINDER) ||
            item.isCompleted ||
            item.reminderMuted
        ) return
        val settings = EventReminderPrefs.load(context)
        if (!settings.alertsEnabled) return

        val eventMs = item.eventStartMillis ?: item.dueAtEpoch ?: item.scheduledStartMillis ?: return
        if (eventMs <= nowMillis) return

        val hasClock = TaskExtractor.hasSpecificClockTime(item.timePhrase, item.originalQuote)
        val triggers = computeReminderPlan(
            eventMillis = eventMs,
            hasSpecificClockTime = hasClock,
            settings = settings,
            nowMillis = nowMillis
        )

        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        triggers.forEach { (type, triggerAtMs) ->
            val pi = buildAlarmPendingIntent(context, item.id, type)
            setAlarmCompat(am, triggerAtMs, pi)
        }
    }

    fun scheduleSnooze15m(context: Context, eventId: Long, nowMillis: Long = System.currentTimeMillis()) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val triggerAtMs = nowMillis + 15L * 60_000L
        val pi = buildAlarmPendingIntent(context, eventId, ReminderType.SNOOZE_15M)
        setAlarmCompat(am, triggerAtMs, pi)
    }

    fun cancelForEvent(context: Context, eventId: Long) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        ReminderType.entries.forEach { type ->
            val pi = buildAlarmPendingIntent(context, eventId, type)
            am.cancel(pi)
            pi.cancel()
        }
        NotificationManagerCompat.from(context).cancel(notificationIdFor(eventId))
    }

    fun rescheduleAllFuture(context: Context, items: List<BriefItemEntity>, nowMillis: Long = System.currentTimeMillis()) {
        val settings = EventReminderPrefs.load(context)
        items.forEach { item ->
            if (!settings.alertsEnabled || item.reminderMuted || item.isCompleted || !item.isImportant) {
                cancelForEvent(context, item.id)
            } else {
                scheduleForEvent(context, item, nowMillis)
            }
        }
    }

    fun postImportantNotification(
        context: Context,
        item: BriefItemEntity,
        reminderType: ReminderType
    ) {
        val settings = EventReminderPrefs.load(context)
        if (!settings.alertsEnabled) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        ensureChannel(context)

        val deepLinkIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_OPEN_TAB, "CALENDAR")
            putExtra(EXTRA_CALENDAR_SUBTAB, "IMPORTANT")
            putExtra(EXTRA_EVENT_ID, item.id)
        }
        val contentPi = PendingIntent.getActivity(
            context,
            reminderRequestCode(item.id, reminderType),
            deepLinkIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val doneIntent = Intent(context, ReminderReceiver::class.java).apply {
            action = ReminderReceiver.ACTION_MARK_DONE
            putExtra(ReminderReceiver.EXTRA_EVENT_ID, item.id)
        }
        val donePi = PendingIntent.getBroadcast(
            context,
            reminderRequestCode(item.id, ReminderType.NIGHT_BEFORE) + 100_000,
            doneIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val snoozeIntent = Intent(context, ReminderReceiver::class.java).apply {
            action = ReminderReceiver.ACTION_SNOOZE_15M
            putExtra(ReminderReceiver.EXTRA_EVENT_ID, item.id)
        }
        val snoozePi = PendingIntent.getBroadcast(
            context,
            reminderRequestCode(item.id, ReminderType.SNOOZE_15M) + 200_000,
            snoozeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val badge = item.urgencyLabel?.takeIf { it.isNotBlank() } ?: "IMPORTANT"
        val prefix = when (reminderType) {
            ReminderType.IMMEDIATE_ALERT -> "[$badge]"
            ReminderType.NIGHT_BEFORE -> "Tomorrow [$badge]"
            ReminderType.MORNING_OF -> "Today [$badge]"
            ReminderType.PRE_EVENT -> "Upcoming [$badge]"
            ReminderType.SNOOZE_15M -> "Reminder [$badge]"
        }
        val timePart = item.timePhrase?.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
        val locPart = item.extractedLocation?.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_briefradar)
            .setContentTitle("$prefix ${item.summary}")
            .setContentText("${item.chatTitle}$timePart$locPart")
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText("${item.chatTitle}$timePart$locPart\n${item.originalQuote.take(180)}")
            )
            .setContentIntent(contentPi)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_EVENT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(0, "Mark Done", donePi)
            .addAction(0, "Snooze 15m", snoozePi)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(notificationIdFor(item.id), notification)
        }
    }

    private fun buildAlarmPendingIntent(
        context: Context,
        eventId: Long,
        type: ReminderType
    ): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            action = ReminderReceiver.ACTION_FIRE_REMINDER
            putExtra(ReminderReceiver.EXTRA_EVENT_ID, eventId)
            putExtra(ReminderReceiver.EXTRA_REMINDER_TYPE, type.name)
        }
        return PendingIntent.getBroadcast(
            context,
            reminderRequestCode(eventId, type),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun setAlarmCompat(
        alarmManager: AlarmManager,
        triggerAtMillis: Long,
        operation: PendingIntent
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (alarmManager.canScheduleExactAlarms()) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, operation)
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, operation)
            }
        } else {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, operation)
        }
    }
}
