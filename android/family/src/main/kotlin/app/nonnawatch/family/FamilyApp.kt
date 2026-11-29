package app.nonnawatch.family

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.nonnawatch.family.data.FamilyRepository
import app.nonnawatch.family.data.GoogleAccountPicker
import app.nonnawatch.family.data.PickedAccount
import app.nonnawatch.family.data.TimelineDao
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** A tapped notification: open [homeId] on its Alerts tab. [count] makes each tap a new request. */
data class OpenAlerts(val homeId: String, val count: Int)

/** The whole family app: sign-in, then the home. */
@Composable
fun FamilyApp(
    viewModel: FamilyViewModel,
    repository: FamilyRepository,
    cache: TimelineDao,
    picker: GoogleAccountPicker,
    openAlerts: OpenAlerts?,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // The notification's home opens, if this person is in it; otherwise the usual one does.
    LaunchedEffect(openAlerts) { openAlerts?.homeId?.takeIf { it.isNotBlank() }?.let(viewModel::chooseHome) }
    when (val screen = state) {
        FamilyUiState.Starting -> Page { Text("Starting…") }
        FamilyUiState.SigningOut -> Page { Text("Signing out…") }
        is FamilyUiState.SignedOut -> SignInPage(screen, viewModel, picker)
        is FamilyUiState.FindingHomes -> Page {
            Text("Signed in as ${screen.email}")
            Text("Finding your homes…")
        }
        is FamilyUiState.NoHome -> Page {
            Text("Signed in as ${screen.email}")
            Text(
                screen.problem?.let { "The homes could not be read: $it" }
                    ?: "This account is not in any home yet. Ask whoever runs the Firebase project to add " +
                    "${screen.email} to the home's memberEmails, or sign in with another account.",
            )
            OutlinedButton(onClick = viewModel::signOut) { Text("Sign out") }
        }
        is FamilyUiState.ChooseHome -> Page {
            Text("Signed in as ${screen.email}")
            Text("Which home?", style = MaterialTheme.typography.titleMedium)
            screen.homes.forEach { home ->
                Button(onClick = { viewModel.chooseHome(home.id) }, modifier = Modifier.fillMaxWidth()) {
                    Text(home.name)
                }
            }
            TextButton(onClick = viewModel::signOut) { Text("Sign out") }
        }
        is FamilyUiState.InHome -> HomeScreen(
            screen = screen,
            repository = repository,
            cache = cache,
            alertsRequest = openAlerts?.count ?: 0,
            onChangeHome = viewModel::changeHome,
            onSignOut = viewModel::signOut,
        )
    }
}

@Composable
private fun SignInPage(screen: FamilyUiState.SignedOut, viewModel: FamilyViewModel, picker: GoogleAccountPicker) {
    // Google's account picker is a sheet over this Activity, so it is shown from here.
    val activity = LocalActivity.current
    val scope = rememberCoroutineScope()
    Page {
        Text(
            "Sign in with the Google account that is listed for the home. Only family members listed " +
                "in Firestore can see a home.",
        )
        Button(
            enabled = !screen.busy && activity != null,
            onClick = {
                val shownOn = activity ?: return@Button
                viewModel.signInStarted()
                scope.launch {
                    try {
                        when (val picked = picker.pick(shownOn)) {
                            is PickedAccount.Token -> viewModel.signInWithGoogle(picked.idToken)
                            PickedAccount.Cancelled -> viewModel.signInEnded(reason = null)
                            is PickedAccount.Failed -> viewModel.signInEnded(picked.reason)
                        }
                    } catch (e: CancellationException) {
                        viewModel.signInEnded(reason = null) // the screen went away (rotated); tap again
                        throw e
                    }
                }
            },
        ) {
            Text(if (screen.busy) "Signing in…" else "Sign in with Google")
        }
        screen.problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
}

/** A plain page with the app's title. */
@Composable
private fun Page(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Nonna Watch family", style = MaterialTheme.typography.headlineSmall)
        content()
    }
}
