package com.briefradar.app.flow

import com.briefradar.app.data.db.BriefBucket
import com.briefradar.app.data.db.BriefItemEntity
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

data class ExternalCalendarEvent(
    val id: Long,
    val title: String,
    val startMillis: Long,
    val endMillis: Long
)

data class ScheduleOutcome(
    val scheduledStartMillis: Long,
    val windowFullToday: Boolean,
    val warningMessage: String?
)

data class ScheduleCollision(
    val id: String,
    val primaryTask: BriefItemEntity,
    val secondaryTask: BriefItemEntity?,
    val externalEventTitle: String?,
    val overlapStartMillis: Long,
    val overlapEndMillis: Long,
    val overlapLabel: String
)

/**
 * Pure-Kotlin On-Device Flow Scheduler:
 * 1. Free-window backward scheduling for Deadlines/Assigned tasks; exact-time lock for Plans.
 * 2. Overlap / collision detection across scheduled tasks & optional Calendar events.
 * 3. +15m Ripple Reschedule for active DO NOW sessions.
 */
object FlowScheduler {

    private const val STEP_MS = 15L * 60_000L
    private val OVERLAP_TIME_FMT = DateTimeFormatter.ofPattern("h:mm", Locale.US)
    private val OVERLAP_END_FMT = DateTimeFormatter.ofPattern("h:mm a", Locale.US)

    fun scheduleTask(
        task: BriefItemEntity,
        existingScheduled: List<BriefItemEntity>,
        window: RoutineWindow,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): ScheduleOutcome {
        val durationMs = task.estimatedMinutes.coerceAtLeast(15) * 60_000L
        val others = existingScheduled.filter { it.id != task.id && it.scheduledStartMillis != null }

        // 1. Any explicit fixed-time event (hasExplicitTime or fixed PLAN_DECISION) locks at exact time;
        // never push fixed-time daytime notices into late-night Free Window.
        if ((task.hasExplicitTime || task.bucket == BriefBucket.PLAN_DECISION) && task.dueAtEpoch != null) {
            return ScheduleOutcome(
                scheduledStartMillis = task.dueAtEpoch,
                windowFullToday = false,
                warningMessage = null
            )
        }

        val today = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
        val (todayStart, todayEnd) = dayWindowBounds(today, window, zoneId)
        val effectiveTodayStart = maxOf(roundUpTo15Min(nowMs), todayStart)

        val deadline = task.dueAtEpoch

        // 2. Deadline/Assigned with target deadline: search backwards inside today's free window before deadline.
        if (deadline != null && deadline > effectiveTodayStart + durationMs) {
            val upperBoundToday = minOf(todayEnd, deadline)
            val backwardSlotToday = findBackwardSlot(
                minStart = effectiveTodayStart,
                maxEnd = upperBoundToday,
                durationMs = durationMs,
                occupied = others
            )
            if (backwardSlotToday != null) {
                return ScheduleOutcome(backwardSlotToday, windowFullToday = false, warningMessage = null)
            }

            // Try tomorrow's free window before deadline if deadline is tomorrow or later.
            val tomorrow = today.plusDays(1)
            val (tmrwStart, tmrwEnd) = dayWindowBounds(tomorrow, window, zoneId)
            val upperBoundTmrw = minOf(tmrwEnd, deadline)
            val backwardSlotTmrw = if (upperBoundTmrw - tmrwStart >= durationMs) {
                findBackwardSlot(tmrwStart, upperBoundTmrw, durationMs, others)
            } else {
                // Deadline is before tomorrow's free window (e.g. 10:00 AM): schedule 1h before deadline if open.
                (deadline - durationMs).coerceAtLeast(effectiveTodayStart)
            }
            if (backwardSlotTmrw != null) {
                return ScheduleOutcome(
                    scheduledStartMillis = backwardSlotTmrw,
                    windowFullToday = true,
                    warningMessage = "Evening full · Push to tomorrow?"
                )
            }
        }

        // 3. No deadline (or flexible): earliest open slot in today's free window.
        val forwardToday = findForwardSlot(
            minStart = effectiveTodayStart,
            maxEnd = todayEnd,
            durationMs = durationMs,
            occupied = others
        )
        if (forwardToday != null) {
            return ScheduleOutcome(forwardToday, windowFullToday = false, warningMessage = null)
        }

        // 4. Today's free window full -> tomorrow's free window.
        val (tmrwStart, tmrwEnd) = dayWindowBounds(today.plusDays(1), window, zoneId)
        val forwardTmrw = findForwardSlot(tmrwStart, tmrwEnd, durationMs, others) ?: tmrwStart
        return ScheduleOutcome(
            scheduledStartMillis = forwardTmrw,
            windowFullToday = true,
            warningMessage = "Evening full · Push to tomorrow?"
        )
    }

    fun deferToTomorrow(
        task: BriefItemEntity,
        existingScheduled: List<BriefItemEntity>,
        window: RoutineWindow,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Long {
        val durationMs = task.estimatedMinutes.coerceAtLeast(15) * 60_000L
        val tomorrow = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate().plusDays(1)
        val (tmrwStart, tmrwEnd) = dayWindowBounds(tomorrow, window, zoneId)
        val others = existingScheduled.filter { it.id != task.id && it.scheduledStartMillis != null }
        return findForwardSlot(tmrwStart, tmrwEnd, durationMs, others) ?: tmrwStart
    }

    fun detectCollisions(
        scheduledTasks: List<BriefItemEntity>,
        calendarEvents: List<ExternalCalendarEvent> = emptyList(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): List<ScheduleCollision> {
        val active = scheduledTasks
            .filter { it.scheduledStartMillis != null }
            .sortedBy { it.scheduledStartMillis!! }

        val collisions = mutableListOf<ScheduleCollision>()

        for (i in active.indices) {
            val a = active[i]
            val startA = a.scheduledStartMillis!!
            val endA = startA + a.estimatedMinutes * 60_000L

            for (j in (i + 1) until active.size) {
                val b = active[j]
                val startB = b.scheduledStartMillis!!
                val endB = startB + b.estimatedMinutes * 60_000L

                if (startB >= endA) break
                if (a.keepBothOnConflict && b.keepBothOnConflict) continue

                val overlapStart = maxOf(startA, startB)
                val overlapEnd = minOf(endA, endB)
                if (overlapStart < overlapEnd) {
                    collisions += ScheduleCollision(
                        id = "task_${a.id}_${b.id}",
                        primaryTask = a,
                        secondaryTask = b,
                        externalEventTitle = null,
                        overlapStartMillis = overlapStart,
                        overlapEndMillis = overlapEnd,
                        overlapLabel = formatOverlap(overlapStart, overlapEnd, zoneId)
                    )
                }
            }

            // Optional local calendar collisions
            for (cal in calendarEvents) {
                if (a.keepBothOnConflict) continue
                if (startA < cal.endMillis && cal.startMillis < endA) {
                    val overlapStart = maxOf(startA, cal.startMillis)
                    val overlapEnd = minOf(endA, cal.endMillis)
                    collisions += ScheduleCollision(
                        id = "cal_${a.id}_${cal.id}",
                        primaryTask = a,
                        secondaryTask = null,
                        externalEventTitle = cal.title,
                        overlapStartMillis = overlapStart,
                        overlapEndMillis = overlapEnd,
                        overlapLabel = formatOverlap(overlapStart, overlapEnd, zoneId)
                    )
                }
            }
        }

        return collisions
    }

    /**
     * Adds [deltaMinutes] to [activeTask] and pushes subsequent flexible tasks
     * scheduled later on the same day forward by [deltaMinutes].
     */
    fun rippleShift(
        activeTask: BriefItemEntity,
        scheduledTasks: List<BriefItemEntity>,
        deltaMinutes: Int = 15,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): List<BriefItemEntity> {
        val activeStart = activeTask.scheduledStartMillis ?: return emptyList()
        val activeEndAfterShift = activeStart + (activeTask.estimatedMinutes + deltaMinutes) * 60_000L
        val activeDate = Instant.ofEpochMilli(activeStart).atZone(zoneId).toLocalDate()
        val deltaMs = deltaMinutes * 60_000L

        val updated = mutableListOf<BriefItemEntity>()
        updated += activeTask.copy(
            estimatedMinutes = activeTask.estimatedMinutes + deltaMinutes,
            keepBothOnConflict = false
        )

        val subsequent = scheduledTasks
            .filter {
                it.id != activeTask.id &&
                    it.scheduledStartMillis != null &&
                    it.bucket != BriefBucket.PLAN_DECISION &&
                    Instant.ofEpochMilli(it.scheduledStartMillis).atZone(zoneId).toLocalDate() == activeDate &&
                    it.scheduledStartMillis >= activeStart
            }
            .sortedBy { it.scheduledStartMillis!! }

        var cursor = activeEndAfterShift
        for (task in subsequent) {
            val start = task.scheduledStartMillis!!
            if (start < cursor) {
                val shiftedStart = start + deltaMs
                val finalStart = maxOf(shiftedStart, cursor)
                updated += task.copy(scheduledStartMillis = finalStart, keepBothOnConflict = false)
                cursor = finalStart + task.estimatedMinutes * 60_000L
            } else {
                cursor = start + task.estimatedMinutes * 60_000L
            }
        }
        return updated
    }

    private fun findBackwardSlot(
        minStart: Long,
        maxEnd: Long,
        durationMs: Long,
        occupied: List<BriefItemEntity>
    ): Long? {
        var candidateStart = maxEnd - durationMs
        while (candidateStart >= minStart) {
            val candidateEnd = candidateStart + durationMs
            if (!overlapsAny(candidateStart, candidateEnd, occupied)) {
                return candidateStart
            }
            candidateStart -= STEP_MS
        }
        return null
    }

    private fun findForwardSlot(
        minStart: Long,
        maxEnd: Long,
        durationMs: Long,
        occupied: List<BriefItemEntity>
    ): Long? {
        var candidateStart = minStart
        while (candidateStart + durationMs <= maxEnd) {
            val candidateEnd = candidateStart + durationMs
            if (!overlapsAny(candidateStart, candidateEnd, occupied)) {
                return candidateStart
            }
            candidateStart += STEP_MS
        }
        return null
    }

    private fun overlapsAny(start: Long, end: Long, occupied: List<BriefItemEntity>): Boolean {
        return occupied.any { task ->
            val tStart = task.scheduledStartMillis ?: return@any false
            val tEnd = tStart + task.estimatedMinutes * 60_000L
            start < tEnd && tStart < end
        }
    }

    private fun dayWindowBounds(date: LocalDate, window: RoutineWindow, zoneId: ZoneId): Pair<Long, Long> {
        val startTime = LocalTime.of(window.freeStartMinutes / 60, window.freeStartMinutes % 60)
        val endTime = LocalTime.of(window.freeEndMinutes / 60, window.freeEndMinutes % 60)
        val startMs = ZonedDateTime.of(date, startTime, zoneId).toInstant().toEpochMilli()
        val endMs = ZonedDateTime.of(date, endTime, zoneId).toInstant().toEpochMilli()
        return startMs to endMs
    }

    private fun roundUpTo15Min(epochMs: Long): Long {
        val rem = epochMs % STEP_MS
        return if (rem == 0L) epochMs else epochMs + (STEP_MS - rem)
    }

    private fun formatOverlap(startMs: Long, endMs: Long, zoneId: ZoneId): String {
        val s = Instant.ofEpochMilli(startMs).atZone(zoneId).format(OVERLAP_TIME_FMT)
        val e = Instant.ofEpochMilli(endMs).atZone(zoneId).format(OVERLAP_END_FMT)
        return "OVERLAP · $s – $e"
    }
}
