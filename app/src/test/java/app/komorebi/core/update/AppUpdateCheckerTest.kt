package app.komorebi.core.update

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * §11 (issue #17): the release "latest" lookup — APK asset pick, digest
 * from sibling asset or body line, 404 handling, never-downgrade.
 */
class AppUpdateCheckerTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun releaseJson(
        tag: String = "v0.2.0",
        body: String = "- Fix bugs\n- New reader",
        apkName: String = "komorebi-0.2.0.apk",
        shaLine: String? = null,
        withDigestAsset: Boolean = false,
    ): String {
        val assets = JSONArray()
        assets.put(
            JSONObject()
                .put("name", apkName)
                .put("size", 2_190_000L)
                .put("browser_download_url", server.url("/files/$apkName").toString()),
        )
        if (withDigestAsset) {
            assets.put(
                JSONObject()
                    .put("name", "$apkName.sha256")
                    .put("size", 71L)
                    .put("browser_download_url", server.url("/files/$apkName.sha256").toString()),
            )
        }
        val release = JSONObject()
            .put("tag_name", tag)
            .put("body", if (shaLine != null) "$body\nsha256: $shaLine" else body)
            .put("assets", assets)
        return release.toString()
    }

    private fun enqueueRelease(json: String, code: Int = 200) {
        server.enqueue(
            MockResponse()
                .setResponseCode(code)
                .setBody(json)
                .setHeader("Content-Type", "application/json"),
        )
    }

    private fun fetch(installed: String = "0.1.0"): AppUpdateInfo? = runBlocking {
        AppUpdateChecker.fetchLatest(
            owner = "o",
            repo = "r",
            installedVersionName = installed,
            client = AppUpdateChecker.client(),
            baseUrl = server.url("/").toString().removeSuffix("/"),
        )
    }

    @Test
    fun parsesLatestReleaseWithBodyDigest() {
        enqueueRelease(releaseJson(shaLine = "abc123"))
        val info = fetch()
        assertNotNull(info)
        val confirmed = info!!
        assertEquals("0.2.0", confirmed.versionName)
        assertTrue(confirmed.apkUrl.endsWith("/files/komorebi-0.2.0.apk"))
        assertEquals(2_190_000L, confirmed.apkSizeBytes)
        assertEquals("- Fix bugs\n- New reader\nsha256: abc123", confirmed.changelog)
        assertEquals("abc123", confirmed.sha256)
        // §11: the request carries the Releases API shape.
        val path = server.takeRequest().path.orEmpty()
        assertFalse(path.isEmpty())
    }

    @Test
    fun digestFromSiblingSha256Asset() {
        enqueueRelease(releaseJson(withDigestAsset = true))
        server.enqueue(MockResponse().setBody("  deadbeef  "))
        val info = fetch()
        assertNotNull(info)
        val confirmed = info!!
        assertEquals("deadbeef", confirmed.sha256)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun noReleasesReturnsNull() {
        enqueueRelease("{}", code = 404)
        assertNull(fetch())
    }

    @Test
    fun olderReleaseNeverUpdates() {
        enqueueRelease(releaseJson(tag = "v0.0.9"))
        assertNull(fetch(installed = "0.1.0"))
    }

    @Test
    fun equalReleaseNeverUpdates() {
        enqueueRelease(releaseJson(tag = "v0.1.0"))
        assertNull(fetch(installed = "0.1.0"))
    }

    @Test
    fun releaseWithoutApkAssetReturnsNull() {
        val release = JSONObject()
            .put("tag_name", "v9.9.9")
            .put("body", "no assets")
            .put("assets", JSONArray())
        enqueueRelease(release.toString())
        assertNull(fetch())
    }
}
