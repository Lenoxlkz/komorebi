package app.komorebi.ui.tour

import androidx.compose.foundation.background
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.komorebi.KomorebiApplication
import kotlinx.coroutines.launch

/** §9.2 tour pages: what the app is → plugins → save → updates → settings. */
private enum class TourPage(val title: String, val body: String, val icon: ImageVector) {
    WELCOME(
        "Bienvenido a Komorebi",
        "Tu biblioteca de manga y anime, construida desde los sitios que ya " +
            "usas. Komorebi abre cada sitio tal cual es, con su propia sesión, " +
            "y lo conecta con tu biblioteca.",
        Icons.Filled.Home,
    ),
    PLUGINS(
        "Instala un plugin",
        "Un plugin es un ZIP de kilobytes con reglas de texto: selectores y " +
            "patrones, nada de código nativo. Instálalo en Plugins y su sitio " +
            "se abrirá con su propia cuenta y cookies.",
        Icons.Filled.Build,
    ),
    SAVE(
        "Guarda desde cualquier sitio",
        "Al abrir una obra verás el botón Guardar: se añade a tu biblioteca " +
            "con portada, estado y categorías. Si la página no tiene reglas, " +
            "queda como marcador genérico — guardar nunca se rompe.",
        Icons.Filled.Favorite,
    ),
    UPDATES(
        "Novedades sin perseguirlas",
        "Komorebi revisa tus sitios en busca de capítulos nuevos y los agrupa " +
            "en Novedades. Sin cuenta y sin nube; los avisos son opcionales y " +
            "se activan por plugin.",
        Icons.Filled.Notifications,
    ),
    SETTINGS(
        "Todo a tu gusto",
        "Tema, tamaño de la parrilla, cada cuánto revisar y la sesión de cada " +
            "plugin. Sin permisos ahora: solo te los pediremos cuando actives " +
            "algo que los necesite.",
        Icons.Filled.Settings,
    ),
}

/**
 * Onboarding tour (spec §9.2, issue #8): skippable HorizontalPager with a
 * progress indicator; finishing or skipping sets `tour_done` in DataStore.
 * No permissions are requested here (§9.2).
 */
@Composable
fun TourScreen(
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    markTourDone: (suspend () -> Unit)? = null,
) {
    val app = LocalContext.current.applicationContext as KomorebiApplication
    val effectiveMark: suspend () -> Unit = markTourDone ?: { app.prefs.setTourDone(true) }
    val scope = rememberCoroutineScope()
    val pagerState = rememberPagerState(pageCount = { TourPage.entries.size })

    fun finish() {
        scope.launch {
            effectiveMark()
            onDone()
        }
    }

    Column(modifier = modifier.fillMaxSize().padding(24.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = { finish() }) { Text("Saltar") }
        }
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxWidth().weight(1f),
        ) { page ->
            TourPageBody(page = TourPage.entries[page])
        }
        Spacer(Modifier.height(24.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TourPage.entries.forEachIndexed { index, _ ->
                    val selected = pagerState.currentPage == index
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(
                                if (selected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant
                                },
                            ),
                    )
                }
            }
            Spacer(Modifier.width(16.dp))
            Button(
                onClick = {
                    if (pagerState.currentPage == TourPage.entries.size - 1) {
                        finish()
                    } else {
                        scope.launch {
                            pagerState.animateScrollToPage(pagerState.currentPage + 1)
                        }
                    }
                },
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    if (pagerState.currentPage == TourPage.entries.size - 1) {
                        "Empezar"
                    } else {
                        "Siguiente"
                    },
                )
            }
        }
    }
}

@Composable
private fun TourPageBody(page: TourPage) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = page.icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(72.dp),
        )
        Spacer(Modifier.height(24.dp))
        Text(
            text = page.title,
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = page.body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}
