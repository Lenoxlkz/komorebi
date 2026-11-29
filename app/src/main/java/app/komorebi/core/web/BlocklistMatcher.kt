package app.komorebi.core.web

import android.net.Uri

/**
 * Manifest blocklist enforcement (§7.2 "block", §9.7 per-plugin adblock,
 * issue #16). Patterns are host globs without scheme — `"ads.example.com"`,
 * `"*.tracker.net"` — with the same host semantics as [OriginMatcher]:
 * literal host, `*.` prefix matches the apex domain and any subdomain.
 */
object BlocklistMatcher {

    fun matches(patterns: Set<String>, url: Uri): Boolean {
        val host = url.host ?: return false
        return patterns.any { matchesHost(it.trim(), host) }
    }

    private fun matchesHost(pattern: String, host: String): Boolean = when {
        pattern.isEmpty() -> false
        pattern.startsWith("*.") -> {
            val base = pattern.substring(2)
            host == base || host.endsWith(".$base")
        }
        else -> host == pattern
    }
}
