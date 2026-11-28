package io.github.meet46.omnibar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PaymentGuardTapTest {

    private val home = "com.nothing.launcher"
    private val labels = mapOf("GPay" to "Google Pay", "Google Pay" to "Google Pay", "PhonePe" to "PhonePe", "Paytm" to "Paytm")

    private fun tap(pkg: String?, vararg texts: String) = PaymentGuard.tappedApp(pkg, texts.toList(), home, labels)

    @Test
    fun tappingThePaymentIconOnTheHomeScreen() {
        assertEquals("Google Pay", tap(home, "GPay"))
        assertEquals("Google Pay", tap(home, " gpay "))
        assertEquals("PhonePe", tap(home, "PhonePe"))
    }

    @Test
    fun recentsAndChooserNamesWithDetails() {
        // Recents / TalkBack names add details after the app name.
        assertEquals("Google Pay", tap(home, "GPay, Pay to Rahul"))
        assertEquals("Paytm", tap("com.android.intentresolver", "Paytm"))
        assertEquals("Paytm", tap("android", "Paytm"))
    }

    @Test
    fun otherTapsAreIgnored() {
        // Another app's icon, or a word that only starts like one.
        assertNull(tap(home, "Gmail"))
        assertNull(tap(home, "Paytmx"))
        assertNull(tap(home, "GPayment notes"))
        // The same name inside an app (a chat saying "GPay"), not the home screen.
        assertNull(tap("com.whatsapp", "GPay"))
        assertNull(tap(null, "GPay"))
        // No home app known: only the chooser counts.
        assertNull(PaymentGuard.tappedApp(home, listOf("GPay"), null, labels))
    }
}
