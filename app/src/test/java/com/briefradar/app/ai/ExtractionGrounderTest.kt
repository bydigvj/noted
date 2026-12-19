package com.briefradar.app.ai

import com.briefradar.app.data.db.BriefBucket
import com.briefradar.app.data.db.InferenceTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

class ExtractionGrounderTest {

    private val zone = ZoneId.of("Asia/Kolkata")
    // 2026-12-18 10:00 IST
    private val anchorMs = ZonedDateTime.of(2026, 12, 18, 10, 0, 0, 0, zone).toInstant().toEpochMilli()

    @Test
    fun overridesHallucinatedTomorrow10AmAndTestHeadlineOnNotice() {
        val rawNotice = "Dear Students, This is to inform you that all eligible students must visit the Admission Cell, Bhabha Block, Ground Floor, today between 12:00 noon and 3:30 PM to meet the HCL officials regarding placement onboarding."
        val hallucinatedPred = TriagePrediction(
            bucket = BriefBucket.DEADLINE,
            summary = "Test at 10 AM",
            timePhrase = "tomorrow 10:00 AM",
            confidence = 0.85f,
            producedByTier = InferenceTier.TIER_B_LITERT_LM
        )

        val grounded = ExtractionGrounder.ground(rawNotice, hallucinatedPred, anchorMs, zone)
        assertTrue(grounded.wasCorrected)
        assertEquals("Today · 12:00 PM – 3:30 PM", grounded.timeLabel)
        assertEquals(210, grounded.estimatedMinutes)

        val dueZdt = Instant.ofEpochMilli(grounded.dueAtEpochMs!!).atZone(zone)
        assertEquals(18, dueZdt.dayOfMonth)
        assertEquals(12, dueZdt.hour)
        assertEquals(0, dueZdt.minute)
        assertTrue(
            grounded.headline.contains("Admission Cell", ignoreCase = true) ||
                grounded.headline.contains("Visit", ignoreCase = true)
        )
    }

    @Test
    fun acceptsFaithfulGroundedLlmExtractionWithoutFixFlag() {
        val raw = "Bhai kl 10 baje lab presentation bna dio"
        val faithfulPred = TriagePrediction(
            bucket = BriefBucket.ASSIGNED,
            summary = "Prepare lab presentation tomorrow",
            timePhrase = "kl 10 baje",
            confidence = 0.90f,
            producedByTier = InferenceTier.TIER_B_LITERT_LM
        )

        val grounded = ExtractionGrounder.ground(raw, faithfulPred, anchorMs, zone)
        assertFalse(grounded.wasCorrected)
        val dueZdt = Instant.ofEpochMilli(grounded.dueAtEpochMs!!).atZone(zone)
        assertEquals(19, dueZdt.dayOfMonth)
        assertEquals(10, dueZdt.hour)
    }

    @Test
    fun stripsBoilerplateAndKeepsZeroShotPromptFreeOfLeakedExamples() {
        val cleaned = PromptBuilder.cleanNoticeForPrompt(
            "Dear Students,\n\nThis is to inform you that tomorrow at 2:00 PM you must submit forms in Block A."
        )
        assertFalse(cleaned.startsWith("Dear Students"))
        assertFalse(cleaned.startsWith("This is to inform you"))
        assertTrue(cleaned.contains("submit forms"))

        assertFalse(PromptBuilder.SYSTEM_INSTRUCTION.contains("Test at 10 AM"))
        assertFalse(PromptBuilder.SYSTEM_INSTRUCTION.contains("Rahul tu file"))
        assertFalse(PromptBuilder.SYSTEM_INSTRUCTION.contains("bhai kl test"))
    }
}
