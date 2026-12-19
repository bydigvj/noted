package com.briefradar.app.assistant

import com.briefradar.app.data.db.BriefBucket
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class AssistantCommandEngineTest {

    private val zone = ZoneId.of("Asia/Kolkata")
    private val nowMs = ZonedDateTime.of(2026, 12, 18, 14, 0, 0, 0, zone).toInstant().toEpochMilli()

    @Test
    fun parsesAllSixLlmActionJsonSchemas() {
        val alarm = AssistantCommandEngine.parseActionJson(
            """{"action":"SET_ALARM","hour":9,"minute":30,"label":"Tomorrow lab","reply":"Alarm set for 9:30 AM."}""",
            "set alarm"
        ) as AssistantAction.SetAlarm
        assertEquals(9, alarm.hour)
        assertEquals(30, alarm.minute)

        val focus = AssistantCommandEngine.parseActionJson(
            """{"action":"START_FOCUS","minutes":45,"enable_dnd":true,"reply":"Focus locked for 45 minutes."}""",
            "focus"
        ) as AssistantAction.StartFocus
        assertEquals(45, focus.minutes)
        assertTrue(focus.enableDnd)

        val resched = AssistantCommandEngine.parseActionJson(
            """{"action":"RESCHEDULE","task_query":"ppt","shift_minutes":60,"new_time_hint":null,"reply":"Shifted PPT block by 1 hour."}""",
            "shift ppt"
        ) as AssistantAction.Reschedule
        assertEquals("ppt", resched.taskQuery)
        assertEquals(60, resched.shiftMinutes)

        val addTask = AssistantCommandEngine.parseActionJson(
            """{"action":"ADD_TASK","headline":"Submit assignment","bucket":"DEADLINE","time_hint":"tomorrow 5pm","is_important":true,"reply":"Added."}""",
            "submit assignment"
        ) as AssistantAction.AddTask
        assertEquals(BriefBucket.DEADLINE, addTask.bucket)
        assertTrue(addTask.isImportant)

        val draft = AssistantCommandEngine.parseActionJson(
            """{"action":"DRAFT_REPLY","contact_query":"Buzz","intent":"tell him evening","reply":"Drafted reply for Buzz."}""",
            "reply buzz"
        ) as AssistantAction.DraftReply
        assertEquals("Buzz", draft.contactQuery)

        val memory = AssistantCommandEngine.parseActionJson(
            """{"action":"ASK_MEMORY","search_terms":["lab","maam","room"],"reply":""}""",
            "what did maam say"
        ) as AssistantAction.AskMemory
        assertEquals(listOf("lab", "maam", "room"), memory.searchTerms)
    }

    @Test
    fun deterministicFallbackRoutesHinglishAndEnglishCommands() {
        val focus = AssistantCommandEngine.routeDeterministically("Start 45m focus DND", nowMs)
        assertTrue(focus is AssistantAction.StartFocus)
        assertEquals(45, (focus as AssistantAction.StartFocus).minutes)

        val alarm = AssistantCommandEngine.routeDeterministically("Kal 9:30 am alarm laga do", nowMs)
        assertTrue(alarm is AssistantAction.SetAlarm)
        assertEquals(9, (alarm as AssistantAction.SetAlarm).hour)
        assertEquals(30, alarm.minute)

        val memory = AssistantCommandEngine.routeDeterministically("Buzz ne kya mangwaya tha?", nowMs)
        assertTrue(memory is AssistantAction.AskMemory)
        val terms = (memory as AssistantAction.AskMemory).searchTerms
        assertNotNull(terms)
        assertTrue("buzz" in terms)

        val draft = AssistantCommandEngine.routeDeterministically("Reply to Aman that I will send PPT tonight", nowMs)
        assertTrue(draft is AssistantAction.DraftReply)
        assertEquals("Aman", (draft as AssistantAction.DraftReply).contactQuery)
    }
}
