package com.briefradar.app.ai

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.briefradar.app.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

class ModelDownloadWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val modelId = inputData.getString(KEY_MODEL_ID) ?: ModelRegistry.TIER1_ID
        val spec = ModelRegistry.specForId(modelId) ?: ModelRegistry.TIER1_FAST
        return createForegroundInfo(spec.shortLabel, 0)
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val modelId = inputData.getString(KEY_MODEL_ID) ?: ModelRegistry.TIER1_ID
        val spec = ModelRegistry.specForId(modelId)
            ?: return@withContext failure(modelId, "Unknown model: $modelId")

        // Offline asset copy check for Tier 1
        if (spec.id == ModelRegistry.TIER1_ID && ModelRegistry.ensureTier1FromAssetsIfPresent(applicationContext)) {
            val f = ModelRegistry.modelFileFor(applicationContext, spec)
            return@withContext Result.success(progressData(spec.id, 100, f.length(), f.length()))
        }

        val targetFile = ModelRegistry.modelFileFor(applicationContext, spec)
        if (targetFile.exists() && targetFile.length() > 1_024L * 1_024L) {
            return@withContext Result.success(progressData(spec.id, 100, targetFile.length(), targetFile.length()))
        }

        runCatching { setForeground(createForegroundInfo(spec.shortLabel, 0)) }

        val partFile = File(targetFile.parentFile, "${spec.fileName}.part")
        var connection: HttpURLConnection? = null
        try {
            var existingBytes = if (partFile.exists()) partFile.length() else 0L
            connection = openFollowingRedirects(spec.downloadUrl, rangeStartBytes = existingBytes)
            var code = connection.responseCode

            // If partial range was stale or rejected (416), restart cleanly from byte 0.
            if (code == 416 && existingBytes > 0L) {
                connection.disconnect()
                partFile.delete()
                existingBytes = 0L
                connection = openFollowingRedirects(spec.downloadUrl, rangeStartBytes = 0L)
                code = connection.responseCode
            }

            if (code !in 200..299) {
                if (code in 400..499) {
                    partFile.delete()
                }
                return@withContext failure(spec.id, "HTTP $code from host")
            }

            val isResumed = (code == 206 && existingBytes > 0L)
            if (!isResumed && partFile.exists()) {
                partFile.delete()
                existingBytes = 0L
            }

            val contentLen = connection.contentLengthLong.takeIf { it > 0L } ?: 0L
            val contentRangeTotal = parseContentRangeTotal(connection.getHeaderField("Content-Range"))
            val totalBytes = when {
                contentRangeTotal > 0L -> contentRangeTotal
                isResumed && contentLen > 0L -> existingBytes + contentLen
                contentLen > 0L -> contentLen
                else -> 0L
            }

            val remainingNeeded = if (totalBytes > 0L) (totalBytes - existingBytes).coerceAtLeast(0L) else 0L
            val freeBytes = ModelRegistry.availableStorageBytes(applicationContext)
            if (remainingNeeded > 0L && freeBytes < remainingNeeded + 32L * 1024L * 1024L) {
                val needMb = (remainingNeeded + 32L * 1024L * 1024L) / (1024L * 1024L)
                val freeMb = freeBytes / (1024L * 1024L)
                return@withContext failure(spec.id, "Insufficient storage (${freeMb} MB free, need ${needMb} MB)")
            }

            var downloaded = existingBytes
            var lastReportMs = 0L
            var lastNotifPct = -1
            val buffer = ByteArray(64 * 1024)

            val initialPct = if (totalBytes > 0L) ((downloaded * 100) / totalBytes).toInt().coerceIn(0, 99) else 0
            setProgress(progressData(spec.id, initialPct, downloaded, totalBytes))

            connection.inputStream.use { input ->
                FileOutputStream(partFile, isResumed).use { output ->
                    while (true) {
                        if (isStopped) {
                            // Keep .part on stop unless user explicitly cancelled via cancel().
                            return@withContext failure(spec.id, "Download interrupted")
                        }
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloaded += read

                        val now = System.currentTimeMillis()
                        if (now - lastReportMs >= 250L || (totalBytes > 0L && downloaded >= totalBytes)) {
                            lastReportMs = now
                            val pct = if (totalBytes > 0L) {
                                ((downloaded * 100) / totalBytes).toInt().coerceIn(0, 99)
                            } else {
                                0
                            }
                            setProgress(progressData(spec.id, pct, downloaded, totalBytes))
                            if (pct >= lastNotifPct + 5) {
                                lastNotifPct = pct
                                runCatching { setForeground(createForegroundInfo(spec.shortLabel, pct)) }
                            }
                        }
                    }
                }
            }

            if (partFile.exists() && partFile.length() > 1_024L * 1_024L) {
                if (targetFile.exists()) targetFile.delete()
                if (!partFile.renameTo(targetFile)) {
                    partFile.copyTo(targetFile, overwrite = true)
                    partFile.delete()
                }
                // Auto-switch to Tier 2 once downloaded; preserve explicit Tier 1 if Tier 1 downloaded
                if (spec.id == ModelRegistry.TIER2_ID || ModelRegistry.getPreferredModelId(applicationContext) == null) {
                    ModelRegistry.setPreferredModelId(applicationContext, spec.id)
                }
                Result.success(progressData(spec.id, 100, targetFile.length(), targetFile.length()))
            } else {
                partFile.delete()
                failure(spec.id, "Downloaded file incomplete")
            }
        } catch (_: UnknownHostException) {
            if (runAttemptCount < 2) Result.retry() else failure(spec.id, "No internet connection")
        } catch (io: IOException) {
            if (runAttemptCount < 3) Result.retry() else failure(spec.id, "Network error: ${io.message ?: "interrupted"}")
        } catch (e: Exception) {
            partFile.delete()
            failure(spec.id, "Error: ${e.message ?: "unknown failure"}")
        } finally {
            connection?.disconnect()
        }
    }

    private fun parseContentRangeTotal(header: String?): Long {
        if (header.isNullOrBlank()) return 0L
        val totalPart = header.substringAfterLast('/', "").trim()
        return totalPart.toLongOrNull()?.takeIf { it > 0L } ?: 0L
    }

    private fun openFollowingRedirects(
        startUrl: String,
        rangeStartBytes: Long = 0L,
        maxHops: Int = 10
    ): HttpURLConnection {
        var currentUrl = startUrl
        repeat(maxHops) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 30_000
                readTimeout = 90_000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "Noted-Android/1.0")
                setRequestProperty("Accept-Encoding", "identity")
                if (rangeStartBytes > 0L) {
                    setRequestProperty("Range", "bytes=$rangeStartBytes-")
                }
            }
            val code = conn.responseCode
            if (code in listOf(301, 302, 303, 307, 308)) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) {
                    throw IOException("Redirect ($code) missing Location header")
                }
                currentUrl = URL(URL(currentUrl), location).toString()
            } else {
                return conn
            }
        }
        throw IOException("Too many HTTP redirects")
    }

    private fun createForegroundInfo(modelLabel: String, percent: Int): ForegroundInfo {
        ensureDownloadChannel(applicationContext)
        val notif = NotificationCompat.Builder(applicationContext, DOWNLOAD_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_briefradar)
            .setContentTitle("Downloading $modelLabel")
            .setContentText(if (percent > 0) "$percent% complete" else "Connecting...")
            .setProgress(100, percent, percent <= 0)
            .setOngoing(true)
            .setSilent(true)
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                DOWNLOAD_NOTIFICATION_ID,
                notif,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(DOWNLOAD_NOTIFICATION_ID, notif)
        }
    }

    private fun progressData(modelId: String, pct: Int, downloaded: Long, total: Long): Data =
        Data.Builder()
            .putString(KEY_MODEL_ID, modelId)
            .putInt(KEY_PROGRESS, pct)
            .putLong(KEY_DOWNLOADED_BYTES, downloaded)
            .putLong(KEY_TOTAL_BYTES, total)
            .build()

    private fun failure(modelId: String, reason: String): Result =
        Result.failure(
            Data.Builder()
                .putString(KEY_MODEL_ID, modelId)
                .putString(KEY_ERROR, reason)
                .build()
        )

    companion object {
        const val KEY_MODEL_ID = "model_id"
        const val KEY_AUTO_SETUP = "auto_setup"
        const val KEY_PROGRESS = "progress_pct"
        const val KEY_DOWNLOADED_BYTES = "downloaded_bytes"
        const val KEY_TOTAL_BYTES = "total_bytes"
        const val KEY_ERROR = "error_message"
        private const val LEGACY_UNIQUE_WORK_NAME = "briefradar_model_download"
        const val UNIQUE_WORK_NAME = "briefradar_model_download_v2"
        const val TAG_MODEL_PREFIX = "model:"
        private const val DOWNLOAD_CHANNEL_ID = "briefradar_downloads"
        private const val DOWNLOAD_NOTIFICATION_ID = 4409

        fun ensureDownloadChannel(context: Context) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(DOWNLOAD_CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        DOWNLOAD_CHANNEL_ID,
                        "On-Device AI Downloads",
                        NotificationManager.IMPORTANCE_LOW
                    ).apply {
                        setShowBadge(false)
                    }
                )
            }
        }

        fun extractModelIdFromTags(tags: Set<String>): String? =
            tags.firstOrNull { it.startsWith(TAG_MODEL_PREFIX) }?.removePrefix(TAG_MODEL_PREFIX)

        fun enqueueAutoTier1Setup(context: Context) {
            if (ModelRegistry.isModelDownloaded(context, ModelRegistry.TIER1_FAST)) return
            val wm = WorkManager.getInstance(context)
            wm.cancelUniqueWork(LEGACY_UNIQUE_WORK_NAME)

            val request = OneTimeWorkRequestBuilder<ModelDownloadWorker>()
                .addTag("$TAG_MODEL_PREFIX${ModelRegistry.TIER1_ID}")
                .setInputData(
                    Data.Builder()
                        .putString(KEY_MODEL_ID, ModelRegistry.TIER1_ID)
                        .putBoolean(KEY_AUTO_SETUP, true)
                        .build()
                )
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
                .build()

            wm.enqueueUniqueWork(
                UNIQUE_WORK_NAME,
                ExistingWorkPolicy.KEEP,
                request
            )
        }

        fun enqueueDownload(context: Context, modelId: String) {
            val wm = WorkManager.getInstance(context)
            wm.cancelUniqueWork(LEGACY_UNIQUE_WORK_NAME)

            val request = OneTimeWorkRequestBuilder<ModelDownloadWorker>()
                .addTag("$TAG_MODEL_PREFIX$modelId")
                .setInputData(
                    Data.Builder()
                        .putString(KEY_MODEL_ID, modelId)
                        .putBoolean(KEY_AUTO_SETUP, false)
                        .build()
                )
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
                .build()

            wm.enqueueUniqueWork(
                UNIQUE_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request
            )
        }

        fun cancel(context: Context) {
            val wm = WorkManager.getInstance(context)
            wm.cancelUniqueWork(LEGACY_UNIQUE_WORK_NAME)
            wm.cancelUniqueWork(UNIQUE_WORK_NAME)
            // Clean up any partial files on explicit cancel.
            ModelRegistry.modelsDir(context).listFiles()
                ?.filter { it.name.endsWith(".part") }
                ?.forEach { it.delete() }
        }
    }
}
