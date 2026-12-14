package app.nonnawatch.family

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.core.net.toUri
import app.nonnawatch.family.data.HomeLocation
import java.util.Locale

/**
 * Google Maps directions from wherever the phone is to [location]. Opens the Maps app when it is
 * installed, the website otherwise. Always with a dot as the decimal mark, whatever the phone's language.
 */
fun directionsLink(location: HomeLocation): String = String.format(
    Locale.ROOT,
    "https://www.google.com/maps/dir/?api=1&destination=%.6f,%.6f",
    location.latitude,
    location.longitude,
)

/** Opens directions to [location]; says so if the phone has neither Maps nor a browser. */
fun openDirections(context: Context, location: HomeLocation) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, directionsLink(location).toUri()))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, "No app on this phone can open directions.", Toast.LENGTH_LONG).show()
    }
}
