package com.briefradar.app.capture

import android.app.Notification
import com.briefradar.app.ai.BurstContext
import com.briefradar.app.ai.TierCHeuristicClassifier
import com.briefradar.app.data.db.BriefBucket
import com.briefradar.app.data.db.RawNotificationEntity
import com.briefradar.app.data.db.SelfProfileEntity
import com.briefradar.app.flow.SummaryEngine
import com.briefradar.app.flow.TaskExtractor
import com.briefradar.app.flow.TimeParser
import com.briefradar.app.nlp.MessageBurst
import com.briefradar.app.nlp.Stage0Filter
import com.briefradar.app.nlp.Stage1Scorer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

class InstagramNotificationTest {

    private val zone = ZoneId.of("Asia/Kolkata")
    private val anchorMs = ZonedDateTime.of(2026, 12, 18, 10, 0, 0, 0, zone).toInstant().toEpochMilli()

    @Test
    fun instagramDmWithEventIsCapturedUnderInstagramSourceWithTimeAndHeadline() {
        val dmText = "bro kal 5 pm gym chalte h"
        val payload = NotificationPayload(
            sbnKey = "ig_dm_1",
            packageName = SupportedApps.INSTAGRAM,
            flags = 0,
            postTimeMs = anchorMs,
            title = "Aman",
            text = dmText,
            bigText = null,
            conversationTitle = "Aman",
            messagingMessages = listOf(RawStyleMessage(sender = "Aman", text = dmText, timestampMs = anchorMs)),
            inboxLines = emptyList(),
            isGroupConversationHint = false,
            hasMessagingStyle = true,
            hasRemoteInput = true,
            notificationCategory = "msg",
            channelId = "direct_message"
        )

        val extracted = NotificationExtractor.extract(payload)
        assertEquals(1, extracted.size)
        val msg = extracted.first()
        assertFalse(msg.isGroup)
        assertEquals("Instagram", TaskExtractor.shortSourceApp(msg.packageName))
        assertEquals("Instagram", TaskExtractor.shortSourceApp(SupportedApps.INSTAGRAM_LITE))

        val dropReason = Stage0Filter.checkDropReason(msg.packageName, msg.sender, msg.text, "User")
        assertEquals(null, dropReason)

        val rawEntity = RawNotificationEntity(
            id = 1L,
            dedupKey = msg.dedupKey,
            contentHash = msg.contentHash,
            normalizedBody = msg.normalizedBody,
            sbnKey = msg.sbnKey,
            packageName = msg.packageName,
            chatKey = msg.chatKey,
            chatTitle = msg.chatTitle,
            sender = msg.sender,
            text = msg.text,
            isGroup = msg.isGroup,
            postedAt = msg.postedAtMs
        )
        val burst = MessageBurst(
            burstId = "ig_burst_1",
            packageName = msg.packageName,
            chatKey = msg.chatKey,
            chatTitle = msg.chatTitle,
            isGroup = msg.isGroup,
            messages = listOf(rawEntity),
            latestPostedAt = anchorMs
        )
        val profile = SelfProfileEntity(displayName = "", aliasesCsv = "Nick")
        val s1 = Stage1Scorer.score(burst, profile, localLlmActive = false)
        assertTrue("Instagram DM plan should pass Stage 1", s1.keepForAi)

        val pred = TierCHeuristicClassifier().classifySingle(BurstContext(burst, s1, profile))
        assertNotNull("Instagram DM should produce a classified task/plan", pred)
        assertEquals(BriefBucket.PLAN_DECISION, pred!!.bucket)

        val parsedTime = TimeParser.parse(msg.text, anchorEpochMs = anchorMs, zoneId = zone)
        assertNotNull("TimeParser must extract kal 5 pm", parsedTime)
        val zdt = Instant.ofEpochMilli(parsedTime!!.startMillis).atZone(zone)
        assertEquals(19, zdt.dayOfMonth)
        assertEquals(17, zdt.hour)
        assertEquals(0, zdt.minute)

        val headline = SummaryEngine.extractHeadline(msg.text)
        assertTrue("Headline should mention gym (got: $headline)", headline.lowercase().contains("gym"))
    }

    @Test
    fun instagramSocialAndReelPingsAreCompletelyIgnored() {
        val noiseSamples = listOf(
            "Rahul" to "rahul liked your story",
            "Amit" to "amit sent a reel",
            "Priya" to "priya reacted 😂 to your message",
            "Neha" to "liked a message",
            "Karan" to "started following you",
            "Riya" to "requested to follow you",
            "Kabir" to "commented: 🔥🔥🔥",
            "Sana" to "mentioned you in a story",
            "Dev" to "sent a post",
            "Dev" to "sent a video",
            "Dev" to "sent a photo",
            "Dev" to "sent an attachment",
            "Meera" to "shared a story",
            "Virat" to "virat is live now",
            "Zoya" to "posted a reel",
            "Instagram" to "New message request"
        )

        noiseSamples.forEachIndexed { idx, (sender, text) ->
            val payloadWithSignal = NotificationPayload(
                sbnKey = "ig_noise_$idx",
                packageName = SupportedApps.INSTAGRAM,
                flags = 0,
                postTimeMs = anchorMs,
                title = sender,
                text = text,
                bigText = null,
                conversationTitle = sender,
                messagingMessages = listOf(RawStyleMessage(sender, text, anchorMs)),
                inboxLines = emptyList(),
                hasMessagingStyle = true,
                hasRemoteInput = true,
                notificationCategory = "msg",
                channelId = "direct"
            )
            assertTrue(
                "Noise sample must be ignored by extractor: $text",
                NotificationExtractor.extract(payloadWithSignal).isEmpty()
            )
            assertNotNull(
                "Noise sample must also be dropped by Stage0Filter: $text",
                Stage0Filter.checkDropReason(SupportedApps.INSTAGRAM, sender, text, "User")
            )
        }
    }

    @Test
    fun instagramNotificationWithoutConversationSignalIsDroppedEvenWithNormalText() {
        val nonDmPayload = NotificationPayload(
            sbnKey = "ig_nondm",
            packageName = SupportedApps.INSTAGRAM,
            flags = 0,
            postTimeMs = anchorMs,
            title = "Instagram",
            text = "Join tomorrow 5 pm creator live event",
            bigText = null,
            conversationTitle = null,
            messagingMessages = emptyList(),
            inboxLines = emptyList(),
            hasMessagingStyle = false,
            hasRemoteInput = false,
            notificationCategory = Notification.CATEGORY_SOCIAL,
            channelId = "activity_feed"
        )
        assertTrue(NotificationExtractor.extract(nonDmPayload).isEmpty())
    }

    @Test
    fun instagramMessageRequestWithRealBodyAndGroupChatDetectionWork() {
        val requestWithBody = NotificationPayload(
            sbnKey = "ig_req_body",
            packageName = SupportedApps.INSTAGRAM_LITE,
            flags = 0,
            postTimeMs = anchorMs,
            title = "Aman",
            text = "New message request: bro kal 5 pm gym chalte h",
            bigText = null,
            conversationTitle = null,
            messagingMessages = emptyList(),
            inboxLines = emptyList(),
            hasMessagingStyle = false,
            hasRemoteInput = false,
            notificationCategory = "msg",
            channelId = "direct_requests"
        )
        val unwrapped = NotificationExtractor.extract(requestWithBody)
        assertEquals(1, unwrapped.size)
        assertEquals("bro kal 5 pm gym chalte h", unwrapped.first().text)

        val groupDm = NotificationPayload(
            sbnKey = "ig_grp",
            packageName = SupportedApps.INSTAGRAM,
            flags = 0,
            postTimeMs = anchorMs,
            title = "Gym Squad (3 messages)",
            text = "kal 6 am leg day hai",
            bigText = null,
            conversationTitle = "Gym Squad (3 messages)",
            messagingMessages = listOf(RawStyleMessage("Kabir", "kal 6 am leg day hai", anchorMs)),
            inboxLines = emptyList(),
            isGroupConversationHint = true,
            hasMessagingStyle = true,
            hasRemoteInput = true,
            notificationCategory = "msg",
            channelId = "direct"
        )
        val groupExtracted = NotificationExtractor.extract(groupDm)
        assertEquals(1, groupExtracted.size)
        assertTrue(groupExtracted.first().isGroup)
        assertEquals("Gym Squad", groupExtracted.first().chatTitle)
    }
}
