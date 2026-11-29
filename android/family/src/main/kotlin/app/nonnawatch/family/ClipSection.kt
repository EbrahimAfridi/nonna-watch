package app.nonnawatch.family

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat

/** Record, play, save or delete the check-in question in the family's own voice. */
@Composable
fun ClipSection(viewModel: ClipViewModel) {
    val context = LocalContext.current
    val askMicrophone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) viewModel.record() else viewModel.micDenied()
    }
    val languageName = HomeLanguage.entries.firstOrNull { it.code == viewModel.language }?.label ?: viewModel.language

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Check-in question in your voice", style = MaterialTheme.typography.titleMedium)
        Text(
            "When the hub asks whether all is well, for example after a fall, the listener phone plays " +
                "this instead of its own voice. Say the question in $languageName, at most " +
                "${ClipViewModel.MAX_SECONDS} s, for " +
                "example \"Mamma, stai bene?\". It is saved at once, apart from the Save button above. " +
                "The hub does not send it to the listener phones yet.",
            style = MaterialTheme.typography.bodySmall,
        )

        val savedText = viewModel.savedText
        if (savedText == null) {
            Text("No recording: the listener speaks the question with the phone's voice.")
        } else {
            Text(savedText)
        }

        val idle = viewModel.stage is ClipStage.Idle
        when (val stage = viewModel.stage) {
            ClipStage.Idle -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(
                    onClick = {
                        val allowed = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                            PackageManager.PERMISSION_GRANTED
                        if (allowed) viewModel.record() else askMicrophone.launch(Manifest.permission.RECORD_AUDIO)
                    },
                    enabled = !viewModel.playing,
                ) { Text(if (savedText == null) "Record" else "Record a new one") }
                if (savedText != null) {
                    OutlinedButton(onClick = viewModel::playSaved, enabled = idle && !viewModel.playing) {
                        Text(if (viewModel.playing) "Playing…" else "Play")
                    }
                    TextButton(onClick = viewModel::delete, enabled = idle && !viewModel.playing) { Text("Delete") }
                }
            }
            is ClipStage.Recording -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = viewModel::stop) { Text("Stop") }
                Text("Recording… ${stage.seconds} s of ${ClipViewModel.MAX_SECONDS}")
            }
            is ClipStage.Review -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("New recording, ${stage.seconds} s. Listen to it before you save it.")
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(onClick = viewModel::playNew, enabled = !viewModel.playing) {
                        Text(if (viewModel.playing) "Playing…" else "Play")
                    }
                    Button(onClick = viewModel::save, enabled = !viewModel.playing) { Text("Save recording") }
                    TextButton(onClick = viewModel::discard, enabled = !viewModel.playing) { Text("Discard") }
                }
            }
            ClipStage.Saving -> Text("Saving…")
        }
        viewModel.notice?.let { Text(it) }
    }
}
