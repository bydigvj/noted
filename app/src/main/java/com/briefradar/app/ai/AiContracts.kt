package com.briefradar.app.ai

import com.briefradar.app.capture.SupportedApps
import com.briefradar.app.data.db.BriefBucket
import com.briefradar.app.data.db.ContactTier
import com.briefradar.app.data.db.InferenceTier
import com.briefradar.app.data.db.SelfProfileEntity
import com.briefradar.app.nlp.MessageBurst
import com.briefradar.app.nlp.Stage1Result
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class BurstContext(
    val burst: MessageBurst,
    val stage1: Stage1Result,
    val profile: SelfProfileEntity?,
    val senderTier: ContactTier = ContactTier.NORMAL
)

data class TriagePrediction(
    val bucket: BriefBucket?,
    val summary: String,
    val timePhrase: String?,
    val confidence: Float,
    val producedByTier: InferenceTier = InferenceTier.TIER_C_ON_DEVICE
)

interface TriageEngine {
    val tier: InferenceTier
    suspend fun classifyBatch(bursts: List<BurstContext>): List<TriagePrediction?>
}

object PromptBuilder {

    private val TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd EEE HH:mm")

    val SYSTEM_INSTRUCTION = """
        You extract actionable tasks, plans, or deadlines from Hinglish/English WhatsApp and email messages for the User.
        Output ONLY valid JSON:
        {"is_task": boolean, "headline": "max 8 words using ONLY facts written in the message", "bucket": "DEADLINE|ASSIGNED|PLAN|IGNORE", "time_hint": "exact day/time phrase copied from the message or null"}

        Strict rules:
        1. NEVER invent a date, clock time, or event title not explicitly present in the message. If no clock time is written, return null for time_hint.
        2. If Chat Type is DM: treat any test, exam, quiz, submission, deadline, lab, meeting, plan, or request as is_task = true.
        3. If Chat Type is GROUP: capture group-wide broadcasts (test, exam, quiz, viva, lab, class, assignment, submission, holiday, meeting, visit, rescheduled, cancelled, everyone, all, sab, batch) OR messages mentioning User aliases. Ignore banter or tasks aimed only at another named person.
        4. Write a concise factual headline (max 8 words) using only details actually written in the message.
    """.trimIndent()

    private val BOILERPLATE_PREFIX_RX = Regex(
        """^(?:dear\s+(?:students?|all|sir/madam|sir|madam|folks|everyone)[,:\s-]*|hi\s+(?:all|everyone|students?)[,:\s-]*|hello\s+(?:all|everyone|students?)[,:\s-]*|this\s+is\s+to\s+inform\s+you\s+(?:that\s+)?|you\s+are\s+(?:hereby\s+)?informed\s+(?:that\s+)?|kindly\s+note\s+(?:that\s+)?|please\s+note\s+(?:that\s+)?|greetings(?:\s+from[^.!?\n]*)?[,:\s-]*)""",
        RegexOption.IGNORE_CASE
    )
    private val HIGH_SIGNAL_SENTENCE_RX = Regex(
        """\b(?:\d{1,2}(?::\d{2})?\s*(?:am|pm|noon|baje)|today|aaj|tomorrow|kal|kl|parso|room|floor|block|hall|cell|lab|visit|meet|submit|submission|deadline|exam|test|quiz|viva|interview|officials?)\b""",
        RegexOption.IGNORE_CASE
    )

    fun cleanNoticeForPrompt(rawText: String, maxChars: Int = 500): String {
        var cleaned = rawText
            .replace("\r\n", "\n")
            .replace(Regex("""\n{2,}"""), "\n")
            .trim()
        repeat(4) {
            val next = cleaned.replace(BOILERPLATE_PREFIX_RX, "").trim()
            cleaned = next
        }
        cleaned = cleaned.replace(Regex("""[ \t]{2,}"""), " ").trim()
        if (cleaned.length <= maxChars) return cleaned

        val sentences = cleaned.split(Regex("""(?<=[.!?\n])\s+"""))
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val prioritized = sentences.filter { HIGH_SIGNAL_SENTENCE_RX.containsMatchIn(it) }
        val pool = if (prioritized.isNotEmpty()) prioritized else sentences
        val out = StringBuilder()
        for (s in pool) {
            if (out.length + s.length + 1 > maxChars) break
            if (out.isNotEmpty()) out.append(' ')
            out.append(s)
        }
        return if (out.isNotEmpty()) out.toString() else cleaned.take(maxChars)
    }

    fun buildBurstPrompt(ctx: BurstContext): String {
        val userName = ctx.profile?.displayName?.takeIf { it.isNotBlank() } ?: "User"
        val aliases = buildList {
            ctx.profile?.displayName?.trim()?.takeIf { it.isNotBlank() }?.let { add(it) }
            ctx.profile?.aliasesCsv?.split(',')
                ?.map { it.trim() }
                ?.filter { it.isNotBlank() }
                ?.forEach { token -> if (none { it.equals(token, ignoreCase = true) }) add(token) }
        }
        val chatTypeLine = if (ctx.burst.isGroup) {
            "Chat Type: GROUP (User aliases: [${aliases.joinToString(", ")}])"
        } else {
            "Chat Type: DM"
        }
        val app = SupportedApps.displayNameFor(ctx.burst.packageName)
        val ts = Instant.ofEpochMilli(ctx.burst.latestPostedAt)
            .atZone(ZoneId.systemDefault())
            .format(TIME_FMT)

        val compactRaw = if (ctx.burst.messages.size == 1) {
            ctx.burst.messages.first().text
        } else {
            ctx.burst.combinedTranscript()
        }
        val compactMsg = cleanNoticeForPrompt(compactRaw)
        val tierHint = if (ctx.senderTier != ContactTier.NORMAL) " | Sender Tier: ${ctx.senderTier.name}" else ""

        return buildString {
            appendLine("$chatTypeLine | App: $app | Chat: ${ctx.burst.chatTitle} | Sender: ${ctx.burst.primarySender()}$tierHint | Time: $ts | User: $userName")
            appendLine("[${if (ctx.burst.isGroup) "GROUP" else "DM"}] \"$compactMsg\"")
            append("JSON:")
        }
    }
}
