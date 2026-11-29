package app.nonnawatch.family.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** How current today's timeline on the screen is. */
sealed interface Freshness {
    /** The first seconds: Firestore's server has not answered yet. */
    data object Starting : Freshness

    /** The last answer came from Firestore's server. */
    data object Live : Freshness

    /** No answer from the server: what is shown is this phone's copy. */
    data object Offline : Freshness

    /** Firestore stopped answering; [problem] says why. */
    data class Stopped(val problem: String) : Freshness
}

/**
 * Today's events of one home as this phone has them, the oldest first. [savedAtMs] is when they
 * last came from Firestore's server; null when the phone has no copy of today.
 */
data class SavedDay(
    val dayStartMs: Long,
    val events: List<TimelineEvent>,
    val savedAtMs: Long?,
    val freshness: Freshness,
)

/**
 * Today's timeline, offline first: the screen shows this phone's copy in Room ([cache]), and
 * while it is shown, each answer from Firestore's server replaces that copy. So without internet
 * the Today tab still shows the day as it last was, and since when.
 *
 * Firestore keeps a copy on the phone too, but its answers from that copy only say "offline"
 * here: what is on screen always comes from the server, and [SavedDay.savedAtMs] says when.
 */
class TodayTimeline(
    private val repository: FamilyRepository,
    private val cache: TimelineDao,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /**
     * Today's events from [dayStartMs] (the home's midnight). Null while there is nothing to
     * show yet: no copy of today on the phone, and the server has not answered for a few seconds.
     */
    fun today(homeId: String, dayStartMs: Long): Flow<SavedDay?> = channelFlow {
        val freshness = MutableStateFlow<Freshness>(Freshness.Starting)
        launch {
            delay(STARTING_MS)
            freshness.compareAndSet(Freshness.Starting, Freshness.Offline)
        }
        launch { follow(homeId, dayStartMs, freshness) }
        combine(cache.events(homeId, dayStartMs), cache.day(homeId), freshness) { rows, day, fresh ->
            val savedAtMs = day?.takeIf { it.dayStartMs == dayStartMs }?.savedAtMs
            if (savedAtMs == null && fresh == Freshness.Starting) {
                null
            } else {
                SavedDay(dayStartMs, rows.map { it.toEvent() }, savedAtMs, fresh)
            }
        }.collect { send(it) }
    }

    /** Saves each answer from the server on the phone, and says how current the copy is. */
    private suspend fun follow(homeId: String, dayStartMs: Long, freshness: MutableStateFlow<Freshness>) {
        try {
            repository.eventsSince(homeId, dayStartMs).collect { answer ->
                when {
                    answer.fromServer -> {
                        saving {
                            cache.replaceDay(
                                CachedDayRow(homeId, dayStartMs, savedAtMs = clock()),
                                answer.events.map { cachedRow(homeId, it) },
                            )
                        }
                        freshness.value = Freshness.Live
                    }
                    freshness.value == Freshness.Live -> {
                        // The server just went away: the copy was current until now.
                        saving { cache.saveDay(CachedDayRow(homeId, dayStartMs, savedAtMs = clock())) }
                        freshness.value = Freshness.Offline
                    }
                    // Firestore's own copy while starting: give the server a few more seconds.
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            freshness.value = Freshness.Stopped(e.message ?: "today's sounds could not be read")
        }
    }

    private suspend fun saving(write: suspend () -> Unit) {
        try {
            write()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw DataProblem("this phone's copy could not be saved (${e.message})", e)
        }
    }

    companion object {
        /** How long the server has to answer before the screen says "Offline". */
        const val STARTING_MS = 5_000L
    }
}
