package com.briefradar.app.data.repository

import android.app.PendingIntent
import android.util.LruCache

/**
 * Holds live notification PendingIntents strictly in memory so BriefRadar can jump
 * directly into a specific WhatsApp group or Gmail thread while the notification
 * remains active in the shade (PendingIntents cannot be persisted across reboots).
 */
object PendingIntentCache {
    private val cache = LruCache<String, PendingIntent>(100)

    fun put(chatKey: String, pendingIntent: PendingIntent?) {
        if (pendingIntent != null) {
            cache.put(chatKey, pendingIntent)
        }
    }

    fun get(chatKey: String): PendingIntent? = cache.get(chatKey)

    fun clear() {
        cache.evictAll()
    }
}
