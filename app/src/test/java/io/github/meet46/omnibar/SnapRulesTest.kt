package io.github.meet46.omnibar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class SnapRulesTest {

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    @Test
    fun picturesAreRecognisedByTheirBytes() {
        assertEquals(SnapRules.PNG, SnapRules.mimeOf(bytes(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0)))
        assertEquals(SnapRules.JPEG, SnapRules.mimeOf(bytes(0xFF, 0xD8, 0xFF, 0xE0, 0)))
        assertNull(SnapRules.mimeOf("GIF89a".toByteArray()))
        assertNull(SnapRules.mimeOf("<html>".toByteArray()))
        assertNull(SnapRules.mimeOf(ByteArray(0)))
        assertNull(SnapRules.mimeOf(bytes(0x89, 0x50)))
    }

    @Test
    fun fromPcTellsAPictureFromText() {
        assertTrue(SnapRules.isPictureType("image/png"))
        assertTrue(SnapRules.isPictureType("IMAGE/JPEG"))
        assertFalse(SnapRules.isPictureType("application/json; charset=utf-8"))
        assertFalse(SnapRules.isPictureType(null))
    }

    @Test
    fun bigPhotosShrinkToTheLongestSide() {
        assertEquals(2560 to 1920, SnapRules.targetSize(4000, 3000))
        assertEquals(1440 to 2560, SnapRules.targetSize(3000, 5333))
        // Already small enough (a phone screenshot), and never enlarged.
        assertEquals(1084 to 2412, SnapRules.targetSize(1084, 2412))
        assertEquals(800 to 600, SnapRules.targetSize(800, 600))
        assertEquals(2560 to 1, SnapRules.targetSize(10000, 2))
    }

    @Test
    fun screenshotsGoAsTheyAre() {
        assertTrue(SnapRules.keepAsIs(SnapRules.PNG, 1080, 2400, 900_000))
        // A photo is always re-encoded (rotation, size).
        assertFalse(SnapRules.keepAsIs(SnapRules.JPEG, 1080, 2400, 900_000))
        // Too big a PNG, or an unknown size, is re-encoded.
        assertFalse(SnapRules.keepAsIs(SnapRules.PNG, 4000, 3000, 900_000))
        assertFalse(SnapRules.keepAsIs(SnapRules.PNG, 1080, 2400, 9_000_000))
        assertFalse(SnapRules.keepAsIs(SnapRules.PNG, 1080, 2400, -1))
        assertFalse(SnapRules.keepAsIs(null, 1080, 2400, 900_000))
    }

    @Test
    fun savedPicturesAreNamedByTime() {
        val time = Calendar.getInstance(TimeZone.getDefault()).apply { set(2026, Calendar.NOVEMBER, 24, 13, 14, 56) }.time
        assertEquals("Omni-Bar 2026-11-24 13.14.56.png", SnapRules.fileName(SnapRules.PNG, time))
        assertEquals("Omni-Bar 2026-11-24 13.14.56.jpg", SnapRules.fileName(SnapRules.JPEG, time))
    }

    @Test
    fun snapCommand() {
        assertEquals(Command.Snap, CommandRouter.parse("snap"))
        assertEquals(Command.Snap, CommandRouter.parse(" Snap "))
        assertEquals(Command.Snap, CommandRouter.parse("pc  snap"))
        assertEquals(Command.Text("snapshot"), CommandRouter.parse("snapshot"))
        // The other pc commands are unchanged.
        assertEquals(Command.PcUnlock, CommandRouter.parse("pc unlock"))
        assertEquals(Command.BeamClipboard, CommandRouter.parse("pc"))
    }

    @Test
    fun aPictureOverTheLimitSaysSo() {
        val tooBig = PcBridgeRules.failureForCode(413, "That picture is over 30 MB")
        assertEquals(BeamFailure.Rejected, tooBig.failure)
        assertEquals("That picture is over 30 MB", tooBig.message)
        assertEquals("PC error 413", PcBridgeRules.failureForCode(413).message)
        // An old script has no /clip/image.
        assertEquals(PcBridgeRules.OLD_SCRIPT, PcBridgeRules.failureForCode(404, "not found").message)
    }
}
