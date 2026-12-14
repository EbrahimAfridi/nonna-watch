package app.nonnawatch.family

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.nonnawatch.core.R as CoreR
import app.nonnawatch.core.ui.DotMatrixText
import app.nonnawatch.core.ui.FloatingNavBar
import app.nonnawatch.core.ui.GlowCard
import app.nonnawatch.core.ui.IconChip
import app.nonnawatch.core.ui.IconCircleButton
import app.nonnawatch.core.ui.NavItem
import app.nonnawatch.core.ui.Night
import app.nonnawatch.core.ui.Panel
import app.nonnawatch.core.ui.PanelHeader
import app.nonnawatch.core.ui.PillButton
import app.nonnawatch.core.ui.PillStyle
import app.nonnawatch.core.ui.StatusPill
import app.nonnawatch.core.ui.ambientGlow
import app.nonnawatch.core.ui.dotGrid
import app.nonnawatch.family.data.FamilyRepository
import app.nonnawatch.family.data.HomeLocation
import app.nonnawatch.family.data.TimelineDao

private const val TODAY_TAB = 0
private const val ALERTS_TAB = 1

/** Room under the floating bar, so the last item can scroll above it. */
internal val BOTTOM_ROOM = 116.dp

/**
 * One home: who it is, then the Today, Alerts and Settings tabs. [alertsRequest] goes up each time
 * a notification is tapped, which opens the Alerts tab.
 */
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
    var tab by rememberSaveable { mutableIntStateOf(TODAY_TAB) }
    LaunchedEffect(alertsRequest) { if (alertsRequest > 0) tab = ALERTS_TAB }

    HomeLayout(
        name = screen.home.name,
        email = screen.email,
        canChange = screen.canChange,
        state = state,
        tab = tab,
        onTab = { tab = it },
        notificationsOn = askForNotifications(),
        onSeen = home::markSeen,
        onResolved = home::markResolved,
        onChangeHome = onChangeHome,
        onSignOut = onSignOut,
        settings = { SettingsTab(settings, clip, photo, location) },
    )
}

/** The home's screen around whatever tab is open; the ground glows red while an alert is open. */
@Composable
internal fun HomeLayout(
    name: String,
    email: String,
    canChange: Boolean,
    state: HomeUiState,
    tab: Int,
    onTab: (Int) -> Unit,
    notificationsOn: Boolean,
    onSeen: (String) -> Unit,
    onResolved: (String) -> Unit,
    onChangeHome: () -> Unit,
    onSignOut: () -> Unit,
    settings: @Composable () -> Unit,
) {
    val alerts = (state.alerts as? Section.Ready)?.items.orEmpty()
    val openAlert = heroAlert(alerts)
    val mood by animateColorAsState(
        when {
            state.alerts is Section.Failed -> Night.Amber
            state.alerts !is Section.Ready -> Night.PanelHigher
            openAlert == null -> Night.CalmDeep
            openAlert.urgent -> Night.AlertDeep
            else -> Night.Amber
        },
        tween(700),
        label = "mood",
    )
    // Not the keyboard: Settings makes room for it itself, and the floating bar stays put under it.
    val barsAndCutout = WindowInsets.systemBars.union(WindowInsets.displayCutout)
    Box(Modifier.fillMaxSize().background(Night.Ground).dotGrid().ambientGlow(mood, 0.42f)) {
        // The tabs end above the system navigation bar, so BOTTOM_ROOM only has to clear the floating bar.
        Column(Modifier.fillMaxSize().windowInsetsPadding(barsAndCutout)) {
            HomeHeader(name, email, state.photo, canChange, onChangeHome, onSignOut)
            AnimatedContent(
                targetState = tab,
                transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(160)) },
                label = "tab",
                modifier = Modifier.weight(1f),
            ) { shown ->
                when (shown) {
                    TODAY_TAB -> TodayTab(state, openAlert, onSeen, onResolved)
                    ALERTS_TAB -> AlertsTab(state, notificationsOn, onSeen, onResolved)
                    else -> settings()
                }
            }
        }
        FloatingNavBar(
            items = listOf(
                NavItem("Today", CoreR.drawable.nw_home, CoreR.drawable.nw_home_fill),
                NavItem(
                    "Alerts",
                    CoreR.drawable.nw_notifications,
                    CoreR.drawable.nw_notifications_fill,
                    badge = alerts.count { it.canResolve },
                ),
                NavItem("Settings", CoreR.drawable.nw_tune, CoreR.drawable.nw_tune_fill),
            ),
            selected = tab,
            onSelect = onTab,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(barsAndCutout.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                .padding(start = 20.dp, end = 20.dp, bottom = 12.dp)
                .fillMaxWidth(),
        )
    }
}

@Composable
private fun HomeHeader(
    name: String,
    email: String,
    photo: String?,
    canChange: Boolean,
    onChangeHome: () -> Unit,
    onSignOut: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(name, photo)
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text("$name's home", style = MaterialTheme.typography.titleLarge, color = Night.Text)
            Text(
                email,
                style = MaterialTheme.typography.bodySmall,
                color = Night.TextFaint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        var menu by remember { mutableStateOf(false) }
        Box {
            IconCircleButton(CoreR.drawable.nw_more_horiz, "Account and home", onClick = { menu = true })
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, shape = RoundedCornerShape(20.dp)) {
                if (canChange) {
                    DropdownMenuItem(
                        text = { Text("Change home") },
                        leadingIcon = { Icon(painterResource(CoreR.drawable.nw_swap_horiz), null) },
                        onClick = {
                            menu = false
                            onChangeHome()
                        },
                    )
                }
                DropdownMenuItem(
                    text = { Text("Sign out") },
                    leadingIcon = { Icon(painterResource(CoreR.drawable.nw_logout), null) },
                    onClick = {
                        menu = false
                        onSignOut()
                    },
                )
            }
        }
    }
}

/** The person's photo in a gradient ring, or their initial while there is none. */
@Composable
private fun Avatar(name: String, photo: String?) {
    Box(
        Modifier.size(56.dp).border(2.dp, PhotoRing, CircleShape).padding(4.dp).clip(CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (photo != null) {
            SavedPhotoImage(photo, "Photo of $name", 48.dp)
        } else {
            Box(Modifier.fillMaxSize().background(Night.CalmFill), contentAlignment = Alignment.Center) {
                Text(name.take(1).uppercase(), style = MaterialTheme.typography.titleLarge, color = Color.White)
            }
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

/** The open alert on top in red, or the calm day in cobalt; then the rooms' chart and each sound. */
@Composable
private fun TodayTab(
    state: HomeUiState,
    openAlert: AlertRow?,
    onSeen: (String) -> Unit,
    onResolved: (String) -> Unit,
) {
    val today = state.today
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = BOTTOM_ROOM),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // "All quiet" only once the alerts are read: a failed read must not look like a calm home.
        item(key = "hero") {
            when (val read = state.alerts) {
                Section.Loading -> HeroNote("Checking alerts…")
                is Section.Failed -> HeroNote("Could not read alerts", read.problem)
                is Section.Ready -> if (openAlert != null) {
                    AlertHero(openAlert, state.location, busy = openAlert.id in state.marking, onSeen, onResolved)
                } else {
                    CalmHero(today)
                }
            }
        }
        state.alertProblem?.let { problem -> item(key = "alert-problem") { QuietLine(problem, problem = true) } }
        when (today) {
            Section.Loading -> item(key = "loading") { QuietLine("Loading today's sounds…") }
            is Section.Failed -> item(key = "failed") { QuietLine("Could not load: ${today.problem}", problem = true) }
            is Section.Ready -> todaySections(today.items)
        }
    }
}

private fun LazyListScope.todaySections(view: TodayView) {
    item(key = "stats") {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val sounds = view.rows.size
            val rooms = view.chart.rows.size
            StatTile(sounds.toString(), if (sounds == 1) "sound today" else "sounds today", Modifier.weight(1f))
            StatTile(rooms.toString(), if (rooms == 1) "room heard" else "rooms heard", Modifier.weight(1f))
        }
    }
    view.note?.let { note -> item(key = "note") { QuietLine(note, problem = view.noteIsProblem) } }
    if (view.rows.isEmpty()) {
        item(key = "empty") {
            Panel(Modifier.fillMaxWidth()) {
                PanelHeader(CoreR.drawable.nw_hearing, "Nothing heard yet today")
            }
        }
        return
    }
    item(key = "chart") {
        Panel(Modifier.fillMaxWidth()) {
            PanelHeader(CoreR.drawable.nw_graphic_eq, "Rooms today")
            TimelineChart(view.chart)
        }
    }
    item(key = "sounds-title") {
        Text(
            "Sounds",
            Modifier.padding(top = 10.dp, start = 4.dp),
            style = MaterialTheme.typography.titleLarge,
            color = Night.Text,
        )
    }
    items(view.rows, key = { it.id }) { SoundTile(it) }
}

/** Stands in for the Today card while the alerts are read, or when they could not be. */
@Composable
private fun HeroNote(title: String, problem: String? = null) {
    Panel(Modifier.fillMaxWidth()) {
        PanelHeader(
            if (problem != null) CoreR.drawable.nw_warning else CoreR.drawable.nw_notifications,
            title,
            tint = if (problem != null) Night.Danger else Night.TextSoft,
        )
        problem?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Night.TextSoft) }
    }
}

@Composable
private fun CalmHero(today: Section<TodayView>) {
    val last = (today as? Section.Ready)?.items?.rows?.firstOrNull()
    val noSoundsYet = today is Section.Ready && last == null
    GlowCard(Night.CalmFill, Night.CalmBright, Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatusPill("All quiet", dot = Night.Live, pulse = true, background = Color(0x24FFFFFF), textColor = Color.White)
            Spacer(Modifier.weight(1f))
            Icon(
                painterResource(CoreR.drawable.nw_shield_fill),
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.8f),
                modifier = Modifier.size(22.dp),
            )
        }
        Spacer(Modifier.height(26.dp))
        DotMatrixText(
            text = last?.time?.ifBlank { null } ?: "--:--",
            dot = 7.dp,
            color = Color.White,
            offColor = Color(0x1AFFFFFF),
            contentDescription = last?.let { "Last sound at ${it.time}" } ?: "No last sound",
        )
        Spacer(Modifier.height(18.dp))
        Text(
            if (noSoundsYet) "No sounds yet today" else "Last sound",
            style = MaterialTheme.typography.labelMedium,
            color = Color.White.copy(alpha = 0.7f),
        )
        Text(
            when {
                last != null -> last.title
                noSoundsYet -> "The day starts with the first sound"
                today is Section.Failed -> "Not loaded"
                else -> "Loading…"
            },
            style = MaterialTheme.typography.headlineSmall,
            color = Color.White,
        )
        if (last != null && last.detail.isNotBlank()) {
            Text(last.detail, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.78f))
        }
        Spacer(Modifier.height(18.dp))
        Text(
            "Labels only, never recordings.",
            style = MaterialTheme.typography.bodySmall,
            color = Color.White.copy(alpha = 0.62f),
        )
    }
}

/** The open alert, the one red box: what happened, the voice check, and what to do. */
@Composable
private fun AlertHero(
    alert: AlertRow,
    home: HomeLocation?,
    busy: Boolean,
    onSeen: (String) -> Unit,
    onResolved: (String) -> Unit,
) {
    val fill = if (alert.urgent) Night.AlertFill else Night.NoticeFill
    val glow = if (alert.urgent) Night.AlertDeep else Night.Amber
    GlowCard(fill, glow, Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatusPill(
                alert.status,
                dot = Color.White,
                pulse = alert.canMarkSeen,
                background = Color(0x33FFFFFF),
                textColor = Color.White,
            )
            Spacer(Modifier.weight(1f))
            IconChip(CoreR.drawable.nw_warning_fill, tint = Color.White, background = Color(0x33FFFFFF), size = 44.dp)
        }
        Spacer(Modifier.height(22.dp))
        Text(alert.title, style = MaterialTheme.typography.headlineLarge, color = Color.White)
        Spacer(Modifier.height(4.dp))
        Text(alert.detail, style = MaterialTheme.typography.titleSmall, color = Color.White.copy(alpha = 0.88f))
        if (alert.message.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            Text(alert.message, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.9f))
        }
        alert.voiceCheck?.let { HeroLine(CoreR.drawable.nw_record_voice_over, it) }
        alert.followUp?.let { HeroLine(CoreR.drawable.nw_schedule, "Follow-up: $it") }
        Spacer(Modifier.height(18.dp))
        HeroActions(alert, home, busy, onSeen, onResolved)
    }
}

@Composable
private fun HeroLine(icon: Int, text: String) {
    Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(icon), null, tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.size(18.dp))
        Text(
            text,
            Modifier.padding(start = 8.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White.copy(alpha = 0.9f),
        )
    }
}

@Composable
private fun StatTile(value: String, label: String, modifier: Modifier = Modifier) {
    Panel(modifier, contentPadding = PaddingValues(18.dp), spacing = 2.dp) {
        Text(value, style = MaterialTheme.typography.displayMedium, color = Night.Text)
        Text(label, style = MaterialTheme.typography.bodyMedium, color = Night.TextSoft)
    }
}

@Composable
private fun SoundTile(row: EventRow) {
    val colour = kindColor(row.kind)
    val shape = RoundedCornerShape(22.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Night.Panel)
            .border(1.dp, Night.Hairline, shape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconChip(kindIcon(row.kind), tint = colour, background = colour.copy(alpha = 0.16f), size = 42.dp)
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(
                row.title,
                style = MaterialTheme.typography.titleSmall,
                color = Night.Text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (row.detail.isNotBlank()) {
                Text(row.detail, style = MaterialTheme.typography.bodySmall, color = Night.TextSoft)
            }
        }
        Text(row.time, style = MaterialTheme.typography.labelLarge, color = Night.TextSoft)
    }
}

@Composable
private fun QuietLine(text: String, problem: Boolean = false) {
    Text(
        text,
        Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = if (problem) Night.Danger else Night.TextSoft,
    )
}

/** Every alert, newest first: open ones glow red, resolved ones rest. */
@Composable
private fun AlertsTab(
    state: HomeUiState,
    notificationsOn: Boolean,
    onSeen: (String) -> Unit,
    onResolved: (String) -> Unit,
) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = BOTTOM_ROOM),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "title") {
            val open = (state.alerts as? Section.Ready)?.items?.count { it.canResolve } ?: 0
            Row(Modifier.padding(start = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Alerts",
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.headlineLarge,
                    color = Night.Text,
                )
                if (open > 0) StatusPill("$open open", dot = Night.AlertDeep, pulse = true)
            }
        }
        if (!notificationsOn) {
            item(key = "notifications-off") {
                Panel(Modifier.fillMaxWidth()) {
                    PanelHeader(CoreR.drawable.nw_notifications, "Notifications are off", tint = Night.Amber)
                    Text(
                        "Turn them on in Android Settings → Apps → Nonna Family → Notifications.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Night.TextSoft,
                    )
                }
            }
        }
        state.alertProblem?.let { problem -> item(key = "problem") { QuietLine(problem, problem = true) } }
        when (val alerts = state.alerts) {
            Section.Loading -> item(key = "loading") { QuietLine("Loading the alerts…") }
            is Section.Failed -> item(key = "failed") { QuietLine("Could not load: ${alerts.problem}", problem = true) }
            is Section.Ready -> if (alerts.items.isEmpty()) {
                item(key = "empty") {
                    Panel(Modifier.fillMaxWidth()) {
                        PanelHeader(CoreR.drawable.nw_check_circle_fill, "No alerts", tint = Night.Live)
                    }
                }
            } else {
                items(alerts.items, key = { it.id }) { alert ->
                    AlertCard(alert, state.location, busy = alert.id in state.marking, onSeen, onResolved)
                }
            }
        }
    }
}

/**
 * One alert, kept short: what, where and when, its state and its buttons. A tap shows the hub's
 * whole message, the voice check and who answered.
 */
@Composable
private fun AlertCard(
    alert: AlertRow,
    home: HomeLocation?,
    busy: Boolean,
    onSeen: (String) -> Unit,
    onResolved: (String) -> Unit,
) {
    val context = LocalContext.current
    val open = alert.canResolve
    val accent = if (alert.urgent) Night.AlertDeep else Night.Amber
    var expanded by rememberSaveable(alert.id) { mutableStateOf(false) }
    val turn by animateFloatAsState(if (expanded) 90f else 0f, label = "chevron")
    Panel(
        Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(16.dp),
        spacing = 14.dp,
        fill = if (open) Brush.verticalGradient(listOf(accent.copy(alpha = 0.22f), Night.Panel)) else SolidColor(Night.Panel),
        border = if (open) accent.copy(alpha = 0.5f) else Night.Hairline,
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .clickable(onClickLabel = if (expanded) "Show less" else "Show more") { expanded = !expanded },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconChip(
                if (open) CoreR.drawable.nw_warning_fill else alertIcon(alert.type),
                tint = if (open) accent else Night.TextSoft,
                background = if (open) accent.copy(alpha = 0.18f) else Night.PanelHigher,
                size = 44.dp,
            )
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(
                    alert.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (open) Night.Text else Night.TextSoft,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(alert.detail, style = MaterialTheme.typography.bodySmall, color = Night.TextSoft)
            }
            when {
                !open -> StatusPill("Resolved", dot = Night.Live)
                alert.canMarkSeen -> StatusPill("New", dot = accent, pulse = true)
                else -> StatusPill("Seen", dot = accent)
            }
            Icon(
                painterResource(CoreR.drawable.nw_chevron_right),
                contentDescription = null,
                tint = Night.TextFaint,
                modifier = Modifier.padding(start = 6.dp).size(20.dp).rotate(turn),
            )
        }
        AnimatedVisibility(expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (alert.message.isNotBlank()) {
                    Text(alert.message, style = MaterialTheme.typography.bodyMedium, color = Night.Text)
                }
                alert.voiceCheck?.let { CardLine(CoreR.drawable.nw_record_voice_over, it) }
                alert.followUp?.let { CardLine(CoreR.drawable.nw_schedule, "Follow-up: $it") }
                // "New" is already on the pill; "Seen by" and "Resolved by" say who.
                if (!alert.canMarkSeen) {
                    CardLine(if (open) CoreR.drawable.nw_visibility else CoreR.drawable.nw_check, alert.status)
                }
                if (!open && home != null) {
                    PillButton(
                        "Directions",
                        onClick = { openDirections(context, home) },
                        style = PillStyle.Tonal,
                        icon = CoreR.drawable.nw_near_me,
                    )
                }
            }
        }
        if (open) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                PillButton(
                    "Resolved",
                    onClick = { onResolved(alert.id) },
                    modifier = Modifier.weight(1f),
                    style = PillStyle.Accent,
                    enabled = !busy,
                )
                if (alert.canMarkSeen) {
                    PillButton(
                        "Seen",
                        onClick = { onSeen(alert.id) },
                        modifier = Modifier.weight(1f),
                        style = PillStyle.Outline,
                        enabled = !busy,
                    )
                }
                if (home != null) {
                    IconCircleButton(CoreR.drawable.nw_near_me, "Directions", onClick = { openDirections(context, home) })
                }
            }
        }
    }
}

/** What a resolved alert was about; a kind the app does not know yet gets a bell. */
private fun alertIcon(type: String): Int = when (type) {
    "thud" -> CoreR.drawable.nw_personal_injury
    "help_word", "scream" -> CoreR.drawable.nw_record_voice_over
    "distress" -> CoreR.drawable.nw_hearing
    "glass" -> CoreR.drawable.nw_glass_cup
    "smoke_alarm" -> CoreR.drawable.nw_detector_smoke
    "water_running" -> CoreR.drawable.nw_water_drop
    "offline", "hub_offline" -> CoreR.drawable.nw_wifi_off
    "back_online" -> CoreR.drawable.nw_wifi
    "routine_missing", "long_silence" -> CoreR.drawable.nw_schedule
    else -> CoreR.drawable.nw_notifications
}

/** The hero's buttons: Resolved in white and Seen in glass side by side, Directions across under them. */
@Composable
private fun HeroActions(
    alert: AlertRow,
    home: HomeLocation?,
    busy: Boolean,
    onSeen: (String) -> Unit,
    onResolved: (String) -> Unit,
) {
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PillButton(
                "Resolved",
                onClick = { onResolved(alert.id) },
                modifier = Modifier.weight(1f),
                style = PillStyle.Primary,
                icon = CoreR.drawable.nw_check,
                enabled = !busy,
                contentColor = if (alert.urgent) Night.AlertDeep else NOTICE_INK,
            )
            if (alert.canMarkSeen) {
                PillButton(
                    "Seen",
                    onClick = { onSeen(alert.id) },
                    modifier = Modifier.weight(1f),
                    style = PillStyle.OnGlow,
                    icon = CoreR.drawable.nw_visibility,
                    enabled = !busy,
                )
            }
        }
        if (home != null) {
            PillButton(
                "Directions",
                onClick = { openDirections(context, home) },
                modifier = Modifier.fillMaxWidth(),
                style = PillStyle.OnGlow,
                icon = CoreR.drawable.nw_near_me,
            )
        }
    }
}

/** The main button's text on the orange notice card: a burnt orange that reads on white. */
private val NOTICE_INK = Color(0xFFB4501A)

@Composable
private fun CardLine(icon: Int, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(icon), null, tint = Night.TextSoft, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = Night.TextSoft)
    }
}
