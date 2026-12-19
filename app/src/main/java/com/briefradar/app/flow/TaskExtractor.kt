package com.briefradar.app.flow

import com.briefradar.app.capture.SupportedApps
import com.briefradar.app.data.db.BriefBucket
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

/**
 * Pure-Kotlin structured extractor converting messy WhatsApp/email bursts
 * into concise 1-line FlowTask headlines (<= 60 chars), locations, time labels,
 * and 30-minute thread-merge decisions.
 */
object TaskExtractor {

    val HINGLISH_TIME_TOKENS = setOf(
        "kl", "kal", "prso", "parso", "aj", "aaj", "subah", "dopahar", "shaam", "raat", "baje",
        "tomorrow", "today", "tonight", "morning", "afternoon", "evening", "weekend", "eod"
    )

    val HINGLISH_ACTION_TOKENS = setOf(
        "bna", "bana", "dio", "diyo", "dena", "dega", "degi", "aaio", "aana", "aan", "aao",
        "leke", "lana", "laana", "jana", "rakh", "rakhna", "bhulna", "bhoolna", "mat", "chahiye",
        "bhej", "kr", "kar", "karna", "kardo", "karde", "dekh", "bola", "bole",
        "hogi", "hoga", "submit", "banaao", "bhejo", "karo", "lena", "puch", "yaad",
        "bring", "carry", "pack", "pick", "pickup", "buy", "purchase", "get", "pay",
        "recharge", "renew", "call", "remind", "remember", "forget", "keep", "collect"
    )

    val ACADEMIC_WORK_NOUNS = setOf(
        "test", "exam", "quiz", "viva", "lab", "ppt", "presentation", "file", "assignment",
        "submission", "class", "meeting", "call", "holiday"
    )

    val PERSONAL_REMINDER_NOUNS = setOf(
        "laptop", "charger", "bag", "keys", "key", "bottle", "umbrella", "tiffin", "lunch",
        "id", "card", "wallet", "book", "books", "notebook", "copy", "pen", "printout",
        "medicine", "medicines", "dawai", "bill", "rent", "fees", "fee", "parcel", "package",
        "courier", "ticket", "tickets", "college", "office", "home", "ghar", "hostel",
        "helmet", "glasses", "specs", "pendrive", "usb", "adapter", "powerbank",
        "clothes", "shoes", "docs", "documents", "passport", "aadhar", "pan",
        "phone", "earbuds", "headphones", "water"
    )

    val REMINDER_ACTION_VERBS = setOf(
        "bring", "carry", "pack", "pick", "pickup", "buy", "purchase", "get", "pay",
        "recharge", "renew", "remind", "remember", "forget", "keep", "collect",
        "leke", "aana", "aan", "aaio", "aao", "lana", "laana", "jana", "rakh", "rakhna",
        "bhulna", "bhoolna", "yaad"
    )

    val BROADCAST_GROUP_TOKENS = setOf(
        "test", "exam", "quiz", "viva", "lab", "class", "assignment", "submission",
        "holiday", "reschedule", "rescheduled", "cancel", "cancelled", "postpone",
        "postponed", "prepone", "preponed", "meeting", "everyone", "all", "sab", "sabko", "batch",
        "students", "student", "notice", "mandatory", "compulsory", "portal", "officials",
        "session", "workshop", "orientation", "admission", "verification"
    )

    data class HinglishSignalSummary(
        val words: List<String>,
        val hasTimeToken: Boolean,
        val hasActionToken: Boolean,
        val hasWorkNoun: Boolean,
        val hasDeadlineNoun: Boolean,
        val hasPlanEventWord: Boolean,
        val hasDelegationVerb: Boolean,
        val hasBroadcastToken: Boolean,
        val hasReminderAction: Boolean = false,
        val hasReminderNoun: Boolean = false
    )

    private val DEADLINE_NOUNS = setOf("test", "exam", "quiz", "viva", "assignment", "submission")
    private val PLAN_EVENT_WORDS = setOf("lab", "class", "meeting", "call", "holiday", "hogi", "hoga")
    private val DELEGATION_VERBS = setOf("bna", "bana", "dio", "diyo", "dena", "dega", "aaio", "aana", "leke", "bhej", "kr", "kar", "dekh", "bola", "bole", "lena", "puch", "yaad")
    private val SHORTHAND_WORD_RX = Regex("""[a-zA-Z0-9]+""")

    /**
     * Rule-engine shorthand analyzer used when no local LLM is active or on LLM timeout/fallback.
     */
    fun analyzeHinglishSignals(rawText: String, canonicalizedText: String = rawText.lowercase()): HinglishSignalSummary {
        val rawTokens = SHORTHAND_WORD_RX.findAll(rawText.lowercase()).map { it.value }.toList()
        val canonTokens = SHORTHAND_WORD_RX.findAll(canonicalizedText.lowercase()).map { it.value }.toList()
        val tokenSet = (rawTokens + canonTokens).toSet()

        return HinglishSignalSummary(
            words = rawTokens,
            hasTimeToken = tokenSet.any { it in HINGLISH_TIME_TOKENS },
            hasActionToken = tokenSet.any { it in HINGLISH_ACTION_TOKENS },
            hasWorkNoun = tokenSet.any { it in ACADEMIC_WORK_NOUNS },
            hasDeadlineNoun = tokenSet.any { it in DEADLINE_NOUNS },
            hasPlanEventWord = tokenSet.any { it in PLAN_EVENT_WORDS },
            hasDelegationVerb = tokenSet.any { it in DELEGATION_VERBS },
            hasBroadcastToken = tokenSet.any { it in BROADCAST_GROUP_TOKENS },
            hasReminderAction = tokenSet.any { it in REMINDER_ACTION_VERBS },
            hasReminderNoun = tokenSet.any { it in PERSONAL_REMINDER_NOUNS }
        )
    }

    private val IMPORTANT_KEYWORD_RX = Regex(
        """\b(exam|test|midsem|endsem|quiz|viva|submission|last\s+date|last\s+call|mandatory|compulsory|lab|rescheduled?|preponed?|postponed?|cancel(?:led)?|shifted|interview|presentation|admission\s+cell|officials)\b""",
        RegexOption.IGNORE_CASE
    )
    private val SHIFT_OR_CANCEL_RX = Regex(
        """\b(rescheduled?|preponed?|postponed?|cancel(?:led)?|shifted|shift\s+(?:kar|ho\s+gaya)|moved\s+to)\b""",
        RegexOption.IGNORE_CASE
    )
    private val EXAM_RX = Regex("""\b(exam|midsem|endsem|test|quiz|viva)\b""", RegexOption.IGNORE_CASE)
    private val CLOCK_TIME_HINT_RX = Regex(
        """\b(?:\d{1,2}(?::\d{2})?\s*(?:am|pm|baje)|\d{1,2}:\d{2}|subah|morning|dopahar|afternoon|shaam|evening|raat|tonight|midnight|eod|thodi\s+der|in\s+a\s+bit)\b""",
        RegexOption.IGNORE_CASE
    )

    data class ImportanceAssessment(
        val isImportant: Boolean,
        val urgencyLabel: String?,
        val isScheduleShift: Boolean
    )

    fun assessImportance(
        bucket: BriefBucket,
        headline: String,
        rawText: String
    ): ImportanceAssessment {
        val combined = "$headline\n$rawText"
        val isShift = SHIFT_OR_CANCEL_RX.containsMatchIn(combined)
        val hasCriticalKeyword = IMPORTANT_KEYWORD_RX.containsMatchIn(combined)
        val isImportant = bucket == BriefBucket.DEADLINE || hasCriticalKeyword

        val urgency = when {
            isShift -> "SHIFTED"
            EXAM_RX.containsMatchIn(combined) -> "EXAM"
            bucket == BriefBucket.DEADLINE -> "DEADLINE"
            hasCriticalKeyword -> "PRIORITY"
            else -> null
        }
        return ImportanceAssessment(
            isImportant = isImportant,
            urgencyLabel = urgency,
            isScheduleShift = isShift
        )
    }

    fun hasSpecificClockTime(timePhrase: String?, rawText: String): Boolean {
        val combined = "${timePhrase.orEmpty()} $rawText"
        return CLOCK_TIME_HINT_RX.containsMatchIn(combined)
    }

    private const val MAX_HEADLINE_LEN = 60
    private const val MERGE_WINDOW_MS = 30L * 60_000L

    private val TIME_ONLY_FMT = DateTimeFormatter.ofPattern("h:mm a", Locale.US)
    private val DATE_TIME_FMT = DateTimeFormatter.ofPattern("EEE, dd MMM h:mm a", Locale.US)

    private val GREETING_PREFIX_RX = Regex(
        """^(?:hey|hi|hello|bhai|yaar|bro|guys|team|everyone|listen|sun|reminder|urgent|fyi|please|pls|plz)\b[\s,:!-]*""",
        RegexOption.IGNORE_CASE
    )
    private val MENTION_RX = Regex("""@\S+""")
    private val FILLER_TAIL_RX = Regex("""\b(?:please|pls|plz|asap|confirm\s+batao|batao|kya)\s*[?!.]*$""", RegexOption.IGNORE_CASE)

    private val LOCATION_PATTERNS = listOf(
        Regex("""\b((?:room|rm|lh|hall|block)\s*[-#:]?\s*[a-z0-9-]{1,10})\b""", RegexOption.IGNORE_CASE),
        Regex("""\b(lab\s*[-#:]?\s*(?:[a-z]?\d+[a-z]?))\b""", RegexOption.IGNORE_CASE),
        Regex("""\b(auditorium|seminar\s+hall|library|canteen|google\s+meet|gmeet|zoom|ms\s+teams|teams\s+call)\b""", RegexOption.IGNORE_CASE),
        Regex("""\b(?:venue|location|place)\s*[:\-]\s*([a-z0-9 ,.-]{3,28})""", RegexOption.IGNORE_CASE),
        Regex("""\bat\s+([A-Z][a-zA-Z0-9-]+(?:\s+[A-Z0-9][a-zA-Z0-9-]*){0,2})""")
    )

    private val STOPWORDS = setOf(
        "the", "and", "for", "with", "that", "this", "from", "have", "will", "your", "you",
        "are", "hai", "hain", "kar", "karna", "krna", "karo", "dena", "bhej", "kal", "aaj",
        "parso", "baje", "tak", "mein", "ko", "ka", "ki", "ke", "se", "please", "pls", "guys",
        "bhai", "yaar", "bro", "kya", "can", "could", "tomorrow", "today", "toh", "bhi", "ne"
    )

    fun extractHeadline(rawSummaryOrText: String, @Suppress("UNUSED_PARAMETER") bucket: BriefBucket? = null): String {
        return SummaryEngine.extractHeadline(rawSummaryOrText)
    }

    /**
     * Computes bidirectional token overlap ratio (shared / min(|A|, |B|)) on meaningful content tokens
     * so nearly-identical WhatsApp notifications (e.g. only differing by a header or count) deduplicate cleanly.
     */
    fun tokenOverlapRatio(rawA: String, rawB: String): Double {
        val tokensA = meaningfulTokens(rawA)
        val tokensB = meaningfulTokens(rawB)
        if (tokensA.isEmpty() || tokensB.isEmpty()) return 0.0
        val shared = tokensA.intersect(tokensB).size.toDouble()
        val denom = minOf(tokensA.size, tokensB.size).toDouble()
        return shared / denom
    }

    fun extractLocation(rawText: String): String? {
        for (rx in LOCATION_PATTERNS) {
            val match = rx.find(rawText) ?: continue
            val candidate = match.groupValues.getOrNull(1)?.trim()
                ?: match.value.trim()
            if (candidate.length in 3..32 &&
                !candidate.matches(Regex("""^\d{1,2}(?::\d{2})?\s*(?:am|pm)$""", RegexOption.IGNORE_CASE))
            ) {
                return candidate
            }
        }
        return null
    }

    fun formatTimeLabel(
        epochMs: Long?,
        fallbackPhrase: String?,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): String? {
        if (epochMs == null) return fallbackPhrase?.takeIf { it.isNotBlank() }

        val targetZdt = Instant.ofEpochMilli(epochMs).atZone(zoneId)
        val today = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
        val targetDate: LocalDate = targetZdt.toLocalDate()
        val timeStr = targetZdt.format(TIME_ONLY_FMT)

        return when (targetDate) {
            today -> "Today $timeStr"
            today.plusDays(1) -> "Tomorrow $timeStr"
            else -> targetZdt.format(DATE_TIME_FMT)
        }
    }

    fun defaultEstimatedMinutes(bucket: BriefBucket): Int = when (bucket) {
        BriefBucket.PLAN_DECISION -> 45
        BriefBucket.REMINDER -> 15
        BriefBucket.ASSIGNED, BriefBucket.DEADLINE -> 30
    }

    fun shortSourceApp(packageName: String): String = when (packageName) {
        SupportedApps.WHATSAPP, SupportedApps.WHATSAPP_BUSINESS, "WhatsApp", "WhatsApp Business" -> "WA"
        SupportedApps.INSTAGRAM, SupportedApps.INSTAGRAM_LITE, "Instagram", "Instagram Lite" -> "Instagram"
        SupportedApps.GMAIL, "Gmail" -> "GMAIL"
        SupportedApps.OUTLOOK, "Outlook" -> "OUTLOOK"
        SupportedApps.TELEGRAM, "Telegram" -> "TG"
        else -> SupportedApps.displayNameFor(packageName).uppercase().take(9)
    }

    fun shouldMergeThread(
        newText: String,
        existingHeadline: String,
        existingRaw: String,
        existingUpdatedAtMs: Long,
        newTimestampMs: Long
    ): Boolean {
        if (abs(newTimestampMs - existingUpdatedAtMs) > MERGE_WINDOW_MS) return false
        val newTokens = meaningfulTokens(newText)
        val oldTokens = meaningfulTokens("$existingHeadline $existingRaw")
        if (newTokens.isEmpty() || oldTokens.isEmpty()) return false

        val shared = newTokens.intersect(oldTokens).size
        val union = newTokens.union(oldTokens).size
        val jaccard = shared.toDouble() / union.toDouble()
        return shared >= 2 || jaccard >= 0.25
    }

    private val URL_RX = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)

    fun extractFirstUrl(rawText: String): String? {
        val raw = URL_RX.find(rawText)?.value ?: return null
        return raw.trimEnd('.', ',', ';', ')', ']', '>', '!', '?').takeIf { it.length >= 10 }
    }

    private fun meaningfulTokens(text: String): Set<String> {
        return Regex("""[a-z0-9]+""")
            .findAll(text.lowercase())
            .map { it.value }
            .filter { it.length >= 3 && it !in STOPWORDS }
            .toSet()
    }
}
