package app.nonnawatch.family

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.nonnawatch.family.data.Contact
import app.nonnawatch.family.data.FamilyRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

/**
 * The Settings tab of one home: languages, help words per language, and family contacts.
 *
 * The form follows the home in Firestore until the person changes something; from then on their
 * edits stay until they save or undo. Compose state, not a flow: a text field needs its text
 * changed at once, which a flow cannot promise.
 */
class SettingsViewModel(
    private val homeId: String,
    private val repository: FamilyRepository,
) : ViewModel() {

    var form by mutableStateOf(SettingsForm())
        private set

    /** True until the home has been read once. */
    var loading by mutableStateOf(true)
        private set

    /** The person changed something that is not saved yet. */
    var changed by mutableStateOf(false)
        private set

    var saving by mutableStateOf(false)
        private set

    /** "Saved", what is wrong with the form, or why it could not be read or saved. */
    var notice by mutableStateOf<String?>(null)
        private set

    private var saved = SettingsForm()

    init {
        viewModelScope.launch {
            repository.home(homeId)
                .catch { notice = it.message ?: "the settings could not be read" }
                .collect { home ->
                    if (home == null) {
                        notice = "This home no longer exists."
                        return@collect
                    }
                    saved = SettingsForm.from(home)
                    if (!changed) form = saved
                    loading = false
                }
        }
    }

    fun toggle(language: HomeLanguage) = edit(form.toggle(language))

    fun editWords(language: HomeLanguage, text: String) = edit(form.withWords(language, text))

    fun editContact(index: Int, contact: Contact) = edit(form.withContact(index, contact))

    fun addContact() = edit(form.withNewContact())

    fun removeContact(index: Int) = edit(form.withoutContact(index))

    /** Back to what is saved in Firestore. */
    fun undo() {
        form = saved
        changed = false
        notice = null
    }

    fun save() {
        if (saving || !changed) return
        form.problem()?.let {
            notice = it
            return
        }
        saving = true
        notice = null
        viewModelScope.launch {
            try {
                repository.saveSettings(homeId, form.toChange())
                saved = form.tidied()
                form = saved
                changed = false // from now on the form follows Firestore again
                notice = "Saved."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                notice = "Not saved: ${e.message}"
            } finally {
                saving = false
            }
        }
    }

    private fun edit(next: SettingsForm) {
        if (loading || saving) return
        form = next
        changed = true
        notice = null
    }
}
