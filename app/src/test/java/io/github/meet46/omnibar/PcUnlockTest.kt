package io.github.meet46.omnibar

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PcUnlockTest {

    // Shared with the laptop plugin's test (windows\tests\UnlockVerifyTest.cpp).
    private val key = ByteArray(32) { it.toByte() }
    private val ts = 1764000000000L
    private val nonce = "EBESExQVFhcYGRobHB0eHw=="
    private val mac = "P5GlYRXT4fyJT18uUMG4q1yRQ//fSbmroY/GkkJhG4E="

    @Test
    fun signsLikeTheLaptopPlugin() {
        assertEquals("unlock|1764000000000|EBESExQVFhcYGRobHB0eHw==", PcUnlockRules.signedText(ts, nonce))
        assertEquals(mac, PcUnlockRules.sign(key, ts, nonce))
    }

    @Test
    fun anyChangeChangesTheSignature() {
        assertFalse(PcUnlockRules.sign(key, ts + 1, nonce) == mac)
        assertFalse(PcUnlockRules.sign(key, ts, "AAAAAAAAAAAAAAAAAAAAAA==") == mac)
        assertFalse(PcUnlockRules.sign(ByteArray(32) { (it + 1).toByte() }, ts, nonce) == mac)
    }

    @Test
    fun bodyIsTheReceiversUnlockCommand() {
        val json = JSONObject(PcUnlockRules.body(ts, nonce, mac))
        assertEquals("unlock", json.getString("cmd"))
        assertEquals(ts, json.getLong("ts"))
        assertTrue("ts is a JSON number", json.get("ts") is Number)
        assertEquals(nonce, json.getString("nonce"))
        assertEquals(mac, json.getString("mac"))
        assertEquals(4, json.length())
    }

    @Test
    fun theKeyLineFromSetupIsAccepted() {
        assertArrayEquals(key, PcUnlockRules.parseKey("AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8="))
        // Pasted with spaces or a line break around it.
        assertArrayEquals(key, PcUnlockRules.parseKey("  AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8=\n"))
    }

    @Test
    fun anythingElseIsNotAKey() {
        assertNull(PcUnlockRules.parseKey(""))
        assertNull(PcUnlockRules.parseKey("not base64 !!"))
        assertNull(PcUnlockRules.parseKey("AAECAwQFBgcICQoLDA0ODw=="))  // 16 bytes
        assertNull(PcUnlockRules.parseKey("AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8gIQ=="))  // 34 bytes
    }

    @Test
    fun laptopAnswers() {
        assertEquals(PcUnlockOutcome(true, "Laptop unlocked"), PcUnlockRules.outcome(200, """{"ok":true}"""))
        assertEquals(
            PcUnlockOutcome(false, "Unlock failed: the unlock key doesn't match this laptop"),
            PcUnlockRules.outcome(200, """{"ok":false,"error":"Unlock failed: the unlock key doesn't match this laptop"}"""),
        )
        assertEquals(
            PcUnlockOutcome(false, "Laptop isn't locked, or the unlock plugin isn't installed"),
            PcUnlockRules.outcome(200, """{"ok":false,"error":"Laptop isn't locked, or the unlock plugin isn't installed"}"""),
        )
        assertEquals(PcUnlockOutcome(false, "Unlock failed"), PcUnlockRules.outcome(200, """{"ok":false}"""))
    }

    @Test
    fun oldScriptsAndErrors() {
        // Scripts before v4 answer "Unknown command".
        assertEquals(PcUnlockOutcome(false, PcBridgeRules.OLD_SCRIPT), PcUnlockRules.outcome(400, """{"ok":false,"error":"Unknown command"}"""))
        assertEquals(PcUnlockOutcome(false, PcBridgeRules.OLD_SCRIPT), PcUnlockRules.outcome(404, """{"ok":false,"error":"not found"}"""))
        assertEquals(PcUnlockOutcome(false, PcBridgeRules.WRONG_PIN), PcUnlockRules.outcome(401, """{"ok":false,"error":"wrong PIN"}"""))
        assertEquals(PcUnlockOutcome(false, "Unlock failed: bad unlock request"), PcUnlockRules.outcome(400, """{"ok":false,"error":"bad unlock request"}"""))
        assertEquals(PcUnlockOutcome(false, "PC error 500"), PcUnlockRules.outcome(500, "<html>"))
        assertEquals(PcUnlockOutcome(false, "Unlock failed"), PcUnlockRules.outcome(200, "<html>"))
    }

    @Test
    fun lockStateAnswers() {
        assertEquals(true, PcUnlockRules.isLocked("""{"ok":true,"locked":true,"unlock_ready":true}"""))
        // Right after Win+L the plugin isn't listening yet: still locked (the laptop waits for it).
        assertEquals(true, PcUnlockRules.isLocked("""{"ok":true,"locked":true,"unlock_ready":false}"""))
        assertEquals(false, PcUnlockRules.isLocked("""{"ok":true,"locked":false,"unlock_ready":false}"""))
    }

    @Test
    fun anythingElseIsNoLockState() {
        assertNull(PcUnlockRules.isLocked(""))
        assertNull(PcUnlockRules.isLocked("<html>"))
        assertNull(PcUnlockRules.isLocked("""{"ok":false,"error":"wrong PIN"}"""))
        assertNull(PcUnlockRules.isLocked("""{"ok":true}"""))
        assertNull(PcUnlockRules.isLocked("""{"ok":true,"locked":"yes"}"""))
        assertNull(PcUnlockRules.isLocked("""{"locked":true}"""))
    }

    @Test
    fun whichRequestsLeaveTheLaptopLocked() {
        assertTrue(LaptopRequest.LockOrUnlock.locksLaptop)
        assertTrue(LaptopRequest.Run(LaptopCommand.lock).locksLaptop)
        assertFalse(LaptopRequest.Run(LaptopCommand.open("youtube")).locksLaptop)
        assertFalse(LaptopRequest.Pull.locksLaptop)
        assertFalse(LaptopRequest.Beam("hi").locksLaptop)
    }

    @Test
    fun pcUnlockCommand() {
        assertEquals(Command.PcUnlock, CommandRouter.parse("pc unlock"))
        assertEquals(Command.PcUnlock, CommandRouter.parse(" PC  Unlock "))
        assertEquals("Unlock laptop", Command.PcUnlock.preview)
        // The other laptop commands are unchanged.
        assertEquals(Command.Laptop(LaptopCommand.lock), CommandRouter.parse("pc lock"))
        assertEquals(Command.Text("pc unlocked"), CommandRouter.parse("pc unlocked"))
    }
}
