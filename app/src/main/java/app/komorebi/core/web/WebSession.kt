package app.komorebi.core.web

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.UserAgentMetadata
import androidx.webkit.WebViewFeature
import org.json.JSONObject
import java.io.ByteArrayInputStream

/** Name of the JS object injected by addWebMessageListener (§8.1/§8.3). */
const val BRIDGE_NAME = "app"

/**
 * The single entry point to the web (§8.1): one WebView per plugin with an
 * isolated Profile, plugin-scoped cookies, document-start injection of the
 * dispatcher script and a validated origin-whitelisted bridge. Every optional
 * feature is feature-checked; missing features degrade (evaluateJavascript in
 * onPageStarted, default profile) instead of crashing (§15.3).
 *
 * UA note (§8.2): modern WebView no longer sends X-Requested-With at all —
 * the suppression API (webkit 1.6) is deprecated and a no-op — so nothing to
 * strip here; the UA itself loses the `; wv` token via [WebUa].
 */
class WebSession(
    private val context: Context,
    val pluginId: String,
    private val matches: Set<String>,
    private val thirdPartyCookies: Boolean = false,
    private val documentScript: String = "",
    /** §9.7 per-plugin UA override; null keeps the default sanitized UA. */
    private val userAgent: String? = null,
    /** §7.2 manifest blocklist (host globs) — active while adblock is on. */
    private val blockPatterns: Set<String> = emptySet(),
    private val adblockEnabled: Boolean = true,
    /** §7.3 disable: no injection, no bridge — the session stays usable. */
    private val injectionEnabled: Boolean = true,
    private val runtime: WebKitRuntime = AndroidWebKitRuntime(),
    private val profiles: PluginProfiles = PluginProfiles(runtime),
    private val webViewFactory: (Context) -> WebView = { WebView(it) },
    private val onBridgeMessage: ((BridgeMessage, Uri) -> Unit)? = null,
    private val onRecreated: ((WebSession) -> Unit)? = null,
) {
    /** Exposed for tests: simulate system callbacks directly. */
    internal val client = KomorebiWebClient()

    /** Exposed for tests: fire title changes directly. */
    internal val chromeClient = KomorebiChromeClient()

    /** Page-state hooks for the session screen (§9.5/§9.4 fallback save). */
    var onPageFinished: ((String) -> Unit)? = null
    var onTitleChanged: ((String) -> Unit)? = null

    var webView: WebView
        private set
    private var lastUrl: String? = null
    private var destroyed = false

    /** Captured per message: the channel for app→web replies (§8.3). */
    private var replyProxy: JavaScriptReplyProxy? = null

    private val documentStartSupported = runtime.isSupported(WebViewFeature.DOCUMENT_START_SCRIPT)

    val documentStartInjected: Boolean
        get() = documentStartSupported && documentScript.isNotBlank()

    val bridgeAvailable: Boolean
        get() = runtime.isSupported(WebViewFeature.WEB_MESSAGE_LISTENER)

    init {
        webView = createWebView()
    }

    fun load(url: String) {
        check(!destroyed) { "session for $pluginId is destroyed" }
        lastUrl = url
        webView.loadUrl(url)
    }

    /**
     * §8.3 app→web: post a `{type, payload}` envelope to the page that last
     * spoke. False when the bridge is unavailable (degradation) or no page
     * message has been received yet. `extractPages`/`extractVideo` (Level 2,
     * F3) will ride on this.
     */
    fun postToWeb(type: String, payload: JSONObject): Boolean {
        if (!bridgeAvailable) return false
        val proxy = replyProxy ?: return false
        proxy.postMessage(BridgeProtocol.envelope(type, payload))
        return true
    }

    /**
     * §8.3 app→web without the reply proxy (issue #18): runs a script in the
     * page — the reader's `__komorebiExtractPages()` trigger works even when
     * the page has never posted a bridge message. False when the session is
     * destroyed; evaluation itself is async fire-and-forget.
     */
    fun evaluate(script: String): Boolean {
        if (destroyed) return false
        runtime.evaluateJavaScript(webView, script)
        return true
    }

    /**
     * §8.5 (#20): real prerender of the next chapter on THIS WebView —
     * `PRERENDER_WITH_URL`; when the session later navigates there, the
     * prerendered page matches and swaps in. False (honest) when the
     * feature is missing or the session is gone: the caller falls back to
     * the session-warm path. Fire-and-forget; unmatched prerenders
     * degrade to a normal load.
     */
    fun prerender(url: String): Boolean {
        if (destroyed) return false
        if (!runtime.isSupported(WebViewFeature.PRERENDER_WITH_URL)) return false
        return runCatching {
            runtime.prerenderUrl(webView, url)
            true
        }.getOrDefault(false)
    }

    /** §8.2: flush persistent cookies when the session pauses or ends. */
    fun onPause() {
        profiles.flushCookies(pluginId)
    }

    fun destroy() {
        if (destroyed) return
        destroyed = true
        profiles.flushCookies(pluginId)
        webView.destroy()
    }

    /** §8.5: recreate the session keeping the URL after a renderer crash. */
    fun recreateSession() {
        if (destroyed) return
        val url = lastUrl
        webView.destroy()
        webView = createWebView()
        if (url != null) {
            lastUrl = url
            webView.loadUrl(url)
        }
        onRecreated?.invoke(this)
    }

    /** §8.5, called from [KomorebiWebClient.onRenderProcessGone]. */
    fun handleRenderProcessGone(): Boolean {
        recreateSession()
        return true // WebView was destroyed; the app must not kill the process
    }

    private fun createWebView(): WebView {
        val web = webViewFactory(context)
        profiles.attach(web, pluginId)
        configureSettings(web)
        profiles.configureThirdPartyCookies(web, pluginId, thirdPartyCookies)
        if (injectionEnabled) {
            injectDocumentScript(web)
            registerBridge(web)
        }
        web.webViewClient = client
        web.webChromeClient = chromeClient
        return web
    }

    private fun configureSettings(web: WebView) {
        with(web.settings) {
            javaScriptEnabled = true // §8.2
            domStorageEnabled = true // §8.2
            userAgentString = WebUa.sanitize(userAgent ?: userAgentString)
        }
        if (runtime.isSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            runtime.setAlgorithmicDarkeningAllowed(web.settings, true)
        }
        // §8.5 (#20): the generic bookmark builds its favicon URL itself
        // (§9.4) — WebView favicon downloads are pure memory/bandwidth waste.
        if (runtime.isSupported(WebViewFeature.DOWNLOAD_FAVICONS_ENABLED)) {
            runtime.setDownloadFaviconsEnabled(web.settings, false)
        }
        // §8.2: client hints stay consistent with the sanitized UA — rebuild
        // the metadata (immutable class) keeping every field, forcing the
        // mobile/Android bits the UA claims.
        if (runtime.isSupported(WebViewFeature.USER_AGENT_METADATA)) {
            val metadata = runtime.getUserAgentMetadata(web.settings)
            if (metadata != null &&
                (!metadata.isMobile || metadata.platform != "Android")
            ) {
                val builder = UserAgentMetadata.Builder()
                    .setBrandVersionList(metadata.brandVersionList)
                    .setBitness(metadata.bitness)
                    .setMobile(true)
                    .setPlatform("Android")
                    .setPlatformVersion(metadata.platformVersion)
                    .setFullVersion(metadata.fullVersion)
                    .setArchitecture(metadata.architecture)
                    .setModel(metadata.model)
                    .setWow64(metadata.isWow64)
                // setFormFactors validates its feature even for an empty list
                // and would throw on old WebView — only set when present.
                if (metadata.formFactors.isNotEmpty()) {
                    builder.setFormFactors(metadata.formFactors)
                }
                runtime.setUserAgentMetadata(web.settings, builder.build())
            }
        }
    }

    private fun injectDocumentScript(web: WebView) {
        if (!documentStartInjected) return
        // Guaranteed to run before page scripts, in iframes too (§8.1).
        runtime.addDocumentStartJavaScript(web, documentScript, matches)
    }

    private fun registerBridge(web: WebView) {
        if (!bridgeAvailable) return // §15.3: degraded; dispatcher detects no `app` object
        runtime.addWebMessageListener(web, BRIDGE_NAME, matches) {
                _,
                message,
                sourceOrigin,
                _,
                reply,
            ->
            replyProxy = reply
            val parsed = BridgeMessage.parse(message.data)
            if (parsed != null) onBridgeMessage?.invoke(parsed, sourceOrigin)
        }
    }

    /** §9.7 per-plugin adblock decision (extracted for tests). */
    internal fun shouldBlock(url: Uri): Boolean =
        adblockEnabled && BlocklistMatcher.matches(blockPatterns, url)

    internal inner class KomorebiWebClient : WebViewClient() {

        override fun shouldInterceptRequest(
            view: WebView,
            request: WebResourceRequest,
        ): WebResourceResponse? {
            // §9.7 per-plugin adblock: manifest blocklist → empty response.
            if (shouldBlock(request.url)) {
                return WebResourceResponse(
                    "text/plain",
                    "utf-8",
                    ByteArrayInputStream(ByteArray(0)),
                )
            }
            return null
        }

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            lastUrl = url
            if (!documentStartSupported && documentScript.isNotBlank()) {
                // §15.3 degradation: injection at DOM start instead of doc-start.
                runtime.evaluateJavaScript(view, documentScript)
            }
        }

        override fun onPageFinished(view: WebView, url: String) {
            lastUrl = url
            onPageFinished?.invoke(url)
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean =
            handleRenderProcessGone()
    }

    internal inner class KomorebiChromeClient : WebChromeClient() {
        override fun onReceivedTitle(view: WebView, title: String?) {
            if (!title.isNullOrBlank()) onTitleChanged?.invoke(title)
        }
    }
}
