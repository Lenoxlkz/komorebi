package app.komorebi.ui.web

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.komorebi.core.data.db.CategoryEntity
import app.komorebi.core.data.db.ItemStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** §9.4 save sheet: favorite/status/categories → save callback (issue #10). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class SaveFromSiteSheetTest {

    @get:Rule
    val compose = createComposeRule()

    private val categories = listOf(
        CategoryEntity(id = 1, name = "Favoritos", order = 0),
        CategoryEntity(id = 2, name = "Lectura", order = 1),
    )

    private fun content(
        isDetail: Boolean = true,
        onSave: (Boolean, ItemStatus, Set<Long>) -> Unit = { _, _, _ -> },
    ) {
        compose.setContent {
            SaveFromSiteSheet(
                title = "Obra A",
                coverUrl = null,
                categories = categories,
                isDetail = isDetail,
                onDismiss = {},
                onSave = onSave,
            )
        }
    }

    @Test
    fun detailPathShowsHintAndSaveButton() {
        content(isDetail = true)

        compose.onNodeWithText("Obra A").assertIsDisplayed()
        compose.onNodeWithText("Página de detalle detectada").assertIsDisplayed()
        // The button can sit below Robolectric's small viewport — presence is
        // what the flow needs; performClick works via semantics.
        compose.onAllNodesWithText("Guardar").assertCountEquals(1)
    }

    @Test
    fun plainPathShowsBookmarkHint() {
        content(isDetail = false)

        compose.onNodeWithText("Marcador genérico (sin reglas)").assertIsDisplayed()
    }

    @Test
    fun selectionsAreReportedToSave() {
        var savedFavorite: Boolean? = null
        var savedStatus: ItemStatus? = null
        var savedCategories: Set<Long>? = null

        content(
            onSave = { favorite, status, categories ->
                savedFavorite = favorite
                savedStatus = status
                savedCategories = categories
            },
        )

        compose.onNodeWithText("Favorito").performClick()
        compose.onNodeWithText("En curso").performClick()
        compose.onNodeWithText("Lectura").performClick()
        compose.onNodeWithText("Guardar").performClick()

        compose.runOnIdle {
            assertTrue(savedFavorite == true)
            assertEquals(ItemStatus.IN_PROGRESS, savedStatus)
            assertEquals(setOf(2L), savedCategories)
        }
    }

    @Test
    fun defaultStateIsUnselected() {
        var called = false
        content(onSave = { favorite, status, _ ->
            called = true
            assertFalse(favorite)
            assertEquals(ItemStatus.NONE, status)
        })

        compose.onNodeWithText("Guardar").performClick()
        compose.runOnIdle { assertTrue(called) }
    }
}
