package com.briefradar.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged

@Dao
interface RawNotificationDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllIgnoreDuplicates(items: List<RawNotificationEntity>): List<Long>

    @Query("SELECT * FROM raw_notifications WHERE processState = :state ORDER BY postedAt ASC LIMIT :limit")
    suspend fun getByState(state: RawProcessState, limit: Int = 200): List<RawNotificationEntity>

    @Query("SELECT * FROM raw_notifications ORDER BY postedAt DESC LIMIT :limit")
    suspend fun getRecent(limit: Int = 200): List<RawNotificationEntity>

    @Query("SELECT * FROM raw_notifications WHERE chatKey = :chatKey AND postedAt >= :sinceEpoch ORDER BY postedAt DESC LIMIT 80")
    suspend fun getRecentByChatSince(chatKey: String, sinceEpoch: Long): List<RawNotificationEntity>

    @Query("SELECT COUNT(*) FROM raw_notifications WHERE contentHash = :contentHash AND postedAt >= :sinceEpoch")
    suspend fun countByContentHashSince(contentHash: String, sinceEpoch: Long): Int

    @Query(
        """
        SELECT * FROM raw_notifications
        WHERE postedAt >= :sinceEpoch AND processState != 'RETRACTED'
        ORDER BY postedAt DESC
        LIMIT :limit
        """
    )
    suspend fun getRecentSince(sinceEpoch: Long, limit: Int = 250): List<RawNotificationEntity>

    @Query("SELECT * FROM raw_notifications ORDER BY postedAt DESC LIMIT :limit")
    fun observeRecent(limit: Int = 120): Flow<List<RawNotificationEntity>>

    @Query("SELECT COUNT(*) FROM raw_notifications WHERE processState = 'PENDING'")
    fun observePendingCount(): Flow<Int>

    @Query("UPDATE raw_notifications SET processState = :state WHERE id IN (:ids)")
    suspend fun updateState(ids: List<Long>, state: RawProcessState)

    @Query(
        """
        UPDATE raw_notifications 
        SET processState = 'RETRACTED' 
        WHERE packageName = :pkg AND chatKey = :chatKey AND sender = :sender 
          AND postedAt >= :sinceEpoch AND processState = 'PENDING'
        """
    )
    suspend fun markRecentRetracted(pkg: String, chatKey: String, sender: String, sinceEpoch: Long): Int

    @Query("DELETE FROM raw_notifications WHERE (processState != 'PENDING' AND postedAt < :processedBefore) OR postedAt < :hardBefore")
    suspend fun purgeOld(processedBefore: Long, hardBefore: Long): Int

    @Query("DELETE FROM raw_notifications")
    suspend fun deleteAll()
}

@Dao
interface BriefItemDao {
    @Query("SELECT * FROM brief_items WHERE status = 'INBOX' ORDER BY COALESCE(dueAtEpoch, createdAt) ASC, createdAt DESC")
    fun observeInboxItems(): Flow<List<BriefItemEntity>>

    @Query("SELECT * FROM brief_items WHERE isCompleted = 0 AND status NOT IN ('DONE', 'DISMISSED') ORDER BY COALESCE(eventStartMillis, dueAtEpoch, scheduledStartMillis, createdAt) ASC LIMIT 40")
    suspend fun getAllOpenItems(): List<BriefItemEntity>

    @Query("UPDATE brief_items SET replied = 1, updatedAt = :now WHERE id = :id")
    suspend fun markReplied(id: Long, now: Long = System.currentTimeMillis())

    @Query("UPDATE brief_items SET replied = 1, updatedAt = :now WHERE chatKey = :chatKey AND isCompleted = 0")
    suspend fun markRepliedForChat(chatKey: String, now: Long = System.currentTimeMillis())

    @Query(
        """
        SELECT * FROM brief_items 
        WHERE status = 'SCHEDULED' OR (status = 'SNOOZED' AND snoozeUntil <= :nowEpoch)
        ORDER BY COALESCE(scheduledStartMillis, dueAtEpoch, createdAt) ASC
        """
    )
    fun observeFlowItems(nowEpoch: Long = System.currentTimeMillis()): Flow<List<BriefItemEntity>>

    @Query("SELECT * FROM brief_items WHERE status = 'SCHEDULED'")
    suspend fun getScheduledItems(): List<BriefItemEntity>

    @Query("SELECT * FROM brief_items WHERE status IN ('INBOX', 'SCHEDULED')")
    suspend fun getActiveTriageItems(): List<BriefItemEntity>

    @Query("SELECT * FROM brief_items WHERE chatKey = :chatKey AND status IN ('INBOX', 'SCHEDULED') AND updatedAt >= :sinceEpoch")
    suspend fun findMergeCandidates(chatKey: String, sinceEpoch: Long): List<BriefItemEntity>

    @Query("SELECT * FROM brief_items WHERE (contentHash = :contentHash OR chatKey = :chatKey) AND createdAt >= :sinceEpoch")
    suspend fun findRecentDuplicates(chatKey: String, contentHash: String, sinceEpoch: Long): List<BriefItemEntity>

    @Query("SELECT * FROM brief_items WHERE status = 'DONE' ORDER BY updatedAt DESC LIMIT 50")
    fun observeCompletedItems(): Flow<List<BriefItemEntity>>

    @Query(
        """
        SELECT * FROM brief_items
        WHERE isImportant = 1
          AND isCompleted = 0
          AND status NOT IN ('DONE', 'DISMISSED')
          AND (eventStartMillis IS NULL OR eventStartMillis >= :minEventMillis)
        ORDER BY CASE WHEN eventStartMillis IS NULL THEN 1 ELSE 0 END, eventStartMillis ASC, createdAt DESC
        """
    )
    fun observeUpcomingImportantRaw(minEventMillis: Long): Flow<List<BriefItemEntity>>

    fun observeImportantItems(minEventMillis: Long): Flow<List<BriefItemEntity>> =
        observeUpcomingImportantRaw(minEventMillis).distinctUntilChanged()

    @Query(
        """
        SELECT * FROM brief_items
        WHERE isImportant = 1
          AND isCompleted = 0
          AND reminderMuted = 0
          AND status NOT IN ('DONE', 'DISMISSED')
          AND eventStartMillis IS NOT NULL
          AND eventStartMillis > :nowEpoch
        ORDER BY eventStartMillis ASC
        """
    )
    suspend fun getFutureImportantActive(nowEpoch: Long): List<BriefItemEntity>

    @Query("SELECT * FROM brief_items WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): BriefItemEntity?

    @Query("SELECT * FROM brief_items ORDER BY createdAt DESC LIMIT 500")
    suspend fun getAllForBackup(): List<BriefItemEntity>

    @Query("SELECT id FROM brief_items WHERE isImportant = 1 AND isCompleted = 0 AND status NOT IN ('DONE', 'DISMISSED')")
    suspend fun getAllActiveImportantIds(): List<Long>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(item: BriefItemEntity): Long

    @Update
    suspend fun updateItem(item: BriefItemEntity)

    @Query("SELECT * FROM brief_items WHERE itemFingerprint = :fingerprint LIMIT 1")
    suspend fun findByFingerprint(fingerprint: String): BriefItemEntity?

    @Query("UPDATE brief_items SET status = :status, snoozeUntil = :snoozeUntil, isCompleted = :isCompleted, updatedAt = :now WHERE id = :id")
    suspend fun updateStatus(
        id: Long,
        status: BriefStatus,
        snoozeUntil: Long?,
        isCompleted: Boolean = (status == BriefStatus.DONE || status == BriefStatus.DISMISSED),
        now: Long = System.currentTimeMillis()
    )

    @Query("UPDATE brief_items SET isImportant = :important, urgencyLabel = COALESCE(:urgencyLabel, urgencyLabel), updatedAt = :now WHERE id = :id")
    suspend fun setImportant(id: Long, important: Boolean, urgencyLabel: String?, now: Long = System.currentTimeMillis())

    @Query("UPDATE brief_items SET reminderMuted = :muted, updatedAt = :now WHERE id = :id")
    suspend fun setReminderMuted(id: Long, muted: Boolean, now: Long = System.currentTimeMillis())

    @Query("UPDATE brief_items SET status = 'SCHEDULED', scheduledStartMillis = :startMs, eventStartMillis = COALESCE(dueAtEpoch, :startMs), estimatedMinutes = :estMin, isCompleted = 0, updatedAt = :now WHERE id = :id")
    suspend fun scheduleItem(id: Long, startMs: Long, estMin: Int, now: Long = System.currentTimeMillis())

    @Query("UPDATE brief_items SET keepBothOnConflict = 1, updatedAt = :now WHERE id IN (:ids)")
    suspend fun markKeepBoth(ids: List<Long>, now: Long = System.currentTimeMillis())

    @Query("SELECT * FROM brief_items WHERE status = 'SNOOZED' AND snoozeUntil <= :nowEpoch")
    suspend fun getDueSnoozed(nowEpoch: Long): List<BriefItemEntity>

    @Query("UPDATE brief_items SET status = 'DISMISSED', isCompleted = 1, updatedAt = :now WHERE chatKey = :chatKey AND status IN ('INBOX', 'SCHEDULED')")
    suspend fun dismissOpenForChat(chatKey: String, now: Long = System.currentTimeMillis())

    @Query("DELETE FROM brief_items WHERE (status IN ('DONE', 'DISMISSED') AND updatedAt < :cutoffEpoch)")
    suspend fun purgeCompletedBefore(cutoffEpoch: Long): Int

    @Query("DELETE FROM brief_items")
    suspend fun deleteAll()
}

@Dao
interface ChatRuleDao {
    @Query("SELECT * FROM chat_rules ORDER BY isMuted DESC, updatedAt DESC")
    fun observeAllRules(): Flow<List<ChatRuleEntity>>

    @Query("SELECT * FROM chat_rules ORDER BY updatedAt DESC")
    suspend fun getAllRules(): List<ChatRuleEntity>

    @Query("SELECT * FROM chat_rules WHERE chatKey = :chatKey LIMIT 1")
    suspend fun getRule(chatKey: String): ChatRuleEntity?

    @Upsert
    suspend fun upsert(rule: ChatRuleEntity)

    @Query("UPDATE chat_rules SET isMuted = :muted, updatedAt = :now WHERE chatKey = :chatKey")
    suspend fun setMuted(chatKey: String, muted: Boolean, now: Long = System.currentTimeMillis())

    @Query("DELETE FROM chat_rules")
    suspend fun deleteAll()
}

@Dao
interface SelfProfileDao {
    @Query("SELECT * FROM self_profile WHERE id = 1")
    fun observeProfile(): Flow<SelfProfileEntity?>

    @Query("SELECT * FROM self_profile WHERE id = 1")
    suspend fun getProfile(): SelfProfileEntity?

    @Upsert
    suspend fun upsert(profile: SelfProfileEntity)
}

@Dao
interface TelemetryDao {
    @Insert
    suspend fun insert(entity: TelemetryEntity)

    @Query("SELECT COALESCE(SUM(capturedCount), 0) FROM processing_telemetry")
    fun observeTotalCaptured(): Flow<Int>

    @Query("SELECT COALESCE(SUM(stage0DroppedCount + stage1DroppedCount), 0) FROM processing_telemetry")
    fun observeTotalFilteredOut(): Flow<Int>

    @Query("SELECT * FROM processing_telemetry ORDER BY timestamp DESC LIMIT 1")
    fun observeLatestRun(): Flow<TelemetryEntity?>

    @Query("DELETE FROM processing_telemetry WHERE timestamp < :beforeEpoch")
    suspend fun purgeOld(beforeEpoch: Long)

    @Query("DELETE FROM processing_telemetry")
    suspend fun deleteAll()
}

@Dao
interface ContactMemoryDao {
    @Query("SELECT * FROM contact_memory ORDER BY tier ASC, actedCount DESC, lastInteractionMillis DESC")
    fun observeAll(): Flow<List<ContactMemoryEntity>>

    @Query("SELECT * FROM contact_memory ORDER BY tier ASC, actedCount DESC, lastInteractionMillis DESC")
    suspend fun getAll(): List<ContactMemoryEntity>

    @Query("SELECT * FROM contact_memory WHERE senderKey = :senderKey LIMIT 1")
    suspend fun getByKey(senderKey: String): ContactMemoryEntity?

    @Upsert
    suspend fun upsert(entity: ContactMemoryEntity)

    @Query("DELETE FROM contact_memory")
    suspend fun deleteAll()
}
