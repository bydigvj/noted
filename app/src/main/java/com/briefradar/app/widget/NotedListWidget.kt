package com.briefradar.app.widget

import android.content.Context
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontFamily
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.briefradar.app.data.db.BriefBucket
import com.briefradar.app.data.db.BriefRadarDatabase
import com.briefradar.app.data.db.BriefStatus
import com.briefradar.app.reminder.EventReminderScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MarkTaskDoneAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters
    ) {
        val taskId = parameters[NotedWidgetHelpers.TASK_ID_KEY] ?: return
        withContext(Dispatchers.IO) {
            val db = BriefRadarDatabase.getInstance(context)
            db.briefItemDao().updateStatus(taskId, BriefStatus.DONE, snoozeUntil = null, isCompleted = true)
            EventReminderScheduler.cancelForEvent(context, taskId)
        }
        NotedWidgetUpdater.updateAllNow(context)
    }
}

class NotedListWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = NotedListWidget()
}

class NotedListWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snapshot = withContext(Dispatchers.IO) {
            NotedWidgetHelpers.loadSnapshot(context)
        }
        val items = snapshot.allActive.take(10)
        val reminderCount = snapshot.reminders.size

        val openHomeIntent = NotedWidgetHelpers.openHomeIntent(context)
        val openCalendarIntent = NotedWidgetHelpers.openCalendarIntent(
            context,
            subTab = if (reminderCount > 0 && snapshot.scheduledOrImportant.size == reminderCount) "REMINDERS" else null
        )
        val openInboxIntent = NotedWidgetHelpers.openInboxIntent(context)
        val addReminderIntent = NotedWidgetHelpers.addReminderIntent(context)

        provideContent {
            Box(
                modifier = GlanceModifier
                    .fillMaxSize()
                    .background(NotedWidgetColors.border)
                    .cornerRadius(22.dp)
                    .padding(1.dp)
            ) {
                Column(
                    modifier = GlanceModifier
                        .fillMaxSize()
                        .background(NotedWidgetColors.card)
                        .cornerRadius(21.dp)
                        .padding(12.dp)
                ) {
                    // Compact Nothing OS Header: NOTED. + DUE/REM badges + + ADD + CAL
                    Row(
                        modifier = GlanceModifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "NOTED.",
                            style = TextStyle(
                                color = NotedWidgetColors.textPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            ),
                            modifier = GlanceModifier.clickable(actionStartActivity(openHomeIntent))
                        )
                        Spacer(GlanceModifier.width(6.dp))
                        Box(
                            modifier = GlanceModifier
                                .background(NotedWidgetColors.innerControl)
                                .cornerRadius(50.dp)
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            val badgeText = when {
                                items.isEmpty() -> "CLEAR"
                                reminderCount > 0 -> "${items.size} · ${reminderCount} REM"
                                else -> "${items.size} DUE"
                            }
                            Text(
                                text = badgeText,
                                style = TextStyle(
                                    color = if (items.isEmpty()) NotedWidgetColors.textMuted else NotedWidgetColors.accentRed,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace
                                )
                            )
                        }
                        Spacer(GlanceModifier.defaultWeight())
                        Box(
                            modifier = GlanceModifier
                                .background(NotedWidgetColors.innerControl)
                                .cornerRadius(50.dp)
                                .clickable(actionStartActivity(addReminderIntent))
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "+ ADD",
                                style = TextStyle(
                                    color = NotedWidgetColors.textPrimary,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Medium,
                                    fontFamily = FontFamily.Monospace
                                )
                            )
                        }
                        Spacer(GlanceModifier.width(6.dp))
                        Box(
                            modifier = GlanceModifier
                                .background(NotedWidgetColors.innerControl)
                                .cornerRadius(50.dp)
                                .clickable(actionStartActivity(openCalendarIntent))
                                .padding(horizontal = 9.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "CAL",
                                style = TextStyle(
                                    color = NotedWidgetColors.textSecondary,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Medium,
                                    fontFamily = FontFamily.Monospace
                                )
                            )
                        }
                    }

                    Spacer(GlanceModifier.height(10.dp))

                    if (items.isEmpty()) {
                        // Clean top-aligned empty state + bottom-pinned quick actions (no giant empty rectangle)
                        Column(
                            modifier = GlanceModifier
                                .fillMaxSize()
                                .clickable(actionStartActivity(openHomeIntent)),
                            verticalAlignment = Alignment.Vertical.Top
                        ) {
                            Text(
                                text = "All clear — 0 open tasks or reminders",
                                style = TextStyle(
                                    color = NotedWidgetColors.textPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            )
                            Spacer(GlanceModifier.height(3.dp))
                            Text(
                                text = "Add a reminder or open Inbox to scan recent chats.",
                                maxLines = 2,
                                style = TextStyle(
                                    color = NotedWidgetColors.textSecondary,
                                    fontSize = 11.sp
                                )
                            )
                            Spacer(GlanceModifier.defaultWeight())
                            Row(
                                modifier = GlanceModifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = GlanceModifier
                                        .defaultWeight()
                                        .background(NotedWidgetColors.innerControl)
                                        .cornerRadius(50.dp)
                                        .clickable(actionStartActivity(openInboxIntent))
                                        .padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "Open Inbox",
                                        style = TextStyle(
                                            color = NotedWidgetColors.textPrimary,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                    )
                                }
                                Spacer(GlanceModifier.width(8.dp))
                                Box(
                                    modifier = GlanceModifier
                                        .defaultWeight()
                                        .background(NotedWidgetColors.primaryBg)
                                        .cornerRadius(50.dp)
                                        .clickable(actionStartActivity(addReminderIntent))
                                        .padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "+ Add Reminder",
                                        style = TextStyle(
                                            color = NotedWidgetColors.primaryText,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    )
                                }
                            }
                        }
                    } else {
                        LazyColumn(modifier = GlanceModifier.fillMaxSize()) {
                            items(items, itemId = { it.id }) { task ->
                                Column(modifier = GlanceModifier.fillMaxWidth().padding(bottom = 6.dp)) {
                                    Row(
                                        modifier = GlanceModifier
                                            .fillMaxWidth()
                                            .background(NotedWidgetColors.innerControl)
                                            .cornerRadius(12.dp)
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            modifier = GlanceModifier
                                                .size(6.dp)
                                                .background(
                                                    if (task.isImportant || task.bucket == BriefBucket.DEADLINE) {
                                                        NotedWidgetColors.accentRed
                                                    } else {
                                                        NotedWidgetColors.textMuted
                                                    }
                                                )
                                                .cornerRadius(50.dp)
                                        ) {}
                                        Spacer(GlanceModifier.width(8.dp))
                                        Column(
                                            modifier = GlanceModifier
                                                .defaultWeight()
                                                .clickable(actionStartActivity(openHomeIntent))
                                        ) {
                                            Text(
                                                text = task.summary,
                                                maxLines = 1,
                                                style = TextStyle(
                                                    color = NotedWidgetColors.textPrimary,
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.Medium
                                                )
                                            )
                                            val timeChip = NotedWidgetHelpers.formatCompactChip(task)
                                            val tag = NotedWidgetHelpers.compactTag(task)
                                            val meta = buildString {
                                                append("[$tag]")
                                                if (timeChip.isNotBlank()) append(" · $timeChip")
                                            }
                                            Text(
                                                text = meta,
                                                maxLines = 1,
                                                style = TextStyle(
                                                    color = NotedWidgetColors.textSecondary,
                                                    fontSize = 10.sp,
                                                    fontFamily = FontFamily.Monospace
                                                )
                                            )
                                        }
                                        Spacer(GlanceModifier.width(8.dp))
                                        Box(
                                            modifier = GlanceModifier
                                                .background(NotedWidgetColors.card)
                                                .cornerRadius(50.dp)
                                                .clickable(
                                                    actionRunCallback<MarkTaskDoneAction>(
                                                        actionParametersOf(NotedWidgetHelpers.TASK_ID_KEY to task.id)
                                                    )
                                                )
                                                .padding(horizontal = 9.dp, vertical = 5.dp)
                                        ) {
                                            Text(
                                                text = "Done",
                                                style = TextStyle(
                                                    color = NotedWidgetColors.textPrimary,
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Medium
                                                )
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
