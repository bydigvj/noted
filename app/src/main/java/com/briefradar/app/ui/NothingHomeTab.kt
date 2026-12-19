package com.briefradar.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.briefradar.app.assistant.DailyBriefSummary
import com.briefradar.app.data.db.BriefBucket
import com.briefradar.app.data.db.BriefItemEntity
import com.briefradar.app.data.repository.BriefRepository
import com.briefradar.app.flow.RoutineWindow
import com.briefradar.app.ui.theme.InfoHintIcon
import com.briefradar.app.ui.theme.NothingCountdownStyle
import com.briefradar.app.ui.theme.NothingHeroStatStyle
import com.briefradar.app.ui.theme.NothingMonoNumberStyle
import com.briefradar.app.ui.theme.NothingPillButton
import com.briefradar.app.ui.theme.NothingSectionHeaderStyle
import com.briefradar.app.ui.theme.NothingSegmentedProgressBar
import com.briefradar.app.ui.theme.NothingTagStyle
import com.briefradar.app.ui.theme.NothingTheme
import com.briefradar.app.ui.theme.nothingCard
import com.briefradar.app.ui.theme.nothingPill
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val HOME_24H_FMT = DateTimeFormatter.ofPattern("HH:mm", Locale.US)

@Composable
fun NothingHomeTab(
    flowItems: List<BriefItemEntity>,
    inboxItems: List<BriefItemEntity>,
    completedItems: List<BriefItemEntity>,
    focusTimer: FocusTimerState,
    routineWindow: RoutineWindow,
    totalCaptured: Int,
    listenerGranted: Boolean,
    batteryIgnored: Boolean,
    statusBanner: String?,
    dailyBrief: DailyBriefSummary?,
    isSpeakingBrief: Boolean,
    vipSenderKeys: Set<String>,
    activeReplyKeys: Set<String>,
    onOpenAssistant: (startVoice: Boolean) -> Unit,
    onToggleListenBrief: () -> Unit,
    onOpenReply: (BriefItemEntity) -> Unit,
    onFixListener: () -> Unit,
    onFixBattery: () -> Unit,
    onDismissBanner: () -> Unit,
    onStart25m: () -> Unit,
    onStartFocusItem: (BriefItemEntity) -> Unit,
    onStopFocus: () -> Unit,
    onDoneItem: (BriefItemEntity) -> Unit,
    onRipple15m: (BriefItemEntity) -> Unit,
    onAutoSlotItem: (BriefItemEntity) -> Unit,
    onToggleImportant: (BriefItemEntity) -> Unit,
    onAddManualClick: () -> Unit,
    onAddReminderClick: () -> Unit,
    onViewReminders: () -> Unit,
    onViewAllInbox: () -> Unit,
    onOpenProfile: () -> Unit,
    onOpenTaskDetail: (BriefItemEntity) -> Unit
) {
    val c = NothingTheme.colors
    val haptics = LocalHapticFeedback.current
    val today = remember { LocalDate.now() }
    val zone = remember { ZoneId.systemDefault() }

    val completedToday = remember(completedItems, today) {
        completedItems.count {
            Instant.ofEpochMilli(it.updatedAt).atZone(zone).toLocalDate() == today
        }
    }
    val totalToday = (completedToday + flowItems.size).coerceAtLeast(0)
    val progressFraction = if (totalToday > 0) completedToday.toFloat() / totalToday.toFloat() else 0f

        val currentFlowTasks = remember(flowItems) {
        val nowMs = System.currentTimeMillis()
        flowItems.filterNot { isTimedEventEnded(it, nowMs) }
    }

    val activeReminders = remember(flowItems, inboxItems) {
        (flowItems + inboxItems)
            .filter { it.bucket == BriefBucket.REMINDER && !it.isCompleted }
            .distinctBy { it.id }
            .sortedBy { it.dueAtEpoch ?: it.scheduledStartMillis ?: it.createdAt }
    }
    val endedTodayTasks = remember(flowItems) {
        val nowMs = System.currentTimeMillis()
        flowItems.filter { isTimedEventEnded(it, nowMs) }
    }
    val activeTask = flowItems.firstOrNull { it.id == focusTimer.activeTaskId } ?: currentFlowTasks.firstOrNull()
    val isManualFocus = focusTimer.isRunning && focusTimer.activeTaskId == -1L

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        // 1. Top Header — Strict left alignment on 20.dp edge
        item(key = "nothing_header") {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = "NOTED.",
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.6.sp
                            ),
                            color = c.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = if (listenerGranted) "LIVE · $totalCaptured CAPTURED" else "PAUSED · $totalCaptured CAPTURED",
                                style = NothingTagStyle,
                                color = if (listenerGranted) c.textSecondary else c.accentRed,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(c.accentRed)
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .nothingCard(cornerRadius = 50.dp)
                            .clickable(onClick = onOpenProfile),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Settings,
                            contentDescription = "Profile & AI Settings",
                            tint = c.textPrimary,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }

                if (!listenerGranted || !batteryIgnored) {
                    val (warnText, fixAction) = if (!listenerGranted) {
                        "ACTION NEEDED · Notification access off" to onFixListener
                    } else {
                        "ACTION NEEDED · Battery optimization active" to onFixBattery
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .nothingCard(cornerRadius = 50.dp, borderColor = c.accentRed)
                            .clickable { fixAction() }
                            .padding(horizontal = 18.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = warnText,
                            style = MaterialTheme.typography.bodySmall,
                            color = c.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp)
                        )
                        Text(
                            text = "Fix →",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = c.accentRed,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                if (statusBanner != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .nothingCard(cornerRadius = 18.dp)
                            .clickable { onDismissBanner() }
                            .padding(horizontal = 18.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = statusBanner,
                            style = MaterialTheme.typography.bodySmall,
                            color = c.textPrimary,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp)
                        )
                        Text(
                            text = "Dismiss",
                            style = NothingTagStyle,
                            color = c.textSecondary,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                // Assistant Command & Voice Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .nothingCard(cornerRadius = 50.dp)
                        .clickable { onOpenAssistant(false) }
                        .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Search,
                        contentDescription = null,
                        tint = c.textMuted,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Ask or command Noted…",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .nothingPill(backgroundColor = c.innerControl, borderColor = c.border)
                            .clickable { onOpenAssistant(true) },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Mic,
                            contentDescription = "Voice Command",
                            tint = c.accentRed,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
            }
        }

        // Structured Executive Daily Brief Card (Tap any row for full Source & Actions)
        if (dailyBrief != null) {
            item(key = "daily_brief_card") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .nothingCard(cornerRadius = 22.dp)
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text("DAILY BRIEF", style = NothingSectionHeaderStyle, color = c.textSecondary, maxLines = 1)
                                InfoHintIcon(
                                    title = "DAILY BRIEF",
                                    description = "An offline summary built directly from your upcoming notices, pending tasks, and open time. Tap Listen to hear it aloud."
                                )
                                if (dailyBrief.openPromisesCount > 0) {
                                    Text(
                                        text = "${dailyBrief.openPromisesCount} OPEN",
                                        style = NothingTagStyle,
                                        color = c.accentRed,
                                        maxLines = 1
                                    )
                                }
                            }
                            if (dailyBrief.headlineStats.isNotBlank()) {
                                Text(
                                    text = dailyBrief.headlineStats,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = c.textMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Row(
                            modifier = Modifier
                                .nothingPill(
                                    backgroundColor = if (isSpeakingBrief) c.accentRed else c.innerControl,
                                    borderColor = if (isSpeakingBrief) c.accentRed else c.border
                                )
                                .clickable(onClick = onToggleListenBrief)
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = if (isSpeakingBrief) Icons.Filled.Stop else Icons.AutoMirrored.Filled.VolumeUp,
                                contentDescription = if (isSpeakingBrief) "Stop" else "Listen",
                                tint = if (isSpeakingBrief) c.onAccentRed else c.textPrimary,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = if (isSpeakingBrief) "Stop" else "Listen",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isSpeakingBrief) c.onAccentRed else c.textPrimary,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    val hasStructuredRows = dailyBrief.todayHighlights.isNotEmpty() ||
                        dailyBrief.upcomingHighlights.isNotEmpty() ||
                        dailyBrief.waitingOnYou.isNotEmpty()

                    if (!hasStructuredRows) {
                        Text(
                            text = "All clear — no urgent deadlines or unanswered asks right now.",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.textPrimary
                        )
                    } else {
                        if (dailyBrief.todayHighlights.isNotEmpty()) {
                            BriefHighlightGroup(
                                label = "TODAY",
                                items = dailyBrief.todayHighlights,
                                activeReplyKeys = activeReplyKeys,
                                onOpenTaskDetail = onOpenTaskDetail,
                                onOpenReply = onOpenReply
                            )
                        }
                        if (dailyBrief.upcomingHighlights.isNotEmpty()) {
                            BriefHighlightGroup(
                                label = "TOMORROW & SHIFTS",
                                items = dailyBrief.upcomingHighlights,
                                activeReplyKeys = activeReplyKeys,
                                onOpenTaskDetail = onOpenTaskDetail,
                                onOpenReply = onOpenReply
                            )
                        }
                        if (dailyBrief.waitingOnYou.isNotEmpty()) {
                            BriefHighlightGroup(
                                label = "WAITING ON YOU",
                                items = dailyBrief.waitingOnYou,
                                activeReplyKeys = activeReplyKeys,
                                onOpenTaskDetail = onOpenTaskDetail,
                                onOpenReply = onOpenReply
                            )
                        }
                    }
                }
            }
        }

        // 2. 2-Column Equal-Height Modular Row
        item(key = "modular_row") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .nothingCard(cornerRadius = 22.dp)
                        .padding(18.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "DAILY PROGRESS",
                        style = NothingSectionHeaderStyle,
                        color = c.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(12.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "$completedToday/$totalToday",
                            style = NothingHeroStatStyle,
                            color = c.textPrimary,
                            maxLines = 1
                        )
                        NothingSegmentedProgressBar(
                            progress = progressFraction,
                            segments = 8,
                            activeColor = c.textPrimary,
                            trackColor = c.innerControl
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .nothingCard(cornerRadius = 22.dp)
                        .padding(18.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "FREE WINDOW",
                                style = NothingSectionHeaderStyle,
                                color = c.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            InfoHintIcon(
                                title = "FREE WINDOW",
                                description = "Your open hours outside fixed events. Tasks without a set clock time are auto-slotted here, and you can start a focus session right from this block."
                            )
                        }
                        val windowText = remember(routineWindow) {
                            "${format24h(routineWindow.freeStartMinutes)} – ${format24h(routineWindow.freeEndMinutes)}"
                        }
                        Text(
                            text = windowText,
                            style = NothingMonoNumberStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                            color = c.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    var lastQuickFocusMs by remember { mutableLongStateOf(0L) }
                    NothingPillButton(
                        text = if (focusTimer.isRunning) "Focusing" else "Start 25m",
                        onClick = {
                            val now = System.currentTimeMillis()
                            if (now - lastQuickFocusMs >= 600L) {
                                lastQuickFocusMs = now
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                onStart25m()
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        backgroundColor = if (focusTimer.isRunning) c.accentRed else c.primaryButtonBg,
                        textColor = if (focusTimer.isRunning) c.onAccentRed else c.primaryButtonText,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        // 3. Active DO NOW Card (isolated countdown recomposition)
        item(key = "do_now_card") {
            DoNowSectionCard(
                activeTask = activeTask,
                isManualFocus = isManualFocus,
                focusTimer = focusTimer,
                zone = zone,
                onAddManualClick = onAddManualClick,
                onStartFocusItem = onStartFocusItem,
                onStart25m = onStart25m,
                onStopFocus = onStopFocus,
                onRipple15m = onRipple15m,
                onToggleImportant = onToggleImportant,
                onOpenDetail = onOpenTaskDetail,
                onDone = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    if (activeTask != null) onDoneItem(activeTask) else onStopFocus()
                }
            )
        }

        if (endedTodayTasks.isNotEmpty()) {
            item(key = "ended_today_strip") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .nothingCard(cornerRadius = 22.dp)
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "EARLIER TODAY · PASSED",
                        style = NothingSectionHeaderStyle,
                        color = c.textMuted,
                        maxLines = 1
                    )
                    endedTodayTasks.take(3).forEach { ended ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .nothingCard(cornerRadius = 14.dp, backgroundColor = c.innerControl, borderColor = c.border)
                                .clickable { onOpenTaskDetail(ended) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                if (!ended.timePhrase.isNullOrBlank()) {
                                    Text(
                                        text = ended.timePhrase,
                                        style = NothingMonoNumberStyle,
                                        color = c.textMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = ended.summary,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = c.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            NothingPillButton(
                                text = "Done",
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onDoneItem(ended)
                                },
                                backgroundColor = c.card,
                                textColor = c.textPrimary,
                                borderColor = c.border,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }
        }

        // 4. Reminders Section (personal carry/errand/bill reminders + quick add)
        item(key = "reminders_section_card") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .nothingCard(cornerRadius = 22.dp)
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = if (activeReminders.isNotEmpty()) "REMINDERS (${activeReminders.size})" else "REMINDERS",
                            style = NothingSectionHeaderStyle,
                            color = c.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        InfoHintIcon(
                            title = "REMINDERS",
                            description = "Personal reminders like items to bring, bills, or calls captured from chats or added manually, with automatic local alerts."
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (activeReminders.isNotEmpty()) {
                            Text(
                                text = "All →",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = c.accentRed,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.clickable { onViewReminders() }
                            )
                        }
                        NothingPillButton(
                            text = "+ Add",
                            onClick = onAddReminderClick,
                            backgroundColor = c.innerControl,
                            textColor = c.textPrimary,
                            borderColor = c.border,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }

                if (activeReminders.isEmpty()) {
                    Text(
                        text = "No active reminders — tap + Add or capture asks like \"Bring laptop tomorrow\".",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textMuted
                    )
                } else {
                    val nowMs = System.currentTimeMillis()
                    activeReminders.take(4).forEach { rem ->
                        val isVip = BriefRepository.buildSenderKey(rem.sender, rem.chatKey) in vipSenderKeys
                        val canReply = rem.chatKey in activeReplyKeys
                        val urgency = urgencyWordLabel(rem, nowMs)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .nothingCard(cornerRadius = 16.dp, backgroundColor = c.innerControl, borderColor = c.border)
                                .clickable { onOpenTaskDetail(rem) }
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("[${rem.sourceApp}]", style = NothingTagStyle, color = c.textSecondary, maxLines = 1)
                                    if (isVip) {
                                        Text("VIP", style = NothingTagStyle, color = c.accentRed, maxLines = 1)
                                    }
                                    if (urgency != null) {
                                        Text(urgency, style = NothingTagStyle, color = c.accentRed, maxLines = 1)
                                    }
                                    if (!rem.timePhrase.isNullOrBlank()) {
                                        Text(
                                            text = rem.timePhrase,
                                            style = NothingMonoNumberStyle,
                                            color = c.textMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                Text(
                                    text = rem.summary,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = c.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (canReply) {
                                NothingPillButton(
                                    text = "Reply",
                                    onClick = { onOpenReply(rem) },
                                    backgroundColor = c.card,
                                    textColor = c.textPrimary,
                                    borderColor = c.border,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp)
                                )
                            }
                            NothingPillButton(
                                text = "Done",
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onDoneItem(rem)
                                },
                                backgroundColor = c.card,
                                textColor = c.textPrimary,
                                borderColor = c.border,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 7.dp)
                            )
                        }
                    }
                }
            }
        }

        // 5. Quick Inbox Preview (ONLY shown if Inbox has pending items, max 3)
        if (inboxItems.isNotEmpty()) {
            item(key = "quick_inbox_preview") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .nothingCard(cornerRadius = 22.dp)
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "INBOX PREVIEW (${inboxItems.size})",
                            style = NothingSectionHeaderStyle,
                            color = c.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "View All →",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = c.accentRed,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.clickable { onViewAllInbox() }
                        )
                    }

                    val nowMs = System.currentTimeMillis()
                    inboxItems.take(3).forEach { item ->
                        val urgency = urgencyWordLabel(item, nowMs)
                        val isVip = BriefRepository.buildSenderKey(item.sender, item.chatKey) in vipSenderKeys
                        val canReply = item.chatKey in activeReplyKeys
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .nothingCard(cornerRadius = 16.dp, backgroundColor = c.innerControl, borderColor = c.border)
                                .clickable { onOpenTaskDetail(item) }
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("[${item.sourceApp}]", style = NothingTagStyle, color = c.textSecondary, maxLines = 1)
                                    if (isVip) {
                                        Text("VIP", style = NothingTagStyle, color = c.accentRed, maxLines = 1)
                                    }
                                    if (urgency != null) {
                                        Text(urgency, style = NothingTagStyle, color = c.accentRed, maxLines = 1)
                                    }
                                    if (!item.timePhrase.isNullOrBlank()) {
                                        Text(
                                            text = item.timePhrase,
                                            style = NothingMonoNumberStyle,
                                            color = c.textMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                Text(
                                    text = item.summary,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = c.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(
                                imageVector = if (item.isImportant) Icons.Filled.Star else Icons.Outlined.StarBorder,
                                contentDescription = if (item.isImportant) "Unstar" else "Mark Important",
                                tint = if (item.isImportant) c.accentRed else c.textMuted,
                                modifier = Modifier
                                    .size(20.dp)
                                    .clickable {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onToggleImportant(item)
                                    }
                            )
                            if (canReply) {
                                NothingPillButton(
                                    text = "Reply",
                                    onClick = { onOpenReply(item) },
                                    backgroundColor = c.card,
                                    textColor = c.textPrimary,
                                    borderColor = c.border,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                                )
                            }
                            NothingPillButton(
                                text = "Slot",
                                onClick = { onAutoSlotItem(item) },
                                backgroundColor = c.primaryButtonBg,
                                textColor = c.primaryButtonText,
                                fontWeight = FontWeight.SemiBold,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
            }
        }

        item(key = "bottom_fab_spacer") { Spacer(Modifier.height(72.dp)) }
    }
}

@Composable
private fun BriefHighlightGroup(
    label: String,
    items: List<BriefItemEntity>,
    activeReplyKeys: Set<String>,
    onOpenTaskDetail: (BriefItemEntity) -> Unit,
    onOpenReply: (BriefItemEntity) -> Unit
) {
    val c = NothingTheme.colors
    val haptics = LocalHapticFeedback.current
    var lastStartTapMs by remember { mutableLongStateOf(0L) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = NothingTagStyle, color = c.textMuted, maxLines = 1)
        items.forEach { item ->
            val canReply = item.chatKey in activeReplyKeys
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .nothingCard(cornerRadius = 14.dp, backgroundColor = c.innerControl, borderColor = c.border)
                    .clickable { onOpenTaskDetail(item) }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "[${item.sourceApp}]",
                            style = NothingTagStyle,
                            color = c.textSecondary,
                            maxLines = 1
                        )
                        if (!item.urgencyLabel.isNullOrBlank()) {
                            Text(
                                text = item.urgencyLabel,
                                style = NothingTagStyle,
                                color = c.accentRed,
                                maxLines = 1
                            )
                        }
                        if (!item.timePhrase.isNullOrBlank()) {
                            Text(
                                text = item.timePhrase,
                                style = NothingMonoNumberStyle,
                                color = c.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Text(
                        text = item.summary,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = c.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (canReply) {
                    NothingPillButton(
                        text = "Reply",
                        onClick = { onOpenReply(item) },
                        backgroundColor = c.card,
                        textColor = c.textPrimary,
                        borderColor = c.border,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    )
                } else {
                    Text(
                        text = "Source ›",
                        style = NothingTagStyle,
                        color = c.textMuted,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}

@Composable
private fun DoNowSectionCard(
    activeTask: BriefItemEntity?,
    isManualFocus: Boolean,
    focusTimer: FocusTimerState,
    zone: ZoneId,
    onAddManualClick: () -> Unit,
    onStartFocusItem: (BriefItemEntity) -> Unit,
    onStart25m: () -> Unit,
    onStopFocus: () -> Unit,
    onRipple15m: (BriefItemEntity) -> Unit,
    onToggleImportant: (BriefItemEntity) -> Unit,
    onOpenDetail: (BriefItemEntity) -> Unit,
    onDone: () -> Unit
) {
    val c = NothingTheme.colors
    val haptics = LocalHapticFeedback.current
    var lastStartTapMs by remember { mutableLongStateOf(0L) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .nothingCard(cornerRadius = 22.dp)
            .then(
                if (activeTask != null) Modifier.clickable { onOpenDetail(activeTask) }
                else Modifier
            )
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (activeTask == null && !isManualFocus) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = c.textPrimary, modifier = Modifier.size(18.dp))
                    Text("DO NOW", style = NothingSectionHeaderStyle, color = c.textSecondary)
                    InfoHintIcon(
                        title = "FLOW / DO NOW",
                        description = "A distraction-free Focus block. Starts a timer and can pause non-urgent alerts until you finish."
                    )
                }
                Text("[ALL CLEAR]", style = NothingTagStyle, color = c.textMuted)
            }
            Text(
                text = "All clear right now",
                style = MaterialTheme.typography.titleMedium,
                color = c.textPrimary
            )
            NothingPillButton(
                text = "+ Add Task",
                onClick = onAddManualClick,
                backgroundColor = c.innerControl,
                textColor = c.textPrimary,
                borderColor = c.border,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
            )
            return@Column
        }

        val isRunningThis = focusTimer.isRunning && (isManualFocus || focusTimer.activeTaskId == activeTask?.id)
        val urgency = activeTask?.let { urgencyWordLabel(it, System.currentTimeMillis()) }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = if (isRunningThis) "IN PROGRESS" else "DO NOW",
                    style = NothingSectionHeaderStyle,
                    color = if (isRunningThis) c.accentRed else c.textSecondary,
                    maxLines = 1
                )
                InfoHintIcon(
                    title = "FLOW / DO NOW",
                    description = "A distraction-free Focus block. Starts a timer and can pause non-urgent alerts until you finish."
                )
                if (isRunningThis) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(c.accentRed)
                    )
                } else if (urgency != null) {
                    Text(urgency, style = NothingTagStyle, color = c.accentRed, maxLines = 1)
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (activeTask != null) {
                    Icon(
                        imageVector = if (activeTask.isImportant) Icons.Filled.Star else Icons.Outlined.StarBorder,
                        contentDescription = if (activeTask.isImportant) "Unstar" else "Mark Important",
                        tint = if (activeTask.isImportant) c.accentRed else c.textMuted,
                        modifier = Modifier
                            .size(20.dp)
                            .clickable {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onToggleImportant(activeTask)
                            }
                    )
                }
                Text(
                    text = "[${activeTask?.sourceApp ?: "MANUAL"}]",
                    style = NothingTagStyle,
                    color = c.textMuted,
                    maxLines = 1
                )
                if (activeTask != null) {
                    Text(
                        text = "Source ›",
                        style = NothingTagStyle,
                        color = c.textSecondary,
                        maxLines = 1
                    )
                }
            }
        }

        Text(
            text = if (isManualFocus) focusTimer.customLabel ?: "25m Deep Focus" else activeTask?.summary.orEmpty(),
            style = MaterialTheme.typography.titleMedium,
            color = c.textPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )

        if (isRunningThis) {
            val m = focusTimer.remainingSeconds / 60
            val s = focusTimer.remainingSeconds % 60
            Text(
                text = "%02d:%02d".format(m, s),
                style = NothingCountdownStyle,
                color = c.textPrimary,
                maxLines = 1
            )
        } else if (activeTask != null) {
            val slotLabel = activeTask.scheduledStartMillis?.let {
                Instant.ofEpochMilli(it).atZone(zone).format(HOME_24H_FMT)
            } ?: activeTask.timePhrase
            if (!slotLabel.isNullOrBlank()) {
                Text(
                    text = "$slotLabel · ${activeTask.estimatedMinutes}m",
                    style = NothingMonoNumberStyle,
                    color = c.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            NothingPillButton(
                text = if (isRunningThis) "Pause" else "Start Flow",
                onClick = {
                    val now = System.currentTimeMillis()
                    if (now - lastStartTapMs >= 600L) {
                        lastStartTapMs = now
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        if (isRunningThis) onStopFocus()
                        else if (activeTask != null) onStartFocusItem(activeTask)
                        else onStart25m()
                    }
                },
                modifier = Modifier.weight(1f),
                backgroundColor = if (isRunningThis) c.accentRed else c.primaryButtonBg,
                textColor = if (isRunningThis) c.onAccentRed else c.primaryButtonText,
                fontWeight = FontWeight.SemiBold,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
            )

            if (activeTask != null) {
                NothingPillButton(
                    text = "+15m",
                    onClick = { onRipple15m(activeTask) },
                    backgroundColor = c.innerControl,
                    textColor = c.textPrimary,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                )
            }

            NothingPillButton(
                text = "Done",
                onClick = onDone,
                backgroundColor = c.innerControl,
                textColor = c.textPrimary,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
            )
        }
    }
}

fun urgencyWordLabel(item: BriefItemEntity, nowMs: Long): String? {
    val due = item.dueAtEpoch ?: return null
    val diffMs = due - nowMs
    return when {
        diffMs <= 0L -> "OVERDUE"
        diffMs <= 3L * 3_600_000L -> "DUE SOON"
        else -> null
    }
}

private fun isTimedEventEnded(item: BriefItemEntity, nowMs: Long): Boolean {
    if (!item.hasExplicitTime) return false
    val start = item.scheduledStartMillis ?: item.eventStartMillis ?: item.dueAtEpoch ?: return false
    val end = start + item.estimatedMinutes.coerceAtLeast(30) * 60_000L
    return end < nowMs
}

private fun format24h(minutes: Int): String {
    val t = LocalTime.of((minutes / 60).coerceIn(0, 23), (minutes % 60).coerceIn(0, 59))
    return t.format(HOME_24H_FMT)
}
