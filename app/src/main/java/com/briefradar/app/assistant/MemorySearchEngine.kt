package com.briefradar.app.assistant

import android.content.Context
import com.briefradar.app.ai.LlmInferenceQueue
import com.briefradar.app.ai.LlmOutputValidator
import com.briefradar.app.ai.LlmPriority
import com.briefradar.app.data.db.BriefRadarDatabase
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class MemorySourceSnippet(
    val id: String,
    val sender: String,
    val chatTitle: String,
    val timeLabel: String,
    val text: String
)

data class MemoryRagAnswer(
    val answer: String,
    val sources: List<MemorySourceSnippet>,
    val usedLlm: Boolean
)

/**
 * On-device local RAG over stored SQLite raw notifications and open/scheduled BriefItems
 * across the last 14 days, feeding strictly top 5 relevant snippets to the active Local LLM.
 */
object MemorySearchEngine {

    private const val WINDOW_14_DAYS_MS = 14L * 24L * 60L * 60_000L
    private val SNIPPET_TIME_FMT = DateTimeFormatter.ofPattern("dd MMM h:mm a", Locale.US)

    suspend fun answerQuestion(
        context: Context,
        question: String,
        searchTerms: List<String>,
        nowMs: Long = System.currentTimeMillis()
    ): MemoryRagAnswer {
        val db = BriefRadarDatabase.getInstance(context)
        val sinceMs = nowMs - WINDOW_14_DAYS_MS
        val zone = ZoneId.systemDefault()

        val rawMatches = db.rawNotificationDao().getRecentSince(sinceMs, limit = 250)
        val briefMatches = db.briefItemDao().getAllOpenItems()

        val terms = (searchTerms + AssistantCommandEngine.extractSearchTerms(question))
            .map { it.lowercase() }
            .distinct()
            .filter { it.length >= 2 }

        data class ScoredSnippet(val score: Int, val timestamp: Long, val snippet: MemorySourceSnippet)

        val candidates = mutableListOf<ScoredSnippet>()

        briefMatches.forEach { item ->
            val blob = "${item.summary} ${item.originalQuote} ${item.sender} ${item.chatTitle} ${item.timePhrase.orEmpty()}".lowercase()
            val hits = terms.count { blob.contains(it) }
            if (hits > 0 || terms.isEmpty()) {
                val ts = item.eventStartMillis ?: item.dueAtEpoch ?: item.scheduledStartMillis ?: item.updatedAt
                candidates += ScoredSnippet(
                    score = hits * 3 + if (item.isImportant) 2 else 0,
                    timestamp = ts,
                    snippet = MemorySourceSnippet(
                        id = "brief_${item.id}",
                        sender = item.sender,
                        chatTitle = item.chatTitle,
                        timeLabel = item.timePhrase ?: Instant.ofEpochMilli(ts).atZone(zone).format(SNIPPET_TIME_FMT),
                        text = "${item.summary} — ${item.originalQuote.take(140)}"
                    )
                )
            }
        }

        rawMatches.forEach { raw ->
            val blob = "${raw.text} ${raw.sender} ${raw.chatTitle}".lowercase()
            val hits = terms.count { blob.contains(it) }
            if (hits > 0) {
                candidates += ScoredSnippet(
                    score = hits * 2,
                    timestamp = raw.postedAt,
                    snippet = MemorySourceSnippet(
                        id = "raw_${raw.id}",
                        sender = raw.sender,
                        chatTitle = raw.chatTitle,
                        timeLabel = Instant.ofEpochMilli(raw.postedAt).atZone(zone).format(SNIPPET_TIME_FMT),
                        text = raw.text.take(160)
                    )
                )
            }
        }

        val top5 = candidates
            .sortedWith(compareByDescending<ScoredSnippet> { it.score }.thenByDescending { it.timestamp })
            .distinctBy { it.snippet.text.take(40).lowercase() }
            .take(5)
            .map { it.snippet }

        if (top5.isEmpty()) {
            return MemoryRagAnswer(
                answer = "Nothing found in your last 14 days of notifications matching that.",
                sources = emptyList(),
                usedLlm = false
            )
        }

        val snippetContext = top5.joinToString("\n") { s ->
            "[${s.sender} | ${s.timeLabel}] ${s.text}"
        }

        val sys = """
            Answer the user's question directly in 1–2 concise sentences using ONLY the retrieved messages below.
            Match the user's language (English or casual Hinglish). If unsure, state what the closest message says.
        """.trimIndent()
        val userPrompt = "Snippets:\n$snippetContext\n\nQuestion: $question\nAnswer:"

        val llmAnswer = LlmInferenceQueue.runPrompt(
            context = context,
            priority = LlmPriority.HIGH,
            systemInstruction = sys,
            userPrompt = userPrompt,
            temperature = 0.2,
            maxTokens = 140,
            timeoutMs = 8_000L
        )

        val validatedAnswer = llmAnswer?.takeIf { LlmOutputValidator.isValid(it, snippetContext) }
        val finalAnswer = validatedAnswer ?: run {
            val top = top5.first()
            "${top.sender} (${top.timeLabel}): ${top.text}"
        }

        return MemoryRagAnswer(
            answer = finalAnswer,
            sources = top5,
            usedLlm = validatedAnswer != null
        )
    }
}
