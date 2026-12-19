package com.briefradar.app.capture

import android.content.Context
import android.content.SharedPreferences

/**
 * Stores "Silent-Capture Groups" in SharedPreferences:
 * Users unmute these groups in WhatsApp so Android posts notifications,
 * while BriefRadar immediately calls cancelNotification(sbn.key) after saving them
 * so the notification shade stays uncluttered.
 */
object SilentCapturePrefs {

    private const val PREFS_NAME = "briefradar_silent_capture"
    private const val KEY_GROUPS = "silent_capture_groups"

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getSilentGroups(context: Context): Set<String> {
        return prefs(context).getStringSet(KEY_GROUPS, emptySet())?.toSet() ?: emptySet()
    }

    fun addSilentGroup(context: Context, groupNameOrKey: String) {
        val clean = normalize(groupNameOrKey)
        if (clean.isEmpty()) return
        val updated = getSilentGroups(context).toMutableSet().apply { add(clean) }
        prefs(context).edit().putStringSet(KEY_GROUPS, updated).apply()
    }

    fun removeSilentGroup(context: Context, groupNameOrKey: String) {
        val clean = normalize(groupNameOrKey)
        val updated = getSilentGroups(context).toMutableSet().apply {
            remove(clean)
            remove(groupNameOrKey)
        }
        prefs(context).edit().putStringSet(KEY_GROUPS, updated).apply()
    }

    fun isSilentCapture(context: Context, chatTitle: String?, chatKey: String?): Boolean {
        val groups = getSilentGroups(context)
        if (groups.isEmpty()) return false
        val normTitle = chatTitle?.let(::normalize).orEmpty()
        val normKey = chatKey?.let(::normalize).orEmpty()
        return (normTitle.isNotEmpty() && normTitle in groups) ||
            (normKey.isNotEmpty() && normKey in groups)
    }

    private fun normalize(value: String): String =
        value.trim().lowercase().replace(Regex("""\s+"""), " ")
}
