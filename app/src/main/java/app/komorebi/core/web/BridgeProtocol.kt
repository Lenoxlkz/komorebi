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
data class ProgressPayload(
    val url: String,
    val position: Double?,
    val duration: Double?,
)
