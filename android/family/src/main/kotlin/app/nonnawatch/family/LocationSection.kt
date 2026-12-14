package app.nonnawatch.family

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import java.util.Locale

/**
 * Asked together, so Android 12+ offers precise or approximate. Either lets the app look; an
 * approximate position is then refused for being too far off, with a note on turning precise on.
 */
private val LOCATION_PERMISSIONS =
    arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

/** Save where the home is, from the phone's location, and open it in Maps. */
@Composable
fun LocationSection(viewModel: LocationViewModel) {
    val context = LocalContext.current
    val askLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        if (granted.values.any { it }) viewModel.saveHere() else viewModel.locationDenied()
    }
    val saveHere = {
        val allowed = LOCATION_PERMISSIONS.any {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }
        if (allowed) viewModel.saveHere() else askLocation.launch(LOCATION_PERMISSIONS)
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Where the home is", style = MaterialTheme.typography.titleMedium)
        Text(
            "Save it while you are in the home. Every alert then has a Directions button that shows the " +
                "way there in Maps.",
            style = MaterialTheme.typography.bodySmall,
        )
        val saved = viewModel.saved
        if (saved == null) {
            Text("Not saved yet.")
        } else {
            Text(String.format(Locale.ROOT, "Saved: %.5f, %.5f", saved.latitude, saved.longitude))
            TextButton(onClick = { openDirections(context, saved) }) { Text("Open in Maps") }
        }
        Button(onClick = saveHere, enabled = !viewModel.saving) {
            Text(
                when {
                    viewModel.saving -> "Finding where you are…"
                    saved == null -> "Save my current location"
                    else -> "Replace with my current location"
                },
            )
        }
        viewModel.notice?.let { Text(it) }
    }
}
