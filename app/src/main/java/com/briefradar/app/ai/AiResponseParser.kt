package com.briefradar.app.ai

import com.briefradar.app.data.db.BriefBucket

/**
 * Pure-Kotlin defensive parser for small quantized LLM outputs.
 * Handles markdown fences, trailing commentary, and malformed quotes gracefully.
 */
object AiResponseParser {

    private val IS_TASK_RX = Regex(""""is_task"\s*:\s*(true|false)""", RegexOption.IGNORE_CASE)
    private val BUCKET_RX = Regex(""""(?:bucket|b)"\s*:\s*"([A-Z_]+)"""", RegexOption.IGNORE_CASE)
    private val SUMMARY_RX = Regex(""""(?:headline|s)"\s*:\s*"([^"\\]*(?:\\.[^"\\]*)*)"""")
    private val TIME_RX = Regex(""""(?:time_hint|t)"\s*:\s*(null|"([^"\\]*(?:\\.[^"\\]*)*)")""", RegexOption.IGNORE_CASE)
    private val CONF_RX = Regex(""""c"\s*:\s*([0-9]+(?:\.[0-9]+)?)""")

    fun parse(rawOutput: String): TriagePrediction? {
        val cleaned = rawOutput
            .replace("```json", "")
            .replace("```", "")
            .trim()

        if (cleaned.isEmpty()) return null

        val isTaskExplicit = IS_TASK_RX.find(cleaned)?.groupValues?.get(1)?.equals("false", ignoreCase = true) == true
        if (isTaskExplicit) {
            return TriagePrediction(
                bucket = null,
                summary = "",
                timePhrase = null,
                confidence = CONF_RX.find(cleaned)?.groupValues?.get(1)?.toFloatOrNull() ?: 0.90f
            )
        }

        val bucketToken = BUCKET_RX.find(cleaned)?.groupValues?.get(1)?.uppercase()
            ?: detectFallbackBucket(cleaned)
            ?: return null

        if (bucketToken == "NONE" || bucketToken == "IGNORE") {
            return TriagePrediction(
                bucket = null,
                summary = "",
                timePhrase = null,
                confidence = CONF_RX.find(cleaned)?.groupValues?.get(1)?.toFloatOrNull() ?: 0.85f
            )
        }

        val bucket = when (bucketToken) {
            "ASSIGNED", "ASSIGNED_TO_YOU" -> BriefBucket.ASSIGNED
            "PLAN", "PLAN_DECISION", "PLANS" -> BriefBucket.PLAN_DECISION
            "DEADLINE", "HARD_DEADLINE", "DEADLINES" -> BriefBucket.DEADLINE
            "REMINDER", "REMINDERS" -> BriefBucket.REMINDER
            else -> return null
        }

        val summary = SUMMARY_RX.find(cleaned)?.groupValues?.get(1)
            ?.replace("\\\"", "\"")
            ?.trim()
            ?.take(140)
            ?: return null

        if (summary.isEmpty()) return null

        val rawTimeMatch = TIME_RX.find(cleaned)
        val timePhrase = rawTimeMatch?.groupValues?.getOrNull(2)
            ?.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }

        val confidence = CONF_RX.find(cleaned)?.groupValues?.get(1)?.toFloatOrNull()
            ?.coerceIn(0.1f, 1.0f)
            ?: 0.85f

        return TriagePrediction(
            bucket = bucket,
            summary = summary,
            timePhrase = timePhrase,
            confidence = confidence
        )
    }

    private fun detectFallbackBucket(text: String): String? {
        val firstLine = text.lineSequence().firstOrNull()?.uppercase() ?: return null
        return when {
            firstLine.startsWith("ASSIGNED") -> "ASSIGNED"
            firstLine.startsWith("PLAN") -> "PLAN_DECISION"
            firstLine.startsWith("DEADLINE") -> "DEADLINE"
            firstLine.startsWith("REMINDER") -> "REMINDER"
            firstLine.startsWith("NONE") || firstLine.startsWith("IGNORE") -> "IGNORE"
            else -> null
        }
    }
}
