package com.briefradar.app.nlp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

class HinglishChronoParserTest {

    private val zone = ZoneId.of("Asia/Kolkata")
    // 2026-12-17 14:00 IST (Thursday)
    private val anchorMs = ZonedDateTime.of(2026, 12, 17, 14, 0, 0, 0, zone).toInstant().toEpochMilli()

    @Test
    fun resolvesKalParsoAajRaatAndExplicitDate() {
        val m1 = HinglishChronoParser.parse("kal 10 baje tak submit krna hai", anchorMs, zone)
        assertNotNull(m1)
        val z1 = Instant.ofEpochMilli(m1!!.dueAtEpochMs).atZone(zone)
        assertEquals(2026, z1.year)
        assertEquals(12, z1.monthValue)
        assertEquals(18, z1.dayOfMonth)
        assertEquals(10, z1.hour)

        val m2 = HinglishChronoParser.parse("parso shaam 6 baje meeting hai", anchorMs, zone)
        assertNotNull(m2)
        val z2 = Instant.ofEpochMilli(m2!!.dueAtEpochMs).atZone(zone)
        assertEquals(19, z2.dayOfMonth)
        assertEquals(18, z2.hour)

        val m3 = HinglishChronoParser.parse("aaj raat 9:30 baje confirm batao", anchorMs, zone)
        assertNotNull(m3)
        val z3 = Instant.ofEpochMilli(m3!!.dueAtEpochMs).atZone(zone)
        assertEquals(17, z3.dayOfMonth)
        assertEquals(21, z3.hour)
        assertEquals(30, z3.minute)

        val m4 = HinglishChronoParser.parse("Submit on 22 Dec 5pm", anchorMs, zone)
        assertNotNull(m4)
        val z4 = Instant.ofEpochMilli(m4!!.dueAtEpochMs).atZone(zone)
        assertEquals(22, z4.dayOfMonth)
        assertEquals(17, z4.hour)
    }

    @Test
    fun mapsSoftTimeHintsToDeterministicTimestamps() {
        val mSubah = HinglishChronoParser.parse("kal subah lab h", anchorMs, zone)
        assertNotNull(mSubah)
        val zSubah = Instant.ofEpochMilli(mSubah!!.dueAtEpochMs).atZone(zone)
        assertEquals(18, zSubah.dayOfMonth)
        assertEquals(9, zSubah.hour)

        val mDopahar = HinglishChronoParser.parse("kal dopahar meeting", anchorMs, zone)
        assertNotNull(mDopahar)
        assertEquals(14, Instant.ofEpochMilli(mDopahar!!.dueAtEpochMs).atZone(zone).hour)

        val mShaam = HinglishChronoParser.parse("aaj shaam class", anchorMs, zone)
        assertNotNull(mShaam)
        assertEquals(18, Instant.ofEpochMilli(mShaam!!.dueAtEpochMs).atZone(zone).hour)

        val mRaat = HinglishChronoParser.parse("before night submit", anchorMs, zone)
        assertNotNull(mRaat)
        assertEquals(21, Instant.ofEpochMilli(mRaat!!.dueAtEpochMs).atZone(zone).hour)

        val mSoon = HinglishChronoParser.parse("thodi der mein call", anchorMs, zone)
        assertNotNull(mSoon)
        val zSoon = Instant.ofEpochMilli(mSoon!!.dueAtEpochMs).atZone(zone)
        assertEquals(14, zSoon.hour)
        assertEquals(45, zSoon.minute)

        val mWeekend = HinglishChronoParser.parse("weekend pe milte hain", anchorMs, zone)
        assertNotNull(mWeekend)
        val zWeekend = Instant.ofEpochMilli(mWeekend!!.dueAtEpochMs).atZone(zone)
        assertEquals(19, zWeekend.dayOfMonth)
        assertEquals(10, zWeekend.hour)
    }
}
