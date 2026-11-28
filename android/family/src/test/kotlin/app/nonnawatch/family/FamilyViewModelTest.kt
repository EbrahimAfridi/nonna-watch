package app.nonnawatch.family

import app.nonnawatch.family.data.DataProblem
import app.nonnawatch.family.data.HomeSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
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

    private val auth = FakeAuth()
    private val repository = FakeRepository()
    private val choice = FakeChoiceStore()

    private fun viewModel() = FamilyViewModel(auth, repository, choice)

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
}
