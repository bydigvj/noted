package com.briefradar.app.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.briefradar.app.data.db.BriefRadarDatabase
import com.briefradar.app.data.db.BriefStatus
import java.util.concurrent.TimeUnit

class SnoozeResurfaceWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val now = System.currentTimeMillis()
        val db = BriefRadarDatabase.getInstance(applicationContext)
        val dao = db.briefItemDao()
        val due = dao.getDueSnoozed(now)
        if (due.isEmpty()) return Result.success()

        for (item in due) {
            val targetStatus = if (item.scheduledStartMillis != null) {
                BriefStatus.SCHEDULED
            } else {
                BriefStatus.INBOX
            }
            dao.updateStatus(item.id, targetStatus, snoozeUntil = null, now = now)
        }

        DigestNotificationHelper.postSnoozeReminder(
            context = applicationContext,
            headline = due.first().summary,
            extraCount = (due.size - 1).coerceAtLeast(0)
        )
        return Result.success()
    }

    companion object {
        fun schedule(context: Context, itemId: Long, wakeAtMillis: Long) {
            val delayMs = (wakeAtMillis - System.currentTimeMillis()).coerceAtLeast(5_000L)
            val request = OneTimeWorkRequestBuilder<SnoozeResurfaceWorker>()
                .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                "briefradar_snooze_$itemId",
                ExistingWorkPolicy.REPLACE,
                request
            )
        }
    }
}
