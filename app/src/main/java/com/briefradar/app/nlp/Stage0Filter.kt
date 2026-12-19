package com.briefradar.app.nlp

import com.briefradar.app.capture.InstagramNotificationGate
import com.briefradar.app.capture.SupportedApps

object Stage0Filter {

    private val PURE_FILLER = setOf(
        "ok", "okay", "k", "kk", "hmm", "hmmm", "lol", "lmao", "rofl", "haha", "hahaha",
        "haan", "hn", "ha", "ji", "nice", "great", "cool", "thanks", "thank you", "thx", "ty",
        "welcome", "wc", "gm", "gn", "good morning", "good night", "happy birthday", "bye", "gnite", "same",
        "true", "yep", "yup", "nope", "nah", "achha", "accha", "theek", "thik", "sahi"
    )

    private val PLACEHOLDER_PATTERN = Regex(
        """^(?:(?:\d+\s+)?new\s+messages?|checking\s+for\s+(?:new\s+)?messages?\.{0,3}|tap\s+(?:to|here\s+to)\s+(?:view|open|read).*|you\s+have\s+(?:\d+\s+)?(?:new|unread)\s+messages?)$""",
        RegexOption.IGNORE_CASE
    )

    private val ALNUM_WORD_RX = Regex("""[a-zA-Z0-9]+""")

    private val MEDIA_STUBS = Regex(
        """^(?:📷\s*photo|🎥\s*video|🎵\s*audio|📄\s*document|🎙️\s*voice message.*|gif|sticker|contact card|image|video|audio|missed voice call|missed video call)$""",
        RegexOption.IGNORE_CASE
    )

    private val REACTION_PATTERN = Regex(
        """^(?:reacted\s+.+\s+to\s+".*"|liked\s+a\s+message|loved\s+a\s+message)""",
        RegexOption.IGNORE_CASE
    )

    private val OTP_BANK_PATTERN = Regex(
        """\b(?:otp|one[\s-]?time[\s-]?password|verification\s+code|security\s+code|cvv|mpin|pin\s+is|debited\s+(?:by|for|with)|credited\s+(?:by|with)|a/c\s*(?:xx|\d)|upi\s+ref|avail(?:able)?\s+bal(?:ance)?|out\s+for\s+delivery|shipped\s+via)\b""",
        RegexOption.IGNORE_CASE
    )

    private val PROMO_PATTERN = Regex(
        """\b(?:unsubscribe|view\s+in\s+browser|promo\s+code|coupon\s+code|flat\s+\d+%\s+off|sale\s+ends|shop\s+now|limited\s+time\s+offer|deal\s+of\s+the\s+day|no-reply@|newsletter)\b""",
        RegexOption.IGNORE_CASE
    )

    /**
     * Returns a non-null reason if the notification should be dropped immediately at Stage 0.
     */
    fun checkDropReason(
        packageName: String,
        sender: String,
        text: String,
        selfDisplayName: String
    ): String? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return "empty"

        val senderNorm = sender.trim().lowercase()
        if (senderNorm == "you" || (selfDisplayName.isNotBlank() && senderNorm == selfDisplayName.trim().lowercase())) {
            return "self_message"
        }

        if (PLACEHOLDER_PATTERN.matches(trimmed)) return "placeholder"
        if (!ALNUM_WORD_RX.containsMatchIn(trimmed)) return "emoji_only"
        if (MEDIA_STUBS.matches(trimmed)) return "media_stub"
        if (REACTION_PATTERN.containsMatchIn(trimmed)) return "reaction"
        if (SupportedApps.isInstagramApp(packageName) && InstagramNotificationGate.isSocialOrReelNoise(trimmed)) {
            return "instagram_social_noise"
        }

        val lower = trimmed.lowercase().replace(Regex("""[!.,?]+$"""), "").trim()
        if (lower in PURE_FILLER) return "pure_filler"

        if (OTP_BANK_PATTERN.containsMatchIn(trimmed)) return "otp_or_transactional"

        if (SupportedApps.isEmailApp(packageName) && PROMO_PATTERN.containsMatchIn(trimmed)) {
            return "promo_email"
        }
        if (PROMO_PATTERN.containsMatchIn(trimmed) && !trimmed.contains("deadline", ignoreCase = true)) {
            return "promo_spam"
        }

        return null
    }
}
