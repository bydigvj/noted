package com.briefradar.app.capture

import android.app.Notification
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationExtractorTest {

    @Test
    fun dropsGroupSummaryAndCollapsedCounts() {
        val summaryPayload = NotificationPayload(
            sbnKey = "s1",
            packageName = SupportedApps.WHATSAPP,
            flags = Notification.FLAG_GROUP_SUMMARY,
            postTimeMs = 1_700_000_000_000L,
            title = "WhatsApp",
            text = "3 messages from 2 chats",
            bigText = null,
            conversationTitle = null,
            messagingMessages = emptyList(),
            inboxLines = emptyList()
        )
        assertTrue(NotificationExtractor.extract(summaryPayload).isEmpty())

        val collapsedPayload = summaryPayload.copy(flags = 0, text = "12 new messages from 4 chats")
        assertTrue(NotificationExtractor.extract(collapsedPayload).isEmpty())
    }

    @Test
    fun messagingStyleRebroadcastProducesStableDedupKeys() {
        val m1 = RawStyleMessage("Aman", "kal 10 baje PPT bhejna", 1_700_000_000_000L)
        val m2 = RawStyleMessage("Kabir", "haan done", 1_700_000_010_000L)

        val firstPush = NotificationPayload(
            sbnKey = "k1",
            packageName = SupportedApps.WHATSAPP,
            flags = 0,
            postTimeMs = 1_700_000_000_500L,
            title = "Capstone",
            text = m1.text,
            bigText = null,
            conversationTitle = "Capstone",
            messagingMessages = listOf(m1),
            inboxLines = emptyList()
        )
        val secondPush = firstPush.copy(
            postTimeMs = 1_700_000_010_500L,
            messagingMessages = listOf(m1, m2)
        )

        val e1 = NotificationExtractor.extract(firstPush)
        val e2 = NotificationExtractor.extract(secondPush)

        assertEquals(1, e1.size)
        assertEquals(2, e2.size)
        assertEquals(e1[0].dedupKey, e2[0].dedupKey)
        assertTrue(e1[0].isGroup)
    }

    @Test
    fun detectsDeletedMessagesAndGmailInboxLines() {
        val deleted = NotificationPayload(
            sbnKey = "k2",
            packageName = SupportedApps.WHATSAPP,
            flags = 0,
            postTimeMs = 1_700_000_020_000L,
            title = "Aman",
            text = "This message was deleted",
            bigText = null,
            conversationTitle = null,
            messagingMessages = emptyList(),
            inboxLines = emptyList()
        )
        val extractedDeleted = NotificationExtractor.extract(deleted)
        assertEquals(1, extractedDeleted.size)
        assertTrue(extractedDeleted[0].isDeletionNotice)

        val gmailDigest = NotificationPayload(
            sbnKey = "k3",
            packageName = SupportedApps.GMAIL,
            flags = 0,
            postTimeMs = 1_700_000_030_000L,
            title = "2 new messages",
            text = "Inbox",
            bigText = null,
            conversationTitle = null,
            messagingMessages = emptyList(),
            inboxLines = listOf(
                "Prof. Mehta — Lab report deadline tomorrow 5pm",
                "Swiggy — Flat 50% off coupon"
            )
        )
        val emails = NotificationExtractor.extract(gmailDigest)
        assertEquals(2, emails.size)
        assertEquals("Prof. Mehta", emails[0].sender)
        assertEquals("Lab report deadline tomorrow 5pm", emails[0].text)
    }

    @Test
    fun extractsStackedTextLinesForNonEmailAndRollingWindowDeduplicates() {
        val stacked = NotificationPayload(
            sbnKey = "k4",
            packageName = SupportedApps.WHATSAPP,
            flags = 0,
            postTimeMs = 1_700_000_040_000L,
            title = "Capstone",
            text = "2 new messages",
            bigText = null,
            conversationTitle = "Capstone",
            messagingMessages = emptyList(),
            inboxLines = listOf(
                "Aman: kal 10 baje PPT bhejna",
                "Kabir: ok done"
            )
        )
        val extracted = NotificationExtractor.extract(stacked)
        assertEquals(2, extracted.size)
        assertEquals("Aman", extracted[0].sender)
        assertTrue(extracted[0].isGroup)

        val dmWithHint = NotificationPayload(
            sbnKey = "k5",
            packageName = SupportedApps.WHATSAPP,
            flags = 0,
            postTimeMs = 1_700_000_050_000L,
            title = "Aman",
            text = "bhai kl test h",
            bigText = null,
            conversationTitle = null,
            messagingMessages = emptyList(),
            inboxLines = emptyList(),
            isGroupConversationHint = false
        )
        assertFalse(NotificationExtractor.extract(dmWithHint).first().isGroup)

        val groupWithHint = dmWithHint.copy(
            sbnKey = "k6",
            title = "CS-401",
            isGroupConversationHint = true
        )
        assertTrue(NotificationExtractor.extract(groupWithHint).first().isGroup)
        assertEquals("kal 10 baje PPT bhejna", extracted[0].text)

        val window = RollingDedupWindow(capacity = 500)
        assertTrue(window.addIfNew(extracted[0].contentHash))
        // Reposted stacked notification with shifted postTime produces identical contentHash
        val reposted = NotificationExtractor.extract(stacked.copy(postTimeMs = 1_700_000_120_000L))
        assertFalse(window.addIfNew(reposted[0].contentHash))
    }
}
