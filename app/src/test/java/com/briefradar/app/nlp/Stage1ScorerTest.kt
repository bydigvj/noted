package com.briefradar.app.nlp

import com.briefradar.app.capture.SupportedApps
import com.briefradar.app.data.db.BriefBucket
import com.briefradar.app.data.db.RawNotificationEntity
import com.briefradar.app.data.db.SelfProfileEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Stage1ScorerTest {

    private val profile = SelfProfileEntity(
        displayName = "Digvijay",
        aliasesCsv = "Diggi, DJ"
    )

    private fun burstOf(text: String, isGroup: Boolean = true, sender: String = "Aman"): MessageBurst {
        val ts = 1_797_582_600_000L
        return MessageBurst(
            burstId = "b1",
            packageName = SupportedApps.WHATSAPP,
            chatKey = "com.whatsapp::capstone",
            chatTitle = "Capstone",
            isGroup = isGroup,
            messages = listOf(
                RawNotificationEntity(
                    id = 1L,
                    dedupKey = "d1",
                    sbnKey = "s1",
                    packageName = SupportedApps.WHATSAPP,
                    chatKey = "com.whatsapp::capstone",
                    chatTitle = "Capstone",
                    sender = sender,
                    text = text,
                    isGroup = isGroup,
                    postedAt = ts
                )
            ),
            latestPostedAt = ts
        )
    }

    @Test
    fun classifiesHinglishAssignedPlanDeadlineAndDropsChatter() {
        val assigned = Stage1Scorer.score(burstOf("@Diggi kl 10 baje PPT bhj dena please"), profile)
        assertTrue(assigned.keepForAi)
        assertTrue(assigned.userAddressed)
        assertEquals(BriefBucket.ASSIGNED, assigned.hintBucket)

        val plan = Stage1Scorer.score(burstOf("Guys dinner 8 ki jagah 9 baje kar lein? Confirm batao"), profile)
        assertTrue(plan.keepForAi)
        assertEquals(BriefBucket.PLAN_DECISION, plan.hintBucket)

        val deadline = Stage1Scorer.score(burstOf("Minor project report submission deadline tomorrow 5pm"), profile)
        assertTrue(deadline.keepForAi)
        assertEquals(BriefBucket.DEADLINE, deadline.hintBucket)

        val chatter = Stage1Scorer.score(burstOf("bhai match dekha kya crazy batting thi"), profile, localLlmActive = false)
        assertFalse(chatter.keepForAi)
    }

    @Test
    fun blocklistModePassesAll3PlusWordMessagesToLlmAndDropsNoiseOnly() {
        val hinglishLab = "Bhai mam ne bola h ki kl lab hogi toh tu presentation bna dio or file bhi le aaio"

        // Local LLM active: blocklist lets real 3+ word Hinglish/slang straight to Stage 2
        val llmLab = Stage1Scorer.score(burstOf(hinglishLab), profile, localLlmActive = true)
        assertTrue(llmLab.keepForAi)

        val llmCasual = Stage1Scorer.score(burstOf("bhai match dekha kya crazy batting thi"), profile, localLlmActive = true)
        assertTrue(llmCasual.keepForAi)

        // Rule engine fallback (no LLM): upgraded shorthand tokens STILL catch this real Hinglish task
        val ruleLab = Stage1Scorer.score(burstOf(hinglishLab), profile, localLlmActive = false)
        assertTrue(ruleLab.keepForAi)
        assertEquals(BriefBucket.ASSIGNED, ruleLab.hintBucket)

        // Placeholder & <=2-word chatter dropped even when LLM is active
        assertFalse(Stage1Scorer.score(burstOf("New message"), profile, localLlmActive = true).keepForAi)
        assertFalse(Stage1Scorer.score(burstOf("2 new messages"), profile, localLlmActive = true).keepForAi)
        assertFalse(Stage1Scorer.score(burstOf("Checking for new messages"), profile, localLlmActive = true).keepForAi)
        assertFalse(Stage1Scorer.score(burstOf("Tap to view"), profile, localLlmActive = true).keepForAi)
        assertFalse(Stage1Scorer.score(burstOf("ok"), profile, localLlmActive = true).keepForAi)
        assertFalse(Stage1Scorer.score(burstOf("good morning"), profile, localLlmActive = true).keepForAi)
        assertFalse(Stage1Scorer.score(burstOf("happy birthday"), profile, localLlmActive = true).keepForAi)
        assertFalse(Stage1Scorer.score(burstOf("😂😂"), profile, localLlmActive = true).keepForAi)
    }

    @Test
    fun enforcesSeparateDmAndGroupRelevanceRules() {
        // DM captures standalone events/deadlines/plans without an action verb
        val dmTest = Stage1Scorer.score(burstOf("bhai kl test h", isGroup = false), profile, localLlmActive = false)
        assertTrue(dmTest.keepForAi)
        assertTrue(dmTest.userAddressed)
        assertEquals(BriefBucket.DEADLINE, dmTest.hintBucket)

        val dmLabCancel = Stage1Scorer.score(burstOf("aaj lab cancel h", isGroup = false), profile, localLlmActive = false)
        assertTrue(dmLabCancel.keepForAi)
        assertEquals(BriefBucket.PLAN_DECISION, dmLabCancel.hintBucket)

        // Group captures broadcast events
        val groupBroadcast = Stage1Scorer.score(burstOf("kal 10 baje test h sabka", isGroup = true), profile, localLlmActive = false)
        assertTrue(groupBroadcast.keepForAi)
        assertEquals(BriefBucket.DEADLINE, groupBroadcast.hintBucket)

        // Group ignores messages aimed at another person without broadcast keyword or user alias
        val groupOther = Stage1Scorer.score(burstOf("Rahul tu file le aana", isGroup = true), profile, localLlmActive = false)
        assertFalse(groupOther.keepForAi)

        val groupOtherPpt = Stage1Scorer.score(burstOf("Rahul tu ppt bana dena", isGroup = true), profile, localLlmActive = false)
        assertFalse(groupOtherPpt.keepForAi)
    }

    @Test
    fun capturesPersonalCarryAndTypoRemindersInsteadOfDroppingNoise() {
        val bringLaptop = Stage1Scorer.score(burstOf("Bring laptop Tommorow", isGroup = false), profile, localLlmActive = false)
        assertTrue("Bring laptop Tommorow must not be dropped as noise", bringLaptop.keepForAi)
        assertEquals(BriefBucket.REMINDER, bringLaptop.hintBucket)
        assertNotNull("Tommorow typo should still parse date", bringLaptop.chronoMatch)

        val klLaptop = Stage1Scorer.score(burstOf("Kl laptop leke aan college", isGroup = false), profile, localLlmActive = false)
        assertTrue("Kl laptop leke aan college must not be dropped as noise", klLaptop.keepForAi)
        assertEquals(BriefBucket.REMINDER, klLaptop.hintBucket)
        assertNotNull(klLaptop.chronoMatch)

        val dawai = Stage1Scorer.score(burstOf("Dawai le lena shaam ko", isGroup = false), profile, localLlmActive = false)
        assertTrue(dawai.keepForAi)
        assertEquals(BriefBucket.REMINDER, dawai.hintBucket)

        val charger = Stage1Scorer.score(burstOf("Don't forget charger", isGroup = false), profile, localLlmActive = false)
        assertTrue(charger.keepForAi)
        assertEquals(BriefBucket.REMINDER, charger.hintBucket)
    }
}
