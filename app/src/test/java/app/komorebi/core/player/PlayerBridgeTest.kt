package app.komorebi.core.player

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.komorebi.core.web.BridgeDispatcher
import app.komorebi.core.web.BridgeMessage
import app.komorebi.core.web.BridgeProtocol
import app.komorebi.core.web.DispatcherScript
import app.komorebi.core.web.VideoPayload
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
 * §8.3 `video` contract (issue #19): schema validation, origin gating and
 * the §7.5 config whitelist that carries the sniff rules to the page.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class PlayerBridgeTest {

    private val matches = setOf("https://sitiox.com/*")
    private val origin = Uri.parse("https://sitiox.com")
    private val foreignOrigin = Uri.parse("https://evil.com")

    private fun videoMessage(url: String?) = BridgeMessage(
        BridgeProtocol.VIDEO,
        JSONObject().put("url", url),
    )

    @Test
    fun videoPayloadParses() {
        val payload = VideoPayload.from(
            videoMessage("https://cdn.sitiox.com/ep1/master.m3u8").payload,
        )
        assertEquals("https://cdn.sitiox.com/ep1/master.m3u8", payload!!.url)
    }

    @Test
    fun missingBlankOrNonHttpUrlsDropped() {
        assertNull(VideoPayload.from(JSONObject()))
        assertNull(VideoPayload.from(videoMessage("").payload))
        assertNull(VideoPayload.from(videoMessage("data:text/html,x").payload))
        assertNull(VideoPayload.from(videoMessage(null).payload))
    }

    @Test
    fun dispatcherRoutesVideoWithinOrigin() {
        var received: VideoPayload? = null
        val dispatcher = BridgeDispatcher(
            matches = matches,
            onVideo = { received = it },
        )
        assertTrue(
            dispatcher.onMessage(
                videoMessage("https://cdn.sitiox.com/ep1/master.m3u8"),
                origin,
            ),
        )
        assertEquals("https://cdn.sitiox.com/ep1/master.m3u8", received!!.url)
    }

    @Test
    fun dispatcherDropsVideoFromForeignOrigin() {
        var received = 0
        val dispatcher = BridgeDispatcher(matches = matches, onVideo = { received++ })
        assertFalse(dispatcher.onMessage(videoMessage("https://evil.com/v.m3u8"), foreignOrigin))
        assertEquals(0, received)
    }

    @Test
    fun configWhitelistsVideoRules() {
        val manifest = JSONObject(
            """
            {
              "type": "anime",
              "video": {"sniff": [".m3u8", ".mp4"], "referer": "https://sitiox.com/"},
              "secret": "never-allowed"
            }
            """.trimIndent(),
        )
        val config = DispatcherScript.configFor(manifest)
        val video = config.getJSONObject("video")
        assertEquals(2, video.getJSONArray("sniff").length())
        assertEquals(".m3u8", video.getJSONArray("sniff").getString(0))
        assertEquals("https://sitiox.com/", video.getString("referer"))
        assertFalse(config.has("secret"))
    }

    @Test
    fun configWithoutVideoOmitsIt() {
        val config = DispatcherScript.configFor(JSONObject().put("type", "anime"))
        assertFalse(config.has("video"))
    }

    @Test
    fun videoRulesRequireSniffList() {
        assertNull(VideoRules.fromJson(JSONObject().put("referer", "https://x/")))
        assertNull(
            VideoRules.fromJson(
                JSONObject().put("sniff", JSONArray()),
            ),
        )
        val rules = VideoRules.fromJson(
            JSONObject()
                .put("sniff", JSONArray(listOf(".m3u8", ".mp4")))
                .put("referer", "https://sitiox.com/"),
        )
        assertEquals(listOf(".m3u8", ".mp4"), rules!!.sniff)
        assertEquals("https://sitiox.com/", rules.referer)
    }
}
