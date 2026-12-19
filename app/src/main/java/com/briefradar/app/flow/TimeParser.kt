package com.briefradar.app.flow

import com.briefradar.app.nlp.HinglishCanonicalizer
import com.briefradar.app.nlp.HinglishChronoParser
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

data class ParsedTimeWindow(
    val startMillis: Long,
    val endMillis: Long?,
    val displayLabel: String,
    val matchedPhrase: String,
    val hasExplicitTime: Boolean
)

/**
 * Deterministic Kotlin Time & Range Parser.
 * Parses explicit clock ranges ("between 12:00 noon and 3:30 PM") and explicit single clock times
 * before falling back to relative day anchors or soft Hinglish/English times.
 */
object TimeParser {

    private val TIME_FMT = DateTimeFormatter.ofPattern("h:mm a", Locale.US)
    private val DATE_TIME_FMT = DateTimeFormatter.ofPattern("EEE dd MMM · h:mm a", Locale.US)

    private val RANGE_BETWEEN_RX = Regex(
        """(?:between|from)\s+(\d{1,2}(?::\d{2})?\s*(?:am|pm|noon|midnight|baje)?)\s+(?:and|to|till|-|–)\s+(\d{1,2}(?::\d{2})?\s*(?:am|pm|noon|midnight|baje))""",
        RegexOption.IGNORE_CASE
    )
    private val RANGE_TO_DASH_RX = Regex(
        """\b(\d{1,2}(?::\d{2})?\s*(?:am|pm|noon|baje)?)\s*(?:to|-|–|till)\s*(\d{1,2}(?::\d{2})?\s*(?:am|pm|noon|baje))\b""",
        RegexOption.IGNORE_CASE
    )
    private val SINGLE_CLOCK_RX = Regex(
        """\b(\d{1,2})(?::(\d{2}))?\s*(am|pm|noon|midnight|baje)\b""",
        RegexOption.IGNORE_CASE
    )
    private val COLON_24H_RX = Regex("""\b([01]?\d|2[0-3]):([0-5]\d)\b""")

    private val TODAY_RX = Regex("""\b(?:today|aaj|aj|tonight)\b""", RegexOption.IGNORE_CASE)
    private val TOMORROW_RX = Regex("""\b(?:tomorrow|kal|kl)\b""", RegexOption.IGNORE_CASE)
    private val PARSO_RX = Regex("""\b(?:parso|prso|day\s+after\s+tomorrow)\b""", RegexOption.IGNORE_CASE)
    private val SOFT_TIME_RX = Regex(
        """\b(subah|morning|dopahar|afternoon|shaam|evening|raat|tonight|night|eod|midnight)\b""",
        RegexOption.IGNORE_CASE
    )

    fun parse(
        rawText: String,
        anchorEpochMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): ParsedTimeWindow? {
        val canon = HinglishCanonicalizer.canonicalize(rawText)
        val anchorZdt = Instant.ofEpochMilli(anchorEpochMs).atZone(zoneId)
        val baseDate = anchorZdt.toLocalDate()

        val cleanedForSoft = canon.replace(Regex("""\bgood\s+(?:morning|afternoon|evening|night)\b"""), "")

        val hasToday = TODAY_RX.containsMatchIn(canon)
        val hasTomorrow = TOMORROW_RX.containsMatchIn(canon)
        val hasParso = PARSO_RX.containsMatchIn(canon)

        // Base Chrono parse captures explicit calendar dates (e.g. "22 Dec") and weekdays cleanly
        val baseChrono = HinglishChronoParser.parse(rawText, anchorEpochMs, zoneId)

        val resolvedDate = when {
            // Explicit "today" / "aaj" / "tonight" must NEVER shift to tomorrow
            hasToday && !hasTomorrow -> baseDate
            hasTomorrow -> baseDate.plusDays(1)
            hasParso -> baseDate.plusDays(2)
            baseChrono != null -> Instant.ofEpochMilli(baseChrono.dueAtEpochMs).atZone(zoneId).toLocalDate()
            else -> null
        }

        // 1. Check explicit time ranges first (e.g. "between 12:00 noon and 3:30 PM")
        val rangeMatch = RANGE_BETWEEN_RX.find(rawText) ?: RANGE_TO_DASH_RX.find(rawText)
        if (rangeMatch != null) {
            val endStr = rangeMatch.groupValues[2].trim()
            val endTime = parseSingleClock(endStr, canon)
            var startStr = rangeMatch.groupValues[1].trim()
            if (!startStr.contains(Regex("""(?:am|pm|noon|midnight|baje)""", RegexOption.IGNORE_CASE))) {
                val endSuffix = Regex("""(am|pm|noon|baje)""", RegexOption.IGNORE_CASE).find(endStr)?.value ?: ""
                if (endSuffix.isNotEmpty()) startStr = "$startStr $endSuffix"
            }
            val startTime = parseSingleClock(startStr, canon)
            if (startTime != null && endTime != null) {
                val targetDate = resolvedDate ?: run {
                    val cand = ZonedDateTime.of(baseDate, startTime, zoneId)
                    if (cand.isAfter(anchorZdt) || hasToday) baseDate else baseDate.plusDays(1)
                }
                val startZdt = ZonedDateTime.of(targetDate, startTime, zoneId)
                var endZdt = ZonedDateTime.of(targetDate, endTime, zoneId)
                if (!endZdt.isAfter(startZdt)) {
                    endZdt = endZdt.plusHours(12)
                }
                val dayPrefix = formatDayPrefix(targetDate, baseDate, startZdt)
                val label = "$dayPrefix · ${startZdt.format(TIME_FMT)} – ${endZdt.format(TIME_FMT)}"
                return ParsedTimeWindow(
                    startMillis = startZdt.toInstant().toEpochMilli(),
                    endMillis = endZdt.toInstant().toEpochMilli(),
                    displayLabel = label,
                    matchedPhrase = rangeMatch.value,
                    hasExplicitTime = true
                )
            }
        }

        // 2. Check explicit single clock time ("10 AM", "10:30 pm", "2 baje", "12 noon", "12:00 midnight", "14:30")
        val explicitClock = extractExplicitSingleClock(rawText, canon)
        if (explicitClock != null) {
            val (clockTime, clockPhrase) = explicitClock
            val targetDate = resolvedDate ?: run {
                val cand = ZonedDateTime.of(baseDate, clockTime, zoneId)
                if (cand.isAfter(anchorZdt) || hasToday) baseDate else baseDate.plusDays(1)
            }
            val startZdt = ZonedDateTime.of(targetDate, clockTime, zoneId)
            val dayPrefix = formatDayPrefix(targetDate, baseDate, startZdt)
            val label = "$dayPrefix · ${startZdt.format(TIME_FMT)}"
            return ParsedTimeWindow(
                startMillis = startZdt.toInstant().toEpochMilli(),
                endMillis = null,
                displayLabel = label,
                matchedPhrase = clockPhrase,
                hasExplicitTime = true
            )
        }

        // 3. No explicit clock time -> use Chrono / soft time fallback (hasExplicitTime = false -> floats into Free Window)
        if (baseChrono != null || resolvedDate != null) {
            val targetDate = resolvedDate ?: Instant.ofEpochMilli(baseChrono!!.dueAtEpochMs).atZone(zoneId).toLocalDate()
            val softTime = baseChrono?.let { Instant.ofEpochMilli(it.dueAtEpochMs).atZone(zoneId).toLocalTime() }
                ?: softFallbackTime(cleanedForSoft)
                ?: LocalTime.of(18, 0)
            val zdt = ZonedDateTime.of(targetDate, softTime, zoneId)
            val dayPrefix = formatDayPrefix(targetDate, baseDate, zdt)
            val phrase = baseChrono?.matchedPhrase ?: when {
                hasToday -> "today"
                hasTomorrow -> "tomorrow"
                hasParso -> "parso"
                else -> SOFT_TIME_RX.find(cleanedForSoft)?.value.orEmpty()
            }
            val hasSoftClock = SOFT_TIME_RX.containsMatchIn(cleanedForSoft) || phrase.contains("der") || phrase.contains("bit")
            val label = if (hasSoftClock) {
                "$dayPrefix · ${zdt.format(TIME_FMT)}"
            } else {
                dayPrefix
            }
            return ParsedTimeWindow(
                startMillis = zdt.toInstant().toEpochMilli(),
                endMillis = null,
                displayLabel = label,
                matchedPhrase = phrase.ifBlank { label },
                hasExplicitTime = false
            )
        }

        return null
    }

    private fun extractExplicitSingleClock(rawText: String, canon: String): Pair<LocalTime, String>? {
        SINGLE_CLOCK_RX.find(canon)?.let { m ->
            parseSingleClock(m.value, canon)?.let { t ->
                return t to m.value
            }
        }
        SINGLE_CLOCK_RX.find(rawText)?.let { m ->
            parseSingleClock(m.value, canon)?.let { t ->
                return t to m.value
            }
        }
        COLON_24H_RX.find(canon)?.let { m ->
            val h = m.groupValues[1].toIntOrNull() ?: return null
            val min = m.groupValues[2].toIntOrNull() ?: 0
            if (h in 0..23 && min in 0..59) {
                return LocalTime.of(h, min) to m.value
            }
        }
        return null
    }

    private fun parseSingleClock(str: String, contextCanon: String): LocalTime? {
        val cleaned = str.trim().lowercase()
        SINGLE_CLOCK_RX.find(cleaned)?.let { m ->
            var hour = m.groupValues[1].toIntOrNull() ?: return null
            val min = m.groupValues[2].toIntOrNull() ?: 0
            val suffix = m.groupValues[3].lowercase()
            if (hour in 0..23 && min in 0..59) {
                when (suffix) {
                    "noon" -> hour = 12
                    "midnight" -> hour = 0
                    "pm" -> if (hour in 1..11) hour += 12
                    "am" -> if (hour == 12) hour = 0
                    "baje" -> {
                        val hasMorning = Regex("""\b(subah|morning)\b""").containsMatchIn(contextCanon)
                        val hasNight = Regex("""\b(shaam|raat|evening|night|tonight)\b""").containsMatchIn(contextCanon)
                        if (hour <= 12) {
                            hour = when {
                                hasMorning -> if (hour == 12) 0 else hour
                                hasNight -> if (hour < 12) hour + 12 else 12
                                hour in 1..7 -> hour + 12
                                else -> hour
                            }
                        }
                    }
                }
                if (hour in 0..23) return LocalTime.of(hour, min)
            }
        }
        COLON_24H_RX.find(cleaned)?.let { m ->
            val h = m.groupValues[1].toIntOrNull() ?: return null
            val min = m.groupValues[2].toIntOrNull() ?: 0
            if (h in 0..23 && min in 0..59) return LocalTime.of(h, min)
        }
        return null
    }

    private fun softFallbackTime(cleanedCanon: String): LocalTime? = when {
        Regex("""\b(subah|morning)\b""").containsMatchIn(cleanedCanon) -> LocalTime.of(9, 0)
        Regex("""\b(dopahar|afternoon)\b""").containsMatchIn(cleanedCanon) -> LocalTime.of(14, 0)
        Regex("""\b(shaam|evening|eod)\b""").containsMatchIn(cleanedCanon) -> LocalTime.of(18, 0)
        Regex("""\b(raat|tonight|night)\b""").containsMatchIn(cleanedCanon) -> LocalTime.of(21, 0)
        else -> null
    }

    private fun formatDayPrefix(date: java.time.LocalDate, today: java.time.LocalDate, zdt: ZonedDateTime): String = when (date) {
        today -> "Today"
        today.plusDays(1) -> "Tomorrow"
        else -> zdt.format(DateTimeFormatter.ofPattern("EEE dd MMM", Locale.US))
    }
}
