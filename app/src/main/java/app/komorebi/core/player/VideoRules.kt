package app.komorebi.core.player

import org.json.JSONObject

/**
 * §7.2 Level 2 video rules (issue #19): `sniff` — the URL substrings the
 * dispatcher looks for on an episode page (".m3u8", ".mp4"…) — and
 * `referer`, the header the CDN usually requires. Read straight from the
 * raw manifest.json (§8's rule: selectors never pass through the validated
 * parser). The referer never comes from the page: headers sent to the
 * player are plugin config only (§7.5 — page data is untrusted).
 */
data class VideoRules(val sniff: List<String>, val referer: String?) {
    companion object {
        /** null when there is no usable sniff list — no native player. */
        fun fromJson(source: JSONObject): VideoRules? {
            val sniff = source.optJSONArray("sniff")
                ?.let { array ->
                    (0 until array.length())
                        .mapNotNull { array.optString(it).ifBlank { null } }
                }
                ?.takeIf { it.isNotEmpty() }
                ?: return null
            return VideoRules(
                sniff = sniff,
                referer = source.optString("referer").ifBlank { null },
            )
        }
    }
}
