package app.nonnawatch.family

import app.nonnawatch.family.data.DataProblem
import app.nonnawatch.family.data.HomeSummary
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FamilyViewModelTest {
    private val maria = HomeSummary("maria", "Maria")
    private val nonnoPiero = HomeSummary("piero", "Piero")

    /** What auth and push were asked, in order. */
    private val calls = mutableListOf<String>()
    private val auth = FakeAuth(calls = calls)
    private val repository = FakeRepository()
    private val choice = FakeChoiceStore()
    private val push = FakePushRegistration(calls)
    private val logged = mutableListOf<String>()

    private fun viewModel() = FamilyViewModel(auth, repository, choice, push, log = { logged += it })

    // viewModelScope runs on Android's main thread; in a PC test a test dispatcher stands in.
    @Before
    fun useTestMainThread() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun restoreMainThread() {
        Dispatchers.resetMain()
    }

    @Test
    fun signedOutItAsksToSignIn() {
        assertEquals(FamilyUiState.SignedOut(), viewModel().state.value)
    }

    @Test
    fun signingInOpensTheOnlyHomeAndAsksWithTheLowercaseEmail() {
        repository.homes.value = listOf(maria)
        auth.signsInAs = LUCA
        val viewModel = viewModel()

        viewModel.signInStarted()
        assertEquals(FamilyUiState.SignedOut(busy = true), viewModel.state.value)
        viewModel.signInWithGoogle("google-id-token")

        assertEquals(listOf("google-id-token"), auth.tokens)
        assertEquals(listOf("luca@example.com"), repository.askedForHomesOf)
        assertEquals(FamilyUiState.InHome(LUCA.email, maria, canChange = false), viewModel.state.value)
    }

    @Test
    fun whenFirebaseRefusesTheScreenSaysWhy() {
        auth.refusal = IllegalStateException("This credential is already associated with a different user account.")
        val viewModel = viewModel()

        viewModel.signInStarted()
        viewModel.signInWithGoogle("google-id-token")

        assertEquals(
            FamilyUiState.SignedOut(
                problem = "Firebase did not accept the sign-in: " +
                    "This credential is already associated with a different user account.",
            ),
            viewModel.state.value,
        )
    }

    @Test
    fun closingThePickerIsNotAProblemButAFailureIsShown() {
        val viewModel = viewModel()

        viewModel.signInStarted()
        viewModel.signInEnded(reason = null)
        assertEquals(FamilyUiState.SignedOut(), viewModel.state.value)

        viewModel.signInStarted()
        viewModel.signInEnded("there is no Google account on this phone; add one in Settings → Accounts")
        assertEquals(
            FamilyUiState.SignedOut(
                problem = "Sign-in did not work: there is no Google account on this phone; add one in Settings → Accounts",
            ),
            viewModel.state.value,
        )
    }

    @Test
    fun alreadySignedInItOpensStraightAway() {
        auth.user.value = LUCA
        repository.homes.value = listOf(maria)

        assertEquals(FamilyUiState.InHome(LUCA.email, maria, canChange = false), viewModel().state.value)
    }

    @Test
    fun withSeveralHomesThePersonPicksOneAndItIsRemembered() {
        auth.user.value = LUCA
        repository.homes.value = listOf(maria, nonnoPiero)
        val viewModel = viewModel()
        assertEquals(FamilyUiState.ChooseHome(LUCA.email, listOf(maria, nonnoPiero)), viewModel.state.value)

        viewModel.chooseHome("piero")

        assertEquals(FamilyUiState.InHome(LUCA.email, nonnoPiero, canChange = true), viewModel.state.value)
        assertEquals("piero", choice.homeId)

        viewModel.changeHome()
        assertEquals(FamilyUiState.ChooseHome(LUCA.email, listOf(maria, nonnoPiero)), viewModel.state.value)
        assertNull(choice.homeId)
    }

    @Test
    fun theHomePickedLastTimeOpensByItself() {
        auth.user.value = LUCA
        repository.homes.value = listOf(maria, nonnoPiero)
        choice.homeId = "piero"

        assertEquals(FamilyUiState.InHome(LUCA.email, nonnoPiero, canChange = true), viewModel().state.value)
    }

    @Test
    fun anAccountInNoHomeIsToldSo() {
        auth.user.value = LUCA

        assertEquals(FamilyUiState.NoHome(LUCA.email), viewModel().state.value)
    }

    @Test
    fun beingTakenOutOfTheHomeClosesIt() {
        auth.user.value = LUCA
        repository.homes.value = listOf(maria)
        val viewModel = viewModel()

        repository.homes.value = emptyList() // someone removed this email from memberEmails

        assertEquals(FamilyUiState.NoHome(LUCA.email), viewModel.state.value)
    }

    @Test
    fun whenTheHomesCannotBeReadTheScreenSaysWhy() {
        auth.user.value = LUCA
        repository.homesProblem = DataProblem("Firestore cannot be reached; check the internet")

        assertEquals(
            FamilyUiState.NoHome(LUCA.email, problem = "Firestore cannot be reached; check the internet"),
            viewModel().state.value,
        )
    }

    @Test
    fun signingOutForgetsTheHome() {
        auth.user.value = LUCA
        repository.homes.value = listOf(maria, nonnoPiero)
        choice.homeId = "maria"
        val viewModel = viewModel()

        viewModel.signOut()

        assertEquals(1, auth.signOuts)
        assertNull(choice.homeId)
        assertEquals(FamilyUiState.SignedOut(), viewModel.state.value)
    }

    // ---- pushes (A8) ----

    @Test
    fun openingAHomeRegistersThisPhoneForItsPushesOnce() {
        auth.user.value = LUCA
        repository.homes.value = listOf(maria)
        val viewModel = viewModel()

        repository.homes.value = listOf(maria.copy(name = "Maria Rossi")) // the list emits again

        assertEquals(listOf("register uid-luca maria"), push.log)
        assertEquals(FamilyUiState.InHome(LUCA.email, maria.copy(name = "Maria Rossi"), canChange = false), viewModel.state.value)
    }

    @Test
    fun aFailedRegistrationIsTriedAgainNextTime() {
        auth.user.value = LUCA
        repository.homes.value = listOf(maria, nonnoPiero)
        choice.homeId = "maria"
        push.problem = IllegalStateException("no network")
        val viewModel = viewModel()
        assertEquals(listOf("Not registered for pushes: java.lang.IllegalStateException: no network"), logged)

        push.problem = null
        viewModel.changeHome()
        viewModel.chooseHome("maria")

        assertEquals(listOf("register uid-luca maria", "register uid-luca maria"), push.log)
    }

    @Test
    fun signingOutStopsThePushesFirstWhileStillSignedIn() {
        auth.user.value = LUCA
        repository.homes.value = listOf(maria)
        val viewModel = viewModel()

        viewModel.signOut()

        assertEquals(listOf("register uid-luca maria", "unregister uid-luca", "sign out"), calls)
        assertEquals(FamilyUiState.SignedOut(), viewModel.state.value)
    }

    @Test
    fun withoutNetworkSignOutGoesAheadAfterFiveSeconds() = runTest {
        auth.user.value = LUCA
        repository.homes.value = listOf(maria)
        push.unregisterGate = CompletableDeferred() // never finishes
        val viewModel = viewModel()

        viewModel.signOut()
        viewModel.signOut() // a second tap does nothing more
        assertEquals(FamilyUiState.SigningOut, viewModel.state.value)

        advanceTimeBy(5_001)

        assertEquals(FamilyUiState.SignedOut(), viewModel.state.value)
        assertEquals(1, auth.signOuts)
        assertEquals(listOf("Pushes not stopped in time; this phone may still get alerts"), logged)
    }

    // ---- this phone's copy of the timelines (A9) ----

    @Test
    fun afterSigningOutThisPhonesCopyOfTheTimelinesIsDeleted() {
        auth.user.value = LUCA
        repository.homes.value = listOf(maria)
        val viewModel = FamilyViewModel(auth, repository, choice, push, clearCache = { calls += "clear cache" })

        viewModel.signOut()

        assertEquals(listOf("register uid-luca maria", "unregister uid-luca", "sign out", "clear cache"), calls)
    }

    @Test
    fun aCopyThatCannotBeDeletedStillSignsOut() {
        auth.user.value = LUCA
        repository.homes.value = listOf(maria)
        val viewModel = FamilyViewModel(
            auth, repository, choice, push,
            log = { logged += it },
            clearCache = { throw IllegalStateException("disk error") },
        )

        viewModel.signOut()

        assertEquals(FamilyUiState.SignedOut(), viewModel.state.value)
        assertEquals(listOf("This phone's copy of the timeline was not deleted: java.lang.IllegalStateException: disk error"), logged)
    }

    @Test
    fun aFailedUnregisterStillSignsOut() {
        auth.user.value = LUCA
        repository.homes.value = listOf(maria)
        val viewModel = viewModel()
        push.problem = IllegalStateException("FCM is not reachable")

        viewModel.signOut()

        assertEquals(1, auth.signOuts)
        assertEquals(FamilyUiState.SignedOut(), viewModel.state.value)
    }
}
