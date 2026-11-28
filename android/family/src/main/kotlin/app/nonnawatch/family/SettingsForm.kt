package app.nonnawatch.family

import app.nonnawatch.family.data.Contact
import app.nonnawatch.family.data.Home
import app.nonnawatch.family.data.SettingsChange

/** The home languages (D5, D24), in the order the Settings tab lists them. */
enum class HomeLanguage(val code: String, val label: String) {
    ITALIAN("it", "Italian"),
    ENGLISH("en", "English"),
    HINDI("hi", "Hindi"),
    URDU("ur", "Urdu"),
    BOSNIAN("bs", "Bosnian"),
}

/**
 * The Settings tab while it is edited. Help words are typed as one line per language, separated
 * by commas ("aiuto, aiutami").
 *
 * [languages] and [words] also keep codes the tab does not list, so saving never drops them.
 */
data class SettingsForm(
    val languages: List<String> = emptyList(),
    val words: Map<String, String> = emptyMap(),
    val contacts: List<Contact> = emptyList(),
) {
    fun isTicked(language: HomeLanguage) = language.code in languages

    fun wordsFor(language: HomeLanguage) = words[language.code].orEmpty()

    fun toggle(language: HomeLanguage): SettingsForm {
        val ticked = if (isTicked(language)) languages - language.code else languages + language.code
        return copy(languages = inListedOrder(ticked))
    }

    fun withWords(language: HomeLanguage, text: String) = copy(words = words + (language.code to text))

    fun withContact(index: Int, contact: Contact) =
        copy(contacts = contacts.mapIndexed { i, old -> if (i == index) contact else old })

    fun withNewContact() = copy(contacts = contacts + Contact(name = "", phone = "", role = ""))

    fun withoutContact(index: Int) = copy(contacts = contacts.filterIndexed { i, _ -> i != index })

    /** What is wrong, said for the person; null when it can be saved. */
    fun problem(): String? {
        if (languages.isEmpty()) return "Tick at least one language."
        val missing = HomeLanguage.entries.firstOrNull { isTicked(it) && splitWords(wordsFor(it)).isEmpty() }
        if (missing != null) return "Add at least one help word for ${missing.label}."
        val incomplete = filledContacts().indexOfFirst { it.name.isBlank() || it.phone.isBlank() }
        if (incomplete >= 0) return "Contact ${incomplete + 1} needs a name and a phone number."
        return null
    }

    /** What goes to Firestore. Empty contact rows are left out; a language without words too. */
    fun toChange() = SettingsChange(
        languages = languages,
        helpWords = words.mapValues { (_, text) -> splitWords(text) }.filterValues { it.isNotEmpty() },
        contacts = filledContacts().map { Contact(it.name.trim(), it.phone.trim(), it.role.trim()) },
    )

    /** The form as it will read once saved: words without stray commas, no empty contact rows. */
    fun tidied(): SettingsForm {
        val change = toChange()
        return SettingsForm(
            languages = change.languages,
            words = change.helpWords.mapValues { (_, words) -> words.joinToString(", ") },
            contacts = change.contacts,
        )
    }

    private fun filledContacts() =
        contacts.filterNot { it.name.isBlank() && it.phone.isBlank() && it.role.isBlank() }

    companion object {
        fun from(home: Home) = SettingsForm(
            languages = inListedOrder(home.languages),
            words = home.helpWords.mapValues { (_, words) -> words.joinToString(", ") },
            contacts = home.contacts,
        )

        /** The listed languages first, in their order, then any others as they were. */
        private fun inListedOrder(codes: List<String>): List<String> {
            val listed = HomeLanguage.entries.map { it.code }.filter { it in codes }
            return listed + codes.filter { it !in listed }.distinct()
        }
    }
}

/**
 * "aiuto, aiutami ,, soccorso" → [aiuto, aiutami, soccorso]. The Urdu comma "،" and new lines
 * separate too; the same word twice counts once.
 */
internal fun splitWords(text: String): List<String> =
    text.split(',', '،', '\n').map { it.trim() }.filter { it.isNotEmpty() }.distinct()
