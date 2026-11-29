package app.nonnawatch.listener

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.nonnawatch.core.Room
import app.nonnawatch.listener.local.FirebasePhoneAccount
import app.nonnawatch.listener.local.GoogleAccountPicker
import app.nonnawatch.listener.settings.PrefsSettingsStore
import app.nonnawatch.listener.settings.SoundTarget
import app.nonnawatch.listener.voice.QuestionLanguage
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The Firebase project's web client id, from google-services.json, for phone-only mode.
        val picker = GoogleAccountPicker(webClientId = getString(R.string.default_web_client_id))
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) {
                    val appContext = LocalContext.current.applicationContext
                    ListenerScreen(
                        viewModel {
                            ListenerViewModel(
                                ServiceListenerControl(appContext),
                                PrefsSettingsStore(appContext),
                                FirebasePhoneAccount(appContext),
                            )
                        },
                        picker,
                    )
                }
            }
        }
    }
}

@Composable
fun ListenerScreen(viewModel: ListenerViewModel, picker: GoogleAccountPicker) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val activity = LocalActivity.current
    val scope = rememberCoroutineScope()

    // Android asks the person; if the microphone is allowed, listening starts. The notification
    // permission is asked at the same time but is optional: the service runs without it.
    val askPermissions = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { granted ->
        if (granted[Manifest.permission.RECORD_AUDIO] == true) {
            viewModel.start()
        } else {
            viewModel.micPermissionDenied()
        }
    }

    Column(
        modifier = Modifier
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Nonna Watch listener", style = MaterialTheme.typography.headlineSmall)
        Text("Status: ${state.status}")
        state.micLevels?.let { levels ->
            MicLevelChart(levels)
            Text("Sound in the last minute: taller is louder", style = MaterialTheme.typography.bodySmall)
        }
        if (state.hubStatus.isNotEmpty()) Text(state.hubStatus)
        val problemColour = if (state.phoneProblem) MaterialTheme.colorScheme.error else Color.Unspecified
        if (state.phoneStatus.isNotEmpty()) Text(state.phoneStatus, color = problemColour)
        if (state.heardStatus.isNotEmpty()) Text(state.heardStatus)
        if (state.alertStatus.isNotEmpty()) Text(state.alertStatus, color = problemColour)
        if (state.lightStatus.isNotEmpty()) Text(state.lightStatus)
        if (state.questionStatus.isNotEmpty()) Text(state.questionStatus)

        if (state.listening) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = viewModel::togglePause) {
                    Text(if (state.paused) "Resume" else "Pause")
                }
                OutlinedButton(onClick = viewModel::stop) { Text("Stop listening") }
            }
        } else {
            // Already-granted permissions come back at once, without a dialog.
            Button(onClick = { if (viewModel.readyToStart()) askPermissions.launch(permissionsToAsk()) }) {
                Text("Start listening")
            }
        }

        Text("Where the sound goes", style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SoundTarget.entries.forEach { target ->
                FilterChip(
                    selected = target == state.target,
                    onClick = { viewModel.selectTarget(target) },
                    label = { Text(target.label) },
                    enabled = !state.listening,
                )
            }
        }
        when (state.target) {
            SoundTarget.HUB -> HubFields(
                url = viewModel.hubUrl,
                onUrl = viewModel::editHubUrl,
                token = viewModel.token,
                onToken = viewModel::editToken,
                urlLabel = "Hub address",
                example = "ws://192.168.43.12:8000/ws/listener",
                enabled = !state.listening,
            )
            SoundTarget.CLOUD -> HubFields(
                url = viewModel.cloudUrl,
                onUrl = viewModel::editCloudUrl,
                token = viewModel.cloudToken,
                onToken = viewModel::editCloudToken,
                urlLabel = "Cloud Run address",
                example = "wss://nonna-hub-xyz.a.run.app/ws/listener",
                enabled = !state.listening,
            )
            SoundTarget.LOCAL -> PhoneOnlyAccount(
                account = state.account,
                listening = state.listening,
                onSignIn = {
                    if (activity != null) {
                        viewModel.signInStarted()
                        scope.launch { viewModel.accountPicked(picker.pick(activity)) }
                    }
                },
                onSignOut = viewModel::signOut,
                onChooseHome = viewModel::chooseHome,
            )
        }

        Text("Room", style = MaterialTheme.typography.titleMedium)
        Room.entries.forEach { room ->
            FilterChip(
                selected = room == state.room,
                onClick = { viewModel.selectRoom(room) },
                label = { Text(room.label) },
                enabled = !state.listening,
            )
        }

        Text("Check-in question", style = MaterialTheme.typography.titleMedium)
        Text(
            "When the hub asks, the phone plays the family's recording, or speaks the question " +
                "itself, as an alarm. Test that it has a voice for the home's language:",
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QuestionLanguage.entries.forEach { language ->
                FilterChip(
                    selected = language == state.testLanguage,
                    onClick = { viewModel.selectTestLanguage(language) },
                    label = { Text(language.label) },
                    enabled = !state.testing,
                )
            }
        }
        OutlinedButton(onClick = viewModel::testQuestion, enabled = !state.testing) {
            Text("Test the question")
        }
        if (state.testStatus.isNotEmpty()) Text(state.testStatus)
    }
}

/** The address and token of the hub, or of its Cloud Run copy. */
@Composable
private fun HubFields(
    url: String,
    onUrl: (String) -> Unit,
    token: String,
    onToken: (String) -> Unit,
    urlLabel: String,
    example: String,
    enabled: Boolean,
) {
    OutlinedTextField(
        value = url,
        onValueChange = onUrl,
        label = { Text(urlLabel) },
        placeholder = { Text(example) },
        singleLine = true,
        enabled = enabled,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = token,
        onValueChange = onToken,
        label = { Text("Token") },
        singleLine = true,
        enabled = enabled,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = Modifier.fillMaxWidth(),
    )
}

/** Phone-only mode (A10): who the phone writes alerts as, and to which home. */
@Composable
private fun PhoneOnlyAccount(
    account: AccountUi,
    listening: Boolean,
    onSignIn: () -> Unit,
    onSignOut: () -> Unit,
    onChooseHome: (String) -> Unit,
) {
    Text(
        "The phone checks the sound itself with YAMNet and writes alerts to Firestore: screaming, " +
            "crying, a thud followed by 10 s without movement, breaking glass, a smoke alarm. No help " +
            "words and no check-in question: those need the hub.",
        style = MaterialTheme.typography.bodySmall,
    )
    val email = account.email
    if (email == null) {
        Text("Sign in with a Google account that is in the home's memberEmails.")
        Button(onClick = onSignIn, enabled = !account.busy && !listening) { Text("Sign in with Google") }
    } else {
        Text("Signed in as $email")
        when {
            account.busy -> Text("Reading the homes…")
            account.homes.size > 1 -> FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                account.homes.forEach { home ->
                    FilterChip(
                        selected = home.id == account.homeId,
                        onClick = { onChooseHome(home.id) },
                        label = { Text(home.name) },
                        enabled = !listening,
                    )
                }
            }
            account.homes.size == 1 -> Text("Home: ${account.homes.single().name}")
        }
        OutlinedButton(onClick = onSignOut, enabled = !listening) { Text("Sign out") }
    }
    account.problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
}

private fun permissionsToAsk(): Array<String> = buildList {
    add(Manifest.permission.RECORD_AUDIO)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        add(Manifest.permission.POST_NOTIFICATIONS)
    }
}.toTypedArray()
