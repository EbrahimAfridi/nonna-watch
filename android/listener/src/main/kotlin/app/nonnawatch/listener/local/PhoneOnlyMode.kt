package app.nonnawatch.listener.local

import app.nonnawatch.listener.audio.AudioChunk
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** What phone-only mode is doing, for the screen. */
data class PhoneOnlyState(
    val homeId: String,
    /** False while the sound model loads. */
    val ready: Boolean = false,
    /** The strongest household sound in the last second; null when nothing on the list was heard. */
    val heard: Detection? = null,
    /** Alerts Firestore's server has. */
    val sent: Int = 0,
    /** Alerts written on the phone that Firestore's server does not have yet (no internet). */
    val waiting: Int = 0,
    /** The last alert raised, and how its write went. */
    val last: LastAlert? = null,
    /** Why the last heartbeat was refused; null while they go through. */
    val heartbeatProblem: String? = null,
)

data class LastAlert(val alarm: Alarm, val sent: Boolean = false, val problem: String? = null)

/** Phone-only mode could not start; [message] is shown on the listener screen. */
class PhoneOnlyProblem(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Phone-only mode (A10): the phone hears, decides and alerts by itself, with no hub.
 *
 * The microphone's chunks come in through [hear], which never blocks; [run] loads the sound model,
 * listens through [PhoneDetector], and writes each alert to `homes/{homeId}/alerts` and this
 * phone's heartbeat to `homes/{homeId}/devices` through [sync], every [HEARTBEAT_MS] and once more,
 * offline, when it stops. Writes made without internet wait in Firestore's own queue on the phone
 * and go out when it is back; the screen counts them as waiting.
 */
class PhoneOnlyMode(
    private val openModel: () -> SoundModel,
    private val sync: PhoneSync,
    private val homeId: String,
    private val room: String,
    private val zone: ZoneId,
    private val clock: () -> Long,
    private val battery: () -> Int?,
    private val log: (String) -> Unit = {},
) {
    // While the model loads or a slow moment passes, up to this many seconds wait; older ones go.
    private val chunks = Channel<AudioChunk>(QUEUE_SECONDS, BufferOverflow.DROP_OLDEST)

    private val _state = MutableStateFlow(PhoneOnlyState(homeId))
    val state: StateFlow<PhoneOnlyState> = _state.asStateFlow()

    /** One second from the microphone. */
    fun hear(chunk: AudioChunk) {
        chunks.trySend(chunk)
    }

    /**
     * Listens until cancelled. Classifying takes processor time, so call it off the main thread.
     * Throws [PhoneOnlyProblem] if the sound model cannot be used.
     */
    suspend fun run() {
        val model = try {
            openModel()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw PhoneOnlyProblem("the sound model could not be loaded (${e.message})", e)
        }
        try {
            val detector = try {
                PhoneDetector(model, clock)
            } catch (e: IllegalArgumentException) {
                throw PhoneOnlyProblem("the sound model is not the expected one: ${e.message}", e)
            }
            _state.update { it.copy(ready = true) }
            coroutineScope {
                launch { heartbeats() }
                for (chunk in chunks) {
                    val heard = detector.hear(chunk)
                    _state.update { it.copy(heard = heard.detections.maxByOrNull { found -> found.score }) }
                    for (alarm in heard.alarms) launch { send(alarm) }
                }
            }
        } finally {
            model.close()
            withContext(NonCancellable) { sayOffline() }
        }
    }

    private suspend fun send(alarm: Alarm) {
        log("ALERT ${alarm.kind} in the $room, heard ${alarm.detectedMs - alarm.atMs} ms before it was decided")
        _state.update { it.copy(waiting = it.waiting + 1, last = LastAlert(alarm)) }
        val problem = try {
            sync.alert(homeId, alertId(room, alarm), alertDocument(room, alarm, zone, sentMs = clock()))
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("The alert was not saved: $e")
            e.message ?: e.toString()
        }
        _state.update {
            it.copy(
                sent = if (problem == null) it.sent + 1 else it.sent,
                waiting = it.waiting - 1,
                last = if (it.last?.alarm == alarm) LastAlert(alarm, sent = problem == null, problem) else it.last,
            )
        }
    }

    private suspend fun heartbeats() = coroutineScope {
        while (true) {
            launch { heartbeat() } // without internet it waits; the next one does not wait for it
            delay(HEARTBEAT_MS)
        }
    }

    private suspend fun heartbeat() {
        val problem = try {
            sync.device(homeId, deviceId(room), heartbeatDocument(room, clock(), online = true, battery()))
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("Heartbeat not saved: $e")
            e.message ?: e.toString()
        }
        _state.update { it.copy(heartbeatProblem = problem) }
    }

    /**
     * Tells the family app this phone stopped listening. Firestore queues the write on the phone
     * at once; waiting for the server is only for a moment, so stopping is not held up offline.
     */
    private suspend fun sayOffline() {
        try {
            withTimeoutOrNull(GOODBYE_WAIT_MS) {
                sync.device(homeId, deviceId(room), heartbeatDocument(room, clock(), online = false, battery()))
            }
        } catch (e: Exception) {
            log("The last heartbeat was not saved: $e")
        }
    }

    companion object {
        /** As often as the hub writes heartbeats (`heartbeatMinutes`, D7). */
        const val HEARTBEAT_MS = 5 * 60_000L

        const val QUEUE_SECONDS = 10

        const val GOODBYE_WAIT_MS = 2_000L
    }
}
