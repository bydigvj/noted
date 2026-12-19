package com.briefradar.app.ai

/**
 * Quarantine guard for on-demand Local LLM outputs (Command Bar, RAG Memory, Reply Drafts).
 * Rejects looping generations, repeated n-grams, unmatched quotes, or ungrounded clock times
 * so callers immediately fall back to deterministic Kotlin.
 */
object LlmOutputValidator {

    private val WORD_RX = Regex("""[a-zA-Z0-9']+""")
    private val CLOCK_HOUR_RX = Regex("""\b(\d{1,2})(?::(\d{2}))?\s*(am|pm|baje|noon)\b""", RegexOption.IGNORE_CASE)

    fun isValid(output: String?, sourceContext: String = ""): Boolean {
        val text = output?.trim().orEmpty()
        if (text.isEmpty()) return false

        // 1. Reject repeated identical non-empty lines
        val lines = text.lineSequence().map { it.trim() }.filter { it.length >= 6 }.toList()
        if (lines.size != lines.distinct().size) return false

        // 2. Reject repeating 3+ word n-grams (> 2 occurrences) indicating generation loops
        val words = WORD_RX.findAll(text.lowercase()).map { it.value }.toList()
        if (words.size >= 6) {
            val trigramCounts = HashMap<String, Int>()
            for (i in 0..(words.size - 3)) {
                val tri = "${words[i]} ${words[i + 1]} ${words[i + 2]}"
                val count = (trigramCounts[tri] ?: 0) + 1
                if (count > 2) return false
                trigramCounts[tri] = count
            }
        }

        // 3. Reject stray unmatched double-quotes outside valid balanced text
        val unescapedQuotes = Regex("""(?<!\\)"""").findAll(text).count()
        if (unescapedQuotes % 2 != 0) return false

        // 4. When sourceContext is supplied, reject invented clock hours absent from sourceContext
        if (sourceContext.isNotBlank()) {
            val allowedHours = extractClockHours(sourceContext) + extractSoftClockHours(sourceContext)
            val outputHours = extractClockHours(text)
            if (outputHours.any { h -> h !in allowedHours && (h + 12) !in allowedHours }) {
                return false
            }
        }

        return true
    }

    private fun extractClockHours(text: String): Set<Int> {
        val hours = mutableSetOf<Int>()
        CLOCK_HOUR_RX.findAll(text).forEach { m ->
            val h = m.groupValues[1].toIntOrNull() ?: return@forEach
            hours += h
            if (h in 1..11 && m.groupValues[3].equals("pm", ignoreCase = true)) {
                hours += (h + 12)
            }
        }
        return hours
    }

    private fun extractSoftClockHours(text: String): Set<Int> {
        val soft = mapOf(
            "subah" to 9, "morning" to 9,
            "dopahar" to 14, "afternoon" to 14,
            "shaam" to 18, "evening" to 18, "eod" to 18,
            "raat" to 21, "tonight" to 21, "night" to 21
        )
        return soft.filterKeys { Regex("""\b$it\b""", RegexOption.IGNORE_CASE).containsMatchIn(text) }
            .values
            .flatMap { listOf(it, if (it > 12) it - 12 else it) }
            .toSet()
    }
}
