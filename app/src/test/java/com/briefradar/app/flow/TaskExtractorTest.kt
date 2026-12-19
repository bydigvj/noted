package com.briefradar.app.flow

import com.briefradar.app.data.db.BriefBucket
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class TaskExtractorTest {

    @Test
    fun extractsConciseHeadlineAndLocation() {
        val raw = "Hey guys @Diggi please submit the CS-401 lab report at Room 402 before tomorrow 5pm!"
        val headline = TaskExtractor.extractHeadline(raw, BriefBucket.DEADLINE)
        assertTrue(headline.length <= 60)
        assertFalse(headline.contains("@Diggi"))
        assertFalse(headline.startsWith("Hey"))

        val location = TaskExtractor.extractLocation(raw)
        assertEquals("Room 402", location)
    }

    @Test
    fun formatsRelativeTimeLabelsAndMergesRelatedThreads() {
        val zone = ZoneId.of("Asia/Kolkata")
        val nowMs = ZonedDateTime.of(2026, 12, 17, 14, 0, 0, 0, zone).toInstant().toEpochMilli()
        val tomorrow10am = ZonedDateTime.of(2026, 12, 18, 10, 0, 0, 0, zone).toInstant().toEpochMilli()

        val label = TaskExtractor.formatTimeLabel(tomorrow10am, null, nowMs, zone)
        assertNotNull(label)
        assertTrue(label!!.startsWith("Tomorrow 10:00"))

        assertTrue(
            TaskExtractor.shouldMergeThread(
                newText = "Also send the capstone slides PDF before review",
                existingHeadline = "Send Capstone slides to Aman",
                existingRaw = "Aman: send capstone slides PDF",
                existingUpdatedAtMs = nowMs,
                newTimestampMs = nowMs + 10 * 60_000L
            )
        )
        assertFalse(
            TaskExtractor.shouldMergeThread(
                newText = "Also send the capstone slides PDF",
                existingHeadline = "Send Capstone slides to Aman",
                existingRaw = "Aman: send capstone slides PDF",
                existingUpdatedAtMs = nowMs,
                newTimestampMs = nowMs + 45 * 60_000L
            )
        )
    }

    @Test
    fun classifiesImportantEventsExamsShiftsAndRoutineTasks() {
        val examImp = TaskExtractor.assessImportance(BriefBucket.DEADLINE, "Midsem exam tomorrow", "kal midsem test h")
        assertTrue(examImp.isImportant)
        assertEquals("EXAM", examImp.urgencyLabel)
        assertFalse(examImp.isScheduleShift)

        val shiftImp = TaskExtractor.assessImportance(BriefBucket.PLAN_DECISION, "Lab shifted to 2 PM", "aaj lab rescheduled to 2pm")
        assertTrue(shiftImp.isImportant)
        assertTrue(shiftImp.isScheduleShift)
        assertEquals("SHIFTED", shiftImp.urgencyLabel)

        val routine = TaskExtractor.assessImportance(BriefBucket.ASSIGNED, "Send notes to Kabir", "bhai notes bhej dena")
        assertFalse(routine.isImportant)
    }
}
