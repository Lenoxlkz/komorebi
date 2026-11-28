package app.komorebi.ui.home

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.komorebi.core.data.db.CategoryEntity
import app.komorebi.core.data.db.ItemEntity
import app.komorebi.core.data.db.ItemStatus
import kotlinx.coroutines.flow.Flow

/**
 * Long-press quick edit (spec §9.3): favorite, status, category assignment
 * and the delete entry point (delete itself needs the confirmation dialog,
 * owned by [HomeContent]).
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun QuickEditSheet(
    item: ItemEntity,
    categories: List<CategoryEntity>,
    assignedIds: Flow<List<Long>>,
    onDismiss: () -> Unit,
    onSetFavorite: (Boolean) -> Unit,
    onSetStatus: (ItemStatus) -> Unit,
    onToggleCategory: (categoryId: Long, assign: Boolean) -> Unit,
    onCreateCategory: (String) -> Unit,
    onRequestDelete: () -> Unit,
) {
    val assigned by assignedIds.collectAsState(initial = emptyList())
    var showNewCategory by remember { mutableStateOf(false) }
    var newCategoryName by remember { mutableStateOf("") }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp),
        ) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = item.favorite,
                    onClick = { onSetFavorite(!item.favorite) },
                    label = { Text("Favorito") },
                )
                ItemStatus.entries.forEach { status ->
                    FilterChip(
                        selected = item.status == status,
                        onClick = { onSetStatus(status) },
                        label = { Text(statusLabel(status)) },
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Text("Categorías", style = MaterialTheme.typography.titleSmall)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                categories.forEach { category ->
                    FilterChip(
                        selected = category.id in assigned,
                        onClick = { onToggleCategory(category.id, category.id !in assigned) },
                        label = { Text(category.name) },
                    )
                }
                FilterChip(
                    selected = false,
                    onClick = { showNewCategory = true },
                    label = { Text("+ Nueva") },
                )
            }
            Spacer(Modifier.height(12.dp))
            TextButton(onClick = onRequestDelete) {
                Text("Eliminar de la biblioteca", color = MaterialTheme.colorScheme.error)
            }
        }
    }

    if (showNewCategory) {
        AlertDialog(
            onDismissRequest = { showNewCategory = false },
            title = { Text("Nueva categoría") },
            text = {
                OutlinedTextField(
                    value = newCategoryName,
                    onValueChange = { newCategoryName = it },
                    label = { Text("Nombre") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    enabled = newCategoryName.isNotBlank(),
                    onClick = {
                        onCreateCategory(newCategoryName)
                        newCategoryName = ""
                        showNewCategory = false
                    },
                ) { Text("Crear") }
            },
            dismissButton = {
                TextButton(onClick = { showNewCategory = false }) { Text("Cancelar") }
            },
        )
    }
}
