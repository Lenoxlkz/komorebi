package app.komorebi

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.komorebi.core.checker.UpdateNotifier
import app.komorebi.core.reader.ReaderPrewarmer
import app.komorebi.ui.KomorebiApp
import app.komorebi.ui.theme.KomorebiTheme

/** A web session requested from outside the shell (notification tap, §9.6). */
data class WebLaunch(val pluginId: String, val url: String, val itemId: Long?)

/**
 * Single-Activity entry point (spec §3). All navigation is Compose; the app
 * always opens on the library, never on a web view (spec §1) — except when
 * a notification deep-link lands here with extras (§9.6): that goes straight
 * to the item's web session. singleTop keeps one instance alive so warm taps
 * arrive at [onNewIntent].
 */
class MainActivity : ComponentActivity() {

    private var webLaunch by mutableStateOf<WebLaunch?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        readLaunchExtras(intent)
        enableEdgeToEdge()
        setContent {
            KomorebiTheme {
                KomorebiApp(
                    webLaunch = webLaunch,
                    onWebLaunchConsumed = { webLaunch = null },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        readLaunchExtras(intent)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // §14/#20: under memory pressure the cached WebView goes first —
        // the active session keeps working, nothing the user sees dies.
        ReaderPrewarmer.trimMemory(level)
    }

    private fun readLaunchExtras(intent: Intent?) {
        val pluginId = intent?.getStringExtra(UpdateNotifier.EXTRA_PLUGIN_ID) ?: return
        val url = intent.getStringExtra(UpdateNotifier.EXTRA_URL) ?: return
        val itemId = intent.getLongExtra(UpdateNotifier.EXTRA_ITEM_ID, -1L).takeIf { it > 0 }
        webLaunch = WebLaunch(pluginId, url, itemId)
    }
}
