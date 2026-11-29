package app.komorebi.core.repo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** Strict index parsing (spec §7.4): a signed index that lies gets rejected. */
class RepoIndexParserTest {

    private fun entryJson(
        id: String = "sitio-x",
        url: String = "https://repo.example/plugins/sitio-x.zip",
        sha256: String = "a".repeat(64),
        version: Int = 4,
    ) = """{"id": "$id", "name": "Sitio X", "version": $version, "type": "manga",
           "url": "$url", "sha256": "$sha256", "size": 394}"""

    @Test
    fun parsesValidEntries() {
        val entries = RepoIndexParser.parse(
            """{"plugins": [${entryJson()}, ${entryJson(id = "otro")}]}""",
        )
        assertEquals(2, entries.size)
        with(entries[0]) {
            assertEquals("sitio-x", id)
            assertEquals("Sitio X", name)
            assertEquals(4, version)
            assertEquals("manga", type)
            assertEquals("https://repo.example/plugins/sitio-x.zip", url)
            assertEquals("a".repeat(64), sha256)
            assertEquals(394, size)
        }
    }

    @Test
    fun rejectsNonHttpsEntryUrl() {
        assertThrows(RepoException::class.java) {
            RepoIndexParser.parse(
                """{"plugins": [${entryJson(url = "http://repo.example/p.zip")}]}""",
            )
        }
    }

    @Test
    fun rejectsMalformedSha256() {
        assertThrows(RepoException::class.java) {
            RepoIndexParser.parse("""{"plugins": [${entryJson(sha256 = "deadbeef")}]}""")
        }
    }

    @Test
    fun rejectsNonPositiveVersion() {
        assertThrows(RepoException::class.java) {
            RepoIndexParser.parse("""{"plugins": [${entryJson(version = 0)}]}""")
        }
    }

    @Test
    fun rejectsMissingName() {
        assertThrows(RepoException::class.java) {
            RepoIndexParser.parse(
                """{"plugins": [{"id": "x", "version": 1, "type": "manga",
                   "url": "https://a/p.zip", "sha256": "${"a".repeat(64)}", "size": 1}]}""",
            )
        }
    }

    @Test
    fun rejectsDuplicateIds() {
        assertThrows(RepoException::class.java) {
            RepoIndexParser.parse("""{"plugins": [${entryJson()}, ${entryJson()}]}""")
        }
    }

    @Test
    fun rejectsEmptyIndex() {
        assertThrows(RepoException::class.java) {
            RepoIndexParser.parse("""{"plugins": []}""")
        }
    }

    @Test
    fun rejectsMissingPluginsArray() {
        assertThrows(RepoException::class.java) {
            RepoIndexParser.parse("""{"hello": "world"}""")
        }
    }
}
