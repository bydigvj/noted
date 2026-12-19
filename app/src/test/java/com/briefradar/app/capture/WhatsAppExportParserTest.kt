package com.briefradar.app.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class WhatsAppExportParserTest {

    @Test
    fun parsesStandard12h24hAndMultilineExports() {
        val sample = """
            17/12/26, 14:30 - Messages and calls are end-to-end encrypted. No one outside of this chat, not even WhatsApp, can read or listen to them.
            17/12/26, 14:31 - Aman: @Diggi kal 10 baje PPT bhej dena
            aur slides clean rakhna
            17/12/26, 2:35 pm - Kabir: <Media omitted>
            17/12/2026, 3:00 pm - Prof. Mehta: Report deadline tomorrow 5pm on portal
            [17/12/26, 16:05:10] Rohan: Guys meetup 6 ki jagah 7 baje kar lein?
        """.trimIndent()

        val parsed = WhatsAppExportParser.parse(
            rawContent = sample,
            chatTitle = "WhatsApp Chat with Capstone Squad.txt",
            zoneId = ZoneId.of("Asia/Kolkata")
        )

        assertEquals(3, parsed.size)
        assertEquals("Capstone Squad", parsed[0].chatTitle)
        assertEquals("Aman", parsed[0].sender)
        assertTrue(parsed[0].text.contains("aur slides clean rakhna"))
        assertEquals("Prof. Mehta", parsed[1].sender)
        assertEquals("Rohan", parsed[2].sender)
    }
}
