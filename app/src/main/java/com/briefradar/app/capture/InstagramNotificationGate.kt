package com.briefradar.app.capture

import android.app.Notification

/**
 * Strict two-gate filter for Instagram (`com.instagram.android` / `com.instagram.lite`)
 * ensuring only real Direct Messages enter BriefRadar/Noted while likes, follows,
 * comments, reels, stories, live alerts, and reaction pings are dropped immediately.
 */
object InstagramNotificationGate {

    private val NOISE_SUBSTRINGS = listOf(
        "liked your",
        "liked a message",
        "loved a message",
        "started following",
        "requested to follow",
        "commented:",
        "mentioned you in",
        "sent a reel",
        "sent a post",
        "sent a video",
        "sent a photo",
        "sent an attachment",
        "shared a story",
        "posted a reel"
    )

    private val REACTED_RX = Regex("""\breacted\b""", RegexOption.IGNORE_CASE)
    private val IS_LIVE_RX = Regex("""\bis live(?:\b|\s)""", RegexOption.IGNORE_CASE)
    private val MESSAGE_REQUEST_WITH_BODY_RX = Regex(
        """^.*?\bnew\s+message\s+request\b\s*[:—–-]\s*(.+)$""",
        RegexOption.IGNORE_CASE
    )
    private val ALNUM_RX = Regex("""[a-zA-Z0-9]{2,}""")

    fun hasConversationSignal(
        hasMessagingStyle: Boolean,
        hasRemoteInput: Boolean,
        notificationCategory: String?,
        channelId: String?
    ): Boolean {
        if (hasMessagingStyle) return true
        if (hasRemoteInput) return true
        if (notificationCategory == Notification.CATEGORY_MESSAGE || notificationCategory == "msg") return true
        if (channelId?.contains("direct", ignoreCase = true) == true) return true
        return false
    }

    /**
     * Strips `"New message request: "` wrapper when a real message body follows the separator.
     */
    fun unwrapMessageRequestBody(rawText: String): String {
        val trimmed = rawText.trim()
        if (!trimmed.contains("new message request", ignoreCase = true)) return trimmed
        val body = MESSAGE_REQUEST_WITH_BODY_RX.find(trimmed)?.groupValues?.getOrNull(1)?.trim()
        return if (!body.isNullOrBlank()) body else trimmed
    }

    fun isSocialOrReelNoise(rawText: String?): Boolean {
        val trimmed = rawText?.trim().orEmpty()
        if (trimmed.isEmpty()) return true
        val norm = trimmed.replace(Regex("""\s+"""), " ").lowercase()

        if (norm.contains("new message request")) {
            val unwrapped = unwrapMessageRequestBody(trimmed)
            val unwrappedNorm = unwrapped.replace(Regex("""\s+"""), " ").lowercase()
            if (unwrappedNorm == norm || !ALNUM_RX.containsMatchIn(unwrappedNorm)) {
                return true
            }
            return matchesCoreNoise(unwrappedNorm)
        }

        return matchesCoreNoise(norm)
    }

    private fun matchesCoreNoise(norm: String): Boolean {
        if (NOISE_SUBSTRINGS.any { norm.contains(it) }) return true
        if (REACTED_RX.containsMatchIn(norm)) return true
        if (IS_LIVE_RX.containsMatchIn(norm)) return true
        return false
    }

    fun shouldIgnorePayload(payload: NotificationPayload): Boolean {
        if (!SupportedApps.isInstagramApp(payload.packageName)) return false

        val hasSignal = hasConversationSignal(
            hasMessagingStyle = payload.hasMessagingStyle || payload.messagingMessages.isNotEmpty(),
            hasRemoteInput = payload.hasRemoteInput,
            notificationCategory = payload.notificationCategory,
            channelId = payload.channelId
        )
        if (!hasSignal) return true

        val candidateTexts = when {
            payload.messagingMessages.isNotEmpty() -> payload.messagingMessages.map { it.text }
            payload.inboxLines.isNotEmpty() -> payload.inboxLines
            else -> listOfNotNull(payload.bigText?.takeIf { it.isNotBlank() } ?: payload.text)
        }
        if (candidateTexts.isEmpty()) return true
        return candidateTexts.all { isSocialOrReelNoise(it) }
    }
}
