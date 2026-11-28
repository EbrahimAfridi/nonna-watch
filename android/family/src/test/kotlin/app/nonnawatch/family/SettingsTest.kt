package app.nonnawatch.family

import app.nonnawatch.family.data.Contact
import app.nonnawatch.family.data.DataProblem
import app.nonnawatch.family.data.Home
import app.nonnawatch.family.data.SettingsChange
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsTest {
    private val luca = Contact("Luca", "+39 000 000 0000", "son")
    private val maria = Home(
        id = "maria",
        name = "Maria",
        timezone = "Europe/Rome",
        languages = listOf("en", "it"),
        helpWords = mapOf("it" to listOf("aiuto", "aiutami"), "en" to listOf("help"), "hi" to listOf("bachao")),
        contacts = listOf(luca),
    )
    private val repository = FakeRepository()

    @Before
    fun useTestMainThread() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun restoreMainThread() {
        Dispatchers.resetMain()
    }

    // ---- the form ----

    @Test
    fun theFormShowsTheHomesLanguagesInTheListedOrderAndTheWordsAsOneLine() {
        val form = SettingsForm.from(maria)

        assertEquals(listOf("it", "en"), form.languages)
        assertEquals("aiuto, aiutami", form.wordsFor(HomeLanguage.ITALIAN))
        assertTrue(form.isTicked(HomeLanguage.ENGLISH))
        assertFalse(form.isTicked(HomeLanguage.HINDI))
        assertEquals("bachao", form.wordsFor(HomeLanguage.HINDI)) // kept for when Hindi is ticked again
    }

    @Test
    fun wordsAreSplitAtCommasAlsoTheUrduOne() {
        assertEquals(listOf("aiuto", "aiutami", "soccorso"), splitWords(" aiuto,aiutami ,, soccorso, aiuto "))
        assertEquals(listOf("مدد", "bachao"), splitWords("مدد، bachao"))
        assertEquals(emptyList<String>(), splitWords(" , "))
    }

    @Test
    fun whatGoesToFirestore() {
        val form = SettingsForm.from(maria)
            .toggle(HomeLanguage.ENGLISH) // off
            .toggle(HomeLanguage.URDU) // on
            .withWords(HomeLanguage.URDU, "بچاؤ, madad")
            .withWords(HomeLanguage.ITALIAN, "aiuto, aiutami, soccorso")
            .withNewContact() // left empty: not saved
            .withNewContact()
            .withContact(2, Contact(" Rosa ", " +39 000 000 0002 ", "neighbour "))

        assertEquals(
            SettingsChange(
                languages = listOf("it", "ur"),
                helpWords = mapOf(
                    "it" to listOf("aiuto", "aiutami", "soccorso"),
                    "en" to listOf("help"), // not ticked, but its words stay
                    "hi" to listOf("bachao"),
                    "ur" to listOf("بچاؤ", "madad"),
                ),
                contacts = listOf(luca, Contact("Rosa", "+39 000 000 0002", "neighbour")),
            ),
            form.toChange(),
        )
    }

    @Test
    fun aLanguageTheTabDoesNotListIsKept() {
        val form = SettingsForm.from(maria.copy(languages = listOf("fr", "it"), helpWords = mapOf("fr" to listOf("au secours"), "it" to listOf("aiuto"))))

        assertEquals(listOf("it", "fr"), form.toChange().languages)
        assertEquals(listOf("au secours"), form.toChange().helpWords["fr"])
    }

    @Test
    fun theFormSaysWhatIsMissing() {
        val form = SettingsForm.from(maria)

        assertEquals(
            "Tick at least one language.",
            form.toggle(HomeLanguage.ITALIAN).toggle(HomeLanguage.ENGLISH).problem(),
        )
        assertEquals("Add at least one help word for English.", form.withWords(HomeLanguage.ENGLISH, " , ").problem())
        assertEquals(
            "Contact 2 needs a name and a phone number.",
            form.withNewContact().withContact(1, Contact("Rosa", "", "")).problem(),
        )
        assertNull(form.withNewContact().problem()) // an empty row is just left out
    }

    // ---- the ViewModel ----

    @Test
    fun itFollowsTheHomeUntilThePersonChangesSomething() = runTest {
        val viewModel = SettingsViewModel("maria", repository)
        assertTrue(viewModel.loading)
        viewModel.toggle(HomeLanguage.HINDI) // before the home is read: ignored
        assertFalse(viewModel.changed)

        repository.homeDoc.emit(maria)
        assertFalse(viewModel.loading)
        assertEquals(listOf("it", "en"), viewModel.form.languages)

        repository.homeDoc.emit(maria.copy(languages = listOf("it"))) // someone else saved
        assertEquals(listOf("it"), viewModel.form.languages)

        viewModel.toggle(HomeLanguage.BOSNIAN)
        repository.homeDoc.emit(maria) // the edit stays
        assertEquals(listOf("it", "bs"), viewModel.form.languages)
        assertTrue(viewModel.changed)

        viewModel.undo()
        assertEquals(listOf("it", "en"), viewModel.form.languages) // the newest saved version
        assertFalse(viewModel.changed)
    }

    @Test
    fun savingWritesTheChangeTidied() = runTest {
        val viewModel = SettingsViewModel("maria", repository)
        repository.homeDoc.emit(maria)
        val gate = CompletableDeferred<Unit>()
        repository.saveGate = gate

        viewModel.editWords(HomeLanguage.ITALIAN, "aiuto,, aiutami , soccorso")
        viewModel.save()
        assertTrue(viewModel.saving)
        viewModel.toggle(HomeLanguage.HINDI) // while saving: ignored
        gate.complete(Unit)

        assertFalse(viewModel.saving)
        assertEquals(listOf("aiuto", "aiutami", "soccorso"), repository.saved.single().helpWords["it"])
        assertEquals(listOf("it", "en"), repository.saved.single().languages)
        assertEquals("aiuto, aiutami, soccorso", viewModel.form.wordsFor(HomeLanguage.ITALIAN))
        assertFalse(viewModel.changed)
        assertEquals("Saved.", viewModel.notice)
    }

    @Test
    fun aFormWithAProblemIsNotSaved() = runTest {
        val viewModel = SettingsViewModel("maria", repository)
        repository.homeDoc.emit(maria)

        viewModel.editWords(HomeLanguage.ENGLISH, "")
        viewModel.save()

        assertEquals("Add at least one help word for English.", viewModel.notice)
        assertTrue(repository.saved.isEmpty())
        assertTrue(viewModel.changed)
    }

    @Test
    fun aRefusedSaveKeepsTheEditsAndSaysWhy() = runTest {
        val viewModel = SettingsViewModel("maria", repository)
        repository.homeDoc.emit(maria)
        repository.saveProblem = DataProblem("Firestore refused: this account is not in the home's memberEmails")

        viewModel.removeContact(0)
        viewModel.save()

        assertEquals("Not saved: Firestore refused: this account is not in the home's memberEmails", viewModel.notice)
        assertTrue(viewModel.changed)
        assertEquals(emptyList<Contact>(), viewModel.form.contacts)
    }

    @Test
    fun aHomeThatCannotBeReadSaysWhy() = runTest {
        repository.homeProblem = DataProblem("Firestore cannot be reached; check the internet")

        val viewModel = SettingsViewModel("maria", repository)

        assertEquals("Firestore cannot be reached; check the internet", viewModel.notice)
        assertTrue(viewModel.loading)
    }
}
