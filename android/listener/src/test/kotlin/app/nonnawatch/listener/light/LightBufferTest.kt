package app.nonnawatch.listener.light

import app.nonnawatch.core.Room
import app.nonnawatch.core.protocol.LightState
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LightBufferTest {
    private val dao = FakeWaitingLightDao()
    private var now = NOW
    private val logged = mutableListOf<String>()
    private val buffer = LightBuffer(dao, Room.KITCHEN, clock = { now }, log = { logged += it })

    private fun change(tsMs: Long, state: LightState = LightState.DARK, lux: Float = 3f) =
        LightChange(tsMs, state, lux)

    @Test
    fun savedChangesWaitOldestFirstWithTheirOwnTime() = runTest {
        buffer.save(change(NOW - 2_000, LightState.DARK, 3f))
        buffer.save(change(NOW - 1_000, LightState.BRIGHT, 112f))

        assertEquals(
            listOf(change(NOW - 2_000, LightState.DARK, 3f), change(NOW - 1_000, LightState.BRIGHT, 112f)),
            buffer.waiting().map { it.change },
        )
        assertEquals(2, buffer.waiting.value)
        assertEquals(2L, buffer.saved.value) // the link sends after each save
    }

    @Test
    fun sentChangesAreDeleted() = runTest {
        buffer.save(change(NOW - 2_000))
        buffer.save(change(NOW - 1_000))
        val first = buffer.waiting().first()

        buffer.sent(listOf(first.id))

        assertEquals(listOf(change(NOW - 1_000)), buffer.waiting().map { it.change })
        assertEquals(1, buffer.waiting.value)
    }

    @Test
    fun aChangeOlderThanADayIsDeleted() = runTest {
        buffer.save(change(NOW - LightBuffer.MAX_AGE_MS - 1))
        buffer.save(change(NOW - LightBuffer.MAX_AGE_MS))

        assertEquals(listOf(change(NOW - LightBuffer.MAX_AGE_MS)), buffer.waiting().map { it.change })
    }

    @Test
    fun afterMovingToAnotherRoomTheOldRoomsChangesAreDeleted() = runTest {
        LightBuffer(dao, Room.BEDROOM, clock = { now }).save(change(NOW - 5_000))
        buffer.save(change(NOW - 1_000))

        buffer.tidy() // listening starts in the kitchen

        assertEquals(listOf(Room.KITCHEN.id), dao.rows.map { it.room })
        assertEquals(1, buffer.waiting.value)
    }

    @Test
    fun tidyingCountsWhatWaitedFromBefore() = runTest {
        // Saved before the app was closed; a new buffer starts counting from the database.
        LightBuffer(dao, Room.KITCHEN, clock = { now }).save(change(NOW - 1_000))
        assertEquals(0, buffer.waiting.value)

        buffer.tidy()

        assertEquals(1, buffer.waiting.value)
    }

    @Test
    fun atMostFiveHundredAreKeptTheNewest() = runTest {
        repeat(LightBuffer.MAX_WAITING + 3) { i -> buffer.save(change(NOW - 10_000 + i)) }

        val waiting = buffer.waiting()
        assertEquals(LightBuffer.MAX_WAITING, waiting.size)
        assertEquals(NOW - 10_000 + 3, waiting.first().change.tsMs) // the three oldest went
    }

    @Test
    fun aRowThatNoLongerReadsAsALightChangeIsDropped() = runTest {
        dao.insert(WaitingLightRow(room = Room.KITCHEN.id, tsMs = NOW - 2_000, state = "dim", lux = 15f))
        buffer.save(change(NOW - 1_000))

        assertEquals(listOf(change(NOW - 1_000)), buffer.waiting().map { it.change })
        assertEquals(1, dao.rows.size)
    }

    @Test
    fun aBrokenDatabaseIsLoggedAndListeningGoesOn() = runTest {
        dao.broken = true

        buffer.save(change(NOW)) // does not throw
        assertEquals(emptyList<WaitingLight>(), buffer.waiting())
        buffer.sent(listOf(1L))
        buffer.tidy()

        assertEquals(0L, buffer.saved.value) // nothing saved, so nothing to send
        assertEquals(4, logged.size)
        assertTrue(logged.first().startsWith("Could not save a light change"))
    }

    private companion object {
        const val NOW = 1_795_698_222_000L
    }
}
