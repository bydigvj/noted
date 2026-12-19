package com.briefradar.app.flow

import android.content.Context
import android.content.SharedPreferences

data class RoutineWindow(
    val freeStartMinutes: Int = DEFAULT_START_MIN, // 18:00 (6:00 PM)
    val freeEndMinutes: Int = DEFAULT_END_MIN,     // 23:30 (11:30 PM)
    val calendarReadEnabled: Boolean = false
) {
    companion object {
        const val DEFAULT_START_MIN = 18 * 60
        const val DEFAULT_END_MIN = 23 * 60 + 30
    }
}

object RoutinePrefs {
    private const val PREFS_NAME = "briefradar_routine"
    private const val KEY_START_MIN = "free_start_min"
    private const val KEY_END_MIN = "free_end_min"
    private const val KEY_CAL_ENABLED = "calendar_read_enabled"

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(context: Context): RoutineWindow {
        val p = prefs(context)
        return RoutineWindow(
            freeStartMinutes = p.getInt(KEY_START_MIN, RoutineWindow.DEFAULT_START_MIN),
            freeEndMinutes = p.getInt(KEY_END_MIN, RoutineWindow.DEFAULT_END_MIN),
            calendarReadEnabled = p.getBoolean(KEY_CAL_ENABLED, false)
        )
    }

    fun save(context: Context, startMinutes: Int, endMinutes: Int, calendarEnabled: Boolean) {
        val validStart = startMinutes.coerceIn(0, 23 * 60)
        val validEnd = endMinutes.coerceIn(validStart + 30, 23 * 60 + 55)
        prefs(context).edit()
            .putInt(KEY_START_MIN, validStart)
            .putInt(KEY_END_MIN, validEnd)
            .putBoolean(KEY_CAL_ENABLED, calendarEnabled)
            .apply()
    }

    fun formatMinutesOfDay(minutes: Int): String {
        val h24 = (minutes / 60).coerceIn(0, 23)
        val m = (minutes % 60).coerceIn(0, 59)
        val amPm = if (h24 >= 12) "PM" else "AM"
        val h12 = when {
            h24 == 0 -> 12
            h24 > 12 -> h24 - 12
            else -> h24
        }
        return "%d:%02d %s".format(h12, m, amPm)
    }
}
