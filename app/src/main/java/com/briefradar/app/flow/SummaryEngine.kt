package com.briefradar.app.flow

import com.briefradar.app.nlp.HinglishCanonicalizer
import java.util.Locale

/**
 * Pure-Kotlin extractive headline generator.
 * Never returns generic placeholders ("Task assigned to you", "Important Notice", "New task").
 * Every headline uses real nouns/verbs extracted from the cleaned source message.
 */
object SummaryEngine {

    private const val MAX_HEADLINE_LEN = 60

    val BANNED_PLACEHOLDERS = setOf(
        "task assigned to you",
        "important notice",
        "new task",
        "untitled task",
        "upcoming submission deadline",
        "group plan update"
    )

    private val SENDER_PREFIX_RX = Regex("""^(?:~\s*)?[^:\n]{1,36}:\s*""")
    private val MENTION_RX = Regex("""@\S+""")
    private val EMOJI_SYMBOL_RX = Regex("""[\p{So}\p{Cn}]+""")
    private val BOILERPLATE_RX = Regex(
        """^[\s/:!*|-]*(?:dear\s+(?:students?|all|sir/madam|sir|madam|folks|everyone)|this\s+is\s+to\s+inform\s+you\s+(?:that)?|you\s+are\s+(?:hereby\s+)?informed\s+(?:that)?|last\s+call|important\s+notice|urgent\s+notice|please\s+note\s*(?:that)?|kindly\s+note\s*(?:that)?|greetings(?:\s+from[^.,!\n]*)?|reminder|fyi|hey|hi|hello|bhai|yaar|bro|guys|team|everyone|listen|sun|mam\s+ne\s+bola\s+(?:h|hai)?\s*(?:ki)?|sir\s+ne\s+bola\s+(?:h|hai)?\s*(?:ki)?)\b[\s,:!./*|-]*""",
        RegexOption.IGNORE_CASE
    )
    private val FILLER_SUBJECT_RX = Regex(
        """^[\s/:!*|-]*(?:all\s+(?:eligible\s+)?students?\s+(?:who\s+[^.!?\n]{1,70}?\b)?(?:must|should|are\s+(?:required|requested|directed)\s+to)|if\s+(?:you|anyone)\s+(?:are|have|still)\b[^.!?\n]{5,120}?,\s*(?:you\s+)?(?:must|should|need\s+to|kindly|please)|kindly|please|pls|plz|toh)\b[\s,:-]*""",
        RegexOption.IGNORE_CASE
    )
    private val SIGNAL_WORD_RX = Regex(
        """\b(visit|meet|submit|submission|bring|make|prepare|attend|exam|midsem|endsem|test|quiz|viva|lab|ppt|presentation|file|assignment|interview|officials?|hcl|lms|admission|cell|block|floor|room|rescheduled?|cancel(?:led)?|shifted|postponed?|preponed?)\b""",
        RegexOption.IGNORE_CASE
    )
    private val INLINE_TIME_WINDOW_RX = Regex(
        """\b(?:today|aaj|tomorrow|kal|kl)?\s*(?:between|from)\s+\d{1,2}(?::\d{2})?\s*(?:am|pm|noon|baje)?\s+(?:and|to|till|-|–)\s+\d{1,2}(?::\d{2})?\s*(?:am|pm|noon|baje)\b""",
        RegexOption.IGNORE_CASE
    )

    fun cleanBoilerplate(rawText: String): String {
        var text = rawText
            .replace("\r\n", "\n")
            .replace(MENTION_RX, " ")
            .replace(EMOJI_SYMBOL_RX, " ")
            .replace(Regex("""[!?.,]{2,}"""), ".")
            .trim()

        // Strip leading WhatsApp "~ Name:" or "Sender:" once
        text = text.replace(SENDER_PREFIX_RX, "").trim()

        // Strip stacked boilerplate prefixes ("Last Call / Important Notice!! Dear Students, This is to inform you that...")
        repeat(8) {
            val next = text
                .replace(BOILERPLATE_RX, "")
                .replace(FILLER_SUBJECT_RX, "")
                .trim()
            if (next == text) return@repeat
            text = next
        }
        return text.replace(Regex("""\s+"""), " ").trim()
    }

    private val INLINE_CLOCK_RX = Regex(
        """\b(?:at\s+)?\d{1,2}(?::\d{2})?\s*(?:am|pm|noon|midnight|baje)\b""",
        RegexOption.IGNORE_CASE
    )
    private val HINGLISH_DAY_FILLER_RX = Regex(
        """\b(?:kal|kl|aaj|aj|parso|prso|today|tomorrow|tommorow|tomorow|tommrow|tomrw|tmrw)\s*(?:ka|ki|ke|ko)?\b""",
        RegexOption.IGNORE_CASE
    )
    private val RESCHEDULE_PHRASE_RX = Regex(
        """\b(?:rescheduled?|reschedule)\s+(?:ho\s+(?:gaya|gyi|gayi|gya)|kar\s+(?:diya|dia))\b""",
        RegexOption.IGNORE_CASE
    )
    private val TRAILING_COPULA_RX = Regex("""\s+(?:h|hai|hain|hoga|hogi)\s*$""", RegexOption.IGNORE_CASE)

    fun extractHeadline(rawText: String, userAliases: List<String> = emptyList()): String {
        var sourceCleanInput = rawText
        for (alias in userAliases.map { it.trim() }.filter { it.length >= 2 }) {
            val aliasRx = Regex("""(?:^|\s)@?${Regex.escape(alias)}(?:\s+(?:ka|ki|ke|ko|bhai|yaar))?\b""", RegexOption.IGNORE_CASE)
            sourceCleanInput = sourceCleanInput.replace(aliasRx, " ")
        }
        val cleaned = cleanBoilerplate(sourceCleanInput)
        val sourceFallbackWords = Regex("""[a-zA-Z0-9-]+""")
            .findAll(cleaned.ifBlank { rawText })
            .map { it.value }
            .take(8)
            .joinToString(" ")
            .ifBlank { rawText.trim().take(48) }

        val clauses = cleaned
            .split(Regex("""(?<=[.!?\n;])\s+"""))
            .map { it.trim().trimEnd('.', ',', ';', ':', '!') }
            .filter { it.length >= 6 }

        val bestClause = clauses.maxByOrNull { clause ->
            val signalHits = SIGNAL_WORD_RX.findAll(clause).count()
            signalHits * 10 + if (clause.length in 15..110) 4 else 0
        } ?: cleaned

        var factual = bestClause
            .replace(FILLER_SUBJECT_RX, "")
            .replace(INLINE_TIME_WINDOW_RX, " ")
            .replace(Regex("""^visit\s+the\s+""", RegexOption.IGNORE_CASE), "visit ")
            .replace(Regex("""\b(?:ground\s+floor,?\s*)""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s+to\s+meet\s+(?:the\s+)?"""), " · ")
            .replace(Regex("""\s+regarding\s+.*$""", RegexOption.IGNORE_CASE), "")
            .replace(RESCHEDULE_PHRASE_RX, " rescheduled")
            .replace(Regex("""\s+(?:bna|bana)\s+(?:dio|diyo|dena|dega)\s+(?:or|aur)\s+""", RegexOption.IGNORE_CASE), " & bring ")
            .replace(Regex("""\s+(?:bhi\s+)?le\s+(?:aaio|aana)\b.*$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""^(?:tu|aap)\s+""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\b(?:kl|kal|aaj|aj)\s+(?:lab\s+hogi\s+toh\s+(?:tu\s+)?)?""", RegexOption.IGNORE_CASE), "")
            .replace(HINGLISH_DAY_FILLER_RX, " ")
            .replace(INLINE_CLOCK_RX, " ")
            .replace(TRAILING_COPULA_RX, "")
            .replace(Regex("""\b(room\s*#?\s*\d+[a-z]?)\b""", RegexOption.IGNORE_CASE)) { m ->
                "· ${m.groupValues[1].replaceFirstChar { it.uppercaseChar() }}"
            }
            .replace(Regex("""\s*,\s*·\s*"""), " · ")
            .replace(Regex("""\s*·\s*·\s*"""), " · ")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .trimStart('·', ',', ' ')
            .trimEnd(',', '.', ';', ':', '!', '·')

        when (factual.lowercase()) {
            "test" -> factual = "Upcoming test"
            "exam" -> factual = "Upcoming exam"
            "quiz" -> factual = "Upcoming quiz"
            "viva" -> factual = "Upcoming viva"
            "lab" -> factual = "Lab session"
        }

        // Ensure multi-part requests keep key nouns (e.g. "file")
        val canonRaw = HinglishCanonicalizer.canonicalize(rawText)
        if (Regex("""\bfile\b""", RegexOption.IGNORE_CASE).containsMatchIn(canonRaw) &&
            !Regex("""\bfile\b""", RegexOption.IGNORE_CASE).containsMatchIn(factual) &&
            factual.length < 44
        ) {
            factual = "$factual & lab file"
        }
        // Preserve LMS / HCL tags if written in long notice
        if (Regex("""\blms\b""", RegexOption.IGNORE_CASE).containsMatchIn(rawText) &&
            !Regex("""\blms\b""", RegexOption.IGNORE_CASE).containsMatchIn(factual) &&
            factual.length < 48
        ) {
            factual = "$factual · LMS"
        }
        if (Regex("""\bhcl\b""", RegexOption.IGNORE_CASE).containsMatchIn(rawText) &&
            !Regex("""\bhcl\b""", RegexOption.IGNORE_CASE).containsMatchIn(factual) &&
            factual.length < 48
        ) {
            factual = "$factual · HCL"
        }

        val candidate = factual
            .takeIf { it.isNotBlank() && it.lowercase() !in BANNED_PLACEHOLDERS }
            ?: sourceFallbackWords

        val capitalized = candidate.replaceFirstChar { ch ->
            if (ch.isLowerCase()) ch.titlecase(Locale.US) else ch.toString()
        }
        if (capitalized.length <= MAX_HEADLINE_LEN) return capitalized

        val cut = capitalized.substring(0, MAX_HEADLINE_LEN - 1)
        val lastSpace = cut.lastIndexOf(' ')
        return if (lastSpace > 24) cut.substring(0, lastSpace).trimEnd(',', '·') + "…" else "$cut…"
    }
}
