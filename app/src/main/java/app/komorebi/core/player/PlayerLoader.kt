package app.komorebi.core.player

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
 * Level 2 video driver (§12, issue #19): opens the episode page in a
 * dedicated plugin session and lets the dispatcher sniff the stream with
 * the `video.sniff` patterns — `__komorebiExtractVideo()` per page load
 * (evaluate, no reply proxy needed), answer via web→app `video`. Emits
 * [State]: Extracting → Ready(url) for Media3, or Failed when nothing is
 * sniffed / injection is off — the UI's cue to fall back to the site's own
 * player (Level 0 embed, §12), never a crash.
 */
class PlayerLoader(
    private val context: Context,
    private val pluginId: String,
    private val setup: SessionSetup.Config,
    private val injectionEnabled: Boolean,
    private val startUrl: String,
    /** §8.3 settle wait after page load: players init late, then sniff. */
    private val settleMillis: Long = DEFAULT_SETTLE_MILLIS,
    /** Watchdog: no sniff answer within this budget → bail to embed. */
    private val sniffTimeoutMillis: Long = DEFAULT_SNIFF_TIMEOUT_MILLIS,
) {

    sealed interface State {
        data object Extracting : State
        data class Ready(val url: String) : State
        data object Failed : State
    }

    /** One-shot: cold flow, session dies with the collector (cancellation-safe). */
    fun load(): Flow<State> = callbackFlow {
        // §7.3/§12: a disabled plugin keeps no bridge → no sniffing → Level 0.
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

        val dispatcher = BridgeDispatcher(
            matches = setup.matches,
            onVideo = { payload ->
                finish(State.Ready(payload.url))
            },
        )

        val session = WebSession(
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

        // The dispatcher polls for ≈10 s after the settle beat (players init
        // late) and answers exactly once — found URL or honest null.
        session.onPageFinished = { _ ->
            lastAdvanceAt = SystemClock.elapsedRealtime()
            launch {
                delay(settleMillis)
                session.evaluate(EXTRACT_TRIGGER)
            }
        }

        trySend(State.Extracting)
        session.load(startUrl)

        // Watchdog: sniffing must answer within the budget, otherwise bail.
        // Settle (1.2 s) + dispatcher poll (10 s) stays under this window.
        launch {
            while (isActive && !finished) {
                delay(WATCHDOG_TICK_MILLIS)
                val idleFor = SystemClock.elapsedRealtime() - lastAdvanceAt
                if (idleFor > sniffTimeoutMillis) {
                    finish(State.Failed)
                }
            }
        }

        awaitClose { session.destroy() }
    }

    companion object {
        const val EXTRACT_TRIGGER =
            "window.__komorebiExtractVideo && window.__komorebiExtractVideo();"
        const val DEFAULT_SETTLE_MILLIS = 1_200L
        const val DEFAULT_SNIFF_TIMEOUT_MILLIS = 15_000L
        private const val WATCHDOG_TICK_MILLIS = 1_000L
    }
}
