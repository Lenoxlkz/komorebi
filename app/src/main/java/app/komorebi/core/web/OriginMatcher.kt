package app.komorebi.core.web

import android.net.Uri

/**
 * Belt-and-suspenders origin validation (§8.3 "schema + origin"): the bridge
 * listener already enforces `matches` inside Chromium; this matcher
 * re-checks every message's sourceOrigin in the app before a handler runs.
 * Rule semantics follow the allowedOriginRules style: literal host,
 * `*.` prefix matches the apex domain and any subdomain, and a trailing
 * wildcard matches every path. A lone star rule matches everything.
 */
object OriginMatcher {

    fun matches(rules: Set<String>, origin: Uri): Boolean = rules.any { matchesRule(it, origin) }

    fun matchesRule(rule: String, origin: Uri): Boolean {
        if (rule == "*") return true
        val schemeEnd = rule.indexOf("://")
        if (schemeEnd <= 0) return false
        if (origin.scheme != rule.substring(0, schemeEnd)) return false
        val rest = rule.substring(schemeEnd + 3)
        val slash = rest.indexOf('/')
        val host = if (slash >= 0) rest.substring(0, slash) else rest
        val path = if (slash >= 0) rest.substring(slash) else ""
        if (!hostMatches(host, origin.host)) return false
        return pathMatches(path, origin.path)
    }

    private fun hostMatches(ruleHost: String, originHost: String?): Boolean {
        if (originHost == null) return false
        if (ruleHost == "*") return true
        if (ruleHost.startsWith("*.")) {
            val base = ruleHost.substring(2)
            return originHost == base || originHost.endsWith(".$base")
        }
        return originHost == ruleHost
    }

    private fun pathMatches(rulePath: String, originPath: String?): Boolean = when {
        rulePath.isEmpty() || rulePath == "/*" || rulePath == "*" -> true
        originPath == null -> false
        else -> originPath.startsWith(rulePath.removeSuffix("*"))
    }
}
