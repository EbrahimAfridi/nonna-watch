package app.nonnawatch.family

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.nonnawatch.family.data.FamilyRepository
import app.nonnawatch.family.data.HomeLocation
import app.nonnawatch.family.data.TimelineDao

private val TABS = listOf("Today", "Alerts", "Settings")
private const val ALERTS_TAB = 1
private val HEADER_PHOTO = 56.dp

/**
 * One home: who is signed in, then the Today, Alerts and Settings tabs. [alertsRequest] goes up
 * each time a notification is tapped, which opens the Alerts tab.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    screen: FamilyUiState.InHome,
    repository: FamilyRepository,
    cache: TimelineDao,
    alertsRequest: Int,
    onChangeHome: () -> Unit,
    onSignOut: () -> Unit,
) {
    val homeId = screen.home.id
    val appContext = LocalContext.current.applicationContext
    // One ViewModel per home and person, so switching homes starts their lists over and someone
    // else signing in on this phone marks alerts as themselves.
    val home: HomeViewModel = viewModel(key = HomeViewModel.key(homeId, screen.email)) {
        HomeViewModel(homeId, repository, cache, email = screen.email)
    }
    val settings: SettingsViewModel = viewModel(key = "settings-$homeId") { SettingsViewModel(homeId, repository) }
    val clip: ClipViewModel = viewModel(key = "clip-$homeId") {
        ClipViewModel(homeId, repository, MediaVoiceRecorder(appContext), MediaVoicePlayer(appContext))
    }
    val photo: PhotoViewModel = viewModel(key = "photo-$homeId") { PhotoViewModel(homeId, repository) }
    val location: LocationViewModel = viewModel(key = "location-$homeId") {
        LocationViewModel(homeId, repository, FusedHomeLocator(appContext))
    }
    val state by home.state.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(alertsRequest) { if (alertsRequest > 0) tab = ALERTS_TAB }

    val notificationsOn = askForNotifications()

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Row(
            Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            state.photo?.let { SavedPhotoImage(it, "Photo of ${screen.home.name}", HEADER_PHOTO) }
            Column {
                Text("${screen.home.name}'s home", style = MaterialTheme.typography.headlineSmall)
                Text("Signed in as ${screen.email}", style = MaterialTheme.typography.bodySmall)
                Row {
                    if (screen.canChange) TextButton(onClick = onChangeHome) { Text("Change home") }
                    TextButton(onClick = onSignOut) { Text("Sign out") }
                }
            }
        }
        PrimaryTabRow(selectedTabIndex = tab) {
            TABS.forEachIndexed { index, title ->
                Tab(selected = tab == index, onClick = { tab = index }, text = { Text(title) })
            }
        }
        when (tab) {
            0 -> TodayTab(state.today)
            ALERTS_TAB -> AlertsTab(state, notificationsOn, onSeen = home::markSeen, onResolved = home::markResolved)
            else -> SettingsTab(settings, clip, photo, location)
        }
    }
}

/**
 * Asks once for the notification permission (Android 13+), right after sign-in, and says
 * whether notifications can be shown.
 */
@Composable
private fun askForNotifications(): Boolean {
    val context = LocalContext.current
    var on by remember { mutableStateOf(NotificationManagerCompat.from(context).areNotificationsEnabled()) }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        var asked by rememberSaveable { mutableStateOf(false) }
        val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> on = granted }
        LaunchedEffect(Unit) {
            if (!on && !asked) {
                asked = true
                ask.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
    return on
}

/** How current the day is, then the chart (A9), then each sound, the newest first. */
@Composable
private fun TodayTab(today: Section<TodayView>) {
    val padding = Modifier.padding(16.dp)
    when (today) {
        Section.Loading -> Text("Loading today's sounds…", padding)
        is Section.Failed -> Text("Could not load: ${today.problem}", padding, color = MaterialTheme.colorScheme.error)
        is Section.Ready -> LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            val view = today.items
            view.note?.let { note ->
                item(key = "note") {
                    Text(
                        note,
                        Modifier.padding(top = 12.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (view.noteIsProblem) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
            if (view.rows.isEmpty()) {
                item(key = "empty") {
                    Text(
                        "No sounds yet today. A sound shows here about a second after the hub hears it.",
                        Modifier.padding(vertical = 16.dp),
                    )
                }
            } else {
                item(key = "chart") { TimelineChart(view.chart, Modifier.padding(vertical = 12.dp)) }
                items(view.rows, key = { it.id }) { event ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        Text(event.title, style = MaterialTheme.typography.bodyLarge)
                        Text(event.detail, style = MaterialTheme.typography.bodySmall)
                    }
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
private fun AlertsTab(
    state: HomeUiState,
    notificationsOn: Boolean,
    onSeen: (String) -> Unit,
    onResolved: (String) -> Unit,
) {
    Column {
        if (!notificationsOn) {
            Text(
                "Notifications are off, so alerts only show here and on Telegram. Turn them on in " +
                    "Settings → Apps → Nonna Family → Notifications.",
                Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp),
                color = MaterialTheme.colorScheme.error,
            )
        }
        state.alertProblem?.let {
            Text(it, Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp), color = MaterialTheme.colorScheme.error)
        }
        SectionList(section = state.alerts, loading = "Loading the alerts…", empty = "No alerts.") { rows ->
            items(rows, key = { it.id }) { alert ->
                AlertCard(alert, state.location, busy = alert.id in state.marking, onSeen = onSeen, onResolved = onResolved)
            }
        }
    }
}

/** One alert; [home] adds a Directions button, for whoever drives over. */
@Composable
private fun AlertCard(
    alert: AlertRow,
    home: HomeLocation?,
    busy: Boolean,
    onSeen: (String) -> Unit,
    onResolved: (String) -> Unit,
) {
    val context = LocalContext.current
    Card(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                alert.title,
                style = MaterialTheme.typography.titleMedium,
                color = if (alert.urgent) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            )
            Text(alert.detail, style = MaterialTheme.typography.bodySmall)
            if (alert.message.isNotBlank()) Text(alert.message)
            alert.voiceCheck?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            alert.followUp?.let { Text("Follow-up: $it", style = MaterialTheme.typography.bodyMedium) }
            Text(alert.status, style = MaterialTheme.typography.labelLarge)
            if (alert.canMarkSeen || alert.canResolve || home != null) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (alert.canMarkSeen) {
                        OutlinedButton(onClick = { onSeen(alert.id) }, enabled = !busy) { Text("Seen") }
                    }
                    if (alert.canResolve) {
                        Button(onClick = { onResolved(alert.id) }, enabled = !busy) { Text("Resolved") }
                    }
                    if (home != null) {
                        TextButton(onClick = { openDirections(context, home) }) { Text("Directions") }
                    }
                }
            }
        }
    }
}

/** A list from Firestore: a line while it loads, why it failed, a line when empty, or the items. */
@Composable
private fun <T> SectionList(
    section: Section<List<T>>,
    loading: String,
    empty: String,
    items: LazyListScope.(List<T>) -> Unit,
) {
    val padding = Modifier.padding(16.dp)
    when (section) {
        Section.Loading -> Text(loading, padding)
        is Section.Failed -> Text("Could not load: ${section.problem}", padding, color = MaterialTheme.colorScheme.error)
        is Section.Ready -> if (section.items.isEmpty()) {
            Text(empty, padding)
        } else {
            LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) { items(section.items) }
        }
    }
}
