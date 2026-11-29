package app.komorebi.core.web

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.komorebi.core.plugin.PluginSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * §9.7 (issue #16): per-plugin settings merge over the manifest — an
 * explicit setting wins, null inherits; the blocklist rides along.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class SessionSetupSettingsTest {

    private lateinit var context: Context

    private val manifest = """
        {"id": "sitio-x", "name": "Sitio X", "version": 1, "type": "manga",
         "baseUrl": "https://sitiox.com",
         "matches": ["https://sitiox.com/*", "https://*.sitiox.com/*"],
         "icon": "icon.webp",
         "thirdPartyCookies": false,
         "block": ["ads.example.com", "*.tracker.net"]}
    """.trimIndent()

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
    }

    @Test
    fun withoutSettingsManifestStands() {
        val config = SessionSetup.forManifest(context, manifest)
        assertFalse(config.thirdPartyCookies)
        assertNull(config.userAgent)
        assertEquals(setOf("ads.example.com", "*.tracker.net"), config.block)
        assertEquals(setOf("https://sitiox.com/*", "https://*.sitiox.com/*"), config.matches)
    }

    @Test
    fun explicitSettingsOverrideManifest() {
        val settings = PluginSettings(
            thirdPartyCookies = true,
            userAgent = "KomorebiTest/1.0",
            adblock = false,
            checkIntervalHours = 48L,
        )
        val config = SessionSetup.forManifest(context, manifest, settings)
        assertTrue(config.thirdPartyCookies)
        assertEquals("KomorebiTest/1.0", config.userAgent)
    }

    @Test
    fun nullSettingInheritsManifestValue() {
        val config = SessionSetup.forManifest(context, manifest, PluginSettings.DEFAULT)
        assertFalse(config.thirdPartyCookies)
        assertNull(config.userAgent)
    }

    @Test
    fun manifestWithoutBlockYieldsEmptyBlocklist() {
        val bare = """{"id": "x", "matches": ["https://a.com/*"], "type": "manga",
             "baseUrl": "https://a.com"}"""
        assertTrue(SessionSetup.forManifest(context, bare).block.isEmpty())
    }
}
