package app.komorebi.core.checker

import app.komorebi.core.plugin.PluginSettings
import org.junit.Assert.assertEquals
import org.junit.Test

/** §9.7 (issue #16): per-plugin interval overrides the manifest cadence. */
class CheckerSettingsTest {

    private val config = CheckerConfig(
        mode = CheckerConfig.Mode.JSON,
        endpoint = "https://sitiox.com/api/list",
        listPath = null,
        numberField = "number",
        urlField = "url",
        titleField = "title",
        listSelector = null,
        numberRegex = null,
        intervalHours = 12L,
    )

    @Test
    fun settingsIntervalOverridesManifest() {
        val merged = withSettings(config, PluginSettings(checkIntervalHours = 48L))
        assertEquals(48L, merged.intervalHours)
    }

    @Test
    fun nullSettingKeepsManifestInterval() {
        assertEquals(config, withSettings(config, PluginSettings.DEFAULT))
        assertEquals(12L, withSettings(config, PluginSettings.DEFAULT).intervalHours)
    }
}
