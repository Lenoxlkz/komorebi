package app.komorebi.ui.home

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.komorebi.core.data.db.ItemEntity
import app.komorebi.core.data.db.ItemStatus
import app.komorebi.core.data.db.ItemType
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Grid, badges, filters and quick-edit interactions (spec §9.3, issue #9). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class HomeContentTest {

    @get:Rule
    val compose = createComposeRule()

    private fun item(
        id: Long,
        title: String,
        favorite: Boolean = false,
        status: ItemStatus = ItemStatus.NONE,
    ) = ItemEntity(
        id = id,
        pluginId = "sitio-x",
        url = "https://site/$title",
        type = ItemType.MANGA,
        title = title,
        coverUrl = null,
        favorite = favorite,
        status = status,
        lastUrl = null,
        lastPosition = null,
        totalPages = null,
        addedAt = 0L,
        lastReadAt = null,
    )

    private fun content(
        items: List<LibraryItemUiModel> = emptyList(),
        continueItem: ItemEntity? = null,
        filters: LibraryFilters = LibraryFilters(),
        onFilterChange: (LibraryFilters) -> Unit = {},
        onSetFavorite: (Long, Boolean) -> Unit = { _, _ -> },
        onSetStatus: (Long, ItemStatus) -> Unit = { _, _ -> },
        onOpenItem: (ItemEntity) -> Unit = {},
    ) {
        compose.setContent {
            HomeContent(
                items = items,
                continueItem = continueItem,
                filters = filters,
                plugins = emptyList(),
                categories = emptyList(),
                assignedIds = { flowOf(emptyList<Long>()) },
                onFilterChange = onFilterChange,
                onSetFavorite = onSetFavorite,
                onSetStatus = onSetStatus,
                onToggleCategory = { _, _, _ -> },
                onCreateCategory = {},
                onDeleteItem = {},
                onOpenItem = onOpenItem,
            )
        }
    }

    @Test
    fun emptyStateWithoutFiltersShowsLibraryCta() {
        content()

        compose.onNodeWithText("Tu biblioteca está vacía").assertIsDisplayed()
    }

    @Test
    fun emptyStateWithFiltersShowsNoResults() {
        content(filters = LibraryFilters(type = ItemType.MANGA))

        compose.onNodeWithText("Sin resultados").assertIsDisplayed()
    }

    @Test
    fun gridRendersTitlesBadgesAndContinueRow() {
        val old = item(3, "historia-progreso")
        content(
            items = listOf(
                LibraryItemUiModel(item(1, "bravo"), unread = 3),
                LibraryItemUiModel(item(2, "alpha"), unread = 0),
            ),
            continueItem = old,
        )

        compose.onNodeWithText("bravo").assertIsDisplayed()
        compose.onNodeWithText("alpha").assertIsDisplayed()
        compose.onNodeWithText("3").assertIsDisplayed()
        compose.onNodeWithText("Continuar").assertIsDisplayed()
        compose.onNodeWithText("historia-progreso").assertIsDisplayed()
    }

    @Test
    fun favoriteBadgeShownForFavoriteItems() {
        content(items = listOf(LibraryItemUiModel(item(1, "bravo", favorite = true), 0)))

        compose.onNodeWithContentDescription("Favorito").assertIsDisplayed()
    }

    @Test
    fun tapOpensItemAndFilterChipReportsChange() {
        val alpha = item(1, "alpha")
        var opened: ItemEntity? = null
        var changed: LibraryFilters? = null

        content(
            items = listOf(LibraryItemUiModel(alpha, 0)),
            onFilterChange = { changed = it },
            onOpenItem = { opened = it },
        )

        compose.onNodeWithText("alpha").performClick()
        compose.runOnIdle { assertEquals(alpha, opened) }

        compose.onNodeWithText("Favoritos").performClick()
        compose.runOnIdle { assertTrue(changed!!.favorite == true) }
    }

    @Test
    fun longPressOpensQuickEditAndStatusChipReports() {
        val bravo = item(1, "bravo")
        var statusChanges = 0

        content(
            items = listOf(LibraryItemUiModel(bravo, 0)),
            onSetStatus = { _, _ -> statusChanges++ },
        )

        compose.onNodeWithText("bravo").performTouchInput { longClick() }
        compose.onNodeWithText("Favorito").assertIsDisplayed()

        compose.onNodeWithText("En curso").performClick()
        compose.runOnIdle { assertEquals(1, statusChanges) }
        compose.onAllNodesWithText("Sin estado").assertCountEquals(1)
    }
}
