package app.komorebi.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.komorebi.KomorebiApplication
import app.komorebi.core.checker.CheckerWorker
import app.komorebi.core.data.prefs.KomorebiPrefs
import app.komorebi.core.repo.OfficialRepo
import kotlinx.coroutines.launch

/** §10.2 selectable global cadence; the per-plugin manifest can override. */
private val CHECKER_INTERVALS = listOf(6L, 12L, 24L)

/**
 * Settings (spec §9.8, issue #14). The tour replay entry (#8) plus the
 * "Novedades" section: global checker cadence (6/12/24 h) and the wifi-only
 * toggle — every change persists to prefs and **reschedules the WorkManager
 * periodic job** (§10.2: toggling is observably applied, UPDATE policy).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(modifier: Modifier = Modifier, onCheckForUpdates: () -> Unit = {}) {
    val context = LocalContext.current
    val app = context.applicationContext as KomorebiApplication
    val scope = rememberCoroutineScope()
    val intervalHours by app.prefs.checkerIntervalHours.collectAsState(
        initial = KomorebiPrefs.DEFAULT_CHECKER_INTERVAL_HOURS,
    )
    val wifiOnly by app.prefs.wifiOnly.collectAsState(initial = true)

    // §7.4 (issue #15): the plugin repo the browser reads; third-party URLs
    // are allowed behind an explicit warning. Hoisted so the dialog below
    // shares state with the section rendered inside the Scaffold.
    val currentRepoUrl by app.prefs.repoUrl.collectAsState(initial = null)
    val resolvedRepoUrl = currentRepoUrl?.takeIf { it.isNotBlank() } ?: OfficialRepo.INDEX_URL
    val isOfficial = resolvedRepoUrl == OfficialRepo.INDEX_URL
    var showThirdPartyDialog by remember { mutableStateOf(false) }

    fun applySchedule(hours: Long, wifi: Boolean) {
        // Persist first, then reschedule — UPDATE policy replaces the job.
        scope.launch {
            app.prefs.setCheckerIntervalHours(hours)
            app.prefs.setWifiOnly(wifi)
            CheckerWorker.schedule(context.applicationContext, hours, wifi)
        }
    }

    Scaffold(
        modifier = modifier,
        topBar = { TopAppBar(title = { Text("Ajustes") }) },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp)) {
            Text("Primeros pasos", style = MaterialTheme.typography.titleSmall)
            Text(
                text = "Repite el recorrido por las cinco pantallas del tour.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                onClick = { scope.launch { app.prefs.setTourDone(false) } },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Ver el tour de nuevo")
            }

            // §11 (issue #17): manual update check — bypasses the 24 h
            // throttle the open-check respects; the dialogs are root-level.
            Text("Actualizaciones", style = MaterialTheme.typography.titleSmall)
            Text(
                text = "La app busca novedades en GitHub Releases al abrirse (cada 24 h).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                onClick = onCheckForUpdates,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Buscar actualizaciones")
            }

            Text(
                text = "Novedades",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(top = 24.dp, bottom = 4.dp),
            )
            Text(
                text = "Cada cuánto se buscan capítulos nuevos (§10.2). " +
                    "Los plugins pueden traer su propio intervalo.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(
                    8.dp,
                ),
            ) {
                CHECKER_INTERVALS.forEach { hours ->
                    FilterChip(
                        selected = hours == intervalHours,
                        onClick = { applySchedule(hours, wifiOnly) },
                        label = { Text("$hours h") },
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Solo Wi-Fi")
                    Text(
                        text = "Revisa novedades solo en redes sin límite de datos " +
                            "y con la batería no baja.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = wifiOnly,
                    onCheckedChange = { wifi -> applySchedule(intervalHours, wifi) },
                )
            }

            // §7.4 (issue #15): repo section renders with the hoisted state.
            Text(
                text = "Repositorio de plugins",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(top = 24.dp, bottom = 4.dp),
            )
            Text(
                text = resolvedRepoUrl,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!isOfficial) {
                Text(
                    text = "Repositorio de terceros: no está firmado por el repo " +
                        "oficial. Los ZIPs se verifican solo contra el SHA-256 de su índice.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                TextButton(
                    onClick = { scope.launch { app.prefs.setRepoUrl(null) } },
                ) {
                    Text("Restaurar repo oficial")
                }
            }
            TextButton(onClick = { showThirdPartyDialog = true }) {
                Text(if (isOfficial) "Usar repo de terceros…" else "Cambiar repo de terceros…")
            }
        }
    }

    if (showThirdPartyDialog) {
        ThirdPartyRepoDialog(
            initial = if (resolvedRepoUrl == OfficialRepo.INDEX_URL) "" else resolvedRepoUrl,
            onDismiss = { showThirdPartyDialog = false },
            onSave = { url ->
                showThirdPartyDialog = false
                scope.launch { app.prefs.setRepoUrl(url.ifBlank { null }) }
            },
        )
    }
}

/**
 * §7.4: adding a third-party repo URL requires the explicit "not signed by
 * the official repo" warning before it is accepted; https-only, blank = back
 * to the official repo.
 */
@Composable
private fun ThirdPartyRepoDialog(
    initial: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var url by remember { mutableStateOf(initial) }
    val invalid = url.isNotBlank() && !url.trim().startsWith("https://")
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Repo de terceros") },
        text = {
            Column {
                Text(
                    text = "Atención: los plugins de este repositorio no están " +
                        "firmados por el repo oficial. Komorebi los verificará solo " +
                        "contra el SHA-256 publicado en su propio índice. Usa URLs de " +
                        "confianza.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    placeholder = { Text(OfficialRepo.INDEX_URL) },
                    singleLine = true,
                    isError = invalid,
                    supportingText = {
                        if (invalid) {
                            Text("La URL debe empezar por https:// (§7.4)")
                        } else {
                            Text("Déjalo vacío para volver al repo oficial.")
                        }
                    },
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = !invalid,
                onClick = { onSave(url.trim()) },
            ) { Text("Guardar") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        },
    )
}
