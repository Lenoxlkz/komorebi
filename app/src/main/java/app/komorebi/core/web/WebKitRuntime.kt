package app.komorebi.core.web

import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.ProfileStore
import androidx.webkit.ScriptHandler
import androidx.webkit.UserAgentMetadata
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/**
 * Thin seam over the androidx.webkit compat APIs (spec §8.1). Everything that
 * must be feature-checked (§15.3) is called through here, so WebSession stays
 * declarative and the unit tests can drive both the modern and the degraded
 * paths with a fake.
 */
interface WebKitRuntime {
    fun isSupported(feature: String): Boolean

    /** §8.1: WebViewCompat.setProfile(webView, profileName) — name, not object. */
    fun setProfile(webView: WebView, profileName: String)

    fun getOrCreateProfileCookieManager(profileName: String): CookieManager
    fun defaultProfileCookieManager(): CookieManager
    fun setAcceptThirdPartyCookies(cookieManager: CookieManager, webView: WebView, accept: Boolean)
    fun flush(cookieManager: CookieManager)
    fun deleteProfile(profileName: String): Boolean

    fun addDocumentStartJavaScript(
        webView: WebView,
        script: String,
        allowedOriginRules: Set<String>,
    ): ScriptHandler

    fun addWebMessageListener(
        webView: WebView,
        jsObjectName: String,
        allowedOriginRules: Set<String>,
        onMessage: (
            webView: WebView,
            message: WebMessageCompat,
            sourceOrigin: Uri,
            isMainFrame: Boolean,
            replyProxy: JavaScriptReplyProxy,
        ) -> Unit,
    )

    fun setAlgorithmicDarkeningAllowed(settings: WebSettings, allow: Boolean)

    /** null = feature missing or metadata unchanged; degradation must not crash. */
    fun getUserAgentMetadata(settings: WebSettings): UserAgentMetadata?

    fun setUserAgentMetadata(settings: WebSettings, metadata: UserAgentMetadata)

    /** §15.3 fallback: evaluateJavascript in onPageStarted. */
    fun evaluateJavaScript(webView: WebView, script: String)
}

/** Production implementation — every call here was feature-checked by the caller. */
class AndroidWebKitRuntime : WebKitRuntime {

    override fun isSupported(feature: String): Boolean = WebViewFeature.isFeatureSupported(feature)

    override fun setProfile(webView: WebView, profileName: String) {
        WebViewCompat.setProfile(webView, profileName)
    }

    override fun getOrCreateProfileCookieManager(profileName: String): CookieManager =
        ProfileStore.getInstance().getOrCreateProfile(profileName).cookieManager

    override fun defaultProfileCookieManager(): CookieManager = CookieManager.getInstance()

    override fun setAcceptThirdPartyCookies(
        cookieManager: CookieManager,
        webView: WebView,
        accept: Boolean,
    ) {
        cookieManager.setAcceptThirdPartyCookies(webView, accept)
    }

    override fun flush(cookieManager: CookieManager) {
        cookieManager.flush()
    }

    override fun deleteProfile(profileName: String): Boolean =
        ProfileStore.getInstance().deleteProfile(profileName)

    override fun addDocumentStartJavaScript(
        webView: WebView,
        script: String,
        allowedOriginRules: Set<String>,
    ): ScriptHandler = WebViewCompat.addDocumentStartJavaScript(webView, script, allowedOriginRules)

    override fun addWebMessageListener(
        webView: WebView,
        jsObjectName: String,
        allowedOriginRules: Set<String>,
        onMessage: (
            webView: WebView,
            message: WebMessageCompat,
            sourceOrigin: Uri,
            isMainFrame: Boolean,
            replyProxy: JavaScriptReplyProxy,
        ) -> Unit,
    ) {
        WebViewCompat.addWebMessageListener(
            webView,
            jsObjectName,
            allowedOriginRules,
            WebViewCompat.WebMessageListener {
                    view,
                    message,
                    sourceOrigin,
                    isMainFrame,
                    replyProxy,
                ->
                onMessage(view, message, sourceOrigin, isMainFrame, replyProxy)
            },
        )
    }

    override fun setAlgorithmicDarkeningAllowed(settings: WebSettings, allow: Boolean) {
        WebSettingsCompat.setAlgorithmicDarkeningAllowed(settings, allow)
    }

    override fun getUserAgentMetadata(settings: WebSettings): UserAgentMetadata? =
        WebSettingsCompat.getUserAgentMetadata(settings)

    override fun setUserAgentMetadata(settings: WebSettings, metadata: UserAgentMetadata) {
        WebSettingsCompat.setUserAgentMetadata(settings, metadata)
    }

    override fun evaluateJavaScript(webView: WebView, script: String) {
        webView.evaluateJavascript(script, null)
    }
}
