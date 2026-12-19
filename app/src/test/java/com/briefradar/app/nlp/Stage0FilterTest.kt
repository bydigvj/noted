package com.briefradar.app.nlp

import com.briefradar.app.capture.SupportedApps
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class Stage0FilterTest {

    @Test
    fun dropsSelfOtpPromoAndPureFillers() {
        assertNotNull(Stage0Filter.checkDropReason(SupportedApps.WHATSAPP, "You", "kal 10 baje", "Digvijay"))
        assertNotNull(Stage0Filter.checkDropReason(SupportedApps.WHATSAPP, "Digvijay", "ok", "Digvijay"))
        assertNotNull(Stage0Filter.checkDropReason(SupportedApps.WHATSAPP, "Aman", "haan", "Digvijay"))
        assertNotNull(Stage0Filter.checkDropReason(SupportedApps.WHATSAPP, "Aman", "New message", "Digvijay"))
        assertNotNull(Stage0Filter.checkDropReason(SupportedApps.WHATSAPP, "Aman", "2 new messages", "Digvijay"))
        assertNotNull(Stage0Filter.checkDropReason(SupportedApps.WHATSAPP, "Aman", "Checking for new messages", "Digvijay"))
        assertNotNull(Stage0Filter.checkDropReason(SupportedApps.WHATSAPP, "Aman", "Tap to view", "Digvijay"))
        assertNotNull(Stage0Filter.checkDropReason(SupportedApps.WHATSAPP, "Aman", "👍👍", "Digvijay"))
        assertNotNull(Stage0Filter.checkDropReason(SupportedApps.WHATSAPP, "Aman", "📷 Photo", "Digvijay"))
        assertNotNull(Stage0Filter.checkDropReason(SupportedApps.WHATSAPP, "HDFC", "Your OTP is 441920 for login", "Digvijay"))
        assertNotNull(Stage0Filter.checkDropReason(SupportedApps.GMAIL, "Myntra", "Flat 60% off! Unsubscribe anytime", "Digvijay"))
    }

    @Test
    fun keepsActionableHinglishEvenIfStartsWithHaan() {
        assertNull(Stage0Filter.checkDropReason(SupportedApps.WHATSAPP, "Aman", "haan kal 5 baje milte hai", "Digvijay"))
        assertNull(Stage0Filter.checkDropReason(SupportedApps.WHATSAPP, "Aman", "tu PPT bana dega kya?", "Digvijay"))
        assertNull(Stage0Filter.checkDropReason(SupportedApps.OUTLOOK, "Prof", "Exam submission deadline 20 Dec", "Digvijay"))
    }
}
