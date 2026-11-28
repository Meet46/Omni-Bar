package io.github.meet46.omnibar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class GhostKeyboardTest {

    // ---- Prefix: the text box's own text, kept in front of the laptop's text ----

    /** WhatsApp's empty chat box, exactly as the phone reported it (uiautomator dump + our log). */
    private val whatsAppEmpty = GhostBox(
        text = "Message",
        hint = null,
        showingHint = false,
        description = null,
        selectionStart = -1,
        selectionEnd = -1,
        packageName = "com.whatsapp",
        viewId = "com.whatsapp:id/entry",
    )

    @Test
    fun whatsAppsEmptyBoxIsAPlaceholder() {
        assertEquals("", GhostText.prefix(whatsAppEmpty))
        assertEquals("How are you", GhostText.full(GhostText.prefix(whatsAppEmpty), "How are you"))
        // Older WhatsApp label, WhatsApp Business, and a version that reports a cursor at 0.
        assertEquals("", GhostText.prefix(whatsAppEmpty.copy(text = "Type a message")))
        assertEquals("", GhostText.prefix(whatsAppEmpty.copy(packageName = "com.whatsapp.w4b", viewId = "com.whatsapp.w4b:id/entry")))
        assertEquals("", GhostText.prefix(whatsAppEmpty.copy(selectionStart = 0, selectionEnd = 0)))
        // Another language (unknown label): no cursor reported, so still a placeholder.
        assertEquals("", GhostText.prefix(whatsAppEmpty.copy(text = "Mensaje")))
    }

    @Test
    fun aRealDraftIsKept() {
        val draft = GhostBox(text = "Hi ", hint = "Message", selectionStart = 3, selectionEnd = 3, packageName = "com.instagram.android")
        assertEquals("Hi ", GhostText.prefix(draft))
        assertEquals("Hi there", GhostText.full(GhostText.prefix(draft), "there"))
        // A WhatsApp draft (with a cursor) is kept too, even one that starts with "Message".
        assertEquals("Message me later", GhostText.prefix(whatsAppEmpty.copy(text = "Message me later", selectionStart = 16, selectionEnd = 16)))
    }

    @Test
    fun aNormalHintBoxIsAPlaceholder() {
        // Standard Android: an empty box reports its hint as the text, with the flag.
        assertEquals("", GhostText.prefix(GhostBox(text = "Search", hint = "Search", showingHint = true, selectionStart = 0, selectionEnd = 0)))
        // The hint as the text without the flag.
        assertEquals("", GhostText.prefix(GhostBox(text = "Search", hint = "Search", selectionStart = 0, selectionEnd = 0)))
        // The placeholder as the content description.
        assertEquals("", GhostText.prefix(GhostBox(text = "Reply", description = "Reply", selectionStart = 0, selectionEnd = 0)))
        // Nothing in the box.
        assertEquals("", GhostText.prefix(GhostBox(text = null, hint = "Message")))
        assertEquals("", GhostText.prefix(GhostBox(text = "", selectionStart = 0, selectionEnd = 0)))
    }

    @Test
    fun unsureMeansNoPrefix() {
        // Text but no cursor reported, from any app: prefer an empty prefix over a placeholder.
        assertEquals("", GhostText.prefix(GhostBox(text = "Write a comment", packageName = "com.example.app")))
    }

    // ---- Password boxes: never typed into ----

    @Test
    fun passwordBoxesAreNeverATarget() {
        assertEquals(GhostFocus.Password, GhostText.focusOf(editable = true, password = true))
        assertEquals(GhostFocus.TextBox, GhostText.focusOf(editable = true, password = false))
        assertEquals(GhostFocus.None, GhostText.focusOf(editable = false, password = false))
        assertEquals(GhostFocus.None, GhostText.focusOf(editable = false, password = true))
    }

    @Test
    fun ghostCommandSaysWhyItCantStart() {
        assertEquals("Ghost Keyboard is off for password boxes", GhostKeyboard.unavailableMessage(passwordFocused = true))
        assertEquals("Tap a text box in the app first, then open the bar", GhostKeyboard.unavailableMessage(passwordFocused = false))
    }

    @Test
    fun fullTextIsPrefixThenLaptopText() {
        assertEquals("Hi ₹50 😀", GhostText.full("Hi ", "₹50 😀"))
        // Backspace on the laptop: the full text shrinks, the prefix stays.
        assertEquals("Hi ", GhostText.full("Hi ", ""))
    }

    // ---- Latest wins: never queue stale updates ----

    @Test
    fun mailboxCoalescesToTheLatest() {
        val box = GhostMailbox()
        assertTrue("first update schedules a write", box.offer(GhostUpdate(1, "h")))
        assertFalse("a write is already scheduled", box.offer(GhostUpdate(2, "he")))
        assertFalse(box.offer(GhostUpdate(3, "hel")))
        assertEquals(GhostUpdate(3, "hel"), box.take())
        assertNull(box.take())
    }

    @Test
    fun mailboxDropsOlderUpdates() {
        val box = GhostMailbox()
        box.offer(GhostUpdate(5, "new"))
        assertEquals(GhostUpdate(5, "new"), box.take())
        assertFalse(box.offer(GhostUpdate(4, "old")))
        assertFalse(box.offer(GhostUpdate(5, "same seq")))
        assertNull(box.take())
        assertTrue(box.offer(GhostUpdate(6, "newer")))
    }

    @Test
    fun putBackNeverReplacesANewerUpdate() {
        val box = GhostMailbox()
        box.offer(GhostUpdate(1, "a"))
        val waiting = box.take()!!
        box.offer(GhostUpdate(2, "ab"))
        box.putBack(waiting)
        assertEquals(GhostUpdate(2, "ab"), box.take())

        box.offer(GhostUpdate(3, "abc"))
        val held = box.take()!!
        box.putBack(held)
        assertEquals(held, box.take())
    }

    // ---- Replies ----

    @Test
    fun pollReplyIsParsed() {
        assertEquals(
            GhostPoll(seq = 3, text = "₹ 50 😀\nline", done = false),
            GhostRules.parsePoll("""{"ok": true, "seq": 3, "text": "₹ 50 😀\nline", "done": false}"""),
        )
        assertEquals(GhostPoll(seq = 7, text = "", done = true), GhostRules.parsePoll("""{"ok":true,"seq":7,"text":"","done":true}"""))
    }

    @Test
    fun pollReplyCarriesEnter() {
        assertEquals(
            GhostPoll(seq = 4, text = "Hello", done = false, send = 1, sendText = "Hello"),
            GhostRules.parsePoll("""{"ok":true,"seq":4,"text":"Hello","done":false,"send":1,"send_text":"Hello"}"""),
        )
        // Script v3.0 has no send fields: no Enter.
        val old = GhostRules.parsePoll("""{"ok":true,"seq":2,"text":"Hi","done":false}""")
        assertEquals(0, old.send)
        assertEquals("", old.sendText)
    }

    // ---- Send: which control is the app's Send button ----

    private fun control(id: String?, label: String?, x: Int = 1000, y: Int = 1300, visible: Boolean = true, enabled: Boolean = true) =
        GhostControl(viewId = id, label = label, clickable = true, enabled = enabled, visible = visible, centerX = x, centerY = y)

    @Test
    fun whatsAppsSendButtonIsFound() {
        // As in WhatsApp's chat: emoji, the box, attach, and Send (com.whatsapp:id/send, "Send").
        val controls = listOf(
            control("com.whatsapp:id/emoji_picker_btn", "Emoji, GIFs and stickers", x = 60),
            control("com.whatsapp:id/input_attach_button", "Attach", x = 760),
            control("com.whatsapp:id/send", "Send", x = 1010),
        )
        assertEquals(2, GhostSend.pick(controls, boxX = 400, boxY = 1295, maxRowDistance = 480))
    }

    @Test
    fun sendLabelsAndIdsMatch() {
        listOf(
            control(null, "Send"),
            control(null, "Send message"),
            control(null, "Send prompt"),
            control(null, "Send SMS"),
            control(null, "Send end-to-end encrypted message"),
            control("org.telegram.messenger:id/send_button", null),
            control("com.example:id/sendButton", null),
            control("com.example:id/btnSend", null),
            control(null, "SEND"),
        ).forEach { assertTrue("$it", GhostSend.isSendControl(it)) }
    }

    @Test
    fun riskyOrOtherControlsAreNeverPressed() {
        listOf(
            control("com.whatsapp:id/voice_note_btn", "Voice message"),
            control(null, "Send voice message"),
            control(null, "Send money"),
            control(null, "Send payment"),
            control(null, "Send photo"),
            control(null, "Send stickers"),
            control(null, "Send to"),
            control(null, "Send post"),
            control(null, "Share"),
            control(null, "Resend code"),
            control(null, "Sending…"),
            control("com.example:id/send_money_button", "Pay"),
            control("com.whatsapp:id/input_attach_button", "Attach"),
            control("com.whatsapp:id/send", "Send", visible = false),
            control("com.whatsapp:id/send", "Send", enabled = false),
        ).forEach { assertFalse("$it", GhostSend.isSendControl(it)) }
    }

    @Test
    fun sendMustBeOnTheBoxsRowAndTheNearestWins() {
        val far = control(null, "Send", x = 540, y = 200)
        val near = control(null, "Send", x = 1000, y = 1310)
        val nearer = control(null, "Send", x = 900, y = 1300)
        assertEquals(-1, GhostSend.pick(listOf(far), boxX = 400, boxY = 1300, maxRowDistance = 480))
        assertEquals(2, GhostSend.pick(listOf(far, near, nearer), boxX = 400, boxY = 1300, maxRowDistance = 480))
    }

    @Test
    fun sendingIsOffInPaymentApps() {
        assertFalse(GhostSend.allowedIn("com.google.android.apps.nbu.paisa.user"))
        assertFalse(GhostSend.allowedIn("com.phonepe.app"))
        assertFalse(GhostSend.allowedIn("net.one97.paytm"))
        assertTrue(GhostSend.allowedIn("com.whatsapp"))
        assertTrue(GhostSend.allowedIn("com.android.chrome"))
    }

    @Test
    fun badPollRepliesAreErrors() {
        listOf("""{"ok": false}""", """{"ok": true, "text": "x"}""", "not json", "").forEach { body ->
            try {
                GhostRules.parsePoll(body)
                fail("expected an error for [$body]")
            } catch (e: BeamException) {
                assertEquals(BeamFailure.Server, e.failure)
            }
        }
    }

    @Test
    fun startReplyIsParsed() {
        assertEquals(4, GhostRules.parseStart("""{"ok": true, "session": 4}"""))
        try {
            GhostRules.parseStart("""{"ok": true}""")
            fail("expected an error")
        } catch (e: BeamException) {
            assertEquals(BeamFailure.Server, e.failure)
        }
    }

    // ---- Versions: Ghost needs script v3 and Tkinter ----

    @Test
    fun oldScriptAsksForAnUpdate() {
        val e = GhostRules.failureForCode(404, "not found")
        assertEquals("Update the laptop script (Copy Script again)", e.message)
        assertTrue(e.failure.soft)
    }

    @Test
    fun missingTkinterSaysHowToFixIt() {
        val e = GhostRules.failureForCode(501, "Ghost Keyboard needs Tkinter on the laptop")
        assertEquals("Laptop needs Tkinter: reinstall Python from python.org with tcl/tk", e.message)
        assertTrue(e.failure.soft)
    }

    @Test
    fun otherCodesAsForEveryLaptopCall() {
        assertEquals(BeamFailure.WrongPin, GhostRules.failureForCode(401).failure)
        assertEquals("Bad poll", GhostRules.failureForCode(400, "bad poll").message)
        assertEquals(BeamFailure.Server, GhostRules.failureForCode(500).failure)
        assertEquals("not found", GhostRules.errorText("""{"ok": false, "error": "not found"}"""))
        assertNull(GhostRules.errorText("<html>"))
    }

    @Test
    fun existingFeaturesTreatV2AndUpAsFine() {
        assertEquals(3, PcBridgeRules.scriptVersion("OmniReceiver/3.0 Python/3.12.1"))
        assertTrue(LaptopInfo("pc", PcBridgeRules.scriptVersion("OmniReceiver/3.0 Python/3.12.1")).supportsPull)
        assertTrue(LaptopInfo("pc", PcBridgeRules.scriptVersion("OmniReceiver/2.0 Python/3.12.1")).supportsPull)
    }

    // ---- Chip ----

    private val scanned = ChipParser.parse(listOf("OTP is 482913"))

    @Test
    fun chipComesFirstWhenATextBoxIsFocused() {
        val chips = GhostKeyboard.withChip(scanned, hasTarget = true, running = false)
        assertEquals(GhostKeyboard.CHIP_ID, chips.first().id)
        assertEquals("Ghost Keyboard", chips.first().label)
        assertEquals(ChipAction.GHOST_KEYBOARD, chips.first().action)
        assertEquals(scanned, chips.drop(1))
    }

    @Test
    fun chipStopsARunningSession() {
        val chips = GhostKeyboard.withChip(scanned, hasTarget = false, running = true)
        assertEquals("Stop Ghost Keyboard", chips.first().label)
        assertEquals(1, chips.count { it.id == GhostKeyboard.CHIP_ID })
    }

    @Test
    fun noChipWithoutATextBox() {
        assertEquals(scanned, GhostKeyboard.withChip(scanned, hasTarget = false, running = false))
    }

    @Test
    fun chipKeepsTheRowWithinItsLimitAndOneOfItself() {
        val many = (1..ChipParser.MAX_CHIPS).map { ScrapedChip("c$it", "C$it", "v$it", ChipType.CODE, ChipAction.COPY) }
        val once = GhostKeyboard.withChip(many, hasTarget = true, running = false)
        val twice = GhostKeyboard.withChip(once, hasTarget = true, running = false)
        assertEquals(ChipParser.MAX_CHIPS, twice.size)
        assertEquals(1, twice.count { it.id == GhostKeyboard.CHIP_ID })
    }

    @Test
    fun chipDoesNotCountAsAFoundItemOrHideTheFallbackCaption() {
        val fallback = GhostKeyboard.withChip(ChipParser.fallbackChips(), hasTarget = true, running = false)
        assertTrue(ChipParser.isFallback(fallback))
        assertEquals(0, ChipParser.countItems(fallback))
        assertEquals(1, ChipParser.countItems(GhostKeyboard.withChip(scanned, hasTarget = true, running = false)))
    }
}
