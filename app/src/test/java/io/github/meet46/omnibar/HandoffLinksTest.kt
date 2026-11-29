package io.github.meet46.omnibar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Handoff: links in shared text, the address-bar rule, and the single chip. */
class HandoffLinksTest {

    // ---- Shared text → URL ----

    @Test
    fun linkWithTextAroundIt() {
        assertEquals(
            "https://example.com/menu?table=4&lang=en",
            HandoffLinks.firstUrl("Look at this: https://example.com/menu?table=4&lang=en, it's great!"),
        )
        assertEquals(
            "https://en.wikipedia.org/wiki/Masala_chai",
            HandoffLinks.firstUrl("(see https://en.wikipedia.org/wiki/Masala_chai)."),
        )
        // Brackets that belong to the link stay.
        assertEquals(
            "https://en.wikipedia.org/wiki/Chai_(drink)",
            HandoffLinks.firstUrl("Read https://en.wikipedia.org/wiki/Chai_(drink) today"),
        )
    }

    @Test
    fun youtubeShareText() {
        // The YouTube app shares the bare link (the title goes in the subject).
        assertEquals(
            HandoffShare.Open("https://youtu.be/dQw4w9WgXcQ?si=Ab12Cd34Ef56"),
            HandoffLinks.parseShare("https://youtu.be/dQw4w9WgXcQ?si=Ab12Cd34Ef56", "Rick Astley - Never Gonna Give You Up"),
        )
        // Older wording: "Watch … on YouTube: <link>".
        assertEquals(
            "https://youtu.be/dQw4w9WgXcQ",
            HandoffLinks.firstUrl("Watch \"Never Gonna Give You Up\" on YouTube: https://youtu.be/dQw4w9WgXcQ"),
        )
    }

    @Test
    fun noLinkSendsTheTextInstead() {
        assertNull(HandoffLinks.firstUrl("Meet at 6, table for four"))
        assertNull(HandoffLinks.firstUrl("example.com without a scheme is not a link here"))
        assertNull(HandoffLinks.firstUrl("https:// broken"))
        assertEquals(HandoffShare.Send("Meet at 6, table for four"), HandoffLinks.parseShare("  Meet at 6, table for four ", null))
        assertEquals(HandoffShare.Empty, HandoffLinks.parseShare("   ", null))
        assertEquals(HandoffShare.Empty, HandoffLinks.parseShare(null, null))
    }

    @Test
    fun multipleLinksTakeTheFirst() {
        assertEquals(
            "http://first.example.org/a",
            HandoffLinks.firstUrl("Mirror: http://first.example.org/a or https://second.example.org/b"),
        )
        // The subject is only a fallback when the text has no link.
        assertEquals(
            HandoffShare.Open("https://text.example.com/x"),
            HandoffLinks.parseShare("Go https://text.example.com/x", "https://subject.example.com/y"),
        )
        assertEquals(
            HandoffShare.Open("https://subject.example.com/y"),
            HandoffLinks.parseShare("A recipe worth trying", "https://subject.example.com/y"),
        )
    }

    // ---- Address bar → page address (only when certain) ----

    @Test
    fun addressBarNeedsAFullUrlOrADomainWithAPath() {
        assertEquals("https://artociti.com/blogs/vastu-for-pooja-room", HandoffLinks.addressBarUrl("artociti.com/blogs/vastu-for-pooja-room"))
        assertEquals("https://en.m.wikipedia.org/wiki/Masala_chai", HandoffLinks.addressBarUrl("https://en.m.wikipedia.org/wiki/Masala_chai"))
        assertEquals("http://192.168.1.20:8765/status", HandoffLinks.addressBarUrl("http://192.168.1.20:8765/status"))
        // Shortened to the domain, a search query, or nothing: not certain → no chip.
        // A site's name alone is its home page (example-shop.com was sent as a screenshot before).
        assertEquals("https://example-shop.com/", HandoffLinks.addressBarUrl("example-shop.com"))
        assertEquals("https://artociti.com/", HandoffLinks.addressBarUrl("artociti.com/"))
        assertNull(HandoffLinks.addressBarUrl("weather"))
        assertNull(HandoffLinks.addressBarUrl("hello.world.txt now"))
        assertNull(HandoffLinks.addressBarUrl("vastu for pooja room"))
        assertNull(HandoffLinks.addressBarUrl("Search or type URL"))
        assertNull(HandoffLinks.addressBarUrl(""))
        assertNull(HandoffLinks.addressBarUrl(null))
    }

    // ---- The chip ----

    @Test
    fun continueOnLaptopIsOneChipFirstAndWithinTheCap() {
        val parsed = ChipParser.parse(listOf("OTP 482913 is your code"))
        val withChip = HandoffDetector.withChip(parsed, "https://example.com/a")
        assertEquals(HandoffDetector.CHIP_ID, withChip.first().id)
        assertEquals("Continue on laptop", withChip.first().label)
        assertEquals(ChipAction.OPEN_ON_LAPTOP, withChip.first().action)
        assertEquals("https://example.com/a", withChip.first().value)
        assertEquals(parsed, withChip.drop(1))
        // Applied twice: still one.
        assertEquals(1, HandoffDetector.withChip(withChip, "https://example.com/a").count { it.id == HandoffDetector.CHIP_ID })
        // No address: the chips are untouched.
        assertEquals(parsed, HandoffDetector.withChip(parsed, null))
        // A full list stays at the cap.
        val full = (1..ChipParser.MAX_CHIPS).map { ScrapedChip("c$it", "Chip $it", "$it", ChipType.CODE, ChipAction.COPY) }
        assertEquals(ChipParser.MAX_CHIPS, HandoffDetector.withChip(full, "https://example.com/a").size)
    }
}
