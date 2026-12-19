package com.briefradar.app.data.repository

import android.content.Context

/**
 * SharedPreferences store for "My Name / Aliases (for Group Mentions)".
 * Kept in sync with Room's SelfProfileEntity so extraction always sees user aliases.
 */
object AliasPrefs {
    private const val PREFS_NAME = "briefradar_alias_prefs"
    private const val KEY_ALIASES_CSV = "aliases_csv"

    fun loadAliasesCsv(context: Context): String {
        return context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_ALIASES_CSV, "")
            .orEmpty()
    }

    fun saveAliasesCsv(context: Context, aliasesCsv: String) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ALIASES_CSV, aliasesCsv.trim())
            .apply()
    }

    fun parseAliasList(aliasesCsv: String, displayName: String? = null): List<String> {
        return buildList {
            displayName?.trim()?.takeIf { it.isNotBlank() }?.let { add(it) }
            aliasesCsv.split(',')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .forEach { token ->
                    if (none { it.equals(token, ignoreCase = true) }) add(token)
                }
        }
    }
}
