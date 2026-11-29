package app.komorebi.core.web

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Document-start composition (§8.1): config assigned before the dispatcher
 * body, and only whitelisted manifest fields cross to the page (§7.5).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class DispatcherScriptTest {

    private lateinit var manifest: JSONObject

    @Before
    fun setUp() {
        manifest = JSONObject(
            """
            {
              "id": "sitio-x", "name": "Sitio X", "version": 4, "type": "manga",
              "baseUrl": "https://sitiox.com", "icon": "icon.webp",
              "matches": ["https://sitiox.com/*"],
              "block": ["ads.example.com"],
              "checker": {"mode": "dom", "items": ".chapters a"},
              "searchUrl": "https://sitiox.com/search?q=%s",
              "detail": {
                "urlPattern": "^https://sitiox\\.com/(manga|anime)/[^/]+$",
                "title": "h1.title", "cover": "img.cover"
              },
              "progress": {"chapterPattern": "^https://sitiox\\.com/cap-\\\\d+$"}
            }
            """.trimIndent(),
        )
    }

    @Test
    fun assetLoadsWithinBudget() {
        val source = DispatcherScript.load(RuntimeEnvironment.getApplication())

        assertTrue(source.isNotBlank())
        // Spec §5 estimated "~2 KB" before Level 2 (#18) added the reader
        // extraction. The ceiling keeps the only base script from running
        // away — 6 KB hard, well under the §2 weight philosophy.
        assertTrue(source.length <= 6144)
        assertTrue(source.contains("detailDetected"))
        assertTrue(source.contains("timeupdate"))
        assertTrue(source.contains("extractPages"))
    }

    @Test
    fun composePutsConfigBeforeDispatcherBody() {
        val source = DispatcherScript.load(RuntimeEnvironment.getApplication())
        val config = """{"type":"manga"}"""

        val composed = DispatcherScript.compose(source, config)

        val configEnd = composed.indexOf(config) + config.length
        val bodyStart = composed.indexOf("(function () {")
        assertTrue(composed.startsWith("window.__komorebiConfig = $config;"))
        assertTrue(bodyStart > configEnd)
        assertTrue(composed.endsWith(source))
    }

    @Test
    fun configForExposesOnlyWhitelistedFields() {
        val config = DispatcherScript.configFor(manifest)

        assertEquals(setOf("type", "detail", "progress"), config.keys().asSequence().toSet())
        assertEquals("manga", config.getString("type"))
        assertEquals("h1.title", config.getJSONObject("detail").getString("title"))
        assertEquals(
            "^https://sitiox\\.com/(manga|anime)/[^/]+$",
            config.getJSONObject("detail").getString("urlPattern"),
        )
        // Security: page must not see block rules, checker or search config.
        assertFalse(config.has("block"))
        assertFalse(config.has("checker"))
        assertFalse(config.has("searchUrl"))
        assertFalse(config.has("matches"))
    }

    @Test
    fun configForSkipsEmptySections() {
        val bare = JSONObject("""{"id":"x","type":"anime"}""")

        val config = DispatcherScript.configFor(bare)

        assertEquals(setOf("type"), config.keys().asSequence().toSet())
    }
}
