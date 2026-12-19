package com.briefradar.app.data.repository

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.IntentCompat
import com.briefradar.app.ai.ModelRegistry
import com.briefradar.app.assistant.DailyBriefEngine
import com.briefradar.app.capture.NotificationExtractor
import com.briefradar.app.capture.ReplyActionCache
import com.briefradar.app.capture.SupportedApps
import com.briefradar.app.capture.WhatsAppExportParser
import com.briefradar.app.data.db.BriefBucket
import com.briefradar.app.data.db.BriefItemEntity
import com.briefradar.app.data.db.BriefRadarDatabase
import com.briefradar.app.data.db.BriefStatus
import com.briefradar.app.data.db.ChatRuleEntity
import com.briefradar.app.data.db.ContactMemoryEntity
import com.briefradar.app.data.db.ContactTier
import com.briefradar.app.data.db.InferenceTier
import com.briefradar.app.data.db.RawNotificationEntity
import com.briefradar.app.data.db.RawProcessState
import com.briefradar.app.data.db.SelfProfileEntity
import com.briefradar.app.data.db.TelemetryEntity
import com.briefradar.app.flow.FlowScheduler
import com.briefradar.app.flow.RoutinePrefs
import com.briefradar.app.flow.ScheduleCollision
import com.briefradar.app.flow.ScheduleOutcome
import com.briefradar.app.flow.SummaryEngine
import com.briefradar.app.flow.TaskExtractor
import com.briefradar.app.flow.TimeParser
import com.briefradar.app.nlp.Stage0Filter
import com.briefradar.app.reminder.EventReminderScheduler
import com.briefradar.app.widget.NotedWidgetUpdater
import com.briefradar.app.worker.SnoozeResurfaceWorker
import com.briefradar.app.worker.TriagePipelineRunner
import com.briefradar.app.worker.TriageRunSummary
import kotlinx.coroutines.flow.Flow
import org.json.JSONArray
import org.json.JSONObject
import java.util.zip.ZipInputStream

class BriefRepository(private val context: Context) {

    private val db = BriefRadarDatabase.getInstance(context)
    private val rawDao = db.rawNotificationDao()
    private val briefDao = db.briefItemDao()
    private val chatRuleDao = db.chatRuleDao()
    private val profileDao = db.selfProfileDao()
    private val telemetryDao = db.telemetryDao()
    private val contactMemoryDao = db.contactMemoryDao()

    fun observeInboxItems(): Flow<List<BriefItemEntity>> = briefDao.observeInboxItems()
    fun observeFlowItems(): Flow<List<BriefItemEntity>> = briefDao.observeFlowItems()
    fun observeImportantItems(minEventMillis: Long): Flow<List<BriefItemEntity>> = briefDao.observeImportantItems(minEventMillis)
    fun observeCompletedItems(): Flow<List<BriefItemEntity>> = briefDao.observeCompletedItems()
    fun observeRecentRaw(): Flow<List<RawNotificationEntity>> = rawDao.observeRecent(limit = 120)
    fun observePendingCount(): Flow<Int> = rawDao.observePendingCount()
    fun observeProfile(): Flow<SelfProfileEntity?> = profileDao.observeProfile()
    fun observeChatRules(): Flow<List<ChatRuleEntity>> = chatRuleDao.observeAllRules()
    fun observeContactMemories(): Flow<List<ContactMemoryEntity>> = contactMemoryDao.observeAll()
    fun observeTotalCaptured(): Flow<Int> = telemetryDao.observeTotalCaptured()
    fun observeTotalFiltered(): Flow<Int> = telemetryDao.observeTotalFilteredOut()
    fun observeLatestRun(): Flow<TelemetryEntity?> = telemetryDao.observeLatestRun()

    suspend fun saveProfile(
        displayName: String,
        aliasesCsv: String,
        emailsCsv: String,
        enabledPackages: Set<String>,
        onboardingComplete: Boolean
    ) {
        val current = profileDao.getProfile() ?: SelfProfileEntity()
        val trimmedAliases = aliasesCsv.trim()
        AliasPrefs.saveAliasesCsv(context, trimmedAliases)
        profileDao.upsert(
            current.copy(
                displayName = displayName.trim(),
                aliasesCsv = trimmedAliases,
                emailsCsv = emailsCsv.trim(),
                enabledPackagesCsv = enabledPackages.joinToString(","),
                onboardingComplete = onboardingComplete
            )
        )
    }

    suspend fun saveUserAliases(aliasesCsv: String) {
        val trimmed = aliasesCsv.trim()
        AliasPrefs.saveAliasesCsv(context, trimmed)
        val current = profileDao.getProfile() ?: SelfProfileEntity()
        profileDao.upsert(current.copy(aliasesCsv = trimmed))
    }

    suspend fun ensureInstagramEnabledOnce() {
        val prefs = context.getSharedPreferences("briefradar_app_prefs", Context.MODE_PRIVATE)
        if (prefs.getBoolean("ig_default_seeded_v1", false)) return
        val current = profileDao.getProfile()
        if (current != null) {
            val currentSet = parseEnabledPackages(current.enabledPackagesCsv)
            val updated = currentSet + SupportedApps.INSTAGRAM + SupportedApps.INSTAGRAM_LITE
            profileDao.upsert(current.copy(enabledPackagesCsv = updated.joinToString(",")))
        }
        prefs.edit().putBoolean("ig_default_seeded_v1", true).apply()
    }

    suspend fun setPackageEnabled(packageName: String, enabled: Boolean) {
        val current = profileDao.getProfile() ?: SelfProfileEntity()
        val currentSet = parseEnabledPackages(current.enabledPackagesCsv).toMutableSet()
        if (enabled) {
            currentSet += packageName
        } else {
            currentSet -= packageName
        }
        profileDao.upsert(current.copy(enabledPackagesCsv = currentSet.joinToString(",")))
    }

    suspend fun autoSlotItem(item: BriefItemEntity): ScheduleOutcome {
        val scheduled = briefDao.getScheduledItems()
        val window = RoutinePrefs.load(context)
        val outcome = FlowScheduler.scheduleTask(item, scheduled, window)
        briefDao.scheduleItem(item.id, outcome.scheduledStartMillis, item.estimatedMinutes)
        recordContactInteraction(item.sender, item.chatKey, isActed = true)
        if (item.isImportant || item.bucket == BriefBucket.REMINDER) {
            val updated = item.copy(
                status = BriefStatus.SCHEDULED,
                scheduledStartMillis = outcome.scheduledStartMillis,
                eventStartMillis = item.dueAtEpoch ?: outcome.scheduledStartMillis
            )
            EventReminderScheduler.scheduleForEvent(context, updated)
        }
        NotedWidgetUpdater.updateAll(context)
        return outcome
    }

    suspend fun addManualTask(
        rawTitle: String,
        bucket: BriefBucket,
        timeHint: String?,
        location: String?,
        estimatedMinutes: Int
    ): ScheduleOutcome {
        val now = System.currentTimeMillis()
        val parsed = timeHint?.takeIf { it.isNotBlank() }?.let { TimeParser.parse(it, now) }
            ?: TimeParser.parse(rawTitle, now)
        val headline = SummaryEngine.extractHeadline(rawTitle)
        val timeLabel = parsed?.displayLabel ?: TaskExtractor.formatTimeLabel(null, timeHint, now)
        val estMin = estimatedMinutes.coerceIn(10, 180)
        val importance = TaskExtractor.assessImportance(bucket, headline, rawTitle)
        val normBody = NotificationExtractor.normalizeBody(rawTitle)
        val contentHash = NotificationExtractor.computeChatBodyHash("manual::local", normBody)
        val draft = BriefItemEntity(
            bucket = bucket,
            summary = headline,
            originalQuote = rawTitle.trim(),
            sourceApp = "MANUAL",
            chatKey = "manual::local",
            chatTitle = "Manual Entry",
            sender = "You",
            timePhrase = timeLabel,
            dueAtEpoch = parsed?.startMillis,
            hasExplicitTime = parsed?.hasExplicitTime == true,
            extractedLocation = location?.trim()?.takeIf { it.isNotEmpty() }
                ?: TaskExtractor.extractLocation(rawTitle),
            estimatedMinutes = estMin,
            scheduledStartMillis = null,
            relatedCount = 1,
            confidence = 1.0f,
            inferenceTier = InferenceTier.TIER_C_ON_DEVICE,
            itemFingerprint = "manual_${now}_${headline.hashCode()}",
            contentHash = contentHash,
            normalizedBody = normBody,
            status = BriefStatus.SCHEDULED,
            isImportant = importance.isImportant,
            urgencyLabel = importance.urgencyLabel,
            eventStartMillis = parsed?.startMillis,
            createdAt = now,
            updatedAt = now
        )
        val scheduled = briefDao.getScheduledItems()
        val window = RoutinePrefs.load(context)
        val outcome = FlowScheduler.scheduleTask(draft, scheduled, window, now)
        val resolvedEventMs = parsed?.startMillis ?: outcome.scheduledStartMillis
        val readyDraft = draft.copy(
            scheduledStartMillis = outcome.scheduledStartMillis,
            eventStartMillis = resolvedEventMs
        )
        val insertedId = briefDao.insertIgnore(readyDraft)
        if (insertedId > 0L && (readyDraft.isImportant || readyDraft.bucket == BriefBucket.REMINDER)) {
            EventReminderScheduler.scheduleForEvent(context, readyDraft.copy(id = insertedId), now)
        }
        NotedWidgetUpdater.updateAll(context)
        return outcome
    }

    suspend fun autoSlotAllInbox(): Pair<Int, String?> {
        val inbox = briefDao.getActiveTriageItems().filter { it.status == BriefStatus.INBOX }
        var slotted = 0
        var lastWarning: String? = null
        for (item in inbox) {
            val outcome = autoSlotItem(item)
            slotted++
            if (outcome.warningMessage != null) lastWarning = outcome.warningMessage
        }
        return slotted to lastWarning
    }

    suspend fun deferToTomorrow(item: BriefItemEntity): Long {
        val scheduled = briefDao.getScheduledItems()
        val window = RoutinePrefs.load(context)
        val startMs = FlowScheduler.deferToTomorrow(item, scheduled, window)
        briefDao.scheduleItem(item.id, startMs, item.estimatedMinutes)
        NotedWidgetUpdater.updateAll(context)
        return startMs
    }

    suspend fun rippleShiftActive(activeTask: BriefItemEntity, deltaMinutes: Int = 15): Int {
        val scheduled = briefDao.getScheduledItems()
        val updates = FlowScheduler.rippleShift(activeTask, scheduled, deltaMinutes)
        val now = System.currentTimeMillis()
        updates.forEach {
            val shifted = it.copy(
                eventStartMillis = it.dueAtEpoch ?: it.scheduledStartMillis,
                updatedAt = now
            )
            briefDao.updateItem(shifted)
            if (shifted.isImportant || shifted.bucket == BriefBucket.REMINDER) {
                EventReminderScheduler.scheduleForEvent(context, shifted, now)
            }
        }
        NotedWidgetUpdater.updateAll(context)
        return (updates.size - 1).coerceAtLeast(0)
    }

    suspend fun rescheduleCollidingTask(collision: ScheduleCollision) {
        val target = when {
            collision.secondaryTask != null && collision.secondaryTask.bucket != BriefBucket.PLAN_DECISION ->
                collision.secondaryTask
            collision.primaryTask.bucket != BriefBucket.PLAN_DECISION ->
                collision.primaryTask
            else -> collision.secondaryTask ?: collision.primaryTask
        }
        val scheduled = briefDao.getScheduledItems()
        val window = RoutinePrefs.load(context)
        val outcome = FlowScheduler.scheduleTask(target, scheduled, window)
        val updated = target.copy(
            scheduledStartMillis = outcome.scheduledStartMillis,
            eventStartMillis = target.dueAtEpoch ?: outcome.scheduledStartMillis,
            keepBothOnConflict = false,
            updatedAt = System.currentTimeMillis()
        )
        briefDao.updateItem(updated)
        if (updated.isImportant || updated.bucket == BriefBucket.REMINDER) {
            EventReminderScheduler.scheduleForEvent(context, updated)
        }
        NotedWidgetUpdater.updateAll(context)
    }

    suspend fun keepBothOnConflict(collision: ScheduleCollision) {
        val ids = buildList {
            add(collision.primaryTask.id)
            collision.secondaryTask?.let { add(it.id) }
        }
        briefDao.markKeepBoth(ids)
    }

    suspend fun snoozeItem(item: BriefItemEntity, wakeAtMillis: Long) {
        briefDao.updateStatus(item.id, BriefStatus.SNOOZED, wakeAtMillis, isCompleted = false)
        SnoozeResurfaceWorker.schedule(context, item.id, wakeAtMillis)
    }

    suspend fun toggleImportant(item: BriefItemEntity): Boolean {
        val nextImportant = !item.isImportant
        val urgency = if (nextImportant) {
            item.urgencyLabel
                ?: TaskExtractor.assessImportance(item.bucket, item.summary, item.originalQuote).urgencyLabel
                ?: "PINNED"
        } else {
            item.urgencyLabel
        }
        briefDao.setImportant(item.id, nextImportant, urgency)
        val updated = item.copy(isImportant = nextImportant, urgencyLabel = urgency)
        if (nextImportant) {
            recordContactInteraction(item.sender, item.chatKey, isActed = true)
            EventReminderScheduler.scheduleForEvent(context, updated)
        } else {
            EventReminderScheduler.cancelForEvent(context, item.id)
        }
        NotedWidgetUpdater.updateAll(context)
        return nextImportant
    }

    suspend fun recordContactInteraction(sender: String, chatKey: String, isActed: Boolean) {
        val key = buildSenderKey(sender, chatKey)
        val now = System.currentTimeMillis()
        val existing = contactMemoryDao.getByKey(key)
        val display = sender.trim().takeIf { it.isNotEmpty() && !it.equals("Unknown", ignoreCase = true) }
            ?: chatKey.substringAfter("::")
        if (existing == null) {
            contactMemoryDao.upsert(
                ContactMemoryEntity(
                    senderKey = key,
                    displayName = display,
                    tier = ContactTier.NORMAL,
                    actedCount = if (isActed) 1 else 0,
                    dismissedCount = if (isActed) 0 else 1,
                    lastInteractionMillis = now
                )
            )
        } else {
            contactMemoryDao.upsert(
                existing.copy(
                    displayName = display.ifBlank { existing.displayName },
                    actedCount = existing.actedCount + if (isActed) 1 else 0,
                    dismissedCount = existing.dismissedCount + if (isActed) 0 else 1,
                    lastInteractionMillis = now
                )
            )
        }
    }

    suspend fun setContactTier(sender: String, chatKey: String, tier: ContactTier) {
        val key = buildSenderKey(sender, chatKey)
        val now = System.currentTimeMillis()
        val existing = contactMemoryDao.getByKey(key)
        val display = sender.trim().takeIf { it.isNotEmpty() && !it.equals("Unknown", ignoreCase = true) }
            ?: chatKey.substringAfter("::")
        contactMemoryDao.upsert(
            existing?.copy(tier = tier, displayName = display.ifBlank { existing.displayName }, lastInteractionMillis = now)
                ?: ContactMemoryEntity(
                    senderKey = key,
                    displayName = display,
                    tier = tier,
                    actedCount = if (tier == ContactTier.VIP) 1 else 0,
                    dismissedCount = if (tier == ContactTier.LOW_PRIORITY) 1 else 0,
                    lastInteractionMillis = now
                )
        )
    }

    suspend fun markItemReplied(item: BriefItemEntity?) {
        item ?: return
        briefDao.markReplied(item.id)
        recordContactInteraction(item.sender, item.chatKey, isActed = true)
    }

    suspend fun markChatReplied(chatKey: String, sender: String) {
        briefDao.markRepliedForChat(chatKey)
        recordContactInteraction(sender, chatKey, isActed = true)
    }

    suspend fun shiftOrRescheduleByQuery(
        query: String,
        shiftMinutes: Int?,
        newTimeHint: String?
    ): BriefItemEntity? {
        val openItems = briefDao.getAllOpenItems()
        val q = query.trim().lowercase()
        val target = openItems.firstOrNull {
            q.isNotEmpty() && (it.summary.lowercase().contains(q) ||
                it.originalQuote.lowercase().contains(q) ||
                it.chatTitle.lowercase().contains(q))
        } ?: openItems.firstOrNull() ?: return null

        val now = System.currentTimeMillis()
        val parsedNewTime = newTimeHint?.takeIf { it.isNotBlank() }?.let { TimeParser.parse(it, now) }
        val baseMs = target.scheduledStartMillis ?: target.dueAtEpoch ?: target.eventStartMillis ?: now
        val nextStartMs = parsedNewTime?.startMillis ?: (baseMs + (shiftMinutes ?: 60) * 60_000L)
        val nextLabel = parsedNewTime?.displayLabel ?: TaskExtractor.formatTimeLabel(nextStartMs, newTimeHint, now) ?: target.timePhrase
        val updated = target.copy(
            status = BriefStatus.SCHEDULED,
            scheduledStartMillis = nextStartMs,
            dueAtEpoch = parsedNewTime?.startMillis ?: target.dueAtEpoch?.let { it + (shiftMinutes ?: 60) * 60_000L },
            hasExplicitTime = target.hasExplicitTime || (parsedNewTime?.hasExplicitTime == true),
            eventStartMillis = nextStartMs,
            timePhrase = nextLabel,
            urgencyLabel = "SHIFTED",
            updatedAt = now
        )
        briefDao.updateItem(updated)
        if (updated.isImportant) {
            EventReminderScheduler.scheduleForEvent(context, updated, now)
        }
        return updated
    }

    suspend fun toggleReminderMuted(item: BriefItemEntity): Boolean {
        val nextMuted = !item.reminderMuted
        briefDao.setReminderMuted(item.id, nextMuted)
        val updated = item.copy(reminderMuted = nextMuted)
        if (nextMuted) {
            EventReminderScheduler.cancelForEvent(context, item.id)
        } else if (updated.isImportant) {
            EventReminderScheduler.scheduleForEvent(context, updated)
        }
        return nextMuted
    }

    suspend fun rescheduleAllImportantReminders() {
        val now = System.currentTimeMillis()
        val activeImportant = briefDao.getFutureImportantActive(now)
        EventReminderScheduler.rescheduleAllFuture(context, activeImportant, now)
    }

    suspend fun markBriefStatus(item: BriefItemEntity, status: BriefStatus, snoozeUntil: Long? = null) {
        val completed = status == BriefStatus.DONE || status == BriefStatus.DISMISSED
        briefDao.updateStatus(item.id, status, snoozeUntil, isCompleted = completed)
        if (completed) {
            EventReminderScheduler.cancelForEvent(context, item.id)
            recordContactInteraction(item.sender, item.chatKey, isActed = status == BriefStatus.DONE)
        }
        val rule = chatRuleDao.getRule(item.chatKey)
        if (rule != null) {
            val updated = when (status) {
                BriefStatus.DONE -> rule.copy(usefulCount = rule.usefulCount + 1, updatedAt = System.currentTimeMillis())
                BriefStatus.DISMISSED -> rule.copy(noiseCount = rule.noiseCount + 1, updatedAt = System.currentTimeMillis())
                else -> rule
            }
            chatRuleDao.upsert(updated)
        }
        NotedWidgetUpdater.updateAll(context)
    }

    suspend fun restoreArchivedItem(previous: BriefItemEntity) {
        val restored = previous.copy(updatedAt = System.currentTimeMillis())
        briefDao.updateItem(restored)
        if (restored.isImportant && !restored.isCompleted && !restored.reminderMuted) {
            EventReminderScheduler.scheduleForEvent(context, restored)
        }
        NotedWidgetUpdater.updateAll(context)
    }

    suspend fun muteChat(chatKey: String, muted: Boolean) {
        chatRuleDao.setMuted(chatKey, muted)
        if (muted) {
            briefDao.getActiveTriageItems()
                .filter { it.chatKey == chatKey && it.isImportant }
                .forEach { EventReminderScheduler.cancelForEvent(context, it.id) }
            briefDao.dismissOpenForChat(chatKey)
        }
        NotedWidgetUpdater.updateAll(context)
    }

    suspend fun runManualScan(): TriageRunSummary {
        return TriagePipelineRunner.runBatch(
            context = context,
            isManualUserTriggered = true,
            postDigestIfNew = false
        )
    }

    suspend fun importSharedWhatsAppChat(intent: Intent): Pair<Int, TriageRunSummary>? {
        val streamUri: Uri? = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
        val extraText = intent.getStringExtra(Intent.EXTRA_TEXT)
        val subjectTitle = intent.getStringExtra(Intent.EXTRA_SUBJECT)

        val (chatTitle, rawText) = when {
            streamUri != null -> readSharedUri(streamUri, subjectTitle)
            !extraText.isNullOrBlank() -> (subjectTitle ?: "Shared WhatsApp Chat") to extraText
            else -> return null
        }

        if (rawText.isBlank()) return null

        val extracted = WhatsAppExportParser.parse(rawText, chatTitle = chatTitle)
        if (extracted.isEmpty()) return null

        val profile = profileDao.getProfile()
        var stage0Dropped = 0
        val toInsert = extracted.map { msg ->
            val dropReason = Stage0Filter.checkDropReason(
                packageName = msg.packageName,
                sender = msg.sender,
                text = msg.text,
                selfDisplayName = profile?.displayName.orEmpty()
            )
            val state = if (dropReason != null) {
                stage0Dropped++
                RawProcessState.DROPPED_NOISE
            } else {
                RawProcessState.PENDING
            }
            RawNotificationEntity(
                dedupKey = msg.dedupKey,
                contentHash = msg.contentHash,
                normalizedBody = msg.normalizedBody,
                sbnKey = msg.sbnKey,
                packageName = msg.packageName,
                chatKey = msg.chatKey,
                chatTitle = msg.chatTitle,
                sender = msg.sender,
                text = msg.text,
                isGroup = msg.isGroup,
                postedAt = msg.postedAtMs,
                processState = state
            )
        }

        val insertedIds = rawDao.insertAllIgnoreDuplicates(toInsert)
        val newlyInserted = insertedIds.count { it != -1L }
        if (newlyInserted > 0) {
            telemetryDao.insert(
                TelemetryEntity(
                    timestamp = System.currentTimeMillis(),
                    capturedCount = newlyInserted,
                    stage0DroppedCount = stage0Dropped
                )
            )
        }

        val summary = runManualScan()
        return extracted.size to summary
    }

    private fun readSharedUri(uri: Uri, fallbackTitle: String?): Pair<String, String> {
        var displayName = fallbackTitle ?: "Exported Chat"
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) {
                    cursor.getString(idx)?.takeIf { it.isNotBlank() }?.let { displayName = it }
                }
            }
        }

        val content = context.contentResolver.openInputStream(uri)?.use { input ->
            val isZip = displayName.endsWith(".zip", ignoreCase = true) ||
                context.contentResolver.getType(uri)?.contains("zip", ignoreCase = true) == true
            if (isZip) {
                ZipInputStream(input).use { zis ->
                    var entry = zis.nextEntry
                    var txtContent = ""
                    while (entry != null) {
                        if (!entry.isDirectory && entry.name.endsWith(".txt", ignoreCase = true)) {
                            txtContent = zis.bufferedReader(Charsets.UTF_8).readText()
                            break
                        }
                        entry = zis.nextEntry
                    }
                    txtContent
                }
            } else {
                input.bufferedReader(Charsets.UTF_8).readText()
            }
        }.orEmpty()

        return displayName to content
    }

    fun databaseSizeBytes(): Long {
        val dbFile = context.getDatabasePath(BriefRadarDatabase.DB_NAME)
        val walFile = context.getDatabasePath("${BriefRadarDatabase.DB_NAME}-wal")
        return (if (dbFile.exists()) dbFile.length() else 0L) +
            (if (walFile.exists()) walFile.length() else 0L)
    }

    suspend fun exportBackupJson(): String {
        val tasks = briefDao.getAllForBackup()
        val contacts = contactMemoryDao.getAll()
        val rules = chatRuleDao.getAllRules()
        val routine = RoutinePrefs.load(context)
        val aliases = AliasPrefs.loadAliasesCsv(context)

        val root = JSONObject().apply {
            put("app", "Noted")
            put("version", "1.0.0")
            put("exportedAtMillis", System.currentTimeMillis())
            put("aliasesCsv", aliases)
            put("routineWindow", JSONObject().apply {
                put("freeStartMinutes", routine.freeStartMinutes)
                put("freeEndMinutes", routine.freeEndMinutes)
                put("calendarReadEnabled", routine.calendarReadEnabled)
            })
            put("tasks", JSONArray().apply {
                tasks.forEach { t ->
                    put(JSONObject().apply {
                        put("id", t.id)
                        put("summary", t.summary)
                        put("bucket", t.bucket.name)
                        put("status", t.status.name)
                        put("sourceApp", t.sourceApp)
                        put("sender", t.sender)
                        put("chatTitle", t.chatTitle)
                        put("timePhrase", t.timePhrase ?: JSONObject.NULL)
                        put("dueAtEpoch", t.dueAtEpoch ?: JSONObject.NULL)
                        put("scheduledStartMillis", t.scheduledStartMillis ?: JSONObject.NULL)
                        put("estimatedMinutes", t.estimatedMinutes)
                        put("extractedLocation", t.extractedLocation ?: JSONObject.NULL)
                        put("isImportant", t.isImportant)
                        put("urgencyLabel", t.urgencyLabel ?: JSONObject.NULL)
                        put("isCompleted", t.isCompleted)
                        put("createdAt", t.createdAt)
                    })
                }
            })
            put("contacts", JSONArray().apply {
                contacts.forEach { c ->
                    put(JSONObject().apply {
                        put("senderKey", c.senderKey)
                        put("displayName", c.displayName)
                        put("tier", c.tier.name)
                        put("actedCount", c.actedCount)
                        put("dismissedCount", c.dismissedCount)
                    })
                }
            })
            put("chatRules", JSONArray().apply {
                rules.forEach { r ->
                    put(JSONObject().apply {
                        put("chatKey", r.chatKey)
                        put("displayTitle", r.displayTitle)
                        put("isMuted", r.isMuted)
                    })
                }
            })
        }
        return root.toString(2)
    }

    suspend fun wipeAllLocalData(deleteDownloadedModels: Boolean = false) {
        briefDao.getAllActiveImportantIds().forEach { id ->
            EventReminderScheduler.cancelForEvent(context, id)
        }
        rawDao.deleteAll()
        briefDao.deleteAll()
        chatRuleDao.deleteAll()
        contactMemoryDao.deleteAll()
        telemetryDao.deleteAll()
        PendingIntentCache.clear()
        ReplyActionCache.clear()
        DailyBriefEngine.clearCache(context)
        if (deleteDownloadedModels) {
            ModelRegistry.deleteAllModels(context)
        }
        NotedWidgetUpdater.updateAll(context)
    }

    companion object {
        fun parseEnabledPackages(csv: String?): Set<String> {
            if (csv == null) return SupportedApps.DEFAULT_PACKAGES
            return csv.split(',')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toSet()
        }

        fun buildSenderKey(sender: String, chatKey: String): String {
            val clean = sender.trim().lowercase()
            return if (clean.isNotEmpty() && clean != "unknown" && clean != "you") {
                "sender::$clean"
            } else {
                chatKey.trim().lowercase()
            }
        }
    }
}
