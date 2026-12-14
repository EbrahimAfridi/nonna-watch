package app.nonnawatch.family

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.nonnawatch.family.data.Alert
import app.nonnawatch.family.data.FamilyRepository
import app.nonnawatch.family.data.Freshness
import app.nonnawatch.family.data.Home
import app.nonnawatch.family.data.HomeLocation
import app.nonnawatch.family.data.SavedDay
import app.nonnawatch.family.data.TimelineDao
import app.nonnawatch.family.data.TimelineEvent
import app.nonnawatch.family.data.TodayTimeline
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A list that is still loading, has loaded, or could not be read. */
sealed interface Section<out T> {
    data object Loading : Section<Nothing>

    data class Ready<T>(val items: T) : Section<T>

    data class Failed(val problem: String) : Section<Nothing>
}

/** One sound on Today: "Water tap", "Kitchen · 2 min" at "08:12", and its kind for the icon and colour. */
data class EventRow(
    val id: String,
    val title: String,
    val detail: String,
    val time: String = "",
    val kind: SoundKind = SoundKind.OTHER,
)

/** The Today tab: the day as a chart and as a list, and how current they are (A9). */
data class TodayView(
    val chart: DayChart,
    /** The newest first. */
    val rows: List<EventRow>,
    /** "Offline · last updated 14:02"; null while the timeline is live. */
    val note: String? = null,
    /** The note says something is wrong, not just offline. */
    val noteIsProblem: Boolean = false,
)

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
    /** Still new: a Seen button. */
    val canMarkSeen: Boolean = false,
    /** Not resolved yet: a Resolved button. */
    val canResolve: Boolean = false,
    /** The hub's name for the alert, such as `water_running`, for its icon. */
    val type: String = "",
)

data class HomeUiState(
    val today: Section<TodayView> = Section.Loading,
    val alerts: Section<List<AlertRow>> = Section.Loading,
    /** Alerts being marked right now; their buttons wait. */
    val marking: Set<String> = emptySet(),
    /** Why the last Seen or Resolved did not work. */
    val alertProblem: String? = null,
    /** The saved photo, as base64 JPEG, for the header. */
    val photo: String? = null,
    /** Where the home is, for the Directions button on each alert. */
    val location: HomeLocation? = null,
)

/** Marking alerts: which are on their way, and the last problem. */
private data class Marking(val ids: Set<String> = emptySet(), val problem: String? = null)

/**
 * Today's timeline and the alerts of one home, live from Firestore (snapshots as Flow).
 *
 * "Today" is the home's day ([phoneZone] only if the home has no time zone): at the home's
 * midnight the timeline starts over by itself. The newest event is on top. The timeline comes
 * through this phone's copy in Room ([cache], A9), so it also shows without internet.
 *
 * An alert can be marked Seen or Resolved (A8), signed with [email], so the family knows someone
 * is on it. The security rules let it move only forward.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(
    private val homeId: String,
    private val repository: FamilyRepository,
    cache: TimelineDao,
    private val clock: () -> Long = System::currentTimeMillis,
    private val phoneZone: ZoneId = ZoneId.systemDefault(),
    private val email: String = "",
) : ViewModel() {

    private val timeline = TodayTimeline(repository, cache, clock)
    private val marking = MutableStateFlow(Marking())

    /** The alerts as last read, for their current status when one is marked. */
    private var shownAlerts: Map<String, Alert> = emptyMap()

    // One listener on the home document, for its time zone, photo and location. While the screen
    // is away for more than 5 s (app in the background), Firestore stops listening, which saves reads.
    private val home: Flow<Home?> = repository.home(homeId)
        .catch { emit(null) } // without the home the lists still show, in the phone's zone
        .shareIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_AFTER_MS), replay = 1)

    private val zone: Flow<ZoneId> = home.map { zoneOf(it?.timezone, phoneZone) }.distinctUntilChanged()

    // The chart's "now" line moves on once a minute.
    private val today: Flow<Section<TodayView>> = zone
        .flatMapLatest { zone ->
            daysIn(zone).flatMapLatest { midnight ->
                timeline.today(homeId, midnight).combine(minutes()) { day, nowMs -> todaySection(day, zone, nowMs) }
            }
        }
        .catch { emit(Section.Failed(it.message ?: "today's sounds could not be read")) }

    private val alerts: Flow<Section<List<AlertRow>>> = repository.latestAlerts(homeId, ALERTS_SHOWN)
        .onEach { list -> shownAlerts = list.associateBy { it.id } }
        .combine(zone) { alerts, zone -> ready(alerts.map { alertRow(it, clock(), zone) }) }
        .catch { emit(Section.Failed(it.message ?: "the alerts could not be read")) }

    val state: StateFlow<HomeUiState> = combine(today, alerts, marking, home) { today, alerts, marking, homeDoc ->
        HomeUiState(today, alerts, marking.ids, marking.problem, photo = homeDoc?.photo?.base64, location = homeDoc?.location)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_AFTER_MS), HomeUiState())

    fun markSeen(alertId: String) = mark(alertId, "seen")

    fun markResolved(alertId: String) = mark(alertId, "resolved")

    private fun mark(alertId: String, next: String) {
        val alert = shownAlerts[alertId] ?: return
        if (alertId in marking.value.ids) return
        marking.update { it.copy(ids = it.ids + alertId, problem = null) }
        viewModelScope.launch {
            try {
                // The list shows the new status by itself: Firestore's listener sees the change.
                repository.markAlert(homeId, alertId, current = alert.status, next = next, email = email)
                marking.update { it.copy(ids = it.ids - alertId) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                marking.update {
                    it.copy(ids = it.ids - alertId, problem = "Not marked ${next}: ${e.message}")
                }
            }
        }
    }

    /** Today's midnight now, then each next midnight when it comes. */
    private fun daysIn(zone: ZoneId): Flow<Long> = flow {
        while (true) {
            val now = clock()
            emit(startOfDay(now, zone))
            delay(nextDayStart(now, zone) - now)
        }
    }

    /** The time now, then again at the start of each minute. */
    private fun minutes(): Flow<Long> = flow {
        while (true) {
            val now = clock()
            emit(now)
            delay(MINUTE_MS - now % MINUTE_MS)
        }
    }

    companion object {
        const val ALERTS_SHOWN = 50
        private const val STOP_AFTER_MS = 5_000L
        private const val MINUTE_MS = 60_000L

        /**
         * Which HomeViewModel the screen asks for: one per home and person. Its email signs Seen
         * and Resolved, so whoever signs in next on this phone must not get the last person's.
         */
        fun key(homeId: String, email: String) = "home-$homeId/$email"
    }
}

/** As the wider type, so a later Failed fits in the same flow. */
private fun <T> ready(items: T): Section<T> = Section.Ready(items)

/**
 * The Today tab for [day] ([TodayTimeline]'s answer). Without a copy on the phone, a refusal is
 * shown instead of the day; with one, the copy stays and a line says why it does not change.
 */
internal fun todaySection(day: SavedDay?, zone: ZoneId, nowMs: Long): Section<TodayView> {
    if (day == null) return Section.Loading
    val freshness = day.freshness
    if (freshness is Freshness.Stopped && day.savedAtMs == null) return Section.Failed(freshness.problem)
    val since = day.savedAtMs?.let { "last updated ${clockTime(it, zone)}" }
    val note = when (freshness) {
        // Starting: the server usually answers within a second, so nothing flashes up meanwhile.
        Freshness.Starting, Freshness.Live -> null
        Freshness.Offline -> "Offline · ${since ?: "nothing saved on this phone yet today"}"
        is Freshness.Stopped -> "Not updating: ${freshness.problem} · $since"
    }
    return ready(
        TodayView(
            chart = dayChart(day.events, day.dayStartMs, zone, nowMs),
            rows = eventRows(day.events, zone),
            note = note,
            noteIsProblem = freshness is Freshness.Stopped,
        ),
    )
}

internal fun eventRows(events: List<TimelineEvent>, zone: ZoneId): List<EventRow> =
    events.asReversed().map { event ->
        val detail = listOf(roomLabel(event.room), lasted(event.endMs - event.startMs))
            .filter { it.isNotBlank() }
            .joinToString(" · ")
        EventRow(
            event.id,
            title = event.sound.ifBlank { event.category }.ifBlank { "A sound" },
            detail = detail,
            time = clockTime(event.startMs, zone),
            kind = soundKind(event.category),
        )
    }

/**
 * The alert the Today card shows: the newest open urgent one, else the newest open notice, so a
 * later "water left running" cannot hide a fall. [alerts] are newest first.
 */
internal fun heroAlert(alerts: List<AlertRow>): AlertRow? =
    alerts.firstOrNull { it.canResolve && it.urgent } ?: alerts.firstOrNull { it.canResolve }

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
    canMarkSeen = alert.status == "sent",
    canResolve = alert.status != "resolved",
    type = alert.type,
)
