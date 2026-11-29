package app.komorebi.core.checker

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Declarative checker config (spec §10.1): defaults, validity, helpers. */
class CheckerConfigTest {

    @Test
    fun missingCheckerMeansNoChecker() {
        val manifest = JSONObject("""{"id":"x","matches":["https://a.com"]}""")
        assertNull(CheckerConfig.fromManifest(manifest))
    }

    @Test
    fun invalidModeMeansNoChecker() {
        val manifest = JSONObject("""{"checker":{"mode":"magic"}}""")
        assertNull(CheckerConfig.fromManifest(manifest))
    }

    @Test
    fun domConfigKeepsDefaultsForIrrelevantFields() {
        val config = CheckerConfig.fromManifest(
            JSONObject(
                """{"checker":{"mode":"dom","listSelector":"#list a","intervalHours":12}}""",
            ),
        )!!
        assertEquals(CheckerConfig.Mode.DOM, config.mode)
        assertEquals("#list a", config.listSelector)
        assertEquals(12L, config.intervalHours)
        assertEquals("chapters", config.listPath)
    }

    @Test
    fun jsonConfigAppliesDeclaredFields() {
        val config = CheckerConfig.fromManifest(
            JSONObject(
                """
                {"checker":{
                  "mode":"json",
                  "endpoint":"https://a.com/api?u={url}",
                  "listPath":"data.items",
                  "numberField":"n",
                  "urlField":"href",
                  "titleField":"name"
                }}
                """.trimIndent(),
            ),
        )!!
        assertEquals(CheckerConfig.Mode.JSON, config.mode)
        assertEquals("data.items", config.listPath)
        assertEquals("n", config.numberField)
        assertEquals("href", config.urlField)
        assertEquals("name", config.titleField)
    }

    @Test
    fun expandEncodesTheItemUrl() {
        assertEquals(
            "https://a.com/api?u=https%3A%2F%2Fa.com%2Fmanga%2Fx",
            CheckerConfig.expand("https://a.com/api?u={url}", "https://a.com/manga/x"),
        )
        assertEquals("plain", CheckerConfig.expand("plain", "https://a.com"))
    }

    @Test
    fun parseNumberUsesCustomRegexThenDefault() {
        val custom = Regex("""Cap[íi]tulo\s+([0-9]+(?:[.,][0-9]+)?)""")
        assertEquals(12.5f, CheckerConfig.parseNumber("Capítulo 12,5", custom)!!)
        assertEquals(7f, CheckerConfig.parseNumber("Capítulo 7", custom)!!)
        assertEquals(3.5f, CheckerConfig.parseNumber("Cap 3,5 revisado", null)!!)
        assertNull(CheckerConfig.parseNumber("sin número", null))
    }
}
