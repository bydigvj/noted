package com.briefradar.app.nlp

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters

data class ChronoMatch(
    val dueAtEpochMs: Long,
    val matchedPhrase: String
)

/**
 * Deterministic relative date & Hinglish time parser.
 * Never relies on a small on-device LLM to perform calendar arithmetic.
 */
object HinglishChronoParser {

    private val DAY_WORD_MAP = mapOf(
        "monday" to DayOfWeek.MONDAY, "mon" to DayOfWeek.MONDAY, "somvar" to DayOfWeek.MONDAY,
        "tuesday" to DayOfWeek.TUESDAY, "tue" to DayOfWeek.TUESDAY, "mangalvar" to DayOfWeek.TUESDAY,
        "wednesday" to DayOfWeek.WEDNESDAY, "wed" to DayOfWeek.WEDNESDAY, "budhvar" to DayOfWeek.WEDNESDAY,
        "thursday" to DayOfWeek.THURSDAY, "thu" to DayOfWeek.THURSDAY, "guruvar" to DayOfWeek.THURSDAY,
        "friday" to DayOfWeek.FRIDAY, "fri" to DayOfWeek.FRIDAY, "shukravar" to DayOfWeek.FRIDAY,
        "saturday" to DayOfWeek.SATURDAY, "sat" to DayOfWeek.SATURDAY, "shanivar" to DayOfWeek.SATURDAY,
        "sunday" to DayOfWeek.SUNDAY, "sun" to DayOfWeek.SUNDAY, "ravivar" to DayOfWeek.SUNDAY
    )

    private val MONTH_MAP = mapOf(
        "jan" to 1, "january" to 1,
        "feb" to 2, "february" to 2,
        "mar" to 3, "march" to 3,
        "apr" to 4, "april" to 4,
        "may" to 5,
        "jun" to 6, "june" to 6,
        "jul" to 7, "july" to 7,
        "aug" to 8, "august" to 8,
        "sep" to 9, "sept" to 9, "september" to 9,
        "oct" to 10, "october" to 10,
        "nov" to 11, "november" to 11,
        "dec" to 12, "december" to 12
    )

    private val HINGLISH_BAJE = Regex("""\b(\d{1,2})(?::(\d{2}))?\s*baje\b""")
    private val AM_PM_TIME = Regex("""\b(\d{1,2})(?::(\d{2}))?\s*(am|pm|noon)\b""")
    private val COLON_24H = Regex("""\b([01]?\d|2[0-3]):([0-5]\d)\b""")
    private val DATE_DAY_MONTH = Regex("""\b(\d{1,2})(?:st|nd|rd|th)?\s+(jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|june?|july?|aug(?:ust)?|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)\b""")
    private val DATE_SLASH = Regex("""\b(\d{1,2})/(\d{1,2})(?:/(\d{2,4}))?\b""")
    private val DATE_TARIKH = Regex("""\b(\d{1,2})(?:st|nd|rd|th)?\s*(?:tarikh|tareekh)\b""")

    fun parse(
        rawText: String,
        anchorEpochMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): ChronoMatch? {
        val canon = HinglishCanonicalizer.canonicalize(rawText)
        val anchorZdt = Instant.ofEpochMilli(anchorEpochMs).atZone(zoneId)
        val baseDate = anchorZdt.toLocalDate()

        Regex("""\b(?:thodi\s+der\s+(?:mein|me|m)|in\s+a\s+bit)\b""").find(canon)?.let { m ->
            val due = anchorZdt.plusMinutes(45)
            return ChronoMatch(
                dueAtEpochMs = due.toInstant().toEpochMilli(),
                matchedPhrase = m.value
            )
        }

        val phrases = mutableListOf<String>()
        var targetDate: LocalDate? = null

        when {
            Regex("""\b(parso|day after tomorrow)\b""").containsMatchIn(canon) -> {
                targetDate = baseDate.plusDays(2)
                phrases += Regex("""\b(parso|day after tomorrow)\b""").find(canon)!!.value
            }
            Regex("""\b(kal|tomorrow)\b""").containsMatchIn(canon) -> {
                targetDate = baseDate.plusDays(1)
                phrases += Regex("""\b(kal|tomorrow)\b""").find(canon)!!.value
            }
            Regex("""\b(aaj|today|tonight)\b""").containsMatchIn(canon) -> {
                targetDate = baseDate
                phrases += Regex("""\b(aaj|today|tonight)\b""").find(canon)!!.value
            }
            Regex("""\bweekend\b""").containsMatchIn(canon) -> {
                var sat = baseDate.with(TemporalAdjusters.nextOrSame(DayOfWeek.SATURDAY))
                if (sat == baseDate && anchorZdt.hour >= 10) {
                    sat = sat.plusWeeks(1)
                }
                targetDate = sat
                phrases += "weekend"
            }
        }

        if (targetDate == null) {
            DATE_DAY_MONTH.find(canon)?.let { m ->
                val day = m.groupValues[1].toIntOrNull()
                val month = MONTH_MAP[m.groupValues[2]]
                if (day != null && month != null && day in 1..31) {
                    var candidate = runCatching { LocalDate.of(baseDate.year, month, day) }.getOrNull()
                    if (candidate != null && candidate.isBefore(baseDate.minusDays(2))) {
                        candidate = candidate.plusYears(1)
                    }
                    if (candidate != null) {
                        targetDate = candidate
                        phrases += m.value
                    }
                }
            }
        }

        if (targetDate == null) {
            DATE_SLASH.find(canon)?.let { m ->
                val day = m.groupValues[1].toIntOrNull()
                val month = m.groupValues[2].toIntOrNull()
                val yearRaw = m.groupValues[3].toIntOrNull()
                val year = when {
                    yearRaw == null -> baseDate.year
                    yearRaw < 100 -> 2000 + yearRaw
                    else -> yearRaw
                }
                if (day != null && month != null && month in 1..12 && day in 1..31) {
                    targetDate = runCatching { LocalDate.of(year, month, day) }.getOrNull()
                    if (targetDate != null) phrases += m.value
                }
            }
        }

        if (targetDate == null) {
            DATE_TARIKH.find(canon)?.let { m ->
                val day = m.groupValues[1].toIntOrNull()
                if (day != null && day in 1..31) {
                    val ym = java.time.YearMonth.from(baseDate)
                    var candidate = runCatching { LocalDate.of(baseDate.year, baseDate.month, day.coerceAtMost(ym.lengthOfMonth())) }.getOrNull()
                    if (candidate != null && candidate.isBefore(baseDate)) {
                        val nextYm = ym.plusMonths(1)
                        candidate = runCatching { LocalDate.of(nextYm.year, nextYm.month, day.coerceAtMost(nextYm.lengthOfMonth())) }.getOrNull()
                    }
                    if (candidate != null) {
                        targetDate = candidate
                        phrases += m.value
                    }
                }
            }
        }

        if (targetDate == null) {
            for ((word, dow) in DAY_WORD_MAP) {
                if (Regex("""\b$word\b""").containsMatchIn(canon)) {
                    val isNext = Regex("""\bnext\s+$word\b""").containsMatchIn(canon)
                    var d = baseDate.with(TemporalAdjusters.nextOrSame(dow))
                    if (isNext && !d.isAfter(baseDate.plusDays(6))) {
                        d = d.plusWeeks(1)
                    } else if (d == baseDate) {
                        d = d.plusWeeks(1)
                    }
                    targetDate = d
                    phrases += word
                    break
                }
            }
        }

        val (targetTime, timePhrase) = extractTime(canon)
        if (timePhrase != null) phrases += timePhrase

        if (targetDate == null && targetTime == null) return null

        val resolvedDate = targetDate ?: run {
            // Time-only mention: assume today if still in the future, else tomorrow.
            val todayCandidate = ZonedDateTime.of(baseDate, targetTime!!, zoneId)
            if (todayCandidate.isAfter(anchorZdt)) baseDate else baseDate.plusDays(1)
        }
        val resolvedTime = targetTime ?: if (phrases.contains("weekend")) LocalTime.of(10, 0) else LocalTime.of(18, 0)
        val resultZdt = ZonedDateTime.of(resolvedDate, resolvedTime, zoneId)

        return ChronoMatch(
            dueAtEpochMs = resultZdt.toInstant().toEpochMilli(),
            matchedPhrase = phrases.joinToString(" ").trim()
        )
    }

    private fun extractTime(canon: String): Pair<LocalTime?, String?> {
        val cleanedCanon = canon.replace(Regex("""\bgood\s+(?:morning|afternoon|evening|night)\b"""), "")
        val hasMorning = Regex("""\b(subah|morning)\b""").containsMatchIn(cleanedCanon)
        val hasAfternoon = Regex("""\b(dopahar|afternoon)\b""").containsMatchIn(cleanedCanon)
        val hasEveningOrNight = Regex("""\b(shaam|raat|evening|night|tonight)\b""").containsMatchIn(cleanedCanon)

        AM_PM_TIME.find(canon)?.let { m ->
            var hour = m.groupValues[1].toIntOrNull() ?: return null to null
            val min = m.groupValues[2].toIntOrNull() ?: 0
            val amPm = m.groupValues[3]
            if (hour in 1..12 && min in 0..59) {
                if ((amPm == "pm" || amPm == "noon") && hour != 12) hour += 12
                if (amPm == "am" && hour == 12) hour = 0
                val normPhrase = if (amPm == "noon") "12:00 PM" else m.value
                return LocalTime.of(hour, min) to normPhrase
            }
        }

        HINGLISH_BAJE.find(canon)?.let { m ->
            var hour = m.groupValues[1].toIntOrNull() ?: return null to null
            val min = m.groupValues[2].toIntOrNull() ?: 0
            if (hour in 1..23 && min in 0..59) {
                if (hour <= 12) {
                    hour = when {
                        hasMorning -> if (hour == 12) 0 else hour
                        hasEveningOrNight -> if (hour < 12) hour + 12 else 12
                        // Heuristic: 1..7 baje without "subah" is usually PM; 8..11 defaults to AM.
                        hour in 1..7 -> hour + 12
                        else -> hour
                    }
                }
                val prefix = when {
                    hasMorning -> "subah "
                    hasEveningOrNight -> if (canon.contains("raat")) "raat " else "shaam "
                    else -> ""
                }
                return LocalTime.of(hour, min) to "$prefix${m.value}".trim()
            }
        }

        COLON_24H.find(canon)?.let { m ->
            val hour = m.groupValues[1].toIntOrNull() ?: return null to null
            val min = m.groupValues[2].toIntOrNull() ?: 0
            return LocalTime.of(hour, min) to m.value
        }

        return when {
            Regex("""\beod\b""").containsMatchIn(cleanedCanon) -> LocalTime.of(18, 0) to "EOD"
            Regex("""\bmidnight\b""").containsMatchIn(cleanedCanon) -> LocalTime.of(23, 59) to "midnight"
            Regex("""\b(before\s+night|tonight|raat)\b""").containsMatchIn(cleanedCanon) -> LocalTime.of(21, 0) to "raat"
            Regex("""\b(shaam|evening)\b""").containsMatchIn(cleanedCanon) -> LocalTime.of(18, 0) to "shaam"
            hasAfternoon -> LocalTime.of(14, 0) to "dopahar"
            hasMorning -> LocalTime.of(9, 0) to "subah"
            else -> null to null
        }
    }
}
