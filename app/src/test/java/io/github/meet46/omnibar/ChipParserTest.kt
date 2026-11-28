package io.github.meet46.omnibar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChipParserTest {

    private fun parse(vararg texts: String) = ChipParser.parse(texts.toList())

    @Test
    fun otpWithKeywordIsDetected() {
        val chips = parse("Your OTP is 482913.")
        val otp = chips.filter { it.type == ChipType.OTP }
        assertEquals(setOf("482913"), otp.map { it.value }.toSet())
        assertEquals(setOf(ChipAction.COPY, ChipAction.BEAM_TO_PC), otp.map { it.action }.toSet())
        assertEquals("Copy OTP · 482913", otp.first { it.action == ChipAction.COPY }.label)
        assertTrue(chips.all { it.type == ChipType.OTP })
    }

    @Test
    fun yearsAndPricesAreNotOtps() {
        val chips = parse("Valid till 2026. Price 1850")
        assertTrue(chips.none { it.type == ChipType.OTP })
    }

    @Test
    fun upiIsDetectedButEmailIsNot() {
        val chips = parse("Pay rahul.k@okaxis or mail rahul@gmail.com")
        assertEquals(1, chips.size)
        val upi = chips.single()
        assertEquals(ChipType.UPI, upi.type)
        assertEquals(ChipAction.COPY, upi.action)
        assertEquals("rahul.k@okaxis", upi.value)
    }

    @Test
    fun indianPhoneIsNormalized() {
        val chips = parse("+91 98765 43210")
        assertTrue(chips.all { it.type == ChipType.PHONE })
        val copy = chips.single { it.action == ChipAction.COPY }
        val whatsApp = chips.single { it.action == ChipAction.WHATSAPP }
        assertEquals("9876543210", copy.value)
        assertEquals("919876543210", whatsApp.value)
        assertEquals("WhatsApp · 98765 43210", whatsApp.label)
    }

    @Test
    fun orderCodeNeedsLettersAndDigits() {
        val chips = parse("SUBSCRIBE OD4289371923")
        assertTrue(chips.isNotEmpty())
        assertTrue(chips.all { it.type == ChipType.CODE && it.value == "OD4289371923" })
        assertEquals(setOf(ChipAction.COPY, ChipAction.BEAM_TO_PC), chips.map { it.action }.toSet())
    }

    @Test
    fun urlTrailingPunctuationIsTrimmed() {
        val chips = parse("https://amzn.in/d/abc123).")
        assertTrue(chips.all { it.type == ChipType.URL })
        assertEquals(setOf("https://amzn.in/d/abc123"), chips.map { it.value }.toSet())
        assertEquals(
            listOf(ChipAction.COPY, ChipAction.BEAM_TO_PC, ChipAction.OPEN_ON_LAPTOP),
            chips.map { it.action },
        )
        assertEquals("Copy Link · amzn.in/d/abc123", chips.first { it.action == ChipAction.COPY }.label)
        assertEquals("Open on Laptop · amzn.in/d/abc123", chips.first { it.action == ChipAction.OPEN_ON_LAPTOP }.label)
        assertEquals(1, ChipParser.countItems(chips))
    }

    @Test
    fun capDropsOpenOnLaptopBeforeOtherLinksAndCodesBeforeLinks() {
        // 4 links (12 chips) + 1 code (2 chips): codes go first, then "Open on Laptop" chips.
        val chips = parse("https://a.co/1 https://b.co/2 https://c.co/3 https://d.co/4 OD4289371923")
        assertEquals(ChipParser.MAX_CHIPS, chips.size)
        assertTrue(chips.none { it.type == ChipType.CODE })
        val values = listOf("https://a.co/1", "https://b.co/2", "https://c.co/3", "https://d.co/4")
        // Every link keeps Copy + Beam; the cap only removed Open on Laptop chips.
        values.forEach { url ->
            assertTrue(chips.any { it.value == url && it.action == ChipAction.COPY })
            assertTrue(chips.any { it.value == url && it.action == ChipAction.BEAM_TO_PC })
        }
        assertEquals(4, chips.count { it.action == ChipAction.OPEN_ON_LAPTOP })

        val more = parse("https://a.co/1 https://b.co/2 https://c.co/3 https://d.co/4 https://e.co/5")
        assertEquals(ChipParser.MAX_CHIPS, more.size)
        assertEquals(2, more.count { it.action == ChipAction.OPEN_ON_LAPTOP })
        // Display order keeps each link's chips together.
        assertEquals(listOf(ChipAction.COPY, ChipAction.BEAM_TO_PC, ChipAction.OPEN_ON_LAPTOP), more.take(3).map { it.action })
    }

    @Test
    fun emptyInputGivesFallbackChips() {
        val chips = ChipParser.parse(emptyList())
        assertEquals(
            listOf(ChipAction.BEAM_CLIPBOARD, ChipAction.OPEN_WIFI),
            chips.map { it.action },
        )
        assertEquals(
            listOf("Beam Clipboard to PC", "Open Wi-Fi Panel"),
            chips.map { it.label },
        )
        assertTrue(chips.all { it.type == ChipType.SYSTEM })
        assertTrue(ChipParser.isFallback(chips))
    }

    @Test
    fun otpInsidePhoneNumberIsSkipped() {
        val chips = parse("Call code desk at 98765 43210")
        assertTrue(chips.none { it.type == ChipType.OTP })
        assertTrue(chips.any { it.type == ChipType.PHONE })
    }

    @Test
    fun orderIsOtpUpiPhoneUrlCodeAndCapped() {
        val chips = parse(
            "OD4289371923 https://x.co/a 98765 43210 pay a.b@okicici your OTP is 1234",
        )
        val types = chips.map { it.type }
        assertEquals(types.sortedBy { it.ordinal }, types)
        assertEquals(ChipType.OTP, types.first())
        assertTrue(chips.size <= ChipParser.MAX_CHIPS)
        assertEquals(5, ChipParser.countItems(chips))
        assertFalse(ChipParser.isFallback(chips))
    }

    @Test
    fun ellipsizesLongPreviews() {
        val chips = parse("https://www.example.com/a/very/long/path")
        val label = chips.first { it.action == ChipAction.COPY }.label
        assertTrue(label.endsWith("…"))
        assertFalse(label.contains("https://"))
    }
}
