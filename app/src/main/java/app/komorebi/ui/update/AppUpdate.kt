package app.komorebi.ui.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.komorebi.BuildConfig
import app.komorebi.core.data.prefs.KomorebiPrefs
import app.komorebi.core.update.AppUpdateChecker
import app.komorebi.core.update.AppUpdateDownloader
import app.komorebi.core.update.AppUpdateInfo
import app.komorebi.core.update.AppUpdateInstaller
import app.komorebi.core.update.AppUpdateVerifier
import app.komorebi.core.update.DownloadProgress
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit

/** §11 states for the whole in-app update pipeline (issue #17). */
sealed interface AppUpdateState {
    data object Idle : AppUpdateState
    data object Checking : AppUpdateState
    data object UpToDate : AppUpdateState
    data class Available(val info: AppUpdateInfo) : AppUpdateState
    data class Downloading(val progress: DownloadProgress) : AppUpdateState
    data object Verifying : AppUpdateState
    data class ReadyToInstall(val apk: File) : AppUpdateState
    data class VerifyFailed(val detail: String) : AppUpdateState
    data class Failed(val message: String) : AppUpdateState
}

/**
 * Drives the §11 pipeline: throttled open-check + manual check → dialog
 * with changelog → streaming download (live %, cancel/resume) → pre-install
 * verification (SHA-256 + signing certificate) → system installer, with
 * unknown-sources guidance and temp cleanup. All destructive or skipped
 * paths are explicit — nothing installs silently (§9.4 spirit).
 */
class AppUpdateController(
    private val context: Context,
    private val prefs: KomorebiPrefs,
    private val scope: CoroutineScope,
) {
    var state: AppUpdateState by mutableStateOf(AppUpdateState.Idle)
        private set

    /** True while the pipeline is driven from the manual settings button. */
    private var manual = false
    private var downloadJob: Job? = null
    private var downloader: AppUpdateDownloader? = null

    fun isManual(): Boolean = manual

    private fun tempApk(): File =
        File(File(context.getExternalFilesDir(null), "updates"), "komorebi-update.apk")

    /** §11: check on open, at most every 24 h — silent unless an update exists. */
    suspend fun autoCheckIfDue() {
        val last = prefs.lastAppUpdateCheck.first()
        val due = System.currentTimeMillis() - last >= AUTO_CHECK_INTERVAL_MS
        if (due) check(manual = false)
    }

    fun check(manual: Boolean) {
        this.manual = manual
        if (state !is AppUpdateState.Idle) return
        scope.launch(Dispatchers.IO) {
            state = AppUpdateState.Checking
            val result = runCatching {
                AppUpdateChecker.fetchLatest(installedVersionName = BuildConfig.VERSION_NAME)
            }
            val stamp = System.currentTimeMillis()
            prefs.setLastAppUpdateCheck(stamp)
            if (manual) prefs.setLastManualCheck(stamp)
            withContext(Dispatchers.Main) {
                state = when {
                    result.isFailure -> AppUpdateState.Failed(
                        result.exceptionOrNull()?.message ?: "No se pudo consultar GitHub.",
                    )
                    result.getOrNull() == null -> if (manual) {
                        AppUpdateState.UpToDate
                    } else {
                        AppUpdateState.Idle
                    }
                    else -> AppUpdateState.Available(result.getOrNull()!!)
                }
            }
        }
    }

    fun download(info: AppUpdateInfo) {
        downloadJob = scope.launch(Dispatchers.IO) {
            val d = AppUpdateDownloader(target = tempApk())
            downloader = d
            try {
                d.download(info.apkUrl).collect { progress ->
                    withContext(Dispatchers.Main) { state = AppUpdateState.Downloading(progress) }
                }
            } catch (e: Exception) {
                if (state is AppUpdateState.Downloading || state is AppUpdateState.Idle) {
                    d.deleteTemp()
                    withContext(Dispatchers.Main) {
                        state = if (manual || state !is AppUpdateState.Idle) {
                            AppUpdateState.Failed(e.message ?: "Descarga interrumpida.")
                        } else {
                            AppUpdateState.Idle
                        }
                    }
                    return@launch
                }
            }
            verify(info)
        }
    }

    /** §11: SHA-256 when the release declares one, certificate equality always. */
    private suspend fun verify(info: AppUpdateInfo) {
        withContext(Dispatchers.Main) { state = AppUpdateState.Verifying }
        val apk = tempApk()
        if (!apk.exists()) return
        val shaOk = AppUpdateVerifier.sha256Matches(apk, info.sha256)
        val pm = context.packageManager
        val flags = PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SIGNATURES
        val archiveCerts = runCatching {
            pm.getPackageArchiveInfo(apk.absolutePath, flags)
        }.getOrNull()?.let { signingCerts(it) } ?: emptyList()
        val installedCerts = runCatching {
            pm.getPackageInfo(context.packageName, flags)
        }.getOrNull()?.let { signingCerts(it) } ?: emptyList()
        val certsOk = AppUpdateVerifier.certificatesMatch(archiveCerts, installedCerts)
        withContext(Dispatchers.Main) {
            state = when {
                !shaOk -> {
                    AppUpdateInstaller.deleteTemp(apk)
                    AppUpdateState.VerifyFailed(
                        "El SHA-256 del APK no coincide con el del release.",
                    )
                }
                !certsOk -> {
                    AppUpdateInstaller.deleteTemp(apk)
                    AppUpdateState.VerifyFailed(
                        "El APK está firmado con otro certificado y no se instalará.",
                    )
                }
                else -> AppUpdateState.ReadyToInstall(apk)
            }
        }
    }

    private fun signingCerts(info: PackageInfo): List<ByteArray> =
        info.signingInfo?.apkContentsSigners?.map { it.toByteArray() }
            ?: info.signatures?.map { it.toByteArray() }
            ?: emptyList()

    /** §11: cancel = stop streaming and delete the temp file. */
    fun cancelDownload() {
        downloader?.cancel()
        downloadJob?.cancel()
        AppUpdateInstaller.deleteTemp(tempApk())
        state = AppUpdateState.Idle
    }

    /** System installer via FileProvider; false → one-tap guidance dialog. */
    fun install(apk: File, onGuidanceNeeded: () -> Unit) {
        if (AppUpdateInstaller.unknownSourcesRequired(context)) {
            onGuidanceNeeded()
            return
        }
        if (!AppUpdateInstaller.launchInstall(context, apk)) {
            onGuidanceNeeded()
        }
    }

    fun retryInstall(apk: File) {
        scope.launch(Dispatchers.Main) {
            AppUpdateInstaller.launchInstall(context, apk)
        }
    }

    fun dismiss() {
        // A verified APK stays for a retry; any other temp download goes.
        if (state !is AppUpdateState.ReadyToInstall) {
            AppUpdateInstaller.deleteTemp(tempApk())
        }
        state = AppUpdateState.Idle
    }

    fun openUnknownSourcesSettings() {
        runCatching { context.startActivity(AppUpdateInstaller.unknownSourcesIntent(context)) }
    }

    companion object {
        val AUTO_CHECK_INTERVAL_MS: Long = TimeUnit.HOURS.toMillis(24)
    }
}

/** Root-level host: throttled auto-check plus every update dialog. */
@Composable
fun AppUpdateHost(controller: AppUpdateController) {
    LaunchedEffect(Unit) { controller.autoCheckIfDue() }
    AppUpdateDialogs(controller)
}

@Composable
fun AppUpdateDialogs(controller: AppUpdateController) {
    val state = controller.state
    var showGuidance by remember { mutableStateOf(false) }
    val context = LocalContext.current

    when (state) {
        AppUpdateState.Idle -> return
        AppUpdateState.Checking -> if (controller.isManual()) {
            SimpleDialog(
                title = "Buscando actualizaciones…",
                text = "Consultando GitHub Releases.",
                dismissLabel = "Cerrar",
                onDismiss = { controller.dismiss() },
            )
        }
        AppUpdateState.UpToDate -> SimpleDialog(
            title = "Todo al día",
            text = "Ya tienes la última versión instalada.",
            dismissLabel = "Cerrar",
            onDismiss = { controller.dismiss() },
        )
        is AppUpdateState.Available -> AlertDialog(
            onDismissRequest = { controller.dismiss() },
            title = { Text("Actualización ${state.info.versionName}") },
            text = {
                Column {
                    Text(
                        text = state.info.changelog.ifBlank { "Sin notas de cambios." },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = formatBytes(state.info.apkSizeBytes),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { controller.download(state.info) }) { Text("Descargar") }
            },
            dismissButton = {
                TextButton(onClick = { controller.dismiss() }) { Text("Más tarde") }
            },
        )
        is AppUpdateState.Downloading -> AlertDialog(
            onDismissRequest = { /* cancel via button — no silent dismissal */ },
            title = { Text("Descargando actualización") },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    val pct = (state.progress.fraction * 100).toInt()
                    LinearProgressIndicator(
                        progress = { state.progress.fraction },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = "$pct % · ${formatBytes(state.progress.bytesDownloaded)} de " +
                            formatBytes(state.progress.totalBytes),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { controller.cancelDownload() }) { Text("Cancelar") }
            },
        )
        AppUpdateState.Verifying -> SimpleDialog(
            title = "Verificando…",
            text = "Comprobando SHA-256 y firma del APK.",
            dismissLabel = "Cancelar",
            onDismiss = { controller.cancelDownload() },
        )
        is AppUpdateState.ReadyToInstall -> AlertDialog(
            onDismissRequest = { controller.dismiss() },
            title = { Text("Listo para instalar") },
            text = { Text("El APK pasó la verificación. Se abrirá el instalador del sistema.") },
            confirmButton = {
                TextButton(onClick = {
                    controller.install(state.apk) { showGuidance = true }
                }) { Text("Instalar") }
            },
            dismissButton = {
                TextButton(onClick = { controller.dismiss() }) { Text("Cerrar") }
            },
        )
        is AppUpdateState.VerifyFailed -> AlertDialog(
            onDismissRequest = { controller.dismiss() },
            title = { Text("Verificación fallida") },
            text = { Text(state.detail + " El archivo temporal se eliminó.") },
            confirmButton = {
                TextButton(onClick = { controller.dismiss() }) { Text("Cerrar") }
            },
        )
        is AppUpdateState.Failed -> AlertDialog(
            onDismissRequest = { controller.dismiss() },
            title = { Text("No se pudo actualizar") },
            text = { Text(state.message) },
            confirmButton = {
                TextButton(onClick = { controller.check(manual = true) }) { Text("Reintentar") }
            },
            dismissButton = {
                TextButton(onClick = { controller.dismiss() }) { Text("Cerrar") }
            },
        )
    }

    if (showGuidance) {
        AlertDialog(
            onDismissRequest = { showGuidance = false },
            title = { Text("Permitir la instalación") },
            text = {
                Text(
                    "Android necesita permiso para instalar apps de esta fuente. " +
                        "Se abrirá el ajuste «Instalar apps desconocidas»; actívalo " +
                        "para Komorebi y vuelve a pulsar «Instalar».",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showGuidance = false
                    controller.openUnknownSourcesSettings()
                }) { Text("Abrir ajuste") }
            },
            dismissButton = {
                TextButton(onClick = { showGuidance = false }) { Text("Ahora no") }
            },
        )
    }
}

@Composable
private fun SimpleDialog(title: String, text: String, dismissLabel: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onDismiss) { Text(dismissLabel) } },
    )
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1_048_576 -> String.format(Locale.US, "%.1f MB", bytes / 1_048_576.0)
    bytes >= 1024 -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
    else -> "$bytes B"
}
