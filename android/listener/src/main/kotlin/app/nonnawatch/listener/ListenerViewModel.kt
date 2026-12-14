package app.nonnawatch.listener

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.nonnawatch.core.Room
import app.nonnawatch.listener.hub.LinkState
import app.nonnawatch.listener.light.LightStatus
import app.nonnawatch.listener.local.HomeChoice
import app.nonnawatch.listener.local.LastAlert
import app.nonnawatch.listener.local.PhoneAccount
import app.nonnawatch.listener.local.PhoneOnlyState
import app.nonnawatch.listener.local.PickedAccount
import app.nonnawatch.listener.settings.ListenerSettings
import app.nonnawatch.listener.settings.SettingsStore
import app.nonnawatch.listener.settings.SoundTarget
import app.nonnawatch.listener.voice.AskResult
import app.nonnawatch.listener.voice.NotPlayedReason
import app.nonnawatch.listener.voice.QuestionLanguage
import app.nonnawatch.listener.voice.QuestionState
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Everything the listener screen shows, apart from the text fields. */
data class ListenerUiState(
    val room: Room = Room.KITCHEN,
    /** Where the sound goes (A10): the hub, its Cloud Run copy, or this phone alone. */
    val target: SoundTarget = SoundTarget.HUB,
    /** Phone-only mode's family member and home. */
    val account: AccountUi = AccountUi(),
    val listening: Boolean = false,
    val paused: Boolean = false,
    /** The microphone, or why the phone is not listening. */
    val status: String = NOT_LISTENING,
    /** How loud the last seconds were, for the level drawing; null hides it (not recording). */
    val micLevels: List<Float>? = null,
    /** The link to the hub or its Cloud Run copy; empty while not listening, and in phone-only mode. */
    val hubStatus: String = "",
    /** Phone-only mode: where alerts go and how many Firestore has; empty otherwise. */
    val phoneStatus: String = "",
    /** Phone-only mode: what the phone heard in the last second; empty otherwise. */
    val heardStatus: String = "",
    /** Phone-only mode: the last alert and whether Firestore has it; empty until one. */
    val alertStatus: String = "",
    /** True when [alertStatus] or [phoneStatus] reports a refusal. */
    val phoneProblem: Boolean = false,
    /** Why listening does not cover the room right now, in a word or two for the top pill; null when it does. */
    val trouble: String? = null,
    /** The light sensor; empty while not listening or paused. */
    val lightStatus: String = "",
    /** The last check-in question the hub asked for; empty until it asks. */
    val questionStatus: String = "",
    /** The language the Test button speaks in. */
    val testLanguage: QuestionLanguage = QuestionLanguage.ITALIAN,
    /** True while the Test button's question is playing. */
    val testing: Boolean = false,
    /** How the last test went; empty before the first one. */
    val testStatus: String = "",
)

/** Phone-only mode's sign-in, on the screen. */
data class AccountUi(
    /** Who is signed in, lowercase; null when nobody is. */
    val email: String? = null,
    /** The homes this account may see; phone-only mode writes to the chosen one. */
    val homes: List<HomeChoice> = emptyList(),
    val homeId: String = "",
    /** Signing in, or reading the homes. */
    val busy: Boolean = false,
    val problem: String? = null,
)

/**
 * MVVM: the ViewModel holds the state and survives screen rotation; the screen sends events
 * (like [selectRoom] or [start]) and redraws when [state] changes.
 *
 * The service keeps running when the screen closes, so what the phone is doing comes from
 * [control]. The settings come from [settings] and are saved as soon as they change. Phone-only
 * mode (A10) writes as the family member signed in through [account]. Times are shown in [zone].
 */
class ListenerViewModel(
    private val control: ListenerControl,
    private val settings: SettingsStore,
    private val account: PhoneAccount,
    private val zone: ZoneId = ZoneId.systemDefault(),
) : ViewModel() {

    private val saved = settings.load()

    // The text fields read these directly: a Compose text field needs its text updated at once,
    // which a flow cannot promise.
    var hubUrl by mutableStateOf(saved.hubUrl)
        private set
    var token by mutableStateOf(saved.token)
        private set
    var cloudUrl by mutableStateOf(saved.cloudUrl)
        private set
    var cloudToken by mutableStateOf(saved.cloudToken)
        private set

    private val form = MutableStateFlow(Form(room = saved.room, target = saved.target, homeId = saved.homeId))
    private val test = MutableStateFlow(QuestionTest())
    private val signIn = MutableStateFlow(SignIn())

    val state: StateFlow<ListenerUiState> = combine(form, test, control.state, signIn, ::toUiState)
        .stateIn(
            viewModelScope,
            SharingStarted.Eagerly,
            toUiState(form.value, test.value, control.state.value, signIn.value),
        )

    init {
        viewModelScope.launch {
            account.email.collect { email ->
                signIn.update { it.copy(email = email, homes = emptyList()) }
                if (email != null) loadHomes(email)
            }
        }
    }

    // The hub learns the room, address and token once, when the phone connects, and phone-only
    // mode its home, so none of them can change while listening.
    fun selectRoom(room: Room) {
        if (state.value.listening) return
        form.update { it.copy(room = room) }
        saveEdit()
    }

    fun selectTarget(target: SoundTarget) {
        if (state.value.listening) return
        form.update { it.copy(target = target) }
        saveEdit()
    }

    fun editHubUrl(text: String) {
        if (state.value.listening) return
        hubUrl = text
        saveEdit()
    }

    fun editToken(text: String) {
        if (state.value.listening) return
        token = text
        saveEdit()
    }

    fun editCloudUrl(text: String) {
        if (state.value.listening) return
        cloudUrl = text
        saveEdit()
    }

    fun editCloudToken(text: String) {
        if (state.value.listening) return
        cloudToken = text
        saveEdit()
    }

    /** The screen shows Google's account picker; the buttons wait. */
    fun signInStarted() {
        signIn.update { it.copy(busy = true, problem = null) }
    }

    /** What the account picker gave. */
    fun accountPicked(picked: PickedAccount) {
        when (picked) {
            PickedAccount.Cancelled -> signIn.update { it.copy(busy = false) }
            is PickedAccount.Failed -> signIn.update { it.copy(busy = false, problem = "Sign-in did not work: ${picked.reason}") }
            is PickedAccount.Token -> viewModelScope.launch {
                try {
                    account.signIn(picked.idToken) // the email flow then reads the homes
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    signIn.update { it.copy(busy = false, problem = "Firebase did not accept the sign-in: ${e.message}") }
                }
            }
        }
    }

    fun signOut() {
        if (state.value.listening) return
        form.update { it.copy(homeId = "") }
        saveEdit()
        viewModelScope.launch { account.signOut() }
    }

    fun chooseHome(homeId: String) {
        if (state.value.listening) return
        form.update { it.copy(homeId = homeId) }
        saveEdit()
    }

    /**
     * Checks the settings before Android is asked for the microphone. On false the status says
     * what is missing.
     */
    fun readyToStart(): Boolean {
        if (state.value.listening) return false
        val problem = if (form.value.target == SoundTarget.LOCAL && signIn.value.email == null) {
            SIGN_IN_FIRST
        } else {
            currentSettings().problem()
        }
        form.update { it.copy(notice = problem?.let { "$NOT_LISTENING: $it" }) }
        return problem == null
    }

    /** Call once the microphone permission is granted. */
    fun start() {
        if (state.value.listening) return
        form.update { it.copy(notice = null) }
        control.start()
    }

    fun stop() = control.stop()

    fun togglePause() {
        if (state.value.listening) control.setPaused(!state.value.paused)
    }

    fun micPermissionDenied() {
        form.update { it.copy(notice = MIC_PERMISSION_DENIED) }
    }

    fun selectTestLanguage(language: QuestionLanguage) {
        if (test.value.running) return
        test.update { it.copy(language = language, result = null) }
    }

    /** Speaks the question in the chosen language, so a missing voice shows up before the demo. */
    fun testQuestion() {
        if (test.value.running) return
        val language = test.value.language
        test.update { it.copy(running = true, result = null) }
        viewModelScope.launch {
            val result = control.testQuestion(language)
            test.update { it.copy(running = false, result = result) }
        }
    }

    private fun currentSettings() = ListenerSettings(
        hubUrl = hubUrl,
        token = token,
        room = form.value.room,
        target = form.value.target,
        cloudUrl = cloudUrl,
        cloudToken = cloudToken,
        homeId = form.value.homeId,
    )

    /** Saves at once, and clears an old message such as "enter the token". */
    private fun saveEdit() {
        settings.save(currentSettings())
        form.update { it.copy(notice = null) }
    }

    /**
     * Reads the homes this account may see. The one chosen before stays chosen; with only one,
     * it is chosen by itself; a home the account was taken out of is forgotten.
     */
    private suspend fun loadHomes(email: String) {
        signIn.update { it.copy(busy = true, problem = null) }
        val homes = try {
            account.homes(email)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            signIn.update { it.copy(busy = false, problem = "The homes could not be read: ${e.message}") }
            return
        }
        val chosen = form.value.homeId
        val keep = when {
            homes.any { it.id == chosen } -> chosen
            homes.size == 1 -> homes.single().id
            else -> ""
        }
        if (keep != chosen && !state.value.listening) {
            form.update { it.copy(homeId = keep) }
            saveEdit()
        }
        signIn.update {
            it.copy(
                homes = homes,
                busy = false,
                problem = if (homes.isEmpty()) "$email is not in any home's memberEmails; ask the family to add it" else null,
            )
        }
    }

    private fun toUiState(form: Form, test: QuestionTest, service: ServiceState, signIn: SignIn): ListenerUiState {
        val screen = ListenerUiState(
            room = form.room,
            target = form.target,
            account = AccountUi(signIn.email, signIn.homes, form.homeId, signIn.busy, signIn.problem),
            testLanguage = test.language,
            testing = test.running,
            testStatus = testStatus(test),
        )
        return when (service) {
            is ServiceState.Stopped -> screen.copy(
                status = form.notice ?: service.problem?.let { "$NOT_LISTENING: $it" } ?: NOT_LISTENING,
            )
            is ServiceState.Running -> {
                val phone = service.phoneOnly
                val phoneProblem = phone?.last?.problem != null || phone?.heartbeatProblem != null
                screen.copy(
                    room = service.room,
                    target = service.target,
                    listening = true,
                    paused = service.mic is MicState.Paused,
                    status = micStatus(service.mic),
                    micLevels = (service.mic as? MicState.Recording)?.levels,
                    hubStatus = service.hub?.let { hubStatus(service.target, it) + waitingText(service.lightsWaiting) }
                        .orEmpty(),
                    phoneStatus = phone?.let { phoneStatus(it, signIn.homes) }.orEmpty(),
                    heardStatus = phone?.let(::heardStatus).orEmpty(),
                    alertStatus = phone?.last?.let { alertStatus(it, service.room) }.orEmpty(),
                    phoneProblem = phoneProblem,
                    trouble = trouble(service, phoneProblem),
                    lightStatus = service.light?.let(::lightStatus).orEmpty(),
                    questionStatus = service.question?.let(::questionStatus).orEmpty(),
                )
            }
        }
    }

    private fun alertStatus(last: LastAlert, room: Room): String {
        val alarm = last.alarm
        val what = "${alarmName(alarm.kind)} in the ${room.label.lowercase()} at ${clockTime(alarm.atMs, zone)}"
        return when {
            last.problem != null -> "Last alert: $what, refused by Firestore: ${last.problem}"
            last.sent -> "Last alert: $what, saved in Firestore"
            else -> "Last alert: $what, not in Firestore yet"
        }
    }

    private fun questionStatus(question: QuestionState): String = when (question) {
        QuestionState.Playing -> "Check-in question: playing…"
        is QuestionState.Finished -> when (val result = question.result) {
            is AskResult.Played -> "Check-in question: played at ${clockTime(result.endedMs, zone)}"
            is AskResult.NotPlayed -> "Check-in question: not played, ${notPlayedText(result.reason)}"
        }
    }
}

/** What the person chose on this screen, apart from the text fields and the test. */
private data class Form(
    val room: Room,
    val target: SoundTarget = SoundTarget.HUB,
    val homeId: String = "",
    /** A message for the person, such as a missing setting or a refused permission. */
    val notice: String? = null,
)

/** Phone-only mode's account, apart from the chosen home (which is a setting). */
private data class SignIn(
    val email: String? = null,
    val homes: List<HomeChoice> = emptyList(),
    val busy: Boolean = false,
    val problem: String? = null,
)

/** The Test button: its language, whether it is playing, and how the last test went. */
private data class QuestionTest(
    val language: QuestionLanguage = QuestionLanguage.ITALIAN,
    val running: Boolean = false,
    val result: AskResult? = null,
)

private fun testStatus(test: QuestionTest): String {
    val name = "Test (${test.language.label})"
    return when (val result = test.result) {
        null -> if (test.running) "$name: playing…" else ""
        is AskResult.Played -> "$name: played, ${tenthsOfSeconds(result.endedMs - result.startedMs)}"
        is AskResult.NotPlayed -> "$name: not played, ${notPlayedText(result.reason)}"
    }
}

/** What a [NotPlayedReason] means, for the person holding the phone. */
internal fun notPlayedText(reason: String): String = when (reason) {
    NotPlayedReason.NO_AUDIO_OUTPUT -> "the alarm volume is at zero, or Do Not Disturb is on total silence"
    NotPlayedReason.NO_TEXT_TO_SPEECH -> "this phone has no text-to-speech"
    NotPlayedReason.NO_VOICE_FOR_LANGUAGE -> "this phone has no voice for this language"
    NotPlayedReason.TEXT_TO_SPEECH_FAILED -> "text-to-speech did not work"
    NotPlayedReason.PLAYBACK_FAILED -> "the phone could not play the sound"
    NotPlayedReason.TIMEOUT -> "it did not finish within 20 s"
    NotPlayedReason.BUSY -> "another question was still playing"
    else -> reason
}

/** "14:02:31", the same clock time the hub prints for the check. */
internal fun clockTime(epochMs: Long, zone: ZoneId): String =
    CLOCK_TIME.format(Instant.ofEpochMilli(epochMs).atZone(zone))

/** "1.8 s". Not String.format: in Italian that would print "1,8". */
internal fun tenthsOfSeconds(ms: Long): String {
    val tenths = ms.coerceAtLeast(0) / 100
    return "${tenths / 10}.${tenths % 10} s"
}

private val CLOCK_TIME = DateTimeFormatter.ofPattern("HH:mm:ss")

// The level is drawn under this line (MicLevelChart), so the line no longer gives it as a number.
private fun micStatus(mic: MicState): String = when (mic) {
    is MicState.Recording -> "Listening · ${formatDuration(mic.secondsRecorded)} recorded"
    MicState.Paused -> "Paused: the microphone and the light sensor are off"
    is MicState.Problem -> "Microphone problem: ${mic.message}. Trying again…"
}

/** A first connection is not a failure yet; a link waiting to retry is. */
private fun trouble(service: ServiceState.Running, phoneProblem: Boolean): String? = when {
    service.mic is MicState.Problem -> "Mic problem"
    service.hub is LinkState.Waiting -> "${service.target.label} offline"
    phoneProblem -> "Not sending"
    else -> null
}

private fun lightStatus(light: LightStatus): String = when (light) {
    LightStatus.Waiting -> "Light: waiting for the sensor…"
    LightStatus.NoSensor -> "Light: this phone has no light sensor"
    is LightStatus.Reading -> "Light: ${light.state.wire} · ${light.lux} lux"
}

/** "Hub: …", or "Cloud: …" when the phone streams to the hub's Cloud Run copy. */
private fun hubStatus(target: SoundTarget, hub: LinkState): String {
    val name = target.label
    return when (hub) {
        LinkState.Connecting -> "$name: connecting…"
        is LinkState.Connected -> {
            val hubName = hub.hubId.ifBlank { "the hub" }
            "$name: connected to $hubName · ${formatDuration(hub.secondsSent)} sent"
        }
        is LinkState.Waiting -> "$name: ${hub.reason}. Trying again in ${hub.retryInSeconds} s"
    }
}

/** "Phone only: alerts go to Maria's home · 2 saved · 1 not in Firestore yet". */
private fun phoneStatus(phone: PhoneOnlyState, homes: List<HomeChoice>): String {
    if (!phone.ready) return "Phone only: loading the sound model…"
    val home = homes.firstOrNull { it.id == phone.homeId }?.name ?: phone.homeId
    val counts = buildList {
        add(if (phone.sent == 1) "1 alert saved" else "${phone.sent} alerts saved")
        if (phone.waiting > 0) add("${phone.waiting} not in Firestore yet")
    }.joinToString(" · ")
    val heartbeat = phone.heartbeatProblem?.let { " · heartbeat refused: $it" }.orEmpty()
    return "Phone only: alerts go to $home's home · $counts$heartbeat"
}

/** "Hearing: water (Water tap, faucet, 64 %)", so a test sound can be checked by eye. */
private fun heardStatus(phone: PhoneOnlyState): String {
    if (!phone.ready) return ""
    val heard = phone.heard ?: return "Hearing: nothing it listens for"
    return "Hearing: ${heard.category.replace('_', ' ')} (${heard.label}, ${(heard.score * 100).roundToInt()} %)"
}

/** The alert kinds as the screen names them. */
private fun alarmName(kind: String): String = when (kind) {
    "scream" -> "Screaming"
    "distress" -> "Crying or moaning"
    "thud" -> "Thud, then no movement"
    "glass" -> "Glass breaking"
    "smoke_alarm" -> "Smoke alarm"
    else -> kind
}

/** Light changes saved on the phone until the hub can be reached (A5); nothing when none wait. */
private fun waitingText(lightsWaiting: Int): String = when {
    lightsWaiting <= 0 -> ""
    lightsWaiting == 1 -> " · 1 light change waiting"
    else -> " · $lightsWaiting light changes waiting"
}

/** "42 s", "3 min 5 s", "1 h 2 min": readable during the one-hour screen-off test (M2). */
internal fun formatDuration(totalSeconds: Long): String {
    val hours = totalSeconds / 3600
    val minutes = totalSeconds % 3600 / 60
    val seconds = totalSeconds % 60
    return when {
        hours > 0 -> "$hours h $minutes min"
        minutes > 0 -> "$minutes min $seconds s"
        else -> "$seconds s"
    }
}

internal const val NOT_LISTENING = "Not listening"
internal const val SIGN_IN_FIRST = "sign in with Google first: phone-only mode writes alerts as a family member"
internal const val MIC_PERMISSION_DENIED =
    "Not listening: the microphone permission is needed. " +
        "Allow it in Settings → Apps → Nonna Listener → Permissions."
