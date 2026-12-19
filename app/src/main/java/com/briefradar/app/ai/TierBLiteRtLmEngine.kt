package com.briefradar.app.ai

import com.briefradar.app.data.db.InferenceTier
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.LogSeverity
import com.google.ai.edge.litertlm.SamplerConfig
import kotlinx.coroutines.withTimeout
import java.io.File

/**
 * Tier B Engine: Runs an app-managed open-weights .litertlm model on Dispatchers.Default
 * with strict low-temperature JSON output (temperature = 0.1) and 5s timeout fallback
 * to TaskExtractor / TierCHeuristicClassifier.
 */
class TierBLiteRtLmEngine(
    private val modelFile: File,
    private val fallback: TierCHeuristicClassifier = TierCHeuristicClassifier()
) : TriageEngine {

    override val tier: InferenceTier = InferenceTier.TIER_B_LITERT_LM

    override suspend fun classifyBatch(bursts: List<BurstContext>): List<TriagePrediction?> =
        LlmInferenceQueue.withLock(LlmPriority.LOW) {
            if (bursts.isEmpty() || !modelFile.exists()) {
                return@withLock fallback.classifyBatch(bursts)
            }

            Engine.setNativeMinLogSeverity(LogSeverity.ERROR)
            val config = EngineConfig(
                modelPath = modelFile.absolutePath,
                backend = Backend.CPU()
            )

            runCatching {
                Engine(config).use { engine ->
                    engine.initialize()
                    val convConfig = ConversationConfig(
                        systemInstruction = Contents.of(PromptBuilder.SYSTEM_INSTRUCTION),
                        samplerConfig = SamplerConfig(topK = 40, topP = 0.95, temperature = 0.1),
                        maxOutputToken = 160
                    )
                    bursts.map { ctx ->
                        val prompt = PromptBuilder.buildBurstPrompt(ctx)
                        val parsed = runCatching {
                            withTimeout(8_000L) {
                                engine.createConversation(convConfig).use { conversation ->
                                    val reply = conversation.sendMessage(prompt)
                                    AiResponseParser.parse(reply.toString())
                                        ?.copy(producedByTier = InferenceTier.TIER_B_LITERT_LM)
                                }
                            }
                        }.getOrNull()

                        parsed ?: fallback.classifySingle(ctx)
                    }
                }
            }.getOrElse {
                fallback.classifyBatch(bursts)
            }
        }
}
