package app.komorebi.core.checker

import java.net.URLEncoder
import org.json.JSONObject

/**
 * Declarative checker configuration (spec §10.1, §7.2). Lives in the plugin
 * manifest under `"checker"`; the layer is optional — a manifest without it
 * (or with an invalid mode) simply has no checker (§10: "optional per
 * plugin") and nothing is ever run for it.
 *
 * ```json
 * "checker": {
 *   "mode": "json" | "rss" | "dom",
 *   "endpoint": "https://site/api/chapters?url={url}",  // json/rss; {url} is the item's canonical URL (encoded)
 *   "listPath": "chapters",                              // json: dot-separated path to the array
 *   "numberField": "number",                             // json field names with sensible defaults
 *   "urlField": "url",
 *   "titleField": "title",
 *   "listSelector": "#chapter-list a",                   // dom: selector for chapter anchors
 *   "numberRegex": "Capítulo\\s+([0-9]+(?:[.,][0-9]+)?)",// dom/rss: where the number hides in the text
 *   "intervalHours": 6                                   // optional per-plugin override of the global cadence
 * }
 * ```
 */
data class CheckerConfig(
    val mode: Mode,
    val endpoint: String?,
    val listPath: String,
    val numberField: String,
    val urlField: String,
    val titleField: String,
    val listSelector: String?,
    val numberRegex: Regex?,
    val intervalHours: Long?,
) {
    enum class Mode { JSON, RSS, DOM }

    companion object {
        /** Null when the plugin declares no (valid) checker — the layer stays off. */
        fun fromManifest(manifest: JSONObject): CheckerConfig? {
            val checker = manifest.optJSONObject("checker") ?: return null
            val mode = when (checker.optString("mode")) {
                "json" -> Mode.JSON
                "rss" -> Mode.RSS
                "dom" -> Mode.DOM
                else -> return null
            }
            val regex = checker.optStringOrNull("numberRegex")?.let {
                runCatching { Regex(it) }.getOrNull()
            }
            return CheckerConfig(
                mode = mode,
                endpoint = checker.optStringOrNull("endpoint"),
                listPath = checker.optStringOrNull("listPath") ?: "chapters",
                numberField = checker.optStringOrNull("numberField") ?: "number",
                urlField = checker.optStringOrNull("urlField") ?: "url",
                titleField = checker.optStringOrNull("titleField") ?: "title",
                listSelector = checker.optStringOrNull("listSelector"),
                numberRegex = regex,
                intervalHours = checker.opt("intervalHours") as? Long
                    ?: (checker.opt("intervalHours") as? Int)?.toLong(),
            )
        }

        /** `{url}` placeholder → the encoded canonical URL of the item. */
        fun expand(template: String, itemUrl: String): String =
            template.replace("{url}", URLEncoder.encode(itemUrl, Charsets.UTF_8.name()))

        /**
         * Number extraction for rss/dom, where the number hides inside text.
         * Default heuristic: the first `12`, `12.5` or `12,5` in the text.
         * Null when the text hides no number — the entry is skipped (§10
         * honesty: a chapter without a number is not invented).
         */
        fun parseNumber(text: String, regex: Regex?): Float? {
            val value = regex?.find(text)?.groupValues?.lastOrNull()
                ?: Regex("""(\d+(?:[.,]\d+)?)""").find(text)?.groupValues?.lastOrNull()
                ?: return null
            return value.replace(',', '.').toFloatOrNull()
        }
    }
}

private fun JSONObject.optStringOrNull(key: String): String? {
    val value = optString(key)
    return value.ifBlank { null }
}
