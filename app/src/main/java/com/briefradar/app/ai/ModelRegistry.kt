package com.briefradar.app.ai

import android.content.Context
import android.net.Uri
import android.os.StatFs
import android.provider.OpenableColumns
import java.io.File
import java.io.FileOutputStream

data class LocalModelSpec(
    val id: String,
    val tierNumber: Int,
    val displayName: String,
    val shortLabel: String,
    val subtitle: String,
    val fileName: String,
    val minRamGb: Double,
    val downloadUrl: String
)

object ModelRegistry {

    const val TIER1_ID = "smollm2-135m"
    const val TIER2_ID = "qwen2.5-1.5b-q8"
    const val CUSTOM_ID = "custom-local"

    private const val PREFS_NAME = "briefradar_model_prefs"
    private const val KEY_PREFERRED_ID = "preferred_model_id"
    private const val KEY_CUSTOM_FILE = "custom_model_file"
    private const val KEY_CUSTOM_DISPLAY = "custom_model_display"

    val TIER1_FAST = LocalModelSpec(
        id = TIER1_ID,
        tierNumber = 1,
        displayName = "Fast AI · SmolLM2-135M",
        shortLabel = "Fast (135M)",
        subtitle = "Built-in lightweight model for quick local triage",
        fileName = "SmolLM2_135M_Instruct.litertlm",
        minRamGb = 3.5,
        downloadUrl = "https://huggingface.co/litert-community/SmolLM2-135M-Instruct/resolve/main/SmolLM2_135M_Instruct.litertlm"
    )

    val TIER2_ENHANCED = LocalModelSpec(
        id = TIER2_ID,
        tierNumber = 2,
        displayName = "Enhanced AI · Qwen2.5 1.5B",
        shortLabel = "Enhanced (1.5B)",
        subtitle = "Better Hinglish, slang & complex multi-message understanding",
        fileName = "Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv4096.litertlm",
        minRamGb = 5.5,
        downloadUrl = "https://huggingface.co/litert-community/Qwen2.5-1.5B-Instruct/resolve/main/Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv4096.litertlm"
    )

    val CATALOG = listOf(TIER1_FAST, TIER2_ENHANCED)

    fun specForId(id: String?): LocalModelSpec? = CATALOG.firstOrNull { it.id == id }

    fun specForId(context: Context, id: String?): LocalModelSpec? {
        return specForId(id) ?: if (id == CUSTOM_ID) getCustomSpec(context) else null
    }

    fun allInstalledSpecs(context: Context): List<LocalModelSpec> {
        return buildList {
            if (isModelDownloaded(context, TIER1_FAST)) add(TIER1_FAST)
            if (isModelDownloaded(context, TIER2_ENHANCED)) add(TIER2_ENHANCED)
            getCustomSpec(context)?.let { if (isModelDownloaded(context, it)) add(it) }
        }
    }

    fun getCustomSpec(context: Context): LocalModelSpec? {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val fileName = prefs.getString(KEY_CUSTOM_FILE, null)?.takeIf { it.isNotBlank() } ?: return null
        val display = prefs.getString(KEY_CUSTOM_DISPLAY, null)?.takeIf { it.isNotBlank() } ?: fileName
        val spec = LocalModelSpec(
            id = CUSTOM_ID,
            tierNumber = 3,
            displayName = "Custom AI · $display",
            shortLabel = "Custom",
            subtitle = "User-imported local .litertlm model",
            fileName = fileName,
            minRamGb = 3.5,
            downloadUrl = ""
        )
        return if (isModelDownloaded(context, spec)) spec else null
    }

    fun importCustomModel(context: Context, sourceUri: Uri): LocalModelSpec? {
        val cr = context.applicationContext.contentResolver
        var rawName = "custom_model.litertlm"
        cr.query(sourceUri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) {
                    cursor.getString(idx)?.takeIf { it.isNotBlank() }?.let { rawName = it }
                }
            }
        }
        val cleanBase = rawName.substringAfterLast('/')
            .replace(Regex("""[^a-zA-Z0-9._-]"""), "_")
            .ifBlank { "custom_model.litertlm" }
        val fileName = if (cleanBase.endsWith(".litertlm", ignoreCase = true)) {
            "custom_$cleanBase"
        } else {
            "custom_$cleanBase.litertlm"
        }
        val displayLabel = cleanBase.removeSuffix(".litertlm").take(28)

        val target = File(modelsDir(context), fileName)
        val part = File(modelsDir(context), "$fileName.part")
        return runCatching {
            val input = cr.openInputStream(sourceUri) ?: return@runCatching null
            input.use { src ->
                FileOutputStream(part).use { dst ->
                    src.copyTo(dst, bufferSize = 64 * 1024)
                }
            }
            if (!part.exists() || part.length() <= 1_024L * 1_024L) {
                part.delete()
                return@runCatching null
            }
            // Remove any older custom file if filename changed
            getCustomSpec(context)?.let { prev ->
                val prevFile = modelFileFor(context, prev)
                if (prevFile.exists() && prevFile.name != fileName) prevFile.delete()
            }
            if (target.exists()) target.delete()
            if (!part.renameTo(target)) {
                part.copyTo(target, overwrite = true)
                part.delete()
            }
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_CUSTOM_FILE, fileName)
                .putString(KEY_CUSTOM_DISPLAY, displayLabel)
                .putString(KEY_PREFERRED_ID, CUSTOM_ID)
                .apply()
            getCustomSpec(context)
        }.getOrElse {
            part.delete()
            null
        }
    }

    fun modelsDir(context: Context): File =
        File(context.filesDir, "models").apply { if (!exists()) mkdirs() }

    fun modelFileFor(context: Context, spec: LocalModelSpec): File =
        File(modelsDir(context), spec.fileName)

    fun isModelDownloaded(context: Context, spec: LocalModelSpec): Boolean {
        val f = modelFileFor(context, spec)
        return f.exists() && f.length() > 1_024L * 1_024L
    }

    fun modelSizeMb(context: Context, spec: LocalModelSpec): Long {
        val f = modelFileFor(context, spec)
        return if (f.exists()) f.length() / (1024L * 1024L) else 0L
    }

    /**
     * Checks assets/models/ for a bundled Tier 1 .litertlm file and copies it offline
     * to filesDir/models/ if present.
     */
    fun ensureTier1FromAssetsIfPresent(context: Context): Boolean {
        if (isModelDownloaded(context, TIER1_FAST)) return true
        val assetList = runCatching { context.assets.list("models")?.toSet() }.getOrNull() ?: return false
        if (TIER1_FAST.fileName !in assetList) return false

        val target = modelFileFor(context, TIER1_FAST)
        val part = File(target.parentFile, "${TIER1_FAST.fileName}.part")
        return runCatching {
            context.assets.open("models/${TIER1_FAST.fileName}").use { input ->
                FileOutputStream(part).use { output ->
                    input.copyTo(output, bufferSize = 64 * 1024)
                }
            }
            if (part.exists() && part.length() > 1_024L * 1_024L) {
                if (target.exists()) target.delete()
                part.renameTo(target)
                true
            } else {
                part.delete()
                false
            }
        }.getOrElse {
            part.delete()
            false
        }
    }

    fun getPreferredModelId(context: Context): String? =
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_PREFERRED_ID, null)

    fun setPreferredModelId(context: Context, modelId: String?) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_PREFERRED_ID, modelId)
            .apply()
    }

    /**
     * Resolves active model: honors explicit user choice if downloaded, otherwise
     * prefers Tier 2 (Enhanced) if downloaded, falling back to Tier 1 (Fast).
     */
    fun resolveActiveModel(context: Context): Pair<LocalModelSpec, File>? {
        val preferred = specForId(context, getPreferredModelId(context))
        if (preferred != null && isModelDownloaded(context, preferred)) {
            return preferred to modelFileFor(context, preferred)
        }
        if (isModelDownloaded(context, TIER2_ENHANCED)) {
            return TIER2_ENHANCED to modelFileFor(context, TIER2_ENHANCED)
        }
        if (isModelDownloaded(context, TIER1_FAST)) {
            return TIER1_FAST to modelFileFor(context, TIER1_FAST)
        }
        getCustomSpec(context)?.let { custom ->
            return custom to modelFileFor(context, custom)
        }
        return null
    }

    fun availableStorageBytes(context: Context): Long {
        val dir = modelsDir(context)
        return runCatching { StatFs(dir.absolutePath).availableBytes }.getOrDefault(Long.MAX_VALUE)
    }

    fun totalModelsSizeBytes(context: Context): Long =
        modelsDir(context).listFiles()?.sumOf { it.length() } ?: 0L

    fun deleteModel(context: Context, modelId: String) {
        val spec = specForId(context, modelId) ?: return
        val file = modelFileFor(context, spec)
        if (file.exists()) file.delete()
        val part = File(file.parentFile, "${spec.fileName}.part")
        if (part.exists()) part.delete()

        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (modelId == CUSTOM_ID) {
            prefs.edit().remove(KEY_CUSTOM_FILE).remove(KEY_CUSTOM_DISPLAY).apply()
        }

        if (getPreferredModelId(context) == modelId) {
            val fallback = when {
                isModelDownloaded(context, TIER2_ENHANCED) -> TIER2_ID
                isModelDownloaded(context, TIER1_FAST) -> TIER1_ID
                else -> null
            }
            setPreferredModelId(context, fallback)
        }
    }

    fun deleteAllModels(context: Context) {
        modelsDir(context).listFiles()?.forEach { it.delete() }
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_CUSTOM_FILE)
            .remove(KEY_CUSTOM_DISPLAY)
            .remove(KEY_PREFERRED_ID)
            .apply()
    }
}
