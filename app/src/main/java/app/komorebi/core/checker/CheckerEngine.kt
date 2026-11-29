package app.komorebi.core.checker

import android.content.Context
import app.komorebi.core.data.db.AppDatabase
import app.komorebi.core.data.db.CheckerState
import app.komorebi.core.data.db.ItemEntity
import app.komorebi.core.data.db.PluginEntity
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.net.URI
import kotlin.coroutines.cancellation.CancellationException

/**
 * §10.3 sequential checker queue (issue #11). One batch processes at most
 * [batchCap] items, one at a time, with a delay between consecutive requests
 * to the same host and a hard timeout per item. json/rss go through
 * [httpFetcher] (OkHttp, no WebView); `dom` groups per plugin into one
 * hidden-WebView batch ([DomBatchFetcher]) on the main thread.
 *
 * §10.4: on success new chapters become rows + `UpdateEvent`s; §10.5: any
 * failure only flips `checkerState = UNVERIFIED` — user data is never
 * touched, and the item keeps opening (Level 0 intact).
 */
class CheckerEngine(
    private val context: Context,
    private val db: AppDatabase,
    private val httpFetcher: HttpFetcher,
    private val domFetcher: DomBatchFetcher,
    private val clock: () -> Long = System::currentTimeMillis,
    private val sameHostDelay: suspend (Long) -> Unit = { delay(it) },
    private val batchCap: Int = DEFAULT_BATCH_CAP,
    private val perItemTimeoutMs: Long = DEFAULT_ITEM_TIMEOUT_MS,
    private val sameHostDelayMs: Long = DEFAULT_HOST_DELAY_MS,
) {

    /** One item + its plugin checker config, prepared by the worker. */
    data class WorkUnit(val item: ItemEntity, val plugin: PluginEntity, val config: CheckerConfig)

    data class BatchReport(
        val checked: Int,
        val newChapters: Int,
        val events: Int,
        val failedPlugins: Set<String>,
    )

    suspend fun runBatch(units: List<WorkUnit>, globalIntervalHours: Long): BatchReport {
        val capped = units.take(batchCap)
        var lastHost: String? = null
        var newChapters = 0
        var events = 0
        val failed = mutableSetOf<String>()

        val httpUnits = capped.filter { it.config.mode != CheckerConfig.Mode.DOM }
        val domUnits = capped.filter { it.config.mode == CheckerConfig.Mode.DOM }
            .groupBy { it.plugin.id }

        for (unit in httpUnits) {
            val host = hostOf(unit.item.url)
            if (host != null && host == lastHost) sameHostDelay(sameHostDelayMs)
            lastHost = host
            try {
                val body = withTimeoutOrNull(perItemTimeoutMs) {
                    httpFetcher.fetch(CheckerConfig.expand(unit.config.endpoint!!, unit.item.url))
                } ?: throw IllegalStateException("checker timeout after ${perItemTimeoutMs}ms")
                val candidates = when (unit.config.mode) {
                    CheckerConfig.Mode.JSON -> JsonChecker.parse(body, unit.config)
                    else -> RssChecker.parse(body, unit.config)
                }
                val (chapters, chapterIds) = applyCandidates(unit, candidates)
                newChapters += chapters
                events += chapterIds.size
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed += unit.plugin.id
            }
        }

        for ((pluginId, group) in domUnits) {
            try {
                val results = domFetcher.extractBatch(
                    context = context,
                    pluginId = pluginId,
                    config = group.first().config,
                    pageUrls = group.map { it.item.url },
                    timeoutMs = perItemTimeoutMs,
                )
                for (unit in group) {
                    // A page that never produced data keeps the plugin unverified.
                    val candidates = results[unit.item.url] ?: run {
                        failed += pluginId
                        emptyList()
                    }
                    val (chapters, chapterIds) = applyCandidates(unit, candidates)
                    newChapters += chapters
                    events += chapterIds.size
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed += pluginId
            }
        }

        // §10.5 wrap-up: state + next check per touched plugin (§10.2 interval).
        val wrapped = capped.map { it.plugin.id }.toSet()
        for (pluginId in wrapped) {
            val unit = capped.last { it.plugin.id == pluginId }
            db.pluginDao().setCheckerState(
                pluginId,
                if (pluginId in failed) CheckerState.UNVERIFIED else CheckerState.OK,
            )
            val interval = unit.config.intervalHours ?: globalIntervalHours
            db.pluginDao().setNextCheckAt(pluginId, clock() + interval * 3_600_000L)
        }

        return BatchReport(capped.size, newChapters, events, failed)
    }

    /** Diff + writes; returns the inserted row ids (insertAll preserves order). */
    private suspend fun applyCandidates(
        unit: WorkUnit,
        candidates: List<ChapterCandidate>,
    ): Pair<Int, List<Long>> {
        if (candidates.isEmpty()) return 0 to emptyList()
        val stored = db.chapterDao().getForItem(unit.item.id)
        val result = ChapterDiff.diff(unit.item.id, stored, candidates, clock())
        if (result.newChapters.isEmpty()) return 0 to emptyList()
        val chapterIds = db.chapterDao().insertAll(result.newChapters)
        db.updateEventDao()
            .insertAll(ChapterDiff.eventsFor(unit.item.id, chapterIds.toList(), clock()))
        return result.newChapters.size to chapterIds.toList()
    }

    private fun hostOf(url: String): String? = runCatching {
        URI(url).host
    }.getOrNull()

    companion object {
        const val DEFAULT_BATCH_CAP = 20
        const val DEFAULT_ITEM_TIMEOUT_MS = 30_000L
        const val DEFAULT_HOST_DELAY_MS = 3_000L
    }
}
