package com.briefradar.app.ai

import com.briefradar.app.data.db.BriefBucket
import com.briefradar.app.flow.TaskExtractor
import com.briefradar.app.nlp.HinglishCanonicalizer
import com.briefradar.app.nlp.HinglishChronoParser
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

data class SourceTimeAnchor(
    val startEpochMs: Long?,
    val endEpochMs: Long?,
    val displayLabel: String?,
    val hasExplicitToday: Boolean,
    val hasExplicitTomorrow: Boolean,
    val hasExplicitClockTime: Boolean,
    val explicitHoursInSource: Set<Int>
)

data class GroundedExtraction(
    val prediction: TriagePrediction,
    val headline: String,
    val dueAtEpochMs: Long?,
    val timeLabel: String?,
    val estimatedMinutes: Int,
    val wasCorrected: Boolean
)

/**
 * Deterministic Kotlin grounding gate that validates every Local LLM output
 * against the raw message to eliminate prompt leakage & hallucinated times/titles.
 */
object ExtractionGrounder {

    private val TIME_FMT = DateTimeFormatter.ofPattern("h:mm a", Locale.US)
    private val DATE_TIME_FMT = DateTimeFormatter.ofPattern("EEE dd MMM · h:mm a", Locale.US)

    private val CLOCK_TOKEN_RX = Regex(
        """\b(\d{1,2})(?::(\d{2}))?\s*(am|pm|noon|baje)\b""",
        RegexOption.IGNORE_CASE
    )
    private val RANGE_RX = Regex(
        """(?:between|from)\s+(\d{1,2}(?::\d{2})?\s*(?:am|pm|noon|baje)?)\s+(?:and|to|till|-|–)\s+(\d{1,2}(?::\d{2})?\s*(?:am|pm|noon|baje))""",
        RegexOption.IGNORE_CASE
    )
    private val DASH_RANGE_RX = Regex(
        """\b(\d{1,2}(?::\d{2})?\s*(?:am|pm|noon)?)\s*[-–]\s*(\d{1,2}(?::\d{2})?\s*(?:am|pm|noon))\b""",
        RegexOption.IGNORE_CASE
    )

    private val TODAY_RX = Regex("""\b(?:today|aaj|aj|tonight)\b""", RegexOption.IGNORE_CASE)
    private val TOMORROW_RX = Regex("""\b(?:tomorrow|kal|kl)\b""", RegexOption.IGNORE_CASE)

    private val SOFT_HOUR_WORDS = mapOf(
        "subah" to 9, "morning" to 9,
        "dopahar" to 14, "afternoon" to 14,
        "shaam" to 18, "evening" to 18, "eod" to 18,
        "raat" to 21, "tonight" to 21, "night" to 21
    )

    private val STOPWORDS = setOf(
        "at", "to", "the", "for", "on", "in", "am", "pm", "is", "of",
        "a", "an", "and", "or", "with", "by", "from", "are", "be", "will"
    )

    private val HINGLISH_EQUIVS = mapOf(
        "kl" to setOf("kal", "tomorrow"),
        "kal" to setOf("kl", "tomorrow"),
        "tomorrow" to setOf("kl", "kal"),
        "aj" to setOf("aaj", "today"),
        "aaj" to setOf("aj", "today"),
        "today" to setOf("aaj", "aj"),
        "ppt" to setOf("presentation", "slides"),
        "presentation" to setOf("ppt", "slides"),
        "bana" to setOf("make", "prepare", "create", "bna"),
        "bna" to setOf("make", "prepare", "bana"),
        "bhej" to setOf("send", "share", "submit"),
        "mam" to setOf("maam", "ma'am", "prof", "teacher"),
        "maam" to setOf("mam", "ma'am", "prof"),
        "noon" to setOf("12", "12pm")
    )

    private val HIGHLIGHT_CLAUSE_RX = Regex(
        """\b(visit|meet|submit|submission|bring|make|prepare|attend|complete|report|exam|test|quiz|viva|lab|assignment|interview|officials?|cell|block|floor|room)\b""",
        RegexOption.IGNORE_CASE
    )

    fun ground(
        rawMessage: String,
        prediction: TriagePrediction,
        anchorEpochMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): GroundedExtraction {
        val bucket = prediction.bucket ?: return GroundedExtraction(
            prediction = prediction,
            headline = "",
            dueAtEpochMs = null,
            timeLabel = null,
            estimatedMinutes = 30,
            wasCorrected = false
        )

        var corrected = false
        val sourceTime = extractSourceTimeAnchor(rawMessage, anchorEpochMs, zoneId)
        val llmTimeStr = prediction.timePhrase?.trim().orEmpty()
        val llmChrono = llmTimeStr.takeIf { it.isNotEmpty() }?.let {
            HinglishChronoParser.parse(it, anchorEpochMs, zoneId)
        }

        // Validate LLM time against source message truth
        var finalDueMs = sourceTime.startEpochMs
        var finalTimeLabel = sourceTime.displayLabel

        val llmMentionsTomorrow = TOMORROW_RX.containsMatchIn(llmTimeStr)
        val llmHourTokens = CLOCK_TOKEN_RX.findAll(llmTimeStr)
            .mapNotNull { it.groupValues[1].toIntOrNull() }
            .toSet()
        val softHoursAllowed = SOFT_HOUR_WORDS
            .filterKeys { Regex("""\b$it\b""", RegexOption.IGNORE_CASE).containsMatchIn(rawMessage) }
            .values
            .flatMap { listOf(it, if (it > 12) it - 12 else it) }
            .toSet()
        val allowedHours = sourceTime.explicitHoursInSource + softHoursAllowed

        val llmHasHallucinatedTomorrow = sourceTime.hasExplicitToday && !sourceTime.hasExplicitTomorrow && llmMentionsTomorrow
        val llmHasHallucinatedHour = llmHourTokens.any { h -> h !in allowedHours && (h + 12) !in allowedHours }

        if (sourceTime.hasExplicitClockTime || sourceTime.hasExplicitToday || sourceTime.hasExplicitTomorrow) {
            if (llmHasHallucinatedTomorrow || llmHasHallucinatedHour) {
                corrected = true
            }
            // Source-of-truth anchor wins whenever source has explicit date/clock/range
            if (finalDueMs == null) {
                finalDueMs = llmChrono?.dueAtEpochMs
            }
            if (finalTimeLabel == null && !llmHasHallucinatedHour && !llmHasHallucinatedTomorrow && llmChrono != null) {
                finalTimeLabel = TaskExtractor.formatTimeLabel(llmChrono.dueAtEpochMs, llmTimeStr, anchorEpochMs, zoneId)
            }
        } else if (llmTimeStr.isNotEmpty()) {
            if (llmHasHallucinatedHour) {
                corrected = true
                finalDueMs = null
                finalTimeLabel = null
            } else {
                finalDueMs = llmChrono?.dueAtEpochMs
                finalTimeLabel = TaskExtractor.formatTimeLabel(llmChrono?.dueAtEpochMs, llmTimeStr, anchorEpochMs, zoneId)
            }
        }

        // Validate Headline grounding (>= 40% content words or >=2 words match raw message)
        val headlineGrounded = isHeadlineGrounded(prediction.summary, rawMessage)
        val finalHeadline = if (headlineGrounded) {
            TaskExtractor.extractHeadline(prediction.summary, bucket)
        } else {
            corrected = true
            buildExtractiveHeadline(rawMessage, bucket)
        }

        val rangeDurationMin = if (sourceTime.startEpochMs != null && sourceTime.endEpochMs != null && sourceTime.endEpochMs > sourceTime.startEpochMs) {
            ((sourceTime.endEpochMs - sourceTime.startEpochMs) / 60_000L).toInt().coerceIn(30, 480)
        } else {
            TaskExtractor.defaultEstimatedMinutes(bucket)
        }

        val updatedPrediction = prediction.copy(
            summary = finalHeadline,
            timePhrase = finalTimeLabel
        )
        return GroundedExtraction(
            prediction = updatedPrediction,
            headline = finalHeadline,
            dueAtEpochMs = finalDueMs,
            timeLabel = finalTimeLabel,
            estimatedMinutes = rangeDurationMin,
            wasCorrected = corrected
        )
    }

    fun extractSourceTimeAnchor(
        rawMessage: String,
        anchorEpochMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): SourceTimeAnchor {
        val canon = HinglishCanonicalizer.canonicalize(rawMessage)
        val hasToday = TODAY_RX.containsMatchIn(canon)
        val hasTomorrow = TOMORROW_RX.containsMatchIn(canon)

        val explicitHours = mutableSetOf<Int>()
        CLOCK_TOKEN_RX.findAll(canon).forEach { m ->
            m.groupValues[1].toIntOrNull()?.let { h ->
                explicitHours += h
                if (h in 1..11 && m.groupValues[3].equals("pm", ignoreCase = true)) {
                    explicitHours += (h + 12)
                }
            }
        }

        val anchorZdt = Instant.ofEpochMilli(anchorEpochMs).atZone(zoneId)
        val todayDate = anchorZdt.toLocalDate()
        val chrono = HinglishChronoParser.parse(rawMessage, anchorEpochMs, zoneId)
        val baseDate = chrono?.dueAtEpochMs?.let {
            Instant.ofEpochMilli(it).atZone(zoneId).toLocalDate()
        } ?: when {
            hasToday -> todayDate
            hasTomorrow -> todayDate.plusDays(1)
            else -> todayDate
        }

        val rangeMatch = RANGE_RX.find(rawMessage) ?: DASH_RANGE_RX.find(rawMessage)
        if (rangeMatch != null) {
            val endStr = rangeMatch.groupValues[2].trim()
            val endParsed = parseSingleClockTime(endStr)
            var startStr = rangeMatch.groupValues[1].trim()
            if (!startStr.contains(Regex("""(?:am|pm|noon|baje)""", RegexOption.IGNORE_CASE)) && endStr.contains("pm", true)) {
                startStr = "$startStr pm"
            }
            val startParsed = parseSingleClockTime(startStr)
            if (startParsed != null && endParsed != null) {
                val startZdt = ZonedDateTime.of(baseDate, startParsed, zoneId)
                val endZdt = ZonedDateTime.of(baseDate, endParsed, zoneId)
                val dayPrefix = when (baseDate) {
                    todayDate -> "Today"
                    todayDate.plusDays(1) -> "Tomorrow"
                    else -> baseDate.format(DateTimeFormatter.ofPattern("EEE dd MMM", Locale.US))
                }
                val label = "$dayPrefix · ${startZdt.format(TIME_FMT)} – ${endZdt.format(TIME_FMT)}"
                return SourceTimeAnchor(
                    startEpochMs = startZdt.toInstant().toEpochMilli(),
                    endEpochMs = endZdt.toInstant().toEpochMilli(),
                    displayLabel = label,
                    hasExplicitToday = hasToday,
                    hasExplicitTomorrow = hasTomorrow,
                    hasExplicitClockTime = true,
                    explicitHoursInSource = explicitHours
                )
            }
        }

        val hasClock = explicitHours.isNotEmpty() ||
            Regex("""\b([01]?\d|2[0-3]):([0-5]\d)\b""").containsMatchIn(canon)
        val displayLabel = chrono?.let {
            val zdt = Instant.ofEpochMilli(it.dueAtEpochMs).atZone(zoneId)
            val date = zdt.toLocalDate()
            if (hasClock) {
                when (date) {
                    todayDate -> "Today · ${zdt.format(TIME_FMT)}"
                    todayDate.plusDays(1) -> "Tomorrow · ${zdt.format(TIME_FMT)}"
                    else -> zdt.format(DATE_TIME_FMT)
                }
            } else {
                TaskExtractor.formatTimeLabel(it.dueAtEpochMs, it.matchedPhrase, anchorEpochMs, zoneId)
            }
        }

        return SourceTimeAnchor(
            startEpochMs = chrono?.dueAtEpochMs,
            endEpochMs = null,
            displayLabel = displayLabel,
            hasExplicitToday = hasToday,
            hasExplicitTomorrow = hasTomorrow,
            hasExplicitClockTime = hasClock,
            explicitHoursInSource = explicitHours
        )
    }

    fun isHeadlineGrounded(headline: String, rawMessage: String): Boolean {
        val rawTokens = Regex("""[a-zA-Z0-9]+""")
            .findAll(rawMessage.lowercase())
            .map { it.value }
            .toSet()
        val headlineWords = Regex("""[a-zA-Z0-9]+""")
            .findAll(headline.lowercase())
            .map { it.value }
            .filter { it !in STOPWORDS && it.length >= 2 }
            .toList()

        if (headlineWords.isEmpty()) return false

        val matches = headlineWords.count { hw ->
            val equivalents = HINGLISH_EQUIVS[hw].orEmpty() + hw
            equivalents.any { eq ->
                eq in rawTokens || (eq.length >= 4 && rawTokens.any { rt ->
                    rt.length >= 4 && (rt.startsWith(eq.take(4)) || eq.startsWith(rt.take(4)))
                })
            }
        }

        val ratio = matches.toDouble() / headlineWords.size.toDouble()
        return if (headlineWords.size >= 3) {
            matches >= 2 && ratio >= 0.40
        } else {
            ratio >= 0.40
        }
    }

    fun buildExtractiveHeadline(rawMessage: String, bucket: BriefBucket): String {
        val preCleaned = PromptBuilder.cleanNoticeForPrompt(rawMessage, maxChars = 600)
        val clauses = preCleaned
            .split(Regex("""[.\n;]+"""))
            .map { it.trim() }
            .filter { it.length >= 8 }

        val bestClause = clauses.maxByOrNull { clause ->
            val hits = HIGHLIGHT_CLAUSE_RX.findAll(clause).count()
            hits * 10 + (if (clause.contains("visit", true) || clause.contains("meet", true)) 5 else 0)
        } ?: preCleaned

        val compact = bestClause
            .replace(Regex("""^(?:that\s+|all\s+(?:eligible\s+)?students?\s+(?:must|should|are\s+required\s+to)\s+)""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s+(?:between|from)\s+\d{1,2}.*$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s+"""), " ")
            .trim()

        return TaskExtractor.extractHeadline(compact.ifBlank { bestClause }, bucket)
    }

    private fun parseSingleClockTime(str: String): LocalTime? {
        CLOCK_TOKEN_RX.find(str.trim())?.let { m ->
            var hour = m.groupValues[1].toIntOrNull() ?: return null
            val min = m.groupValues[2].toIntOrNull() ?: 0
            val suffix = m.groupValues[3].lowercase()
            if (hour in 1..12 && min in 0..59) {
                if ((suffix == "pm" || suffix == "noon") && hour != 12) hour += 12
                if (suffix == "am" && hour == 12) hour = 0
                return LocalTime.of(hour, min)
            }
        }
        return null
    }
}
