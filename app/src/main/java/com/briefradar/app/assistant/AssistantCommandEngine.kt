package com.briefradar.app.assistant

import android.content.Context
import com.briefradar.app.ai.LlmInferenceQueue
import com.briefradar.app.ai.LlmOutputValidator
import com.briefradar.app.ai.LlmPriority
import com.briefradar.app.data.db.BriefBucket
import com.briefradar.app.data.db.BriefItemEntity
import com.briefradar.app.nlp.HinglishCanonicalizer
import com.briefradar.app.nlp.HinglishChronoParser
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

sealed interface AssistantAction {
    data class SetAlarm(
        val hour: Int,
        val minute: Int,
        val label: String,
        val reply: String
    ) : AssistantAction

    data class StartFocus(
        val minutes: Int,
        val enableDnd: Boolean,
        val reply: String
    ) : AssistantAction

    data class Reschedule(
        val taskQuery: String,
        val shiftMinutes: Int?,
        val newTimeHint: String?,
        val reply: String
    ) : AssistantAction

    data class AddTask(
        val headline: String,
        val bucket: BriefBucket,
        val timeHint: String?,
        val isImportant: Boolean,
        val reply: String
    ) : AssistantAction

    data class DraftReply(
        val contactQuery: String,
        val intent: String,
        val reply: String
    ) : AssistantAction

    data class AskMemory(
        val searchTerms: List<String>,
        val reply: String
    ) : AssistantAction
}

object AssistantCommandEngine {

    private val EVENT_TIME_FMT = DateTimeFormatter.ofPattern("EEE h:mm a", Locale.US)

    private val ACTION_RX = Regex(""""action"\s*:\s*"([A-Z_]+)"""", RegexOption.IGNORE_CASE)
    private val HOUR_RX = Regex(""""hour"\s*:\s*(\d{1,2})""")
    private val MIN_RX = Regex(""""minute"\s*:\s*(\d{1,2})""")
    private val MINUTES_RX = Regex(""""minutes"\s*:\s*(\d{1,3})""")
    private val SHIFT_MIN_RX = Regex(""""shift_minutes"\s*:\s*(-?\d{1,4})""")
    private val DND_RX = Regex(""""enable_dnd"\s*:\s*(true|false)""", RegexOption.IGNORE_CASE)
    private val IMPORTANT_RX = Regex(""""is_important"\s*:\s*(true|false)""", RegexOption.IGNORE_CASE)
    private val LABEL_RX = Regex(""""label"\s*:\s*"([^"\\]*(?:\\.[^"\\]*)*)"""")
    private val REPLY_RX = Regex(""""reply"\s*:\s*"([^"\\]*(?:\\.[^"\\]*)*)"""")
    private val TASK_QUERY_RX = Regex(""""task_query"\s*:\s*"([^"\\]*(?:\\.[^"\\]*)*)"""")
    private val HEADLINE_RX = Regex(""""headline"\s*:\s*"([^"\\]*(?:\\.[^"\\]*)*)"""")
    private val BUCKET_RX = Regex(""""bucket"\s*:\s*"([A-Z_]+)"""", RegexOption.IGNORE_CASE)
    private val CONTACT_QUERY_RX = Regex(""""contact_query"\s*:\s*"([^"\\]*(?:\\.[^"\\]*)*)"""")
    private val INTENT_RX = Regex(""""intent"\s*:\s*"([^"\\]*(?:\\.[^"\\]*)*)"""")
    private val NEW_TIME_RX = Regex(""""new_time_hint"\s*:\s*(null|"([^"\\]*(?:\\.[^"\\]*)*)")""", RegexOption.IGNORE_CASE)
    private val TIME_HINT_RX = Regex(""""time_hint"\s*:\s*(null|"([^"\\]*(?:\\.[^"\\]*)*)")""", RegexOption.IGNORE_CASE)
    private val SEARCH_TERMS_RX = Regex(""""search_terms"\s*:\s*\[([^\]]*)\]""")

    private val ROUTER_SYSTEM_INSTRUCTION = """
        You are BriefRadar's offline Android assistant router.
        Convert the user's English/Hinglish command into ONE compact JSON object matching exactly one schema:
        1. {"action":"SET_ALARM","hour":9,"minute":30,"label":"Tomorrow lab","reply":"Alarm set for 9:30 AM."}
        2. {"action":"START_FOCUS","minutes":45,"enable_dnd":true,"reply":"Focus locked for 45 minutes."}
        3. {"action":"RESCHEDULE","task_query":"ppt","shift_minutes":60,"new_time_hint":null,"reply":"Shifted PPT block by 1 hour."}
        4. {"action":"ADD_TASK","headline":"Submit assignment","bucket":"DEADLINE|ASSIGNED|PLAN","time_hint":"tomorrow 5pm","is_important":true,"reply":"Added to your schedule."}
        5. {"action":"DRAFT_REPLY","contact_query":"Buzz","intent":"tell him I will send it by evening","reply":"Drafted reply for Buzz."}
        6. {"action":"ASK_MEMORY","search_terms":["lab","maam","room"],"reply":""}
        Return ONLY valid JSON with no markdown or extra text.
    """.trimIndent()

    suspend fun routeCommand(
        context: Context,
        rawCommand: String,
        upcomingEvents: List<BriefItemEntity>,
        nowMs: Long = System.currentTimeMillis()
    ): AssistantAction {
        val zone = ZoneId.systemDefault()
        val nowZdt = Instant.ofEpochMilli(nowMs).atZone(zone)
        val compactEvents = upcomingEvents.take(8).joinToString("\n") { ev ->
            val evTime = (ev.eventStartMillis ?: ev.dueAtEpoch ?: ev.scheduledStartMillis)?.let {
                Instant.ofEpochMilli(it).atZone(zone).format(EVENT_TIME_FMT)
            } ?: (ev.timePhrase ?: "unscheduled")
            """{"id":${ev.id},"headline":"${ev.summary.replace("\"", "'")}","bucket":"${ev.bucket.name}","time":"$evTime","from":"${ev.sender}"}"""
        }

        val prompt = buildString {
            appendLine("Now: ${nowZdt.toLocalDate()} ${nowZdt.dayOfWeek} ${nowZdt.toLocalTime().withSecond(0).withNano(0)}")
            if (compactEvents.isNotEmpty()) {
                appendLine("Upcoming events:")
                appendLine(compactEvents)
            }
            appendLine("Command: \"${rawCommand.trim()}\"")
            append("JSON:")
        }

        val llmRaw = LlmInferenceQueue.runPrompt(
            context = context,
            priority = LlmPriority.HIGH,
            systemInstruction = ROUTER_SYSTEM_INSTRUCTION,
            userPrompt = prompt,
            temperature = 0.1,
            maxTokens = 160,
            timeoutMs = 8_000L
        )

        val routerContext = "$rawCommand\n$compactEvents"
        val parsed = llmRaw
            ?.takeIf { LlmOutputValidator.isValid(it, routerContext) }
            ?.let { parseActionJson(it, rawCommand, nowMs) }
        return parsed ?: routeDeterministically(rawCommand, nowMs)
    }

    fun parseActionJson(
        rawOutput: String,
        originalCommand: String,
        nowMs: Long = System.currentTimeMillis()
    ): AssistantAction? {
        val cleaned = rawOutput.replace("```json", "").replace("```", "").trim()
        val action = ACTION_RX.find(cleaned)?.groupValues?.get(1)?.uppercase() ?: return null
        val reply = REPLY_RX.find(cleaned)?.groupValues?.get(1)?.trim().orEmpty()

        return when (action) {
            "SET_ALARM" -> {
                val h = HOUR_RX.find(cleaned)?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(0, 23)
                val m = MIN_RX.find(cleaned)?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(0, 59) ?: 0
                if (h == null) return null
                val label = LABEL_RX.find(cleaned)?.groupValues?.get(1)?.takeIf { it.isNotBlank() } ?: "Noted Alarm"
                val finalReply = reply.ifBlank { String.format(Locale.US, "Alarm set for %02d:%02d.", h, m) }
                AssistantAction.SetAlarm(h, m, label, finalReply)
            }

            "START_FOCUS" -> {
                val mins = MINUTES_RX.find(cleaned)?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(5, 180) ?: 25
                val dnd = DND_RX.find(cleaned)?.groupValues?.get(1)?.equals("true", ignoreCase = true) ?: true
                AssistantAction.StartFocus(mins, dnd, reply.ifBlank { "Focus locked for $mins minutes." })
            }

            "RESCHEDULE" -> {
                val query = TASK_QUERY_RX.find(cleaned)?.groupValues?.get(1)?.trim().orEmpty()
                val shift = SHIFT_MIN_RX.find(cleaned)?.groupValues?.get(1)?.toIntOrNull()
                val newTime = NEW_TIME_RX.find(cleaned)?.groupValues?.getOrNull(2)?.takeIf { it.isNotBlank() && !it.equals("null", true) }
                if (query.isEmpty() && shift == null && newTime == null) return null
                AssistantAction.Reschedule(
                    taskQuery = query,
                    shiftMinutes = shift ?: if (newTime == null) 60 else null,
                    newTimeHint = newTime,
                    reply = reply.ifBlank { "Updated schedule." }
                )
            }

            "ADD_TASK" -> {
                val headline = HEADLINE_RX.find(cleaned)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() } ?: return null
                val bucketTok = BUCKET_RX.find(cleaned)?.groupValues?.get(1)?.uppercase() ?: "ASSIGNED"
                val bucket = when {
                    bucketTok.contains("DEADLINE") -> BriefBucket.DEADLINE
                    bucketTok.contains("PLAN") -> BriefBucket.PLAN_DECISION
                    bucketTok.contains("REMIND") -> BriefBucket.REMINDER
                    else -> BriefBucket.ASSIGNED
                }
                val hint = TIME_HINT_RX.find(cleaned)?.groupValues?.getOrNull(2)?.takeIf { it.isNotBlank() && !it.equals("null", true) }
                val imp = IMPORTANT_RX.find(cleaned)?.groupValues?.get(1)?.equals("true", true) ?: (bucket == BriefBucket.DEADLINE)
                AssistantAction.AddTask(headline, bucket, hint, imp, reply.ifBlank { "Added \"$headline\"." })
            }

            "DRAFT_REPLY" -> {
                val contact = CONTACT_QUERY_RX.find(cleaned)?.groupValues?.get(1)?.trim().orEmpty()
                val intent = INTENT_RX.find(cleaned)?.groupValues?.get(1)?.trim().orEmpty()
                AssistantAction.DraftReply(
                    contactQuery = contact,
                    intent = intent.ifBlank { originalCommand },
                    reply = reply.ifBlank { "Drafted reply." }
                )
            }

            "ASK_MEMORY" -> {
                val rawTerms = SEARCH_TERMS_RX.find(cleaned)?.groupValues?.get(1).orEmpty()
                val terms = Regex(""""([^"]+)"""").findAll(rawTerms)
                    .map { it.groupValues[1].trim() }
                    .filter { it.isNotEmpty() }
                    .toList()
                    .ifEmpty { extractSearchTerms(originalCommand) }
                AssistantAction.AskMemory(terms, reply)
            }

            else -> null
        }
    }

    fun routeDeterministically(rawCommand: String, nowMs: Long = System.currentTimeMillis()): AssistantAction {
        val canon = HinglishCanonicalizer.canonicalize(rawCommand.trim())
        val lower = canon.lowercase()

        // 1. Focus / DND
        if (Regex("""\b(focus|pomodoro|dnd|do\s+not\s+disturb|padhai\s+mode)\b""").containsMatchIn(lower)) {
            val mins = Regex("""\b(\d{1,3})\s*(?:m|min|mins|minute|minutes|hr|hour)\b""").find(lower)?.let { m ->
                val v = m.groupValues[1].toIntOrNull() ?: 25
                if (m.value.contains("hr") || m.value.contains("hour")) v * 60 else v
            }?.coerceIn(5, 180) ?: 25
            return AssistantAction.StartFocus(mins, enableDnd = true, reply = "Focus locked for $mins minutes.")
        }

        // 2. Alarm
        if (Regex("""\b(alarm|uthana|jago|wake\s+me)\b""").containsMatchIn(lower)) {
            val parsed = HinglishChronoParser.parse(rawCommand, nowMs)
            val zdt = Instant.ofEpochMilli(parsed?.dueAtEpochMs ?: (nowMs + 60L * 60_000L))
                .atZone(ZoneId.systemDefault())
            val label = rawCommand.replace(Regex("""^(?:set\s+an?\s+alarm(?:\s+for)?|alarm\s+laga\s+do)\s*""", RegexOption.IGNORE_CASE), "")
                .trim()
                .ifBlank { "Noted Alarm" }
                .take(40)
            val amPm = if (zdt.hour >= 12) "PM" else "AM"
            val h12 = if (zdt.hour % 12 == 0) 12 else zdt.hour % 12
            return AssistantAction.SetAlarm(
                hour = zdt.hour,
                minute = zdt.minute,
                label = label,
                reply = String.format(Locale.US, "Alarm set for %d:%02d %s.", h12, zdt.minute, amPm)
            )
        }

        // 3. Draft reply
        if (Regex("""\b(reply|respond|message\s+(?:back|to)|bata\s+de|bol\s+de|msg\s+kar)\b""").containsMatchIn(lower)) {
            val contactMatch = Regex("""(?:to|for|ko)\s+([a-zA-Z0-9_]{2,20})""", RegexOption.IGNORE_CASE).find(rawCommand)
            val contact = contactMatch?.groupValues?.get(1) ?: ""
            return AssistantAction.DraftReply(
                contactQuery = contact,
                intent = rawCommand,
                reply = if (contact.isNotBlank()) "Drafted reply for $contact." else "Drafted reply."
            )
        }

        // 4. Reschedule / shift
        if (Regex("""\b(shift|reschedule|postpone|prepone|push|move|aage\s+badha|badha\s+de)\b""").containsMatchIn(lower)) {
            val shiftMin = Regex("""\b(\d{1,3})\s*(?:m|min|mins|hr|hrs|hour|hours)\b""").find(lower)?.let { m ->
                val v = m.groupValues[1].toIntOrNull() ?: 60
                if (m.value.contains("h")) v * 60 else v
            }
            val chrono = HinglishChronoParser.parse(rawCommand, nowMs)
            val stop = setOf("shift", "reschedule", "postpone", "move", "push", "by", "to", "for", "min", "mins", "hour", "hours", "kar", "de")
            val words = Regex("""[a-zA-Z0-9]+""").findAll(lower).map { it.value }.filter { it.length >= 3 && it !in stop && it.toIntOrNull() == null }.toList()
            return AssistantAction.Reschedule(
                taskQuery = words.firstOrNull().orEmpty(),
                shiftMinutes = if (chrono == null) (shiftMin ?: 60) else shiftMin,
                newTimeHint = chrono?.matchedPhrase,
                reply = "Rescheduled matching task."
            )
        }

        // 5. Question / Memory search
        if (lower.endsWith("?") ||
            Regex("""\b(what|when|where|who|did|kya|kab|kahaan|kahan|kaun|bola|mangwaya|ma'am|mam|sir|status)\b""").containsMatchIn(lower)
        ) {
            return AssistantAction.AskMemory(
                searchTerms = extractSearchTerms(rawCommand),
                reply = ""
            )
        }

        // 6. Fallback: Add task or personal reminder
        val chrono = HinglishChronoParser.parse(rawCommand, nowMs)
        val isDeadline = Regex("""\b(exam|test|quiz|viva|submit|submission|deadline|last\s+date|assignment)\b""").containsMatchIn(lower)
        val isReminder = Regex("""\b(remind(?:\s+me)?|reminder|remember|don'?t\s+forget|bring|carry|pack|buy|pay|recharge|yaad|bhulna|leke)\b""").containsMatchIn(lower)
        val fallbackBucket = when {
            isDeadline -> BriefBucket.DEADLINE
            isReminder -> BriefBucket.REMINDER
            else -> BriefBucket.ASSIGNED
        }
        return AssistantAction.AddTask(
            headline = rawCommand.trim().take(60),
            bucket = fallbackBucket,
            timeHint = chrono?.matchedPhrase,
            isImportant = isDeadline || Regex("""\b(important|urgent|lab|presentation)\b""").containsMatchIn(lower),
            reply = if (isReminder) "Added reminder." else "Added to your schedule."
        )
    }

    suspend fun generateReplyDrafts(
        context: Context,
        senderName: String,
        incomingMessage: String,
        userIntent: String? = null
    ): Pair<String, String> {
        val sys = """
            Generate 2 short, natural WhatsApp reply drafts matching the sender's language (Hinglish if Hinglish, English if English).
            Draft 1: quick confirm/commit. Draft 2: polite defer/ask for time.
            Reply ONLY JSON: {"draft1":"...","draft2":"..."}
        """.trimIndent()
        val prompt = buildString {
            appendLine("Sender: $senderName")
            appendLine("Incoming: \"${incomingMessage.take(220)}\"")
            if (!userIntent.isNullOrBlank()) {
                appendLine("User intent: \"${userIntent.take(160)}\"")
            }
            append("JSON:")
        }
        val raw = LlmInferenceQueue.runPrompt(
            context = context,
            priority = LlmPriority.HIGH,
            systemInstruction = sys,
            userPrompt = prompt,
            temperature = 0.3,
            maxTokens = 140,
            timeoutMs = 8_000L
        )
        if (!raw.isNullOrBlank() && LlmOutputValidator.isValid(raw, incomingMessage)) {
            val d1 = Regex(""""draft1"\s*:\s*"([^"\\]*(?:\\.[^"\\]*)*)"""").find(raw)?.groupValues?.get(1)?.trim()
            val d2 = Regex(""""draft2"\s*:\s*"([^"\\]*(?:\\.[^"\\]*)*)"""").find(raw)?.groupValues?.get(1)?.trim()
            if (!d1.isNullOrBlank() && !d2.isNullOrBlank() &&
                LlmOutputValidator.isValid(d1, incomingMessage) &&
                LlmOutputValidator.isValid(d2, incomingMessage)
            ) {
                return d1 to d2
            }
        }

        val isHinglish = Regex("""\b(bhai|yaar|kal|kl|kr|kar|bhej|hogi|hai|bna|bana|tu|mam|sir|aaj|aj)\b""", RegexOption.IGNORE_CASE)
            .containsMatchIn(incomingMessage)
        return if (isHinglish) {
            "Haan kar dunga, time pe bhej deta hu." to "Abhi thoda busy hu, shaam tak update karta hu."
        } else {
            "Got it, I'll take care of it shortly." to "Thanks for the heads-up — I'll send an update by evening."
        }
    }

    fun extractSearchTerms(query: String): List<String> {
        val stop = setOf(
            "what", "did", "when", "where", "who", "is", "my", "the", "about", "say", "said",
            "ne", "kya", "kab", "tha", "thi", "ke", "baare", "mein", "me", "for", "and", "to"
        )
        return Regex("""[a-zA-Z0-9']+""").findAll(query.lowercase())
            .map { it.value.replace("'", "") }
            .filter { it.length >= 2 && it !in stop }
            .distinct()
            .take(6)
            .toList()
    }
}
