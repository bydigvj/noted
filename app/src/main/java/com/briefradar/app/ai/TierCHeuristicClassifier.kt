package com.briefradar.app.ai

import com.briefradar.app.data.db.BriefBucket
import com.briefradar.app.data.db.InferenceTier

/**
 * Universal Tier C fallback engine (~0 MB extra memory, ~1-2 ms/burst).
 * Combines Stage 1 Hinglish/English intent scoring, identity grounding,
 * and extractive cleanup so BriefRadar works accurately on every device on Day 1.
 */
class TierCHeuristicClassifier : TriageEngine {

    override val tier: InferenceTier = InferenceTier.TIER_C_ON_DEVICE

    override suspend fun classifyBatch(bursts: List<BurstContext>): List<TriagePrediction?> {
        return bursts.map { classifySingle(it) }
    }

    fun classifySingle(ctx: BurstContext): TriagePrediction? {
        val s1 = ctx.stage1
        val bucket = s1.hintBucket ?: return null

        // Suppress low-confidence group chatter unless user was explicitly addressed or deadline/plan signal detected.
        val minThreshold = when {
            !ctx.burst.isGroup -> 0.35f
            bucket == BriefBucket.DEADLINE -> 0.42f
            ctx.burst.isGroup && !s1.userAddressed && bucket == BriefBucket.ASSIGNED -> 0.65f
            else -> 0.40f
        }
        if (s1.totalScore < minThreshold) return null

        val lastMsg = ctx.burst.messages.last()
        val summary = buildConciseSummary(
            sender = lastMsg.sender,
            rawText = ctx.burst.messages.joinToString(" ") { it.text },
            bucket = bucket,
            isGroup = ctx.burst.isGroup
        )

        return TriagePrediction(
            bucket = bucket,
            summary = summary,
            timePhrase = s1.chronoMatch?.matchedPhrase,
            confidence = (0.55f + s1.totalScore * 0.35f).coerceIn(0.55f, 0.90f),
            producedByTier = InferenceTier.TIER_C_ON_DEVICE
        )
    }

    private fun buildConciseSummary(
        sender: String,
        rawText: String,
        bucket: BriefBucket,
        isGroup: Boolean
    ): String {
        val cleaned = rawText
            .replace(Regex("""@\S+"""), "")
            .replace(Regex("""^(?:hey|hi|hello|bhai|yaar|bro|guys|listen|sun)\b[\s,:-]*""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .take(96)

        val prefix = when (bucket) {
            BriefBucket.ASSIGNED -> if (isGroup) "$sender asked you: " else "$sender: "
            BriefBucket.PLAN_DECISION -> "Plan check: "
            BriefBucket.DEADLINE -> "Deadline: "
            BriefBucket.REMINDER -> "Reminder: "
        }

        val combined = "$prefix$cleaned"
        return if (combined.length > 110) combined.take(107) + "..." else combined
    }
}
