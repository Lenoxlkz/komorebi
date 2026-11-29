package app.komorebi.core.web

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** §8.3 protocol v1 routing: origin whitelist + schema, typed callbacks. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class BridgeDispatcherTest {

    private val matches = setOf("https://sitiox.com/*", "https://*.sitiox.com/*")
    private val origin = Uri.parse("https://sitiox.com")
    private val foreignOrigin = Uri.parse("https://evil.com")

    private lateinit var details: MutableList<DetailPayload>
    private lateinit var progresses: MutableList<ProgressPayload>
    private lateinit var dispatcher: BridgeDispatcher

    @Before
    fun setUp() {
        details = mutableListOf()
        progresses = mutableListOf()
        dispatcher = BridgeDispatcher(
            matches = matches,
            onDetailDetected = { details.add(it) },
            onProgress = { progresses.add(it) },
        )
    }

    private fun message(type: String, payload: String) =
        BridgeMessage.parse("""{"type":"$type","payload":$payload}""")!!

    @Test
    fun routesDetailDetectedToCallback() {
        val handled = dispatcher.onMessage(
            message(
                "detailDetected",
                """{"url":"https://sitiox.com/manga/a","title":"A","cover":"c.jpg","type":"manga"}""",
            ),
            origin,
        )

        assertTrue(handled)
        assertEquals(1, details.size)
        assertEquals("https://sitiox.com/manga/a", details[0].url)
        assertEquals("A", details[0].title)
        assertEquals("c.jpg", details[0].cover)
        assertEquals("manga", details[0].type)
        assertTrue(progresses.isEmpty())
    }

    @Test
    fun routesProgressWithAndWithoutVideoPosition() {
        dispatcher.onMessage(
            message(
                "progress",
                """{"url":"https://sitiox.com/cap-1","position":12.5,"duration":92.0}""",
            ),
            origin,
        )
        dispatcher.onMessage(
            message(
                "progress",
                """{"url":"https://sitiox.com/cap-2","position":null,"duration":null}""",
            ),
            origin,
        )

        assertEquals(2, progresses.size)
        assertEquals(12.5, progresses[0].position!!, 0.0001)
        assertEquals(92.0, progresses[0].duration!!, 0.0001)
        assertNull(progresses[1].position)
        assertNull(progresses[1].duration)
    }

    @Test
    fun dropsMessagesFromForeignOrigins() {
        assertFalse(
            dispatcher.onMessage(
                message("detailDetected", """{"url":"https://evil.com/manga"}"""),
                foreignOrigin,
            ),
        )
        assertTrue(details.isEmpty())
    }

    @Test
    fun dropsUnknownTypesAndReservedProtocolMessages() {
        assertFalse(dispatcher.onMessage(message("surprise", "{}"), origin))
        // 'pages' is routed since #18 — ReaderBridgeTest covers the
        // origin+schema path; only still-reserved types stay dropped here.
        assertFalse(dispatcher.onMessage(message("video", """{"url":"v.m3u8"}"""), origin))
        assertFalse(dispatcher.onMessage(message("checkResult", "{}"), origin))
        assertTrue(details.isEmpty())
    }

    @Test
    fun dropsDetailAndProgressWithoutUrl() {
        assertFalse(dispatcher.onMessage(message("detailDetected", """{"title":"A"}"""), origin))
        assertFalse(dispatcher.onMessage(message("progress", "{}"), origin))
        assertTrue(details.isEmpty())
        assertTrue(progresses.isEmpty())
    }

    @Test
    fun missingOptionalDetailFieldsBecomeNulls() {
        dispatcher.onMessage(
            message("detailDetected", """{"url":"https://sitiox.com/manga/b"}"""),
            origin,
        )

        assertEquals(1, details.size)
        assertEquals("https://sitiox.com/manga/b", details[0].url)
        assertNull(details[0].title)
        assertNull(details[0].cover)
        assertNull(details[0].type)
    }
}
