package app.komorebi.ui.updates

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.komorebi.KomorebiApplication
import app.komorebi.core.checker.CheckerWorker
import app.komorebi.core.checker.ManualCheckGate
import app.komorebi.core.data.db.UpdateEventDao
import app.komorebi.core.data.db.UpdateFeedRow
import app.komorebi.core.data.prefs.KomorebiPrefs
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** One date group of the feed (spec §9.6: Today/Yesterday/…). */
data class FeedSection(val label: String, val rows: List<UpdateFeedRow>)

/**
 * §9.6 grouping: rows arrive newest-first from Room; the day boundaries are
 * computed in the app's zone. Pure function — tested without Room.
 */
fun groupFeedByDay(
    rows: List<UpdateFeedRow>,
    now: ZonedDateTime = ZonedDateTime.now(),
): List<FeedSection> {
    val today = now.toLocalDate()
    val yesterday = today.minusDays(1)
    val monthFormat = DateTimeFormatter.ofPattern("d 'de' MMMM", Locale("es"))
    val yearFormat = DateTimeFormatter.ofPattern("d 'de' MMMM yyyy", Locale("es"))
    return rows
        .groupBy {
            Instant.ofEpochMilli(it.timestamp).atZone(now.zone).toLocalDate()
        }
        .entries
        .sortedByDescending { it.key }
        .map { (date, group) ->
            FeedSection(
                label = when (date) {
                    today -> "Hoy"
                    yesterday -> "Ayer"
                    else -> date.format(if (date.year == today.year) monthFormat else yearFormat)
                },
                rows = group,
            )
        }
}

/**
 * Updates feed (spec §9.6, issue #12): joined rows grouped by day, mark
 * read individually / all, unread badge source and the §10.6 manual check —
 * throttled so pull-to-refresh cannot hammer hosts (issue #14).
 */
class UpdatesViewModel(
    private val updateEventDao: UpdateEventDao,
    private val prefs: KomorebiPrefs,
    private val manualCheck: () -> Unit,
    private val now: () -> ZonedDateTime = ZonedDateTime::now,
) : ViewModel() {

    val sections: StateFlow<List<FeedSection>> = updateEventDao.observeFeedRows()
        .map { groupFeedByDay(it, now()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Badge on the bottom nav (§9.6) — also collected by KomorebiApp. */
    val unread: StateFlow<Int> = updateEventDao.observeUnreadCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    /**
     * §10.6 pull-to-refresh → expedited one-time check, but only when the
     * [ManualCheckGate] allows it (§10.2 throttle); inside the window the
     * pull simply completes without enqueueing anything.
     */
    fun refresh() {
        viewModelScope.launch {
            val nowMs = now().toInstant().toEpochMilli()
            if (ManualCheckGate.allowed(prefs.lastManualCheck.first(), nowMs)) {
                prefs.setLastManualCheck(nowMs)
                manualCheck()
            }
        }
    }

    fun markRead(eventId: Long) {
        viewModelScope.launch { updateEventDao.setRead(eventId, true) }
    }

    fun markAllRead() {
        viewModelScope.launch { updateEventDao.markAllRead() }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]
                    ?: error("KomorebiApplication missing from CreationExtras")
                val db = (app as KomorebiApplication).database
                UpdatesViewModel(
                    updateEventDao = db.updateEventDao(),
                    prefs = (app as KomorebiApplication).prefs,
                    manualCheck = { CheckerWorker.runNow(app.applicationContext) },
                )
            }
        }
    }
}
