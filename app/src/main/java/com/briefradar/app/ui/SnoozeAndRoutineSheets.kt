package com.briefradar.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.briefradar.app.data.db.BriefBucket
import com.briefradar.app.data.db.BriefItemEntity
import com.briefradar.app.data.db.ContactTier
import com.briefradar.app.flow.TaskExtractor
import com.briefradar.app.ui.theme.InfoHintIcon
import com.briefradar.app.ui.theme.NothingMonoNumberStyle
import com.briefradar.app.ui.theme.NothingPillButton
import com.briefradar.app.ui.theme.NothingSectionHeaderStyle
import com.briefradar.app.ui.theme.NothingTagStyle
import com.briefradar.app.ui.theme.NothingTheme
import com.briefradar.app.ui.theme.nothingCard
import com.briefradar.app.ui.theme.nothingPill
import com.briefradar.app.ui.theme.nothingTextFieldColors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SnoozeBottomSheet(
    item: BriefItemEntity,
    onDismiss: () -> Unit,
    onTonight8Pm: () -> Unit,
    onTomorrow8Am: () -> Unit,
    onPlus2Hours: () -> Unit
) {
    val c = NothingTheme.colors
    val shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = c.card,
        shape = shape
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("SMART SNOOZE", style = NothingSectionHeaderStyle, color = c.textSecondary)
            Text(item.summary, style = MaterialTheme.typography.titleMedium, color = c.textPrimary)

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NothingPillButton(
                    text = "Tonight 8 PM",
                    onClick = { onTonight8Pm(); onDismiss() },
                    modifier = Modifier.weight(1f),
                    backgroundColor = c.primaryButtonBg,
                    textColor = c.primaryButtonText,
                    fontWeight = FontWeight.SemiBold,
                    contentPadding = PaddingValues(vertical = 11.dp)
                )
                NothingPillButton(
                    text = "Tomorrow 8 AM",
                    onClick = { onTomorrow8Am(); onDismiss() },
                    modifier = Modifier.weight(1f),
                    borderColor = c.border,
                    contentPadding = PaddingValues(vertical = 11.dp)
                )
            }

            NothingPillButton(
                text = "+2 Hours",
                onClick = { onPlus2Hours(); onDismiss() },
                modifier = Modifier.fillMaxWidth(),
                borderColor = c.border,
                contentPadding = PaddingValues(vertical = 11.dp)
            )

            Spacer(Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddTaskBottomSheet(
    initialBucket: BriefBucket = BriefBucket.DEADLINE,
    onDismiss: () -> Unit,
    onAddManualTask: (title: String, bucket: BriefBucket, timeHint: String?, location: String?, minutes: Int) -> Unit
) {
    val c = NothingTheme.colors
    var taskTitle by remember { mutableStateOf("") }
    var selectedBucket by remember(initialBucket) { mutableStateOf(initialBucket) }
    var timeHint by remember { mutableStateOf("") }
    var locationHint by remember { mutableStateOf("") }
    var durationMin by remember(initialBucket) {
        mutableIntStateOf(
            when (initialBucket) {
                BriefBucket.PLAN_DECISION -> 45
                BriefBucket.REMINDER -> 15
                else -> 30
            }
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = c.card,
        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = if (selectedBucket == BriefBucket.REMINDER) "NEW REMINDER" else "NEW FLOW TASK",
                style = NothingSectionHeaderStyle,
                color = c.textSecondary
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .nothingPill(backgroundColor = c.innerControl, borderColor = c.border)
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                listOf(
                    BriefBucket.DEADLINE to "Deadline",
                    BriefBucket.ASSIGNED to "Assigned",
                    BriefBucket.PLAN_DECISION to "Plan",
                    BriefBucket.REMINDER to "Reminder"
                ).forEach { (bucket, label) ->
                    val selected = selectedBucket == bucket
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .nothingPill(backgroundColor = if (selected) c.primaryButtonBg else Color.Transparent)
                            .clickable {
                                selectedBucket = bucket
                                durationMin = when (bucket) {
                                    BriefBucket.PLAN_DECISION -> 45
                                    BriefBucket.REMINDER -> 15
                                    else -> 30
                                }
                            }
                            .padding(vertical = 8.dp),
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

            OutlinedTextField(
                value = taskTitle,
                onValueChange = { taskTitle = it },
                label = { Text("Task headline (e.g. Submit OS Lab 4)") },
                singleLine = true,
                colors = nothingTextFieldColors(),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = timeHint,
                onValueChange = { timeHint = it },
                label = { Text("Time / Date (e.g. kal 10 am, Today 8pm)") },
                singleLine = true,
                colors = nothingTextFieldColors(),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = locationHint,
                onValueChange = { locationHint = it },
                label = { Text("Location (optional, e.g. Room 402)") },
                singleLine = true,
                colors = nothingTextFieldColors(),
                modifier = Modifier.fillMaxWidth()
            )

            val enabled = taskTitle.isNotBlank()
            NothingPillButton(
                text = "Save Task",
                onClick = {
                    onAddManualTask(taskTitle, selectedBucket, timeHint.ifBlank { null }, locationHint.ifBlank { null }, durationMin)
                    onDismiss()
                },
                enabled = enabled,
                modifier = Modifier.fillMaxWidth(),
                backgroundColor = if (enabled) c.primaryButtonBg else c.innerControl,
                textColor = if (enabled) c.primaryButtonText else c.textMuted,
                fontWeight = FontWeight.SemiBold,
                contentPadding = PaddingValues(vertical = 12.dp)
            )

            Spacer(Modifier.height(18.dp))
        }
    }
}

private val DETAIL_TIME_FMT = DateTimeFormatter.ofPattern("EEE, dd MMM · h:mm a", Locale.US)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskDetailBottomSheet(
    item: BriefItemEntity,
    currentTier: ContactTier,
    canReply: Boolean,
    onDismiss: () -> Unit,
    onStartFocus: () -> Unit,
    onDone: () -> Unit,
    onSnooze: () -> Unit,
    onSetAlarm: () -> Unit,
    onAddCalendar: () -> Unit,
    onOpenReply: () -> Unit,
    onToggleImportant: () -> Unit,
    onSetContactTier: (ContactTier) -> Unit
) {
    val c = NothingTheme.colors
    val uriHandler = LocalUriHandler.current
    val extractedUrl = remember(item.originalQuote) {
        TaskExtractor.extractFirstUrl(item.originalQuote)
    }
    val urlLabel = remember(extractedUrl) {
        when {
            extractedUrl == null -> null
            extractedUrl.contains("meet.google.com", ignoreCase = true) ||
                extractedUrl.contains("zoom.us", ignoreCase = true) ||
                extractedUrl.contains("teams.microsoft.com", ignoreCase = true) -> "Join Meet"
            else -> "Open Link"
        }
    }
    val capturedLabel = remember(item.createdAt) {
        Instant.ofEpochMilli(item.createdAt).atZone(ZoneId.systemDefault()).format(DETAIL_TIME_FMT)
    }
    val channelTag = "[${item.sourceApp} · ${if (item.isGroupChat) "GROUP" else "DM"}]"
    val sourceMeta = buildString {
        append(item.sender)
        if (item.isGroupChat && item.chatTitle.isNotBlank() && item.chatTitle != item.sender) {
            append(" in ${item.chatTitle}")
        }
        append(" · Captured $capturedLabel")
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = c.card,
        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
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
                    Text(channelTag, style = NothingTagStyle, color = c.textSecondary, maxLines = 1)
                    if (!item.urgencyLabel.isNullOrBlank()) {
                        Text(item.urgencyLabel, style = NothingTagStyle, color = c.accentRed, maxLines = 1)
                    }
                }
                Icon(
                    imageVector = if (item.isImportant) Icons.Filled.Star else Icons.Outlined.StarBorder,
                    contentDescription = if (item.isImportant) "Unstar" else "Mark Important",
                    tint = if (item.isImportant) c.accentRed else c.textMuted,
                    modifier = Modifier
                        .size(22.dp)
                        .clickable { onToggleImportant() }
                )
            }

            Text(
                text = item.summary,
                style = MaterialTheme.typography.titleMedium,
                color = c.textPrimary
            )

            val metaDetails = listOfNotNull(
                item.timePhrase?.takeIf { it.isNotBlank() },
                item.extractedLocation?.takeIf { it.isNotBlank() }
            ).joinToString(" · ")
            if (metaDetails.isNotBlank()) {
                Text(
                    text = metaDetails,
                    style = NothingMonoNumberStyle,
                    color = c.accentRed
                )
            }

            Text(
                text = sourceMeta,
                style = MaterialTheme.typography.bodySmall,
                color = c.textSecondary
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .nothingCard(cornerRadius = 16.dp, backgroundColor = c.innerControl, borderColor = c.border)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text("SOURCE MESSAGE", style = NothingSectionHeaderStyle, color = c.textSecondary)
                Text(
                    text = item.originalQuote.ifBlank { item.summary },
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textPrimary
                )
                if (extractedUrl != null && urlLabel != null) {
                    NothingPillButton(
                        text = urlLabel,
                        onClick = { runCatching { uriHandler.openUri(extractedUrl) } },
                        backgroundColor = c.primaryButtonBg,
                        textColor = c.primaryButtonText,
                        fontWeight = FontWeight.SemiBold,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text("VIP / NORMAL / MUTE", style = NothingSectionHeaderStyle, color = c.textSecondary)
                    InfoHintIcon(
                        title = "VIP / NORMAL / MUTE",
                        description = "VIP contacts stand out and can break through Focus mode. Muted chats stay quiet in the background."
                    )
                }
                ContactTierSelectorRow(
                    currentTier = currentTier,
                    onSelectTier = onSetContactTier
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                NothingPillButton(
                    text = "Start Flow",
                    onClick = {
                        onStartFocus()
                        onDismiss()
                    },
                    modifier = Modifier.weight(1f),
                    backgroundColor = c.primaryButtonBg,
                    textColor = c.primaryButtonText,
                    fontWeight = FontWeight.SemiBold,
                    contentPadding = PaddingValues(vertical = 10.dp)
                )
                if (canReply) {
                    NothingPillButton(
                        text = "Reply",
                        onClick = {
                            onDismiss()
                            onOpenReply()
                        },
                        backgroundColor = c.accentRed,
                        textColor = c.onAccentRed,
                        fontWeight = FontWeight.SemiBold,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
                    )
                }
                NothingPillButton(
                    text = "Done",
                    onClick = {
                        onDone()
                        onDismiss()
                    },
                    backgroundColor = c.innerControl,
                    textColor = c.textPrimary,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                NothingPillButton(
                    text = "Set Alarm",
                    onClick = onSetAlarm,
                    modifier = Modifier.weight(1f),
                    backgroundColor = c.innerControl,
                    textColor = c.textPrimary,
                    contentPadding = PaddingValues(vertical = 9.dp)
                )
                NothingPillButton(
                    text = "+ Calendar",
                    onClick = onAddCalendar,
                    modifier = Modifier.weight(1f),
                    backgroundColor = c.innerControl,
                    textColor = c.textPrimary,
                    contentPadding = PaddingValues(vertical = 9.dp)
                )
                NothingPillButton(
                    text = "Snooze",
                    onClick = {
                        onDismiss()
                        onSnooze()
                    },
                    modifier = Modifier.weight(1f),
                    backgroundColor = c.innerControl,
                    textColor = c.textPrimary,
                    contentPadding = PaddingValues(vertical = 9.dp)
                )
            }

            Spacer(Modifier.height(18.dp))
        }
    }
}
