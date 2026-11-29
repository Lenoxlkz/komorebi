package app.komorebi.ui.web

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.komorebi.KomorebiApplication
import app.komorebi.core.data.SaveFromSite
import app.komorebi.core.data.db.PluginEntity
import app.komorebi.core.data.pluginTypeToItemType
import app.komorebi.core.plugin.PluginSettings
import app.komorebi.core.reader.ReaderPrewarmer
import app.komorebi.core.web.BridgeDispatcher
import app.komorebi.core.web.DetailPayload
import app.komorebi.core.web.SessionSetup
import app.komorebi.core.web.WebEngine
import app.komorebi.core.web.WebSession
import kotlinx.coroutines.launch

/**
 * Web session screen (§8.1/§9.4, issue #10): hosts the per-plugin WebView,
 * raises the native Save FAB with a rich save on `detailDetected` and the
 * generic-bookmark fallback everywhere else (§9.4: saving never fully
 * breaks), and records honest progress/history for items opened from the
 * library. `itemId != null` means it was opened from the library.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WebSessionScreen(
    pluginId: String,
    url: String,
    itemId: Long?,
    onBack: () -> Unit,
    onOpenReader: (pluginId: String, url: String) -> Unit = { _, _ -> },
    onOpenPlayer: (pluginId: String, url: String) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val app = context.applicationContext as KomorebiApplication
    val database = app.database
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    // A missing/broken manifest only disables the session — never the app.
    // §9.7 (issue #16): per-plugin settings (cookies/UA/adblock) ride on top
    // of the manifest, and a disabled plugin keeps the session usable but
    // without injection or bridge (§7.3).
    val pluginEntity = remember(pluginId) { mutableStateOf<PluginEntity?>(null) }
    LaunchedEffect(pluginId) {
        pluginEntity.value = database.pluginDao().getById(pluginId)
    }
    val settings = pluginEntity.value?.let { PluginSettings.fromJson(it.settingsJson) }
    val setup = remember(pluginId, settings) {
        runCatching { SessionSetup.forPlugin(context, pluginId, settings) }.getOrNull()
    }
    val injectionEnabled = pluginEntity.value?.enabled ?: true

    if (setup == null) {
        Scaffold(topBar = { SessionTopBar(title = pluginId, onBack = onBack) }) { padding ->
            Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                Text("El plugin ya no está instalado.")
            }
        }
        return
    }

    val save = remember { SaveFromSite(database) }
    var detail by remember { mutableStateOf<DetailPayload?>(null) }
    var pageTitle by remember { mutableStateOf("") }
    var pageUrl by remember { mutableStateOf(url) }
    var showSaveSheet by remember { mutableStateOf(false) }
    var savedTick by remember { mutableStateOf(0) }

    val dispatcher = remember(pluginId) {
        BridgeDispatcher(
            matches = setup.matches,
            onDetailDetected = { payload -> detail = payload },
            onProgress = { payload ->
                val position = payload.position?.takeIf { !it.isNaN() }?.toLong()
                scope.launch { save.touchProgress(pluginId, payload.url, position) }
            },
        )
    }
    val session = remember(pluginId, settings, injectionEnabled) {
        WebSession(
            context = context,
            pluginId = pluginId,
            matches = setup.matches,
            thirdPartyCookies = setup.thirdPartyCookies,
            documentScript = setup.documentScript,
            userAgent = setup.userAgent,
            blockPatterns = setup.block,
            adblockEnabled = settings?.adblock ?: true,
            injectionEnabled = injectionEnabled,
            onBridgeMessage = { message, origin -> dispatcher.onMessage(message, origin) },
        ).apply {
            onPageFinished = { finishedUrl -> pageUrl = finishedUrl }
            onTitleChanged = { title -> pageTitle = title }
        }
    }

    BackHandler {
        if (session.webView.canGoBack()) {
            session.webView.goBack()
        } else {
            onBack()
        }
    }
    // §8.5/#20: opening a site preconnects + prefetches the entry document
    // on the plugin profile — the visible session lands on a warm origin.
    LaunchedEffect(pluginId, url) {
        WebEngine.onSiteOpened(pluginId, url)
    }
    DisposableEffect(session) {
        onDispose {
            // §14: exiting the site frees the warm cache too — destroy on exit.
            ReaderPrewarmer.destroyWarm()
            session.destroy()
        }
    }

    // Opening a saved item counts as "last opened" (§6: honest last-open data).
    LaunchedEffect(itemId) {
        itemId?.let { save.recordVisit(it, url) }
    }
    LaunchedEffect(savedTick) {
        if (savedTick > 0) snackbar.showSnackbar("Guardado en tu biblioteca")
    }

    Scaffold(
        modifier = modifier,
        topBar = { SessionTopBar(title = pageTitle.ifBlank { pluginId }, onBack = onBack) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            // Keyed on the session instance: a settings-driven rebuild (or a
            // renderer-crash recreation path) re-runs the factory and the
            // initial navigation. The old session dies in DisposableEffect.
            key(session) {
                AndroidView(
                    factory = {
                        session.load(url)
                        session.webView
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
            SaveFabOverlay(
                visible = true, // §9.4: fallback save is always reachable
                onSave = { showSaveSheet = true },
                modifier = Modifier.align(Alignment.BottomEnd),
            )
            // §8.3 (issue #18): the native reader is offered on manga plugins
            // with `reader` rules — a Compose FAB, never injected HTML. It
            // opens the CURRENT page (the user already navigated to the
            // chapter inside the session).
            if (setup.readerRules != null && setup.type == "manga" && injectionEnabled) {
                Box(modifier = Modifier.fillMaxSize()) {
                    ExtendedFloatingActionButton(
                        onClick = { onOpenReader(pluginId, pageUrl) },
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 16.dp, bottom = 96.dp),
                    ) {
                        Text("Abrir en el lector")
                    }
                }
            }
            // §8.3 (issue #19): same overlay pattern for anime plugins with
            // `video` rules — one tap from the session to the native player.
            if (setup.videoRules != null && setup.type == "anime" && injectionEnabled) {
                Box(modifier = Modifier.fillMaxSize()) {
                    ExtendedFloatingActionButton(
                        onClick = { onOpenPlayer(pluginId, pageUrl) },
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 16.dp, bottom = 96.dp),
                    ) {
                        Text("Abrir en el player")
                    }
                }
            }
            if (showSaveSheet) {
                val current = detail
                val categories by database.categoryDao()
                    .observeAll().collectAsState(initial = emptyList())
                SaveFromSiteSheet(
                    title = current?.title ?: pageTitle.ifBlank { pageUrl },
                    coverUrl = current?.cover,
                    categories = categories,
                    isDetail = current != null,
                    onDismiss = { showSaveSheet = false },
                    onSave = { favorite, status, categoryIds ->
                        scope.launch {
                            if (current != null) {
                                save.saveDetail(
                                    pluginId = pluginId,
                                    payload = current,
                                    type = pluginTypeToItemType(setup.type),
                                    favorite = favorite,
                                    status = status,
                                    categoryIds = categoryIds.toList(),
                                )
                            } else {
                                save.saveBookmark(
                                    pluginId = pluginId,
                                    url = pageUrl,
                                    title = pageTitle,
                                    type = pluginTypeToItemType(setup.type),
                                )
                            }
                            detail = null
                            showSaveSheet = false
                            savedTick++
                        }
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SessionTopBar(title: String, onBack: () -> Unit) {
    TopAppBar(
        modifier = Modifier.fillMaxWidth(),
        title = { Text(title, maxLines = 1) },
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver")
            }
        },
    )
}
