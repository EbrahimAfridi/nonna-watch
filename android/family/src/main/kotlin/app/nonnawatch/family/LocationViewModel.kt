package app.nonnawatch.family

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.nonnawatch.family.data.FamilyRepository
import app.nonnawatch.family.data.HomeLocation
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

/**
 * Where the home is, saved by a family member standing in it (`homes/{id}.location`). Every alert
 * then offers directions there, for whoever drives over.
 */
class LocationViewModel(
    private val homeId: String,
    private val repository: FamilyRepository,
    private val locator: HomeLocator,
) : ViewModel() {

    var saved by mutableStateOf<HomeLocation?>(null)
        private set

    /** Finding the phone's position, then saving it. */
    var saving by mutableStateOf(false)
        private set

    var notice by mutableStateOf<String?>(null)
        private set

    init {
        viewModelScope.launch {
            repository.home(homeId)
                .catch { notice = it.message ?: "the location could not be read" }
                .collect { home -> saved = home?.location }
        }
    }

    /** Call once a location permission is granted: saves where the phone is now as the home. */
    fun saveHere() {
        if (saving) return
        saving = true
        notice = null
        viewModelScope.launch {
            try {
                val fix = locator.current()
                notice = when {
                    fix == null -> "No location found. Turn on Location in the phone's quick settings, stand " +
                        "near a window and try again."
                    fix.accuracyMeters > MAX_ERROR_METERS -> "Not saved: this position could be " +
                        "${fix.accuracyMeters.roundToInt()} m off, too far to drive to. Turn on precise location " +
                        "(Settings → Apps → Nonna Family → Permissions → Location), stand near a window and try again."
                    else -> {
                        repository.saveLocation(homeId, fix.location)
                        "Saved. Every alert now has a Directions button to this place."
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                notice = "Not saved: ${e.message}"
            } finally {
                saving = false
            }
        }
    }

    fun locationDenied() {
        notice = "Saving the home's location needs location access. Allow it in Settings → Apps → " +
            "Nonna Family → Permissions."
    }

    companion object {
        /** About a block: Directions still lead to the right street. Approximate location is far worse. */
        const val MAX_ERROR_METERS = 100f
    }
}
