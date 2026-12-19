package com.briefradar.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.briefradar.app.assistant.MemorySourceSnippet
import com.briefradar.app.data.db.BriefItemEntity
import com.briefradar.app.data.db.ContactTier
import com.briefradar.app.ui.theme.NothingMonoNumberStyle
import com.briefradar.app.ui.theme.NothingPillButton
import com.briefradar.app.ui.theme.NothingSectionHeaderStyle
import com.briefradar.app.ui.theme.NothingTagStyle
import com.briefradar.app.ui.theme.NothingTheme
import com.briefradar.app.ui.theme.nothingCard
import com.briefradar.app.ui.theme.nothingPill
import com.briefradar.app.ui.theme.nothingTextFieldColors

data class PendingAssistantDraft(
    val conversationKey: String,
    val recipientName: String,
    val draft1: String,
    val draft2: String,
    val canDirectReply: Boolean
)

data class AssistantUiState(
    val isProcessing: Boolean = false,
    val isListening: Boolean = false,
    val lastQuery: String = "",
    val replyText: String = "",
    val sources: List<MemorySourceSnippet> = emptyList(),
    val pendingDraft: PendingAssistantDraft? = null
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AssistantCommandSheet(
    state: AssistantUiState,
    initialCommand: String,
    onDismiss: () -> Unit,
    onSubmitCommand: (String) -> Unit,
    onMicClick: () -> Unit,
    onConfirmSendDraft: (conversationKey: String, text: String) -> Unit,
    onClearPendingDraft: () -> Unit
) {
    val c = NothingTheme.colors
    var inputText by remember(initialCommand) { mutableStateOf(initialCommand) }
    var draftEdit by remember(state.pendingDraft) {
        mutableStateOf(state.pendingDraft?.draft1.orEmpty())
    }
    var expandedSourceId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(state.lastQuery, state.isListening) {
        if (!state.isListening && state.lastQuery.isNotBlank() && inputText.isBlank()) {
            inputText = state.lastQuery
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = c.card,
        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("ASSISTANT RADAR", style = NothingSectionHeaderStyle, color = c.textSecondary)
                if (state.isListening) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(c.accentRed)
                        )
                        Text("LISTENING", style = NothingTagStyle, color = c.accentRed, maxLines = 1)
                    }
                } else if (state.isProcessing) {
                    Text("THINKING", style = NothingTagStyle, color = c.accentRed, maxLines = 1)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    placeholder = { Text("Ask memory, set alarm, focus 45m, reply...") },
                    singleLine = true,
                    colors = nothingTextFieldColors(),
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .nothingPill(
                            backgroundColor = if (state.isListening) c.accentRed else c.innerControl,
                            borderColor = if (state.isListening) c.accentRed else c.border
                        )
                        .clickable { onMicClick() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Mic,
                        contentDescription = "Voice Command",
                        tint = if (state.isListening) c.onAccentRed else c.textPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .nothingPill(backgroundColor = c.primaryButtonBg)
                        .clickable(enabled = inputText.isNotBlank() && !state.isProcessing) {
                            onSubmitCommand(inputText)
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = "Run",
                        tint = c.primaryButtonText,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            // Quick example suggestions when idle
            if (state.replyText.isBlank() && !state.isProcessing && state.pendingDraft == null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        "Tomorrow lab?" to "What did ma'am say about tomorrow's lab?",
                        "Focus 45m" to "Start 45 min focus",
                        "9:30 AM alarm" to "Set alarm for 9:30 AM"
                    ).forEach { (chipLabel, cmd) ->
                        NothingPillButton(
                            text = chipLabel,
                            onClick = {
                                inputText = cmd
                                onSubmitCommand(cmd)
                            },
                            modifier = Modifier.weight(1f),
                            backgroundColor = c.innerControl,
                            textColor = c.textPrimary,
                            borderColor = c.border,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                        )
                    }
                }
            }

            if (state.replyText.isNotBlank()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .nothingCard(cornerRadius = 16.dp, backgroundColor = c.innerControl, borderColor = c.border)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = state.replyText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = c.textPrimary,
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (state.sources.isNotEmpty()) {
                        Text("SOURCES", style = NothingSectionHeaderStyle, color = c.textMuted)
                        state.sources.forEach { src ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .nothingCard(cornerRadius = 12.dp, backgroundColor = c.card, borderColor = c.border)
                                    .clickable {
                                        expandedSourceId = if (expandedSourceId == src.id) null else src.id
                                    }
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${src.sender} · ${src.chatTitle}",
                                        style = NothingTagStyle,
                                        color = c.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f).padding(end = 6.dp)
                                    )
                                    Text(
                                        text = "View Source",
                                        style = NothingTagStyle,
                                        color = c.accentRed,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                                Text(
                                    text = src.timeLabel,
                                    style = NothingMonoNumberStyle,
                                    color = c.textMuted,
                                    maxLines = 1
                                )
                                AnimatedVisibility(visible = expandedSourceId == src.id) {
                                    Text(
                                        text = src.text,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = c.textSecondary,
                                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // External Action Confirmation Bar for Draft Reply
            state.pendingDraft?.let { pending ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .nothingCard(cornerRadius = 16.dp, backgroundColor = c.innerControl, borderColor = c.accentRed)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "CONFIRM REPLY · ${pending.recipientName.uppercase()}",
                        style = NothingSectionHeaderStyle,
                        color = c.accentRed
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        NothingPillButton(
                            text = "Draft 1",
                            onClick = { draftEdit = pending.draft1 },
                            modifier = Modifier.weight(1f),
                            backgroundColor = c.card,
                            textColor = c.textPrimary,
                            borderColor = c.border,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                        )
                        NothingPillButton(
                            text = "Draft 2",
                            onClick = { draftEdit = pending.draft2 },
                            modifier = Modifier.weight(1f),
                            backgroundColor = c.card,
                            textColor = c.textPrimary,
                            borderColor = c.border,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                        )
                    }
                    OutlinedTextField(
                        value = draftEdit,
                        onValueChange = { draftEdit = it },
                        minLines = 2,
                        maxLines = 4,
                        colors = nothingTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        NothingPillButton(
                            text = if (pending.canDirectReply) "Confirm & Send" else "Session Expired",
                            onClick = { onConfirmSendDraft(pending.conversationKey, draftEdit) },
                            enabled = pending.canDirectReply && draftEdit.isNotBlank(),
                            modifier = Modifier.weight(1f),
                            backgroundColor = c.primaryButtonBg,
                            textColor = c.primaryButtonText,
                            fontWeight = FontWeight.SemiBold,
                            contentPadding = PaddingValues(vertical = 10.dp)
                        )
                        NothingPillButton(
                            text = "Cancel",
                            onClick = onClearPendingDraft,
                            backgroundColor = c.card,
                            textColor = c.textSecondary,
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickReplyBottomSheet(
    item: BriefItemEntity,
    drafts: Pair<String, String>?,
    isLoadingDrafts: Boolean,
    onDismiss: () -> Unit,
    onSendReply: (String) -> Unit
) {
    val c = NothingTheme.colors
    val haptics = LocalHapticFeedback.current
    var replyText by remember(item.id) { mutableStateOf("") }
    var lastSentMs by remember { mutableStateOf(0L) }

    LaunchedEffect(drafts) {
        if (replyText.isBlank() && drafts != null) {
            replyText = drafts.first
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = c.card,
        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "REPLY · ${item.sender.uppercase()}",
                    style = NothingSectionHeaderStyle,
                    color = c.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (isLoadingDrafts) {
                    Text("DRAFTING", style = NothingTagStyle, color = c.accentRed, maxLines = 1)
                }
            }

            Text(
                text = item.originalQuote.take(160),
                style = MaterialTheme.typography.bodySmall,
                color = c.textSecondary,
                modifier = Modifier
                    .fillMaxWidth()
                    .nothingCard(cornerRadius = 14.dp, backgroundColor = c.innerControl, borderColor = c.border)
                    .padding(12.dp)
            )

            drafts?.let { (d1, d2) ->
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Quick Confirm" to d1, "Ask / Defer" to d2).forEach { (label, draft) ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .nothingCard(cornerRadius = 14.dp, backgroundColor = c.innerControl, borderColor = c.border)
                                .clickable { replyText = draft }
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(label.uppercase(), style = NothingTagStyle, color = c.accentRed, maxLines = 1)
                            Text(draft, style = MaterialTheme.typography.bodySmall, color = c.textPrimary)
                        }
                    }
                }
            }

            OutlinedTextField(
                value = replyText,
                onValueChange = { replyText = it },
                placeholder = { Text("Type or tap a draft above...") },
                minLines = 2,
                maxLines = 4,
                colors = nothingTextFieldColors(),
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                NothingPillButton(
                    text = "Send",
                    onClick = {
                        val now = System.currentTimeMillis()
                        if (now - lastSentMs >= 600L) {
                            lastSentMs = now
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onSendReply(replyText)
                            onDismiss()
                        }
                    },
                    enabled = replyText.isNotBlank(),
                    modifier = Modifier.weight(1f),
                    backgroundColor = c.primaryButtonBg,
                    textColor = c.primaryButtonText,
                    fontWeight = FontWeight.SemiBold,
                    contentPadding = PaddingValues(vertical = 11.dp)
                )
                NothingPillButton(
                    text = "Cancel",
                    onClick = onDismiss,
                    backgroundColor = c.innerControl,
                    textColor = c.textSecondary,
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 11.dp)
                )
            }

            Spacer(Modifier.height(18.dp))
        }
    }
}

@Composable
fun ContactTierSelectorRow(
    currentTier: ContactTier,
    onSelectTier: (ContactTier) -> Unit
) {
    val c = NothingTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        listOf(
            ContactTier.VIP to "VIP",
            ContactTier.NORMAL to "Normal",
            ContactTier.LOW_PRIORITY to "Mute"
        ).forEach { (tier, label) ->
            val selected = currentTier == tier
            NothingPillButton(
                text = label,
                onClick = { onSelectTier(tier) },
                modifier = Modifier.weight(1f),
                backgroundColor = when {
                    selected && tier == ContactTier.VIP -> c.accentRed
                    selected -> c.primaryButtonBg
                    else -> c.card
                },
                textColor = when {
                    selected && tier == ContactTier.VIP -> c.onAccentRed
                    selected -> c.primaryButtonText
                    else -> c.textSecondary
                },
                borderColor = if (selected) null else c.border,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 7.dp)
            )
        }
    }
}
