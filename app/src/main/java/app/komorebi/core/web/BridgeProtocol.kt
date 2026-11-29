package app.komorebi.core.web

import org.json.JSONObject

/**
 * Bridge protocol v1 (§8.3) — the whole message contract between page and
 * app. `pages`/`video` belong to Level 2 (F3) and `checkResult` to the
 * checker (F1); until those layers exist they are registered-but-dropped.
 */
object BridgeProtocol {
    // web → app
    const val DETAIL_DETECTED = "detailDetected"
    const val PROGRESS = "progress"
    const val PAGES = "pages"
    const val VIDEO = "video"
    const val CHECK_RESULT = "checkResult"

    // app → web (Level 2 stubs in F0)
    const val EXTRACT_PAGES = "extractPages"
    const val EXTRACT_VIDEO = "extractVideo"

    /** Types the page may send; anything else is dropped (schema validation). */
    val webToAppTypes = setOf(DETAIL_DETECTED, PROGRESS, PAGES, VIDEO, CHECK_RESULT)

    fun envelope(type: String, payload: JSONObject): String =
        JSONObject().put("type", type).put("payload", payload).toString()
}

/** detailDetected payload (§8.3): drives the native Save FAB (§9.4). */
data class DetailPayload(
    val url: String,
    val title: String?,
    val cover: String?,
    val type: String?,
)

/**
 * progress payload (§8.3/§6): position/duration are null for manga
 * page-opens (chapter URL pattern) and seconds for anime `timeupdate`.
 */
data class ProgressPayload(val url: String, val position: Double?, val duration: Double?)

/**
 * `video` payload (§8.3, issue #19): the dispatcher's sniff answer — one
 * playable URL found on the episode page. The §8.3 table also lists
 * `headers`, but headers reaching the player come exclusively from the
 * plugin's `video.referer` config (§7.5: page-supplied headers are
 * untrusted data, not transport config).
 */
data class VideoPayload(val url: String) {
    companion object {
        /** null on any schema violation — the message is dropped. */
        fun from(payload: JSONObject): VideoPayload? {
            val url = payload.optString("url").trim()
            if (url.isEmpty() || !url.startsWith("http")) return null
            return VideoPayload(url = url)
        }
    }
}

/**
 * `pages` payload (§8.3, issue #18): the dispatcher's answer to
 * `extractPages` — this page's image URLs (in DOM order), the next
 * in-chapter pagination link (reader.next) and the next-chapter link
 * (prerenderNext). Empty `urls` means the selectors found nothing → the
 * reader falls back to Level 0 (§12).
 */
data class PagesPayload(
    val url: String,
    val urls: List<String>,
    val nextUrl: String?,
    val nextChapterUrl: String?,
) {
    companion object {
        /** null on any schema violation — the message is dropped. */
        fun from(payload: JSONObject): PagesPayload? {
            val array = payload.optJSONArray("urls") ?: return null
            val urls = (0 until array.length()).mapNotNull { idx ->
                // optString turns JSON null into "null" — ask isNull first.
                if (array.isNull(idx)) {
                    null
                } else {
                    array.optString(idx).trim().takeIf { it.isNotEmpty() }
                }
            }
            val next = payload.optStringOrNull("nextUrl")
            val nextChapter = payload.optStringOrNull("nextChapterUrl")
            return PagesPayload(
                url = payload.optString("url"),
                urls = urls,
                nextUrl = next,
                nextChapterUrl = nextChapter,
            )
        }

        private fun JSONObject.optStringOrNull(key: String): String? =
            if (has(key) && !isNull(key)) optString(key).ifBlank { null } else null
    }
}
