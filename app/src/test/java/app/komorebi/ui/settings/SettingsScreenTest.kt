package app.komorebi.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.komorebi.KomorebiApplication
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** §9.8/§9.2: settings replays the tour by clearing `tour_done`. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class SettingsScreenTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun replayButtonClearsTourDoneFlag() = runBlocking {
        val app = RuntimeEnvironment.getApplication() as KomorebiApplication
        app.prefs.setTourDone(true)
        assertTrue(app.prefs.tourDone.first())

        compose.setContent { SettingsScreen() }
        compose.onNodeWithText("Ver el tour de nuevo").performClick()
        compose.waitForIdle()

        val flipped = kotlinx.coroutines.withTimeout(5_000) {
            app.prefs.tourDone.first { !it }
        }
        assertFalse(flipped)
        Unit
    }

    @Test
    fun backupSectionShowsExportAndRestoreEntries() {
        compose.setContent { SettingsScreen() }
        compose.onNodeWithText("Exportar copia de seguridad").assertExists()
        compose.onNodeWithText("Restaurar copia…").assertExists()
        compose.onNodeWithText(
            "Guarda o restaura tu biblioteca en un archivo JSON. " +
                "La copia NO incluye cookies ni sesiones de los sitios.",
        ).assertExists()
    }
}
