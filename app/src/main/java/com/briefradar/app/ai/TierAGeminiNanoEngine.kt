package com.briefradar.app.ai

import com.briefradar.app.data.db.InferenceTier
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.GenerativeModel

/**
 * Tier A Engine: Uses OS-managed Gemini Nano via Android AICore (0 MB app storage).
 * Automatically falls back to Tier C per-burst if generation fails or response is malformed.
 */
class TierAGeminiNanoEngine(
    private val fallback: TierCHeuristicClassifier = TierCHeuristicClassifier()
) : TriageEngine {

    override val tier: InferenceTier = InferenceTier.TIER_A_AICORE

    suspend fun isReady(): Boolean = runCatching {
        val client = Generation.getClient()
        try {
            client.checkStatus() == FeatureStatus.AVAILABLE
        } finally {
            client.close()
        }
    }.getOrDefault(false)

    override suspend fun classifyBatch(bursts: List<BurstContext>): List<TriagePrediction?> =
        LlmInferenceQueue.withLock(LlmPriority.LOW) {
            if (bursts.isEmpty()) return@withLock emptyList()
            val client: GenerativeModel = Generation.getClient()
            try {
                if (client.checkStatus() != FeatureStatus.AVAILABLE) {
                    return@withLock fallback.classifyBatch(bursts)
                }
                bursts.map { ctx ->
                    val prompt = "${PromptBuilder.SYSTEM_INSTRUCTION}\n\n${PromptBuilder.buildBurstPrompt(ctx)}"
                    val parsed = runCatching {
                        val response = client.generateContent(prompt)
                        val text = response.candidates.firstOrNull()?.text.orEmpty()
                        AiResponseParser.parse(text)?.copy(producedByTier = InferenceTier.TIER_A_AICORE)
                    }.getOrNull()

                    parsed ?: fallback.classifySingle(ctx)
                }
            } finally {
                runCatching { client.close() }
            }
        }
}
