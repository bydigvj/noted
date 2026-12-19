package com.briefradar.app.reminder

import android.content.Context
import java.util.Locale

data class EventReminderSettings(
    val alertsEnabled: Boolean = true,
    val leadMinutes: Int = 60,
    val nightBeforeHour: Int = 20,
    val nightBeforeMinute: Int = 0,
    val morningNightBriefEnabled: Boolean = false,
    val autoReadOnHeadphones: Boolean = false
) {
    fun formatNightBefore(): String {
        val amPm = if (nightBeforeHour >= 12) "PM" else "AM"
        val h12 = when {
            nightBeforeHour == 0 -> 12
            nightBeforeHour > 12 -> nightBeforeHour - 12
            else -> nightBeforeHour
        }
        return String.format(Locale.US, "%d:%02d %s", h12, nightBeforeMinute, amPm)
    }

    fun formatLeadLabel(): String = when (leadMinutes) {
        30 -> "30m before"
        120 -> "2h before"
        else -> "1h before"
    }
}

object EventReminderPrefs {
    private const val PREFS_NAME = "briefradar_event_reminder_prefs"
    private const val KEY_ALERTS_ENABLED = "alerts_enabled"
    private const val KEY_LEAD_MINUTES = "lead_minutes"
    private const val KEY_NIGHT_HOUR = "night_before_hour"
    private const val KEY_NIGHT_MINUTE = "night_before_minute"
    private const val KEY_MORNING_NIGHT_BRIEF = "morning_night_brief_enabled"
    private const val KEY_AUTO_READ_HEADPHONES = "auto_read_headphones"
    private const val KEY_ASKED_NOTIF_PERM = "asked_notif_perm"

    fun load(context: Context): EventReminderSettings {
        val p = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return EventReminderSettings(
            alertsEnabled = p.getBoolean(KEY_ALERTS_ENABLED, true),
            leadMinutes = p.getInt(KEY_LEAD_MINUTES, 60).let { if (it in listOf(30, 60, 120)) it else 60 },
            nightBeforeHour = p.getInt(KEY_NIGHT_HOUR, 20).coerceIn(17, 22),
            nightBeforeMinute = p.getInt(KEY_NIGHT_MINUTE, 0).let { if (it == 30) 30 else 0 },
            morningNightBriefEnabled = p.getBoolean(KEY_MORNING_NIGHT_BRIEF, false),
            autoReadOnHeadphones = p.getBoolean(KEY_AUTO_READ_HEADPHONES, false)
        )
    }

    fun save(context: Context, settings: EventReminderSettings) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ALERTS_ENABLED, settings.alertsEnabled)
            .putInt(KEY_LEAD_MINUTES, settings.leadMinutes)
            .putInt(KEY_NIGHT_HOUR, settings.nightBeforeHour.coerceIn(17, 22))
            .putInt(KEY_NIGHT_MINUTE, if (settings.nightBeforeMinute == 30) 30 else 0)
            .putBoolean(KEY_MORNING_NIGHT_BRIEF, settings.morningNightBriefEnabled)
            .putBoolean(KEY_AUTO_READ_HEADPHONES, settings.autoReadOnHeadphones)
            .apply()
    }

    fun hasRequestedNotificationPermission(context: Context): Boolean =
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_ASKED_NOTIF_PERM, false)

    fun markRequestedNotificationPermission(context: Context) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ASKED_NOTIF_PERM, true)
            .apply()
    }
}
