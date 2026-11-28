package app.nonnawatch.family.data

import android.content.Context
import androidx.core.content.edit

/** Remembers which home the person picked, for when they are in more than one. */
interface HomeChoiceStore {
    fun load(): String?

    /** Null forgets the choice. */
    fun save(homeId: String?)
}

class PrefsHomeChoiceStore(context: Context) : HomeChoiceStore {
    private val prefs = context.applicationContext.getSharedPreferences("family", Context.MODE_PRIVATE)

    override fun load(): String? = prefs.getString(KEY, null)

    override fun save(homeId: String?) = prefs.edit { if (homeId == null) remove(KEY) else putString(KEY, homeId) }

    private companion object {
        const val KEY = "home_id"
    }
}
