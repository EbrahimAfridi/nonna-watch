package app.nonnawatch.family

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.nonnawatch.family.data.FamilyRepository

private val TABS = listOf("Today", "Alerts", "Settings")

/** One home: who is signed in, then the Today, Alerts and Settings tabs. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    screen: FamilyUiState.InHome,
    repository: FamilyRepository,
    onChangeHome: () -> Unit,
    onSignOut: () -> Unit,
) {
    val homeId = screen.home.id
    // One ViewModel per home, so switching homes starts their lists over.
    val home: HomeViewModel = viewModel(key = "home-$homeId") { HomeViewModel(homeId, repository) }
    val settings: SettingsViewModel = viewModel(key = "settings-$homeId") { SettingsViewModel(homeId, repository) }
    val state by home.state.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp)) {
            Text("${screen.home.name}'s home", style = MaterialTheme.typography.headlineSmall)
            Text("Signed in as ${screen.email}", style = MaterialTheme.typography.bodySmall)
            Row {
                if (screen.canChange) TextButton(onClick = onChangeHome) { Text("Change home") }
                TextButton(onClick = onSignOut) { Text("Sign out") }
            }
        }
        PrimaryTabRow(selectedTabIndex = tab) {
            TABS.forEachIndexed { index, title ->
                Tab(selected = tab == index, onClick = { tab = index }, text = { Text(title) })
            }
        }
        when (tab) {
            0 -> TodayTab(state.today)
            1 -> AlertsTab(state.alerts)
            else -> SettingsTab(settings)
        }
    }
}

@Composable
private fun TodayTab(today: Section<List<EventRow>>) {
    SectionList(
        section = today,
        loading = "Loading today's sounds…",
        empty = "No sounds yet today. A sound shows here about a second after the hub hears it.",
    ) { events ->
        items(events, key = { it.id }) { event ->
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Text(event.title, style = MaterialTheme.typography.bodyLarge)
                Text(event.detail, style = MaterialTheme.typography.bodySmall)
            }
            HorizontalDivider()
        }
    }
}

@Composable
private fun AlertsTab(alerts: Section<List<AlertRow>>) {
    SectionList(section = alerts, loading = "Loading the alerts…", empty = "No alerts.") { rows ->
        items(rows, key = { it.id }) { alert ->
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
    items: androidx.compose.foundation.lazy.LazyListScope.(List<T>) -> Unit,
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
