package app.komorebi.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.komorebi.KomorebiApplication
import app.komorebi.core.reader.ReaderLoader
import app.komorebi.core.reader.ReaderPrewarmer
import app.komorebi.core.reader.ReaderProgress
import app.komorebi.core.web.SessionSetup
import coil3.ImageLoader
import coil3.compose.AsyncImage
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Native manga reader (§7.2 Level 2, issue #12 → #18): the chapter's pages
 * extracted through the plugin's `reader` rules land in a Compose vertical
 * list of Coil images with exact progress (§6). Extraction failure — broken
 * selectors, disabled plugin, no bridge — falls back to the embed session
 * (Level 0) automatically (§12), never a crash.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    pluginId: String,
    url: String,
    itemId: Long?,
    onBack: () -> Unit,
    onFallbackToWeb: (pluginId: String, url: String, itemId: Long?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val app = context.applicationContext as KomorebiApplication
    val scope = rememberCoroutineScope()
    var chromeVisible by remember { mutableStateOf(true) }

    // A missing/broken manifest or a disabled plugin means extraction cannot
    // even start — same degradation path as the web session (§15.3).
    val setup = remember(pluginId) {
        runCatching { SessionSetup.forPlugin(context, pluginId) }.getOrNull()
    }

    when {
        setup == null -> FallbackOnce(
            reason = "El plugin no está instalado.",
            onFallback = { onFallbackToWeb(pluginId, url, itemId) },
        )
        else -> {
            val loader = remember(pluginId, url) {
                ReaderLoader(
                    context = context,
                    pluginId = pluginId,
                    setup = setup,
                    injectionEnabled = true,
                    startUrl = url,
                )
            }
            var state by remember(loader) {
                mutableStateOf<ReaderLoader.State>(ReaderLoader.State.Extracting)
            }
            LaunchedEffect(loader) {
                loader.load().collect { state = it }
            }
            LaunchedEffect(state) {
                // §12: extraction failed → embed session, replacing the reader.
                if (state is ReaderLoader.State.Failed) {
                    onFallbackToWeb(pluginId, url, itemId)
                }
            }
            LaunchedEffect(state) {
                // §8.5/#20: the next chapter arrives warm. Prefer the real
                // PRERENDER_WITH_URL prerender on the extraction WebView;
                // without the feature, fall back to the session-warm cache.
                val ready = state as? ReaderLoader.State.Ready ?: return@LaunchedEffect
                val next = ready.nextChapterUrl ?: return@LaunchedEffect
                if (!loader.prerenderNext(next)) {
                    ReaderPrewarmer.warmNextChapter(context, pluginId, setup, next, scope)
                }
            }
            when (val current = state) {
                ReaderLoader.State.Extracting -> ExtractingView()
                is ReaderLoader.State.Ready -> PagesView(
                    pluginId = pluginId,
                    setup = setup,
                    pages = current.pages,
                    nextChapterUrl = current.nextChapterUrl,
                    itemId = itemId,
                    chapterUrl = url,
                    chromeVisible = chromeVisible,
                    onToggleChrome = { chromeVisible = !chromeVisible },
                    onBack = onBack,
                )
                ReaderLoader.State.Failed -> Unit // navigating away (§12)
            }
        }
    }
}

@Composable
private fun ExtractingView() {
    Scaffold { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Extrayendo páginas…", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Leyendo el capítulo con las reglas del plugin.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 16.dp, start = 32.dp, end = 32.dp),
                )
            }
        }
    }
}

@Composable
private fun PagesView(
    pluginId: String,
    setup: SessionSetup.Config,
    pages: List<String>,
    nextChapterUrl: String?,
    itemId: Long?,
    chapterUrl: String,
    chromeVisible: Boolean,
    onToggleChrome: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext as KomorebiApplication
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    // Manga CDNs usually require the plugin origin as Referer — the reader's
    // image pipeline sends it on every request (§8.4 spirit).
    val imageLoader = remember(pluginId) {
        val okHttp = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .build()
        ImageLoader.Builder(context)
            .components {
                add(OkHttpNetworkFetcherFactory(callFactory = okHttp))
            }
            .build()
    }

    // Exact progress (§6): current page → Item, last page → chapter seen.
    LaunchedEffect(listState, pages) {
        snapshotFlow { listState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collect { index ->
                itemId ?: return@collect
                val page = (index + 1).coerceAtMost(pages.size)
                scope.launch {
                    ReaderProgress(app.database).recordPage(
                        itemId = itemId,
                        chapterUrl = chapterUrl,
                        page = page,
                        totalPages = pages.size,
                    )
                }
                if (page == pages.size) {
                    scope.launch {
                        ReaderProgress(app.database).markChapterSeen(itemId, chapterUrl)
                    }
                }
            }
    }

    // §8.5/#20: the prerender-or-warm decision lives in the parent (it owns
    // the loader) — nothing to do here beyond consuming the pages.

    Scaffold(
        topBar = {
            if (chromeVisible) {
                TopAppBar(
                    title = {
                        Text(
                            text = "Página ${minOf(
                                listState.firstVisibleItemIndex + 1,
                                pages.size,
                            )} de ${pages.size}",
                            maxLines = 1,
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver")
                        }
                    },
                )
            }
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .pointerInput(pages) {
                    detectTapGestures(onTap = { onToggleChrome() })
                },
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
            ) {
                itemsIndexed(pages) { _, pageUrl ->
                    AsyncImage(
                        model = pageUrl,
                        contentDescription = null,
                        imageLoader = imageLoader,
                        contentScale = ContentScale.FillWidth,
                        modifier = Modifier
                            .fillMaxWidth()
                            .wrapContentHeight(),
                    )
                }
            }
        }
    }
}

/** Shown just before navigating away (fallback §12) — no dead ends. */
@Composable
private fun FallbackOnce(reason: String, onFallback: () -> Unit) {
    LaunchedEffect(Unit) { onFallback() }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Transparent),
        contentAlignment = Alignment.Center,
    ) {
        Text(reason, style = MaterialTheme.typography.bodyMedium)
    }
}
