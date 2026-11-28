package app.komorebi.ui.web

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.komorebi.core.data.db.CategoryEntity
import app.komorebi.core.data.db.ItemStatus
import app.komorebi.ui.home.statusLabel
import coil3.compose.AsyncImage

/**
 * §9.4 save bottom sheet: favorite/status + categories → Item in Room.
 * `isDetail` marks the rich path (cover preview from detailDetected);
 * the plain path is the generic bookmark (URL + title + favicon).
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun SaveFromSiteSheet(
    title: String,
    coverUrl: String?,
    categories: List<CategoryEntity>,
    isDetail: Boolean,
    onDismiss: () -> Unit,
    onSave: (favorite: Boolean, status: ItemStatus, categoryIds: Set<Long>) -> Unit,
) {
    var favorite by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf(ItemStatus.NONE) }
    var selectedCategories by remember { mutableStateOf(setOf<Long>()) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp),
        ) {
            if (isDetail && coverUrl != null) {
                AsyncImage(
                    model = coverUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().height(120.dp).padding(bottom = 8.dp),
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = if (isDetail) {
                    "Página de detalle detectada"
                } else {
                    "Marcador genérico (sin reglas)"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = favorite,
                    onClick = { favorite = !favorite },
                    label = { Text("Favorito") },
                )
                ItemStatus.entries.forEach { option ->
                    FilterChip(
                        selected = status == option,
                        onClick = { status = option },
                        label = { Text(statusLabel(option)) },
                    )
                }
                categories.forEach { category ->
                    FilterChip(
                        selected = category.id in selectedCategories,
                        onClick = {
                            selectedCategories = if (category.id in selectedCategories) {
                                selectedCategories - category.id
                            } else {
                                selectedCategories + category.id
                            }
                        },
                        label = { Text(category.name) },
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = { onSave(favorite, status, selectedCategories) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Guardar")
            }
        }
    }
}
