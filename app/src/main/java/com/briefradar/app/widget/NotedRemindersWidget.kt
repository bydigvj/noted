package com.briefradar.app.widget

import android.content.Context
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class NotedRemindersWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = NotedRemindersWidget()
}

class NotedRemindersWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snapshot = withContext(Dispatchers.IO) {
            NotedWidgetHelpers.loadSnapshot(context)
        }
        val reminders = snapshot.reminders.take(8)
        val openRemindersTab = NotedWidgetHelpers.openCalendarIntent(context, "REMINDERS")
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
                    // Header: REMINDERS + count badge + + Add + ALL
                    Row(
                        modifier = GlanceModifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "REMINDERS",
                            style = TextStyle(
                                color = NotedWidgetColors.textPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            ),
                            modifier = GlanceModifier.clickable(actionStartActivity(openRemindersTab))
                        )
                        Spacer(GlanceModifier.width(6.dp))
                        Box(
                            modifier = GlanceModifier
                                .background(NotedWidgetColors.innerControl)
                                .cornerRadius(50.dp)
                                .padding(horizontal = 7.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = if (reminders.isEmpty()) "0" else "${reminders.size}",
                                style = TextStyle(
                                    color = if (reminders.isEmpty()) NotedWidgetColors.textMuted else NotedWidgetColors.accentRed,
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
                                .clickable(actionStartActivity(openRemindersTab))
                                .padding(horizontal = 9.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "ALL",
                                style = TextStyle(
                                    color = NotedWidgetColors.textSecondary,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Medium,
                                    fontFamily = FontFamily.Monospace
                                )
                            )
                        }
                        Spacer(GlanceModifier.width(6.dp))
                        Box(
                            modifier = GlanceModifier
                                .background(NotedWidgetColors.primaryBg)
                                .cornerRadius(50.dp)
                                .clickable(actionStartActivity(addReminderIntent))
                                .padding(horizontal = 9.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "+ ADD",
                                style = TextStyle(
                                    color = NotedWidgetColors.primaryText,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace
                                )
                            )
                        }
                    }

                    Spacer(GlanceModifier.height(8.dp))

                    if (reminders.isEmpty()) {
                        Column(
                            modifier = GlanceModifier
                                .fillMaxSize()
                                .clickable(actionStartActivity(addReminderIntent)),
                            verticalAlignment = Alignment.Vertical.Top
                        ) {
                            Text(
                                text = "No pending reminders right now.",
                                style = TextStyle(
                                    color = NotedWidgetColors.textPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            )
                            Spacer(GlanceModifier.height(2.dp))
                            Text(
                                text = "Tap + ADD or get asks like \"Bring laptop tomorrow\".",
                                maxLines = 2,
                                style = TextStyle(
                                    color = NotedWidgetColors.textSecondary,
                                    fontSize = 11.sp
                                )
                            )
                            Spacer(GlanceModifier.defaultWeight())
                            Box(
                                modifier = GlanceModifier
                                    .fillMaxWidth()
                                    .background(NotedWidgetColors.innerControl)
                                    .cornerRadius(50.dp)
                                    .clickable(actionStartActivity(addReminderIntent))
                                    .padding(vertical = 7.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "+ Add Reminder",
                                    style = TextStyle(
                                        color = NotedWidgetColors.textPrimary,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                )
                            }
                        }
                    } else {
                        LazyColumn(modifier = GlanceModifier.fillMaxSize()) {
                            items(reminders, itemId = { it.id }) { rem ->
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
                                                .background(if (rem.isImportant) NotedWidgetColors.accentRed else NotedWidgetColors.textMuted)
                                                .cornerRadius(50.dp)
                                        ) {}
                                        Spacer(GlanceModifier.width(8.dp))
                                        Column(
                                            modifier = GlanceModifier
                                                .defaultWeight()
                                                .clickable(actionStartActivity(openRemindersTab))
                                        ) {
                                            Text(
                                                text = rem.summary,
                                                maxLines = 1,
                                                style = TextStyle(
                                                    color = NotedWidgetColors.textPrimary,
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.Medium
                                                )
                                            )
                                            val chip = NotedWidgetHelpers.formatCompactChip(rem)
                                            val sub = buildString {
                                                append("[${rem.sourceApp}]")
                                                if (chip.isNotBlank()) append(" · $chip")
                                            }
                                            Text(
                                                text = sub,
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
                                                        actionParametersOf(NotedWidgetHelpers.TASK_ID_KEY to rem.id)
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
