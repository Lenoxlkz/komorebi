package app.komorebi.ui.web

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * §8.3/§9.4: the Save FAB is a native Compose overlay raised on
 * `detailDetected` — never injected HTML. The overlay Box consumes no pointer
 * events itself (touches pass through to the web view below); only the FAB
 * consumes input. The full save flow (bottom sheet → Room, generic bookmark
 * fallback) is #10's job; this component only owns the visibility + tap.
 */
@Composable
fun SaveFabOverlay(
    visible: Boolean,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!visible) return
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.BottomEnd) {
        FloatingActionButton(
            onClick = onSave,
            modifier = Modifier.padding(16.dp),
        ) {
            Text("Guardar")
        }
    }
}
