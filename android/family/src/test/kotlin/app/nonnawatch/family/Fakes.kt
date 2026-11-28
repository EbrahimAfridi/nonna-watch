package app.nonnawatch.family

import app.nonnawatch.family.data.Alert
import app.nonnawatch.family.data.FamilyAuth
import app.nonnawatch.family.data.FamilyRepository
import app.nonnawatch.family.data.FamilyUser
import app.nonnawatch.family.data.Home
import app.nonnawatch.family.data.HomeChoiceStore
import app.nonnawatch.family.data.HomeSummary
import app.nonnawatch.family.data.SettingsChange
import app.nonnawatch.family.data.TimelineEvent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

/* Stand-ins for Firebase, so the ViewModels run on the PC. The emails are made up. */

val LUCA = FamilyUser(email = "luca@example.com", name = "Luca")

class FakeAuth(signedIn: FamilyUser? = null) : FamilyAuth {
    override val user = MutableStateFlow(signedIn)
    val tokens = mutableListOf<String>()
    var signsInAs = LUCA
    var refusal: Exception? = null
    var signOuts = 0

    override suspend fun signInWithGoogle(idToken: String) {
        tokens += idToken
        refusal?.let { throw it }
        user.value = signsInAs
    }

    override suspend fun signOut() {
        signOuts += 1
        user.value = null
    }
}

class FakeChoiceStore(var homeId: String? = null) : HomeChoiceStore {
    override fun load() = homeId

    override fun save(homeId: String?) {
        this.homeId = homeId
    }
}

/** Firestore as lists the test sets. Set a problem to make that read end in an error. */
class FakeRepository : FamilyRepository {
    val homes = MutableStateFlow<List<HomeSummary>>(emptyList())
    var homesProblem: Exception? = null
    val askedForHomesOf = mutableListOf<String>()

    /** Nothing until the test emits: like Firestore before its first answer. */
    val homeDoc = MutableSharedFlow<Home?>(replay = 1)
    var homeProblem: Exception? = null

    val events = MutableStateFlow<List<TimelineEvent>>(emptyList())
    var eventsProblem: Exception? = null
    val eventsAskedSince = mutableListOf<Long>()

    val alerts = MutableStateFlow<List<Alert>>(emptyList())

    val saved = mutableListOf<SettingsChange>()
    var saveProblem: Exception? = null

    /** When set, a save waits for it, so the test can look while it is saving. */
    var saveGate: CompletableDeferred<Unit>? = null

    override fun homesOf(email: String): Flow<List<HomeSummary>> = flow {
        askedForHomesOf += email
        homesProblem?.let { throw it }
        emitAll(homes)
    }

    override fun home(homeId: String): Flow<Home?> = flow {
        homeProblem?.let { throw it }
        emitAll(homeDoc)
    }

    override fun eventsSince(homeId: String, startMs: Long): Flow<List<TimelineEvent>> = flow {
        eventsAskedSince += startMs
        eventsProblem?.let { throw it }
        emitAll(events.map { all -> all.filter { it.startMs >= startMs } })
    }

    override fun latestAlerts(homeId: String, limit: Int): Flow<List<Alert>> = alerts

    override suspend fun saveSettings(homeId: String, change: SettingsChange) {
        saveGate?.await()
        saveProblem?.let { throw it }
        saved += change
    }
}
