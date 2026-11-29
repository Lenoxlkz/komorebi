package app.komorebi.ui.tour

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** §9.2: 5-page skippable pager, progress indicator, no permissions asked. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class TourScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private var done = false
    private var marked = false

    private fun content() {
        compose.setContent {
            TourScreen(
                onDone = { done = true },
                markTourDone = { marked = true },
            )
        }
    }

    @Test
    fun firstPageIsWelcomeWithSkipAndNext() {
        content()

        compose.onNodeWithText("Bienvenido a Komorebi").assertIsDisplayed()
        compose.onNodeWithText("Siguiente").assertIsDisplayed()
        compose.onNodeWithText("Saltar").assertIsDisplayed()
        compose.onAllNodesWithText("Empezar").assertCountEquals(0)
    }

    @Test
    fun skipFinishesTourAndMarksFlag() {
        content()

        compose.onNodeWithText("Saltar").performClick()
        compose.runOnIdle {
            assertTrue(done)
            assertTrue(marked)
        }
    }

    @Test
    fun nextAdvancesThroughAllFivePagesAndFinishMarks() {
        content()

        val pageTitles = listOf(
            "Bienvenido a Komorebi",
            "Instala un plugin",
            "Guarda desde cualquier sitio",
            "Novedades sin perseguirlas",
            "Todo a tu gusto",
        )
        repeat(pageTitles.size - 1) { step ->
            compose.onNodeWithText("Siguiente").performClick()
            compose.waitUntil(timeoutMillis = 5_000) {
                compose.onAllNodesWithText(pageTitles[step + 1])
                    .fetchSemanticsNodes()
                    .isNotEmpty()
            }
        }

        compose.onNodeWithText("Todo a tu gusto").assertIsDisplayed()
        // §9.2 invariant spelled out on the last page: no permissions here.
        compose.onAllNodesWithText(
            "Tema, tamaño de la parrilla, cada cuánto revisar y la sesión de cada " +
                "plugin. Sin permisos ahora: solo te los pediremos cuando actives " +
                "algo que los necesite.",
        ).assertCountEquals(1)
        compose.onAllNodesWithText("Empezar").assertCountEquals(1)

        compose.onNodeWithText("Empezar").performClick()
        compose.runOnIdle {
            assertTrue(done)
            assertTrue(marked)
        }
    }
}
