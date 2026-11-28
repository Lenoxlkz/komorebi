package app.komorebi.core.plugin

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

/** §7.2 required fields and §7.4 https-only rule for plugin manifests. */
class PluginManifestTest {

    /** Complete valid manifest; a pair with null removes that field (JSONObject semantics). */
    private fun json(vararg overrides: Pair<String, Any?>): String {
        val root = JSONObject()
        root.put("id", "sitio-x")
        root.put("name", "Sitio X")
        root.put("version", 4)
        root.put("type", "manga")
        root.put("baseUrl", "https://sitiox.com")
        root.put("matches", JSONArray().put("https://sitiox.com/*"))
        root.put("icon", "icon.webp")
        overrides.forEach { (key, value) -> root.put(key, value) }
        return root.toString()
    }

    private fun expectBad(reason: InstallRejectReason, json: String) {
        val thrown = assertThrows(PluginInstallException::class.java) {
            PluginManifestParser.parse(json)
        }
        assertEquals(reason, thrown.reason)
    }

    @Test
    fun parsesValidManifest() {
        val manifest = PluginManifestParser.parse(json())
        assertEquals("sitio-x", manifest.id)
        assertEquals("Sitio X", manifest.name)
        assertEquals(4, manifest.version)
        assertEquals("manga", manifest.type)
        assertEquals("https://sitiox.com", manifest.baseUrl)
        assertEquals(listOf("https://sitiox.com/*"), manifest.matches)
        assertEquals("icon.webp", manifest.icon)
        assertNull(manifest.userAgent)
        assertNull(manifest.searchUrl)
        assertNull(manifest.cssFile)
        assertNull(manifest.jsFile)
        assertEquals(false, manifest.thirdPartyCookies)
    }

    @Test
    fun parsesOptionalFields() {
        val manifest = PluginManifestParser.parse(
            json(
                "thirdPartyCookies" to true,
                "userAgent" to "Mozilla/5.0 X",
                "searchUrl" to "https://sitiox.com/search?q=%s",
                "css" to "style.css",
                "js" to "inject.js",
            ),
        )
        assertEquals(true, manifest.thirdPartyCookies)
        assertEquals("Mozilla/5.0 X", manifest.userAgent)
        assertEquals("https://sitiox.com/search?q=%s", manifest.searchUrl)
        assertEquals("style.css", manifest.cssFile)
        assertEquals("inject.js", manifest.jsFile)
    }

    @Test
    fun rejectsMissingRequiredFields() {
        expectBad(InstallRejectReason.BAD_MANIFEST, "{")
        expectBad(InstallRejectReason.BAD_MANIFEST, json("id" to null))
        expectBad(InstallRejectReason.BAD_MANIFEST, json("name" to null))
        expectBad(InstallRejectReason.BAD_MANIFEST, json("version" to null))
        expectBad(InstallRejectReason.BAD_MANIFEST, json("type" to null))
        expectBad(InstallRejectReason.BAD_MANIFEST, json("baseUrl" to null))
        expectBad(InstallRejectReason.BAD_MANIFEST, json("matches" to null))
        expectBad(InstallRejectReason.BAD_MANIFEST, json("icon" to null))
    }

    @Test
    fun rejectsInvalidFieldValues() {
        expectBad(InstallRejectReason.BAD_MANIFEST, json("version" to 0))
        expectBad(InstallRejectReason.BAD_MANIFEST, json("version" to "4"))
        expectBad(InstallRejectReason.BAD_MANIFEST, json("type" to "novela"))
        expectBad(InstallRejectReason.BAD_MANIFEST, json("baseUrl" to "http://sitiox.com"))
        expectBad(InstallRejectReason.BAD_MANIFEST, json("matches" to JSONArray()))
        expectBad(InstallRejectReason.BAD_MANIFEST, json("id" to "../evil"))
        expectBad(InstallRejectReason.BAD_MANIFEST, json("id" to "con espacio"))
    }

    @Test
    fun rejectsHttpMatches() {
        val matches = JSONArray().put("https://sitiox.com/*").put("http://legacy.sitiox.com/*")
        expectBad(InstallRejectReason.MATCHES_NOT_HTTPS, json("matches" to matches))
    }
}
