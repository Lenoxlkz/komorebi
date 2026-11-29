package app.komorebi.core.web

import android.content.Context
import android.net.Uri
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.webkit.UserAgentMetadata
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebViewFeature
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Issue #6 acceptance (spec §8.1–8.5, §15.3): two plugins keep isolated
 * profiles, third-party cookies default off, cookies flush on pause/destroy,
 * UA is stripped of `; wv`, injection and bridge degrade gracefully and a
 * renderer crash recreates the session keeping the URL.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class WebSessionTest {

    private lateinit var context: Context
    private lateinit var runtime: FakeWebKitRuntime

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        runtime = FakeWebKitRuntime()
    }

    private fun session(
        pluginId: String = "sitio-x",
        matches: Set<String> = setOf("https://sitiox.com/*", "https://*.sitiox.com/*"),
        thirdPartyCookies: Boolean = false,
        documentScript: String = "",
        runtime: WebKitRuntime = this.runtime,
        profiles: PluginProfiles = PluginProfiles(runtime),
        webViewFactory: ((Context) -> WebView)? = null,
        onBridgeMessage: ((BridgeMessage, Uri) -> Unit)? = null,
        onRecreated: ((WebSession) -> Unit)? = null,
    ): WebSession = WebSession(
        context = context,
        pluginId = pluginId,
        matches = matches,
        thirdPartyCookies = thirdPartyCookies,
        documentScript = documentScript,
        runtime = runtime,
        profiles = profiles,
        webViewFactory = webViewFactory ?: { WebView(it) },
        onBridgeMessage = onBridgeMessage,
        onRecreated = onRecreated,
    )

    @Test
    fun isolatedProfilePerPlugin() {
        val profiles = PluginProfiles(runtime)
        session(pluginId = "plugin-a", profiles = profiles)
        session(pluginId = "plugin-b", profiles = profiles)

        assertEquals(
            listOf("plugin-a", "plugin-b").map { PluginProfiles.profileName(it) },
            runtime.setProfileCalls.map { it.second },
        )
        assertEquals(
            listOf("plugin-a", "plugin-b").map { PluginProfiles.profileName(it) },
            runtime.createdProfiles,
        )
    }

    @Test
    fun fallsBackToDefaultProfileWithoutMultiProfile() {
        val degraded = runtime.without(WebViewFeature.MULTI_PROFILE)
        val session = session(runtime = degraded)

        assertEquals(0, degraded.setProfileCalls.size)
        assertEquals(0, degraded.createdProfiles.size)
        session.load("https://sitiox.com/list") // still usable (§15.3)
        session.destroy()
        assertEquals(1, degraded.flushedCount.size)
    }

    @Test
    fun thirdPartyCookiesOffByDefaultOnWhenPluginDeclaresIt() {
        session()
        session(pluginId = "sitio-y", thirdPartyCookies = true)

        assertEquals(listOf(false, true), runtime.thirdPartyAccepted)
    }

    @Test
    fun flushesCookiesOnPauseAndDestroy() {
        val session = session()
        session.load("https://sitiox.com/list")

        session.onPause()
        assertEquals(1, runtime.flushedCount.size)
        session.destroy()
        assertEquals(2, runtime.flushedCount.size)
    }

    @Test
    fun uaStripsWvToken() {
        val wvUa = "Mozilla/5.0 (Linux; Android 17; SM-A102U; wv) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/154.0.8037.58 Mobile Safari/537.36"
        val expected = "Mozilla/5.0 (Linux; Android 17; SM-A102U) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/154.0.8037.58 Mobile Safari/537.36"
        val session = session(
            webViewFactory = { ctx ->
                WebView(ctx).apply { settings.userAgentString = wvUa }
            },
        )

        assertFalse(WebUa.isSanitized(wvUa))
        assertTrue(WebUa.isSanitized(session.webView.settings.userAgentString))
        assertEquals(expected, session.webView.settings.userAgentString)
    }

    @Test
    fun uaMetadataEnforcedConsistentWithUa() {
        runtime.storedUaMetadata = UserAgentMetadata.Builder()
            .setMobile(false)
            .setPlatform("Windows")
            .build()
        session()

        assertEquals(1, runtime.uaMetadataSetCalls.size)
        assertTrue(runtime.uaMetadataSetCalls[0].isMobile)
        assertEquals("Android", runtime.uaMetadataSetCalls[0].platform)

        // Already consistent → no rewrite.
        val consistent = FakeWebKitRuntime()
        consistent.storedUaMetadata = UserAgentMetadata.Builder()
            .setMobile(true)
            .setPlatform("Android")
            .build()
        session(runtime = consistent)
        assertEquals(0, consistent.uaMetadataSetCalls.size)
    }

    @Test
    fun settingsBaselineJsDomStorageAndDarkening() {
        val session = session()

        assertTrue(session.webView.settings.javaScriptEnabled)
        assertTrue(session.webView.settings.domStorageEnabled)
        assertEquals(listOf(true), runtime.darkeningCalls)
    }

    @Test
    fun documentStartInjectedWithPluginMatches() {
        val matches = setOf("https://sitiox.com/*", "https://*.sitiox.com/*")

        session(documentScript = "window.__komorebi = true", matches = matches)

        assertEquals(1, runtime.docStartCalls.size)
        assertEquals("window.__komorebi = true", runtime.docStartCalls[0].first)
        assertEquals(matches, runtime.docStartCalls[0].second)
    }

    @Test
    fun documentStartFallsBackToOnPageStarted() {
        val degraded = runtime.without(WebViewFeature.DOCUMENT_START_SCRIPT)
        val session = session(documentScript = "fallback()", runtime = degraded)

        assertEquals(0, degraded.docStartCalls.size)
        session.load("https://sitiox.com/list")
        session.client.onPageStarted(session.webView, "https://sitiox.com/list", null)
        assertEquals(listOf(session.webView to "fallback()"), degraded.evaluatedScripts)

        // Modern path: onPageStarted must not evaluate again.
        val modern = session(documentScript = "dispatcher()")
        modern.client.onPageStarted(modern.webView, "https://sitiox.com/list", null)
        assertEquals(0, runtime.evaluatedScripts.size)
    }

    @Test
    fun bridgeRegistersUnderNameAppWithPluginMatches() {
        session()

        assertEquals(1, runtime.bridgeCalls.size)
        assertEquals(BRIDGE_NAME, runtime.bridgeCalls[0].first)
        assertEquals(
            setOf("https://sitiox.com/*", "https://*.sitiox.com/*"),
            runtime.bridgeCalls[0].second,
        )
    }

    @Test
    fun bridgeRoutesValidMessagesAndDropsJunk() {
        val received = mutableListOf<Pair<BridgeMessage, Uri>>()
        val session = session(onBridgeMessage = { msg, sourceOrigin ->
            received.add(
                msg to sourceOrigin,
            )
        })
        val listener = runtime.bridgeListener
        assertNotNull(listener)
        val origin = Uri.parse("https://sitiox.com")
        val reply = RecordingReplyProxy()

        listener!!.invoke(
            session.webView,
            WebMessageCompat(
                """{"type":"detailDetected","payload":{"url":"https://sitiox.com/manga/a"}}""",
            ),
            origin,
            true,
            reply,
        )
        assertEquals(1, received.size)
        assertEquals("detailDetected", received[0].first.type)
        assertEquals("https://sitiox.com/manga/a", received[0].first.payload.optString("url"))
        assertEquals(origin, received[0].second)

        listener.invoke(session.webView, WebMessageCompat("not json"), origin, true, reply)
        listener.invoke(
            session.webView,
            WebMessageCompat("""{"payload":{}}"""),
            origin,
            true,
            reply,
        )
        listener.invoke(session.webView, WebMessageCompat("""{"type":"  "}"""), origin, true, reply)
        assertEquals(1, received.size)

        // Missing payload is fine — envelope stays valid.
        listener.invoke(
            session.webView,
            WebMessageCompat("""{"type":"progress"}"""),
            origin,
            true,
            reply,
        )
        assertEquals(2, received.size)
        assertEquals("progress", received[1].first.type)
        assertEquals(0, received[1].first.payload.length())
        assertEquals(origin, received[1].second)
    }

    @Test
    fun bridgeDegradesWithoutListenerFeature() {
        val degraded = runtime.without(WebViewFeature.WEB_MESSAGE_LISTENER)

        val session = session(runtime = degraded, documentScript = "x")

        assertFalse(session.bridgeAvailable)
        assertEquals(0, degraded.bridgeCalls.size)
        session.load("https://sitiox.com/list") // session still usable

        // app→web is also degraded, not crashing (§15.3).
        assertFalse(session.postToWeb("extractPages", JSONObject()))
    }

    @Test
    fun postToWebSendsEnvelopeViaLastReplyProxy() {
        val session = session()
        val reply = RecordingReplyProxy()
        val listener = runtime.bridgeListener
        assertNotNull(listener)
        listener!!.invoke(
            session.webView,
            WebMessageCompat("""{"type":"progress"}"""),
            Uri.parse("https://sitiox.com"),
            true,
            reply,
        )

        val sent = session.postToWeb(
            "extractPages",
            JSONObject().put("url", "https://sitiox.com/manga/a"),
        )

        assertTrue(sent)
        assertEquals(1, reply.sent.size)
        val envelope = JSONObject(reply.sent[0])
        assertEquals("extractPages", envelope.getString("type"))
        assertEquals(
            "https://sitiox.com/manga/a",
            envelope.getJSONObject("payload").getString("url"),
        )
    }

    @Test
    fun postToWebFailsBeforeAnyPageMessage() {
        val session = session()

        assertFalse(session.postToWeb("extractVideo", JSONObject()))
    }

    @Test
    fun pageHooksFireAndTrackLastUrl() {
        var finishedUrl: String? = null
        var title: String? = null
        val session = session()
        session.onPageFinished = { finishedUrl = it }
        session.onTitleChanged = { title = it }

        session.client.onPageFinished(session.webView, "https://sitiox.com/manga/a")
        assertEquals("https://sitiox.com/manga/a", finishedUrl)
        session.chromeClient.onReceivedTitle(session.webView, "Obra A")
        assertEquals("Obra A", title)
        session.chromeClient.onReceivedTitle(session.webView, null)
        assertEquals("Obra A", title) // blank titles are ignored
    }

    @Test
    fun renderProcessGoneRecreatesSessionKeepingUrl() {
        val created = mutableListOf<WebView>()
        val reCreations = mutableListOf<WebSession>()
        val session = session(
            documentScript = "d",
            webViewFactory = { ctx -> WebView(ctx).also { created.add(it) } },
            onRecreated = { reCreations.add(it) },
        )
        session.load("https://sitiox.com/manga/a")
        val first = session.webView

        val handled = session.client.onRenderProcessGone(
            first,
            object : RenderProcessGoneDetail() {
                override fun didCrash(): Boolean = true

                override fun rendererPriorityAtExit(): Int = 0
            },
        )

        assertTrue(handled)
        assertNotEquals(first, session.webView)
        assertEquals(2, created.size)
        assertEquals("https://sitiox.com/manga/a", shadowOf(session.webView).lastLoadedUrl)
        assertEquals(listOf(session), reCreations)
    }

    @Test
    fun destroyIsIdempotentAndGuardsLoad() {
        val session = session()

        session.destroy()
        session.destroy()
        assertEquals(1, runtime.flushedCount.size)
        assertThrows(IllegalStateException::class.java) {
            session.load("https://sitiox.com/list")
        }
    }
}
