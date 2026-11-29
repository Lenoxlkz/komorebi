package app.komorebi.ui.plugins

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.komorebi.core.data.db.PluginEntity
import app.komorebi.core.data.db.PluginInventory
import app.komorebi.core.plugin.PluginSettings

/**
 * Per-plugin settings (spec §9.7, issue #16): cookies, UA, adblock, check
 * cadence, notifications, clear session — and the strictly separated
 * destructive paths. Disable keeps data (§7.3); Delete asks for the exact
 * inventory first (§9.4: no silent deletes) and runs the full cascade.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PluginSettingsDialog(
    plugin: PluginEntity,
    notifyEnabled: Boolean,
    onDismiss: () -> Unit,
    onDismissAll: () -> Unit,
    onSaveSettings: (PluginSettings) -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onToggleNotify: (Boolean) -> Unit,
    onClearSession: () -> Unit,
    fetchInventory: suspend () -> PluginInventory,
    onDeletePlugin: () -> Unit,
) {
    val saved = remember(plugin.id) { PluginSettings.fromJson(plugin.settingsJson) }
    var cookies by remember { mutableStateOf(saved.thirdPartyCookies) }
    var userAgent by remember { mutableStateOf(saved.userAgent.orEmpty()) }
    var adblock by remember { mutableStateOf(saved.adblock) }
    var interval by remember { mutableStateOf(saved.checkIntervalHours) }
    var showClearSessionConfirm by remember { mutableStateOf(false) }
    var showDeleteInventory by remember { mutableStateOf(false) }

    val draft = PluginSettings(
        thirdPartyCookies = cookies,
        userAgent = userAgent.trim().ifBlank { null },
        adblock = adblock,
        checkIntervalHours = interval,
    )
    val dirty = draft != saved

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize()) {
                TopAppBar(
                    title = { Text("Ajustes · ${plugin.name}") },
                    actions = {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Filled.Close, contentDescription = "Cerrar")
                        }
                    },
                )
                Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    SettingsSection("Estado") {
                        ToggleRow(
                            title = "Plugin activo",
                            subtitle = "Sin inyección ni revisiones; " +
                                "los datos quedan intactos (§7.3)",
                            checked = plugin.enabled,
                            onChange = onToggleEnabled,
                        )
                        ToggleRow(
                            title = "Notificar novedades",
                            subtitle = "Aviso cuando el checker encuentra capítulos nuevos",
                            checked = notifyEnabled,
                            onChange = onToggleNotify,
                        )
                    }

                    SettingsSection("Sesión y red") {
                        val cookiesHint = if (saved.thirdPartyCookies == null) {
                            "el valor por defecto (desactivadas)"
                        } else {
                            "activarlas"
                        }
                        ToggleRow(
                            title = "Cookies de terceros",
                            subtitle = "El manifiesto pide $cookiesHint; " +
                                "este ajuste la sobreescribe",
                            checked = cookies ?: false,
                            onChange = { cookies = it },
                        )
                        ToggleRow(
                            title = "Bloquear anuncios",
                            subtitle = "Filtra las URLs de la lista 'block' del manifiesto",
                            checked = adblock ?: true,
                            onChange = { adblock = it },
                        )
                        OutlinedTextField(
                            value = userAgent,
                            onValueChange = { userAgent = it },
                            placeholder = { Text("Predeterminado del sistema") },
                            label = { Text("User-Agent personalizado") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().padding(
                                horizontal = 16.dp,
                                vertical = 4.dp,
                            ),
                        )
                        TextButton(onClick = { showClearSessionConfirm = true }) {
                            Text("Limpiar sesión y cookies")
                        }
                    }

                    SettingsSection("Revisión de novedades") {
                        Text(
                            text = "Cada cuánto revisar este plugin " +
                                "(sobreescribe el global de 6/12/24 h)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            IntervalChip("Global", interval == null) { interval = null }
                            IntervalChip("6 h", interval == 6L) { interval = 6L }
                            IntervalChip("12 h", interval == 12L) { interval = 12L }
                            IntervalChip("24 h", interval == 24L) { interval = 24L }
                            IntervalChip("48 h", interval == 48L) { interval = 48L }
                        }
                    }

                    SettingsSection("Zona de riesgo") {
                        Text(
                            text = "Eliminar borra items, capítulos, eventos, " +
                                "historial y la sesión del sitio. " +
                                "Desactivar solo apaga el plugin.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        )
                        TextButton(
                            onClick = { showDeleteInventory = true },
                            colors = androidx.compose.material3.ButtonDefaults.textButtonColors(
                                contentColor = MaterialTheme.colorScheme.error,
                            ),
                        ) {
                            Text("Eliminar plugin…")
                        }
                    }

                    Spacer(Modifier.height(16.dp))
                    Button(
                        onClick = { onSaveSettings(draft) },
                        enabled = dirty,
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                    ) {
                        Text(if (dirty) "Guardar cambios" else "Sin cambios")
                    }
                }
            }
        }
    }

    if (showClearSessionConfirm) {
        AlertDialog(
            onDismissRequest = { showClearSessionConfirm = false },
            title = { Text("¿Limpiar la sesión?") },
            text = {
                Text(
                    "Se borrarán las cookies, el almacenamiento y el perfil de " +
                        "navegación de ${plugin.name}. Los items guardados no se tocan.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showClearSessionConfirm = false
                    onClearSession()
                }) { Text("Limpiar") }
            },
            dismissButton = {
                TextButton(onClick = { showClearSessionConfirm = false }) { Text("Cancelar") }
            },
        )
    }

    if (showDeleteInventory) {
        var inventory by remember { mutableStateOf<PluginInventory?>(null) }
        LaunchedEffect(plugin.id) { inventory = fetchInventory() }
        AlertDialog(
            onDismissRequest = { showDeleteInventory = false },
            title = { Text("Eliminar ${plugin.name}") },
            text = {
                val inv = inventory
                if (inv == null) {
                    Text("Contando…")
                } else {
                    Text(
                        "Se eliminarán permanentemente: ${inv.items} items guardados, " +
                            "${inv.chapters} capítulos, ${inv.events} eventos de actualización, " +
                            "${inv.history} registros de historial, los archivos del plugin y " +
                            "la sesión/cookies de este sitio. Esta acción no se puede deshacer.",
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = inventory != null,
                    onClick = {
                        showDeleteInventory = false
                        onDeletePlugin()
                        onDismissAll()
                    },
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                    ),
                ) { Text("Eliminar definitivamente") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteInventory = false }) { Text("Cancelar") }
            },
        )
    }
}

/** §9.7 list semantics: the dialog is reachable from every installed card. */
@Composable
private fun SettingsSection(
    title: String,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        content()
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun IntervalChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(selected = selected, onClick = onClick, label = { Text(label) })
}
