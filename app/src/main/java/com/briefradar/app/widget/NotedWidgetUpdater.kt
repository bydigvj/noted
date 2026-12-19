package com.briefradar.app.widget

import android.content.Context
import androidx.glance.appwidget.updateAll
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Pushes reactive state snapshots to all Noted home-screen Glance widgets whenever Room tasks,
 * Reminders, Inbox items, or Focus/Daily Brief state change (no polling loops).
 */
object NotedWidgetUpdater {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun updateAll(context: Context) {
        val appContext = context.applicationContext
        scope.launch {
            updateAllNow(appContext)
        }
    }

    suspend fun updateAllNow(context: Context) {
        val appContext = context.applicationContext
        runCatching { NotedListWidget().updateAll(appContext) }
        runCatching { NotedFlowWidget().updateAll(appContext) }
        runCatching { NotedRemindersWidget().updateAll(appContext) }
    }
}
