package com.briefradar.app.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.briefradar.app.data.db.BriefRadarDatabase
import java.util.concurrent.TimeUnit

/**
 * Enforces BriefRadar's strict local retention policy:
 * - Processed raw messages purged after 24h (unprocessed capped at 72h)
 * - Done / Dismissed brief items purged after 14 days
 */
class RetentionCleanupWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val now = System.currentTimeMillis()
        val db = BriefRadarDatabase.getInstance(applicationContext)

        db.rawNotificationDao().purgeOld(
            processedBefore = now - 24L * 60 * 60 * 1000,
            hardBefore = now - 72L * 60 * 60 * 1000
        )
        db.briefItemDao().purgeCompletedBefore(
            cutoffEpoch = now - 14L * 24 * 60 * 60 * 1000
        )
        db.telemetryDao().purgeOld(
            beforeEpoch = now - 30L * 24 * 60 * 60 * 1000
        )
        return Result.success()
    }

    companion object {
        private const val UNIQUE_NAME = "briefradar_retention_cleanup"

        fun scheduleDaily(context: Context) {
            val req = PeriodicWorkRequestBuilder<RetentionCleanupWorker>(24, TimeUnit.HOURS)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                req
            )
        }
    }
}
