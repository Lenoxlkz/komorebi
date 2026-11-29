package app.komorebi.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.komorebi.KomorebiApplication
import app.komorebi.core.data.db.CategoryDao
import app.komorebi.core.data.db.CategoryEntity
import app.komorebi.core.data.db.ChapterDao
import app.komorebi.core.data.db.CheckerState
import app.komorebi.core.data.db.ItemCategoryCrossRefEntity
import app.komorebi.core.data.db.ItemEntity
import app.komorebi.core.data.db.ItemStatus
import app.komorebi.core.data.db.ItemType
import app.komorebi.core.data.db.LibraryDao
import app.komorebi.core.data.db.LibrarySort
import app.komorebi.core.data.db.PluginDao
import app.komorebi.core.data.db.PluginEntity
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** §9.3 filters + sort; null means "no filter". */
data class LibraryFilters(
    val type: ItemType? = null,
    val pluginId: String? = null,
    val status: ItemStatus? = null,
    val favorite: Boolean? = null,
    val sort: LibrarySort = LibrarySort.LAST_READ,
)

/** Grid model: an item plus its unseen-chapter badge and the plugin's checker state. */
data class LibraryItemUiModel(
    val item: ItemEntity,
    val unread: Int,
    val checkerState: CheckerState = CheckerState.OK,
)

/**
 * Offline library (spec §9.3, issue #9): filters/sorts over Room, the
 * "Continue" row, quick edit (favorite/status/categories) and delete.
 * Everything renders from Room + Coil disk cache — no network required.
 */
class LibraryViewModel(
    private val libraryDao: LibraryDao,
    private val categoryDao: CategoryDao,
    private val chapterDao: ChapterDao,
    private val pluginDao: PluginDao,
) : ViewModel() {

    val filters = MutableStateFlow(LibraryFilters())

    @OptIn(ExperimentalCoroutinesApi::class)
    val items: StateFlow<List<LibraryItemUiModel>> = filters
        .flatMapLatest { libraryItems(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val continueItem: StateFlow<ItemEntity?> = libraryDao.observeContinue()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val categories: StateFlow<List<CategoryEntity>> = categoryDao.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val plugins: StateFlow<List<PluginEntity>> = pluginDao.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private fun libraryItems(f: LibraryFilters): Flow<List<LibraryItemUiModel>> = combine(
        libraryDao.observeLibrary(f.type, f.pluginId, f.status, f.favorite, f.sort),
        chapterDao.observeUnreadCounts(),
        pluginDao.observeAll(),
    ) { list, unread, plugins ->
        val counts = unread.associate { it.itemId to it.count }
        val states = plugins.associate { it.id to it.checkerState }
        list.map {
            LibraryItemUiModel(
                item = it,
                unread = counts[it.id] ?: 0,
                // §9.7: the plugin's checker state surfaces wherever the item shows.
                checkerState = states[it.pluginId] ?: CheckerState.OK,
            )
        }
    }

    /** Cold flows for deterministic tests (stateIn hides the first emission). */
    internal fun itemsFlow(f: LibraryFilters): Flow<List<LibraryItemUiModel>> = libraryItems(f)

    internal fun continueFlow(): Flow<ItemEntity?> = libraryDao.observeContinue()

    fun assignedCategoryIds(itemId: Long): Flow<List<Long>> =
        categoryDao.observeAssignedCategoryIds(itemId)

    fun setFavorite(itemId: Long, favorite: Boolean) = viewModelScope.launch {
        libraryDao.getById(itemId)?.let { libraryDao.update(it.copy(favorite = favorite)) }
    }

    fun setStatus(itemId: Long, status: ItemStatus) = viewModelScope.launch {
        libraryDao.getById(itemId)?.let { libraryDao.update(it.copy(status = status)) }
    }

    fun toggleCategory(itemId: Long, categoryId: Long, assign: Boolean) = viewModelScope.launch {
        if (assign) {
            categoryDao.assign(ItemCategoryCrossRefEntity(itemId, categoryId))
        } else {
            categoryDao.unassign(itemId, categoryId)
        }
    }

    /** New categories append at the end of the manager order (§9.3). */
    fun createCategory(name: String) = viewModelScope.launch {
        val clean = name.trim()
        if (clean.isNotEmpty()) {
            categoryDao.insert(CategoryEntity(name = clean, order = categoryDao.nextOrder()))
        }
    }

    /** Delete happens only behind the quick-edit confirmation dialog (§9.3). */
    fun deleteItem(itemId: Long) = viewModelScope.launch { libraryDao.deleteById(itemId) }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]
                    ?: error("KomorebiApplication missing from CreationExtras")
                val db = (app as KomorebiApplication).database
                LibraryViewModel(
                    libraryDao = db.libraryDao(),
                    categoryDao = db.categoryDao(),
                    chapterDao = db.chapterDao(),
                    pluginDao = db.pluginDao(),
                )
            }
        }
    }
}
