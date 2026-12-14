package app.nonnawatch.listener

import android.Manifest
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.nonnawatch.core.R as CoreR
import app.nonnawatch.core.Room
import app.nonnawatch.core.ui.ChoicePill
import app.nonnawatch.core.ui.DotSphere
import app.nonnawatch.core.ui.FieldShape
import app.nonnawatch.core.ui.IconChip
import app.nonnawatch.core.ui.Night
import app.nonnawatch.core.ui.NightTheme
import app.nonnawatch.core.ui.Panel
import app.nonnawatch.core.ui.PanelHeader
import app.nonnawatch.core.ui.PillButton
import app.nonnawatch.core.ui.PillStyle
import app.nonnawatch.core.ui.StatusPill
import app.nonnawatch.core.ui.ambientGlow
import app.nonnawatch.core.ui.dotGrid
import app.nonnawatch.core.ui.nightFieldColors
import app.nonnawatch.core.ui.roomIcon
import app.nonnawatch.listener.local.FirebasePhoneAccount
import app.nonnawatch.listener.local.GoogleAccountPicker
import app.nonnawatch.listener.settings.PrefsSettingsStore
import app.nonnawatch.listener.settings.SoundTarget
import app.nonnawatch.listener.voice.QuestionLanguage
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The app is always dark: light status and navigation bar icons over its own ground.
        enableEdgeToEdge(SystemBarStyle.dark(AndroidColor.TRANSPARENT), SystemBarStyle.dark(AndroidColor.TRANSPARENT))
        // The Firebase project's web client id, from google-services.json, for phone-only mode.
        val picker = GoogleAccountPicker(webClientId = getString(R.string.default_web_client_id))
        setContent {
            NightTheme {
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

    val live = state.listening && !state.paused && state.trouble == null
    val mood by animateColorAsState(
        when {
            state.trouble != null -> Night.AlertDeep
            state.paused -> Night.Amber
            state.listening -> Night.CalmDeep
            else -> Night.PanelHigher
        },
        tween(700),
        label = "mood",
    )
    Box(Modifier.fillMaxSize().background(Night.Ground).dotGrid().ambientGlow(mood, 0.5f)) {
        Column(
            Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            TopBar(state)
            Hero(state, live)

            if (state.listening) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PillButton(
                        if (state.paused) "Resume" else "Pause",
                        onClick = viewModel::togglePause,
                        style = if (state.paused) PillStyle.Accent else PillStyle.Tonal,
                        icon = if (state.paused) CoreR.drawable.nw_play_arrow else CoreR.drawable.nw_pause,
                        modifier = Modifier.weight(1f),
                    )
                    PillButton(
                        "Stop listening",
                        onClick = viewModel::stop,
                        style = PillStyle.Outline,
                        icon = CoreR.drawable.nw_stop,
                        modifier = Modifier.weight(1f),
                    )
                }
            } else {
                // Already-granted permissions come back at once, without a dialog.
                PillButton(
                    "Start listening",
                    onClick = { if (viewModel.readyToStart()) askPermissions.launch(permissionsToAsk()) },
                    style = PillStyle.Primary,
                    icon = CoreR.drawable.nw_mic_fill,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            state.micLevels?.let { levels ->
                Panel(Modifier.fillMaxWidth(), spacing = 12.dp) {
                    PanelHeader(CoreR.drawable.nw_graphic_eq, "Sound in the last minute", tint = Night.AccentLight)
                    MicLevelChart(levels)
                }
            }

            StatusPanel(state)

            Panel(Modifier.fillMaxWidth()) {
                PanelHeader(
                    CoreR.drawable.nw_tune,
                    "Setup",
                    trailing = if (state.listening) {
                        { StatusPill("Stop to change", dot = Night.TextFaint) }
                    } else {
                        null
                    },
                )
                Label("Where the sound goes")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SoundTarget.entries.forEach { target ->
                        ChoicePill(
                            target.label,
                            selected = target == state.target,
                            onClick = { viewModel.selectTarget(target) },
                            enabled = !state.listening,
                            icon = targetIcon(target),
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

                Label("Room")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Room.entries.forEach { room ->
                        ChoicePill(
                            room.label,
                            selected = room == state.room,
                            onClick = { viewModel.selectRoom(room) },
                            enabled = !state.listening,
                            icon = roomIcon(room),
                        )
                    }
                }
            }

            Panel(Modifier.fillMaxWidth()) {
                PanelHeader(CoreR.drawable.nw_record_voice_over, "Check-in question")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    QuestionLanguage.entries.forEach { language ->
                        ChoicePill(
                            language.label,
                            selected = language == state.testLanguage,
                            onClick = { viewModel.selectTestLanguage(language) },
                            enabled = !state.testing,
                        )
                    }
                }
                PillButton(
                    if (state.testing) "Playing…" else "Test the question",
                    onClick = viewModel::testQuestion,
                    style = PillStyle.Tonal,
                    icon = CoreR.drawable.nw_volume_up,
                    enabled = !state.testing,
                )
                if (state.testStatus.isNotEmpty()) {
                    Text(state.testStatus, style = MaterialTheme.typography.bodyMedium, color = Night.Text)
                }
            }
        }
    }
}

@Composable
private fun TopBar(state: ListenerUiState) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(30.dp).clip(CircleShape).background(Night.CalmFill), contentAlignment = Alignment.Center) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(Color.White))
        }
        Text("Nonna Watch", Modifier.padding(start = 10.dp), style = MaterialTheme.typography.titleMedium, color = Night.Text)
        Text(
            "listener",
            Modifier.padding(start = 6.dp).weight(1f),
            style = MaterialTheme.typography.titleMedium,
            color = Night.TextFaint,
        )
        val trouble = state.trouble
        when {
            !state.listening -> StatusPill("Off", dot = Night.TextFaint)
            trouble != null -> StatusPill(trouble, dot = Night.Danger, pulse = true)
            state.paused -> StatusPill("Paused", dot = Night.Amber)
            else -> StatusPill("Live", dot = Night.Live, pulse = true)
        }
    }
}

/** The sphere breathes with the microphone; under it the room and what the phone is doing. */
@Composable
private fun Hero(state: ListenerUiState, live: Boolean) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        DotSphere(
            level = state.micLevels?.lastOrNull() ?: 0f,
            active = live,
            modifier = Modifier.fillMaxWidth().aspectRatio(1.2f),
            tint = when {
                state.trouble != null -> Night.AlertBright
                state.paused -> Night.Amber
                else -> Night.AccentLight
            },
            glow = when {
                state.trouble != null -> Night.AlertDeep
                state.paused -> Night.Amber
                else -> Night.CalmBright
            },
        )
        Text(state.room.label, style = MaterialTheme.typography.displayMedium, color = Night.Text)
        Text(
            state.status,
            Modifier.padding(top = 4.dp, start = 12.dp, end = 12.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = Night.TextSoft,
            textAlign = TextAlign.Center,
        )
    }
}

/** What the link, the phone's own checks, the light sensor and the last question are doing. */
@Composable
private fun StatusPanel(state: ListenerUiState) {
    val lines = buildList {
        if (state.hubStatus.isNotEmpty()) add(StatusLine(targetIcon(state.target), state.hubStatus))
        if (state.phoneStatus.isNotEmpty()) {
            add(StatusLine(CoreR.drawable.nw_smartphone, state.phoneStatus, state.phoneProblem))
        }
        if (state.heardStatus.isNotEmpty()) add(StatusLine(CoreR.drawable.nw_hearing, state.heardStatus))
        if (state.alertStatus.isNotEmpty()) {
            add(StatusLine(CoreR.drawable.nw_warning, state.alertStatus, state.phoneProblem))
        }
        if (state.lightStatus.isNotEmpty()) add(StatusLine(CoreR.drawable.nw_light_mode, state.lightStatus))
        if (state.questionStatus.isNotEmpty()) add(StatusLine(CoreR.drawable.nw_record_voice_over, state.questionStatus))
    }
    if (lines.isEmpty()) return
    Panel(Modifier.fillMaxWidth(), spacing = 12.dp) {
        lines.forEach { line ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconChip(
                    line.icon,
                    tint = if (line.problem) Night.Danger else Night.AccentLight,
                    background = if (line.problem) Night.Danger.copy(alpha = 0.16f) else Night.AccentLight.copy(alpha = 0.12f),
                )
                Text(
                    line.text,
                    Modifier.padding(start = 12.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (line.problem) Night.Danger else Night.Text,
                )
            }
        }
    }
}

private data class StatusLine(val icon: Int, val text: String, val problem: Boolean = false)

private fun targetIcon(target: SoundTarget): Int = when (target) {
    SoundTarget.HUB -> CoreR.drawable.nw_router
    SoundTarget.CLOUD -> CoreR.drawable.nw_cloud
    SoundTarget.LOCAL -> CoreR.drawable.nw_smartphone
}

@Composable
private fun Label(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = Night.TextSoft)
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
        placeholder = { Text(example, color = Night.TextFaint) },
        singleLine = true,
        enabled = enabled,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        shape = FieldShape,
        colors = nightFieldColors(),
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
        shape = FieldShape,
        colors = nightFieldColors(),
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
    val email = account.email
    if (email == null) {
        PillButton(
            "Sign in with Google",
            onClick = onSignIn,
            style = PillStyle.Primary,
            enabled = !account.busy && !listening,
        )
    } else {
        Text("Signed in as $email", style = MaterialTheme.typography.bodyMedium, color = Night.Text)
        when {
            account.busy -> Text("Reading the homes…", style = MaterialTheme.typography.bodyMedium, color = Night.TextSoft)
            account.homes.size > 1 -> FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                account.homes.forEach { home ->
                    ChoicePill(
                        home.name,
                        selected = home.id == account.homeId,
                        onClick = { onChooseHome(home.id) },
                        enabled = !listening,
                        icon = CoreR.drawable.nw_home,
                    )
                }
            }
            account.homes.size == 1 -> Text(
                "Home: ${account.homes.single().name}",
                style = MaterialTheme.typography.bodyMedium,
                color = Night.Text,
            )
        }
        PillButton(
            "Sign out",
            onClick = onSignOut,
            style = PillStyle.Outline,
            icon = CoreR.drawable.nw_logout,
            enabled = !listening,
        )
    }
    account.problem?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Night.Danger) }
}

private fun permissionsToAsk(): Array<String> = buildList {
    add(Manifest.permission.RECORD_AUDIO)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        add(Manifest.permission.POST_NOTIFICATIONS)
    }
}.toTypedArray()
