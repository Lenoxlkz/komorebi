package app.komorebi.core.reader

import android.content.Context
import app.komorebi.core.web.SessionSetup
import app.komorebi.core.web.WebSession
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * §8.5 prerenderNext (§7.2, #18/#20): the session-warm fallback for the
 * next chapter — used when the real `PRERENDER_WITH_URL` prerender (via
 * [app.komorebi.core.reader.ReaderLoader.prerenderNext]) is unavailable on
 * this WebView (§15.3 feature checks). This throwaway session IS the
 * spec's "1 cached WebView": at most one lives at a time (a new warm
 * destroys the previous), and it dies on timeout, page finish, site exit
 * or `onTrimMemory` — memory stays bounded (§14).
 */
object ReaderPrewarmer {

    /** The cached warm session — max 1 (§14: "1 active WebView + 1 cached"). */
    @Volatile
    private var warmSession: WebSession? = null

    /** The pending timeout for the warm session — cancelled on any destroy. */
    @Volatile
    private var warmTimeout: Job? = null

    /** null = nothing to warm (no selector or no link) — a decision, not an error. */
    fun warmNextChapter(
        context: Context,
        pluginId: String,
        setup: SessionSetup.Config,
        url: String?,
        scope: CoroutineScope,
        timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS,
        /** Test seam: production warms on the main thread (WebView rule). */
        dispatcher: CoroutineDispatcher = Dispatchers.Main,
    ): Job? {
        if (setup.prerenderNext == null || url == null) return null
        destroyWarm() // the cache holds ONE warm session, never two (§14)
        return scope.launch(dispatcher) {
            val session = WebSession(
                context = context,
                pluginId = pluginId,
                matches = setup.matches,
                thirdPartyCookies = setup.thirdPartyCookies,
                documentScript = setup.documentScript,
                userAgent = setup.userAgent,
                blockPatterns = setup.block,
            )
            warmSession = session
            val timeout = launch {
                delay(timeoutMillis)
                destroyWarm()
            }
            warmTimeout = timeout
            session.onPageFinished = { _ ->
                timeout.cancel()
                destroyWarm()
            }
            session.load(url)
        }
    }

    /** Test-visible: is a warm session in the cache right now? */
    internal val warmSessionActive: Boolean
        get() = warmSession != null

    /** Site exit or reader teardown: the cache goes with it (destroy on exit). */
    fun destroyWarm() {
        warmTimeout?.cancel()
        warmTimeout = null
        warmSession?.let { session ->
            warmSession = null
            runCatching { session.destroy() }
        }
    }

    /** §14: memory pressure frees the cache — the active WebView stays. */
    fun trimMemory(level: Int) {
        if (level >= TRIM_DESTROY_LEVEL) destroyWarm()
    }

    const val TRIM_DESTROY_LEVEL = 5 // TRIM_MEMORY_RUNNING_LOW

    const val DEFAULT_TIMEOUT_MILLIS = 15_000L
}
