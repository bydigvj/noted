package com.briefradar.app

import com.briefradar.app.ai.BurstContext
import com.briefradar.app.ai.LlmOutputValidator
import com.briefradar.app.ai.TierCHeuristicClassifier
import com.briefradar.app.assistant.DailyBriefEngine
import com.briefradar.app.capture.NotificationExtractor
import com.briefradar.app.capture.NotificationPayload
import com.briefradar.app.capture.RawStyleMessage
import com.briefradar.app.capture.SupportedApps
import com.briefradar.app.data.db.BriefBucket
import com.briefradar.app.data.db.BriefItemEntity
import com.briefradar.app.data.db.BriefStatus
import com.briefradar.app.data.db.InferenceTier
import com.briefradar.app.data.db.RawNotificationEntity
import com.briefradar.app.data.db.SelfProfileEntity
import com.briefradar.app.flow.FlowScheduler
import com.briefradar.app.flow.RoutineWindow
import com.briefradar.app.flow.SummaryEngine
import com.briefradar.app.flow.TaskExtractor
import com.briefradar.app.flow.TimeParser
import com.briefradar.app.nlp.BurstGrouper
import com.briefradar.app.nlp.MessageBurst
import com.briefradar.app.nlp.Stage1Scorer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

class RegressionAuditSuiteTest {

    private val zone = ZoneId.of("Asia/Kolkata")
    private val anchorMs = ZonedDateTime.of(2026, 12, 18, 9, 0, 0, 0, zone).toInstant().toEpochMilli()

    private fun runDeterministic(
        rawText: String,
        isGroup: Boolean,
        chatTitle: String = if (isGroup) "CSE AIML-3" else "Friend",
        sender: String = "Friend",
        aliasesCsv: String = "Digvijay, Diggi"
    ): Triple<Boolean, BriefBucket?, String?> {
        val raw = RawNotificationEntity(
            id = 1L,
            dedupKey = "d1",
            contentHash = NotificationExtractor.computeChatBodyHash("k1", NotificationExtractor.normalizeBody(rawText)),
            normalizedBody = NotificationExtractor.normalizeBody(rawText),
            sbnKey = "s1",
            packageName = SupportedApps.WHATSAPP,
            chatKey = "com.whatsapp|${NotificationExtractor.normalizeChatTitle(chatTitle).lowercase()}",
            chatTitle = NotificationExtractor.normalizeChatTitle(chatTitle),
            sender = sender,
            text = rawText,
            isGroup = isGroup,
            postedAt = anchorMs
        )
        val burst = MessageBurst(
            burstId = "burst_test_1",
            packageName = SupportedApps.WHATSAPP,
            chatKey = raw.chatKey,
            chatTitle = raw.chatTitle,
            isGroup = isGroup,
            messages = listOf(raw),
            latestPostedAt = anchorMs
        )
        val profile = SelfProfileEntity(displayName = "Digvijay", aliasesCsv = aliasesCsv)
        val s1 = Stage1Scorer.score(burst, profile, localLlmActive = false)
        if (!s1.keepForAi) return Triple(false, null, null)
        val pred = TierCHeuristicClassifier().classifySingle(BurstContext(burst, s1, profile))
            ?: return Triple(false, null, null)
        val headline = SummaryEngine.extractHeadline(rawText)
        return Triple(true, pred.bucket, headline)
    }

    @Test
    fun test1_drSinghLmsHclNoticeIsGroundedTodayMiddayAndNotPushedToLateNight() {
        val notice = "~ Dr. Singh: Last Call / Important Notice!! Dear Students, This is to inform you that " +
            "all students who have not yet logged into the HCL / LMS portal must visit the Admission Cell, " +
            "Bhabha Block, Ground Floor, today between 12:00 noon and 3:30 PM to meet the HCL officials."

        val careerShaperNotice = "Dear Students, This is to inform you that if you are still facing any issues " +
            "related to the Career Shaper (LMS) Portal, you must visit the Admission Cell, Bhabha Block, " +
            "Ground Floor, today between 12:00 noon and 3:30 PM to meet the HCL officials with LAPTOP"

        listOf(notice, careerShaperNotice).forEach { msg ->
            val (cap, _, hl) = runDeterministic(
                rawText = msg,
                isGroup = true,
                chatTitle = "CSE AIML-3 (3 messages)",
                sender = "Dr. Singh"
            )
            assertTrue("Notice must be captured", cap)
            assertNotNull(hl)
            val hlLower = hl!!.lowercase()
            assertFalse("Must never leak Test at 10 AM", hlLower.contains("test at 10"))
            assertFalse("Must not use placeholder title", hlLower in SummaryEngine.BANNED_PLACEHOLDERS)
            assertTrue(
                "Headline must contain real terms from notice (got: $hl)",
                listOf("admission", "bhabha", "hcl", "lms").any { hlLower.contains(it) }
            )
        }

        val (_, _, headlineVal) = runDeterministic(
            rawText = careerShaperNotice,
            isGroup = true,
            chatTitle = "CSE AIML-3 (3 messages)",
            sender = "Dr. Singh"
        )
        val headline = headlineVal!!

        val parsed = TimeParser.parse(notice, anchorEpochMs = anchorMs, zoneId = zone)
        assertNotNull(parsed)
        assertTrue("Range 12:00 noon to 3:30 PM must have hasExplicitTime = true", parsed!!.hasExplicitTime)
        val startZdt = Instant.ofEpochMilli(parsed.startMillis).atZone(zone)
        val endZdt = Instant.ofEpochMilli(parsed.endMillis!!).atZone(zone)
        assertEquals(18, startZdt.dayOfMonth)
        assertEquals(12, startZdt.hour)
        assertEquals(0, startZdt.minute)
        assertEquals(15, endZdt.hour)
        assertEquals(30, endZdt.minute)

        val entity = BriefItemEntity(
            id = 10L,
            bucket = BriefBucket.DEADLINE,
            summary = headline,
            originalQuote = notice,
            sourceApp = "WA",
            chatKey = "com.whatsapp|cse aiml-3",
            chatTitle = "CSE AIML-3",
            sender = "Dr. Singh",
            timePhrase = parsed.displayLabel,
            dueAtEpoch = parsed.startMillis,
            hasExplicitTime = true,
            estimatedMinutes = 210,
            confidence = 0.9f,
            inferenceTier = InferenceTier.TIER_C_ON_DEVICE,
            itemFingerprint = "fp1",
            status = BriefStatus.INBOX,
            createdAt = anchorMs,
            updatedAt = anchorMs
        )
        val lateNightWindow = RoutineWindow(freeStartMinutes = 22 * 60 + 30, freeEndMinutes = 23 * 60)
        val outcome = FlowScheduler.scheduleTask(entity, emptyList(), lateNightWindow, anchorMs, zone)
        val scheduledZdt = Instant.ofEpochMilli(outcome.scheduledStartMillis).atZone(zone)
        assertEquals("Fixed 12:00 event must stay at 12:00, not 22:30", 12, scheduledZdt.hour)
        assertEquals(0, scheduledZdt.minute)
    }

    @Test
    fun test2_whatsAppCounterChangeDeduplicatesSameNoticeToOneRecord() {
        val rawBody = "Last Call! Dear Students, must visit Admission Cell, Bhabha Block today between 12:00 noon and 3:30 PM for HCL / LMS verification."
        val titleA = NotificationExtractor.normalizeChatTitle("CSE AIML-3 (3 messages)")
        val titleB = NotificationExtractor.normalizeChatTitle("CSE AIML-3 (4 messages)")
        assertEquals("CSE AIML-3", titleA)
        assertEquals(titleA, titleB)

        val chatKeyA = "${SupportedApps.WHATSAPP}|${titleA.lowercase()}"
        val chatKeyB = "${SupportedApps.WHATSAPP}|${titleB.lowercase()}"
        assertEquals(chatKeyA, chatKeyB)

        val normA = NotificationExtractor.normalizeBody("~ Dr. Singh: $rawBody")
        val normB = NotificationExtractor.normalizeBody(rawBody)
        assertEquals(normA, normB)

        val hashA = NotificationExtractor.computeChatBodyHash(chatKeyA, normA)
        val hashB = NotificationExtractor.computeChatBodyHash(chatKeyB, normB)
        assertEquals(hashA, hashB)
        assertTrue(TaskExtractor.tokenOverlapRatio("~ Dr. Singh: $rawBody", rawBody) > 0.85)
    }

    @Test
    fun test3_hinglishDmImplicitEventIsImportantDeadlineTomorrow() {
        val text = "bhai kl test h"
        val (captured, bucket, headline) = runDeterministic(text, isGroup = false, sender = "Aman")
        assertTrue("DM implicit test must be captured", captured)
        assertEquals(BriefBucket.DEADLINE, bucket)
        assertNotNull(headline)
        assertTrue(headline!!.lowercase().contains("test"))
        assertFalse(headline.lowercase() in SummaryEngine.BANNED_PLACEHOLDERS)

        val imp = TaskExtractor.assessImportance(bucket!!, headline, text)
        assertTrue("Test event must be marked important", imp.isImportant)

        val parsed = TimeParser.parse(text, anchorEpochMs = anchorMs, zoneId = zone)
        assertNotNull(parsed)
        val dueZdt = Instant.ofEpochMilli(parsed!!.startMillis).atZone(zone)
        assertEquals(19, dueZdt.dayOfMonth)
    }

    @Test
    fun test4_hinglishDmMultiActionExtractsGroundedHeadline() {
        val text = "Bhai mam ne bola h ki kl lab hogi toh tu presentation bna dio or file bhi le aaio"
        val (captured, bucket, headline) = runDeterministic(text, isGroup = false, sender = "Aman")
        assertTrue("DM multi-action Hinglish request must be captured", captured)
        assertEquals(BriefBucket.ASSIGNED, bucket)
        assertNotNull(headline)
        val lower = headline!!.lowercase()
        assertFalse("Must never produce generic placeholder", lower == "task assigned to you")
        assertTrue(
            "Headline must reference presentation/ppt or file/lab (got: $headline)",
            lower.contains("presentation") || lower.contains("ppt") || lower.contains("file") || lower.contains("lab")
        )
        val parsed = TimeParser.parse(text, anchorEpochMs = anchorMs, zoneId = zone)
        assertNotNull(parsed)
        assertEquals(19, Instant.ofEpochMilli(parsed!!.startMillis).atZone(zone).dayOfMonth)
    }

    @Test
    fun test5_groupChatNoiseIgnoredVsBroadcastCapturedTomorrow10Am() {
        val noise = runDeterministic(
            rawText = "Rahul tu file le aana",
            isGroup = true,
            chatTitle = "Project Group",
            sender = "Kabir",
            aliasesCsv = "Digvijay, Diggi"
        )
        assertFalse("Group message directed at Rahul must be ignored", noise.first)
        assertNull(noise.second)

        val broadcastText = "kal 10 baje test h sabka"
        val broadcast = runDeterministic(
            rawText = broadcastText,
            isGroup = true,
            chatTitle = "CSE AIML-3",
            sender = "CR",
            aliasesCsv = "Digvijay, Diggi"
        )
        assertTrue("Group broadcast test must be captured", broadcast.first)
        assertEquals(BriefBucket.DEADLINE, broadcast.second)

        val parsed = TimeParser.parse(broadcastText, anchorEpochMs = anchorMs, zoneId = zone)
        assertNotNull(parsed)
        assertTrue(parsed!!.hasExplicitTime)
        val zdt = Instant.ofEpochMilli(parsed.startMillis).atZone(zone)
        assertEquals(19, zdt.dayOfMonth)
        assertEquals(10, zdt.hour)
        assertEquals(0, zdt.minute)
    }

    @Test
    fun test6_deterministicDailyBriefCleanAndLlmOutputValidatorRejectsLoops() {
        val badLoop = "10:00 AM - 11:30 PM: Test at 10:00 AM - Test at 10:00 AM - Test at 10:00 AM"
        assertFalse(
            "Looping LLM output with repeated n-grams / ungrounded hours must be rejected",
            LlmOutputValidator.isValid(badLoop, "Visit Admission Cell today at 12:00 noon")
        )
        assertFalse(
            "Unmatched double quote output must be rejected",
            LlmOutputValidator.isValid("\"Incomplete quote output", "test message")
        )

        val briefText = DailyBriefEngine.buildDeterministicBrief(
            importantItems = listOf(
                BriefItemEntity(
                    id = 21L,
                    bucket = BriefBucket.DEADLINE,
                    summary = "Visit Admission Cell, Bhabha Block · HCL",
                    originalQuote = "visit Admission Cell",
                    sourceApp = "WA",
                    chatKey = "k",
                    chatTitle = "CSE AIML-3",
                    sender = "Dr. Singh",
                    timePhrase = "Today 12:00 PM – 3:30 PM",
                    dueAtEpoch = anchorMs + 3L * 3_600_000L,
                    hasExplicitTime = true,
                    estimatedMinutes = 210,
                    confidence = 0.9f,
                    inferenceTier = InferenceTier.TIER_C_ON_DEVICE,
                    itemFingerprint = "fp21",
                    status = BriefStatus.SCHEDULED,
                    isImportant = true,
                    urgencyLabel = "DEADLINE",
                    eventStartMillis = anchorMs + 3L * 3_600_000L,
                    createdAt = anchorMs,
                    updatedAt = anchorMs
                )
            ),
            pendingInboxCount = 1,
            openPromises = emptyList(),
            vipOpen = emptyList(),
            collisions = emptyList(),
            freeWindowStr = "10:30 PM–11:00 PM",
            nowMs = anchorMs,
            zone = zone
        )
        assertTrue(LlmOutputValidator.isValid(briefText))
        assertFalse(briefText.contains("Test at 10 AM"))
        assertTrue(briefText.contains("Visit Admission Cell"))
    }

    @Test
    fun test7_backToBackDistinctMessagesAreNotFusedAndDmStaysDm() {
        val t0 = anchorMs
        fun rawMsg(id: Long, text: String, offsetSec: Long) = RawNotificationEntity(
            id = id,
            dedupKey = "k_$id",
            contentHash = NotificationExtractor.computeChatBodyHash("com.whatsapp::aryan", NotificationExtractor.normalizeBody(text)),
            normalizedBody = NotificationExtractor.normalizeBody(text),
            sbnKey = "s_$id",
            packageName = SupportedApps.WHATSAPP,
            chatKey = "com.whatsapp::aryan",
            chatTitle = "Aryan",
            sender = "Aryan",
            text = text,
            isGroup = false,
            postedAt = t0 + offsetSec * 1000L
        )
        val bursts = BurstGrouper.group(
            listOf(
                rawMsg(1, "Last Call / Important Notice!! Dear Students, visit Admission Cell today 12:00 noon to 3:30 PM.", 0),
                rawMsg(2, "Rahul tu file le aana", 15),
                rawMsg(3, "Diggi kal ka lab reschedule ho gaya 3 pm room 402", 30),
                rawMsg(4, "ok haha nice bro", 45)
            )
        )
        assertEquals("4 unrelated messages sent back-to-back must stay 4 separate bursts", 4, bursts.size)

        // DM where conversationTitle equals sender name (with isGroupConversationHint = false) must stay isGroup = false
        val dmExtracted = NotificationExtractor.extract(
            NotificationPayload(
                sbnKey = "dm1",
                packageName = SupportedApps.WHATSAPP,
                flags = 0,
                postTimeMs = t0,
                title = "Aryan",
                text = "bhai kl test h",
                bigText = null,
                conversationTitle = "Aryan",
                messagingMessages = listOf(RawStyleMessage("Aryan", "bhai kl test h", t0)),
                inboxLines = emptyList(),
                isGroupConversationHint = false
            )
        )
        assertEquals(1, dmExtracted.size)
        assertFalse("1-on-1 DM with matching conversationTitle must not be tagged as group", dmExtracted[0].isGroup)
    }

    @Test
    fun test8_summaryEngineNormalizesHinglishAndStripsAliasesAndDuplicateClock() {
        val cleaned = SummaryEngine.extractHeadline(
            rawText = "Sam kal ka lab reschedule ho gaya 3 pm room 402",
            userAliases = listOf("Sam")
        )
        assertFalse("User alias must be stripped from headline (got: $cleaned)", cleaned.lowercase().contains("sam"))
        assertFalse("Duplicate clock time must be stripped (got: $cleaned)", cleaned.lowercase().contains("3 pm"))
        assertFalse("Hinglish filler must be normalized (got: $cleaned)", cleaned.lowercase().contains("ho gaya"))
        assertTrue("Expected lab rescheduled headline (got: $cleaned)", cleaned.lowercase().contains("lab rescheduled"))
        assertTrue("Venue Room 402 must remain (got: $cleaned)", cleaned.lowercase().contains("room 402"))
    }

    @Test
    fun test9_tarikhDateAndUrlExtractionWorkReliably() {
        val parsed = TimeParser.parse("21 tarikh ko 11 am viva h", anchorEpochMs = anchorMs, zoneId = zone)
        assertNotNull(parsed)
        assertTrue(parsed!!.hasExplicitTime)
        val zdt = Instant.ofEpochMilli(parsed.startMillis).atZone(zone)
        assertEquals(21, zdt.dayOfMonth)
        assertEquals(11, zdt.hour)

        val url = TaskExtractor.extractFirstUrl("Join call at https://meet.google.com/abc-defg-hij). Thanks!")
        assertEquals("https://meet.google.com/abc-defg-hij", url)
    }
}
