package app.nonnawatch.family

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.nonnawatch.family.data.Alert
import app.nonnawatch.family.data.DataProblem
import app.nonnawatch.family.data.Home
import app.nonnawatch.family.data.TimelineEvent
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelTest {
    private val rome: ZoneId = ZoneId.of("Europe/Rome")
    private val repository = FakeRepository()

    /** 14:30 in Rome on 29 November 2026, plus however long the test has waited. */
    private val start = romeTime(2026, 11, 29, 14, 30)

    private fun romeTime(year: Int, month: Int, day: Int, hour: Int, minute: Int) =
        ZonedDateTime.of(year, month, day, hour, minute, 0, 0, rome).toInstant().toEpochMilli()

    private fun home(timezone: String = "Europe/Rome") =
        Home("maria", "Maria", timezone, listOf("it"), mapOf("it" to listOf("aiuto")), emptyList())

    private fun event(id: String, startMs: Long, seconds: Long = 120, room: String = "kitchen", sound: String = "Water tap, faucet") =
        TimelineEvent(id, room, sound, category = "water", startMs = startMs, endMs = startMs + seconds * 1_000)

    /** The ViewModel, with the phone in London (UTC) so the home's own zone visibly wins. */
    private fun TestScope.viewModel(email: String = "luca@example.com"): HomeViewModel {
        val viewModel = HomeViewModel(
            "maria",
            repository,
            clock = { start + testScheduler.currentTime },
            phoneZone = ZoneOffset.UTC,
            email = email,
        )
        // The screen collects the state; the lists only load while someone looks.
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }
        return viewModel
    }

    @Before
    fun useTestMainThread() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun restoreMainThread() {
        Dispatchers.resetMain()
    }

    @Test
    fun todaysSoundsAreNewestFirstInTheHomesTime() = runTest {
        repository.homeDoc.emit(home())
        repository.events.value = listOf(
            event("a", romeTime(2026, 11, 29, 8, 12)),
            event("b", romeTime(2026, 11, 29, 13, 0), seconds = 12, room = "bathroom", sound = "Toilet flush"),
        )

        val viewModel = viewModel()
        runCurrent()

        assertEquals(listOf(romeTime(2026, 11, 29, 0, 0)), repository.eventsAskedSince) // Rome's midnight
        assertEquals(
            Section.Ready(
                listOf(
                    EventRow("b", "Toilet flush", "Bathroom · 13:00 · 12 s"),
                    EventRow("a", "Water tap, faucet", "Kitchen · 08:12 · 2 min"),
                ),
            ),
            viewModel.state.value.today,
        )
    }

    @Test
    fun aNewSoundAppearsOnTopAtOnce() = runTest {
        repository.homeDoc.emit(home())
        val viewModel = viewModel()
        runCurrent()
        assertEquals(Section.Ready(emptyList<EventRow>()), viewModel.state.value.today)

        repository.events.value = listOf(event("new", romeTime(2026, 11, 29, 14, 29)))
        runCurrent()

        assertEquals(listOf("new"), (viewModel.state.value.today as Section.Ready).items.map { it.id })
    }

    @Test
    fun atTheHomesMidnightTheTimelineStartsOver() = runTest {
        repository.homeDoc.emit(home())
        repository.events.value = listOf(event("this-morning", romeTime(2026, 11, 29, 10, 0)))
        val viewModel = viewModel()
        runCurrent()
        assertEquals(1, (viewModel.state.value.today as Section.Ready).items.size)

        advanceTimeBy(romeTime(2026, 11, 30, 0, 0) - start) // to midnight in Rome
        runCurrent()

        assertEquals(romeTime(2026, 11, 30, 0, 0), repository.eventsAskedSince.last())
        assertEquals(Section.Ready(emptyList<EventRow>()), viewModel.state.value.today)
    }

    @Test
    fun aHomeWithoutATimeZoneUsesThePhones() = runTest {
        repository.homeDoc.emit(home(timezone = ""))
        viewModel()
        runCurrent()

        val utcMidnight = ZonedDateTime.of(2026, 11, 29, 0, 0, 0, 0, ZoneOffset.UTC).toInstant().toEpochMilli()
        assertEquals(listOf(utcMidnight), repository.eventsAskedSince)
    }

    @Test
    fun alertsSayWhatHappenedWhereAndWhatWasDone() = runTest {
        repository.homeDoc.emit(home())
        repository.alerts.value = listOf(
            Alert(
                id = "thud_bathroom_1",
                type = "thud",
                severity = "alert",
                room = "bathroom",
                timeMs = romeTime(2026, 11, 29, 14, 3),
                message = "Maria may have fallen in the bathroom at 14:03.",
                status = "seen",
                answeredBy = "luca@example.com",
                voiceCheck = "no_answer",
                followUp = null,
            ),
            Alert(
                id = "water_running_kitchen_1",
                type = "water_running",
                severity = "notice",
                room = "kitchen",
                timeMs = romeTime(2026, 11, 28, 9, 40),
                message = "The kitchen tap has been running for 20 minutes.",
                status = "sent",
                answeredBy = null,
                voiceCheck = null,
                followUp = null,
            ),
        )

        val viewModel = viewModel()
        runCurrent()

        assertEquals(
            Section.Ready(
                listOf(
                    AlertRow(
                        id = "thud_bathroom_1",
                        title = "Thud, maybe a fall",
                        detail = "Bathroom · Today 14:03",
                        message = "Maria may have fallen in the bathroom at 14:03.",
                        status = "Seen by luca@example.com",
                        voiceCheck = "Voice check: no answer",
                        followUp = null,
                        urgent = true,
                        canMarkSeen = false, // seen already
                        canResolve = true,
                    ),
                    AlertRow(
                        id = "water_running_kitchen_1",
                        title = "Water left running",
                        detail = "Kitchen · Yesterday 09:40",
                        message = "The kitchen tap has been running for 20 minutes.",
                        status = "New",
                        voiceCheck = null,
                        followUp = null,
                        urgent = false,
                        canMarkSeen = true,
                        canResolve = true,
                    ),
                ),
            ),
            viewModel.state.value.alerts,
        )
    }

    @Test
    fun aProblemIsShownInsteadOfTheList() = runTest {
        repository.homeDoc.emit(home())
        repository.eventsProblem = DataProblem("Firestore refused: this account is not in the home's memberEmails")

        val viewModel = viewModel()
        runCurrent()

        assertEquals(
            Section.Failed("Firestore refused: this account is not in the home's memberEmails"),
            viewModel.state.value.today,
        )
        assertEquals(Section.Ready(emptyList<AlertRow>()), viewModel.state.value.alerts) // the rest still works
    }

    // ---- Seen and Resolved (A8) ----

    private fun alert(id: String, status: String) = Alert(
        id = id, type = "help_word", severity = "alert", room = "bathroom", timeMs = romeTime(2026, 11, 29, 14, 3),
        message = "Maria may need help.", status = status, answeredBy = null, voiceCheck = null, followUp = null,
    )

    @Test
    fun seenAndResolvedAreSignedWithTheEmailAndStartFromWhatIsShown() = runTest {
        repository.homeDoc.emit(home())
        repository.alerts.value = listOf(alert("a", "sent"), alert("b", "seen"))
        val viewModel = viewModel()
        runCurrent()

        viewModel.markSeen("a")
        viewModel.markResolved("b")
        runCurrent()

        assertEquals(
            listOf(listOf("a", "sent", "seen", "luca@example.com"), listOf("b", "seen", "resolved", "luca@example.com")),
            repository.marked,
        )
        assertEquals(emptySet<String>(), viewModel.state.value.marking)
    }

    @Test
    fun whileOneIsBeingMarkedItsButtonsWait() = runTest {
        repository.homeDoc.emit(home())
        repository.alerts.value = listOf(alert("a", "sent"))
        val gate = CompletableDeferred<Unit>()
        repository.saveGate = gate
        val viewModel = viewModel()
        runCurrent()

        viewModel.markSeen("a")
        runCurrent()
        assertEquals(setOf("a"), viewModel.state.value.marking)
        viewModel.markResolved("a") // a second tap meanwhile: ignored
        gate.complete(Unit)
        runCurrent()

        assertEquals(1, repository.marked.size)
        assertEquals(emptySet<String>(), viewModel.state.value.marking)
    }

    @Test
    fun aRefusedMarkSaysWhy() = runTest {
        repository.homeDoc.emit(home())
        repository.alerts.value = listOf(alert("a", "sent"))
        repository.markProblem = DataProblem("Firestore refused: this account is not in the home's memberEmails")
        val viewModel = viewModel()
        runCurrent()

        viewModel.markResolved("a")
        runCurrent()

        assertEquals(
            "Not marked resolved: Firestore refused: this account is not in the home's memberEmails",
            viewModel.state.value.alertProblem,
        )
        assertEquals(emptySet<String>(), viewModel.state.value.marking)
    }

    @Test
    fun someoneElseSigningInOnThisPhoneMarksAlertsAsThemselves() = runTest {
        repository.homeDoc.emit(home())
        repository.alerts.value = listOf(alert("a", "sent"))
        // The activity keeps its ViewModels through a sign-out; the screen asks for the home's by key.
        val store = ViewModelStore()
        fun homeFor(email: String): HomeViewModel =
            ViewModelProvider(store, viewModelFactory { initializer { viewModel(email) } })[
                HomeViewModel.key("maria", email), HomeViewModel::class,
            ]

        val lucas = homeFor("luca@example.com") // Luca signs out, then Giulia signs in
        val giulias = homeFor("giulia@example.com")
        runCurrent()
        giulias.markSeen("a")
        runCurrent()

        assertNotSame(lucas, giulias)
        assertEquals(listOf(listOf("a", "sent", "seen", "giulia@example.com")), repository.marked)
    }

    @Test
    fun aResolvedAlertHasNoButtons() {
        val row = alertRow(alert("a", "resolved"), nowMs = start, zone = rome)
        assertEquals(false, row.canMarkSeen)
        assertEquals(false, row.canResolve)
    }
}
