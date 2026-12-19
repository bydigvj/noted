package com.briefradar.app.ai

import android.app.ActivityManager
import android.content.Context
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import com.briefradar.app.data.db.InferenceTier
import java.io.File

data class DeviceCapabilities(
    val totalRamGb: Double,
    val is64BitArm: Boolean,
    val isPowerSave: Boolean,
    val batteryPercent: Int,
    val thermalThrottled: Boolean,
    val aiCoreReady: Boolean,
    val downloadedTierBModel: File?,
    val activeModelSpec: LocalModelSpec?,
    val activeTier: InferenceTier,
    val reason: String
)

object CapabilityDetector {

    suspend fun detect(context: Context, isManualUserTriggered: Boolean = false): DeviceCapabilities {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)
        val totalRamGb = memInfo.totalMem / (1024.0 * 1024.0 * 1024.0)

        val is64Bit = Build.SUPPORTED_64_BIT_ABIS.any { it.contains("arm64") || it.contains("x86_64") }

        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val isPowerSave = pm.isPowerSaveMode
        val thermalThrottled = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            pm.currentThermalStatus >= PowerManager.THERMAL_STATUS_MODERATE
        } else {
            false
        }

        val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val batteryPct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).let {
            if (it in 0..100) it else 100
        }

        val aiCoreReady = TierAGeminiNanoEngine().isReady()
        val activePair = ModelRegistry.resolveActiveModel(context)
        val activeSpec = activePair?.first
        val activeFile = activePair?.second

        val (tier, reason) = when {
            aiCoreReady -> InferenceTier.TIER_A_AICORE to "Active: Gemini Nano (AICore)"
            activeFile != null && activeSpec != null && is64Bit && totalRamGb >= activeSpec.minRamGb -> {
                if (!isManualUserTriggered && (isPowerSave || thermalThrottled || batteryPct < 20)) {
                    InferenceTier.TIER_C_ON_DEVICE to "Active: Rule Engine · ${activeSpec.shortLabel} paused (low battery)"
                } else {
                    InferenceTier.TIER_B_LITERT_LM to "Active: ${activeSpec.displayName}"
                }
            }
            activeFile != null && activeSpec != null -> {
                InferenceTier.TIER_C_ON_DEVICE to "Active: Rule Engine · ${activeSpec.shortLabel} ready"
            }
            else -> InferenceTier.TIER_C_ON_DEVICE to "Active: Hinglish Rule Engine · Instant offline"
        }

        return DeviceCapabilities(
            totalRamGb = totalRamGb,
            is64BitArm = is64Bit,
            isPowerSave = isPowerSave,
            batteryPercent = batteryPct,
            thermalThrottled = thermalThrottled,
            aiCoreReady = aiCoreReady,
            downloadedTierBModel = activeFile,
            activeModelSpec = activeSpec,
            activeTier = tier,
            reason = reason
        )
    }

    suspend fun selectEngine(context: Context, isManualUserTriggered: Boolean): TriageEngine {
        val caps = detect(context, isManualUserTriggered)
        return engineFromCapabilities(caps)
    }

    fun engineFromCapabilities(caps: DeviceCapabilities): TriageEngine {
        return when (caps.activeTier) {
            InferenceTier.TIER_A_AICORE -> TierAGeminiNanoEngine()
            InferenceTier.TIER_B_LITERT_LM -> TierBLiteRtLmEngine(caps.downloadedTierBModel!!)
            InferenceTier.TIER_C_ON_DEVICE -> TierCHeuristicClassifier()
        }
    }
}
