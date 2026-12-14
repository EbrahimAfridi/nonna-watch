package app.nonnawatch.family

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.nonnawatch.core.R as CoreR
import app.nonnawatch.core.ui.DotSphere
import app.nonnawatch.core.ui.LiveDot
import app.nonnawatch.core.ui.Night
import app.nonnawatch.core.ui.Panel
import app.nonnawatch.core.ui.PillButton
import app.nonnawatch.core.ui.PillStyle
import app.nonnawatch.core.ui.ambientGlow
import app.nonnawatch.core.ui.dotGrid
import app.nonnawatch.family.data.FamilyRepository
import app.nonnawatch.family.data.GoogleAccountPicker
import app.nonnawatch.family.data.HomeSummary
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
        FamilyUiState.Starting -> WaitPage("Starting…")
        FamilyUiState.SigningOut -> WaitPage("Signing out…")
        is FamilyUiState.SignedOut -> SignInPage(screen, viewModel, picker)
        is FamilyUiState.FindingHomes -> WaitPage("Finding your homes…", screen.email)
        is FamilyUiState.NoHome -> Stage {
            Spacer(Modifier.height(40.dp))
            Text("No home yet", style = MaterialTheme.typography.headlineLarge, color = Night.Text)
            SignedInAs(screen.email)
            Panel(Modifier.fillMaxWidth()) {
                Text(
                    screen.problem?.let { "The homes could not be read: $it" }
                        ?: "This account is not in any home yet. Ask whoever runs the Firebase project to add " +
                        "${screen.email} to the home's memberEmails, or sign in with another account.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (screen.problem != null) Night.Danger else Night.TextSoft,
                )
            }
            PillButton("Sign out", onClick = viewModel::signOut, style = PillStyle.Outline, icon = CoreR.drawable.nw_logout)
        }
        is FamilyUiState.ChooseHome -> ChooseHomeLayout(screen.email, screen.homes, viewModel::chooseHome, viewModel::signOut)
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
    SignInLayout(
        busy = screen.busy,
        problem = screen.problem,
        canSignIn = activity != null,
        onSignIn = {
            val shownOn = activity ?: return@SignInLayout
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
    )
}

/** The first thing a family member sees: the listening sphere, the promise, one button. */
@Composable
internal fun SignInLayout(busy: Boolean, problem: String?, canSignIn: Boolean, onSignIn: () -> Unit) {
    Stage {
        DotSphere(
            level = 0.45f,
            active = true,
            modifier = Modifier.fillMaxWidth().aspectRatio(1.1f).padding(horizontal = 12.dp),
        )
        Text(
            "Know Nonna is okay.\nWithout a camera.",
            style = MaterialTheme.typography.headlineLarge,
            color = Night.Text,
        )
        Text(
            "A hub in her home listens for a fall, a call for help or a smoke alarm, and tells the family " +
                "in seconds. You get labels like \"water · kitchen\", never recordings.",
            style = MaterialTheme.typography.bodyLarge,
            color = Night.TextSoft,
        )
        Spacer(Modifier.height(4.dp))
        PillButton(
            if (busy) "Signing in…" else "Sign in with Google",
            onClick = onSignIn,
            style = PillStyle.Primary,
            enabled = !busy && canSignIn,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            "Use the Google account listed for the home. Only family members listed in Firestore can see a home.",
            style = MaterialTheme.typography.bodySmall,
            color = Night.TextFaint,
        )
        problem?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Night.Danger) }
    }
}

@Composable
internal fun ChooseHomeLayout(
    email: String,
    homes: List<HomeSummary>,
    onChoose: (String) -> Unit,
    onSignOut: () -> Unit,
) {
    Stage {
        Spacer(Modifier.height(40.dp))
        Text("Which home?", style = MaterialTheme.typography.headlineLarge, color = Night.Text)
        SignedInAs(email)
        homes.forEach { home -> HomeTile(home) { onChoose(home.id) } }
        PillButton("Sign out", onClick = onSignOut, style = PillStyle.Outline, icon = CoreR.drawable.nw_logout)
    }
}

@Composable
private fun HomeTile(home: HomeSummary, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(26.dp),
        color = Night.Panel,
        modifier = Modifier.fillMaxWidth().border(1.dp, Night.Hairline, RoundedCornerShape(26.dp)),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(52.dp).clip(CircleShape).background(Night.CalmFill),
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(CoreR.drawable.nw_home_fill), null, tint = Color.White, modifier = Modifier.size(24.dp))
            }
            Text(
                "${home.name}'s home",
                Modifier.weight(1f).padding(start = 16.dp),
                style = MaterialTheme.typography.titleMedium,
                color = Night.Text,
            )
            Icon(painterResource(CoreR.drawable.nw_chevron_right), null, tint = Night.TextSoft)
        }
    }
}

@Composable
private fun SignedInAs(email: String) {
    Text("Signed in as $email", style = MaterialTheme.typography.bodyMedium, color = Night.TextSoft)
}

/** A moment between screens: a pulse and what is happening. */
@Composable
private fun WaitPage(text: String, email: String? = null) {
    Stage {
        Spacer(Modifier.height(120.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            LiveDot(Night.AccentLight, size = 10.dp)
            Text(text, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.titleLarge, color = Night.Text)
        }
        email?.let { SignedInAs(it) }
    }
}

/** The family app's ground outside a home: dots, a cobalt light from above and the wordmark. */
@Composable
private fun Stage(content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize().background(Night.Ground).dotGrid().ambientGlow(Night.CalmDeep, 0.5f)) {
        Column(
            Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Wordmark()
            content()
        }
    }
}

@Composable
private fun Wordmark() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(30.dp).clip(CircleShape).background(Night.CalmFill),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(Color.White))
        }
        Text(
            "Nonna Watch",
            Modifier.padding(start = 10.dp),
            style = MaterialTheme.typography.titleMedium,
            color = Night.Text,
        )
        Text(
            "family",
            Modifier.padding(start = 6.dp),
            style = MaterialTheme.typography.titleMedium,
            color = Night.TextFaint,
        )
    }
}
