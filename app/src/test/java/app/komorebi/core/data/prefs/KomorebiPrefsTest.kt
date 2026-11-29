package app.komorebi.core.data.prefs

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Path

/** Defaults and write/read round trip for the §6 preference keys. */
class KomorebiPrefsTest {

    private lateinit var scope: CoroutineScope
    private lateinit var dir: Path

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("komorebi-prefs")
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    }

    @After
    fun tearDown() {
        scope.cancel()
        dir.toFile().deleteRecursively()
    }

    private fun newPrefs(): KomorebiPrefs = KomorebiPrefs(
        PreferenceDataStoreFactory.create(scope = scope) {
            dir.resolve("test.preferences_pb").toFile()
        },
    )

    @Test
    fun defaultsThenRoundTrip() = runTest {
        val prefs = newPrefs()

        assertFalse(prefs.tourDone.first())
        assertEquals(ThemeMode.SYSTEM, prefs.theme.first())
        assertEquals(3, prefs.gridSize.first())
        assertEquals(6L, prefs.checkerIntervalHours.first())
        assertTrue(prefs.wifiOnly.first())
        assertNull(prefs.repoUrl.first())
        assertEquals(0L, prefs.lastAppUpdateCheck.first())
        assertEquals(0L, prefs.lastManualCheck.first())
        assertFalse(prefs.notifUpdatesEnabled.first())
        assertFalse(prefs.notifAppEnabled.first())

        prefs.setTourDone(true)
        prefs.setTheme(ThemeMode.DARK)
        prefs.setGridSize(5)
        prefs.setCheckerIntervalHours(12L)
        prefs.setWifiOnly(false)
        prefs.setRepoUrl("https://plugins.komorebi.app/repo.json")
        prefs.setLastAppUpdateCheck(1234L)
        prefs.setLastManualCheck(4321L)
        prefs.setNotifUpdatesEnabled(true)
        prefs.setNotifAppEnabled(true)

        assertTrue(prefs.tourDone.first())
        assertEquals(ThemeMode.DARK, prefs.theme.first())
        assertEquals(5, prefs.gridSize.first())
        assertEquals(12L, prefs.checkerIntervalHours.first())
        assertFalse(prefs.wifiOnly.first())
        assertEquals("https://plugins.komorebi.app/repo.json", prefs.repoUrl.first())
        assertEquals(1234L, prefs.lastAppUpdateCheck.first())
        assertEquals(4321L, prefs.lastManualCheck.first())
        assertTrue(prefs.notifUpdatesEnabled.first())
        assertTrue(prefs.notifAppEnabled.first())

        prefs.setRepoUrl(null)
        assertNull(prefs.repoUrl.first())
    }

    @Test
    fun perPluginNotifyOptInDefaultsOffAndRoundTrips() = runTest {
        val prefs = newPrefs()

        assertFalse(prefs.notifyPluginEnabled("p1").first())
        assertEquals(emptySet<String>(), prefs.notifyEnabledPluginIds.first())

        prefs.setNotifyPluginEnabled("p1", true)
        prefs.setNotifyPluginEnabled("p2", false)

        assertTrue(prefs.notifyPluginEnabled("p1").first())
        assertFalse(prefs.notifyPluginEnabled("p2").first())
        assertEquals(setOf("p1"), prefs.notifyEnabledPluginIds.first())

        prefs.setNotifyPluginEnabled("p1", false)
        assertEquals(emptySet<String>(), prefs.notifyEnabledPluginIds.first())
    }
}
