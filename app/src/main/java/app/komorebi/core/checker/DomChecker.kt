package app.komorebi.core.checker

import android.annotation.SuppressLint
import android.content.Context
import android.view.View
import android.webkit.WebView
import android.webkit.WebViewClient
import app.komorebi.core.web.PluginProfiles
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import kotlin.coroutines.resume

/**
 * §10.3: `dom` mode runs in a hidden WebView **reused across the batch**, on
 * the main thread, with the **same Profile as the plugin** (shares login).
 * Each page load ends with one `evaluateJavascript` extraction built from
 * `listSelector`; the JSON comes back through the callback (no page bridge
 * involved — this is native-side scraping of the rendered DOM).
 *
 * §10.4: cookies `flush()` and `destroy()` run in `finally` after the batch.
 */
fun interface DomBatchFetcher {
    suspend fun extractBatch(
        context: Context,
        pluginId: String,
        config: CheckerConfig,
        pageUrls: List<String>,
        timeoutMs: Long,
    ): Map<String, List<ChapterCandidate>>
}

class DomChecker(
    private val profiles: PluginProfiles,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main,
) : DomBatchFetcher {

    /** Pure builder — testable without a WebView. Selector escaped as JS literal. */
    fun buildExtractScript(config: CheckerConfig): String {
        val selectorJs = JSONObject.quote(config.listSelector ?: "")
        return """
            (function() {
              var nodes = document.querySelectorAll($selectorJs);
              var out = [];
              for (var i = 0; i < nodes.length; i++) {
                var n = nodes[i];
                var url = n.getAttribute('href') || n.src || '';
                var text = (n.textContent || '').trim().slice(0, 200);
                out.push({url: url, title: text});
              }
              return JSON.stringify(out);
            })();
        """.trimIndent()
    }

    @SuppressLint("SetJavaScriptEnabled")
    override suspend fun extractBatch(
        context: Context,
        pluginId: String,
        config: CheckerConfig,
        pageUrls: List<String>,
        timeoutMs: Long,
    ): Map<String, List<ChapterCandidate>> = withContext(mainDispatcher) {
        val results = mutableMapOf<String, List<ChapterCandidate>>()
        // Hidden: never attached to a window, invisible, batch-scoped.
        val web = WebView(context.applicationContext).apply {
            visibility = View.INVISIBLE
            settings.javaScriptEnabled = true
        }
        profiles.attach(web, pluginId) // §10.3 same profile → shares login
        val script = buildExtractScript(config)
        try {
            for (pageUrl in pageUrls) {
                val json = withTimeoutOrNull(timeoutMs) {
                    loadAndExtract(web, pageUrl, script)
                }
                if (json == null) continue // §10.5: this page could not be verified
                results[pageUrl] = parseCandidates(json, config, pageUrl)
            }
        } finally {
            profiles.flushCookies(pluginId)
            web.destroy()
        }
        results
    }

    private suspend fun loadAndExtract(web: WebView, url: String, script: String): String? =
        suspendCancellableCoroutine { continuation ->
            web.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, finishedUrl: String) {
                    view.evaluateJavascript(script) { result -> continuation.resume(result) }
                }
            }
            web.loadUrl(url)
        }

    private fun parseCandidates(
        json: String,
        config: CheckerConfig,
        pageUrl: String,
    ): List<ChapterCandidate> {
        val array = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
        val candidates = mutableListOf<ChapterCandidate>()
        for (i in 0 until array.length()) {
            val entry = array.optJSONObject(i) ?: continue
            val url = entry.optString("url").ifBlank { null } ?: continue
            val text = entry.optString("title").ifBlank { null } ?: continue
            val number = CheckerConfig.parseNumber(text, config.numberRegex) ?: continue
            // #24: real sites (achymanga) list chapters with relative hrefs
            // (`/manga/x/capitulo-37`) — resolve against the visited page, or
            // the notification opens a dead URL.
            candidates += ChapterCandidate(
                number = number,
                url = resolveUrl(pageUrl, url),
                title = text,
            )
        }
        return candidates
    }

    companion object {
        /**
         * Resolve a candidate href against the page it was found on. Absolute
         * hrefs stay untouched; unresolvable junk keeps its raw value — the
         * checker never crashes on data (§10 honesty).
         */
        internal fun resolveUrl(pageUrl: String, url: String): String =
            runCatching { URI(pageUrl).resolve(url.trim()).toString() }.getOrDefault(url)
    }
}
