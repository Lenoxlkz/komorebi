package app.komorebi.core.web

import android.content.Context
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewOutcomeReceiver
import androidx.webkit.WebViewStartUpConfig
import androidx.webkit.WebViewStartUpResult
import androidx.webkit.WebViewStartupException
import java.util.concurrent.Executors

/**
 * §8.5/§14 web-engine performance hub (issue #20): the process-wide WebView
 * prewarm at app open and the plugin-profile speculative loading hooks.
 * Feature-gated everywhere; on an unsupported WebView every call is an
 * honest no-op (§15.3) — never a crash.
 */
object WebEngine {

    /** Injectable for tests: same runtime seam the sessions use. */
    @Volatile
    var runtime: WebKitRuntime = AndroidWebKitRuntime()

    private val prewarmed = java.util.concurrent.atomic.AtomicBoolean(false)

    /**
     * `WebViewCompat.startUpWebView` at app open (stable 1.16, no feature
     * check needed): runs the background parts of WebView startup while the
     * user is still on the native library, so the first site opens fast.
     * Idempotent — startup happens once per process; extra calls are no-ops.
     */
    fun prewarm(context: Context) {
        if (!prewarmed.compareAndSet(false, true)) return
        runCatching {
            val config = WebViewStartUpConfig.Builder(
                Executors.newSingleThreadExecutor(),
            ).build()
            WebViewCompat.startUpWebView(
                context.applicationContext,
                config,
                WebViewOutcomeReceiver<WebViewStartUpResult, WebViewStartupException> { _ -> },
            )
        }
        // Failure here must not break the app: the first WebView() will
        // simply warm up the old blocking way.
    }

    /**
     * §8.5 speculative loading on the plugin profile when a site opens:
     * `enqueuePreconnect` warms DNS+TCP+TLS to the origin, `prefetchUrlAsync`
     * fetches the entry document into the profile cache. Both ride the SAME
     * profile the session uses (§8.2 — cookies and cache shared).
     */
    fun onSiteOpened(pluginId: String, url: String) {
        val profileName = PluginProfiles.profileName(pluginId)
        // The runtime feature-checks and returns false on unsupported
        // WebViews — a call here is always safe, at most a no-op.
        runCatching { runtime.enqueuePreconnect(profileName, url) }
        runCatching { runtime.prefetchUrl(profileName, url) }
    }
}
