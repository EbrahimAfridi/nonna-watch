package app.nonnawatch.family.data

import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

/**
 * The family app's data. The flows are live: each emits again when Firestore changes, and a
 * problem (no permission, no network for a long time) ends the flow with a [DataProblem].
 *
 * An interface, so the ViewModels can be tested on the PC without Firebase.
 */
interface FamilyRepository {
    /** The homes whose `memberEmails` holds [email] (lowercase); the rules allow only this query. */
    fun homesOf(email: String): Flow<List<HomeSummary>>

    /** The home, or null when it does not exist. */
    fun home(homeId: String): Flow<Home?>

    /**
     * The events that started at [startMs] or later, the oldest first; it emits again when the
     * phone goes offline or comes back (see [EventsSnapshot.fromServer]).
     */
    fun eventsSince(homeId: String, startMs: Long): Flow<EventsSnapshot>

    /** The newest [limit] alerts, the newest first. */
    fun latestAlerts(homeId: String, limit: Int): Flow<List<Alert>>

    suspend fun saveSettings(homeId: String, change: SettingsChange)

    /** Moves an alert from [current] to [next] (`seen` or `resolved`), signed by [email]. */
    suspend fun markAlert(homeId: String, alertId: String, current: String, next: String, email: String)

    /** Saves the family's check-in question in the home, replacing the one before. */
    suspend fun saveClip(homeId: String, clip: NewClip)

    suspend fun deleteClip(homeId: String)

    /** Saves the family's photo of the person ([jpeg]), replacing the one before. */
    suspend fun savePhoto(homeId: String, jpeg: ByteArray)

    suspend fun deletePhoto(homeId: String)

    /** Saves where the home is, replacing the place saved before. */
    suspend fun saveLocation(homeId: String, location: HomeLocation)
}

/** Something Firestore refused or could not do, said for the person holding the phone. */
class DataProblem(message: String, cause: Throwable? = null) : Exception(message, cause)

class FirestoreFamilyRepository(
    private val db: FirebaseFirestore = FirebaseFirestore.getInstance(),
) : FamilyRepository {

    override fun homesOf(email: String): Flow<List<HomeSummary>> =
        db.collection("homes").whereArrayContains("memberEmails", email).snapshots()
            .map { snapshot ->
                snapshot.documents.map { homeSummaryFrom(it.id, it.data.orEmpty()) }.sortedBy { it.name }
            }
            .explained()

    override fun home(homeId: String): Flow<Home?> =
        db.collection("homes").document(homeId).snapshots()
            .map { if (it.exists()) homeFrom(it.id, it.data.orEmpty()) else null }
            .explained()

    // `start >= midnight ordered by start` needs no extra index (docs/firestore-schema.md).
    // MetadataChanges.INCLUDE: also an answer when only "from the server or not" changes, so the
    // app notices going offline. These answers cost no reads.
    override fun eventsSince(homeId: String, startMs: Long): Flow<EventsSnapshot> =
        db.collection("homes").document(homeId).collection("events")
            .whereGreaterThanOrEqualTo("start", timestampOf(startMs))
            .orderBy("start")
            .snapshots(MetadataChanges.INCLUDE)
            .map { snapshot ->
                EventsSnapshot(
                    events = snapshot.documents.mapNotNull { eventFrom(it.id, it.data.orEmpty()) },
                    fromServer = !snapshot.metadata.isFromCache,
                )
            }
            .explained()

    override fun latestAlerts(homeId: String, limit: Int): Flow<List<Alert>> =
        db.collection("homes").document(homeId).collection("alerts")
            .orderBy("time", Query.Direction.DESCENDING)
            .limit(limit.toLong())
            .snapshots()
            .map { snapshot -> snapshot.documents.mapNotNull { alertFrom(it.id, it.data.orEmpty()) } }
            .explained()

    override suspend fun saveSettings(homeId: String, change: SettingsChange) = writing {
        db.collection("homes").document(homeId).update(settingsUpdate(change)).await()
    }

    override suspend fun markAlert(homeId: String, alertId: String, current: String, next: String, email: String) {
        val update = alertStatusUpdate(current, next, email, FieldValue.serverTimestamp()) ?: return
        writing { db.collection("homes").document(homeId).collection("alerts").document(alertId).update(update).await() }
    }

    override suspend fun saveClip(homeId: String, clip: NewClip) = writing {
        db.collection("homes").document(homeId)
            .update("checkInClip", clipValue(clip, recordedAt = FieldValue.serverTimestamp()))
            .await()
    }

    override suspend fun deleteClip(homeId: String) = writing {
        db.collection("homes").document(homeId).update("checkInClip", FieldValue.delete()).await()
    }

    override suspend fun savePhoto(homeId: String, jpeg: ByteArray) = writing {
        db.collection("homes").document(homeId)
            .update("photo", photoValue(jpeg, takenAt = FieldValue.serverTimestamp()))
            .await()
    }

    override suspend fun deletePhoto(homeId: String) = writing {
        db.collection("homes").document(homeId).update("photo", FieldValue.delete()).await()
    }

    override suspend fun saveLocation(homeId: String, location: HomeLocation) = writing {
        db.collection("homes").document(homeId).update("location", locationValue(location)).await()
    }

    private suspend fun writing(write: suspend () -> Unit) {
        try {
            write()
        } catch (e: FirebaseFirestoreException) {
            throw DataProblem(explain(e), e)
        }
    }

    private fun <T> Flow<T>.explained(): Flow<T> = catch { e ->
        throw if (e is FirebaseFirestoreException) DataProblem(explain(e), e) else e
    }

    private fun explain(e: FirebaseFirestoreException): String = when (e.code) {
        FirebaseFirestoreException.Code.PERMISSION_DENIED ->
            "Firestore refused: this account is not in the home's memberEmails"
        FirebaseFirestoreException.Code.UNAVAILABLE -> "Firestore cannot be reached; check the internet"
        FirebaseFirestoreException.Code.UNAUTHENTICATED -> "you are signed out; sign in again"
        else -> "Firestore: ${e.message ?: e.code.name}"
    }
}
