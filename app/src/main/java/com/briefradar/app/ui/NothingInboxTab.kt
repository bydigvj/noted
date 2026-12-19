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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.briefradar.app.data.db.BriefItemEntity
import com.briefradar.app.data.db.ContactTier
import com.briefradar.app.data.db.RawNotificationEntity
import com.briefradar.app.data.db.RawProcessState
import com.briefradar.app.data.repository.BriefRepository
import com.briefradar.app.flow.TaskExtractor
import com.briefradar.app.ui.theme.InfoHintIcon
import com.briefradar.app.ui.theme.NothingMonoNumberStyle
import com.briefradar.app.ui.theme.NothingPillButton
import com.briefradar.app.ui.theme.NothingSectionHeaderStyle
import com.briefradar.app.ui.theme.NothingTagStyle
import com.briefradar.app.ui.theme.NothingTheme
import com.briefradar.app.ui.theme.nothingCard
import com.briefradar.app.ui.theme.nothingGroupOpacity
import com.briefradar.app.ui.theme.nothingPill
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private enum class InboxSubTab {
    PENDING,
    RAW_FEED
}

private val RAW_FMT = DateTimeFormatter.ofPattern("HH:mm", Locale.US)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NothingInboxTab(
    inboxItems: List<BriefItemEntity>,
    rawNotifications: List<RawNotificationEntity>,
    pendingQueueCount: Int,
    isScanning: Boolean,
    contactTierMap: Map<String, ContactTier>,
    activeReplyKeys: Set<String>,
    onRefresh: () -> Unit,
    onAutoSlot: (BriefItemEntity) -> Unit,
    onAutoSlotAll: () -> Unit,
    onDone: (BriefItemEntity) -> Unit,
    onDismiss: (BriefItemEntity) -> Unit,
    onToggleImportant: (BriefItemEntity) -> Unit,
    onOpenReply: (BriefItemEntity) -> Unit,
    onSetContactTier: (sender: String, chatKey: String, tier: ContactTier) -> Unit,
    onMuteChat: (BriefItemEntity) -> Unit
) {
    val c = NothingTheme.colors
    var subTab by remember { mutableStateOf(InboxSubTab.PENDING) }

    Column(modifier = Modifier.fillMaxSize()) {
        // Monochrome 2-segment toggle
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp)
                .nothingPill(backgroundColor = c.innerControl, borderColor = c.border)
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            listOf(
                InboxSubTab.PENDING to "Pending (${inboxItems.size})",
                InboxSubTab.RAW_FEED to "Raw Feed"
            ).forEach { (tab, label) ->
                val selected = subTab == tab
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .nothingPill(backgroundColor = if (selected) c.primaryButtonBg else Color.Transparent)
                        .clickable { subTab = tab }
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

        PullToRefreshBox(
            isRefreshing = isScanning,
            onRefresh = onRefresh,
            modifier = Modifier.weight(1f)
        ) {
            when (subTab) {
                InboxSubTab.PENDING -> {
                    if (inboxItems.isEmpty()) {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(20.dp)
                        ) {
                            item(key = "inbox_empty") {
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
                                            imageVector = Icons.Outlined.Inbox,
                                            contentDescription = null,
                                            tint = c.textPrimary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Text("ALL CAUGHT UP", style = NothingSectionHeaderStyle, color = c.textSecondary)
                                    }
                                    Text("No pending messages to review", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                                    NothingPillButton(
                                        text = if (pendingQueueCount > 0) "Process $pendingQueueCount Now" else "View Raw Feed",
                                        onClick = { if (pendingQueueCount > 0) onRefresh() else subTab = InboxSubTab.RAW_FEED },
                                        enabled = !isScanning,
                                        backgroundColor = c.innerControl,
                                        textColor = c.textPrimary,
                                        borderColor = c.border,
                                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 9.dp)
                                    )
                                }
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            item(key = "inbox_controls") {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "SWIPE → DONE · SWIPE ← DISMISS",
                                        style = NothingTagStyle,
                                        color = c.textMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = "Slot All",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = c.accentRed,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.clickable { onAutoSlotAll() }
                                    )
                                }
                            }

                            items(inboxItems, key = { it.id }) { item ->
                                val dismissState = rememberSwipeToDismissBoxState()
                                LaunchedEffect(dismissState.currentValue) {
                                    when (dismissState.currentValue) {
                                        SwipeToDismissBoxValue.StartToEnd -> onDone(item)
                                        SwipeToDismissBoxValue.EndToStart -> onDismiss(item)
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
                                    val senderKey = BriefRepository.buildSenderKey(item.sender, item.chatKey)
                                    val senderTier = contactTierMap[senderKey] ?: ContactTier.NORMAL
                                    val canReply = item.chatKey in activeReplyKeys
                                    NothingInboxItemCard(
                                        item = item,
                                        senderTier = senderTier,
                                        canReply = canReply,
                                        onSlot = { onAutoSlot(item) },
                                        onDismiss = { onDismiss(item) },
                                        onToggleImportant = { onToggleImportant(item) },
                                        onOpenReply = { onOpenReply(item) },
                                        onSelectContactTier = { tier -> onSetContactTier(item.sender, item.chatKey, tier) },
                                        onMuteChat = { onMuteChat(item) }
                                    )
                                }
                            }

                            item(key = "inbox_bottom_spacer") { Spacer(Modifier.height(24.dp)) }
                        }
                    }
                }

                InboxSubTab.RAW_FEED -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (rawNotifications.isEmpty()) {
                            item(key = "raw_empty") {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .nothingCard(cornerRadius = 22.dp)
                                        .padding(18.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text("No raw notifications captured yet", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                                    Text("Pull down to refresh once WhatsApp, Instagram, Gmail or Outlook alerts arrive.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                                }
                            }
                        } else {
                            items(rawNotifications, key = { "raw_${it.id}" }) { raw ->
                                val timeStr = Instant.ofEpochMilli(raw.postedAt).atZone(ZoneId.systemDefault()).format(RAW_FMT)
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .nothingCard(cornerRadius = 18.dp)
                                        .padding(18.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "[${TaskExtractor.shortSourceApp(raw.packageName)}] ${raw.chatTitle} • ${raw.sender}",
                                            style = NothingTagStyle,
                                            color = c.textSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier
                                                .weight(1f)
                                                .padding(end = 8.dp)
                                        )
                                        val diagnosticTag = when (raw.processState) {
                                            RawProcessState.DROPPED_STAGE0,
                                            RawProcessState.DROPPED_STAGE1,
                                            RawProcessState.DROPPED_NOISE -> "DROPPED_NOISE"
                                            RawProcessState.PROCESSED -> "EXTRACTED_RULE"
                                            RawProcessState.LLM_IGNORED,
                                            RawProcessState.EXTRACTED_LLM,
                                            RawProcessState.LLM_GROUNDED_FIX,
                                            RawProcessState.EXTRACTED_RULE,
                                            RawProcessState.PENDING,
                                            RawProcessState.RETRACTED -> raw.processState.name
                                        }
                                        val stColor = when (raw.processState) {
                                            RawProcessState.RETRACTED,
                                            RawProcessState.LLM_GROUNDED_FIX -> c.accentRed
                                            RawProcessState.EXTRACTED_LLM,
                                            RawProcessState.EXTRACTED_RULE,
                                            RawProcessState.PROCESSED -> c.textPrimary
                                            else -> c.textMuted
                                        }
                                        Text(
                                            text = "$timeStr · $diagnosticTag",
                                            style = NothingTagStyle,
                                            color = stColor,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                    Text(
                                        text = raw.text,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = c.textPrimary,
                                        maxLines = 4,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                        item(key = "raw_bottom_spacer") { Spacer(Modifier.height(24.dp)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun NothingInboxItemCard(
    item: BriefItemEntity,
    senderTier: ContactTier,
    canReply: Boolean,
    onSlot: () -> Unit,
    onDismiss: () -> Unit,
    onToggleImportant: () -> Unit,
    onOpenReply: () -> Unit,
    onSelectContactTier: (ContactTier) -> Unit,
    onMuteChat: () -> Unit
) {
    val c = NothingTheme.colors
    var expanded by remember(item.id) { mutableStateOf(false) }
    val urgency = urgencyWordLabel(item, System.currentTimeMillis())

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .nothingCard(cornerRadius = 22.dp)
            .clickable { expanded = !expanded }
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
                Text("[${item.sourceApp}]", style = NothingTagStyle, color = c.textSecondary, maxLines = 1)
                if (senderTier == ContactTier.VIP) {
                    Text("VIP", style = NothingTagStyle, color = c.accentRed, maxLines = 1)
                }
                if (urgency != null) {
                    Text(urgency, style = NothingTagStyle, color = c.accentRed, maxLines = 1)
                }
                if (item.relatedCount > 1) {
                    Text("${item.relatedCount} MSGS", style = NothingTagStyle, color = c.accentRed, maxLines = 1)
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!item.timePhrase.isNullOrBlank()) {
                    Text(
                        text = item.timePhrase,
                        style = NothingMonoNumberStyle,
                        color = c.textSecondary,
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
                        .clickable { onToggleImportant() }
                )
            }
        }

        Text(
            text = item.summary,
            style = MaterialTheme.typography.titleMedium,
            color = c.textPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth()
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            NothingPillButton(
                text = "Slot",
                onClick = onSlot,
                backgroundColor = c.primaryButtonBg,
                textColor = c.primaryButtonText,
                fontWeight = FontWeight.SemiBold,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
            )
            if (canReply) {
                NothingPillButton(
                    text = "Reply",
                    onClick = onOpenReply,
                    backgroundColor = c.innerControl,
                    textColor = c.textPrimary,
                    borderColor = c.border,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                )
            }
            NothingPillButton(
                text = "Dismiss",
                onClick = onDismiss,
                backgroundColor = c.innerControl,
                textColor = c.textSecondary,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = if (expanded) "Hide" else "View Source",
                style = NothingTagStyle,
                color = c.textMuted,
                maxLines = 1,
                softWrap = false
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
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "${item.chatTitle} • ${item.sender}",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = c.textPrimary,
                    modifier = Modifier.fillMaxWidth()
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
                Text(
                    text = "MUTE ${item.chatTitle.uppercase()}",
                    style = NothingTagStyle,
                    color = c.accentRed,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onMuteChat)
                )
            }
        }
    }
}
