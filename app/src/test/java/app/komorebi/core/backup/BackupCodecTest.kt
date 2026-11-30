package app.komorebi.core.backup

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.komorebi.core.data.db.ItemStatus
import app.komorebi.core.data.db.ItemType
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * §9.8 (issue #21): the v1 format round-trips losslessly, rejects future
 * versions and broken files with a clear [BackupException], keeps every
 * pref's declared type (DataStore keys are type-scoped per name) and
 * structurally never carries cookies or sessions.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class BackupCodecTest {

    private fun sample(): BackupData = BackupData(
        categories = listOf(BackupCategory("Leyendo", 0), BackupCategory("Favoritas", 1)),
        items = listOf(
            BackupItem(
                pluginId = "sitio-x",
                url = "https://sitiox.com/manga/a",
                type = ItemType.MANGA,
                title = "Título A",
                coverUrl = "https://sitiox.com/a.webp",
                favorite = true,
                status = ItemStatus.IN_PROGRESS,
                lastUrl = "https://sitiox.com/manga/a/2",
                lastPosition = 7L,
                totalPages = 10,
                addedAt = 1_700_000_000_000L,
                lastReadAt = 1_700_000_100_000L,
                categories = listOf("Leyendo"),
                chapters = listOf(
                    BackupChapter(
                        url = "https://sitiox.com/manga/a/1",
                        number = 1f,
                        title = "Cap 1",
                        seen = true,
                        discoveredAt = 1_700_000_050_000L,
                    ),
                    BackupChapter(
                        url = "https://sitiox.com/manga/a/2",
                        number = 2.5f,
                        title = null,
                        seen = false,
                        discoveredAt = 1_700_000_060_000L,
                    ),
                ),
            ),
        ),
        plugins = listOf(
            BackupPlugin("sitio-x", 3, "https://repo.example"),
            BackupPlugin("sitio-y", 1, null),
        ),
        prefs = mapOf(
            "tour_done" to true,
            "grid_size" to 4,
            "checker_interval_hours" to 12L,
            "theme" to "DARK",
        ),
    )

    @Test
    fun roundTripPreservesEverything() {
        val json = BackupCodec.write(sample(), exportedAt = 1_700_000_200_000L)
        val back = BackupCodec.parse(json)

        assertEquals(2, back.categories.size)
        assertEquals("Leyendo", back.categories[0].name)
        assertEquals(0, back.categories[0].sortOrder)

        val item = back.items.single()
        assertEquals("sitio-x", item.pluginId)
        assertEquals("https://sitiox.com/manga/a", item.url)
        assertEquals(ItemType.MANGA, item.type)
        assertEquals(ItemStatus.IN_PROGRESS, item.status)
        assertEquals(7L, item.lastPosition)
        assertEquals(10, item.totalPages)
        assertEquals(1_700_000_000_000L, item.addedAt)
        assertEquals(listOf("Leyendo"), item.categories)

        val ch = item.chapters
        assertEquals(2, ch.size)
        assertEquals(2.5f, ch[1].number)
        assertEquals(null, ch[1].title)
        assertTrue(ch[0].seen)
        assertFalse(ch[1].seen)

        assertEquals(
            listOf(
                BackupPlugin("sitio-x", 3, "https://repo.example"),
                BackupPlugin("sitio-y", 1, null),
            ),
            back.plugins,
        )

        assertEquals(
            mapOf(
                "tour_done" to true,
                "grid_size" to 4,
                "checker_interval_hours" to 12L,
                "theme" to "DARK",
            ),
            back.prefs,
        )
    }

    @Test
    fun theFileCarriesNoCookiesOrSessions() {
        val json = BackupCodec.write(sample(), exportedAt = 0L)
        // Cookies/sessions live in WebView profiles and are excluded by
        // design (§9.8): nothing in the format can even name them.
        assertFalse(json.contains("cookie"))
        assertFalse(json.contains("session"))
        assertFalse(json.contains("Cookie"))
        assertFalse(json.contains("Session"))
    }

    @Test
    fun prefsKeepTheirDeclaredTypes() {
        // A Long with a small value must come back Long, not Int — DataStore
        // keys are type-scoped per name (§9.8). The explicit <String, Any>
        // matters: without it the literal 3 gets coerced to Long by LUB
        // inference and the test would lie.
        val json = BackupCodec.write(
            BackupData(
                categories = emptyList(),
                items = emptyList(),
                plugins = emptyList(),
                prefs = mapOf<String, Any>("checker_interval_hours" to 12L, "grid_size" to 3),
            ),
            exportedAt = 0L,
        )
        val prefs = BackupCodec.parse(json).prefs
        assertTrue(prefs["checker_interval_hours"] is Long)
        assertTrue(prefs["grid_size"] is Int)
    }

    @Test
    fun futureVersionIsRejected() {
        val json = JSONObject().put("version", 2).toString()
        val error = runCatching { BackupCodec.parse(json) }.exceptionOrNull()
        assertTrue(error is BackupException)
        assertTrue(error!!.message!!.contains("no soportada"))
    }

    @Test
    fun missingVersionIsRejected() {
        val json = JSONObject().put("items", java.util.ArrayList<Any>()).toString()
        val error = runCatching { BackupCodec.parse(json) }.exceptionOrNull()
        assertTrue(error is BackupException)
    }

    @Test
    fun malformedJsonIsRejectedWithAClearError() {
        val error = runCatching { BackupCodec.parse("esto no es json") }.exceptionOrNull()
        assertTrue(error is BackupException)
        assertTrue(error!!.message!!.contains("inválido"))
    }

    @Test
    fun itemWithoutItsNaturalKeyIsRejected() {
        val item = JSONObject().put("pluginId", "sitio-x").put("title", "Título")
        val json = JSONObject()
            .put("version", 1)
            .put("items", org.json.JSONArray().put(item))
            .toString()
        val error = runCatching { BackupCodec.parse(json) }.exceptionOrNull()
        assertTrue(error is BackupException)
        assertTrue(error!!.message!!.contains("url"))
    }
}
