package app.komorebi.core.web

import android.webkit.WebView
import androidx.webkit.WebViewFeature

/**
 * Profile isolation (spec §8.1): one web Profile per `plugin.id`, so cookies,
 * DOM storage and service workers of each site stay isolated. This is the
 * spec's "ProfileStore" concept — the androidx class of that name stays
 * behind [WebKitRuntime] because it can only be touched when
 * `MULTI_PROFILE` is supported (§15.3 falls back to the default profile).
 */
class PluginProfiles(private val runtime: WebKitRuntime) {

    val multiProfileSupported: Boolean
        get() = runtime.isSupported(WebViewFeature.MULTI_PROFILE)

    companion object {
        fun profileName(pluginId: String): String = "plugin_$pluginId"
    }

    /** Must run before anything else touches the WebView (setProfile contract). */
    fun attach(webView: WebView, pluginId: String) {
        if (multiProfileSupported) {
            runtime.setProfile(webView, profileName(pluginId))
        }
        // §15.3 fallback: without MULTI_PROFILE the default profile is already
        // active — sessions share storage instead of crashing.
    }

    /** §8.2: third-party cookies off by default, on only if the plugin declares it. */
    fun configureThirdPartyCookies(webView: WebView, pluginId: String, accept: Boolean) {
        val cookieManager = if (multiProfileSupported) {
            runtime.getOrCreateProfileCookieManager(profileName(pluginId))
        } else {
            runtime.defaultProfileCookieManager()
        }
        runtime.setAcceptThirdPartyCookies(cookieManager, webView, accept)
    }

    /** §8.2: CookieManager.flush() on onPause / session end, profile-scoped. */
    fun flushCookies(pluginId: String) {
        val cookieManager = if (multiProfileSupported) {
            runtime.getOrCreateProfileCookieManager(profileName(pluginId))
        } else {
            runtime.defaultProfileCookieManager()
        }
        runtime.flush(cookieManager)
    }

    /**
     * Best-effort wipe for uninstall (§9.4). Returns false when MULTI_PROFILE
     * is missing or the profile was already gone. Throws inside the runtime if
     * a living WebView still uses the profile — destroy sessions first.
     */
    fun delete(pluginId: String): Boolean =
        multiProfileSupported && runtime.deleteProfile(profileName(pluginId))
}
