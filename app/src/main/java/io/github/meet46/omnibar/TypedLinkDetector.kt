package io.github.meet46.omnibar

/**
 * Typed links: is the bar's input a web address ("youtube.com", "en.wikipedia.org/wiki/URL",
 * "https://amzn.in/d/abc")? Pure Kotlin (no Android calls), so it's covered by JVM tests.
 *
 * [CommandRouter.parse] asks only after every command (wa, beam, pull, pc …, wifi, timer,
 * ?/g) and math have had their turn, so those keep working exactly as before.
 */
object TypedLinkDetector {

    private const val MAX_LABEL = 63
    private const val MIN_TLD = 2
    private const val MAX_TLD = 24
    private const val MAX_PORT = 65535

    /**
     * File names that look like a domain ("photo.jpg", "notes.txt", "app.apk"): never a link
     * unless a path or "https://" says so. Real TLDs that people visit stay out (.ai, .so,
     * .io, .sh, .me …); .zip, .mov, .md and .py are real but rarely visited, and far more
     * often typed as file names.
     */
    private val FILE_EXTENSIONS = setOf(
        // Images
        "jpg", "jpeg", "png", "gif", "webp", "heic", "heif", "bmp", "svg", "tif", "tiff", "ico", "raw", "psd",
        // Documents
        "txt", "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "csv", "odt", "ods", "odp", "rtf", "md",
        "epub", "mobi", "vcf", "ics", "eml", "log",
        // Archives and installers
        "zip", "rar", "tar", "gz", "tgz", "xz", "iso", "dmg", "apk", "aab", "xapk", "apks", "ipa", "exe",
        "msi", "bat", "dll", "bin", "jar", "deb", "rpm", "torrent",
        // Audio and video
        "wav", "flac", "aac", "ogg", "opus", "mkv", "avi", "mov", "wmv", "webm", "flv", "mpeg", "mpg",
        // Code and data
        "kt", "kts", "java", "js", "ts", "jsx", "tsx", "py", "rb", "go", "cs", "cpp", "hpp", "php", "swift",
        "dart", "vue", "html", "htm", "css", "json", "xml", "yaml", "yml", "toml", "ini", "cfg", "conf",
        "sql", "db", "sqlite", "gradle", "lock", "bak", "tmp", "ttf", "otf", "woff",
    )

    /**
     * Punctuation a keyboard may put a space after by itself (Gboard's "auto-space after
     * punctuation" turns "youtube.com" into "youtube. com" and "watch?v=x" into "watch? v=x").
     */
    private const val AUTO_SPACED = ".?,!;:"

    /**
     * Endings common enough that "name. com" is surely a link typed with an auto-spacing
     * keyboard, not a sentence ("Hello. World", "Mr. Bean" stay text).
     */
    private val COMMON_TLDS = setOf(
        "com", "in", "org", "net", "co", "io", "ai", "so", "me", "app", "dev", "gov", "edu", "info", "biz",
        "tv", "us", "uk", "ca", "au", "nz", "de", "fr", "es", "it", "nl", "eu", "jp", "kr", "cn", "sg", "ae",
        "pk", "bd", "lk", "np", "ly", "gg", "fm", "to", "xyz", "site", "online", "store", "shop", "tech",
        "page", "link", "live", "blog", "news", "cloud", "today", "ac", "int",
    )

    /**
     * The link to open for [input], or null if it isn't one:
     * - `http://…` / `https://…` with a host (any host: "http://192.168.1.5:8080" too);
     * - `www.…`, or `domain.tld` with an optional `:port` and path, where the TLD is 2–24
     *   letters ("youtube.com", "amzn.in/d/x", "notion.so/page"); "https://" is added.
     *
     * Not links: sentences (spaces), numbers ("1.5", "2.5*4"), emails ("a@b.com"), single
     * words, "e.g.", and file names ("photo.jpg") without a path. The scheme and host come
     * back in lower case (apps match links by exact host); the path keeps its case.
     *
     * The only spaces allowed are the ones a keyboard adds by itself: one space right after
     * `. ? , ! ; :` ("youtube. com", "amzn. in/d/x", "watch? v=x"). They're dropped, and the
     * result must then be clearly a link: a scheme, "www.", a path, or a common ending
     * ([COMMON_TLDS]), so "Hello. World" stays text.
     */
    fun detect(input: String): String? {
        val text = input.trim()
        if (text.isEmpty()) return null
        if (text.none { it.isWhitespace() }) return detectUnspaced(text)

        val joined = withoutAutoSpaces(text) ?: return null
        val url = detectUnspaced(joined) ?: return null
        val schemeless = url.substringAfter("://")
        val authority = authorityOf(schemeless)
        val host = authority.substringBefore(':')
        val certain = schemeEnd(joined) >= 0 ||
            host.startsWith("www.") ||
            schemeless.length > authority.length ||
            host.substringAfterLast('.') in COMMON_TLDS
        return url.takeIf { certain }
    }

    /**
     * [text] without the spaces a keyboard added by itself, or null if it has any other
     * space (two in a row, one not right after [AUTO_SPACED] punctuation, a tab, a newline).
     */
    private fun withoutAutoSpaces(text: String): String? {
        val out = StringBuilder(text.length)
        for (i in text.indices) {
            val c = text[i]
            if (!c.isWhitespace()) {
                out.append(c)
                continue
            }
            val autoSpace = c == ' ' && i > 0 && text[i - 1] in AUTO_SPACED && !text[i + 1].isWhitespace()
            if (!autoSpace) return null
        }
        return out.toString()
    }

    /**
     * Where "://" ends a leading scheme ("https://…"), or -1. A "://" later on (in a path:
     * "example.com/r?u=https://x") isn't a scheme.
     */
    private fun schemeEnd(text: String): Int {
        val end = text.indexOf("://")
        if (end <= 0) return -1
        val scheme = text.substring(0, end)
        val valid = scheme.first().isLetter() && scheme.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it in "+-." }
        return if (valid) end else -1
    }

    /** [detect] for text without spaces. */
    private fun detectUnspaced(text: String): String? {
        val schemeEnd = schemeEnd(text)
        if (schemeEnd >= 0) {
            val scheme = text.substring(0, schemeEnd).lowercase()
            if (scheme != "http" && scheme != "https") return null
            val rest = text.substring(schemeEnd + "://".length)
            val authority = authorityOf(rest)
            if (!validAuthority(authority, typed = false)) return null
            return "$scheme://${authority.lowercase()}${rest.substring(authority.length)}"
        }

        val authority = authorityOf(text)
        if (!validAuthority(authority, typed = true)) return null
        val path = text.substring(authority.length)
        val host = authority.substringBefore(':').lowercase()
        val tld = host.substringAfterLast('.')
        val fileName = path.isEmpty() && ':' !in authority && !host.startsWith("www.") && tld in FILE_EXTENSIONS
        if (fileName) return null
        return "https://${authority.lowercase()}$path"
    }

    /** Host and port: everything before the path, query or fragment. */
    private fun authorityOf(text: String): String {
        val end = text.indexOfFirst { it == '/' || it == '?' || it == '#' }
        return if (end < 0) text else text.substring(0, end)
    }

    /**
     * `host[:port]`. [typed] (no scheme): at least two ASCII labels and a 2–24 letter TLD.
     * With a scheme, any host the browser can open (one label, an IP, Unicode letters).
     * Never a user name ("a@b.com" is an email, not a host).
     */
    private fun validAuthority(authority: String, typed: Boolean): Boolean {
        if (authority.isEmpty() || '@' in authority) return false
        val colons = authority.count { it == ':' }
        if (colons > 1) return false
        val host = authority.substringBefore(':')
        if (colons == 1) {
            val port = authority.substringAfter(':')
            if (port.isEmpty() || port.length > 5 || !port.all { it in '0'..'9' }) return false
            if (port.toInt() !in 1..MAX_PORT) return false
        }
        val labels = host.split('.')
        if (!labels.all { validLabel(it, asciiOnly = typed) }) return false
        if (!typed) return true
        if (labels.size < 2) return false
        val tld = labels.last()
        return tld.length in MIN_TLD..MAX_TLD && tld.all { it in 'a'..'z' || it in 'A'..'Z' }
    }

    /** 1–63 letters, digits or hyphens, not starting or ending with a hyphen. */
    private fun validLabel(label: String, asciiOnly: Boolean): Boolean {
        if (label.isEmpty() || label.length > MAX_LABEL) return false
        if (label.first() == '-' || label.last() == '-') return false
        return label.all { c ->
            c == '-' || c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || (!asciiOnly && c.isLetterOrDigit())
        }
    }
}
