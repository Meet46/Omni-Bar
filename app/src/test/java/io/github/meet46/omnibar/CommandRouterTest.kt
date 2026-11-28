package io.github.meet46.omnibar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandRouterTest {

    @Test
    fun whatsAppPrependsCountryCodeAndFormatsPreview() {
        val command = CommandRouter.parse("WA 98765-43210")
        assertEquals(Command.WhatsApp("919876543210"), command)
        assertEquals("WhatsApp → +91 98765 43210", command.preview)
        assertEquals(Command.WhatsApp("919876543210"), CommandRouter.parse("wa +91 98765 43210"))
    }

    @Test
    fun whatsAppNeedsTenDigits() {
        assertEquals(Command.Invalid(CommandRouter.NEED_NUMBER), CommandRouter.parse("wa 12345"))
        assertEquals(Command.Invalid(CommandRouter.NEED_NUMBER), CommandRouter.parse("wa"))
    }

    @Test
    fun beamKeepsCasingAndTruncatesPreview() {
        val command = CommandRouter.parse("beam Hello World from my phone, a long line")
        assertEquals(Command.Beam("Hello World from my phone, a long line"), command)
        // First 30 characters: "Hello World from my phone, a l".
        assertEquals("Beam to PC → Hello World from my phone, a l…", command.preview)
        assertEquals(Command.BeamClipboard, CommandRouter.parse(" PC "))
    }

    @Test
    fun pullAndFromPc() {
        assertEquals(Command.PullFromPc, CommandRouter.parse("pull"))
        assertEquals(Command.PullFromPc, CommandRouter.parse(" Pull "))
        assertEquals(Command.PullFromPc, CommandRouter.parse("from pc"))
        assertEquals(Command.PullFromPc, CommandRouter.parse("From  PC"))
        assertEquals("Get laptop clipboard", Command.PullFromPc.preview)
    }

    @Test
    fun pcLock() {
        assertEquals(Command.Laptop(LaptopCommand("lock", "")), CommandRouter.parse("pc lock"))
        assertEquals(Command.Laptop(LaptopCommand.lock), CommandRouter.parse("PC Lock"))
        assertEquals("Lock laptop", CommandRouter.parse("pc lock").preview)
    }

    @Test
    fun pcOpenKeepsTargetCasing() {
        assertEquals(Command.Laptop(LaptopCommand("open", "youtube")), CommandRouter.parse("pc open youtube"))
        assertEquals("Open on laptop · youtube", CommandRouter.parse("pc open youtube").preview)
        assertEquals(
            Command.Laptop(LaptopCommand.open("https://Example.com/A")),
            CommandRouter.parse("pc open https://Example.com/A"),
        )
    }

    @Test
    fun pcOpenWithoutTargetIsAWarning() {
        assertEquals(Command.Invalid(CommandRouter.OPEN_HELP), CommandRouter.parse("pc open"))
        assertEquals(Command.Invalid(CommandRouter.OPEN_HELP), CommandRouter.parse("pc open   "))
        assertEquals("Open what? e.g. youtube", CommandRouter.parse("pc open").preview)
    }

    @Test
    fun pcSearchAndQuestionMark() {
        assertEquals(Command.Laptop(LaptopCommand("search", "x")), CommandRouter.parse("pc search x"))
        assertEquals(
            Command.Laptop(LaptopCommand.search("Paneer Recipe")),
            CommandRouter.parse("pc ? Paneer Recipe"),
        )
        assertEquals("Search on laptop · paneer recipe", CommandRouter.parse("pc search paneer recipe").preview)
        assertEquals(Command.Invalid(CommandRouter.SEARCH_HELP), CommandRouter.parse("pc search"))
        // "? x" without "pc" is still the phone's Google search.
        assertEquals(Command.Search("x"), CommandRouter.parse("? x"))
    }

    @Test
    fun plainPcStillBeamsTheClipboard() {
        assertEquals(Command.BeamClipboard, CommandRouter.parse("pc"))
        assertEquals("Beam clipboard to PC", CommandRouter.parse("pc").preview)
        // Other "pc …" text isn't a laptop command.
        assertEquals(Command.Text("pc hello"), CommandRouter.parse("pc hello"))
        assertEquals(Command.Beam("pc lock"), CommandRouter.parse("beam pc lock"))
    }

    @Test
    fun settingsKeywords() {
        assertEquals(Command.OpenSettings(SettingsPanel.Internet), CommandRouter.parse("wifi"))
        assertEquals(Command.OpenSettings(SettingsPanel.Internet), CommandRouter.parse("net"))
        assertEquals(Command.OpenSettings(SettingsPanel.Bluetooth), CommandRouter.parse("bt"))
        assertEquals(Command.OpenSettings(SettingsPanel.Hotspot), CommandRouter.parse("hotspot"))
        assertEquals(Command.OpenSettings(SettingsPanel.Battery), CommandRouter.parse("battery"))
    }

    @Test
    fun timerAcceptsWholeMinutesInRange() {
        assertEquals(Command.Timer(5), CommandRouter.parse("timer 5"))
        assertEquals("Timer · 5 min", Command.Timer(5).preview)
        assertEquals(Command.Timer(1440), CommandRouter.parse("timer 1440"))
        listOf("timer", "timer 0", "timer 1441", "timer 2.5", "timer abc").forEach {
            assertEquals(it, Command.Invalid(CommandRouter.TIMER_HELP), CommandRouter.parse(it))
        }
    }

    @Test
    fun search() {
        assertEquals(Command.Search("kotlin coroutines"), CommandRouter.parse("? kotlin coroutines"))
        assertEquals(Command.Search("Weather Pune"), CommandRouter.parse("g Weather Pune"))
        assertEquals("Search Google · Weather Pune", Command.Search("Weather Pune").preview)
    }

    @Test
    fun fallsBackToMathThenText() {
        val math = CommandRouter.parse("1850 + 18%")
        assertTrue(math is Command.Math)
        assertEquals("= 2,183.00", math.preview)
        assertEquals("2183", (math as Command.Math).clipboardValue)
        assertTrue(CommandRouter.parse("5 /") is Command.MathError)
        assertEquals(Command.Text("482913"), CommandRouter.parse("482913"))
        assertEquals(Command.Text("hello there"), CommandRouter.parse("  hello there "))
        assertEquals(Command.Empty, CommandRouter.parse("   "))
    }

    @Test
    fun typedLinksOpen() {
        assertEquals(Command.OpenLink("https://youtube.com"), CommandRouter.parse("youtube.com"))
        assertEquals(Command.OpenLink("https://en.wikipedia.org/wiki/URL"), CommandRouter.parse("en.wikipedia.org/wiki/URL"))
        assertEquals(Command.OpenLink("https://amzn.in/d/abc"), CommandRouter.parse(" https://amzn.in/d/abc "))
        assertEquals(Command.OpenLink("https://wa.me/919876543210"), CommandRouter.parse("wa.me/919876543210"))
        // As typed with the phone keyboard's auto-space after punctuation.
        assertEquals(Command.OpenLink("https://youtube.com"), CommandRouter.parse("youtube. com"))
        assertEquals(Command.Text("Hello. World"), CommandRouter.parse("Hello. World"))
        assertEquals("Open link · Enter", CommandRouter.parse("youtube.com").preview)
    }

    @Test
    fun commandsAndMathComeBeforeLinks() {
        assertEquals(Command.WhatsApp("919876543210"), CommandRouter.parse("wa 9876543210"))
        assertEquals(Command.Beam("youtube.com"), CommandRouter.parse("beam youtube.com"))
        assertEquals(Command.PullFromPc, CommandRouter.parse("pull"))
        assertEquals(Command.Laptop(LaptopCommand.open("youtube.com")), CommandRouter.parse("pc open youtube.com"))
        assertEquals(Command.Laptop(LaptopCommand.search("x.com")), CommandRouter.parse("pc search x.com"))
        assertEquals(Command.OpenSettings(SettingsPanel.Internet), CommandRouter.parse("wifi"))
        assertEquals(Command.Timer(5), CommandRouter.parse("timer 5"))
        assertEquals(Command.Search("youtube.com"), CommandRouter.parse("g youtube.com"))
        assertEquals(Command.Search("youtube.com"), CommandRouter.parse("? youtube.com"))
        assertTrue(CommandRouter.parse("2.5*4") is Command.Math)
        assertTrue(CommandRouter.parse("1850 + 18%") is Command.Math)
        assertTrue(CommandRouter.parse("1.5 +") is Command.MathError)
    }

    @Test
    fun ghostCommand() {
        assertEquals(Command.Ghost, CommandRouter.parse("ghost"))
        assertEquals(Command.Ghost, CommandRouter.parse(" Ghost "))
        assertEquals("Ghost Keyboard · type from laptop", Command.Ghost.preview)
        assertEquals(Command.Text("ghost writer"), CommandRouter.parse("ghost writer"))
        assertEquals(Command.OpenLink("https://ghost.org"), CommandRouter.parse("ghost.org"))
        assertEquals(Command.Beam("ghost"), CommandRouter.parse("beam ghost"))
    }

    @Test
    fun notLinksStayText() {
        listOf("1.5", "a@b.com", "hello", "e.g.", "photo.jpg", "notes.txt", "app.apk", "see youtube.com").forEach {
            assertEquals(it, Command.Text(it), CommandRouter.parse(it))
        }
    }
}
