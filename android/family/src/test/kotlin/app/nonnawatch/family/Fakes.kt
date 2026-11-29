package app.nonnawatch.family

import app.nonnawatch.family.data.Alert
import app.nonnawatch.family.data.FamilyAuth
import app.nonnawatch.family.data.FamilyRepository
import app.nonnawatch.family.data.FamilyUser
import app.nonnawatch.family.data.Home
import app.nonnawatch.family.data.HomeChoiceStore
import app.nonnawatch.family.data.HomeSummary
import app.nonnawatch.family.data.NewClip
import app.nonnawatch.family.data.PushRegistration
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

val LUCA = FamilyUser(email = "luca@example.com", name = "Luca", uid = "uid-luca")

/** [calls] can be shared with a FakePushRegistration, to see what came first. */
class FakeAuth(signedIn: FamilyUser? = null, private val calls: MutableList<String> = mutableListOf()) : FamilyAuth {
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
        calls += "sign out"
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

    /** (alertId, current, next, email) of each alert marked. */
    val marked = mutableListOf<List<String>>()
    var markProblem: Exception? = null

    val savedClips = mutableListOf<NewClip>()
    var clipDeletes = 0
    var clipProblem: Exception? = null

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

    override suspend fun markAlert(homeId: String, alertId: String, current: String, next: String, email: String) {
        saveGate?.await()
        markProblem?.let { throw it }
        marked += listOf(alertId, current, next, email)
    }

    override suspend fun saveClip(homeId: String, clip: NewClip) {
        saveGate?.await()
        clipProblem?.let { throw it }
        savedClips += clip
    }

    override suspend fun deleteClip(homeId: String) {
        clipProblem?.let { throw it }
        clipDeletes += 1
    }
}

/** Records what the ViewModel asked; [unregisterGate] holds an unregister, like no network. */
class FakePushRegistration(private val calls: MutableList<String> = mutableListOf()) : PushRegistration {
    val log: List<String> get() = calls
    var problem: Exception? = null
    var unregisterGate: CompletableDeferred<Unit>? = null

    override suspend fun register(user: FamilyUser, homeId: String) {
        calls += "register ${user.uid} $homeId"
        problem?.let { throw it }
    }

    override suspend fun unregister(user: FamilyUser) {
        calls += "unregister ${user.uid}"
        unregisterGate?.await()
        problem?.let { throw it }
    }
}

/** A microphone that "records" [recording]; set [startProblem] or [stopProblem] to make it fail. */
class FakeRecorder(var recording: ByteArray = ByteArray(40_000) { 1 }) : VoiceRecorder {
    var startProblem: Exception? = null
    var stopProblem: Exception? = null
    var recordingNow = false
    var cancels = 0

    override fun start() {
        startProblem?.let { throw it }
        recordingNow = true
    }

    override fun stop(): ByteArray {
        recordingNow = false
        stopProblem?.let { throw it }
        return recording
    }

    override fun cancel() {
        recordingNow = false
        cancels += 1
    }
}

/** "Plays" until the test completes [done]. */
class FakePlayer : VoicePlayer {
    val played = mutableListOf<ByteArray>()
    var done = CompletableDeferred<Unit>()

    override suspend fun play(audio: ByteArray) {
        played += audio
        done.await()
    }
}
