package app.nonnawatch.family

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.nonnawatch.family.data.FamilyAuth
import app.nonnawatch.family.data.FamilyRepository
import app.nonnawatch.family.data.FamilyUser
import app.nonnawatch.family.data.HomeChoiceStore
import app.nonnawatch.family.data.HomeSummary
import app.nonnawatch.family.data.PushRegistration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Which screen the family app shows. */
sealed interface FamilyUiState {
    /** Firebase has not said yet whether someone is signed in. */
    data object Starting : FamilyUiState

    /** [problem] says why the last sign-in did not work; null after a cancel. */
    data class SignedOut(val busy: Boolean = false, val problem: String? = null) : FamilyUiState

    data class FindingHomes(val email: String) : FamilyUiState

    /** Signed in, but no home lists [email]; or [problem] says why the homes could not be read. */
    data class NoHome(val email: String, val problem: String? = null) : FamilyUiState

    data class ChooseHome(val email: String, val homes: List<HomeSummary>) : FamilyUiState

    /** [canChange]: the person is in more than one home. */
    data class InHome(val email: String, val home: HomeSummary, val canChange: Boolean) : FamilyUiState

    /** Stopping the pushes to this phone before signing out; a few seconds at most. */
    data object SigningOut : FamilyUiState
}

/**
 * MVVM: holds who is signed in and which home is open; the screens send events ([chooseHome],
 * [signOut]) and redraw when [state] changes.
 *
 * Signing in has two steps. The screen shows Google's account picker (it needs the Activity) and
 * passes the token to [signInWithGoogle]; Firebase then checks it here.
 *
 * Once a home is open, this phone is registered for the person's alert pushes ([push], A8), and
 * before signing out it is unregistered, so alerts reach exactly the phones of signed-in members.
 * After signing out, [clearCache] deletes this phone's copy of the timelines (A9).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FamilyViewModel(
    private val auth: FamilyAuth,
    private val repository: FamilyRepository,
    private val choice: HomeChoiceStore,
    private val push: PushRegistration,
    private val log: (String) -> Unit = {},
    private val clearCache: suspend () -> Unit = {},
) : ViewModel() {

    private val signIn = MutableStateFlow(FamilyUiState.SignedOut())
    private val chosen = MutableStateFlow(choice.load())
    private val signingOut = MutableStateFlow(false)
    private var signedIn: FamilyUser? = null

    /** "uid/homeId" pairs registered for pushes this session; each is written once. */
    private val registered = mutableSetOf<String>()

    val state: StateFlow<FamilyUiState> = auth.user
        .onEach { signedIn = it }
        .flatMapLatest { user -> if (user == null) signIn else homesOf(user) }
        .combine(signingOut) { screen, leaving -> if (leaving) FamilyUiState.SigningOut else screen }
        .stateIn(viewModelScope, SharingStarted.Eagerly, FamilyUiState.Starting)

    /** The account picker is open. */
    fun signInStarted() {
        signIn.value = FamilyUiState.SignedOut(busy = true)
    }

    fun signInWithGoogle(idToken: String) {
        viewModelScope.launch {
            try {
                auth.signInWithGoogle(idToken) // the user flow then moves on to the homes
                signIn.value = FamilyUiState.SignedOut()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                signIn.value = FamilyUiState.SignedOut(problem = "Firebase did not accept the sign-in: ${e.message}")
            }
        }
    }

    /** The picker closed without a token: [reason] is null when the person cancelled. */
    fun signInEnded(reason: String?) {
        signIn.value = FamilyUiState.SignedOut(problem = reason?.let { "Sign-in did not work: $it" })
    }

    fun chooseHome(homeId: String) {
        choice.save(homeId)
        chosen.value = homeId
    }

    /** Back to the list of homes. */
    fun changeHome() {
        choice.save(null)
        chosen.value = null
    }

    fun signOut() {
        if (signingOut.value) return // a second tap
        signingOut.value = true
        // The next person on this phone chooses their own home.
        choice.save(null)
        chosen.value = null
        val user = signedIn
        viewModelScope.launch {
            // First, while still signed in (the rules need it): this phone gets no more alerts.
            // Offline this cannot finish; after a few seconds sign-out goes ahead anyway.
            if (user != null) {
                try {
                    if (withTimeoutOrNull(UNREGISTER_WAIT_MS) { push.unregister(user) } == null) {
                        log("Pushes not stopped in time; this phone may still get alerts")
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    log("Pushes not stopped: $e")
                }
            }
            registered.clear()
            try {
                auth.signOut()
            } finally {
                // After signing out, Firestore sends no more of the home, so nothing is saved again.
                forgetTimelines()
                signingOut.value = false
            }
        }
    }

    /** The next person on this phone sees none of the last one's homes, also offline. */
    private suspend fun forgetTimelines() {
        try {
            clearCache()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("This phone's copy of the timeline was not deleted: $e")
        }
    }

    private fun homesOf(user: FamilyUser): Flow<FamilyUiState> =
        repository.homesOf(user.email)
            .combine(chosen) { homes, chosenId -> open(user.email, homes, chosenId) }
            .onEach { if (it is FamilyUiState.InHome) registerPush(user, it.home.id) }
            .onStart { emit(FamilyUiState.FindingHomes(user.email)) }
            .catch { emit(FamilyUiState.NoHome(user.email, problem = it.message ?: "the homes could not be read")) }

    /** Registers once per person and home; a failure is tried again the next time the home opens. */
    private fun registerPush(user: FamilyUser, homeId: String) {
        val key = "${user.uid}/$homeId"
        if (!registered.add(key)) return
        viewModelScope.launch {
            try {
                push.register(user, homeId)
            } catch (e: CancellationException) {
                registered.remove(key)
                throw e
            } catch (e: Exception) {
                registered.remove(key)
                log("Not registered for pushes: $e")
            }
        }
    }

    /** One home opens by itself; with more, the one picked before, or the list to pick from. */
    private fun open(email: String, homes: List<HomeSummary>, chosenId: String?): FamilyUiState {
        if (homes.isEmpty()) return FamilyUiState.NoHome(email)
        val home = homes.firstOrNull { it.id == chosenId } ?: homes.singleOrNull()
        return if (home == null) {
            FamilyUiState.ChooseHome(email, homes)
        } else {
            FamilyUiState.InHome(email, home, canChange = homes.size > 1)
        }
    }

    private companion object {
        const val UNREGISTER_WAIT_MS = 5_000L
    }
}
