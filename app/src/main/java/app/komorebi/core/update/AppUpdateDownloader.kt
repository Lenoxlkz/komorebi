package app.komorebi.core.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * §11 (issue #17): stream the release APK to the external files dir with
 * live progress (a Flow of [DownloadProgress] the UI renders as a native
 * bar with a live %). An interrupted download keeps its partial file and
 * the next attempt resumes it with an HTTP Range request; an explicit
 * [cancel] aborts and deletes the temp file (§11: nothing left behind).
 */
data class DownloadProgress(val bytesDownloaded: Long, val totalBytes: Long) {
    /** Live % for the progress bar (0..1); 0 while the total is unknown. */
    val fraction: Float get() = if (totalBytes >
        0
    ) {
        (bytesDownloaded.toFloat() / totalBytes).coerceIn(0f, 1f)
    } else {
        0f
    }
}

class AppUpdateDownloader(
    private val client: OkHttpClient = OkHttpClient(),
    private val target: File,
) {
    private val canceled = AtomicBoolean(false)

    /**
     * Streams `url` into [target]. If a partial file from an interrupted
     * run exists, resumes from its length via Range; a server that answers
     * 200 (no range support) restarts cleanly. Emits progress after every
     * chunk and finishes with 100 %.
     */
    fun download(url: String): Flow<DownloadProgress> = flow {
        canceled.set(false)
        val existing = target.takeIf { it.exists() }?.length() ?: 0L
        val request = Request.Builder()
            .url(url)
            .apply { if (existing > 0) header("Range", "bytes=$existing-") }
            .build()

        client.newCall(request).execute().use { response ->
            val body = response.body ?: throw IllegalStateException("empty body")
            val resumed = response.code == 206 && existing > 0
            val base = if (resumed) existing else 0L
            if (!resumed && target.exists()) target.delete()
            // Total shown = what the server reports for this body + the base.
            val total = when {
                body.contentLength() >= 0 -> base + body.contentLength()
                else -> 0L
            }
            if (total > 0) emit(DownloadProgress(base.coerceAtMost(total), total))

            target.parentFile?.mkdirs()
            var written = base
            java.io.FileOutputStream(target, resumed).use { stream ->
                val buffer = ByteArray(CHUNK)
                body.byteStream().use { input ->
                    while (true) {
                        if (canceled.get()) {
                            stream.close()
                            target.delete()
                            return@flow
                        }
                        val read = input.read(buffer)
                        if (read < 0) break
                        stream.write(buffer, 0, read)
                        written += read
                        if (total > 0) emit(DownloadProgress(written, total))
                    }
                }
                stream.fd.sync()
            }
            // A cancel that raced with the final chunk still deletes the
            // temp file — nothing half-written is ever left behind (§11).
            if (canceled.get()) {
                target.delete()
                return@flow
            }
            val final = total.takeIf { it > 0 } ?: written
            emit(DownloadProgress(final, final))
        }
    }.flowOn(Dispatchers.IO)

    /** §11: abort the stream and delete the temp APK. */
    fun cancel() {
        canceled.set(true)
    }

    fun deleteTemp(): Boolean = target.delete()

    companion object {
        private const val CHUNK = 32 * 1024
    }
}
