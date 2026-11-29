package app.komorebi.core.update

import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * §11 (issue #17): streaming download with live progress, HTTP-Range
 * resume of an interrupted file, clean restart when the server cannot
 * range, and cancel → temp file deleted (nothing left behind).
 */
class AppUpdateDownloaderTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var target: File

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        target = File(tmp.root, "updates/komorebi-update.apk")
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun payload(size: Int, seed: Byte): ByteArray = ByteArray(size) { seed }

    private fun respond(bytes: ByteArray, code: Int = 200): MockResponse = MockResponse()
        .setResponseCode(code)
        .setBody(okio.Buffer().write(bytes))
        .setHeader("Content-Length", bytes.size.toString())

    @Test
    fun streamsFullFileWithProgressTo100() = runBlocking {
        val body = payload(100_000, 7)
        server.enqueue(respond(body))

        val downloader = AppUpdateDownloader(target = target)
        val progress = downloader.download(server.url("/apk").toString()).toList()

        assertEquals(body.size.toLong(), target.length())
        assertTrue(target.readBytes().contentEquals(body))
        val last = progress.last()
        assertEquals(100_000L, last.bytesDownloaded)
        assertEquals(100_000L, last.totalBytes)
        assertEquals(1f, last.fraction)
        // Live %: several emissions, monotonic.
        assertTrue(progress.size > 2)
        assertTrue(progress.zipWithNext().all { (a, b) -> a.bytesDownloaded <= b.bytesDownloaded })
    }

    @Test
    fun resumesPartialFileWithRangeHeader() = runBlocking {
        val body = payload(100_000, 3)
        val partial = body.copyOfRange(0, 40_000)
        target.parentFile.mkdirs()
        target.writeBytes(partial)
        server.enqueue(respond(body.copyOfRange(40_000, body.size), code = 206))

        val downloader = AppUpdateDownloader(target = target)
        downloader.download(server.url("/apk").toString()).toList()

        val request = server.takeRequest()
        assertEquals("bytes=40000-", request.getHeader("Range"))
        assertEquals(body.size.toLong(), target.length())
        assertTrue(target.readBytes().contentEquals(body))
    }

    @Test
    fun serverWithoutRangeSupportRestartsCleanly() = runBlocking {
        val body = payload(50_000, 5)
        target.parentFile.mkdirs()
        target.writeBytes(ByteArray(10_000) { 9 }) // stale partial
        server.enqueue(respond(body)) // 200: no range honored

        val downloader = AppUpdateDownloader(target = target)
        downloader.download(server.url("/apk").toString()).toList()

        assertTrue(target.readBytes().contentEquals(body))
        assertEquals(body.size.toLong(), target.length())
    }

    @Test
    fun cancelDeletesTempFile() = runBlocking {
        val body = payload(200_000, 1)
        server.enqueue(respond(body))

        val downloader = AppUpdateDownloader(target = target)
        downloader.download(server.url("/apk").toString()).collect { progress ->
            if (progress.bytesDownloaded > 0) downloader.cancel()
        }

        assertFalse(target.exists())
    }

    @Test
    fun deleteTempRemovesExplicitly() {
        target.parentFile.mkdirs()
        target.writeText("partial")
        val downloader = AppUpdateDownloader(target = target)
        assertTrue(downloader.deleteTemp())
        assertFalse(target.exists())
    }
}
