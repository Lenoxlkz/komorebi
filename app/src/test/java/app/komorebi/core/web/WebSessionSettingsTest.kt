package app.komorebi.core.web

import android.content.Context
import android.net.Uri
import android.webkit.WebView
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * §9.7 (issue #16): the session honors the per-plugin switches — adblock
 * blocks the manifest blocklist only while enabled, and §7.3 disable keeps
 * the session usable with zero injection/bridge.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class WebSessionSettingsTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
    }

    private fun session(
        runtime: FakeWebKitRuntime,
        documentScript: String = "console.log('x')",
        blockPatterns: Set<String> = emptySet(),
        adblockEnabled: Boolean = true,
        injectionEnabled: Boolean = true,
        userAgent: String? = null,
    ) = WebSession(
        context = context,
        pluginId = "sitio-x",
        matches = setOf("https://sitiox.com/*"),
        documentScript = documentScript,
        userAgent = userAgent,
        blockPatterns = blockPatterns,
        adblockEnabled = adblockEnabled,
        injectionEnabled = injectionEnabled,
        runtime = runtime,
        webViewFactory = { WebView(it) },
    )

    @Test
    fun enabledPluginInjectsScriptAndBridge() {
        val runtime = FakeWebKitRuntime()
        session(runtime)
        assertEquals(1, runtime.docStartCalls.size)
        assertEquals(1, runtime.bridgeCalls.size)
    }

    @Test
    fun disabledPluginInjectsNothing() {
        val runtime = FakeWebKitRuntime()
        // §7.3: no injection, no checking, data intact — the page still loads.
        session(runtime, injectionEnabled = false)
        assertEquals(0, runtime.docStartCalls.size)
        assertEquals(0, runtime.bridgeCalls.size)
    }

    @Test
    fun adblockBlocksListedHosts() {
        val runtime = FakeWebKitRuntime()
        val s = session(
            runtime,
            blockPatterns = setOf("ads.example.com", "*.tracker.net"),
        )
        assertTrue(s.shouldBlock(Uri.parse("https://ads.example.com/banner.js")))
        assertTrue(s.shouldBlock(Uri.parse("https://cdn.tracker.net/pixel.gif")))
        assertFalse(s.shouldBlock(Uri.parse("https://sitiox.com/reader")))
    }

    @Test
    fun adblockOffNeverBlocks() {
        val runtime = FakeWebKitRuntime()
        val s = session(
            runtime,
            blockPatterns = setOf("ads.example.com"),
            adblockEnabled = false,
        )
        assertFalse(s.shouldBlock(Uri.parse("https://ads.example.com/banner.js")))
    }

    @Test
    fun userAgentOverrideReachesWebViewSettings() {
        val runtime = FakeWebKitRuntime()
        val s = session(runtime, userAgent = "KomorebiTest/1.0")
        assertTrue(s.webView.settings.userAgentString.contains("KomorebiTest/1.0"))
    }
}
