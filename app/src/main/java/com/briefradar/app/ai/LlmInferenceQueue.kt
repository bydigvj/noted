package com.briefradar.app.ai

import android.content.Context
import com.briefradar.app.data.db.InferenceTier
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.LogSeverity
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

enum class LlmPriority(val rank: Int) {
    HIGH(0),   // Interactive user commands, Memory Q&A, Reply drafts
    MEDIUM(1), // Daily Brief synthesis
    LOW(2)     // Background incoming notification triage
}

/**
 * Single-concurrency priority queue serializing all local LLM calls across BriefRadar
 * so multiple features never load duplicate model instances or spike RAM on mid-range phones.
 */
object LlmInferenceQueue {

    private data class Waiter(
        val priority: LlmPriority,
        val seq: Long,
        val gate: CompletableDeferred<Unit>
    )

    private val queueLock = Any()
    private val waiters = mutableListOf<Waiter>()
    private var isRunning = false
    private var nextSeq = 0L

    fun isBusy(): Boolean = synchronized(queueLock) { isRunning }

    suspend fun <T> withLock(
        priority: LlmPriority,
        block: suspend () -> T
    ): T {
        val gate: CompletableDeferred<Unit>? = synchronized(queueLock) {
            if (!isRunning) {
                isRunning = true
                null
            } else {
                val deferred = CompletableDeferred<Unit>()
                waiters.add(Waiter(priority, nextSeq++, deferred))
                deferred
            }
        }

        gate?.await()

        return try {
            withContext(Dispatchers.Default) {
                block()
            }
        } finally {
            val next = synchronized(queueLock) {
                if (waiters.isEmpty()) {
                    isRunning = false
                    null
                } else {
                    waiters.sortWith(compareBy<Waiter> { it.priority.rank }.thenBy { it.seq })
                    waiters.removeAt(0)
                }
            }
            next?.gate?.complete(Unit)
        }
    }

    /**
     * Runs a short single-turn inference on the active on-device LLM with priority arbitration,
     * short token budget, and strict timeout. Returns null if no LLM is active or on error/timeout.
     */
    suspend fun runPrompt(
        context: Context,
        priority: LlmPriority,
        systemInstruction: String,
        userPrompt: String,
        temperature: Double = 0.2,
        maxTokens: Int = 160,
        timeoutMs: Long = 8_000L
    ): String? {
        val caps = CapabilityDetector.detect(
            context = context,
            isManualUserTriggered = (priority != LlmPriority.LOW)
        )
        if (caps.activeTier == InferenceTier.TIER_C_ON_DEVICE) return null

        return withLock(priority) {
            runCatching {
                withTimeout(timeoutMs) {
                    when (caps.activeTier) {
                        InferenceTier.TIER_A_AICORE -> {
                            val client = Generation.getClient()
                            try {
                                if (client.checkStatus() != FeatureStatus.AVAILABLE) return@withTimeout null
                                val response = client.generateContent("$systemInstruction\n\n$userPrompt")
                                response.candidates.firstOrNull()?.text?.trim()?.takeIf { it.isNotEmpty() }
                            } finally {
                                runCatching { client.close() }
                            }
                        }

                        InferenceTier.TIER_B_LITERT_LM -> {
                            val modelFile = caps.downloadedTierBModel ?: return@withTimeout null
                            if (!modelFile.exists()) return@withTimeout null
                            Engine.setNativeMinLogSeverity(LogSeverity.ERROR)
                            val config = EngineConfig(
                                modelPath = modelFile.absolutePath,
                                backend = Backend.CPU()
                            )
                            Engine(config).use { engine ->
                                engine.initialize()
                                val convConfig = ConversationConfig(
                                    systemInstruction = Contents.of(systemInstruction),
                                    samplerConfig = SamplerConfig(
                                        topK = 40,
                                        topP = 0.95,
                                        temperature = temperature
                                    ),
                                    maxOutputToken = maxTokens
                                )
                                engine.createConversation(convConfig).use { conversation ->
                                    conversation.sendMessage(userPrompt)
                                        .toString()
                                        .trim()
                                        .takeIf { it.isNotEmpty() }
                                }
                            }
                        }

                        InferenceTier.TIER_C_ON_DEVICE -> null
                    }
                }
            }.getOrNull()
        }
    }
}
