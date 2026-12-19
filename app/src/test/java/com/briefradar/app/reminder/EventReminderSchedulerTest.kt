package com.briefradar.app.reminder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

class EventReminderSchedulerTest {

    private val zone = ZoneId.of("Asia/Kolkata")
    // 2026-12-18 14:00 IST
    private val nowMs = ZonedDateTime.of(2026, 12, 18, 14, 0, 0, 0, zone).toInstant().toEpochMilli()

    @Test
    fun schedulesNightBeforeAndLeadAlertForTimedEvents() {
        val tomorrow10Am = ZonedDateTime.of(2026, 12, 19, 10, 0, 0, 0, zone).toInstant().toEpochMilli()
        val plan = EventReminderScheduler.computeReminderPlan(
            eventMillis = tomorrow10Am,
            hasSpecificClockTime = true,
            settings = EventReminderSettings(alertsEnabled = true, leadMinutes = 60, nightBeforeHour = 20, nightBeforeMinute = 0),
            nowMillis = nowMs,
            zoneId = zone
        )

        assertEquals(2, plan.size)
        assertEquals(ReminderType.NIGHT_BEFORE, plan[0].first)
        assertEquals(ReminderType.PRE_EVENT, plan[1].first)

        val nightZdt = Instant.ofEpochMilli(plan[0].second).atZone(zone)
        assertEquals(18, nightZdt.dayOfMonth)
        assertEquals(20, nightZdt.hour)

        val preZdt = Instant.ofEpochMilli(plan[1].second).atZone(zone)
        assertEquals(19, preZdt.dayOfMonth)
        assertEquals(9, preZdt.hour)
    }

    @Test
    fun schedulesNightBeforeAndMorningOfForSoftDateOnlyDeadlines() {
        val tomorrowDefault = ZonedDateTime.of(2026, 12, 19, 18, 0, 0, 0, zone).toInstant().toEpochMilli()
        val plan = EventReminderScheduler.computeReminderPlan(
            eventMillis = tomorrowDefault,
            hasSpecificClockTime = false,
            settings = EventReminderSettings(alertsEnabled = true, leadMinutes = 60, nightBeforeHour = 20, nightBeforeMinute = 0),
            nowMillis = nowMs,
            zoneId = zone
        )

        assertEquals(2, plan.size)
        assertEquals(ReminderType.NIGHT_BEFORE, plan[0].first)
        assertEquals(ReminderType.MORNING_OF, plan[1].first)

        val morningZdt = Instant.ofEpochMilli(plan[1].second).atZone(zone)
        assertEquals(19, morningZdt.dayOfMonth)
        assertEquals(7, morningZdt.hour)
        assertEquals(30, morningZdt.minute)
    }

    @Test
    fun producesDeterministicUniqueRequestCodesPerEventAndType() {
        val c1 = EventReminderScheduler.reminderRequestCode(42L, ReminderType.NIGHT_BEFORE)
        val c2 = EventReminderScheduler.reminderRequestCode(42L, ReminderType.PRE_EVENT)
        val c3 = EventReminderScheduler.reminderRequestCode(43L, ReminderType.PRE_EVENT)
        assertNotEquals(c1, c2)
        assertNotEquals(c2, c3)
        assertTrue(c1 > 0 && c2 > 0 && c3 > 0)
    }
}
