package com.briefradar.app.assistant

import android.content.Context
import com.briefradar.app.data.db.BriefBucket
import com.briefradar.app.data.db.BriefItemEntity
import com.briefradar.app.data.db.ContactMemoryEntity
import com.briefradar.app.data.db.ContactTier
import com.briefradar.app.data.repository.BriefRepository
import com.briefradar.app.flow.RoutinePrefs
import com.briefradar.app.flow.RoutineWindow
import com.briefradar.app.flow.ScheduleCollision
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class DailyBriefSummary(
    val text: String,
    val headlineStats: String = "",
    val todayHighlights: List<BriefItemEntity> = emptyList(),
    val upcomingHighlights: List<BriefItemEntity> = emptyList(),
    val waitingOnYou: List<BriefItemEntity> = emptyList(),
    val stateHash: String,
    val openPromisesCount: Int,
    val generatedAtMs: Long,
    val usedLlm: Boolean = false
)

/**
 * 100% Deterministic Kotlin Executive Daily Brief generator for Home & TextToSpeech.
 * Never calls a local LLM so the executive summary stays grounded, factual, and loop-free.
 */
object DailyBriefEngine {

    private const val PREFS_NAME = "briefradar_daily_brief_cache"
    private const val KEY_CACHE_VER = "cache_version"
    private const val CACHE_VERSION_V5 = 5
    private const val KEY_HASH = "state_hash"
    private const val KEY_TEXT = "brief_text"
    private const val KEY_TIME = "generated_at_ms"
    private const val OPEN_PROMISE_AGE_MS = 4L * 3_600_000L

    private val TIME_FMT = DateTimeFormatter.ofPattern("EEE h:mm a", Locale.US)

    fun clearCache(context: Context) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .apply()
    }

    fun getOrGenerateBrief(
        context: Context,
        importantItems: List<BriefItemEntity>,
        flowItems: List<BriefItemEntity>,
        inboxItems: List<BriefItemEntity>,
        collisions: List<ScheduleCollision>,
        routineWindow: RoutineWindow,
        contactMemories: List<ContactMemoryEntity>,
        nowMs: Long = System.currentTimeMillis()
    ): DailyBriefSummary {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (prefs.getInt(KEY_CACHE_VER, 0) < CACHE_VERSION_V5) {
            prefs.edit().clear().putInt(KEY_CACHE_VER, CACHE_VERSION_V5).apply()
        }

        val zone = ZoneId.systemDefault()
        val nowZdt = Instant.ofEpochMilli(nowMs).atZone(zone)
        val periodBucket = "${nowZdt.toLocalDate()}_${if (nowZdt.hour < 14) "AM" else "PM"}"

        val openPromises = (inboxItems + flowItems)
            .filter {
                it.bucket == BriefBucket.ASSIGNED &&
                    !it.replied &&
                    !it.isCompleted &&
                    (nowMs - it.createdAt) >= OPEN_PROMISE_AGE_MS
            }
            .distinctBy { it.id }

        val vipKeys = contactMemories.filter { it.tier == ContactTier.VIP }.map { it.senderKey }.toSet()
        val vipOpen = (inboxItems + flowItems).filter {
            !it.isCompleted && BriefRepository.buildSenderKey(it.sender, it.chatKey) in vipKeys
        }.distinctBy { it.id }

        val stateInput = buildString {
            append(periodBucket).append('|')
            append(routineWindow.freeStartMinutes).append('-').append(routineWindow.freeEndMinutes).append('|')
            append("imp=").append(importantItems.take(6).joinToString(",") { "${it.id}:${it.updatedAt}" }).append('|')
            append("inb=").append(inboxItems.size).append('|')
            append("col=").append(collisions.size).append('|')
            append("prom=").append(openPromises.take(5).joinToString(",") { "${it.id}:${it.replied}" }).append('|')
            append("vip=").append(vipOpen.take(5).joinToString(",") { it.id.toString() })
        }
        val stateHash = sha256(stateInput)

        if (prefs.getString(KEY_HASH, null) == stateHash) {
            val cached = prefs.getString(KEY_TEXT, null)
            if (!cached.isNullOrBlank()) {
                return buildStructuredSummary(
                    spokenText = cached,
                    importantItems = importantItems,
                    flowItems = flowItems,
                    inboxItems = inboxItems,
                    openPromises = openPromises,
                    vipOpen = vipOpen,
                    routineWindow = routineWindow,
                    stateHash = stateHash,
                    nowMs = nowMs,
                    zone = zone
                )
            }
        }

        val freeWindowStr = "${RoutinePrefs.formatMinutesOfDay(routineWindow.freeStartMinutes)}–${RoutinePrefs.formatMinutesOfDay(routineWindow.freeEndMinutes)}"
        val finalText = buildDeterministicBrief(
            importantItems = importantItems,
            pendingInboxCount = inboxItems.size,
            openPromises = openPromises,
            vipOpen = vipOpen,
            collisions = collisions,
            freeWindowStr = freeWindowStr,
            nowMs = nowMs,
            zone = zone
        )

        prefs.edit()
            .putInt(KEY_CACHE_VER, CACHE_VERSION_V5)
            .putString(KEY_HASH, stateHash)
            .putString(KEY_TEXT, finalText)
            .putLong(KEY_TIME, nowMs)
            .apply()

        return buildStructuredSummary(
            spokenText = finalText,
            importantItems = importantItems,
            flowItems = flowItems,
            inboxItems = inboxItems,
            openPromises = openPromises,
            vipOpen = vipOpen,
            routineWindow = routineWindow,
            stateHash = stateHash,
            nowMs = nowMs,
            zone = zone
        )
    }

    private fun buildStructuredSummary(
        spokenText: String,
        importantItems: List<BriefItemEntity>,
        flowItems: List<BriefItemEntity>,
        inboxItems: List<BriefItemEntity>,
        openPromises: List<BriefItemEntity>,
        vipOpen: List<BriefItemEntity>,
        routineWindow: RoutineWindow,
        stateHash: String,
        nowMs: Long,
        zone: ZoneId
    ): DailyBriefSummary {
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val combinedOpen = (importantItems + flowItems)
            .filter { !it.isCompleted }
            .distinctBy { it.id }

        val activeOpen = combinedOpen.filterNot { item ->
            if (!item.hasExplicitTime) return@filterNot false
            val start = item.scheduledStartMillis ?: item.eventStartMillis ?: item.dueAtEpoch ?: return@filterNot false
            start + item.estimatedMinutes.coerceAtLeast(30) * 60_000L < nowMs
        }

        val todayList = activeOpen.filter { item ->
            val ms = item.eventStartMillis ?: item.dueAtEpoch ?: item.scheduledStartMillis
            ms != null && Instant.ofEpochMilli(ms).atZone(zone).toLocalDate() == today
        }.take(4)

        val upcomingList = activeOpen.filter { item ->
            item !in todayList && (item.isImportant || item.eventStartMillis != null || item.dueAtEpoch != null)
        }.take(4)

        val waitingList = (vipOpen + openPromises + flowItems.filter { it.bucket == BriefBucket.ASSIGNED && !it.replied && !it.isCompleted })
            .distinctBy { it.id }
            .filter { it !in todayList && it !in upcomingList }
            .take(3)

        val freeWindowStr = "${RoutinePrefs.formatMinutesOfDay(routineWindow.freeStartMinutes)}–${RoutinePrefs.formatMinutesOfDay(routineWindow.freeEndMinutes)}"
        val statsParts = mutableListOf<String>()
        if (todayList.isNotEmpty()) statsParts += "${todayList.size} today"
        if (upcomingList.isNotEmpty()) statsParts += "${upcomingList.size} upcoming"
        if (waitingList.isNotEmpty()) statsParts += "${waitingList.size} waiting"
        if (inboxItems.isNotEmpty()) statsParts += "${inboxItems.size} in inbox"
        val headlineStats = if (statsParts.isEmpty()) {
            "All clear · Free $freeWindowStr"
        } else {
            statsParts.joinToString(" · ") + " · Free $freeWindowStr"
        }

        return DailyBriefSummary(
            text = spokenText,
            headlineStats = headlineStats,
            todayHighlights = todayList,
            upcomingHighlights = upcomingList,
            waitingOnYou = waitingList,
            stateHash = stateHash,
            openPromisesCount = openPromises.size,
            generatedAtMs = nowMs,
            usedLlm = false
        )
    }

    fun buildDeterministicBrief(
        importantItems: List<BriefItemEntity>,
        pendingInboxCount: Int,
        openPromises: List<BriefItemEntity>,
        vipOpen: List<BriefItemEntity>,
        collisions: List<ScheduleCollision>,
        freeWindowStr: String,
        nowMs: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault()
    ): String {
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val parts = mutableListOf<String>()

        val upcomingImp = importantItems.take(2)
        if (upcomingImp.isNotEmpty()) {
            val top = upcomingImp.first()
            val timeDesc = formatBriefEventTime(top, today, zone)
            val cleanTopTitle = top.summary.replace(" · ", " ").trim()
            val whenSuffix = if (!timeDesc.isNullOrBlank()) ", $timeDesc" else ""
            val secondNote = upcomingImp.getOrNull(1)?.let { second ->
                val t2 = formatBriefEventTime(second, today, zone)
                val cleanSecond = second.summary.replace(" · ", " ").trim()
                if (!t2.isNullOrBlank()) ". Next is $cleanSecond, $t2" else ". Next is $cleanSecond"
            }.orEmpty()
            parts += "Priority: $cleanTopTitle$whenSuffix$secondNote."
        }

        val waiting = vipOpen.firstOrNull() ?: openPromises.firstOrNull()
        if (waiting != null) {
            parts += "${waiting.sender} is waiting on ${waiting.summary.replace(" · ", " ")}."
        } else if (collisions.isNotEmpty()) {
            parts += "${collisions.size} schedule ${if (collisions.size == 1) "overlap needs" else "overlaps need"} resolution."
        } else if (pendingInboxCount > 0 && upcomingImp.isEmpty()) {
            parts += "$pendingInboxCount ${if (pendingInboxCount == 1) "item" else "items"} waiting in Inbox."
        }

        if (parts.isEmpty()) {
            return "All clear right now. Your free window runs from ${freeWindowStr.replace("–", " to ")}."
        }
        parts += "Your free window is ${freeWindowStr.replace("–", " to ")}."
        return parts.joinToString(" ")
    }

    private fun formatBriefEventTime(
        item: BriefItemEntity,
        today: java.time.LocalDate,
        zone: ZoneId
    ): String? {
        if (!item.timePhrase.isNullOrBlank()) return item.timePhrase
        val ms = item.eventStartMillis ?: item.dueAtEpoch ?: item.scheduledStartMillis ?: return null
        val zdt = Instant.ofEpochMilli(ms).atZone(zone)
        return when (zdt.toLocalDate()) {
            today -> "Today ${zdt.format(DateTimeFormatter.ofPattern("h:mm a", Locale.US))}"
            today.plusDays(1) -> "Tomorrow ${zdt.format(DateTimeFormatter.ofPattern("h:mm a", Locale.US))}"
            else -> zdt.format(TIME_FMT)
        }
    }

    private fun sha256(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }.take(24)
    }
}
