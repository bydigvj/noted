package com.briefradar.app.worker

import android.content.Context
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.multiprocess.RemoteCoroutineWorker
import java.util.concurrent.TimeUnit

/**
 * Executes Stage 2 AI triage inside the isolated :ai process via WorkManager multiprocess.
 */
class IsolatedTriageRemoteWorker(
    appContext: Context,
    params: WorkerParameters
) : RemoteCoroutineWorker(appContext, params) {

    override suspend fun doRemoteWork(): Result {
        val isManual = inputData.getBoolean(KEY_MANUAL_TRIGGER, false)
        val postDigest = inputData.getBoolean(KEY_POST_DIGEST, !isManual)
        return try {
            TriagePipelineRunner.runBatch(
                context = applicationContext,
                isManualUserTriggered = isManual,
                postDigestIfNew = postDigest
            )
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    companion object {
        const val KEY_MANUAL_TRIGGER = "manual_trigger"
        const val KEY_POST_DIGEST = "post_digest"
        private const val UNIQUE_PERIODIC_NAME = "briefradar_periodic_triage"
        private const val UNIQUE_IMMEDIATE_NAME = "briefradar_immediate_triage"

        private fun baseInputData(context: Context, manual: Boolean, postDigest: Boolean): Data {
            return Data.Builder()
                .putString(ARGUMENT_PACKAGE_NAME, context.packageName)
                .putString(ARGUMENT_CLASS_NAME, AiRemoteWorkerService::class.java.name)
                .putBoolean(KEY_MANUAL_TRIGGER, manual)
                .putBoolean(KEY_POST_DIGEST, postDigest)
                .build()
        }

        fun schedulePeriodicDigestTriage(context: Context) {
            val request = PeriodicWorkRequestBuilder<IsolatedTriageRemoteWorker>(6, TimeUnit.HOURS)
                .setInputData(baseInputData(context, manual = false, postDigest = true))
                .build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_PERIODIC_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request
            )
        }

        fun enqueueImmediateScan(context: Context) {
            val request = OneTimeWorkRequestBuilder<IsolatedTriageRemoteWorker>()
                .setInputData(baseInputData(context, manual = true, postDigest = false))
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_IMMEDIATE_NAME,
                ExistingWorkPolicy.KEEP,
                request
            )
        }
    }
}
