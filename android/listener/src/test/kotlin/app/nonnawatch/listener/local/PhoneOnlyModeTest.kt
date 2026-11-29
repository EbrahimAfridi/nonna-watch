package app.nonnawatch.listener.local

import java.time.ZoneId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Phone-only mode (A10): what reaches Firestore, when, and what the screen is told. */
@OptIn(ExperimentalCoroutinesApi::class)
class PhoneOnlyModeTest {

    /** Firestore, as phone-only mode sees it: records each write, and can wait or refuse. */
    private class FakeSync : PhoneSync {
        val alerts = mutableListOf<Triple<String, String, Map<String, Any>>>()
        val devices = mutableListOf<Triple<String, String, Map<String, Any>>>()
        var alertGate: CompletableDeferred<Unit>? = null // no internet until completed
        var refusal: Exception? = null

        override suspend fun alert(homeId: String, alertId: String, document: Map<String, Any>) {
            alerts += Triple(homeId, alertId, document)
            alertGate?.await()
            refusal?.let { throw it }
        }

        override suspend fun device(homeId: String, deviceId: String, document: Map<String, Any>) {
            devices += Triple(homeId, deviceId, document)
            refusal?.let { throw it }
        }
    }

    private val sync = FakeSync()
    private val utc: ZoneId = ZoneId.of("UTC")

    /** The model hears a scream in every window while this is true. */
    private var scream = false
    private val model = FakeSoundModel { if (scream) mapOf("Screaming" to 0.9f) else emptyMap() }

    private fun TestScope.mode(openModel: () -> SoundModel = { model }) = PhoneOnlyMode(
        openModel = openModel,
        sync = sync,
        homeId = "maria",
        room = "kitchen",
        zone = utc,
        clock = { START_MS + testScheduler.currentTime },
        battery = { 87 },
    )

    /** Starts the mode as the service does; cancelling the job is stopping. */
    private fun TestScope.started(mode: PhoneOnlyMode): Job {
        val job = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { mode.run() }
        runCurrent()
        return job
    }

    @Test
    fun aScreamGoesToTheHomesAlertsAndTheScreenCountsIt() = runTest {
        val mode = mode()
        started(mode)

        mode.hear(quietSecond(START_MS))
        runCurrent()
        scream = true
        mode.hear(quietSecond(START_MS + 1_000))
        runCurrent()

        val (homeId, alertId, document) = sync.alerts.single()
        assertEquals("maria", homeId)
        assertEquals("scream_kitchen_${START_MS + 500}", alertId) // the window half a second in
        assertEquals("Nonna Watch: Screaming heard in the kitchen at 13:03:12.", document["message"])
        assertEquals("phone", document["source"])
        val state = mode.state.value
        assertEquals(1, state.sent)
        assertEquals(0, state.waiting)
        assertEquals(LastAlert(Alarm("scream", START_MS + 500, START_MS), sent = true), state.last)
        assertEquals(Detection("scream", 0.9f, "Screaming"), state.heard)
    }

    @Test
    fun withoutInternetTheAlertWaitsOnThePhoneAndIsCounted() = runTest {
        sync.alertGate = CompletableDeferred()
        val mode = mode()
        started(mode)
        scream = true

        mode.hear(quietSecond(START_MS))
        runCurrent()
        assertEquals(1, mode.state.value.waiting)
        assertFalse(mode.state.value.last!!.sent)

        sync.alertGate!!.complete(Unit) // the internet is back
        runCurrent()
        assertEquals(0, mode.state.value.waiting)
        assertEquals(1, mode.state.value.sent)
        assertTrue(mode.state.value.last!!.sent)
    }

    @Test
    fun aRefusedAlertSaysWhy() = runTest {
        val mode = mode()
        started(mode)
        sync.refusal = IllegalStateException("PERMISSION_DENIED: Missing or insufficient permissions.")
        scream = true

        mode.hear(quietSecond(START_MS))
        runCurrent()

        assertEquals(0, mode.state.value.sent)
        assertEquals("PERMISSION_DENIED: Missing or insufficient permissions.", mode.state.value.last!!.problem)
    }

    @Test
    fun theHeartbeatGoesOutAtOnceThenEveryFiveMinutes() = runTest {
        val mode = mode()
        started(mode)
        assertTrue(mode.state.value.ready)
        assertEquals(1, sync.devices.size)

        advanceTimeBy(PhoneOnlyMode.HEARTBEAT_MS)
        runCurrent()

        assertEquals(2, sync.devices.size)
        val (homeId, deviceId, document) = sync.devices.last()
        assertEquals("maria", homeId)
        assertEquals("listener-kitchen", deviceId)
        assertEquals(heartbeatDocument("kitchen", START_MS + PhoneOnlyMode.HEARTBEAT_MS, online = true, battery = 87), document)
        assertNull(mode.state.value.heartbeatProblem)
    }

    @Test
    fun aRefusedHeartbeatIsShown() = runTest {
        sync.refusal = IllegalStateException("PERMISSION_DENIED: Missing or insufficient permissions.")
        val mode = mode()
        started(mode)

        assertEquals("PERMISSION_DENIED: Missing or insufficient permissions.", mode.state.value.heartbeatProblem)
    }

    @Test
    fun stoppingClosesTheModelAndSaysThePhoneIsOffline() = runTest {
        val mode = mode()
        val job = started(mode)

        job.cancel()
        runCurrent()

        assertTrue(model.closed)
        assertEquals(false, sync.devices.last().third["online"])
    }

    @Test
    fun aModelThatCannotLoadStopsWithTheReason() = runTest {
        val mode = mode(openModel = { throw IllegalStateException("yamnet.tflite not found") })

        val problem = runCatching { mode.run() }.exceptionOrNull()

        assertTrue(problem is PhoneOnlyProblem)
        assertEquals("the sound model could not be loaded (yamnet.tflite not found)", problem!!.message)
        assertFalse(mode.state.value.ready)
    }

    @Test
    fun secondsHeardWhileTheModelLoadsWaitTheirTurn() = runTest {
        val mode = mode()
        scream = true
        mode.hear(quietSecond(START_MS)) // before run() has loaded the model

        started(mode)

        assertEquals(1, sync.alerts.size)
    }

    private companion object {
        /** 29 November 2026, 13:03:12 UTC. */
        const val START_MS = 1_795_957_392_000L
    }
}
