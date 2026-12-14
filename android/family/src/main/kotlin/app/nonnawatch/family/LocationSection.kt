package app.nonnawatch.family

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import app.nonnawatch.core.R as CoreR
import app.nonnawatch.core.ui.Night
import app.nonnawatch.core.ui.Panel
import app.nonnawatch.core.ui.PanelHeader
import app.nonnawatch.core.ui.PillButton
import app.nonnawatch.core.ui.PillStyle
import app.nonnawatch.core.ui.dotGrid
import app.nonnawatch.family.data.HomeLocation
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

    Panel(Modifier.fillMaxWidth()) {
        PanelHeader(CoreR.drawable.nw_location_on, "Where the home is")
        val saved = viewModel.saved
        Radar(saved)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            PillButton(
                when {
                    viewModel.saving -> "Finding where you are…"
                    saved == null -> "Save my current location"
                    else -> "Replace with my current location"
                },
                onClick = saveHere,
                style = if (saved == null) PillStyle.Accent else PillStyle.Tonal,
                icon = CoreR.drawable.nw_location_on,
                enabled = !viewModel.saving,
            )
            if (saved != null) {
                PillButton(
                    "Open in Maps",
                    onClick = { openDirections(context, saved) },
                    style = PillStyle.Outline,
                    icon = CoreR.drawable.nw_near_me,
                )
            }
        }
        viewModel.notice?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Night.TextSoft) }
    }
}

/** A dotted tile with rings around a pin: lit and labelled once the home is saved. */
@Composable
private fun Radar(saved: HomeLocation?) {
    val shape = RoundedCornerShape(22.dp)
    val ring = if (saved == null) Night.HairlineStrong else Night.AccentLight.copy(alpha = 0.45f)
    Box(
        Modifier
            .fillMaxWidth()
            .height(132.dp)
            .clip(shape)
            .background(Night.Panel)
            .dotGrid(spacing = 12.dp)
            .drawBehind {
                if (saved != null) {
                    drawCircle(
                        Brush.radialGradient(listOf(Night.CalmBright.copy(alpha = 0.35f), Color.Transparent), center, size.height),
                        size.height,
                        center,
                    )
                }
                listOf(0.18f, 0.32f, 0.46f).forEach { share ->
                    drawCircle(ring, size.height * share * 1.4f, center, style = Stroke(1.dp.toPx()))
                }
            }
            .border(1.dp, Night.Hairline, shape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painterResource(CoreR.drawable.nw_location_on),
            contentDescription = null,
            tint = if (saved == null) Night.TextFaint else Night.AccentLight,
            modifier = Modifier.size(30.dp),
        )
        Column(Modifier.align(Alignment.BottomStart).padding(14.dp)) {
            Text(
                if (saved == null) "Not saved yet." else "Saved",
                style = MaterialTheme.typography.labelMedium,
                color = Night.TextSoft,
            )
            if (saved != null) {
                Text(
                    String.format(Locale.ROOT, "%.5f, %.5f", saved.latitude, saved.longitude),
                    style = MaterialTheme.typography.titleSmall,
                    color = Night.Text,
                )
            }
        }
    }
}
