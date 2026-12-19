package com.briefradar.app.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

enum class RawProcessState {
    PENDING,
    DROPPED_STAGE0,
    DROPPED_STAGE1,
    DROPPED_NOISE,
    LLM_IGNORED,
    EXTRACTED_LLM,
    LLM_GROUNDED_FIX,
    EXTRACTED_RULE,
    PROCESSED,
    RETRACTED
}

enum class BriefBucket {
    ASSIGNED,
    PLAN_DECISION,
    DEADLINE,
    REMINDER
}

enum class BriefStatus {
    INBOX,
    SCHEDULED,
    SNOOZED,
    DONE,
    DISMISSED
}

enum class InferenceTier {
    TIER_A_AICORE,
    TIER_B_LITERT_LM,
    TIER_C_ON_DEVICE
}

enum class ContactTier {
    VIP,
    NORMAL,
    LOW_PRIORITY
}

@Entity(
    tableName = "raw_notifications",
    indices = [
        Index(value = ["dedupKey"], unique = true),
        Index(value = ["processState", "postedAt"]),
        Index(value = ["packageName", "chatKey", "postedAt"]),
        Index(value = ["contentHash", "postedAt"])
    ]
)
data class RawNotificationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val dedupKey: String,
    val sbnKey: String,
    val packageName: String,
    val chatKey: String,
    val chatTitle: String,
    val sender: String,
    val text: String,
    val isGroup: Boolean,
    val postedAt: Long,
    val processState: RawProcessState = RawProcessState.PENDING,
    val stage1Score: Float = 0f,
    val stage1HintBucket: BriefBucket? = null,
    val contentHash: String = "",
    val normalizedBody: String = ""
)

@Entity(
    tableName = "brief_items",
    indices = [
        Index(value = ["itemFingerprint"], unique = true),
        Index(value = ["status", "scheduledStartMillis", "dueAtEpoch"]),
        Index(value = ["chatKey", "createdAt"]),
        Index(value = ["isImportant", "isCompleted", "eventStartMillis"])
    ]
)
data class BriefItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val bucket: BriefBucket,
    val summary: String,
    val originalQuote: String,
    val sourceApp: String,
    val chatKey: String,
    val chatTitle: String,
    val sender: String,
    val timePhrase: String?,
    val dueAtEpoch: Long?,
    val extractedLocation: String? = null,
    val estimatedMinutes: Int = 30,
    val scheduledStartMillis: Long? = null,
    val relatedCount: Int = 1,
    val keepBothOnConflict: Boolean = false,
    val confidence: Float,
    val inferenceTier: InferenceTier,
    val itemFingerprint: String,
    val status: BriefStatus = BriefStatus.INBOX,
    val snoozeUntil: Long? = null,
    val isImportant: Boolean = false,
    val urgencyLabel: String? = null,
    val eventStartMillis: Long? = null,
    val reminderMuted: Boolean = false,
    val isCompleted: Boolean = false,
    val isGroupChat: Boolean = false,
    val replied: Boolean = false,
    val hasExplicitTime: Boolean = false,
    val contentHash: String = "",
    val normalizedBody: String = "",
    val createdAt: Long,
    val updatedAt: Long
) {
    val scheduledEndMillis: Long?
        get() = scheduledStartMillis?.let { it + estimatedMinutes * 60_000L }
}

@Entity(tableName = "chat_rules")
data class ChatRuleEntity(
    @PrimaryKey val chatKey: String,
    val packageName: String,
    val displayTitle: String,
    val isMuted: Boolean = false,
    val noiseCount: Int = 0,
    val usefulCount: Int = 0,
    val updatedAt: Long
)

@Entity(tableName = "self_profile")
data class SelfProfileEntity(
    @PrimaryKey val id: Int = 1,
    val displayName: String = "",
    val aliasesCsv: String = "",
    val emailsCsv: String = "",
    val enabledPackagesCsv: String = "com.whatsapp,com.whatsapp.w4b,com.instagram.android,com.instagram.lite,com.google.android.gm,com.microsoft.office.outlook",
    val morningHour: Int = 8,
    val morningMinute: Int = 30,
    val eveningHour: Int = 20,
    val eveningMinute: Int = 30,
    val preferTierB: Boolean = false,
    val onboardingComplete: Boolean = false
)

@Entity(tableName = "processing_telemetry")
data class TelemetryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val timestamp: Long,
    val capturedCount: Int = 0,
    val stage0DroppedCount: Int = 0,
    val stage1DroppedCount: Int = 0,
    val aiProcessedBursts: Int = 0,
    val tierUsed: InferenceTier = InferenceTier.TIER_C_ON_DEVICE,
    val durationMs: Long = 0L
)

@Entity(
    tableName = "contact_memory",
    indices = [Index(value = ["tier", "lastInteractionMillis"])]
)
data class ContactMemoryEntity(
    @PrimaryKey val senderKey: String,
    val displayName: String,
    val tier: ContactTier = ContactTier.NORMAL,
    val actedCount: Int = 0,
    val dismissedCount: Int = 0,
    val lastInteractionMillis: Long = System.currentTimeMillis()
)
