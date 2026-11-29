package app.komorebi.ui.updates

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.komorebi.core.data.db.CheckerState
import app.komorebi.core.data.db.UpdateFeedRow
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay

/**
 * Updates feed (spec §9.6, issue #12): grouped by day, pull-to-refresh
 * triggers the §10.6 expedited check, unread rows can be marked read and a
 * plugin with a broken checker shows its entry as "unverified" — still
 * openable (§10.5).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpdatesScreen(
    onOpenItem: (pluginId: String, url: String, itemId: Long) -> Unit = { _, _, _ -> },
) {
    val viewModel: UpdatesViewModel = viewModel(factory = UpdatesViewModel.Factory)
    val sections by viewModel.sections.collectAsState()
    val unread by viewModel.unread.collectAsState()

    // §10.6 manual check is fire-and-forget (Worker); the indicator stops
    // after a grace period instead of tracking WorkManager internals.
    var refreshing by remember { mutableStateOf(false) }
    LaunchedEffect(refreshing) {
        if (refreshing) {
            delay(2_000)
            refreshing = false
        }
    }

    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = {
            refreshing = true
            viewModel.refresh()
        },
        modifier = Modifier.fillMaxSize(),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Novedades",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { viewModel.refresh() }) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Buscar novedades")
                }
                TextButton(
                    onClick = { viewModel.markAllRead() },
                    enabled = unread > 0,
                ) {
                    Text("Marcar todo")
                }
            }

            if (sections.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            Icons.Filled.Notifications,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.outline,
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text("Sin novedades por ahora")
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            "Cuando el checker detecte capítulos nuevos aparecerán aquí.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.outline,
                        )
                    }
                }
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    sections.forEach { section ->
                        item(
                            key = "header_${section.label}_${section.rows.firstOrNull()?.eventId}",
                        ) {
                            Text(
                                text = section.label,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                        }
                        items(section.rows, key = { it.eventId }) { row ->
                            FeedRowCard(
                                row = row,
                                onClick = {
                                    viewModel.markRead(row.eventId)
                                    val url = row.chapterUrl.ifBlank { row.itemUrl }
                                    onOpenItem(row.pluginId, url, row.itemId)
                                },
                                onMarkRead = { viewModel.markRead(row.eventId) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FeedRowCard(row: UpdateFeedRow, onClick: () -> Unit, onMarkRead: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.size(width = 52.dp, height = 72.dp),
            ) {
                if (row.coverUrl.isNullOrBlank()) {
                    // Cover placeholder: initials — core icon set has no image glyph.
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = row.itemTitle.take(1).uppercase(),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.outline,
                        )
                    }
                } else {
                    AsyncImage(
                        model = row.coverUrl,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = row.itemTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (row.read) FontWeight.Normal else FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = row.chapterTitle?.takeIf { it.isNotBlank() }
                        ?: "Capítulo ${formatChapterNumber(row.chapterNumber)}",
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (row.checkerState == CheckerState.UNVERIFIED) {
                    AssistChip(
                        onClick = onClick, // §10.5: still openable
                        label = { Text("Sin verificar") },
                    )
                }
            }
            IconButton(onClick = onMarkRead, enabled = !row.read) {
                Icon(
                    Icons.Filled.Done,
                    contentDescription = "Marcar leído",
                    tint = if (row.read) {
                        MaterialTheme.colorScheme.outline
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                )
            }
        }
    }
}

private fun formatChapterNumber(number: Float): String = if (number == number.toLong().toFloat()) {
    number.toLong().toString()
} else {
    number.toString()
}
