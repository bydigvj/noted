package com.briefradar.app.nlp

import com.briefradar.app.data.db.RawNotificationEntity
import com.briefradar.app.flow.TaskExtractor

data class MessageBurst(
    val burstId: String,
    val packageName: String,
    val chatKey: String,
    val chatTitle: String,
    val isGroup: Boolean,
    val messages: List<RawNotificationEntity>,
    val latestPostedAt: Long
) {
    fun combinedTranscript(): String = messages.joinToString("\n") { "- ${it.sender}: ${it.text}" }
    fun primarySender(): String = messages.last().sender
    fun rawIds(): List<Long> = messages.map { it.id }
}

/**
 * Buffers only true fragmented follow-ups (incomplete <40-char opener or same-topic follow-up
 * within 45s) so distinct tasks, notices, or noise sent back-to-back stay separate.
 */
object BurstGrouper {

    private const val FRAGMENT_WINDOW_MS = 45_000L
    private const val MAX_BURST_MESSAGES = 4

    fun group(items: List<RawNotificationEntity>): List<MessageBurst> {
        if (items.isEmpty()) return emptyList()

        val sortedByChat = items.groupBy { it.chatKey }
        val bursts = mutableListOf<MessageBurst>()

        for ((chatKey, chatItems) in sortedByChat) {
            val ordered = chatItems.sortedBy { it.postedAt }
            var current = mutableListOf<RawNotificationEntity>()

            for (item in ordered) {
                val prev = current.lastOrNull()
                val sameFragmentWindow = prev != null &&
                    (item.postedAt - prev.postedAt) <= FRAGMENT_WINDOW_MS &&
                    current.size < MAX_BURST_MESSAGES &&
                    !Stage1Scorer.isObviousNoise(prev.text) &&
                    !Stage1Scorer.isObviousNoise(item.text) &&
                    (isIncompleteFragment(prev.text) || TaskExtractor.shouldMergeThread(
                        newText = item.text,
                        existingHeadline = prev.text,
                        existingRaw = prev.text,
                        existingUpdatedAtMs = prev.postedAt,
                        newTimestampMs = item.postedAt
                    ))

                if (prev == null || sameFragmentWindow) {
                    current.add(item)
                } else {
                    bursts += toBurst(chatKey, current)
                    current = mutableListOf(item)
                }
            }
            if (current.isNotEmpty()) {
                bursts += toBurst(chatKey, current)
            }
        }

        return bursts.sortedBy { it.latestPostedAt }
    }

    private fun isIncompleteFragment(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.length > 16) return false
        val last = trimmed.lastOrNull() ?: return false
        if (last in setOf('.', '!', '?')) return false
        val sig = TaskExtractor.analyzeHinglishSignals(trimmed)
        return !sig.hasWorkNoun && !sig.hasTimeToken && !trimmed.any { it.isDigit() }
    }

    private fun toBurst(chatKey: String, msgs: List<RawNotificationEntity>): MessageBurst {
        val last = msgs.last()
        return MessageBurst(
            burstId = "${chatKey}_${last.postedAt}",
            packageName = last.packageName,
            chatKey = chatKey,
            chatTitle = last.chatTitle,
            isGroup = last.isGroup,
            messages = msgs,
            latestPostedAt = last.postedAt
        )
    }
}
