package app.nonnawatch.family

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.nonnawatch.family.data.Alert
import app.nonnawatch.family.data.FamilyRepository
import app.nonnawatch.family.data.TimelineEvent
import java.time.ZoneId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn

/** A list that is still loading, has loaded, or could not be read. */
sealed interface Section<out T> {
    data object Loading : Section<Nothing>

    data class Ready<T>(val items: T) : Section<T>

    data class Failed(val problem: String) : Section<Nothing>
}

/** One sound on today's timeline: "Water tap, faucet" over "Kitchen · 08:12 · 2 min". */
data class EventRow(val id: String, val title: String, val detail: String)

/** One alert, with everything the list shows for it. */
data class AlertRow(
    val id: String,
    val title: String,
    /** "Bathroom · Today 14:03". */
    val detail: String,
    val message: String,
    val status: String,
    val voiceCheck: String?,
    val followUp: String?,
    /** An alert rather than a gentle notice. */
    val urgent: Boolean,
)

data class HomeUiState(
    val today: Section<List<EventRow>> = Section.Loading,
    val alerts: Section<List<AlertRow>> = Section.Loading,
)

/**
 * Today's timeline and the alerts of one home, live from Firestore (snapshots as Flow).
 *
 * "Today" is the home's day ([phoneZone] only if the home has no time zone): at the home's
 * midnight the timeline starts over by itself. The newest event is on top.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(
    private val homeId: String,
    private val repository: FamilyRepository,
    private val clock: () -> Long = System::currentTimeMillis,
    private val phoneZone: ZoneId = ZoneId.systemDefault(),
) : ViewModel() {

    // One listener on the home document, for its time zone. While the screen is away for more
    // than 5 s (app in the background), Firestore stops listening, which saves reads.
    private val zone: Flow<ZoneId> = repository.home(homeId)
        .map { zoneOf(it?.timezone, phoneZone) }
        .catch { emit(phoneZone) } // without the home the lists still show, in the phone's zone
        .distinctUntilChanged()
        .shareIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_AFTER_MS), replay = 1)

    private val today: Flow<Section<List<EventRow>>> = zone
        .flatMapLatest { zone ->
            daysIn(zone).flatMapLatest { midnight ->
                repository.eventsSince(homeId, midnight).map { events -> ready(eventRows(events, zone)) }
            }
        }
        .catch { emit(Section.Failed(it.message ?: "today's sounds could not be read")) }

    private val alerts: Flow<Section<List<AlertRow>>> = repository.latestAlerts(homeId, ALERTS_SHOWN)
        .combine(zone) { alerts, zone -> ready(alerts.map { alertRow(it, clock(), zone) }) }
        .catch { emit(Section.Failed(it.message ?: "the alerts could not be read")) }

    val state: StateFlow<HomeUiState> = combine(today, alerts, ::HomeUiState)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_AFTER_MS), HomeUiState())

    /** Today's midnight now, then each next midnight when it comes. */
    private fun daysIn(zone: ZoneId): Flow<Long> = flow {
        while (true) {
            val now = clock()
            emit(startOfDay(now, zone))
            delay(nextDayStart(now, zone) - now)
        }
    }

    companion object {
        const val ALERTS_SHOWN = 50
        private const val STOP_AFTER_MS = 5_000L
    }
}

/** As the wider type, so a later Failed fits in the same flow. */
private fun <T> ready(items: T): Section<T> = Section.Ready(items)

internal fun eventRows(events: List<TimelineEvent>, zone: ZoneId): List<EventRow> =
    events.asReversed().map { event ->
        val detail = listOf(roomLabel(event.room), clockTime(event.startMs, zone), lasted(event.endMs - event.startMs))
            .filter { it.isNotBlank() }
            .joinToString(" · ")
        EventRow(event.id, title = event.sound.ifBlank { event.category }.ifBlank { "A sound" }, detail = detail)
    }

internal fun alertRow(alert: Alert, nowMs: Long, zone: ZoneId) = AlertRow(
    id = alert.id,
    title = alertTitle(alert.type),
    detail = listOf(roomLabel(alert.room), dayAndTime(alert.timeMs, nowMs, zone))
        .filter { it.isNotBlank() }
        .joinToString(" · "),
    message = alert.message,
    status = statusText(alert.status, alert.answeredBy),
    voiceCheck = voiceCheckText(alert.voiceCheck),
    followUp = alert.followUp,
    urgent = alert.severity != "notice",
)
