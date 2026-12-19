package com.briefradar.app.flow

import android.content.Context
import android.content.Intent
import android.provider.AlarmClock
import android.provider.CalendarContract
import com.briefradar.app.data.db.BriefBucket
import com.briefradar.app.data.db.BriefItemEntity
import java.time.Instant
import java.time.ZoneId

object OsActionIntents {

    fun launchSetAlarm(context: Context, item: BriefItemEntity): Boolean {
        val targetMillis = when {
            item.bucket == BriefBucket.DEADLINE && item.dueAtEpoch != null ->
                item.dueAtEpoch - 60L * 60_000L
            item.scheduledStartMillis != null -> item.scheduledStartMillis
            item.dueAtEpoch != null -> item.dueAtEpoch
            else -> System.currentTimeMillis() + 60L * 60_000L
        }

        val zdt = Instant.ofEpochMilli(targetMillis).atZone(ZoneId.systemDefault())
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, zdt.hour)
            putExtra(AlarmClock.EXTRA_MINUTES, zdt.minute)
            putExtra(AlarmClock.EXTRA_MESSAGE, "BriefRadar: ${item.summary}")
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching { context.startActivity(intent) }.isSuccess
    }

    fun launchInsertCalendar(context: Context, item: BriefItemEntity): Boolean {
        val startMs = item.scheduledStartMillis
            ?: item.dueAtEpoch
            ?: (System.currentTimeMillis() + 60L * 60_000L)
        val endMs = startMs + item.estimatedMinutes.coerceAtLeast(15) * 60_000L

        val intent = Intent(Intent.ACTION_INSERT).apply {
            data = CalendarContract.Events.CONTENT_URI
            putExtra(CalendarContract.Events.TITLE, item.summary)
            putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, startMs)
            putExtra(CalendarContract.EXTRA_EVENT_END_TIME, endMs)
            item.extractedLocation?.let { loc ->
                putExtra(CalendarContract.Events.EVENT_LOCATION, loc)
            }
            putExtra(
                CalendarContract.Events.DESCRIPTION,
                "Captured from ${item.sourceApp} (${item.chatTitle} • ${item.sender}):\n${item.originalQuote}"
            )
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching { context.startActivity(intent) }.isSuccess
    }
}
