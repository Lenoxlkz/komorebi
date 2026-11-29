package app.komorebi.core.web

import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.webkit.JavaScriptExecutionException
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.ScriptHandler
import androidx.webkit.UserAgentMetadata
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebViewFeature
import androidx.webkit.WebViewOutcomeReceiver

/** Reply proxy double that records what the app sends back to the page. */
class RecordingReplyProxy : JavaScriptReplyProxy() {
    val sent = mutableListOf<String>()

    override fun postMessage(message: String) {
        sent.add(message)
    }

    override fun postMessage(arrayBuffer: ByteArray) {
        sent.add("(arrayBuffer ${arrayBuffer.size}B)")
    }

    override fun executeJavaScript(
        script: String,
        callback: WebViewOutcomeReceiver<String, JavaScriptExecutionException>?,
    ) = Unit
}

/**
 * Records every runtime call so tests assert the exact wiring (which profile,
 * which rules, which fallback) without a real WebView provider.
 */
class FakeWebKitRuntime(
    private val supported: Set<String> = setOf(
        WebViewFeature.MULTI_PROFILE,
        WebViewFeature.DOCUMENT_START_SCRIPT,
        WebViewFeature.WEB_MESSAGE_LISTENER,
        WebViewFeature.ALGORITHMIC_DARKENING,
        WebViewFeature.USER_AGENT_METADATA,
    ),
) : WebKitRuntime {

    val setProfileCalls = mutableListOf<Pair<WebView, String>>()
    val createdProfiles = mutableListOf<String>()
    val thirdPartyAccepted = mutableListOf<Boolean>()
    val flushedCount = mutableListOf<CookieManager>()
    val docStartCalls = mutableListOf<Pair<String, Set<String>>>()
    val bridgeCalls = mutableListOf<Pair<String, Set<String>>>()
    var bridgeListener: (
        (
            WebView,
            WebMessageCompat,
            Uri,
            Boolean,
            JavaScriptReplyProxy,
        ) -> Unit
    )? = null
    val darkeningCalls = mutableListOf<Boolean>()
    var storedUaMetadata: UserAgentMetadata? = null
    val uaMetadataSetCalls = mutableListOf<UserAgentMetadata>()
    val evaluatedScripts = mutableListOf<Pair<WebView, String>>()
    val deletedProfiles = mutableListOf<String>()
    var deleteProfileResult = true
    val preconnectCalls = mutableListOf<Pair<String, String>>()
    val prefetchCalls = mutableListOf<Pair<String, String>>()
    val faviconCalls = mutableListOf<Boolean>()
    val prerenderCalls = mutableListOf<Pair<WebView, String>>()

    fun without(vararg features: String): FakeWebKitRuntime =
        FakeWebKitRuntime(supported - features.toSet())

    fun with(vararg features: String): FakeWebKitRuntime =
        FakeWebKitRuntime(supported + features.toSet())

    override fun isSupported(feature: String): Boolean = feature in supported

    override fun setProfile(webView: WebView, profileName: String) {
        setProfileCalls.add(webView to profileName)
    }

    override fun getOrCreateProfileCookieManager(profileName: String): CookieManager {
        createdProfiles.add(profileName)
        return CookieManager.getInstance()
    }

    override fun defaultProfileCookieManager(): CookieManager = CookieManager.getInstance()

    override fun setAcceptThirdPartyCookies(
        cookieManager: CookieManager,
        webView: WebView,
        accept: Boolean,
    ) {
        thirdPartyAccepted.add(accept)
    }

    override fun flush(cookieManager: CookieManager) {
        flushedCount.add(cookieManager)
    }

    override fun deleteProfile(profileName: String): Boolean {
        deletedProfiles.add(profileName)
        return deleteProfileResult
    }

    override fun addDocumentStartJavaScript(
        webView: WebView,
        script: String,
        allowedOriginRules: Set<String>,
    ): ScriptHandler {
        docStartCalls.add(script to allowedOriginRules)
        return object : ScriptHandler {
            override fun remove() = Unit
        }
    }

    override fun addWebMessageListener(
        webView: WebView,
        jsObjectName: String,
        allowedOriginRules: Set<String>,
        onMessage: (WebView, WebMessageCompat, Uri, Boolean, JavaScriptReplyProxy) -> Unit,
    ) {
        bridgeCalls.add(jsObjectName to allowedOriginRules)
        bridgeListener = onMessage
    }

    override fun enqueuePreconnect(profileName: String, url: String): Boolean {
        if (!isSupported(WebViewFeature.ENQUEUE_PRECONNECT)) return false
        preconnectCalls.add(profileName to url)
        return true
    }

    override fun prefetchUrl(profileName: String, url: String): Boolean {
        if (!isSupported(WebViewFeature.PROFILE_URL_PREFETCH)) return false
        prefetchCalls.add(profileName to url)
        return true
    }

    override fun setDownloadFaviconsEnabled(settings: WebSettings, enabled: Boolean) {
        faviconCalls.add(enabled)
    }

    override fun prerenderUrl(webView: WebView, url: String) {
        prerenderCalls.add(webView to url)
    }

    override fun setAlgorithmicDarkeningAllowed(settings: WebSettings, allow: Boolean) {
        darkeningCalls.add(allow)
    }

    override fun getUserAgentMetadata(settings: WebSettings): UserAgentMetadata? = storedUaMetadata

    override fun setUserAgentMetadata(settings: WebSettings, metadata: UserAgentMetadata) {
        uaMetadataSetCalls.add(metadata)
    }

    override fun evaluateJavaScript(webView: WebView, script: String) {
        evaluatedScripts.add(webView to script)
    }
}
