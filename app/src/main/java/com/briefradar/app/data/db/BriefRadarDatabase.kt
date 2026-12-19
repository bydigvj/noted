package com.briefradar.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        RawNotificationEntity::class,
        BriefItemEntity::class,
        ChatRuleEntity::class,
        SelfProfileEntity::class,
        TelemetryEntity::class,
        ContactMemoryEntity::class
    ],
    version = 5,
    exportSchema = true
)
@TypeConverters(Converters::class)
abstract class BriefRadarDatabase : RoomDatabase() {
    abstract fun rawNotificationDao(): RawNotificationDao
    abstract fun briefItemDao(): BriefItemDao
    abstract fun chatRuleDao(): ChatRuleDao
    abstract fun selfProfileDao(): SelfProfileDao
    abstract fun telemetryDao(): TelemetryDao
    abstract fun contactMemoryDao(): ContactMemoryDao

    companion object {
        const val DB_NAME = "briefradar.db"

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE brief_items ADD COLUMN isImportant INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE brief_items ADD COLUMN urgencyLabel TEXT")
                db.execSQL("ALTER TABLE brief_items ADD COLUMN eventStartMillis INTEGER")
                db.execSQL("ALTER TABLE brief_items ADD COLUMN reminderMuted INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE brief_items ADD COLUMN isCompleted INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE brief_items ADD COLUMN isGroupChat INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE brief_items SET isCompleted = 1 WHERE status IN ('DONE', 'DISMISSED')")
                db.execSQL("UPDATE brief_items SET eventStartMillis = COALESCE(dueAtEpoch, scheduledStartMillis)")
                db.execSQL("UPDATE brief_items SET isImportant = 1 WHERE bucket = 'DEADLINE' AND isCompleted = 0")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_brief_items_isImportant_isCompleted_eventStartMillis ON brief_items(isImportant, isCompleted, eventStartMillis)")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE brief_items ADD COLUMN replied INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS contact_memory (
                        senderKey TEXT NOT NULL PRIMARY KEY,
                        displayName TEXT NOT NULL,
                        tier TEXT NOT NULL DEFAULT 'NORMAL',
                        actedCount INTEGER NOT NULL DEFAULT 0,
                        dismissedCount INTEGER NOT NULL DEFAULT 0,
                        lastInteractionMillis INTEGER NOT NULL DEFAULT 0
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_contact_memory_tier_lastInteractionMillis ON contact_memory(tier, lastInteractionMillis)")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE raw_notifications ADD COLUMN contentHash TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE raw_notifications ADD COLUMN normalizedBody TEXT NOT NULL DEFAULT ''")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_raw_notifications_contentHash_postedAt ON raw_notifications(contentHash, postedAt)")
                db.execSQL("ALTER TABLE brief_items ADD COLUMN hasExplicitTime INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE brief_items ADD COLUMN contentHash TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE brief_items ADD COLUMN normalizedBody TEXT NOT NULL DEFAULT ''")
            }
        }

        @Volatile
        private var INSTANCE: BriefRadarDatabase? = null

        fun getInstance(context: Context): BriefRadarDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    BriefRadarDatabase::class.java,
                    DB_NAME
                )
                    .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                    .addMigrations(MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
