package io.github.meet46.omnibar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PaymentGuardTest {

    @Test
    fun upiAppsTurnOmniBarOff() {
        assertEquals("Google Pay", PaymentGuard.appName("com.google.android.apps.nbu.paisa.user"))
        assertEquals("PhonePe", PaymentGuard.appName("com.phonepe.app"))
        assertEquals("Paytm", PaymentGuard.appName("net.one97.paytm"))
        assertEquals("BHIM", PaymentGuard.appName("in.org.npci.upiapp"))
        assertEquals("CRED", PaymentGuard.appName("com.dreamplug.androidapp"))
    }

    @Test
    fun otherAppsDoNot() {
        listOf("com.whatsapp", "com.android.chrome", "com.nothing.launcher", "io.github.meet46.omnibar", "", null)
            .forEach { assertNull("$it", PaymentGuard.appName(it)) }
    }

    @Test
    fun messageSaysWhyAndHowToTurnItBackOn() {
        val message = PaymentGuard.pausedMessage("Google Pay")
        assertTrue(message, message.startsWith("Omni-Bar turned off so Google Pay can take payments."))
        assertTrue(message, "hold both volume keys" in message)
    }
}
