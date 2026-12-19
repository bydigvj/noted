package com.briefradar.app

import android.app.Application
import androidx.work.Configuration
import com.briefradar.app.ai.ModelDownloadWorker
import com.briefradar.app.ai.ModelRegistry
import com.briefradar.app.capture.BriefRadarNotificationService
import com.briefradar.app.data.repository.BriefRepository
import com.briefradar.app.reminder.EventReminderScheduler
import com.briefradar.app.worker.DigestNotificationHelper
import com.briefradar.app.worker.IsolatedTriageRemoteWorker
import com.briefradar.app.worker.RetentionCleanupWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class BriefRadarApp : Application(), Configuration.Provider {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setDefaultProcessName(packageName)
            .build()

    override fun onCreate() {
        super.onCreate()
        if (isMainProcess()) {
            DigestNotificationHelper.ensureChannel(this)
            EventReminderScheduler.ensureChannel(this)
            BriefRadarNotificationService.ensureRebind(this)
            IsolatedTriageRemoteWorker.schedulePeriodicDigestTriage(this)
            RetentionCleanupWorker.scheduleDaily(this)

            // Auto-setup Tier 1 (SmolLM2-135M) from assets/models/ or background WorkManager
            appScope.launch {
                runCatching { BriefRepository(this@BriefRadarApp).ensureInstagramEnabledOnce() }
                val copied = ModelRegistry.ensureTier1FromAssetsIfPresent(this@BriefRadarApp)
                if (!copied) {
                    ModelDownloadWorker.enqueueAutoTier1Setup(this@BriefRadarApp)
                }
            }
        }
    }

    private fun isMainProcess(): Boolean = getProcessName() == packageName
}
