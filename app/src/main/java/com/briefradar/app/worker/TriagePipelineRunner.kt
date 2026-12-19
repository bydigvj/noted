package com.briefradar.app.worker

import android.content.Context
import com.briefradar.app.ai.BurstContext
import com.briefradar.app.ai.TierCHeuristicClassifier
import com.briefradar.app.capture.NotificationExtractor
import com.briefradar.app.data.db.BriefBucket
import com.briefradar.app.data.db.BriefItemEntity
import com.briefradar.app.data.db.BriefRadarDatabase
import com.briefradar.app.data.db.BriefStatus
import com.briefradar.app.data.db.ContactTier
import com.briefradar.app.data.db.InferenceTier
import com.briefradar.app.data.db.RawProcessState
import com.briefradar.app.data.db.SelfProfileEntity
import com.briefradar.app.data.db.TelemetryEntity
import com.briefradar.app.data.repository.AliasPrefs
import com.briefradar.app.data.repository.BriefRepository
import com.briefradar.app.flow.FlowScheduler
import com.briefradar.app.flow.RoutinePrefs
import com.briefradar.app.flow.SummaryEngine
import com.briefradar.app.flow.TaskExtractor
import com.briefradar.app.flow.TimeParser
import com.briefradar.app.nlp.BurstGrouper
import com.briefradar.app.nlp.Stage1Scorer
import com.briefradar.app.reminder.EventReminderScheduler
import com.briefradar.app.reminder.ReminderType
import com.briefradar.app.widget.NotedWidgetUpdater
import java.security.MessageDigest

data class TriageRunSummary(
    val pendingRead: Int,
    val stage1Dropped: Int,
    val aiBurstsEvaluated: Int,
    val newBriefItemsCreated: Int
)

/**
 * Shared Stage 1 -> Stage 2 -> Structured FlowTask (with 30-min Thread Merging) pipeline.
 */
object TriagePipelineRunner {

    private const val MAX_AI_BURSTS_PER_BATCH = 20
    private const val THREAD_MERGE_WINDOW_MS = 30L * 60_000L
    private const val DEDUP_LOOKBACK_MS = 24L * 3_600_000L

    suspend fun runBatch(
        context: Context,
        isManualUserTriggered: Boolean,
        postDigestIfNew: Boolean
    ): TriageRunSummary {
        val startedAt = System.currentTimeMillis()
        val db = BriefRadarDatabase.getInstance(context)
        val rawDao = db.rawNotificationDao()
        val briefDao = db.briefItemDao()
        val profileDao = db.selfProfileDao()
        val telemetryDao = db.telemetryDao()
        val contactMemoryDao = db.contactMemoryDao()

        val pending = rawDao.getByState(RawProcessState.PENDING, limit = 250)
        if (pending.isEmpty()) {
            return TriageRunSummary(0, 0, 0, 0)
        }

        val dbProfile = profileDao.getProfile()
        val prefsAliases = AliasPrefs.loadAliasesCsv(context)
        val effectiveAliases = prefsAliases.ifBlank { dbProfile?.aliasesCsv.orEmpty() }
        val profile = (dbProfile ?: SelfProfileEntity()).copy(aliasesCsv = effectiveAliases)
        val bursts = BurstGrouper.group(pending)

        val noiseDropIds = mutableListOf<Long>()
        val candidates = mutableListOf<BurstContext>()

        for (burst in bursts) {
            // Deterministic Kotlin sole engine for incoming notifications (LLM never corrupts ingestion).
            val s1 = Stage1Scorer.score(burst, profile, localLlmActive = false)
            val senderKey = BriefRepository.buildSenderKey(burst.primarySender(), burst.chatKey)
            val senderTier = contactMemoryDao.getByKey(senderKey)?.tier ?: ContactTier.NORMAL
            if (!s1.keepForAi && senderTier != ContactTier.VIP) {
                noiseDropIds.addAll(burst.rawIds())
            } else {
                candidates += BurstContext(
                    burst = burst,
                    stage1 = s1,
                    profile = profile,
                    senderTier = senderTier
                )
            }
        }

        if (noiseDropIds.isNotEmpty()) {
            rawDao.updateState(noiseDropIds, RawProcessState.DROPPED_NOISE)
        }

        if (candidates.isEmpty()) {
            telemetryDao.insert(
                TelemetryEntity(
                    timestamp = System.currentTimeMillis(),
                    stage1DroppedCount = noiseDropIds.size,
                    durationMs = System.currentTimeMillis() - startedAt
                )
            )
            return TriageRunSummary(pending.size, noiseDropIds.size, 0, 0)
        }

        val batch = candidates.take(MAX_AI_BURSTS_PER_BATCH)
        val engine = TierCHeuristicClassifier()
        val predictions = engine.classifyBatch(batch)

        var createdCount = 0
        val ruleExtractedIds = mutableListOf<Long>()
        val ruleDroppedIds = mutableListOf<Long>()
        val now = System.currentTimeMillis()

        batch.forEachIndexed { idx, ctx ->
            val burstIds = ctx.burst.rawIds()
            val pred = predictions.getOrNull(idx)

            if (pred == null || pred.bucket == null) {
                ruleDroppedIds.addAll(burstIds)
                return@forEachIndexed
            }

            ruleExtractedIds.addAll(burstIds)
            val bucket = pred.bucket
            val combinedRawText = ctx.burst.messages.joinToString("\n") { "${it.sender}: ${it.text}" }
            val combinedMessageOnly = ctx.burst.messages.joinToString(" ") { it.text }

            val parsedTime = TimeParser.parse(
                rawText = combinedMessageOnly,
                anchorEpochMs = ctx.burst.latestPostedAt
            )
            val finalDueAt = parsedTime?.startMillis ?: ctx.stage1.chronoMatch?.dueAtEpochMs
            val hasExplicitTime = parsedTime?.hasExplicitTime == true
            val finalTimeLabel = parsedTime?.displayLabel ?: TaskExtractor.formatTimeLabel(
                epochMs = finalDueAt,
                fallbackPhrase = pred.timePhrase ?: ctx.stage1.chronoMatch?.matchedPhrase,
                nowMs = now
            )
            val finalEstMinutes = if (parsedTime?.endMillis != null && parsedTime.endMillis > parsedTime.startMillis) {
                ((parsedTime.endMillis - parsedTime.startMillis) / 60_000L).toInt().coerceIn(30, 480)
            } else {
                TaskExtractor.defaultEstimatedMinutes(bucket)
            }
            val userAliases = profile.aliasesCsv.split(',')
                .map { it.trim() }
                .filter { it.isNotEmpty() } +
                listOfNotNull(profile.displayName.trim().takeIf { it.isNotEmpty() })
            val finalHeadline = SummaryEngine.extractHeadline(combinedMessageOnly, userAliases)
            val normBody = NotificationExtractor.normalizeBody(combinedMessageOnly)
            val contentHash = NotificationExtractor.computeChatBodyHash(ctx.burst.chatKey, normBody)
            val location = TaskExtractor.extractLocation(combinedRawText)
            val shortApp = TaskExtractor.shortSourceApp(ctx.burst.packageName)
            val importance = TaskExtractor.assessImportance(bucket, finalHeadline, combinedRawText)

            // 0. Strict 24-hour content-hash & >85% token overlap deduplication before creating/merging cards.
            val recentDuplicates = briefDao.findRecentDuplicates(
                chatKey = ctx.burst.chatKey,
                contentHash = contentHash,
                sinceEpoch = now - DEDUP_LOOKBACK_MS
            )
            val isExactOrNearDuplicate = recentDuplicates.any { existing ->
                (contentHash.isNotEmpty() && existing.contentHash == contentHash) ||
                    (normBody.isNotEmpty() && existing.normalizedBody == normBody) ||
                    TaskExtractor.tokenOverlapRatio(existing.originalQuote, combinedRawText) > 0.85
            }
            if (isExactOrNearDuplicate) {
                return@forEachIndexed
            }

            // 1. Thread Merging: only merge into existing card when keywords share the same topic within 30 mins.
            val mergeCandidates = briefDao.findMergeCandidates(
                chatKey = ctx.burst.chatKey,
                sinceEpoch = ctx.burst.latestPostedAt - THREAD_MERGE_WINDOW_MS
            )
            val mergeTarget = mergeCandidates.firstOrNull { existing ->
                TaskExtractor.shouldMergeThread(
                    newText = combinedRawText,
                    existingHeadline = existing.summary,
                    existingRaw = existing.originalQuote,
                    existingUpdatedAtMs = existing.updatedAt,
                    newTimestampMs = ctx.burst.latestPostedAt
                )
            }

            if (mergeTarget != null) {
                val mergedQuote = if (mergeTarget.originalQuote.contains(combinedRawText)) {
                    mergeTarget.originalQuote
                } else {
                    "${mergeTarget.originalQuote}\n$combinedRawText".takeLast(1200)
                }
                val newDue = finalDueAt ?: mergeTarget.dueAtEpoch
                val newEventStart = newDue ?: mergeTarget.scheduledStartMillis ?: mergeTarget.eventStartMillis
                val updatedImportant = mergeTarget.isImportant || importance.isImportant || ctx.senderTier == ContactTier.VIP
                val vipUrgency = importance.urgencyLabel ?: if (ctx.senderTier == ContactTier.VIP) "VIP" else null
                val updatedItem = mergeTarget.copy(
                    originalQuote = mergedQuote,
                    timePhrase = finalTimeLabel ?: mergeTarget.timePhrase,
                    dueAtEpoch = newDue,
                    hasExplicitTime = mergeTarget.hasExplicitTime || hasExplicitTime,
                    eventStartMillis = newEventStart,
                    extractedLocation = location ?: mergeTarget.extractedLocation,
                    estimatedMinutes = maxOf(mergeTarget.estimatedMinutes, finalEstMinutes),
                    isImportant = updatedImportant,
                    urgencyLabel = vipUrgency ?: mergeTarget.urgencyLabel,
                    isGroupChat = ctx.burst.isGroup,
                    contentHash = contentHash.ifBlank { mergeTarget.contentHash },
                    normalizedBody = normBody.ifBlank { mergeTarget.normalizedBody },
                    relatedCount = mergeTarget.relatedCount + ctx.burst.messages.size,
                    updatedAt = now
                )
                briefDao.updateItem(updatedItem)
                if (updatedItem.isImportant || updatedItem.bucket == BriefBucket.REMINDER) {
                    EventReminderScheduler.scheduleForEvent(context, updatedItem, now)
                    if (importance.isScheduleShift) {
                        EventReminderScheduler.postImportantNotification(context, updatedItem, ReminderType.IMMEDIATE_ALERT)
                    }
                }
                return@forEachIndexed
            }

            // 2. Fingerprint dedup or insert new INBOX item.
            val fingerprint = computeItemFingerprint(
                bucket = bucket.name,
                chatKey = ctx.burst.chatKey,
                summary = finalHeadline,
                anchorDay = ctx.burst.latestPostedAt / (24L * 60L * 60L * 1000L)
            )
            val existing = briefDao.findByFingerprint(fingerprint)

            if (existing == null) {
                val isItemImportant = importance.isImportant || ctx.senderTier == ContactTier.VIP
                val shouldAutoSlot = isItemImportant || hasExplicitTime || bucket == BriefBucket.DEADLINE || bucket == BriefBucket.REMINDER
                val baseDraft = BriefItemEntity(
                    bucket = bucket,
                    summary = finalHeadline,
                    originalQuote = combinedRawText,
                    sourceApp = shortApp,
                    chatKey = ctx.burst.chatKey,
                    chatTitle = ctx.burst.chatTitle,
                    sender = ctx.burst.primarySender(),
                    timePhrase = finalTimeLabel,
                    dueAtEpoch = finalDueAt,
                    hasExplicitTime = hasExplicitTime,
                    extractedLocation = location,
                    estimatedMinutes = finalEstMinutes,
                    scheduledStartMillis = null,
                    relatedCount = ctx.burst.messages.size,
                    confidence = pred.confidence,
                    inferenceTier = InferenceTier.TIER_C_ON_DEVICE,
                    itemFingerprint = fingerprint,
                    contentHash = contentHash,
                    normalizedBody = normBody,
                    status = if (shouldAutoSlot) BriefStatus.SCHEDULED else BriefStatus.INBOX,
                    isImportant = isItemImportant,
                    urgencyLabel = importance.urgencyLabel ?: if (ctx.senderTier == ContactTier.VIP) "VIP" else null,
                    eventStartMillis = finalDueAt,
                    reminderMuted = false,
                    isCompleted = false,
                    isGroupChat = ctx.burst.isGroup,
                    createdAt = now,
                    updatedAt = now
                )
                val newEntity = if (shouldAutoSlot) {
                    val scheduledSnapshot = briefDao.getScheduledItems()
                    val outcome = FlowScheduler.scheduleTask(
                        task = baseDraft,
                        existingScheduled = scheduledSnapshot,
                        window = RoutinePrefs.load(context),
                        nowMs = now
                    )
                    baseDraft.copy(
                        scheduledStartMillis = outcome.scheduledStartMillis,
                        eventStartMillis = finalDueAt ?: outcome.scheduledStartMillis
                    )
                } else {
                    baseDraft
                }
                val insertedId = briefDao.insertIgnore(newEntity)
                if (insertedId != -1L) {
                    createdCount++
                    val savedEntity = newEntity.copy(id = insertedId)
                    if (savedEntity.isImportant || savedEntity.bucket == BriefBucket.REMINDER) {
                        EventReminderScheduler.scheduleForEvent(context, savedEntity, now)
                        val scheduledSnapshot = briefDao.getScheduledItems()
                        val hasRealtimeCollision = finalDueAt != null && FlowScheduler.detectCollisions(
                            listOf(savedEntity.copy(scheduledStartMillis = finalDueAt)) + scheduledSnapshot,
                            emptyList()
                        ).isNotEmpty()
                        if (importance.isScheduleShift || hasRealtimeCollision) {
                            EventReminderScheduler.postImportantNotification(context, savedEntity, ReminderType.IMMEDIATE_ALERT)
                        }
                    }
                }
            } else {
                val newDue = finalDueAt ?: existing.dueAtEpoch
                val newEventStart = newDue ?: existing.scheduledStartMillis ?: existing.eventStartMillis
                val updated = existing.copy(
                    summary = finalHeadline,
                    originalQuote = combinedRawText,
                    timePhrase = finalTimeLabel ?: existing.timePhrase,
                    dueAtEpoch = newDue,
                    hasExplicitTime = existing.hasExplicitTime || hasExplicitTime,
                    eventStartMillis = newEventStart,
                    extractedLocation = location ?: existing.extractedLocation,
                    estimatedMinutes = maxOf(existing.estimatedMinutes, finalEstMinutes),
                    isImportant = existing.isImportant || importance.isImportant,
                    urgencyLabel = importance.urgencyLabel ?: existing.urgencyLabel,
                    isGroupChat = ctx.burst.isGroup,
                    contentHash = contentHash.ifBlank { existing.contentHash },
                    normalizedBody = normBody.ifBlank { existing.normalizedBody },
                    relatedCount = existing.relatedCount + 1,
                    updatedAt = now
                )
                briefDao.updateItem(updated)
                if (updated.isImportant) {
                    EventReminderScheduler.scheduleForEvent(context, updated, now)
                    if (importance.isScheduleShift) {
                        EventReminderScheduler.postImportantNotification(context, updated, ReminderType.IMMEDIATE_ALERT)
                    }
                }
            }
        }

        if (ruleExtractedIds.isNotEmpty()) {
            rawDao.updateState(ruleExtractedIds, RawProcessState.EXTRACTED_RULE)
        }
        if (ruleDroppedIds.isNotEmpty()) {
            rawDao.updateState(ruleDroppedIds, RawProcessState.DROPPED_NOISE)
        }

        telemetryDao.insert(
            TelemetryEntity(
                timestamp = now,
                stage1DroppedCount = noiseDropIds.size + ruleDroppedIds.size,
                aiProcessedBursts = batch.size,
                tierUsed = engine.tier,
                durationMs = System.currentTimeMillis() - startedAt
            )
        )

        if (postDigestIfNew && createdCount > 0) {
            DigestNotificationHelper.postDigestSummary(context, createdCount)
        }
        if (createdCount > 0 || ruleExtractedIds.isNotEmpty()) {
            NotedWidgetUpdater.updateAllNow(context)
        }

        return TriageRunSummary(
            pendingRead = pending.size,
            stage1Dropped = noiseDropIds.size + ruleDroppedIds.size,
            aiBurstsEvaluated = batch.size,
            newBriefItemsCreated = createdCount
        )
    }

    private fun computeItemFingerprint(
        bucket: String,
        chatKey: String,
        summary: String,
        anchorDay: Long
    ): String {
        val normSummary = summary.lowercase().replace(Regex("""[^a-z0-9 ]"""), "").trim()
        val raw = "$bucket|$chatKey|$normSummary|$anchorDay"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(28)
    }
}
