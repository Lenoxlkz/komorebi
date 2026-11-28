package app.komorebi.core.web

import android.content.Context
import android.net.Uri
import org.json.JSONObject

/**
 * Protocol v1 routing (§8.3): validates origin (plugin `matches` via
 * [OriginMatcher]) and schema (type must be a v1 web→app message), then
 * routes to typed callbacks. `pages`/`video`/`checkResult` are reserved for
 * F1/F3 and dropped until those layers exist. The app→web stubs
 * (`extractPages`/`extractVideo`) go through [WebSession.postToWeb].
 */
class BridgeDispatcher(
    private val matches: Set<String>,
    private val onDetailDetected: (DetailPayload) -> Unit = {},
    private val onProgress: (ProgressPayload) -> Unit = {},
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

    /** Whitelist (§7.5): only `type`, `detail` and `progress` are exposed. */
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
        return config
    }
}
