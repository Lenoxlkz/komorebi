package app.komorebi.core.checker

import app.komorebi.core.web.AndroidWebKitRuntime
import app.komorebi.core.web.PluginProfiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** json/rss parsers (spec §10.1): fields, defaults, honest skips. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CheckersTest {

    private val jsonConfig = CheckerConfig(
        mode = CheckerConfig.Mode.JSON,
        endpoint = null,
        listPath = "chapters",
        numberField = "number",
        urlField = "url",
        titleField = "title",
        listSelector = null,
        numberRegex = null,
        intervalHours = null,
    )

    @Test
    fun jsonParsesFlatList() {
        val body = """
            {"chapters":[
              {"number":12,"url":"https://a.com/c/12","title":"Doce"},
              {"number":"11.5","url":"https://a.com/c/11-5","title":""}
            ]}
        """.trimIndent()

        val candidates = JsonChecker.parse(body, jsonConfig)

        assertEquals(2, candidates.size)
        assertEquals(12f, candidates[0].number)
        assertEquals("https://a.com/c/12", candidates[0].url)
        assertEquals("Doce", candidates[0].title)
        assertEquals(11.5f, candidates[1].number)
        assertNull(candidates[1].title)
    }

    @Test
    fun jsonNavigatesNestedListPathAndSkipsBadEntries() {
        val config = jsonConfig.copy(listPath = "data.items")
        val body = """
            {"data":{"items":[
              {"number":3,"url":"https://a.com/3","title":"Tres"},
              {"number":4},
              {"url":"https://a.com/5","title":"sin numero"},
              {"number":6,"url":"https://a.com/6"}
            ]}}
        """.trimIndent()

        val candidates = JsonChecker.parse(body, config)

        assertEquals(2, candidates.size)
        assertEquals("https://a.com/3", candidates[0].url)
        assertEquals("https://a.com/6", candidates[1].url)
    }

    @Test
    fun rssParsesItemsAndExtractsNumbers() {
        val body = """
            <rss version="2.0"><channel>
              <item>
                <title>Obra Capítulo 10.5</title>
                <link>https://a.com/c/10-5</link>
              </item>
              <item>
                <title>Sin número en el título</title>
                <link>https://a.com/c/x</link>
              </item>
              <item>
                <title>Capítulo 9</title>
                <link href="https://a.com/c/9"/>
              </item>
            </channel></rss>
        """.trimIndent()

        val candidates = RssChecker.parse(body, jsonConfig.copy(mode = CheckerConfig.Mode.RSS))

        assertEquals(2, candidates.size)
        assertEquals(10.5f, candidates[0].number)
        assertEquals("https://a.com/c/10-5", candidates[0].url)
        assertEquals(9f, candidates[1].number)
        assertEquals("https://a.com/c/9", candidates[1].url)
    }

    @Test
    fun domExtractScriptEmbedsTheSelector() {
        val domChecker = DomChecker(PluginProfiles(AndroidWebKitRuntime()))
        val script = domChecker.buildExtractScript(
            jsonConfig.copy(mode = CheckerConfig.Mode.DOM, listSelector = "#lista > a"),
        )
        assertTrue(script.contains("querySelectorAll(\"#lista > a\")"))
        assertTrue(script.contains("JSON.stringify"))
    }
}
