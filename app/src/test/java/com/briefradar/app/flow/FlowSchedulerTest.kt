package com.briefradar.app.flow

import com.briefradar.app.data.db.BriefBucket
import com.briefradar.app.data.db.BriefItemEntity
import com.briefradar.app.data.db.BriefStatus
import com.briefradar.app.data.db.InferenceTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class FlowSchedulerTest {

    private val zone = ZoneId.of("Asia/Kolkata")
    private val nowMs = ZonedDateTime.of(2026, 12, 17, 17, 0, 0, 0, zone).toInstant().toEpochMilli()
    private val window = RoutineWindow(freeStartMinutes = 18 * 60, freeEndMinutes = 23 * 60 + 30)

    private fun sampleItem(
        id: Long,
        bucket: BriefBucket,
        dueAt: Long? = null,
        scheduledStart: Long? = null,
        estMin: Int = 30
    ) = BriefItemEntity(
        id = id,
        bucket = bucket,
        summary = "Task $id",
        originalQuote = "Raw $id",
        sourceApp = "WA",
        chatKey = "wa::test",
        chatTitle = "Test",
        sender = "Aman",
        timePhrase = null,
        dueAtEpoch = dueAt,
        estimatedMinutes = estMin,
        scheduledStartMillis = scheduledStart,
        confidence = 0.9f,
        inferenceTier = InferenceTier.TIER_C_ON_DEVICE,
        itemFingerprint = "fp_$id",
        status = if (scheduledStart != null) BriefStatus.SCHEDULED else BriefStatus.INBOX,
        createdAt = nowMs,
        updatedAt = nowMs
    )

    @Test
    fun backwardSchedulesDeadlineAndLocksPlans() {
        val tmrw10am = ZonedDateTime.of(2026, 12, 18, 10, 0, 0, 0, zone).toInstant().toEpochMilli()
        val deadlineTask = sampleItem(1L, BriefBucket.DEADLINE, dueAt = tmrw10am, estMin = 30)

        val outcome = FlowScheduler.scheduleTask(deadlineTask, emptyList(), window, nowMs, zone)
        assertFalse(outcome.windowFullToday)
        // Should schedule backwards at end of today's free window (11:00 PM - 11:30 PM)
        val expected11pm = ZonedDateTime.of(2026, 12, 17, 23, 0, 0, 0, zone).toInstant().toEpochMilli()
        assertEquals(expected11pm, outcome.scheduledStartMillis)

        val dinner8pm = ZonedDateTime.of(2026, 12, 17, 20, 0, 0, 0, zone).toInstant().toEpochMilli()
        val planTask = sampleItem(2L, BriefBucket.PLAN_DECISION, dueAt = dinner8pm, estMin = 45)
        val planOutcome = FlowScheduler.scheduleTask(planTask, emptyList(), window, nowMs, zone)
        assertEquals(dinner8pm, planOutcome.scheduledStartMillis)
    }

    @Test
    fun detectsCollisionsAndAppliesRippleShift() {
        val start6pm = ZonedDateTime.of(2026, 12, 17, 18, 0, 0, 0, zone).toInstant().toEpochMilli()
        val start615pm = ZonedDateTime.of(2026, 12, 17, 18, 15, 0, 0, zone).toInstant().toEpochMilli()
        val start630pm = ZonedDateTime.of(2026, 12, 17, 18, 30, 0, 0, zone).toInstant().toEpochMilli()

        val t1 = sampleItem(1L, BriefBucket.ASSIGNED, scheduledStart = start6pm, estMin = 30)
        val t2 = sampleItem(2L, BriefBucket.DEADLINE, scheduledStart = start615pm, estMin = 30)
        val collisions = FlowScheduler.detectCollisions(listOf(t1, t2), emptyList(), zone)
        assertEquals(1, collisions.size)
        assertTrue(collisions[0].overlapLabel.startsWith("OVERLAP"))

        val t3 = sampleItem(3L, BriefBucket.ASSIGNED, scheduledStart = start630pm, estMin = 30)
        val shifted = FlowScheduler.rippleShift(t1, listOf(t1, t3), deltaMinutes = 15, zoneId = zone)
        assertEquals(45, shifted.first { it.id == 1L }.estimatedMinutes)
        assertEquals(
            start630pm + 15 * 60_000L,
            shifted.first { it.id == 3L }.scheduledStartMillis
        )
    }
}
