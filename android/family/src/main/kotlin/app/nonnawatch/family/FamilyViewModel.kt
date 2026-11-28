package app.nonnawatch.family

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.nonnawatch.family.data.FamilyAuth
import app.nonnawatch.family.data.FamilyRepository
import app.nonnawatch.family.data.FamilyUser
import app.nonnawatch.family.data.HomeChoiceStore
import app.nonnawatch.family.data.HomeSummary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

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
}

/**
 * MVVM: holds who is signed in and which home is open; the screens send events ([chooseHome],
 * [signOut]) and redraw when [state] changes.
 *
 * Signing in has two steps. The screen shows Google's account picker (it needs the Activity) and
 * passes the token to [signInWithGoogle]; Firebase then checks it here.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FamilyViewModel(
    private val auth: FamilyAuth,
    private val repository: FamilyRepository,
    private val choice: HomeChoiceStore,
) : ViewModel() {

    private val signIn = MutableStateFlow(FamilyUiState.SignedOut())
    private val chosen = MutableStateFlow(choice.load())

    val state: StateFlow<FamilyUiState> = auth.user
        .flatMapLatest { user -> if (user == null) signIn else homesOf(user) }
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
        // The next person on this phone chooses their own home.
        choice.save(null)
        chosen.value = null
        viewModelScope.launch { auth.signOut() }
    }

    private fun homesOf(user: FamilyUser): Flow<FamilyUiState> =
        repository.homesOf(user.email)
            .combine(chosen) { homes, chosenId -> open(user.email, homes, chosenId) }
            .onStart { emit(FamilyUiState.FindingHomes(user.email)) }
            .catch { emit(FamilyUiState.NoHome(user.email, problem = it.message ?: "the homes could not be read")) }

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
}
