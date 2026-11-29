package app.komorebi.core.reader

import android.content.Context
import app.komorebi.core.web.SessionSetup
import app.komorebi.core.web.WebSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * §8.5 prerenderNext (§7.2, issue #18): when the plugin defines the
 * next-chapter selector and extraction found its link, warm the next
 * chapter with a throwaway session — DNS, TLS, cookies and the injected
 * script land hot before the user gets there. webkit 1.18 exposes no stable
 * cross-URL prerender API in this project's feature set, so this is the
 * honest wiring; the session always dies (timeout or page finish).
 */
object ReaderPrewarmer {

    /** null = nothing to warm (no selector or no link) — a decision, not an error. */
    fun warmNextChapter(
        context: Context,
        pluginId: String,
        setup: SessionSetup.Config,
        url: String?,
        scope: CoroutineScope,
        timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS,
    ): Job? {
        if (setup.prerenderNext == null || url == null) return null
        return scope.launch(Dispatchers.Main) {
            val session = WebSession(
                context = context,
                pluginId = pluginId,
                matches = setup.matches,
                thirdPartyCookies = setup.thirdPartyCookies,
                documentScript = setup.documentScript,
                userAgent = setup.userAgent,
                blockPatterns = setup.block,
            )
            val timeout = launch {
                delay(timeoutMillis)
                session.destroy()
            }
            session.onPageFinished = { _ ->
                timeout.cancel()
                session.destroy()
            }
            session.load(url)
        }
    }

    const val DEFAULT_TIMEOUT_MILLIS = 15_000L
}
