package app.komorebi.core.reader

import android.content.Context
import android.os.SystemClock
import app.komorebi.core.web.BridgeDispatcher
import app.komorebi.core.web.SessionSetup
import app.komorebi.core.web.WebSession
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Level 2 extraction driver (§12, issue #18): opens the chapter in a
 * dedicated plugin session and lets the dispatcher's `reader` selectors do
 * the work — `__komorebiExtractPages()` per page (evaluate, no reply proxy
 * needed), pagination followed via reader.next, results folded through
 * [ReaderPipeline]. Emits [State]: Extracting → Ready(pages) for the native
 * reader, or Failed when selectors break / injection is off — the UI's cue
 * to fall back to Level 0 (embed), never a crash.
 */
class ReaderLoader(
    private val context: Context,
    private val pluginId: String,
    private val setup: SessionSetup.Config,
    private val injectionEnabled: Boolean,
    private val startUrl: String,
    private val pipeline: ReaderPipeline = ReaderPipeline(),
    /** §8.3 settle wait after page load: lazy-loaded images populate the DOM. */
    private val settleMillis: Long = DEFAULT_SETTLE_MILLIS,
    /** Per-page watchdog: no extraction progress within this budget → bail. */
    private val pageTimeoutMillis: Long = DEFAULT_PAGE_TIMEOUT_MILLIS,
) {

    sealed interface State {
        data object Extracting : State
        data class Ready(
            val pages: List<String>,
            val nextChapterUrl: String?,
            val partial: Boolean,
        ) : State
        data object Failed : State
    }

    /** The extraction session while [load] is collecting — for prerender (§8.5). */
    @Volatile
    private var activeSession: WebSession? = null

    /**
     * §8.5 (#20): prerender the next chapter on the ACTIVE extraction
     * WebView — when the reader paginates there, the page swaps in already
     * rendered. False when the feature is missing → the caller falls back
     * to [ReaderPrewarmer]'s session-warm path.
     */
    fun prerenderNext(url: String): Boolean = activeSession?.prerender(url) ?: false

    /** One-shot: cold flow, session dies with the collector (cancellation-safe). */
    fun load(): Flow<State> = callbackFlow {
        // §7.3/§12: a disabled plugin keeps no bridge → no extraction → Level 0.
        if (!injectionEnabled) {
            trySend(State.Failed)
            channel.close()
            return@callbackFlow
        }
        var lastAdvanceAt = SystemClock.elapsedRealtime()
        var finished = false

        fun finish(state: State) {
            if (finished) return
            finished = true
            trySend(state)
            channel.close()
        }

        var session: WebSession? = null
        val dispatcher = BridgeDispatcher(
            matches = setup.matches,
            onPages = { payload ->
                when (val decision = pipeline.onPages(payload)) {
                    is ReaderPipeline.Decision.Continue -> {
                        lastAdvanceAt = SystemClock.elapsedRealtime()
                        session?.load(decision.url)
                    }
                    is ReaderPipeline.Decision.Complete -> finish(
                        State.Ready(
                            pages = decision.pages,
                            nextChapterUrl = decision.nextChapterUrl,
                            partial = decision.pages.isEmpty() || payload.nextUrl != null,
                        ),
                    )
                    ReaderPipeline.Decision.Failed -> finish(State.Failed)
                }
            },
        )

        val created = WebSession(
            context = context,
            pluginId = pluginId,
            matches = setup.matches,
            thirdPartyCookies = setup.thirdPartyCookies,
            documentScript = setup.documentScript,
            userAgent = setup.userAgent,
            blockPatterns = setup.block,
            injectionEnabled = injectionEnabled,
            onBridgeMessage = { message, origin -> dispatcher.onMessage(message, origin) },
        )
        session = created
        activeSession = created

        // Extraction is dispatcher-driven: every finished page load gets a
        // settle beat for lazy images, then the app triggers the extractor.
        created.onPageFinished = { _ ->
            lastAdvanceAt = SystemClock.elapsedRealtime()
            launch {
                delay(settleMillis)
                created.evaluate(EXTRACT_TRIGGER)
            }
        }

        trySend(State.Extracting)
        created.load(startUrl)

        // Watchdog: extraction must make progress within the per-page budget,
        // otherwise finish honestly with what accumulated so far.
        launch {
            while (isActive && !finished) {
                delay(WATCHDOG_TICK_MILLIS)
                val idleFor = SystemClock.elapsedRealtime() - lastAdvanceAt
                if (idleFor > pageTimeoutMillis) {
                    val pages = pipeline.images
                    finish(
                        if (pages.isEmpty()) {
                            State.Failed
                        } else {
                            State.Ready(pages.toList(), pipeline.nextChapterUrl, partial = true)
                        },
                    )
                }
            }
        }

        awaitClose {
            activeSession = null
            // §14: reader teardown frees the warm cache too.
            ReaderPrewarmer.destroyWarm()
            created.destroy()
        }
    }

    companion object {
        /** §8.3 app→web trigger; the dispatcher answers with `pages`. */
        const val EXTRACT_TRIGGER =
            "window.__komorebiExtractPages && window.__komorebiExtractPages();"
        const val DEFAULT_SETTLE_MILLIS = 1_200L
        const val DEFAULT_PAGE_TIMEOUT_MILLIS = 20_000L
        private const val WATCHDOG_TICK_MILLIS = 1_000L
    }
}
