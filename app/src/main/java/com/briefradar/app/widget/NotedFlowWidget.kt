package com.briefradar.app.widget

import android.content.Context
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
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
import com.briefradar.app.assistant.DailyBriefEngine
import com.briefradar.app.data.db.BriefBucket
import com.briefradar.app.data.db.BriefRadarDatabase
import com.briefradar.app.data.db.BriefStatus
import com.briefradar.app.flow.FlowScheduler
import com.briefradar.app.flow.RoutinePrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class NotedFlowWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = NotedFlowWidget()
}

class NotedFlowWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snapshot = withContext(Dispatchers.IO) {
            buildFlowSnapshot(context)
        }

        val openAssistantIntent = NotedWidgetHelpers.openAssistantIntent(context)
        val start25mIntent = NotedWidgetHelpers.start25mIntent(context)
        val addReminderIntent = NotedWidgetHelpers.addReminderIntent(context)
        val openHomeIntent = NotedWidgetHelpers.openHomeIntent(context)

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
                        .clickable(actionStartActivity(openHomeIntent))
                        .padding(12.dp),
                    verticalAlignment = Alignment.Vertical.Top
                ) {
                    // Top strip: NOTED. + live dot + context pill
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
                            )
                        )
                        if (snapshot.hasUrgent) {
                            Spacer(GlanceModifier.width(6.dp))
                            Box(
                                modifier = GlanceModifier
                                    .size(6.dp)
                                    .background(NotedWidgetColors.accentRed)
                                    .cornerRadius(50.dp)
                            ) {}
                        }
                        Spacer(GlanceModifier.defaultWeight())
                        Box(
                            modifier = GlanceModifier
                                .background(NotedWidgetColors.innerControl)
                                .cornerRadius(50.dp)
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = snapshot.contextBadge,
                                style = TextStyle(
                                    color = if (snapshot.hasUrgent) NotedWidgetColors.accentRed else NotedWidgetColors.textSecondary,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace
                                )
                            )
                        }
                    }

                    Spacer(GlanceModifier.height(8.dp))

                    // Crisp 2-line Assistant & Reminders Readout
                    Text(
                        text = snapshot.primaryLine,
                        maxLines = 2,
                        style = TextStyle(
                            color = NotedWidgetColors.textPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                    )
                    Spacer(GlanceModifier.height(3.dp))
                    Text(
                        text = snapshot.secondaryLine,
                        maxLines = 1,
                        style = TextStyle(
                            color = NotedWidgetColors.textSecondary,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    )

                    Spacer(GlanceModifier.defaultWeight())

                    // Bottom-pinned 3-pill Quick Actions: Ask · + Remind · 25m
                    Row(
                        modifier = GlanceModifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = GlanceModifier
                                .defaultWeight()
                                .background(NotedWidgetColors.innerControl)
                                .cornerRadius(50.dp)
                                .clickable(actionStartActivity(openAssistantIntent))
                                .padding(vertical = 7.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Ask / Mic",
                                style = TextStyle(
                                    color = NotedWidgetColors.textPrimary,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            )
                        }
                        Spacer(GlanceModifier.width(6.dp))
                        Box(
                            modifier = GlanceModifier
                                .defaultWeight()
                                .background(NotedWidgetColors.innerControl)
                                .cornerRadius(50.dp)
                                .clickable(actionStartActivity(addReminderIntent))
                                .padding(vertical = 7.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "+ Remind",
                                style = TextStyle(
                                    color = NotedWidgetColors.textPrimary,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            )
                        }
                        Spacer(GlanceModifier.width(6.dp))
                        Box(
                            modifier = GlanceModifier
                                .defaultWeight()
                                .background(NotedWidgetColors.primaryBg)
                                .cornerRadius(50.dp)
                                .clickable(actionStartActivity(start25mIntent))
                                .padding(vertical = 7.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "25m Focus",
                                style = TextStyle(
                                    color = NotedWidgetColors.primaryText,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            )
                        }
                    }
                }
            }
        }
    }

    private data class FlowWidgetSnapshot(
        val hasUrgent: Boolean,
        val contextBadge: String,
        val primaryLine: String,
        val secondaryLine: String
    )

    private suspend fun buildFlowSnapshot(context: Context): FlowWidgetSnapshot {
        val data = NotedWidgetHelpers.loadSnapshot(context)
        val db = BriefRadarDatabase.getInstance(context)
        val now = System.currentTimeMillis()
        val important = db.briefItemDao().getFutureImportantActive(now)
        val scheduled = data.allActive.filter { it.status == BriefStatus.SCHEDULED }
        val window = RoutinePrefs.load(context)
        val freeStr = "${RoutinePrefs.formatMinutesOfDay(window.freeStartMinutes)}–${RoutinePrefs.formatMinutesOfDay(window.freeEndMinutes)}"
        val contacts = db.contactMemoryDao().getAll()
        val collisions = FlowScheduler.detectCollisions(scheduled, emptyList())

        DailyBriefEngine.getOrGenerateBrief(
            context = context,
            importantItems = important,
            flowItems = scheduled,
            inboxItems = data.inbox,
            collisions = collisions,
            routineWindow = window,
            contactMemories = contacts,
            nowMs = now
        )

        val top = data.allActive.firstOrNull()
        if (top != null) {
            val windowLabel = NotedWidgetHelpers.formatCompactChip(top)
            val primary = if (windowLabel.isNotBlank()) "${top.summary} · $windowLabel" else top.summary
            val remCount = data.reminders.size
            val otherCount = (data.allActive.size - 1).coerceAtLeast(0)
            val secondary = buildString {
                if (remCount > 0) append("$remCount ${if (remCount == 1) "reminder" else "reminders"}")
                if (otherCount > 0) {
                    if (isNotEmpty()) append(" · ")
                    append("$otherCount more")
                }
                if (isEmpty()) append("Free $freeStr")
            }
            val badge = when {
                top.bucket == BriefBucket.REMINDER -> "REMINDER"
                top.isImportant -> "NEXT UP"
                top.status == BriefStatus.INBOX -> "INBOX"
                else -> "IN FLOW"
            }
            return FlowWidgetSnapshot(
                hasUrgent = top.isImportant || top.bucket == BriefBucket.REMINDER,
                contextBadge = badge,
                primaryLine = primary,
                secondaryLine = secondary
            )
        }

        return FlowWidgetSnapshot(
            hasUrgent = false,
            contextBadge = "FREE WINDOW",
            primaryLine = "All clear · Free window $freeStr",
            secondaryLine = "0 tasks · 0 reminders · Ready to focus"
        )
    }

    companion object {
        const val EXTRA_START_25M_FOCUS = NotedWidgetHelpers.EXTRA_START_25M_FOCUS
    }
}
