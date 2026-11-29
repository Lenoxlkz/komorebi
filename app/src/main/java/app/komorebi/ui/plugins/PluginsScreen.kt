package app.komorebi.ui.plugins

import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.komorebi.KomorebiApplication
import app.komorebi.core.data.db.CheckerState
import app.komorebi.core.data.db.PluginEntity
import app.komorebi.core.plugin.PluginInstaller
import app.komorebi.core.web.AndroidWebKitRuntime
import app.komorebi.core.web.PluginProfiles
import app.komorebi.core.web.SessionSetup
import app.komorebi.ui.common.checkerStateLabel
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch
import java.io.File

/**
 * Plugin list (§9.7) — minimal F0 slice for #10's acceptance: installed
 * list, open the site, and local ZIP install. Full management (settings,
 * disable/delete dialogs, repo browser) is #11.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PluginsScreen(
    onOpenPlugin: (pluginId: String, url: String) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val app = context.applicationContext as KomorebiApplication
    val plugins by app.database.pluginDao().observeAll().collectAsState(initial = emptyList())
    // §9.6: per-plugin notification opt-in (DataStore, default off).
    val notifyIds by app.prefs.notifyEnabledPluginIds.collectAsState(initial = emptySet())
    val installer = remember { PluginInstaller(context, app.database) }
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var message by remember { mutableStateOf<String?>(null) }
    // §9.7 (issue #15): browse the signed repo from both empty and full states.
    var showRepoBrowser by remember { mutableStateOf(false) }
    // §9.7 (issue #16): per-plugin settings from each installed card.
    var showSettingsFor by remember { mutableStateOf<String?>(null) }
    val profiles = remember { PluginProfiles(AndroidWebKitRuntime()) }

    // §9.2/§13: POST_NOTIFICATIONS is requested in context — right here when
    // the user opts a plugin in — never during the tour. Denial keeps the
    // pref; UpdateNotifier's gate simply stays silent until it is granted.
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (!granted) message = "Sin permiso de notificaciones: actívalo en Ajustes"
    }

    fun toggleNotify(pluginId: String, on: Boolean) {
        if (
            on &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            permissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
        scope.launch { app.prefs.setNotifyPluginEnabled(pluginId, on) }
    }

    val pickZip = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = runCatching {
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: error("No se pudo leer el archivo ZIP")
                installer.installFromZip(bytes)
            }
            message = result.fold(
                onSuccess = { plugin -> "Plugin instalado: ${plugin.name}" },
                onFailure = { e -> "No se pudo instalar: ${e.message}" },
            )
        }
    }

    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            message = null
        }
    }

    Scaffold(
        modifier = modifier,
        topBar = { TopAppBar(title = { Text("Plugins") }) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (plugins.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = "No hay plugins instalados",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Instala un ZIP de plugin para abrir su sitio, " +
                            "guardar lo que te interese y leerlo sin conexión.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(16.dp))
                    Button(
                        onClick = { showRepoBrowser = true },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Explorar repositorio")
                    }
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = {
                            pickZip.launch(arrayOf("application/zip", "application/octet-stream"))
                        },
                    ) {
                        Text("Añadir plugin (ZIP)")
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item(key = "install") {
                        Button(
                            onClick = { showRepoBrowser = true },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Explorar repositorio")
                        }
                        Spacer(Modifier.height(8.dp))
                        Button(
                            onClick = {
                                pickZip.launch(
                                    arrayOf("application/zip", "application/octet-stream"),
                                )
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Añadir plugin (ZIP)")
                        }
                    }
                    items(plugins, key = { it.id }) { plugin ->
                        PluginCard(
                            plugin = plugin,
                            notifyEnabled = plugin.id in notifyIds,
                            onNotifyToggle = { on -> toggleNotify(plugin.id, on) },
                            onOpenSettings = { showSettingsFor = plugin.id },
                            onClick = {
                                if (!plugin.enabled) {
                                    // §7.3: disabled = no injection; the site
                                    // does not open from the card.
                                    message = "Plugin desactivado: actívalo en sus ajustes"
                                } else {
                                    // baseUrl lives in the installed manifest (§8.1).
                                    runCatching {
                                        SessionSetup.forPlugin(context, plugin.id)
                                    }.getOrNull()
                                        ?.let { setup -> onOpenPlugin(plugin.id, setup.baseUrl) }
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    if (showRepoBrowser) {
        RepoBrowserDialog(onClose = { showRepoBrowser = false })
    }

    val settingsPlugin = plugins.firstOrNull { it.id == showSettingsFor }
    if (showSettingsFor != null && settingsPlugin != null) {
        PluginSettingsDialog(
            plugin = settingsPlugin,
            notifyEnabled = settingsPlugin.id in notifyIds,
            onDismiss = { showSettingsFor = null },
            onDismissAll = { showSettingsFor = null },
            onSaveSettings = { settings ->
                scope.launch {
                    app.database.pluginDao().updateSettings(settingsPlugin.id, settings.toJson())
                }
            },
            onToggleEnabled = { on ->
                scope.launch { app.database.pluginDao().setEnabled(settingsPlugin.id, on) }
            },
            onToggleNotify = { on -> toggleNotify(settingsPlugin.id, on) },
            onClearSession = {
                scope.launch {
                    profiles.delete(settingsPlugin.id)
                    message = "Sesión y cookies borradas"
                }
            },
            fetchInventory = { app.database.pluginDao().inventoryFor(settingsPlugin.id) },
            onDeletePlugin = {
                scope.launch {
                    // §7.3/§9.4 full cascade: Room rows + plugin files + web profile.
                    installer.uninstall(settingsPlugin.id) { id -> profiles.delete(id) }
                    message = "Plugin eliminado"
                }
            },
        )
    }
}

@Composable
private fun PluginCard(
    plugin: PluginEntity,
    notifyEnabled: Boolean,
    onNotifyToggle: (Boolean) -> Unit,
    onOpenSettings: () -> Unit,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val iconFile = remember(plugin.id) {
        File(File(context.filesDir, "plugins"), plugin.id)
            .listFiles()
            ?.firstOrNull { it.extension == "webp" }
    }
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp)
                // §7.3: a disabled plugin dims but keeps its data visible.
                .alpha(if (plugin.enabled) 1f else 0.55f),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AsyncImage(
                model = iconFile,
                contentDescription = plugin.name,
                modifier = Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)),
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = plugin.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "v${plugin.version} · ${plugin.type}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // §9.7: the list shows the plugin's checker state (or the
                // disabled flag, which outranks it).
                if (!plugin.enabled) {
                    Text(
                        text = "Desactivada",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text(
                        text = checkerStateLabel(plugin.checkerState),
                        style = MaterialTheme.typography.labelSmall,
                        color = when (plugin.checkerState) {
                            CheckerState.OK -> MaterialTheme.colorScheme.primary
                            CheckerState.UNVERIFIED -> MaterialTheme.colorScheme.tertiary
                            CheckerState.DISABLED -> MaterialTheme.colorScheme.error
                        },
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "Notificar novedades",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(checked = notifyEnabled, onCheckedChange = onNotifyToggle)
                }
            }
            Spacer(Modifier.width(12.dp))
            Text(
                text = "Abrir",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            IconButton(onClick = onOpenSettings) {
                Icon(Icons.Filled.Settings, contentDescription = "Ajustes de ${plugin.name}")
            }
        }
    }
}
