package io.github.meet46.omnibar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TypedLinkDetectorTest {

    private fun assertLink(input: String, url: String) = assertEquals(input, url, TypedLinkDetector.detect(input))
    private fun assertNotLink(input: String) = assertNull(input, TypedLinkDetector.detect(input))

    @Test
    fun domainsGetHttps() {
        assertLink("youtube.com", "https://youtube.com")
        assertLink("  youtube.com ", "https://youtube.com")
        assertLink("amzn.in/d/x", "https://amzn.in/d/x")
        assertLink("notion.so/page", "https://notion.so/page")
        assertLink("en.wikipedia.org/wiki/URL", "https://en.wikipedia.org/wiki/URL")
        assertLink("character.ai", "https://character.ai")
        assertLink("github.io", "https://github.io")
        assertLink("9gag.com", "https://9gag.com")
        assertLink("my-site.co.uk", "https://my-site.co.uk")
    }

    @Test
    fun wwwLinks() {
        assertLink("www.google.com", "https://www.google.com")
        assertLink("www.example", "https://www.example")
        assertLink("WWW.Example.COM/Path", "https://www.example.com/Path")
    }

    @Test
    fun schemeLinksKeepTheirScheme() {
        assertLink("https://amzn.in/d/abc", "https://amzn.in/d/abc")
        assertLink("http://example.com", "http://example.com")
        assertLink("HTTPS://Example.com/A", "https://example.com/A")
        // Any host once the scheme says it's a link.
        assertLink("http://localhost:3000", "http://localhost:3000")
        assertLink("http://192.168.1.5:8080/x", "http://192.168.1.5:8080/x")
        assertLink("https://medium.com/@someone/post", "https://medium.com/@someone/post")
    }

    @Test
    fun portsQueriesAndFragments() {
        assertLink("example.com:8080/x", "https://example.com:8080/x")
        assertLink("youtube.com/watch?v=AbC_123", "https://youtube.com/watch?v=AbC_123")
        assertLink("example.com?q=1", "https://example.com?q=1")
        assertLink("example.com#Top", "https://example.com#Top")
        assertLink("example.com/", "https://example.com/")
        assertLink("example.com/r?u=https://x.com/a", "https://example.com/r?u=https://x.com/a")
        assertNotLink("example.com:0")
        assertNotLink("example.com:70000")
        assertNotLink("example.com:")
        assertNotLink("example.com:80:80")
    }

    @Test
    fun hostCaseIsLoweredPathCaseKept() {
        assertLink("YouTube.com/Shorts/AbC", "https://youtube.com/Shorts/AbC")
    }

    @Test
    fun mathAndNumbersAreNotLinks() {
        listOf("1.5", "1850 + 18%", "2.5*4", "3.14", "1.5k", "v1.2.3", "192.168.1.5", "10.0.0.1:80").forEach(::assertNotLink)
    }

    @Test
    fun emailsAreNotLinks() {
        listOf("a@b.com", "rahul.k@okaxis", "me@example.co.in", "https://user@example.com", "http://u:p@example.com").forEach(::assertNotLink)
    }

    @Test
    fun wordsSentencesAndAbbreviationsAreNotLinks() {
        listOf(
            "hello", "pc", "e.g.", "e.g", "i.e.", "a.m.", "U.S.", "see youtube.com", "youtube .com",
            "youtube.com.", ".com", "youtube.", "-a.com", "a-.com", "a..com", "youtube.c", "x.toolongtoplausiblybeatldname",
        ).forEach(::assertNotLink)
    }

    @Test
    fun fileNamesAreNotLinks() {
        listOf(
            "photo.jpg", "notes.txt", "app.apk", "IMG_2041.JPG", "report.pdf", "song.flac", "archive.zip",
            "README.md", "main.py", "Main.kt", "index.html", "data.json", "video.mov", "Setup.exe",
        ).forEach(::assertNotLink)
        // A path, a port or "www." makes it a site.
        assertLink("example.com/photo.jpg", "https://example.com/photo.jpg")
        assertLink("files.zip/download", "https://files.zip/download")
        assertLink("https://notes.txt", "https://notes.txt")
    }

    @Test
    fun otherSchemesAreNotLinks() {
        listOf("ftp://example.com", "javascript://x.com", "intent://x.com", "file:///sdcard/a.txt", "https://", "https:///path", "http://.com")
            .forEach(::assertNotLink)
    }

    @Test
    fun keyboardAutoSpacesAreDropped() {
        // Gboard's "auto-space after punctuation", as typed on the phone.
        assertLink("youtube. com", "https://youtube.com")
        assertLink("amzn. in/d/abc", "https://amzn.in/d/abc")
        assertLink("https://amzn. in/d/abc", "https://amzn.in/d/abc")
        assertLink("en. wikipedia.org/wiki/URL", "https://en.wikipedia.org/wiki/URL")
        assertLink("en. wikipedia. org/wiki/URL", "https://en.wikipedia.org/wiki/URL")
        assertLink("youtube. com/watch? v=x, y! z", "https://youtube.com/watch?v=x,y!z")
        assertLink("notion. so/page", "https://notion.so/page")
        assertLink("www. example. zz", "https://www.example.zz")
        assertLink("YouTube. com ", "https://youtube.com")
    }

    @Test
    fun sentencesWithAutoSpacesStayText() {
        listOf(
            "Hello. World", "Mr. Bean", "e.g. youtube", "Done. Thanks", "Hi. How are you", "see youtube. com",
            "youtube.  com", "youtube .com", "youtube.\tcom", "1. 5", "photo. jpg", "a@b. com", "pc. lock",
        ).forEach(::assertNotLink)
    }

    @Test
    fun unicodeHostsNeedTheScheme() {
        assertNotLink("münchen.de")
        assertLink("https://münchen.de", "https://münchen.de")
    }
}
