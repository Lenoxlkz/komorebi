package app.komorebi.core.plugin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** §9.7 per-plugin settings persistence (issue #16). */
class PluginSettingsTest {

    @Test
    fun defaultHasEveryOverrideNull() {
        val settings = PluginSettings.DEFAULT
        assertNull(settings.thirdPartyCookies)
        assertNull(settings.userAgent)
        assertNull(settings.adblock)
        assertNull(settings.checkIntervalHours)
        assertEquals("{}", settings.toJson())
    }

    @Test
    fun roundTripsEveryField() {
        val settings = PluginSettings(
            thirdPartyCookies = true,
            userAgent = "Mozilla/5.0 KomorebiTest",
            adblock = false,
            checkIntervalHours = 48L,
        )
        val restored = PluginSettings.fromJson(settings.toJson())
        assertEquals(settings, restored)
    }

    @Test
    fun emptyAndNullAreDefaults() {
        assertEquals(PluginSettings.DEFAULT, PluginSettings.fromJson(null))
        assertEquals(PluginSettings.DEFAULT, PluginSettings.fromJson(""))
        assertEquals(PluginSettings.DEFAULT, PluginSettings.fromJson("{}"))
    }

    @Test
    fun corruptJsonFallsBackToDefaults() {
        assertEquals(PluginSettings.DEFAULT, PluginSettings.fromJson("not json at all"))
    }

    @Test
    fun unknownKeysDoNotBreakParsing() {
        val json = """{"thirdPartyCookies": false, "futureField": 42}"""
        val settings = PluginSettings.fromJson(json)
        assertFalse(settings.thirdPartyCookies!!)
        assertNull(settings.userAgent)
    }

    @Test
    fun intervalSurvivesAsLong() {
        val settings = PluginSettings.fromJson("""{"checkIntervalHours": 6}""")
        assertEquals(6L, settings.checkIntervalHours)
    }
}
