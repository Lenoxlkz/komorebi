package app.komorebi.core.reader

import org.json.JSONObject

/**
 * §7.2 Level 2 reader rules (issue #18): the selectors the dispatcher uses
 * to extract a chapter's page images — `images` (the page <img> selector),
 * `lazyAttr` (lazy-load attribute, e.g. data-src) and `next` (chapter
 * pagination link). Read straight from the raw manifest.json (§8's rule:
 * selectors never pass through the validated parser).
 */
data class ReaderRules(val images: String, val lazyAttr: String?, val next: String?) {
    val hasPagination: Boolean get() = !next.isNullOrBlank()

    companion object {
        /** null when the rules are unusable — no images selector, no reader. */
        fun fromJson(source: JSONObject): ReaderRules? {
            val images = source.optString("images").ifBlank { null } ?: return null
            return ReaderRules(
                images = images,
                lazyAttr = source.optString("lazyAttr").ifBlank { null },
                next = source.optString("next").ifBlank { null },
            )
        }
    }
}
