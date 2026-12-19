package com.briefradar.app.capture

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Parses WhatsApp "Export Chat" text files (.txt or extracted from .zip):
 * - "17/12/26, 14:35 - Sender: Message"
 * - "17/12/2026, 2:35\u202fpm - Sender: Message"
 * - "[17/12/26, 14:35:08] Sender: Message"
 */
object WhatsAppExportParser {

    private val DASH_LINE_RX = Regex(
        """^(\d{1,2})/(\d{1,2})/(\d{2,4}),\s+(\d{1,2}):(\d{2})(?::(\d{2}))?(?:[\s\u202f]*(am|pm))?\s+-\s+(.+?):\s+(.*)$""",
        RegexOption.IGNORE_CASE
    )

    private val BRACKET_LINE_RX = Regex(
        """^\[(\d{1,2})/(\d{1,2})/(\d{2,4}),\s+(\d{1,2}):(\d{2})(?::(\d{2}))?(?:[\s\u202f]*(am|pm))?]\s+(.+?):\s+(.*)$""",
        RegexOption.IGNORE_CASE
    )

    private val SYSTEM_LINE_PREFIX_RX = Regex(
        """^(?:\[?\d{1,2}/\d{1,2}/\d{2,4},\s+\d{1,2}:\d{2})"""
    )

    private val IGNORED_BODIES = setOf(
        "<media omitted>",
        "null",
        "this message was deleted",
        "you deleted this message",
        "waiting for this message"
    )

    fun parse(
        rawContent: String,
        chatTitle: String = "Exported Chat",
        maxRecentMessages: Int = 250,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): List<ExtractedMessage> {
        val normalizedTitle = chatTitle
            .removePrefix("WhatsApp Chat with ")
            .removeSuffix(".txt")
            .removeSuffix(".zip")
            .trim()
            .ifEmpty { "Exported Chat" }
        val chatKey = NotificationExtractor.buildChatKey(SupportedApps.WHATSAPP, normalizedTitle)

        val messages = mutableListOf<ExtractedMessage>()
        val isGroup = true

        for (rawLine in rawContent.lineSequence()) {
            val line = rawLine.trimEnd('\r')
            if (line.isBlank()) continue

            val match = DASH_LINE_RX.matchEntire(line) ?: BRACKET_LINE_RX.matchEntire(line)
            if (match != null) {
                val p1 = match.groupValues[1].toIntOrNull() ?: continue
                val p2 = match.groupValues[2].toIntOrNull() ?: continue
                val yearRaw = match.groupValues[3].toIntOrNull() ?: continue
                val hourRaw = match.groupValues[4].toIntOrNull() ?: continue
                val min = match.groupValues[5].toIntOrNull() ?: continue
                val sec = match.groupValues[6].toIntOrNull() ?: 0
                val amPm = match.groupValues[7].lowercase()
                val sender = match.groupValues[8].trim()
                val body = match.groupValues[9].trim()

                if (body.lowercase() in IGNORED_BODIES) continue

                val postedAt = resolveEpoch(p1, p2, yearRaw, hourRaw, min, sec, amPm, zoneId)
                val contentHash = NotificationExtractor.computeContentHash(
                    SupportedApps.WHATSAPP,
                    normalizedTitle,
                    sender,
                    body
                )
                messages += ExtractedMessage(
                    dedupKey = NotificationExtractor.computeDedupKey(
                        SupportedApps.WHATSAPP,
                        chatKey,
                        sender,
                        body,
                        postedAt
                    ),
                    contentHash = contentHash,
                    normalizedBody = NotificationExtractor.normalizeBody(body),
                    sbnKey = "export_${messages.size}",
                    packageName = SupportedApps.WHATSAPP,
                    chatKey = chatKey,
                    chatTitle = normalizedTitle,
                    sender = sender,
                    text = body,
                    isGroup = isGroup,
                    postedAtMs = postedAt,
                    isDeletionNotice = false
                )
            } else if (!SYSTEM_LINE_PREFIX_RX.containsMatchIn(line) && messages.isNotEmpty()) {
                // Multi-line continuation of the previous message.
                val prev = messages.removeAt(messages.lastIndex)
                val mergedBody = "${prev.text}\n$line".trim()
                messages += prev.copy(
                    text = mergedBody,
                    normalizedBody = NotificationExtractor.normalizeBody(mergedBody),
                    contentHash = NotificationExtractor.computeContentHash(
                        SupportedApps.WHATSAPP,
                        normalizedTitle,
                        prev.sender,
                        mergedBody
                    ),
                    dedupKey = NotificationExtractor.computeDedupKey(
                        SupportedApps.WHATSAPP,
                        chatKey,
                        prev.sender,
                        mergedBody,
                        prev.postedAtMs
                    )
                )
            }
        }

        return if (messages.size > maxRecentMessages) {
            messages.takeLast(maxRecentMessages)
        } else {
            messages
        }
    }

    private fun resolveEpoch(
        p1: Int,
        p2: Int,
        yearRaw: Int,
        hourRaw: Int,
        min: Int,
        sec: Int,
        amPm: String,
        zoneId: ZoneId
    ): Long {
        val year = if (yearRaw < 100) 2000 + yearRaw else yearRaw
        val (day, month) = if (p2 > 12 && p1 in 1..12) p2 to p1 else p1 to p2
        val hour = when (amPm) {
            "pm" -> if (hourRaw < 12) hourRaw + 12 else 12
            "am" -> if (hourRaw == 12) 0 else hourRaw
            else -> hourRaw
        }.coerceIn(0, 23)

        val date = runCatching { LocalDate.of(year, month.coerceIn(1, 12), day.coerceIn(1, 31)) }
            .getOrElse { LocalDate.now(zoneId) }
        val time = LocalTime.of(hour, min.coerceIn(0, 59), sec.coerceIn(0, 59))
        return ZonedDateTime.of(date, time, zoneId).toInstant().toEpochMilli()
    }
}
