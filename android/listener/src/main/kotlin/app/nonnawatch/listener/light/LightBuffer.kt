package app.nonnawatch.listener.light

import app.nonnawatch.core.Room
import app.nonnawatch.core.protocol.LightState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** A light change in the buffer; [id] says which one was sent. */
data class WaitingLight(val id: Long, val change: LightChange)

/**
 * Light changes on their way to the hub (A5). Every change is saved here first and sent from
 * here, so a change made while the hub cannot be reached waits on the phone, also through a
 * restart, and goes out after the next welcome with its original time (docs/api-contract.md,
 * "Reconnecting").
 *
 * Only changes from [room] are sent; after the phone moves to another room, the old room's are
 * deleted, because the hub would file them under the new one. A change older than 24 hours is
 * deleted too, and at most [MAX_WAITING] are kept, the newest.
 *
 * A database problem is logged and never stops listening: the change is then lost, as before A5.
 */
class LightBuffer(
    private val dao: WaitingLightDao,
    private val room: Room,
    private val clock: () -> Long = System::currentTimeMillis,
    private val log: (String) -> Unit = {},
) {
    private val _saved = MutableStateFlow(0L)

    /** Goes up by one with every change saved; the link to the hub sends what waits each time. */
    val saved: StateFlow<Long> = _saved.asStateFlow()

    private val _waiting = MutableStateFlow(0)

    /** How many changes from this room wait for the hub, for the screen. */
    val waiting: StateFlow<Int> = _waiting.asStateFlow()

    /** Once when listening starts: deletes what can no longer be sent, and counts the rest. */
    suspend fun tidy() {
        safely("tidy the waiting light changes") {
            deleteStale()
            countWaiting()
        }
    }

    suspend fun save(change: LightChange) {
        val saved = safely("save a light change") {
            dao.insert(
                WaitingLightRow(room = room.id, tsMs = change.tsMs, state = change.state.wire, lux = change.lux),
            )
            dao.keepNewest(MAX_WAITING)
            countWaiting()
        }
        if (saved != null) _saved.value += 1
    }

    /** What waits to be sent, the oldest first. */
    suspend fun waiting(): List<WaitingLight> =
        safely("read the waiting light changes") {
            deleteStale()
            val rows = dao.oldest(room.id, MAX_WAITING)
            // A row that no longer reads as a light change can never be sent; it goes.
            val broken = rows.filter { stateOf(it) == null }
            if (broken.isNotEmpty()) dao.delete(broken.map { it.id })
            rows.mapNotNull { row ->
                val state = stateOf(row) ?: return@mapNotNull null
                WaitingLight(row.id, LightChange(row.tsMs, state, row.lux))
            }
        }.orEmpty()

    /** Deletes the changes the hub was sent. */
    suspend fun sent(ids: List<Long>) {
        if (ids.isEmpty()) return
        safely("delete the sent light changes") {
            dao.delete(ids)
            countWaiting()
        }
    }

    private suspend fun deleteStale() = dao.deleteStale(room.id, oldestMs = clock() - MAX_AGE_MS)

    private suspend fun countWaiting() {
        _waiting.value = dao.count(room.id)
    }

    private fun stateOf(row: WaitingLightRow): LightState? = LightState.entries.firstOrNull { it.wire == row.state }

    /** Runs [block]; a database problem (full storage, a broken file) is logged and gives null. */
    private suspend fun <T> safely(what: String, block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        log("Could not $what: $e")
        null
    }

    companion object {
        /** Lights change a few times a day, so this only matters if the hub never comes back. */
        const val MAX_WAITING = 500
        const val MAX_AGE_MS = 24 * 60 * 60 * 1_000L
    }
}
