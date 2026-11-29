package app.komorebi.ui.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.komorebi.core.data.db.CategoryEntity
import app.komorebi.core.data.db.CheckerState
import app.komorebi.core.data.db.ItemEntity
import app.komorebi.core.data.db.ItemStatus
import app.komorebi.core.data.db.ItemType
import app.komorebi.core.data.db.LibrarySort
import app.komorebi.core.data.db.PluginEntity
import app.komorebi.ui.common.checkerStateLabel
import coil3.compose.AsyncImage
import kotlinx.coroutines.flow.Flow

/**
 * Library screen (spec §9.3, issue #9): "Continue" row, cover grid with
 * unread badges, filters/sort and quick edit — fully offline from Room.
 * `onOpenItem` launches the item's web session (#10).
 */
@Composable
fun HomeScreen(onOpenItem: (ItemEntity) -> Unit = {}, modifier: Modifier = Modifier) {
    val viewModel: LibraryViewModel = viewModel(factory = LibraryViewModel.Factory)
    val items by viewModel.items.collectAsState()
    val continueItem by viewModel.continueItem.collectAsState()
    val filters by viewModel.filters.collectAsState()
    val categories by viewModel.categories.collectAsState()
    val plugins by viewModel.plugins.collectAsState()

    HomeContent(
        items = items,
        continueItem = continueItem,
        filters = filters,
        plugins = plugins,
        categories = categories,
        assignedIds = viewModel::assignedCategoryIds,
        onFilterChange = { viewModel.filters.value = it },
        onSetFavorite = viewModel::setFavorite,
        onSetStatus = viewModel::setStatus,
        onToggleCategory = viewModel::toggleCategory,
        onCreateCategory = viewModel::createCategory,
        onDeleteItem = viewModel::deleteItem,
        onOpenItem = onOpenItem,
        modifier = modifier,
    )
}

@Composable
fun HomeContent(
    items: List<LibraryItemUiModel>,
    continueItem: ItemEntity?,
    filters: LibraryFilters,
    plugins: List<PluginEntity>,
    categories: List<CategoryEntity>,
    assignedIds: (Long) -> Flow<List<Long>>,
    onFilterChange: (LibraryFilters) -> Unit,
    onSetFavorite: (Long, Boolean) -> Unit,
    onSetStatus: (Long, ItemStatus) -> Unit,
    onToggleCategory: (Long, Long, Boolean) -> Unit,
    onCreateCategory: (String) -> Unit,
    onDeleteItem: (Long) -> Unit,
    onOpenItem: (ItemEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    var editing by remember { mutableStateOf<ItemEntity?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }

    Box(modifier.fillMaxSize()) {
        if (items.isEmpty()) {
            EmptyLibrary(hasFilters = hasActiveFilters(filters))
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(110.dp),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                continueItem?.let { entry ->
                    item(key = "continue", span = { GridItemSpan(maxLineSpan) }) {
                        ContinueCard(item = entry, onClick = { onOpenItem(entry) })
                    }
                }
                item(key = "filters", span = { GridItemSpan(maxLineSpan) }) {
                    FilterRow(filters = filters, plugins = plugins, onFilterChange = onFilterChange)
                }
                items(items, key = { it.item.id }) { model ->
                    ItemCard(
                        model = model,
                        onClick = { onOpenItem(model.item) },
                        onLongPress = { editing = model.item },
                    )
                }
            }
        }

        editing?.let { target ->
            QuickEditSheet(
                item = target,
                categories = categories,
                assignedIds = assignedIds(target.id),
                onDismiss = { editing = null },
                onSetFavorite = { onSetFavorite(target.id, it) },
                onSetStatus = { onSetStatus(target.id, it) },
                onToggleCategory = { categoryId, assign ->
                    onToggleCategory(target.id, categoryId, assign)
                },
                onCreateCategory = onCreateCategory,
                onRequestDelete = { confirmDelete = true },
            )
        }

        if (confirmDelete && editing != null) {
            AlertDialog(
                onDismissRequest = { confirmDelete = false },
                title = { Text("¿Eliminar \"${editing?.title}\"?") },
                text = {
                    Text(
                        "Se quita de la biblioteca junto con sus capítulos registrados. " +
                            "Los datos y la sesión del sitio no se tocan.",
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        editing?.let { onDeleteItem(it.id) }
                        confirmDelete = false
                        editing = null
                    }) { Text("Eliminar") }
                },
                dismissButton = {
                    TextButton(onClick = { confirmDelete = false }) { Text("Cancelar") }
                },
            )
        }
    }
}

private fun hasActiveFilters(filters: LibraryFilters): Boolean = filters.type != null ||
    filters.pluginId != null ||
    filters.status != null ||
    filters.favorite != null

@Composable
private fun EmptyLibrary(hasFilters: Boolean) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = if (hasFilters) "Sin resultados" else "Tu biblioteca está vacía",
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = if (hasFilters) {
                    "Ningún elemento cumple los filtros actuales."
                } else {
                    "Abre un sitio desde Plugins y guarda lo que quieras leer o ver."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ContinueCard(item: ItemEntity, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClick = onClick)
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoverImage(url = item.coverUrl, modifier = Modifier.width(56.dp).height(80.dp))
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Continuar",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            imageVector = Icons.Filled.PlayArrow,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ItemCard(model: LibraryItemUiModel, onClick: () -> Unit, onLongPress: () -> Unit) {
    val item = model.item
    Column(
        modifier = Modifier.combinedClickable(onClick = onClick, onLongClick = onLongPress),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            CoverImage(url = item.coverUrl, modifier = Modifier.fillMaxSize())
            if (item.favorite) {
                Icon(
                    imageVector = Icons.Filled.Star,
                    contentDescription = "Favorito",
                    tint = Color(0xFFFFB300),
                    modifier = Modifier.align(Alignment.TopStart).padding(4.dp),
                )
            }
            if (model.unread > 0) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.align(Alignment.TopEnd).padding(4.dp),
                ) {
                    Text(
                        text = badgeText(model.unread),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            // §9.7: the plugin's checker state surfaces wherever the item shows.
            if (model.checkerState != CheckerState.OK) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                    modifier = Modifier.align(Alignment.BottomStart).padding(4.dp),
                ) {
                    Text(
                        text = checkerStateLabel(model.checkerState),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (model.checkerState == CheckerState.DISABLED) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = item.title,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun badgeText(unread: Int): String = if (unread > 99) "99+" else unread.toString()

@Composable
private fun CoverImage(url: String?, modifier: Modifier = Modifier) {
    AsyncImage(
        model = url,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = modifier,
    )
}

@Composable
private fun FilterRow(
    filters: LibraryFilters,
    plugins: List<PluginEntity>,
    onFilterChange: (LibraryFilters) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MenuChip(
            selected = filters.type != null,
            label = filters.type?.let { typeLabel(it) } ?: "Tipo",
        ) { close ->
            DropdownMenuItem(
                text = { Text("Todos") },
                onClick = {
                    close()
                    onFilterChange(filters.copy(type = null))
                },
            )
            ItemType.entries.forEach { type ->
                DropdownMenuItem(
                    text = { Text(typeLabel(type)) },
                    onClick = {
                        close()
                        onFilterChange(filters.copy(type = type))
                    },
                )
            }
        }
        MenuChip(
            selected = filters.status != null,
            label = filters.status?.let { statusLabel(it) } ?: "Estado",
        ) { close ->
            DropdownMenuItem(
                text = { Text("Todos") },
                onClick = {
                    close()
                    onFilterChange(filters.copy(status = null))
                },
            )
            ItemStatus.entries.forEach { status ->
                DropdownMenuItem(
                    text = { Text(statusLabel(status)) },
                    onClick = {
                        close()
                        onFilterChange(filters.copy(status = status))
                    },
                )
            }
        }
        MenuChip(
            selected = filters.pluginId != null,
            label = plugins.firstOrNull { it.id == filters.pluginId }?.name ?: "Plugin",
        ) { close ->
            DropdownMenuItem(
                text = { Text("Todos") },
                onClick = {
                    close()
                    onFilterChange(filters.copy(pluginId = null))
                },
            )
            plugins.forEach { plugin ->
                DropdownMenuItem(
                    text = { Text(plugin.name) },
                    onClick = {
                        close()
                        onFilterChange(filters.copy(pluginId = plugin.id))
                    },
                )
            }
        }
        FilterChip(
            selected = filters.favorite == true,
            onClick = {
                onFilterChange(
                    filters.copy(favorite = if (filters.favorite == true) null else true),
                )
            },
            label = { Text("Favoritos") },
        )
        MenuChip(
            selected = true,
            label = "Orden: " + sortLabel(filters.sort),
        ) { close ->
            LibrarySort.entries.forEach { sort ->
                DropdownMenuItem(
                    text = { Text(sortLabel(sort)) },
                    onClick = {
                        close()
                        onFilterChange(filters.copy(sort = sort))
                    },
                )
            }
        }
    }
}

/** A [FilterChip] that opens a [DropdownMenu] with the caller's entries. */
@Composable
private fun MenuChip(
    selected: Boolean,
    label: String,
    entries: @Composable (close: () -> Unit) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            selected = selected,
            onClick = { expanded = true },
            label = { Text(label) },
            trailingIcon = { Icon(Icons.Filled.ArrowDropDown, contentDescription = null) },
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            entries { expanded = false }
        }
    }
}

fun typeLabel(type: ItemType): String = when (type) {
    ItemType.MANGA -> "Manga"
    ItemType.ANIME -> "Anime"
}

fun statusLabel(status: ItemStatus): String = when (status) {
    ItemStatus.NONE -> "Sin estado"
    ItemStatus.PENDING -> "Pendiente"
    ItemStatus.IN_PROGRESS -> "En curso"
    ItemStatus.COMPLETED -> "Completado"
}

fun sortLabel(sort: LibrarySort): String = when (sort) {
    LibrarySort.LAST_READ -> "Última lectura"
    LibrarySort.TITLE -> "Título"
    LibrarySort.NEWEST -> "Más nuevo"
}
