package com.briefradar.app.capture

import android.app.Notification
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import java.security.MessageDigest

data class RawStyleMessage(
    val sender: String,
    val text: String,
    val timestampMs: Long
)

data class NotificationPayload(
    val sbnKey: String,
    val packageName: String,
    val flags: Int,
    val postTimeMs: Long,
    val title: String?,
    val text: String?,
    val bigText: String?,
    val conversationTitle: String?,
    val messagingMessages: List<RawStyleMessage>,
    val inboxLines: List<String>,
    val isGroupConversationHint: Boolean = false,
    val hasMessagingStyle: Boolean = messagingMessages.isNotEmpty(),
    val hasRemoteInput: Boolean = false,
    val notificationCategory: String? = null,
    val channelId: String? = null
)

data class ExtractedMessage(
    val dedupKey: String,
    val contentHash: String,
    val normalizedBody: String,
    val sbnKey: String,
    val packageName: String,
    val chatKey: String,
    val chatTitle: String,
    val sender: String,
    val text: String,
    val isGroup: Boolean,
    val postedAtMs: Long,
    val isDeletionNotice: Boolean
)

/**
 * Pure Kotlin + thin Android adapter for decomposing WhatsApp MessagingStyle
 * (messages + historicMessages), InboxStyle EXTRA_TEXT_LINES, EXTRA_BIG_TEXT,
 * and EXTRA_TEXT while filtering FLAG_GROUP_SUMMARY and handling deletions.
 */
object NotificationExtractor {

    private val DELETION_MARKERS = setOf(
        "this message was deleted",
        "you deleted this message",
        "this message was deleted.",
        "you deleted this message."
    )

    private val WHATSAPP_SUMMARY_PATTERN = Regex(
        """^\d+\s+(new\s+)?messages?\s+(from|across)\s+\d+\s+chats?""",
        RegexOption.IGNORE_CASE
    )

    private val PLACEHOLDER_TEXT_PATTERN = Regex(
        """^(?:(?:\d+\s+)?new\s+messages?|checking\s+for\s+(?:new\s+)?messages?\.{0,3}|tap\s+(?:to|here\s+to)\s+(?:view|open|read).*|you\s+have\s+(?:\d+\s+)?(?:new|unread)\s+messages?)$""",
        RegexOption.IGNORE_CASE
    )

    private val TRAILING_COUNTER_RX = Regex("""\s*\(\d+\s+messages?\)$""", RegexOption.IGNORE_CASE)
    private val SENDER_PREFIX_RX = Regex("""^(?:~\s*)?[^:\n]{1,40}:\s*""")

    fun normalizeChatTitle(rawTitle: String): String =
        rawTitle.replace(TRAILING_COUNTER_RX, "").trim().replace(Regex("""\s+"""), " ")

    fun normalizeBody(rawBody: String): String =
        rawBody.trim()
            .replace(SENDER_PREFIX_RX, "")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .lowercase()

    fun isPlaceholderText(text: String?): Boolean {
        val trimmed = text?.trim().orEmpty()
        return trimmed.isEmpty() || PLACEHOLDER_TEXT_PATTERN.matches(trimmed) || WHATSAPP_SUMMARY_PATTERN.containsMatchIn(trimmed)
    }

    fun isIgnoredStatusNotification(flags: Int, text: String?): Boolean {
        if ((flags and Notification.FLAG_GROUP_SUMMARY) != 0) return true
        if ((flags and Notification.FLAG_ONGOING_EVENT) != 0) return true
        return isPlaceholderText(text)
    }

    fun fromStatusBarNotification(sbn: StatusBarNotification): NotificationPayload {
        val notification = sbn.notification
        val extras = notification.extras

        val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notification)
        // Extract ONLY the latest real message so stacked notifications never re-concat entire history.
        val latestStyleMessage = style?.messages?.lastOrNull() ?: style?.historicMessages?.lastOrNull()
        val rawDefaultTitle = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim()
        val defaultTitle = rawDefaultTitle?.let { normalizeChatTitle(it) }

        val styleMessages = if (latestStyleMessage != null) {
            val txt = latestStyleMessage.text?.toString()?.trim()
            if (!txt.isNullOrEmpty()) {
                val senderName = latestStyleMessage.person?.name?.toString()?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?: defaultTitle
                    ?: "Unknown"
                val ts = if (latestStyleMessage.timestamp > 0L) latestStyleMessage.timestamp else sbn.postTime
                listOf(RawStyleMessage(sender = senderName, text = txt, timestampMs = ts))
            } else {
                emptyList()
            }
        } else {
            emptyList()
        }

        val inboxLines = if (styleMessages.isEmpty()) {
            extras?.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
                ?.mapNotNull { it?.toString()?.trim()?.takeIf { line -> line.isNotEmpty() } }
                .orEmpty()
        } else {
            emptyList()
        }

        val rawConvTitle = style?.conversationTitle?.toString()?.trim()
            ?: extras?.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()?.trim()
        val convTitle = rawConvTitle?.let { normalizeChatTitle(it) }?.takeIf { it.isNotBlank() }

        val distinctSenders = style?.messages.orEmpty()
            .mapNotNull { it.person?.name?.toString()?.trim()?.takeIf { n -> n.isNotEmpty() } }
            .distinct()
        val hasMultipleSenders = distinctSenders.size > 1

        val isGroupExtra = extras?.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false) == true
        // Do NOT treat EXTRA_CONVERSATION_TITLE alone as a group chat: Android & WhatsApp set it on 1-on-1 DMs too.
        val isGroupHint = isGroupExtra || (style?.isGroupConversation == true) || hasMultipleSenders

        return NotificationPayload(
            sbnKey = sbn.key,
            packageName = sbn.packageName,
            flags = notification.flags,
            postTimeMs = sbn.postTime,
            title = defaultTitle,
            text = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim(),
            bigText = extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim(),
            conversationTitle = convTitle,
            messagingMessages = styleMessages,
            inboxLines = inboxLines,
            isGroupConversationHint = isGroupHint,
            hasMessagingStyle = style != null,
            hasRemoteInput = runCatching { ReplyActionCache.hasReplyAction(notification) }.getOrDefault(false),
            notificationCategory = notification.category,
            channelId = notification.channelId
        )
    }

    fun extract(payload: NotificationPayload): List<ExtractedMessage> {
        // Ignore OS group summary & ongoing service banners at extraction boundary too.
        if (payload.flags and Notification.FLAG_GROUP_SUMMARY != 0) return emptyList()
        if (payload.flags and Notification.FLAG_ONGOING_EVENT != 0) return emptyList()

        if (InstagramNotificationGate.shouldIgnorePayload(payload)) return emptyList()
        val isInstagram = SupportedApps.isInstagramApp(payload.packageName)

        val primaryText = payload.text.orEmpty()
        if (WHATSAPP_SUMMARY_PATTERN.containsMatchIn(primaryText)) {
            return emptyList()
        }

        // 1. Primary: MessagingStyle (WhatsApp, WhatsApp Business, Telegram)
        if (payload.messagingMessages.isNotEmpty()) {
            val chatTitle = normalizeChatTitle(
                payload.conversationTitle?.takeIf { it.isNotBlank() }
                    ?: payload.title?.takeIf { it.isNotBlank() }
                    ?: "Chat"
            )
            val isGroup = payload.isGroupConversationHint ||
                (!payload.conversationTitle.isNullOrBlank() &&
                    normalizeChatTitle(payload.conversationTitle) != payload.messagingMessages.firstOrNull()?.sender)
            val chatKey = buildChatKey(payload.packageName, chatTitle)

            return payload.messagingMessages.mapNotNull { msg ->
                val rawText = msg.text.trim()
                if (isInstagram && InstagramNotificationGate.isSocialOrReelNoise(rawText)) return@mapNotNull null
                val cleanText = if (isInstagram) InstagramNotificationGate.unwrapMessageRequestBody(rawText) else rawText
                if (cleanText.isEmpty() || isPlaceholderText(cleanText)) return@mapNotNull null
                val cleanSender = msg.sender.trim().ifEmpty { chatTitle }
                val normBody = normalizeBody(cleanText)
                val contentHash = computeChatBodyHash(chatKey, normBody)
                ExtractedMessage(
                    dedupKey = computeDedupKey(payload.packageName, chatKey, cleanSender, normBody, msg.timestampMs),
                    contentHash = contentHash,
                    normalizedBody = normBody,
                    sbnKey = payload.sbnKey,
                    packageName = payload.packageName,
                    chatKey = chatKey,
                    chatTitle = chatTitle,
                    sender = cleanSender,
                    text = cleanText,
                    isGroup = isGroup,
                    postedAtMs = msg.timestampMs,
                    isDeletionNotice = isDeletionText(cleanText)
                )
            }
        }

        // 2. Fallback 1: EXTRA_TEXT_LINES (InboxStyle stacked lines for Gmail, Outlook, etc.)
        if (payload.inboxLines.isNotEmpty()) {
            val fallbackTitle = payload.conversationTitle?.takeIf { it.isNotBlank() }
                ?.let { normalizeChatTitle(it) }
                ?: payload.title?.takeIf { it.isNotBlank() }?.let { normalizeChatTitle(it) }
            return payload.inboxLines.mapNotNull { line ->
                val parts = line.split(" — ", " - ", ": ", limit = 2)
                val parsedSender = parts.firstOrNull()?.trim()
                    ?.takeIf { it.isNotEmpty() && !it.equals("new message request", ignoreCase = true) }
                val rawParsedBody = parts.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() } ?: line
                if (isInstagram && InstagramNotificationGate.isSocialOrReelNoise(rawParsedBody)) return@mapNotNull null
                val parsedBody = if (isInstagram) InstagramNotificationGate.unwrapMessageRequestBody(rawParsedBody) else rawParsedBody
                if (isPlaceholderText(parsedBody)) return@mapNotNull null
                val sender = parsedSender ?: fallbackTitle ?: SupportedApps.displayNameFor(payload.packageName)
                val chatTitle = if (!fallbackTitle.isNullOrBlank() && !SupportedApps.isEmailApp(payload.packageName)) {
                    fallbackTitle
                } else {
                    normalizeChatTitle(sender)
                }
                val chatKey = buildChatKey(payload.packageName, chatTitle)
                val normBody = normalizeBody(parsedBody)
                val contentHash = computeChatBodyHash(chatKey, normBody)
                ExtractedMessage(
                    dedupKey = computeDedupKey(payload.packageName, chatKey, sender, normBody, payload.postTimeMs),
                    contentHash = contentHash,
                    normalizedBody = normBody,
                    sbnKey = payload.sbnKey,
                    packageName = payload.packageName,
                    chatKey = chatKey,
                    chatTitle = chatTitle,
                    sender = sender,
                    text = parsedBody,
                    isGroup = payload.isGroupConversationHint ||
                        (!payload.conversationTitle.isNullOrBlank() && normalizeChatTitle(payload.conversationTitle) != sender),
                    postedAtMs = payload.postTimeMs,
                    isDeletionNotice = isDeletionText(parsedBody)
                )
            }
        }

        // 3. Fallback 2 & 3: EXTRA_BIG_TEXT -> EXTRA_TEXT
        val rawTitle = payload.title?.takeIf { it.isNotBlank() }
            ?: payload.conversationTitle?.takeIf { it.isNotBlank() }
            ?: return emptyList()
        val rawBody = payload.bigText?.takeIf { it.isNotBlank() }
            ?: payload.text?.takeIf { it.isNotBlank() }
            ?: return emptyList()
        if (isInstagram && InstagramNotificationGate.isSocialOrReelNoise(rawBody)) return emptyList()
        val body = if (isInstagram) InstagramNotificationGate.unwrapMessageRequestBody(rawBody) else rawBody
        if (isPlaceholderText(body)) return emptyList()

        val (rawChatTitle, sender, parsedGroup) = parseSingleHeader(rawTitle, payload.conversationTitle)
        val chatTitle = normalizeChatTitle(rawChatTitle)
        val isGroup = payload.isGroupConversationHint || parsedGroup
        val chatKey = buildChatKey(payload.packageName, chatTitle)
        val normBody = normalizeBody(body)
        val contentHash = computeChatBodyHash(chatKey, normBody)

        return listOf(
            ExtractedMessage(
                dedupKey = computeDedupKey(payload.packageName, chatKey, sender, normBody, payload.postTimeMs),
                contentHash = contentHash,
                normalizedBody = normBody,
                sbnKey = payload.sbnKey,
                packageName = payload.packageName,
                chatKey = chatKey,
                chatTitle = chatTitle,
                sender = sender,
                text = body,
                isGroup = isGroup,
                postedAtMs = payload.postTimeMs,
                isDeletionNotice = isDeletionText(body)
            )
        )
    }

    private fun parseSingleHeader(rawTitle: String, conversationTitle: String?): Triple<String, String, Boolean> {
        if (!conversationTitle.isNullOrBlank()) {
            val cleanConv = normalizeChatTitle(conversationTitle)
            return Triple(cleanConv, rawTitle, cleanConv != rawTitle)
        }
        val colonIdx = rawTitle.indexOf(": ")
        return if (colonIdx > 0 && colonIdx < rawTitle.length - 2) {
            val group = normalizeChatTitle(rawTitle.substring(0, colonIdx))
            val sender = rawTitle.substring(colonIdx + 2).trim()
            Triple(group, sender, true)
        } else {
            val clean = normalizeChatTitle(rawTitle)
            Triple(clean, clean, false)
        }
    }

    private fun isDeletionText(text: String): Boolean {
        val norm = text.trim().lowercase()
        return norm in DELETION_MARKERS || norm.endsWith("message was deleted")
    }

    fun buildChatKey(packageName: String, chatTitle: String): String {
        val normalized = normalizeChatTitle(chatTitle).lowercase()
        return "$packageName::$normalized"
    }

    /**
     * Strict content hash across (normalized chatKey + normalized body) for 24h DB deduplication.
     */
    fun computeChatBodyHash(chatKey: String, normalizedBody: String): String {
        val raw = "${chatKey.trim().lowercase()}|${normalizedBody.trim().lowercase()}"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(32)
    }

    /**
     * Content-based hash across (appName + conversationTitle + sender + text)
     * used in the rolling 500-hash dedup window so reposted stacked notifications never duplicate.
     */
    fun computeContentHash(
        packageName: String,
        conversationTitle: String,
        sender: String,
        text: String
    ): String {
        val appName = SupportedApps.displayNameFor(packageName).lowercase()
        val cleanConv = normalizeChatTitle(conversationTitle).lowercase()
        val normBody = normalizeBody(text)
        val raw = "$appName|$cleanConv|${sender.trim().lowercase()}|$normBody"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(32)
    }

    fun computeDedupKey(
        packageName: String,
        chatKey: String,
        sender: String,
        text: String,
        timestampMs: Long
    ): String {
        val bucketSec = timestampMs / 2000L
        val raw = "$packageName|$chatKey|${sender.trim().lowercase()}|${text.trim()}|$bucketSec"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(32)
    }
}
