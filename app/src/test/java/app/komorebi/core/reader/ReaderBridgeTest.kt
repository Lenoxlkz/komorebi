package app.komorebi.core.reader

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.komorebi.core.web.BridgeDispatcher
import app.komorebi.core.web.BridgeMessage
import app.komorebi.core.web.BridgeProtocol
import app.komorebi.core.web.DispatcherScript
import app.komorebi.core.web.PagesPayload
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * §8.3 `pages` contract (issue #18): schema validation, origin gating and
 * the §7.5 config whitelist that carries the reader rules to the page.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class ReaderBridgeTest {

    private val matches = setOf("https://sitiox.com/*")
    private val origin = Uri.parse("https://sitiox.com")
    private val foreignOrigin = Uri.parse("https://evil.com")

    private fun pagesMessage(
        urls: List<String> = listOf("p1.jpg"),
        nextUrl: String? = null,
        nextChapter: String? = null,
        rawUrls: JSONArray? = null,
    ): BridgeMessage {
        val payload = JSONObject()
        payload.put("url", "https://sitiox.com/ch/1")
        payload.put("urls", rawUrls ?: JSONArray(urls))
        nextUrl?.let { payload.put("nextUrl", it) }
        nextChapter?.let { payload.put("nextChapterUrl", it) }
        return BridgeMessage(BridgeProtocol.PAGES, payload)
    }

    @Test
    fun pagesPayloadParses() {
        val payload = PagesPayload.from(
            pagesMessage(
                nextUrl = "https://sitiox.com/ch/1?pa=2",
                nextChapter = "https://sitiox.com/ch/2",
            ).payload,
        )
        org.junit.Assert.assertNotNull(payload)
        assertEquals(listOf("p1.jpg"), payload!!.urls)
        assertEquals("https://sitiox.com/ch/1?pa=2", payload.nextUrl)
        assertEquals("https://sitiox.com/ch/2", payload.nextChapterUrl)
    }

    @Test
    fun missingUrlsArrayDropped() {
        val message = BridgeMessage(
            BridgeProtocol.PAGES,
            JSONObject().put("url", "https://sitiox.com/ch/1"),
        )
        assertNull(PagesPayload.from(message.payload))
    }

    @Test
    fun blankUrlEntriesFiltered() {
        val array = JSONArray().put("p1.jpg").put("").put(JSONObject.NULL)
        val payload = PagesPayload.from(pagesMessage(rawUrls = array).payload)
        assertEquals(listOf("p1.jpg"), payload!!.urls)
    }

    @Test
    fun dispatcherRoutesPagesWithinOrigin() {
        var received: app.komorebi.core.web.PagesPayload? = null
        val dispatcher = BridgeDispatcher(
            matches = matches,
            onPages = { received = it },
        )
        assertTrue(dispatcher.onMessage(pagesMessage(), origin))
        assertEquals(listOf("p1.jpg"), received!!.urls)
    }

    @Test
    fun dispatcherDropsPagesFromForeignOrigin() {
        var received = 0
        val dispatcher = BridgeDispatcher(matches = matches, onPages = { received++ })
        assertFalse(dispatcher.onMessage(pagesMessage(), foreignOrigin))
        assertEquals(0, received)
    }

    @Test
    fun configWhitelistsReaderRules() {
        val manifest = JSONObject(
            """
            {
              "type": "manga",
              "reader": {"images": ".reader img", "lazyAttr": "data-src", "next": "a.next"},
              "prerenderNext": "a.next-chapter@href",
              "secret": "never-allowed"
            }
            """.trimIndent(),
        )
        val config = DispatcherScript.configFor(manifest)
        val reader = config.getJSONObject("reader")
        assertEquals(".reader img", reader.getString("images"))
        assertEquals("data-src", reader.getString("lazyAttr"))
        assertEquals("a.next", reader.getString("next"))
        assertEquals("a.next-chapter@href", config.getString("prerenderNext"))
        assertFalse(config.has("secret"))
    }

    @Test
    fun configWithoutReaderOmitsIt() {
        val config = DispatcherScript.configFor(JSONObject().put("type", "manga"))
        assertFalse(config.has("reader"))
        assertFalse(config.has("prerenderNext"))
    }

    @Test
    fun readerRulesRequireImagesSelector() {
        assertNull(ReaderRules.fromJson(JSONObject().put("lazyAttr", "data-src")))
        val rules = ReaderRules.fromJson(
            JSONObject()
                .put("images", ".reader img")
                .put("next", ""),
        )
        assertEquals(".reader img", rules!!.images)
        assertNull(rules.lazyAttr)
        assertNull(rules.next)
        assertFalse(rules.hasPagination)
    }
}
