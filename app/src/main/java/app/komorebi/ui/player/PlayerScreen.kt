package app.komorebi.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import app.komorebi.KomorebiApplication
import app.komorebi.core.player.PlayerLoader
import app.komorebi.core.player.PlayerProgress
import app.komorebi.core.web.SessionSetup
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Native anime player (§7.2 Level 2, issue #19): the stream sniffed through
 * the plugin's `video.sniff` patterns plays in Media3 ExoPlayer (HLS via
 * the platform MediaCodec — no native libs, §2) with the plugin's Referer
 * header, exact position/duration progress (§6) and automatic fallback to
 * the site's own player (embed, §12) when sniffing fails. Never a crash.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(
    pluginId: String,
    url: String,
    itemId: Long?,
    onBack: () -> Unit,
    onFallbackToWeb: (pluginId: String, url: String, itemId: Long?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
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
                PlayerLoader(
                    context = context,
                    pluginId = pluginId,
                    setup = setup,
                    injectionEnabled = true,
                    startUrl = url,
                )
            }
            var state by remember(loader) {
                mutableStateOf<PlayerLoader.State>(PlayerLoader.State.Extracting)
            }
            LaunchedEffect(loader) {
                loader.load().collect { state = it }
            }
            LaunchedEffect(state) {
                // §12: sniffing failed → the site's own player replaces this.
                if (state is PlayerLoader.State.Failed) {
                    onFallbackToWeb(pluginId, url, itemId)
                }
            }
            when (val current = state) {
                PlayerLoader.State.Extracting -> ExtractingView()
                is PlayerLoader.State.Ready -> ExoPlayerSurface(
                    streamUrl = current.url,
                    referer = setup.videoRules?.referer,
                    itemId = itemId,
                    episodeUrl = url,
                    onBack = onBack,
                )
                PlayerLoader.State.Failed -> Unit // navigating away (§12)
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
                Text("Buscando el video…", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Inspeccionando la página con las reglas del plugin.",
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExoPlayerSurface(
    streamUrl: String,
    referer: String?,
    itemId: Long?,
    episodeUrl: String,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext as KomorebiApplication
    val scope = rememberCoroutineScope()

    // §7.2: the CDN's Referer comes from the plugin config — page-supplied
    // headers never reach the player (§7.5). Platform MediaCodec only (§2).
    val httpFactory = remember(referer) {
        DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setDefaultRequestProperties(
                if (referer != null) mapOf("Referer" to referer) else emptyMap(),
            )
    }
    val player = remember(streamUrl) {
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(httpFactory))
            .build()
            .apply {
                setMediaItem(MediaItem.fromUri(streamUrl))
                prepare()
                playWhenReady = true
            }
    }
    DisposableEffect(streamUrl) {
        onDispose { player.release() }
    }

    // Exact progress (§6): a tick per second of real playback, seen on end.
    LaunchedEffect(player) {
        val progress = PlayerProgress(app.database)
        if (itemId != null) {
            player.addListener(
                object : Player.Listener {
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (playbackState == Player.STATE_ENDED) {
                            scope.launch { progress.markEpisodeSeen(itemId, episodeUrl) }
                        }
                    }
                },
            )
        }
        while (true) {
            delay(1_000)
            if (itemId != null && player.isPlaying) {
                val duration = player.duration
                progress.recordPosition(
                    itemId = itemId,
                    episodeUrl = episodeUrl,
                    positionSeconds = player.currentPosition / 1_000,
                    durationSeconds = if (duration != C.TIME_UNSET && duration > 0) {
                        duration / 1_000
                    } else {
                        null
                    },
                )
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Reproduciendo", maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver")
                    }
                },
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(Color.Black),
        ) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        this.player = player
                        useController = true
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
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
