package app.komorebi.core.web

/**
 * §8.2 anti-detection: the WebView user agent must not carry the `; wv`
 * token (it screams "embedded browser" to anti-bot systems).
 */
object WebUa {
    private val WV_TOKEN = Regex(""";\s*wv(?=\s*\))"")

    fun sanitize(ua: String): String = ua.replace(WV_TOKEN, "")

    /** Sanity check for tests and for logging the effective UA. */
    fun isSanitized(ua: String): Boolean = !WV_TOKEN.containsMatchIn(ua)
}
