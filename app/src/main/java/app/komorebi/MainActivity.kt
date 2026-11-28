package app.komorebi

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import app.komorebi.ui.KomorebiApp
import app.komorebi.ui.theme.KomorebiTheme

/**
 * Single-Activity entry point (spec §3). All navigation is Compose; the app
 * always opens on the library, never on a web view (spec §1).
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            KomorebiTheme {
                KomorebiApp()
            }
        }
    }
}
