package app.komorebi.core.web

import android.content.Context
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebViewFeature
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * §8.5/§14 web-engine perf wiring (issue #20): preconnect/prefetch ride the
 * plugin profile on site open, the real prerender is feature-gated with an
 * honest false, favicons stay off, and the prewarm is a safe no-op crash
 * guard. The fake runtime records every call — no WebView provider needed.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class WebEngineTest {

    private fun context(): Context = RuntimeEnvironment.getApplication()

    private fun supportedRuntime(): FakeWebKitRuntime = FakeWebKitRuntime(
        setOf(
            WebViewFeature.MULTI_PROFILE,
            WebViewFeature.DOCUMENT_START_SCRIPT,
            WebViewFeature.WEB_MESSAGE_LISTENER,
            WebViewFeature.ALGORITHMIC_DARKENING,
            WebViewFeature.USER_AGENT_METADATA,
            WebViewFeature.ENQUEUE_PRECONNECT,
            WebViewFeature.PROFILE_URL_PREFETCH,
        ),
    )

    @Test
    fun prewarmIsSafeAndRepeatable() {
        WebEngine.prewarm(context())
        WebEngine.prewarm(context()) // startup happens once per process
        assertTrue(true) // reached without crashing — the guard held
    }

    @Test
    fun onSiteOpenedPreconnectsAndPrefetchesOnThePluginProfile() {
        val fake = supportedRuntime()
        WebEngine.runtime = fake
        val url = "https://sitiox.com/anime/y/ep-3"
        WebEngine.onSiteOpened("sitio-x", url)
        val profile = PluginProfiles.profileName("sitio-x")
        assertEquals(listOf(profile to url), fake.preconnectCalls)
        assertEquals(listOf(profile to url), fake.prefetchCalls)
    }

    @Test
    fun onSiteOpenedIsANoOpWithoutTheFeatures() {
        val fake = FakeWebKitRuntime() // no preconnect/prefetch features
        WebEngine.runtime = fake
        WebEngine.onSiteOpened("sitio-x", "https://sitiox.com/")
        assertTrue(fake.preconnectCalls.isEmpty())
        assertTrue(fake.prefetchCalls.isEmpty())
    }

    @Test
    fun prerenderNeedsTheFeatureAndRecordsTheUrl() {
        val plain = FakeWebKitRuntime()
        WebEngine.runtime = plain
        val session = WebSession(
            context = context(),
            pluginId = "sitio-x",
            matches = setOf("https://sitiox.com/*"),
            runtime = plain,
        )
        // §15.3: without PRERENDER_WITH_URL the answer is an honest false —
        // the caller falls back to the session-warm path.
        assertFalse(session.prerender("https://sitiox.com/ch/2"))

        val capable = FakeWebKitRuntime(
            setOf(
                WebViewFeature.MULTI_PROFILE,
                WebViewFeature.DOCUMENT_START_SCRIPT,
                WebViewFeature.WEB_MESSAGE_LISTENER,
                WebViewFeature.ALGORITHMIC_DARKENING,
                WebViewFeature.USER_AGENT_METADATA,
                WebViewFeature.PRERENDER_WITH_URL,
            ),
        )
        WebEngine.runtime = capable
        val hot = WebSession(
            context = context(),
            pluginId = "sitio-x",
            matches = setOf("https://sitiox.com/*"),
            runtime = capable,
        )
        assertTrue(hot.prerender("https://sitiox.com/ch/2"))
        assertEquals(1, capable.prerenderCalls.size)
        assertEquals("https://sitiox.com/ch/2", capable.prerenderCalls[0].second)
    }

    @Test
    fun faviconsStayOffWhenTheFeatureExists() {
        val fake = FakeWebKitRuntime(
            setOf(
                WebViewFeature.MULTI_PROFILE,
                WebViewFeature.DOCUMENT_START_SCRIPT,
                WebViewFeature.WEB_MESSAGE_LISTENER,
                WebViewFeature.ALGORITHMIC_DARKENING,
                WebViewFeature.USER_AGENT_METADATA,
                WebViewFeature.DOWNLOAD_FAVICONS_ENABLED,
            ),
        )
        WebEngine.runtime = fake
        WebSession(
            context = context(),
            pluginId = "sitio-x",
            matches = setOf("https://sitiox.com/*"),
            runtime = fake,
        )
        // §9.4's generic bookmark builds its favicon URL itself — the
        // WebView favicon download is pure waste (§8.5).
        assertEquals(listOf(false), fake.faviconCalls)
    }

    @Test
    fun bridgeMessagesStillFlowThroughTheSession() {
        val fake = supportedRuntime()
        WebEngine.runtime = fake
        var seen: Uri? = null
        val session = WebSession(
            context = context(),
            pluginId = "sitio-x",
            matches = setOf("https://sitiox.com/*"),
            runtime = fake,
            onBridgeMessage = { _, origin -> seen = origin },
        )
        val listener = fake.bridgeListener
        listener!!.invoke(
            session.webView,
            WebMessageCompat(
                """{"type":"video","payload":{"url":"https://cdn.sitiox.com/e.m3u8"}}""",
            ),
            Uri.parse("https://sitiox.com"),
            true,
            RecordingReplyProxy(),
        )
        assertEquals(Uri.parse("https://sitiox.com"), seen)
    }
}
