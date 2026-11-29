package app.nonnawatch.listener.local

import com.google.android.gms.tasks.Task
import com.google.firebase.Timestamp
import com.google.firebase.firestore.FirebaseFirestore
import java.time.ZoneId
import java.util.Date
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Where phone-only mode writes (A10): Firestore, signed in as a family member, or a fake in the
 * tests. Both calls return once Firestore's server has the document: while the phone is offline
 * they wait, and Firestore sends the write by itself when the internet is back. They throw if
 * Firestore refuses the write.
 */
interface PhoneSync {
    suspend fun alert(homeId: String, alertId: String, document: Map<String, Any>)

    suspend fun device(homeId: String, deviceId: String, document: Map<String, Any>)
}

/**
 * The hub's id for the same alert, `{type}_{room}_{timeEpochMillis}` (docs/firestore-schema.md),
 * so hub and phone alerts sort and read alike.
 */
fun alertId(room: String, alarm: Alarm) = "${alarm.kind}_${room}_${alarm.atMs}"

/** One device document per room's listener, as the hub and the seed data name it. */
fun deviceId(room: String) = "listener-$room"

/**
 * The alert as the security rules let a phone create it (`validPhoneAlert` in
 * cloud/firestore.rules): only these fields, `source` "phone" and `status` "sent". The hub also
 * writes `answeredBy`, `seenAt` and the like as null; the rules refuse those from a phone, and the
 * family app treats a missing field as null.
 *
 * `timings` is for Experiment 1: when the sound was heard, when the phone decided, and when it
 * handed the alert to Firestore. The rules let nobody change an alert afterwards, so no later time
 * can be added; the family app's `alertReceivedMs` would be the next hop.
 */
fun alertDocument(room: String, alarm: Alarm, zone: ZoneId, sentMs: Long): Map<String, Any> = mapOf(
    "type" to alarm.kind,
    "severity" to "alert",
    "room" to room,
    "time" to timestampOf(alarm.atMs),
    "message" to alarm.message(room, zone),
    "status" to "sent",
    "source" to "phone",
    "timings" to mapOf("capturedMs" to alarm.atMs, "aiDoneMs" to alarm.detectedMs, "alertSentMs" to sentMs),
)

/**
 * This phone's heartbeat, as the rules allow a listener to write it (`validListener`). `target`
 * "local" says the phone works alone; the hub writes "hub" for the phones it hears.
 */
fun heartbeatDocument(room: String, nowMs: Long, online: Boolean, battery: Int?): Map<String, Any> = buildMap {
    put("kind", "listener")
    put("room", room)
    put("lastHeartbeat", timestampOf(nowMs))
    put("online", online)
    put("target", "local")
    if (battery != null) put("battery", battery)
}

internal fun timestampOf(epochMs: Long) = Timestamp(Date(epochMs))

/** The real one: `homes/{homeId}/alerts` and `homes/{homeId}/devices` in Firestore. */
class FirestorePhoneSync(private val db: FirebaseFirestore = FirebaseFirestore.getInstance()) : PhoneSync {
    override suspend fun alert(homeId: String, alertId: String, document: Map<String, Any>) {
        db.collection("homes").document(homeId).collection("alerts").document(alertId).set(document).await()
    }

    override suspend fun device(homeId: String, deviceId: String, document: Map<String, Any>) {
        db.collection("homes").document(homeId).collection("devices").document(deviceId).set(document).await()
    }
}

/** Waits for a Firebase task without kotlinx-coroutines-play-services (no extra library). */
internal suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { waiting ->
    addOnCompleteListener { task ->
        val error = task.exception
        when {
            error != null -> waiting.resumeWithException(error)
            task.isCanceled -> waiting.cancel()
            else -> waiting.resume(task.result)
        }
    }
}
