package app.komorebi.core.web

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

/**
 * Protocol v1 routing (§8.3): validates origin (plugin `matches` via
 * [OriginMatcher]) and schema (type must be a v1 web→app message), then
 * routes to typed callbacks. `pages` (native reader, #18) and `video`
 * (native player, #19) are routed; `checkResult` stays
 * registered-but-dropped until the checker layer uses it. The app→web
 * stubs (`extractPages`/`extractVideo`) go through [WebSession.postToWeb]
 * or the `__komorebiExtract…()` globals via evaluate.
 */
class BridgeDispatcher(
    private val matches: Set<String>,
    private val onDetailDetected: (DetailPayload) -> Unit = {},
    private val onProgress: (ProgressPayload) -> Unit = {},
    private val onPages: (PagesPayload) -> Unit = {},
    private val onVideo: (VideoPayload) -> Unit = {},
) {

    /** Returns true when the message reached a handler. */
    fun onMessage(message: BridgeMessage, sourceOrigin: Uri): Boolean {
        if (message.type !in BridgeProtocol.webToAppTypes) return false
        if (!OriginMatcher.matches(matches, sourceOrigin)) return false
        return when (message.type) {
            BridgeProtocol.DETAIL_DETECTED -> {
                val detail = detailFrom(message.payload) ?: return false
                onDetailDetected(detail)
                true
            }
            BridgeProtocol.PROGRESS -> {
                val progress = progressFrom(message.payload) ?: return false
                onProgress(progress)
                true
            }
            BridgeProtocol.PAGES -> {
                val pages = PagesPayload.from(message.payload) ?: return false
                onPages(pages)
                true
            }
            BridgeProtocol.VIDEO -> {
                val video = VideoPayload.from(message.payload) ?: return false
                onVideo(video)
                true
            }
            else -> false
        }
    }

    private fun detailFrom(payload: JSONObject): DetailPayload? {
        val url = payload.optString("url")
        if (url.isEmpty()) return null
        return DetailPayload(
            url = url,
            title = payload.optString("title").ifEmpty { null },
            cover = payload.optString("cover").ifEmpty { null },
            type = payload.optString("type").ifEmpty { null },
        )
    }

    private fun progressFrom(payload: JSONObject): ProgressPayload? {
        val url = payload.optString("url")
        if (url.isEmpty()) return null
        return ProgressPayload(
            url = url,
            position = payload.optNullableDouble("position"),
            duration = payload.optNullableDouble("duration"),
        )
    }
}

private fun JSONObject.optNullableDouble(name: String): Double? =
    if (has(name) && !isNull(name)) optDouble(name) else null

/**
 * Composition of the document-start script (§8.1 `dispatcher + configJson`):
 * the config is assigned first so the dispatcher IIFE can read it, then the
 * asset body. Only whitelisted manifest fields reach the page (§7.5) — block
 * rules, checker config and user settings never cross the bridge boundary.
 */
object DispatcherScript {

    fun compose(dispatcherSource: String, configJson: String): String =
        "window.__komorebiConfig = $configJson;\n$dispatcherSource"

    fun load(context: Context): String =
        context.assets.open("dispatcher.js").bufferedReader().use { it.readText() }

    /** Whitelist (§7.5): type, detail, progress, reader and prerenderNext. */
    fun configFor(manifest: JSONObject): JSONObject {
        val config = JSONObject()
        config.putOpt("type", manifest.optString("type").ifEmpty { null })
        manifest.optJSONObject("detail")?.let { source ->
            val detail = JSONObject()
            detail.putOpt("urlPattern", source.optString("urlPattern").ifEmpty { null })
            detail.putOpt("title", source.optString("title").ifEmpty { null })
            detail.putOpt("cover", source.optString("cover").ifEmpty { null })
            if (detail.length() > 0) config.put("detail", detail)
        }
        manifest.optJSONObject("progress")?.let { source ->
            val progress = JSONObject()
            progress.putOpt("chapterPattern", source.optString("chapterPattern").ifEmpty { null })
            if (progress.length() > 0) config.put("progress", progress)
        }
        // §7.2 Level 2 reader rules (issue #18): the dispatcher's only extra
        // power — selectors for page images, the lazy attribute and the
        // chapter-pagination / next-chapter links.
        manifest.optJSONObject("reader")?.let { source ->
            val reader = JSONObject()
            reader.putOpt("images", source.optString("images").ifEmpty { null })
            reader.putOpt("lazyAttr", source.optString("lazyAttr").ifEmpty { null })
            reader.putOpt("next", source.optString("next").ifEmpty { null })
            if (reader.length() > 0) config.put("reader", reader)
        }
        config.putOpt("prerenderNext", manifest.optString("prerenderNext").ifEmpty { null })
        // §7.2 Level 2 video rules (issue #19): sniff substrings for episode
        // pages + the referer the CDN expects (config, never page data).
        manifest.optJSONObject("video")?.let { source ->
            val video = JSONObject()
            val sniff = source.optJSONArray("sniff")
                ?.let { array ->
                    (0 until array.length())
                        .mapNotNull { array.optString(it).ifBlank { null } }
                }
                ?.takeIf { it.isNotEmpty() }
            sniff?.let { video.put("sniff", JSONArray(it)) }
            video.putOpt("referer", source.optString("referer").ifEmpty { null })
            if (video.length() > 0) config.put("video", video)
        }
        return config
    }
}
