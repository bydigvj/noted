package com.briefradar.app.widget

import android.content.Context
import android.content.Intent
import androidx.glance.action.ActionParameters
import com.briefradar.app.assistant.BriefRadarTileService
import com.briefradar.app.data.db.BriefBucket
import com.briefradar.app.data.db.BriefItemEntity
import com.briefradar.app.data.db.BriefRadarDatabase
import com.briefradar.app.data.db.BriefStatus
import com.briefradar.app.flow.TaskExtractor
import com.briefradar.app.reminder.EventReminderScheduler
import com.briefradar.app.ui.MainActivity
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal data class WidgetDataSnapshot(
    val allActive: List<BriefItemEntity>,
    val reminders: List<BriefItemEntity>,
    val scheduledOrImportant: List<BriefItemEntity>,
    val inbox: List<BriefItemEntity>
)

internal object NotedWidgetHelpers {
    val TASK_ID_KEY = ActionParameters.Key<Long>("noted_widget_task_id")
    const val EXTRA_START_25M_FOCUS = "noted_start_25m_focus"
    const val EXTRA_ADD_REMINDER = "noted_add_reminder"

    private val TIME_FMT = DateTimeFormatter.ofPattern("HH:mm", Locale.US)

    suspend fun loadSnapshot(context: Context): WidgetDataSnapshot {
        val db = BriefRadarDatabase.getInstance(context)
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)

        val important = db.briefItemDao().getFutureImportantActive(now)
        val open = db.briefItemDao().getAllOpenItems()

        val sortedOpen = open
            .filter { !it.isCompleted }
            .sortedBy { it.eventStartMillis ?: it.scheduledStartMillis ?: it.dueAtEpoch ?: it.createdAt }

        val reminders = sortedOpen.filter { it.bucket == BriefBucket.REMINDER }
        val inbox = sortedOpen.filter { it.status == BriefStatus.INBOX }
        val todayScheduled = sortedOpen.filter { item ->
            val ms = item.scheduledStartMillis ?: item.eventStartMillis ?: item.dueAtEpoch ?: item.createdAt
            Instant.ofEpochMilli(ms).atZone(zone).toLocalDate() == today
        }

        val scheduledOrImportant = (important + todayScheduled + sortedOpen.filter { it.status == BriefStatus.SCHEDULED })
            .distinctBy { it.id }
            .filter { !it.isCompleted }
            .sortedBy { it.eventStartMillis ?: it.scheduledStartMillis ?: it.dueAtEpoch ?: it.createdAt }

        val allActive = (important + reminders + scheduledOrImportant + sortedOpen)
            .distinctBy { it.id }
            .filter { !it.isCompleted }
            .sortedBy { it.eventStartMillis ?: it.scheduledStartMillis ?: it.dueAtEpoch ?: it.createdAt }

        return WidgetDataSnapshot(
            allActive = allActive,
            reminders = reminders,
            scheduledOrImportant = scheduledOrImportant,
            inbox = inbox
        )
    }

    fun formatCompactChip(task: BriefItemEntity): String {
        val start = task.scheduledStartMillis ?: task.eventStartMillis ?: task.dueAtEpoch
        if (task.hasExplicitTime && start != null) {
            val zone = ZoneId.systemDefault()
            val startStr = Instant.ofEpochMilli(start).atZone(zone).format(TIME_FMT)
            val endStr = task.scheduledEndMillis?.let { Instant.ofEpochMilli(it).atZone(zone).format(TIME_FMT) }
            return if (endStr != null) "$startStr–$endStr" else startStr
        }
        return task.timePhrase ?: TaskExtractor.formatTimeLabel(start, null) ?: ""
    }

    fun compactTag(task: BriefItemEntity): String = when {
        task.bucket == BriefBucket.REMINDER -> "REM"
        task.sourceApp == "MANUAL" -> "TASK"
        else -> task.sourceApp
    }

    fun openHomeIntent(context: Context): Intent =
        Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }

    fun openCalendarIntent(context: Context, subTab: String? = null): Intent =
        Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EventReminderScheduler.EXTRA_OPEN_TAB, "CALENDAR")
            if (!subTab.isNullOrBlank()) {
                putExtra(EventReminderScheduler.EXTRA_CALENDAR_SUBTAB, subTab)
            }
        }

    fun openInboxIntent(context: Context): Intent =
        Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EventReminderScheduler.EXTRA_OPEN_TAB, "INBOX")
        }

    fun openAssistantIntent(context: Context): Intent =
        Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(BriefRadarTileService.EXTRA_OPEN_ASSISTANT, true)
        }

    fun start25mIntent(context: Context): Intent =
        Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_START_25M_FOCUS, true)
        }

    fun addReminderIntent(context: Context): Intent =
        Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_ADD_REMINDER, true)
        }
}
