package com.briefradar.app.capture

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.notification.StatusBarNotification
import android.util.LruCache
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class CachedReplyHook(
    val conversationKey: String,
    val senderName: String,
    val chatTitle: String,
    val actionIntent: PendingIntent,
    val remoteInputs: Array<RemoteInput>,
    val timestampMs: Long
)

sealed interface SendReplyResult {
    data object Sent : SendReplyResult
    data class Failed(val message: String) : SendReplyResult
}

/**
 * In-memory LRU store (max 50 active conversations) holding live RemoteInput reply hooks
 * captured from Android notifications so users can reply directly without opening WhatsApp.
 */
object ReplyActionCache {

    private const val MAX_HOOKS = 50
    private const val STALE_AFTER_MS = 12L * 60 * 60_000L

    private val hooksByChat = LruCache<String, CachedReplyHook>(MAX_HOOKS)
    private val chatBySbnKey = HashMap<String, String>()

    private val _activeReplyKeys = MutableStateFlow<Set<String>>(emptySet())
    val activeReplyKeys: StateFlow<Set<String>> = _activeReplyKeys.asStateFlow()

    @Synchronized
    fun captureFromNotification(
        sbn: StatusBarNotification,
        conversationKey: String,
        chatTitle: String,
        senderName: String
    ) {
        val notif = sbn.notification ?: return
        val extracted = findReplyAction(notif) ?: return

        val hook = CachedReplyHook(
            conversationKey = conversationKey,
            senderName = senderName,
            chatTitle = chatTitle,
            actionIntent = extracted.first,
            remoteInputs = extracted.second,
            timestampMs = System.currentTimeMillis()
        )
        hooksByChat.put(conversationKey, hook)
        chatBySbnKey[sbn.key] = conversationKey
        publishKeys()
    }

    @Synchronized
    fun removeBySbnKey(sbnKey: String?) {
        if (sbnKey.isNullOrBlank()) return
        val chatKey = chatBySbnKey.remove(sbnKey) ?: return
        hooksByChat.remove(chatKey)
        publishKeys()
    }

    @Synchronized
    fun getActiveHook(conversationKey: String): CachedReplyHook? {
        val hook = hooksByChat.get(conversationKey) ?: return null
        if (System.currentTimeMillis() - hook.timestampMs > STALE_AFTER_MS) {
            hooksByChat.remove(conversationKey)
            publishKeys()
            return null
        }
        return hook
    }

    @Synchronized
    fun findHookByContact(query: String): CachedReplyHook? {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return null
        val now = System.currentTimeMillis()
        val snapshot = hooksByChat.snapshot().values
            .filter { now - it.timestampMs <= STALE_AFTER_MS }
            .sortedByDescending { it.timestampMs }
        return snapshot.firstOrNull {
            it.senderName.lowercase().contains(q) ||
                it.chatTitle.lowercase().contains(q) ||
                it.conversationKey.lowercase().contains(q)
        }
    }

    @Synchronized
    fun clear() {
        hooksByChat.evictAll()
        chatBySbnKey.clear()
        publishKeys()
    }

    fun sendReply(
        context: Context,
        conversationKey: String,
        replyText: String
    ): SendReplyResult {
        val text = replyText.trim()
        if (text.isEmpty()) return SendReplyResult.Failed("Reply cannot be empty.")
        val hook = getActiveHook(conversationKey)
            ?: return SendReplyResult.Failed("Reply session expired — open app")

        return try {
            val fillInIntent = Intent()
            val bundle = Bundle()
            for (input in hook.remoteInputs) {
                bundle.putCharSequence(input.resultKey, text)
            }
            RemoteInput.addResultsToIntent(hook.remoteInputs, fillInIntent, bundle)
            hook.actionIntent.send(context, 0, fillInIntent)
            synchronized(this) {
                hooksByChat.remove(conversationKey)
                publishKeys()
            }
            SendReplyResult.Sent
        } catch (_: PendingIntent.CanceledException) {
            synchronized(this) {
                hooksByChat.remove(conversationKey)
                publishKeys()
            }
            SendReplyResult.Failed("Reply session expired — open app")
        } catch (t: Throwable) {
            SendReplyResult.Failed(t.message ?: "Failed to send reply")
        }
    }

    private fun publishKeys() {
        val now = System.currentTimeMillis()
        _activeReplyKeys.value = hooksByChat.snapshot()
            .filterValues { now - it.timestampMs <= STALE_AFTER_MS }
            .keys
            .toSet()
    }

    fun hasReplyAction(notification: Notification): Boolean = findReplyAction(notification) != null

    private fun findReplyAction(notification: Notification): Pair<PendingIntent, Array<RemoteInput>>? {
        notification.actions?.forEach { action ->
            val inputs = action.remoteInputs
            val pi = action.actionIntent
            if (pi != null && inputs != null && inputs.isNotEmpty()) {
                return pi to inputs
            }
        }

        val wearableActions = runCatching { NotificationCompat.WearableExtender(notification).actions }.getOrNull()
        wearableActions?.forEach { compatAction ->
            val compatInputs = compatAction.remoteInputs
            val pi = compatAction.actionIntent
            if (pi != null && compatInputs != null && compatInputs.isNotEmpty()) {
                val converted = compatInputs.map { ci ->
                    RemoteInput.Builder(ci.resultKey)
                        .setLabel(ci.label)
                        .setAllowFreeFormInput(ci.allowFreeFormInput)
                        .build()
                }.toTypedArray()
                return pi to converted
            }
        }
        return null
    }
}
