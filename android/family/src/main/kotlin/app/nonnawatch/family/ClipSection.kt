package app.nonnawatch.family

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import app.nonnawatch.core.R as CoreR
import app.nonnawatch.core.ui.LiveDot
import app.nonnawatch.core.ui.Night
import app.nonnawatch.core.ui.Panel
import app.nonnawatch.core.ui.PanelHeader
import app.nonnawatch.core.ui.PillButton
import app.nonnawatch.core.ui.PillStyle
import app.nonnawatch.core.ui.StatusPill

/** Record, play, save or delete the check-in question in the family's own voice. */
@Composable
fun ClipSection(viewModel: ClipViewModel) {
    val context = LocalContext.current
    val askMicrophone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) viewModel.record() else viewModel.micDenied()
    }
    val languageName = HomeLanguage.entries.firstOrNull { it.code == viewModel.language }?.label ?: viewModel.language

    Panel(Modifier.fillMaxWidth()) {
        PanelHeader(CoreR.drawable.nw_record_voice_over, "Check-in question") {
            StatusPill("$languageName · ${ClipViewModel.MAX_SECONDS} s")
        }

        val savedText = viewModel.savedText
        Text(
            savedText ?: "Not recorded yet",
            style = MaterialTheme.typography.bodyMedium,
            color = if (savedText == null) Night.TextSoft else Night.Text,
        )

        val idle = viewModel.stage is ClipStage.Idle
        when (val stage = viewModel.stage) {
            ClipStage.Idle -> Buttons {
                PillButton(
                    if (savedText == null) "Record" else "Record a new one",
                    onClick = {
                        val allowed = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                            PackageManager.PERMISSION_GRANTED
                        if (allowed) viewModel.record() else askMicrophone.launch(Manifest.permission.RECORD_AUDIO)
                    },
                    style = PillStyle.Accent,
                    icon = CoreR.drawable.nw_mic_fill,
                    enabled = !viewModel.playing,
                )
                if (savedText != null) {
                    PillButton(
                        if (viewModel.playing) "Playing…" else "Play",
                        onClick = viewModel::playSaved,
                        style = PillStyle.Tonal,
                        icon = CoreR.drawable.nw_play_arrow,
                        enabled = idle && !viewModel.playing,
                    )
                    PillButton(
                        "Delete",
                        onClick = viewModel::delete,
                        style = PillStyle.Outline,
                        icon = CoreR.drawable.nw_delete,
                        enabled = idle && !viewModel.playing,
                    )
                }
            }
            is ClipStage.Recording -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LiveDot(Night.Danger, size = 10.dp)
                    Text(
                        "Recording… ${stage.seconds} s of ${ClipViewModel.MAX_SECONDS}",
                        Modifier.padding(start = 10.dp).weight(1f),
                        style = MaterialTheme.typography.titleSmall,
                        color = Night.Text,
                    )
                }
                TakeBar(stage.seconds.toFloat() / ClipViewModel.MAX_SECONDS)
                PillButton("Stop", onClick = viewModel::stop, style = PillStyle.Primary, icon = CoreR.drawable.nw_stop)
            }
            is ClipStage.Review -> {
                Text(
                    "New recording, ${stage.seconds} s",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Night.Text,
                )
                Buttons {
                    PillButton(
                        if (viewModel.playing) "Playing…" else "Play",
                        onClick = viewModel::playNew,
                        style = PillStyle.Tonal,
                        icon = CoreR.drawable.nw_play_arrow,
                        enabled = !viewModel.playing,
                    )
                    PillButton(
                        "Save recording",
                        onClick = viewModel::save,
                        style = PillStyle.Accent,
                        icon = CoreR.drawable.nw_check,
                        enabled = !viewModel.playing,
                    )
                    PillButton(
                        "Discard",
                        onClick = viewModel::discard,
                        style = PillStyle.Outline,
                        enabled = !viewModel.playing,
                    )
                }
            }
            ClipStage.Saving -> Text("Saving…", style = MaterialTheme.typography.bodyMedium, color = Night.TextSoft)
        }
        viewModel.notice?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Night.TextSoft) }
    }
}

/** How much of the longest allowed recording is used, as a filling capsule. */
@Composable
private fun TakeBar(share: Float) {
    Box(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(Night.PanelHigher)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(share.coerceIn(0f, 1f)).clip(CircleShape).background(Night.Danger))
    }
}

@Composable
private fun Buttons(content: @Composable () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        content()
    }
}
