package com.briefradar.app.ai

import com.briefradar.app.capture.SupportedApps
import com.briefradar.app.data.db.BriefBucket
import com.briefradar.app.data.db.RawNotificationEntity
import com.briefradar.app.data.db.SelfProfileEntity
import com.briefradar.app.nlp.MessageBurst
import com.briefradar.app.nlp.Stage1Scorer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class AiResponseParserAndTierCTest {

    @Test
    fun parsesFencedJsonAndNoneGracefully() {
        val fenced = """
            ```json
            {"b":"ASSIGNED","s":"Send Capstone PPT to Aman","t":"kal 10 baje","c":0.92}
            ```
        """.trimIndent()
        val pred = AiResponseParser.parse(fenced)
        assertNotNull(pred)
        assertEquals(BriefBucket.ASSIGNED, pred!!.bucket)
        assertEquals("Send Capstone PPT to Aman", pred.summary)
        assertEquals("kal 10 baje", pred.timePhrase)
        assertEquals(0.92f, pred.confidence, 0.01f)

        val none = AiResponseParser.parse("""{"b":"NONE","s":"Casual chat","t":null,"c":0.88}""")
        assertNotNull(none)
        assertNull(none!!.bucket)

        val v2Task = AiResponseParser.parse("""{"is_task": true, "headline": "Test tomorrow", "bucket": "DEADLINE", "time_hint": "tomorrow"}""")
        assertNotNull(v2Task)
        assertEquals(BriefBucket.DEADLINE, v2Task!!.bucket)
        assertEquals("Test tomorrow", v2Task.summary)
        assertEquals("tomorrow", v2Task.timePhrase)

        val v2Ignore = AiResponseParser.parse("""{"is_task": false, "headline": "", "bucket": "IGNORE", "time_hint": null}""")
        assertNotNull(v2Ignore)
        assertNull(v2Ignore!!.bucket)
    }

    @Test
    fun tierCHeuristicExtractsHinglishBucketAndTime() {
        val profile = SelfProfileEntity(displayName = "Digvijay", aliasesCsv = "Diggi")
        val ts = 1_797_582_600_000L
        val burst = MessageBurst(
            burstId = "b2",
            packageName = SupportedApps.WHATSAPP,
            chatKey = "com.whatsapp::wingb",
            chatTitle = "Hostel Wing-B",
            isGroup = true,
            messages = listOf(
                RawNotificationEntity(
                    id = 10L,
                    dedupKey = "d10",
                    sbnKey = "s10",
                    packageName = SupportedApps.WHATSAPP,
                    chatKey = "com.whatsapp::wingb",
                    chatTitle = "Hostel Wing-B",
                    sender = "Kabir",
                    text = "Guys aaj dinner plan 8 ki jagah 9 baje kar lein kya? Confirm batao",
                    isGroup = true,
                    postedAt = ts
                )
            ),
            latestPostedAt = ts
        )
        val s1 = Stage1Scorer.score(burst, profile)
        val tierC = TierCHeuristicClassifier()
        val pred = tierC.classifySingle(BurstContext(burst, s1, profile))
        assertNotNull(pred)
        assertEquals(BriefBucket.PLAN_DECISION, pred!!.bucket)

        val shorthandBurst = burst.copy(
            messages = listOf(
                burst.messages.first().copy(
                    text = "Bhai mam ne bola h ki kl lab hogi toh tu presentation bna dio or file bhi le aaio"
                )
            )
        )
        val s1Shorthand = Stage1Scorer.score(shorthandBurst, profile, localLlmActive = false)
        val shorthandPred = tierC.classifySingle(BurstContext(shorthandBurst, s1Shorthand, profile))
        assertNotNull(shorthandPred)
        assertEquals(BriefBucket.ASSIGNED, shorthandPred!!.bucket)
        assertEquals("kal", shorthandPred.timePhrase)
    }
}
