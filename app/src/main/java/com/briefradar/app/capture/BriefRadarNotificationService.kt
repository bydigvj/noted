package com.briefradar.app.capture

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.briefradar.app.data.db.BriefRadarDatabase
import com.briefradar.app.data.db.ChatRuleEntity
import com.briefradar.app.data.db.RawNotificationEntity
import com.briefradar.app.data.db.RawProcessState
import com.briefradar.app.data.db.TelemetryEntity
import com.briefradar.app.data.repository.PendingIntentCache
import com.briefradar.app.flow.TaskExtractor
import com.briefradar.app.nlp.Stage0Filter
import com.briefradar.app.worker.TriagePipelineRunner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Thread-safe rolling deduplication window holding the last 500 content hashes
 * (appName + conversationTitle + sender + text) so reposted stacked notifications
 * never produce duplicate entries even when sbn.postTime shifts.
 */
class RollingDedupWindow(private val capacity: Int = 500) {
    private val map = object : LinkedHashMap<String, Boolean>(capacity, 0.75f, false) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>?): Boolean {
            return size > capacity
        }
    }

    @Synchronized
    fun addIfNew(hash: String): Boolean {
        if (map.containsKey(hash)) return false
        map[hash] = true
        return true
    }

    @Synchronized
    fun seed(hashes: Iterable<String>) {
        hashes.forEach { map[it] = true }
    }
}

/**
 * Ultra-lean NotificationListenerService (<35 MB RSS).
 * Performs zero blocking work on the binder thread and never loads ML models.
 */
class BriefRadarNotificationService : NotificationListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val ingestQueue = Channel<NotificationPayload>(capacity = 256)
    private val rollingWindow = RollingDedupWindow(capacity = 500)
    @Volatile
    private var autoTriageJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        seedRollingWindowFromDb()
        startIngestionLoop()
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        // Backfill any unread notifications already sitting in the notification shade.
        runCatching {
            activeNotifications?.forEach { sbn ->
                onNotificationPosted(sbn)
            }
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val notification = sbn?.notification ?: return
        if (sbn.packageName == applicationContext.packageName) return

        val flags = notification.flags
        val extras = notification.extras
        val quickText = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        if ((flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
        if ((flags and Notification.FLAG_ONGOING_EVENT) != 0) return
        if (NotificationExtractor.isPlaceholderText(quickText) &&
            extras?.getCharSequenceArray(Notification.EXTRA_TEXT_LINES).isNullOrEmpty()
        ) {
            return
        }

        val payload = runCatching { NotificationExtractor.fromStatusBarNotification(sbn) }.getOrNull() ?: return
        if (InstagramNotificationGate.shouldIgnorePayload(payload)) return

        val chatTitle = payload.conversationTitle ?: payload.title
        if (!chatTitle.isNullOrBlank()) {
            val chatKey = NotificationExtractor.buildChatKey(sbn.packageName, chatTitle)
            PendingIntentCache.put(chatKey, notification.contentIntent)
            val senderName = payload.messagingMessages.lastOrNull()?.sender ?: payload.title ?: chatTitle
            runCatching { ReplyActionCache.captureFromNotification(sbn, chatKey, chatTitle, senderName) }
        }

        ingestQueue.trySend(payload)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        ReplyActionCache.removeBySbnKey(sbn?.key)
    }

    private fun seedRollingWindowFromDb() {
        val db = BriefRadarDatabase.getInstance(applicationContext)
        scope.launch {
            runCatching {
                val recent = db.rawNotificationDao().getRecent(limit = 200)
                val hashes = recent.asReversed().map { item ->
                    NotificationExtractor.computeContentHash(
                        packageName = item.packageName,
                        conversationTitle = item.chatTitle,
                        sender = item.sender,
                        text = item.text
                    )
                }
                rollingWindow.seed(hashes)
            }
        }
    }

    private fun startIngestionLoop() {
        val db = BriefRadarDatabase.getInstance(applicationContext)
        val rawDao = db.rawNotificationDao()
        val profileDao = db.selfProfileDao()
        val chatRuleDao = db.chatRuleDao()
        val telemetryDao = db.telemetryDao()

        scope.launch {
            for (payload in ingestQueue) {
                runCatching {
                    val profile = profileDao.getProfile()
                    val enabledPkgs = profile?.enabledPackagesCsv
                        ?.split(',')
                        ?.map { it.trim() }
                        ?.filter { it.isNotEmpty() }
                        ?.toSet()
                        ?: SupportedApps.DEFAULT_PACKAGES

                    if (payload.packageName !in enabledPkgs) return@runCatching

                    val extracted = NotificationExtractor.extract(payload)
                    if (extracted.isEmpty()) return@runCatching

                    val toInsert = mutableListOf<RawNotificationEntity>()
                    var stage0Dropped = 0
                    var silentCaptureMatch = false

                    for (msg in extracted) {
                        if (msg.isDeletionNotice) {
                            rawDao.markRecentRetracted(
                                pkg = msg.packageName,
                                chatKey = msg.chatKey,
                                sender = msg.sender,
                                sinceEpoch = msg.postedAtMs - 15 * 60 * 1000L
                            )
                            continue
                        }

                        if (!rollingWindow.addIfNew(msg.contentHash)) {
                            // Reposted stacked notification already captured in rolling window.
                            if (SilentCapturePrefs.isSilentCapture(applicationContext, msg.chatTitle, msg.chatKey)) {
                                silentCaptureMatch = true
                            }
                            continue
                        }

                        val existingRule = chatRuleDao.getRule(msg.chatKey)
                        if (existingRule == null) {
                            chatRuleDao.upsert(
                                ChatRuleEntity(
                                    chatKey = msg.chatKey,
                                    packageName = msg.packageName,
                                    displayTitle = msg.chatTitle,
                                    updatedAt = msg.postedAtMs
                                )
                            )
                        } else if (existingRule.isMuted) {
                            stage0Dropped++
                            continue
                        }

                        if (SilentCapturePrefs.isSilentCapture(applicationContext, msg.chatTitle, msg.chatKey)) {
                            silentCaptureMatch = true
                        }

                        val dropReason = Stage0Filter.checkDropReason(
                            packageName = msg.packageName,
                            sender = msg.sender,
                            text = msg.text,
                            selfDisplayName = profile?.displayName.orEmpty()
                        )

                        // Strict 24h DB deduplication: same contentHash OR >85% token overlap in same chat
                        val since24h = msg.postedAtMs - 24L * 60L * 60_000L
                        val exactDupCount = rawDao.countByContentHashSince(msg.contentHash, since24h)
                        if (exactDupCount > 0) {
                            continue
                        }
                        val recentInChat = rawDao.getRecentByChatSince(msg.chatKey, since24h)
                        val isNearDup = recentInChat.any { existing ->
                            existing.normalizedBody == msg.normalizedBody ||
                                TaskExtractor.tokenOverlapRatio(existing.text, msg.text) > 0.85
                        }
                        if (isNearDup) {
                            continue
                        }

                        val state = if (dropReason != null) {
                            stage0Dropped++
                            RawProcessState.DROPPED_NOISE
                        } else {
                            RawProcessState.PENDING
                        }

                        toInsert += RawNotificationEntity(
                            dedupKey = msg.dedupKey,
                            sbnKey = msg.sbnKey,
                            packageName = msg.packageName,
                            chatKey = msg.chatKey,
                            chatTitle = msg.chatTitle,
                            sender = msg.sender,
                            text = msg.text,
                            isGroup = msg.isGroup,
                            postedAt = msg.postedAtMs,
                            processState = state,
                            contentHash = msg.contentHash,
                            normalizedBody = msg.normalizedBody
                        )
                    }

                    if (toInsert.isNotEmpty()) {
                        val insertedIds = rawDao.insertAllIgnoreDuplicates(toInsert)
                        val newlyInserted = insertedIds.count { it != -1L }
                        val anyPending = toInsert.any { it.processState == RawProcessState.PENDING }
                        if (newlyInserted > 0) {
                            telemetryDao.insert(
                                TelemetryEntity(
                                    timestamp = System.currentTimeMillis(),
                                    capturedCount = newlyInserted,
                                    stage0DroppedCount = stage0Dropped
                                )
                            )
                            if (anyPending) {
                                scheduleRealtimeTriage()
                            }
                        }
                    }

                    // Silent-Capture Groups: immediately clear from notification shade after saving.
                    if (silentCaptureMatch) {
                        runCatching { cancelNotification(payload.sbnKey) }
                    }
                }
            }
        }
    }

    private fun scheduleRealtimeTriage() {
        autoTriageJob?.cancel()
        autoTriageJob = scope.launch {
            delay(350L)
            runCatching {
                TriagePipelineRunner.runBatch(
                    context = applicationContext,
                    isManualUserTriggered = false,
                    postDigestIfNew = false
                )
            }
        }
    }

    override fun onDestroy() {
        ingestQueue.close()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        fun isNotificationAccessGranted(context: Context): Boolean {
            val enabledListeners = Settings.Secure.getString(
                context.contentResolver,
                "enabled_notification_listeners"
            ) ?: return false
            val component = ComponentName(context, BriefRadarNotificationService::class.java)
            return enabledListeners.contains(component.flattenToString()) ||
                enabledListeners.contains(component.flattenToShortString())
        }

        fun ensureRebind(context: Context) {
            if (isNotificationAccessGranted(context)) {
                runCatching {
                    requestRebind(ComponentName(context, BriefRadarNotificationService::class.java))
                }
            }
        }
    }
}
