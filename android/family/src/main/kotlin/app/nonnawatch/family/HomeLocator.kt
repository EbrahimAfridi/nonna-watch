package app.nonnawatch.family

import android.annotation.SuppressLint
import android.content.Context
import app.nonnawatch.family.data.HomeLocation
import app.nonnawatch.family.data.await
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.withTimeoutOrNull

/** Where the phone is, and how many metres off that may be (Android's 68% radius). */
data class LocationFix(val location: HomeLocation, val accuracyMeters: Float)

/** Where the phone is now. Google's fused location in the app, a fake in tests. */
fun interface HomeLocator {
    /** The phone's position, or null if none was found in time. Throws if location is not allowed. */
    suspend fun current(): LocationFix?
}

/**
 * Google's fused location: GPS, Wi-Fi and cell towers together, so it also finds the phone indoors.
 * With only the approximate permission, Android blurs it to about 2 km, which its accuracy says.
 */
class FusedHomeLocator(context: Context) : HomeLocator {
    private val client = LocationServices.getFusedLocationProviderClient(context)

    // LocationSection asks for the permission first; without it this throws SecurityException,
    // which the ViewModel shows as a notice.
    @SuppressLint("MissingPermission")
    override suspend fun current(): LocationFix? = withTimeoutOrNull(WAIT_MS) {
        val cancel = CancellationTokenSource()
        try {
            client.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cancel.token).await()
                ?.let { LocationFix(HomeLocation(it.latitude, it.longitude), it.accuracy) }
        } finally {
            cancel.cancel()
        }
    }

    private companion object {
        /** A first GPS fix indoors can take a while; after this, Wi-Fi or towers have answered or nothing will. */
        const val WAIT_MS = 30_000L
    }
}
