package com.briefradar.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.briefradar.app.data.db.BriefBucket
import com.briefradar.app.data.db.BriefItemEntity
import com.briefradar.app.data.db.ContactTier
import com.briefradar.app.data.repository.BriefRepository
import com.briefradar.app.flow.RoutinePrefs
import com.briefradar.app.flow.RoutineWindow
import com.briefradar.app.flow.ScheduleCollision
import com.briefradar.app.reminder.EventReminderSettings
import com.briefradar.app.ui.theme.InfoHintIcon
import com.briefradar.app.ui.theme.NothingMonoNumberStyle
import com.briefradar.app.ui.theme.NothingPillButton
import com.briefradar.app.ui.theme.NothingSectionHeaderStyle
import com.briefradar.app.ui.theme.NothingTagStyle
import com.briefradar.app.ui.theme.NothingTheme
import com.briefradar.app.ui.theme.nothingCard
import com.briefradar.app.ui.theme.nothingGroupOpacity
import com.briefradar.app.ui.theme.nothingPill
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

enum class CalendarSubTab {
    SCHEDULE,
    IMPORTANT,
    REMINDERS
}

private val CAL_MONTH_FMT = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US)
private val CAL_TIME_FMT = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
private val IMP_TIME_FMT = DateTimeFormatter.ofPattern("h:mm a", Locale.US)
private val IMP_DATE_TIME_FMT = DateTimeFormatter.ofPattern("EEE dd MMM · h:mm a", Locale.US)

@Composable
fun NothingCalendarTab(
    flowItems: List<BriefItemEntity>,
    inboxItems: List<BriefItemEntity>,
    importantItems: List<BriefItemEntity>,
    collisions: List<ScheduleCollision>,
    routineWindow: RoutineWindow,
    reminderSettings: EventReminderSettings,
    contactTierMap: Map<String, ContactTier>,
    activeReplyKeys: Set<String>,
    selectedSubTab: CalendarSubTab,
    onSelectSubTab: (CalendarSubTab) -> Unit,
    selectedDate: LocalDate,
    onSelectDate: (LocalDate) -> Unit,
    onRescheduleCollision: (ScheduleCollision) -> Unit,
    onKeepBothCollision: (ScheduleCollision) -> Unit,
    onSetAlarm: (BriefItemEntity) -> Unit,
    onAddCalendar: (BriefItemEntity) -> Unit,
    onRipple15m: (BriefItemEntity) -> Unit,
    onOpenSnooze: (BriefItemEntity) -> Unit,
    onOpenReply: (BriefItemEntity) -> Unit,
    onOpenDetail: (BriefItemEntity) -> Unit,
    onToggleImportant: (BriefItemEntity) -> Unit,
    onToggleReminderMuted: (BriefItemEntity) -> Unit,
    onSetContactTier: (sender: String, chatKey: String, tier: ContactTier) -> Unit,
    onDone: (BriefItemEntity) -> Unit,
    onDismiss: (BriefItemEntity) -> Unit,
    onOpenInbox: () -> Unit,
    onAddReminderClick: () -> Unit
) {
    val c = NothingTheme.colors
    val today = remember { LocalDate.now() }
    val zone = remember { ZoneId.systemDefault() }
    var expandMonthly by remember { mutableStateOf(false) }

    val weekDays = remember(selectedDate) {
        val sun = selectedDate.with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY))
        (0..6).map { sun.plusDays(it.toLong()) }
    }

    val monthGridDays = remember(selectedDate) {
        val ym = YearMonth.from(selectedDate)
        val first = ym.atDay(1)
        val startOffset = first.dayOfWeek.value % 7
        val totalDays = ym.lengthOfMonth()
        (0 until startOffset).map { null } + (1..totalDays).map { ym.atDay(it) }
    }

    val dayTasks = remember(flowItems, selectedDate) {
        flowItems.filter { task ->
            val ms = task.scheduledStartMillis ?: task.dueAtEpoch ?: task.createdAt
            Instant.ofEpochMilli(ms).atZone(zone).toLocalDate() == selectedDate
        }
    }

    val dayCollisions = remember(collisions, selectedDate) {
        collisions.filter { col ->
            Instant.ofEpochMilli(col.overlapStartMillis).atZone(zone).toLocalDate() == selectedDate
        }
    }

    val taskDates = remember(flowItems) {
        flowItems.map { task ->
            val ms = task.scheduledStartMillis ?: task.dueAtEpoch ?: task.createdAt
            Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
        }.toSet()
    }

    val collisionItemIds = remember(collisions) {
        buildSet {
            collisions.forEach {
                add(it.primaryTask.id)
                it.secondaryTask?.let { sec -> add(sec.id) }
            }
        }
    }

    val groupedImportant = remember(importantItems, today) {
        val weekLimit = today.plusDays(7)
        val todayList = mutableListOf<BriefItemEntity>()
        val next7List = mutableListOf<BriefItemEntity>()
        val laterList = mutableListOf<BriefItemEntity>()

        importantItems.forEach { item ->
            val ms = item.eventStartMillis ?: item.dueAtEpoch ?: item.scheduledStartMillis
            if (ms == null) {
                todayList += item
            } else {
                val date = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
                when {
                    !date.isAfter(today) -> todayList += item
                    !date.isAfter(weekLimit) -> next7List += item
                    else -> laterList += item
                }
            }
        }
        Triple(todayList, next7List, laterList)
    }

    val reminderItems = remember(flowItems, inboxItems) {
        (flowItems + inboxItems)
            .filter { it.bucket == BriefBucket.REMINDER && !it.isCompleted }
            .distinctBy { it.id }
            .sortedBy { it.eventStartMillis ?: it.dueAtEpoch ?: it.scheduledStartMillis ?: it.createdAt }
    }

    val groupedReminders = remember(reminderItems, today) {
        val todayList = mutableListOf<BriefItemEntity>()
        val tomorrowList = mutableListOf<BriefItemEntity>()
        val upcomingList = mutableListOf<BriefItemEntity>()
        val anytimeList = mutableListOf<BriefItemEntity>()

        reminderItems.forEach { item ->
            val ms = item.eventStartMillis ?: item.dueAtEpoch ?: item.scheduledStartMillis
            if (ms == null) {
                anytimeList += item
            } else {
                val date = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
                when {
                    !date.isAfter(today) -> todayList += item
                    date == today.plusDays(1) -> tomorrowList += item
                    else -> upcomingList += item
                }
            }
        }
        listOf(
            "TODAY" to todayList,
            "TOMORROW" to tomorrowList,
            "UPCOMING" to upcomingList,
            "ANYTIME" to anytimeList
        ).filter { it.second.isNotEmpty() }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // 3-segment monochrome toggle: Schedule | Important (N) | Reminders (N)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp)
                .nothingPill(backgroundColor = c.innerControl, borderColor = c.border)
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            listOf(
                CalendarSubTab.SCHEDULE to "Schedule",
                CalendarSubTab.IMPORTANT to "Important (${importantItems.size})",
                CalendarSubTab.REMINDERS to "Reminders (${reminderItems.size})"
            ).forEach { (tab, label) ->
                val selected = selectedSubTab == tab
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .nothingPill(backgroundColor = if (selected) c.primaryButtonBg else Color.Transparent)
                        .clickable { onSelectSubTab(tab) }
                        .padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (selected) c.primaryButtonText else c.textSecondary,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        if (selectedSubTab == CalendarSubTab.SCHEDULE) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
        // 1. Weekly / Monthly Date Strip Card
        item(key = "calendar_strip") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .nothingCard(cornerRadius = 22.dp)
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("SCHEDULE", style = NothingSectionHeaderStyle, color = c.textSecondary, maxLines = 1)
                        Text(
                            text = selectedDate.format(CAL_MONTH_FMT),
                            style = MaterialTheme.typography.titleMedium,
                            color = c.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    NothingPillButton(
                        text = if (expandMonthly) "Week" else "Month",
                        onClick = { expandMonthly = !expandMonthly },
                        backgroundColor = c.innerControl,
                        textColor = c.textPrimary,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 7.dp)
                    )
                }

                val dayLetters = listOf("S", "M", "T", "W", "T", "F", "S")
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    dayLetters.forEach { letter ->
                        Text(
                            text = letter,
                            style = NothingTagStyle,
                            color = c.textMuted,
                            modifier = Modifier.weight(1f),
                            textAlign = TextAlign.Center
                        )
                    }
                }

                if (!expandMonthly) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        weekDays.forEach { date ->
                            CalendarDayCell(
                                date = date,
                                isToday = date == today,
                                isSelected = date == selectedDate,
                                hasTasks = date in taskDates,
                                modifier = Modifier.weight(1f),
                                onClick = { onSelectDate(date) }
                            )
                        }
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        monthGridDays.chunked(7).forEach { rowDates ->
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                for (i in 0 until 7) {
                                    val date = rowDates.getOrNull(i)
                                    if (date == null) {
                                        Spacer(modifier = Modifier.weight(1f))
                                    } else {
                                        CalendarDayCell(
                                            date = date,
                                            isToday = date == today,
                                            isSelected = date == selectedDate,
                                            hasTasks = date in taskDates,
                                            modifier = Modifier.weight(1f),
                                            onClick = { onSelectDate(date) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 2. Conflict / Overlap Banner
        if (dayCollisions.isNotEmpty()) {
            items(dayCollisions, key = { "cal_col_${it.id}" }) { col ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .nothingCard(cornerRadius = 22.dp, borderColor = c.accentRed)
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(col.overlapLabel, style = NothingTagStyle, color = c.accentRed, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val other = col.secondaryTask?.summary ?: col.externalEventTitle ?: "Calendar Event"
                    Text(
                        text = "\"${col.primaryTask.summary}\" clashes with \"$other\"",
                        style = MaterialTheme.typography.bodyMedium,
                        color = c.textPrimary
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        NothingPillButton(
                            text = "Reschedule",
                            onClick = { onRescheduleCollision(col) },
                            backgroundColor = c.accentRed,
                            textColor = c.onAccentRed,
                            fontWeight = FontWeight.SemiBold,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                        )
                        NothingPillButton(
                            text = "Keep Both",
                            onClick = { onKeepBothCollision(col) },
                            backgroundColor = c.innerControl,
                            textColor = c.textPrimary,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }
                }
            }
        }

        // 3. Chronological Day Timeline Header
        item(key = "timeline_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "TIMELINE · ${dayTasks.size} ITEMS",
                    style = NothingSectionHeaderStyle,
                    color = c.textSecondary,
                    maxLines = 1
                )
                Text(
                    text = "Free ${RoutinePrefs.formatMinutesOfDay(routineWindow.freeStartMinutes)} – ${RoutinePrefs.formatMinutesOfDay(routineWindow.freeEndMinutes)}",
                    style = NothingMonoNumberStyle,
                    color = c.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (dayTasks.isEmpty()) {
            item(key = "empty_day") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .nothingCard(cornerRadius = 22.dp)
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CheckCircle,
                            contentDescription = null,
                            tint = c.textPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                        Text("No scheduled items on this day", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                    }
                    NothingPillButton(
                        text = "Open Inbox",
                        onClick = onOpenInbox,
                        backgroundColor = c.innerControl,
                        textColor = c.textPrimary,
                        borderColor = c.border,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 9.dp)
                    )
                }
            }
        } else {
            items(dayTasks, key = { "tl_${it.id}" }) { task ->
                val dismissState = rememberSwipeToDismissBoxState()
                LaunchedEffect(dismissState.currentValue) {
                    when (dismissState.currentValue) {
                        SwipeToDismissBoxValue.StartToEnd -> onDone(task)
                        SwipeToDismissBoxValue.EndToStart -> onDismiss(task)
                        SwipeToDismissBoxValue.Settled -> Unit
                    }
                }
                SwipeToDismissBox(
                    state = dismissState,
                    backgroundContent = {
                        val isDone = dismissState.dismissDirection == SwipeToDismissBoxValue.StartToEnd
                        val bg = if (isDone) c.primaryButtonBg else c.accentRed
                        val fg = if (isDone) c.primaryButtonText else c.onAccentRed
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(22.dp))
                                .background(bg)
                                .padding(horizontal = 20.dp),
                            contentAlignment = if (isDone) Alignment.CenterStart else Alignment.CenterEnd
                        ) {
                            Text(
                                text = if (isDone) "DONE" else "DISMISS",
                                style = NothingTagStyle,
                                color = fg,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                ) {
                    TimelineScheduleCard(
                        task = task,
                        zone = zone,
                        canReply = task.chatKey in activeReplyKeys,
                        onOpenDetail = { onOpenDetail(task) },
                        onOpenReply = { onOpenReply(task) },
                        onSetAlarm = { onSetAlarm(task) },
                        onAddCalendar = { onAddCalendar(task) },
                        onRipple15m = { onRipple15m(task) },
                        onOpenSnooze = { onOpenSnooze(task) },
                        onToggleImportant = { onToggleImportant(task) },
                        onDone = { onDone(task) }
                    )
                }
            }
        }

        item(key = "cal_bottom_spacer") { Spacer(Modifier.height(24.dp)) }
    }
        } else if (selectedSubTab == CalendarSubTab.IMPORTANT) {
            val (todayImp, next7Imp, laterImp) = groupedImportant
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item(key = "imp_section_header") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "IMPORTANT RADAR",
                            style = NothingSectionHeaderStyle,
                            color = c.textSecondary,
                            maxLines = 1
                        )
                        InfoHintIcon(
                            title = "IMPORTANT",
                            description = "High-priority exams, deadlines, schedule shifts, and items you star. Automatically schedules local reminders."
                        )
                    }
                }
                if (collisions.isNotEmpty()) {
                    items(collisions, key = { "imp_col_${it.id}" }) { col ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .nothingCard(cornerRadius = 22.dp, borderColor = c.accentRed)
                                .padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(col.overlapLabel, style = NothingTagStyle, color = c.accentRed, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val other = col.secondaryTask?.summary ?: col.externalEventTitle ?: "Calendar Event"
                            Text(
                                text = "\"${col.primaryTask.summary}\" clashes with \"$other\"",
                                style = MaterialTheme.typography.bodyMedium,
                                color = c.textPrimary
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                NothingPillButton(
                                    text = "Reschedule",
                                    onClick = { onRescheduleCollision(col) },
                                    backgroundColor = c.accentRed,
                                    textColor = c.onAccentRed,
                                    fontWeight = FontWeight.SemiBold,
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                                )
                                NothingPillButton(
                                    text = "Keep Both",
                                    onClick = { onKeepBothCollision(col) },
                                    backgroundColor = c.innerControl,
                                    textColor = c.textPrimary,
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }
                }

                if (importantItems.isEmpty()) {
                    item(key = "imp_empty") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .nothingCard(cornerRadius = 22.dp)
                                .padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.EventAvailable,
                                    contentDescription = null,
                                    tint = c.textPrimary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text("No upcoming deadlines or shifts", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                            }
                            NothingPillButton(
                                text = "Back to Schedule",
                                onClick = { onSelectSubTab(CalendarSubTab.SCHEDULE) },
                                backgroundColor = c.innerControl,
                                textColor = c.textPrimary,
                                borderColor = c.border,
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 9.dp)
                            )
                        }
                    }
                } else {
                    if (todayImp.isNotEmpty()) {
                        item(key = "hdr_today") {
                            Text("TODAY", style = NothingSectionHeaderStyle, color = c.textSecondary, modifier = Modifier.padding(top = 4.dp))
                        }
                        items(todayImp, key = { "imp_${it.id}" }) { item ->
                            val senderTier = contactTierMap[BriefRepository.buildSenderKey(item.sender, item.chatKey)] ?: ContactTier.NORMAL
                            NothingImportantEventCard(
                                item = item,
                                today = today,
                                zone = zone,
                                hasCollision = item.id in collisionItemIds,
                                senderTier = senderTier,
                                canReply = item.chatKey in activeReplyKeys,
                                reminderSettings = reminderSettings,
                                onOpenDetail = { onOpenDetail(item) },
                                onOpenReply = { onOpenReply(item) },
                                onToggleRemind = { onToggleReminderMuted(item) },
                                onToggleImportant = { onToggleImportant(item) },
                                onSelectContactTier = { tier -> onSetContactTier(item.sender, item.chatKey, tier) },
                                onDone = { onDone(item) }
                            )
                        }
                    }

                    if (next7Imp.isNotEmpty()) {
                        item(key = "hdr_next7") {
                            Text("NEXT 7 DAYS", style = NothingSectionHeaderStyle, color = c.textSecondary, modifier = Modifier.padding(top = 6.dp))
                        }
                        items(next7Imp, key = { "imp_${it.id}" }) { item ->
                            val senderTier = contactTierMap[BriefRepository.buildSenderKey(item.sender, item.chatKey)] ?: ContactTier.NORMAL
                            NothingImportantEventCard(
                                item = item,
                                today = today,
                                zone = zone,
                                hasCollision = item.id in collisionItemIds,
                                senderTier = senderTier,
                                canReply = item.chatKey in activeReplyKeys,
                                reminderSettings = reminderSettings,
                                onOpenDetail = { onOpenDetail(item) },
                                onOpenReply = { onOpenReply(item) },
                                onToggleRemind = { onToggleReminderMuted(item) },
                                onToggleImportant = { onToggleImportant(item) },
                                onSelectContactTier = { tier -> onSetContactTier(item.sender, item.chatKey, tier) },
                                onDone = { onDone(item) }
                            )
                        }
                    }

                    if (laterImp.isNotEmpty()) {
                        item(key = "hdr_later") {
                            Text("LATER", style = NothingSectionHeaderStyle, color = c.textSecondary, modifier = Modifier.padding(top = 6.dp))
                        }
                        items(laterImp, key = { "imp_${it.id}" }) { item ->
                            val senderTier = contactTierMap[BriefRepository.buildSenderKey(item.sender, item.chatKey)] ?: ContactTier.NORMAL
                            NothingImportantEventCard(
                                item = item,
                                today = today,
                                zone = zone,
                                hasCollision = item.id in collisionItemIds,
                                senderTier = senderTier,
                                canReply = item.chatKey in activeReplyKeys,
                                reminderSettings = reminderSettings,
                                onOpenDetail = { onOpenDetail(item) },
                                onOpenReply = { onOpenReply(item) },
                                onToggleRemind = { onToggleReminderMuted(item) },
                                onToggleImportant = { onToggleImportant(item) },
                                onSelectContactTier = { tier -> onSetContactTier(item.sender, item.chatKey, tier) },
                                onDone = { onDone(item) }
                            )
                        }
                    }
                }

                item(key = "imp_bottom_spacer") { Spacer(Modifier.height(24.dp)) }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item(key = "rem_section_header") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "REMINDERS",
                                style = NothingSectionHeaderStyle,
                                color = c.textSecondary,
                                maxLines = 1
                            )
                            InfoHintIcon(
                                title = "REMINDERS",
                                description = "Everyday asks to bring, buy, pay, call, or pack—automatically captured from chats or added manually with local notifications."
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

                if (groupedReminders.isEmpty()) {
                    item(key = "rem_empty") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .nothingCard(cornerRadius = 22.dp)
                                .padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            horizontalAlignment = Alignment.Start
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Notifications,
                                contentDescription = null,
                                tint = c.textMuted,
                                modifier = Modifier.size(22.dp)
                            )
                            Text(
                                text = "No reminders yet",
                                style = MaterialTheme.typography.titleMedium,
                                color = c.textPrimary
                            )
                            Text(
                                text = "Personal reminders like \"Bring laptop tomorrow\" or \"Kl charger leke aana\" land here automatically.",
                                style = MaterialTheme.typography.bodySmall,
                                color = c.textSecondary
                            )
                            NothingPillButton(
                                text = "+ Add Reminder",
                                onClick = onAddReminderClick,
                                backgroundColor = c.primaryButtonBg,
                                textColor = c.primaryButtonText,
                                fontWeight = FontWeight.SemiBold,
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                            )
                        }
                    }
                } else {
                    groupedReminders.forEach { (sectionTitle, sectionItems) ->
                        item(key = "rem_hdr_$sectionTitle") {
                            Text(
                                text = sectionTitle,
                                style = NothingSectionHeaderStyle,
                                color = c.textSecondary,
                                modifier = Modifier.padding(top = 6.dp)
                            )
                        }
                        items(sectionItems, key = { "rem_${it.id}" }) { item ->
                            val senderTier = contactTierMap[BriefRepository.buildSenderKey(item.sender, item.chatKey)] ?: ContactTier.NORMAL
                            NothingImportantEventCard(
                                item = item,
                                today = today,
                                zone = zone,
                                hasCollision = item.id in collisionItemIds,
                                senderTier = senderTier,
                                canReply = item.chatKey in activeReplyKeys,
                                reminderSettings = reminderSettings,
                                onOpenDetail = { onOpenDetail(item) },
                                onOpenReply = { onOpenReply(item) },
                                onToggleRemind = { onToggleReminderMuted(item) },
                                onToggleImportant = { onToggleImportant(item) },
                                onSelectContactTier = { tier -> onSetContactTier(item.sender, item.chatKey, tier) },
                                onDone = { onDone(item) }
                            )
                        }
                    }
                }

                item(key = "rem_bottom_spacer") { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
}

@Composable
private fun NothingImportantEventCard(
    item: BriefItemEntity,
    today: LocalDate,
    zone: ZoneId,
    hasCollision: Boolean,
    senderTier: ContactTier,
    canReply: Boolean,
    reminderSettings: EventReminderSettings,
    onOpenDetail: () -> Unit,
    onOpenReply: () -> Unit,
    onToggleRemind: () -> Unit,
    onToggleImportant: () -> Unit,
    onSelectContactTier: (ContactTier) -> Unit,
    onDone: () -> Unit
) {
    val c = NothingTheme.colors
    var expanded by remember(item.id) { mutableStateOf(false) }

    val displayData = remember(
        item.id,
        item.eventStartMillis,
        item.dueAtEpoch,
        item.scheduledStartMillis,
        item.timePhrase,
        item.urgencyLabel,
        item.isGroupChat,
        item.sourceApp,
        hasCollision
    ) {
        val nowMs = System.currentTimeMillis()
        val eventMs = item.eventStartMillis ?: item.dueAtEpoch ?: item.scheduledStartMillis
        val timeText = when {
            eventMs != null -> {
                val zdt = Instant.ofEpochMilli(eventMs).atZone(zone)
                val date = zdt.toLocalDate()
                val clock = zdt.format(IMP_TIME_FMT)
                when (date) {
                    today -> "Today · $clock"
                    today.plusDays(1) -> "Tomorrow · $clock"
                    else -> zdt.format(IMP_DATE_TIME_FMT)
                }
            }
            !item.timePhrase.isNullOrBlank() -> item.timePhrase
            else -> "Time unscheduled"
        }

        val urgentBadge = when {
            hasCollision -> "OVERLAP"
            eventMs != null && eventMs in (nowMs + 1L)..(nowMs + 6L * 3_600_000L) -> {
                val minsLeft = ((eventMs - nowMs) / 60_000L).coerceAtLeast(1L)
                if (minsLeft >= 60L) "DUE IN ${(minsLeft + 30L) / 60L}H" else "DUE IN ${minsLeft}M"
            }
            !item.urgencyLabel.isNullOrBlank() -> item.urgencyLabel
            item.bucket == BriefBucket.REMINDER -> "REMINDER"
            else -> "DEADLINE"
        }

        val contextTag = when {
            item.sourceApp == "WA" -> if (item.isGroupChat) "[GROUP]" else "[DM]"
            item.sourceApp == "Instagram" -> if (item.isGroupChat) "[Instagram · GROUP]" else "[Instagram · DM]"
            else -> "[${item.sourceApp}]"
        }

        Triple(timeText, urgentBadge, contextTag)
    }

    val (timeText, urgentBadge, contextTag) = displayData
    val bellText = if (!reminderSettings.alertsEnabled || item.reminderMuted) {
        "Muted"
    } else {
        "Bell On · ${reminderSettings.formatLeadLabel()}"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .nothingCard(cornerRadius = 22.dp)
            .clickable(onClick = onOpenDetail)
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = urgentBadge,
                    style = NothingTagStyle,
                    color = c.accentRed,
                    maxLines = 1,
                    softWrap = false
                )
                if (senderTier == ContactTier.VIP) {
                    Text(
                        text = "VIP",
                        style = NothingTagStyle,
                        color = c.accentRed,
                        maxLines = 1,
                        softWrap = false
                    )
                }
                Text(
                    text = contextTag,
                    style = NothingTagStyle,
                    color = c.textMuted,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = if (item.isImportant) Icons.Filled.Star else Icons.Outlined.StarBorder,
                contentDescription = "Unpin important",
                tint = c.accentRed,
                modifier = Modifier
                    .size(20.dp)
                    .clickable(onClick = onToggleImportant)
            )
        }

        Text(
            text = item.summary,
            style = MaterialTheme.typography.titleMedium,
            color = c.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth()
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = timeText,
                style = NothingMonoNumberStyle,
                color = c.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(end = 8.dp)
            )
            Text(
                text = bellText,
                style = NothingTagStyle,
                color = if (item.reminderMuted || !reminderSettings.alertsEnabled) c.textMuted else c.textSecondary,
                maxLines = 1,
                softWrap = false
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SmallActionPill(
                icon = if (item.reminderMuted) Icons.Default.NotificationsOff else Icons.Outlined.Notifications,
                label = if (item.reminderMuted) "Unmute" else "Remind",
                onClick = onToggleRemind
            )
            if (canReply) {
                SmallActionPill(
                    icon = null,
                    label = "Reply",
                    onClick = onOpenReply
                )
            }
            SmallActionPill(
                icon = Icons.Default.Check,
                label = "Done",
                onClick = onDone
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = if (expanded) "Hide" else "View Source",
                style = NothingTagStyle,
                color = c.textMuted,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.clickable { expanded = !expanded }
            )
        }

        AnimatedVisibility(
            visible = expanded,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .nothingGroupOpacity(1f)
                    .nothingCard(cornerRadius = 14.dp, backgroundColor = c.innerControl, borderColor = c.border)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "${item.chatTitle} • ${item.sender}",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = c.textPrimary
                )
                Text(
                    text = item.originalQuote,
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textSecondary,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text("VIP / NORMAL / MUTE", style = NothingTagStyle, color = c.textMuted)
                    InfoHintIcon(
                        title = "VIP / NORMAL / MUTE",
                        description = "VIP contacts stand out and can break through Focus mode. Muted chats stay quiet in the background."
                    )
                }
                ContactTierSelectorRow(
                    currentTier = senderTier,
                    onSelectTier = onSelectContactTier
                )
            }
        }
    }
}

@Composable
private fun CalendarDayCell(
    date: LocalDate,
    isToday: Boolean,
    isSelected: Boolean,
    hasTasks: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val c = NothingTheme.colors
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .then(
                    when {
                        isSelected -> Modifier.nothingPill(backgroundColor = c.accentRed)
                        isToday -> Modifier.nothingPill(backgroundColor = c.innerControl, borderColor = c.border)
                        else -> Modifier
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = date.dayOfMonth.toString(),
                style = NothingMonoNumberStyle,
                fontWeight = if (isSelected || isToday) FontWeight.Bold else FontWeight.Medium,
                color = if (isSelected) c.onAccentRed else c.textPrimary,
                maxLines = 1,
                softWrap = false
            )
        }
        Spacer(Modifier.height(4.dp))
        Box(
            modifier = Modifier
                .size(4.dp)
                .clip(CircleShape)
                .background(
                    when {
                        isToday -> c.accentRed
                        hasTasks -> c.textSecondary
                        else -> Color.Transparent
                    }
                )
        )
    }
}

@Composable
private fun TimelineScheduleCard(
    task: BriefItemEntity,
    zone: ZoneId,
    canReply: Boolean,
    onOpenDetail: () -> Unit,
    onOpenReply: () -> Unit,
    onSetAlarm: () -> Unit,
    onAddCalendar: () -> Unit,
    onRipple15m: () -> Unit,
    onOpenSnooze: () -> Unit,
    onToggleImportant: () -> Unit,
    onDone: () -> Unit
) {
    val c = NothingTheme.colors
    var expanded by remember(task.id) { mutableStateOf(false) }
    val startStr = task.scheduledStartMillis?.let {
        Instant.ofEpochMilli(it).atZone(zone).format(CAL_TIME_FMT)
    } ?: "--:--"
    val endStr = task.scheduledEndMillis?.let {
        Instant.ofEpochMilli(it).atZone(zone).format(CAL_TIME_FMT)
    }
    val urgency = urgencyWordLabel(task, System.currentTimeMillis())

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .nothingCard(cornerRadius = 22.dp)
            .clickable(onClick = onOpenDetail)
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = if (endStr != null) "$startStr – $endStr" else (task.timePhrase ?: "${task.estimatedMinutes}m"),
                    style = NothingMonoNumberStyle,
                    fontWeight = FontWeight.SemiBold,
                    color = c.accentRed,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (urgency != null) {
                    Text(urgency, style = NothingTagStyle, color = c.accentRed, maxLines = 1)
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("[${task.sourceApp}]", style = NothingTagStyle, color = c.textMuted, maxLines = 1)
                Icon(
                    imageVector = if (task.isImportant) Icons.Filled.Star else Icons.Outlined.StarBorder,
                    contentDescription = if (task.isImportant) "Unstar" else "Mark Important",
                    tint = if (task.isImportant) c.accentRed else c.textMuted,
                    modifier = Modifier
                        .size(18.dp)
                        .clickable(onClick = onToggleImportant)
                )
            }
        }

        Text(
            text = task.summary,
            style = MaterialTheme.typography.titleMedium,
            color = c.textPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )

        if (!task.extractedLocation.isNullOrBlank()) {
            Text(
                text = "Location: ${task.extractedLocation}",
                style = MaterialTheme.typography.bodySmall,
                color = c.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SmallActionPill(icon = Icons.Default.Alarm, label = "Alarm", onClick = onSetAlarm)
            SmallActionPill(icon = Icons.Default.Event, label = "+Cal", onClick = onAddCalendar)
            SmallActionPill(icon = null, label = "+15m", onClick = onRipple15m)
            if (canReply) {
                SmallActionPill(icon = null, label = "Reply", onClick = onOpenReply)
            } else {
                SmallActionPill(icon = Icons.Default.Schedule, label = "Snooze", onClick = onOpenSnooze)
            }
            Spacer(Modifier.weight(1f))
            Box(
                modifier = Modifier
                    .nothingPill(backgroundColor = c.primaryButtonBg)
                    .clickable(onClick = onDone)
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Icon(Icons.Default.Check, contentDescription = "Done", tint = c.primaryButtonText, modifier = Modifier.size(15.dp))
            }
        }

        AnimatedVisibility(
            visible = expanded,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .nothingGroupOpacity(1f)
                    .nothingCard(cornerRadius = 14.dp, backgroundColor = c.innerControl, borderColor = c.border)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "${task.chatTitle} • ${task.sender}",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = c.textPrimary
                )
                Text(
                    text = task.originalQuote,
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textSecondary,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun SmallActionPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector?,
    label: String,
    onClick: () -> Unit
) {
    val c = NothingTheme.colors
    Row(
        modifier = Modifier
            .nothingPill(backgroundColor = c.innerControl)
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = c.textPrimary, modifier = Modifier.size(13.dp))
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = c.textPrimary,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}
