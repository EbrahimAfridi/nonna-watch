package app.nonnawatch.family.data

import app.nonnawatch.family.FakeRepository
import app.nonnawatch.family.FakeTimelineDao
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** This phone's copy of today's timeline (A9): what is saved, when, and what the screen is told. */
@OptIn(ExperimentalCoroutinesApi::class)
class TodayTimelineTest {
    private val rome: ZoneId = ZoneId.of("Europe/Rome")
    private val repository = FakeRepository()
    private val cache = FakeTimelineDao()

    private fun romeTime(day: Int, hour: Int, minute: Int) =
        ZonedDateTime.of(2026, 11, day, hour, minute, 0, 0, rome).toInstant().toEpochMilli()

    /** 29 November 2026, in Rome. */
    private val midnight = romeTime(29, 0, 0)
    private val start = romeTime(29, 14, 30)

    private fun event(id: String, startMs: Long, room: String = "kitchen") =
        TimelineEvent(id, room, "Water tap, faucet", "water", startMs, startMs + 60_000)

    private val tap = event("tap", romeTime(29, 8, 12))
    private val flush = event("flush", romeTime(29, 13, 0), room = "bathroom")

    /** A copy of today saved on the phone at 14:02, as a run of the app before this one left it. */
    private fun savedCopy(vararg events: TimelineEvent) {
        cache.rows.value = events.map { cachedRow("maria", it) }
        cache.days.value = listOf(CachedDayRow("maria", midnight, savedAtMs = romeTime(29, 14, 2)))
    }

    /** Everything today's timeline says to the screen, while the test runs. */
    private fun TestScope.follow(): List<SavedDay?> {
        val timeline = TodayTimeline(repository, cache, clock = { start + testScheduler.currentTime })
        val seen = mutableListOf<SavedDay?>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            timeline.today("maria", midnight).collect { seen += it }
        }
        runCurrent()
        return seen
    }

    @Test
    fun anAnswerFromTheServerIsSavedOnThePhoneAndShown() = runTest {
        repository.events.value = listOf(tap)

        val seen = follow()

        assertEquals(SavedDay(midnight, listOf(tap), savedAtMs = start, Freshness.Live), seen.last())
        assertEquals(listOf(cachedRow("maria", tap)), cache.rows.value)
        assertEquals(listOf(CachedDayRow("maria", midnight, savedAtMs = start)), cache.days.value)

        repository.events.value = listOf(tap, flush) // a new sound
        assertEquals(listOf(tap, flush), seen.last()?.events)
    }

    @Test
    fun withoutInternetTodaysCopyShowsAtOnceThenSaysOffline() = runTest {
        savedCopy(tap)
        repository.fromServer.value = false // Firestore answers only from its own copy

        val seen = follow()
        assertEquals(SavedDay(midnight, listOf(tap), romeTime(29, 14, 2), Freshness.Starting), seen.last())

        advanceTimeBy(TodayTimeline.STARTING_MS)
        runCurrent()

        assertEquals(SavedDay(midnight, listOf(tap), romeTime(29, 14, 2), Freshness.Offline), seen.last())
        // Firestore's own copy (empty here) never replaces ours: only the server's answers do.
        assertEquals(listOf(cachedRow("maria", tap)), cache.rows.value)
    }

    @Test
    fun withNothingSavedItWaitsAFewSecondsThenSaysOffline() = runTest {
        repository.fromServer.value = null // no answer at all

        val seen = follow()
        assertEquals(listOf<SavedDay?>(null), seen) // the screen says "Loading"

        advanceTimeBy(TodayTimeline.STARTING_MS)
        runCurrent()

        assertEquals(SavedDay(midnight, emptyList(), savedAtMs = null, Freshness.Offline), seen.last())
    }

    @Test
    fun losingTheServerSaysOfflineAndTheCopyWasCurrentUntilThen() = runTest {
        repository.events.value = listOf(tap)
        val seen = follow()

        advanceTimeBy(10 * 60_000L) // ten quiet minutes, still live
        runCurrent()
        repository.fromServer.value = false

        assertEquals(SavedDay(midnight, listOf(tap), start + 10 * 60_000L, Freshness.Offline), seen.last())

        repository.fromServer.value = true // back online
        assertEquals(Freshness.Live, seen.last()?.freshness)
    }

    @Test
    fun yesterdaysCopyIsNotTodaysAndTheServerReplacesIt() = runTest {
        val yesterday = romeTime(28, 0, 0)
        cache.rows.value = listOf(cachedRow("maria", event("late", romeTime(28, 22, 40))))
        cache.days.value = listOf(CachedDayRow("maria", yesterday, savedAtMs = romeTime(28, 23, 50)))
        repository.fromServer.value = null

        val seen = follow()
        advanceTimeBy(TodayTimeline.STARTING_MS)
        runCurrent()
        assertEquals(SavedDay(midnight, emptyList(), savedAtMs = null, Freshness.Offline), seen.last())

        repository.fromServer.value = true // the server answers: nothing yet today
        assertEquals(emptyList<CachedEventRow>(), cache.rows.value)
        assertEquals(
            listOf(CachedDayRow("maria", midnight, savedAtMs = start + TodayTimeline.STARTING_MS)),
            cache.days.value,
        )
    }

    @Test
    fun theCopyFollowsFirestoreExactlyAndLeavesOtherHomesAlone() = runTest {
        val pieros = cachedRow("piero", event("piero-tap", romeTime(29, 9, 0)))
        cache.rows.value = listOf(pieros)
        repository.events.value = listOf(tap, flush)
        follow()

        repository.events.value = listOf(tap) // the flush was deleted in Firestore

        assertEquals(setOf(pieros, cachedRow("maria", tap)), cache.rows.value.toSet())
    }

    @Test
    fun aRefusalKeepsTheCopyAndSaysWhy() = runTest {
        savedCopy(tap)
        repository.eventsProblem = DataProblem("Firestore refused: this account is not in the home's memberEmails")

        val seen = follow()

        assertEquals(
            SavedDay(
                midnight,
                listOf(tap),
                romeTime(29, 14, 2),
                Freshness.Stopped("Firestore refused: this account is not in the home's memberEmails"),
            ),
            seen.last(),
        )
    }

    @Test
    fun aPhoneThatCannotSaveTheCopySaysSo() = runTest {
        cache.broken = IllegalStateException("disk full")
        repository.events.value = listOf(tap)

        val seen = follow()

        assertEquals(Freshness.Stopped("this phone's copy could not be saved (disk full)"), seen.last()?.freshness)
    }

    @Test
    fun clearDeletesTheCopyOfEveryHome() = runTest {
        savedCopy(tap)
        cache.rows.value += cachedRow("piero", event("piero-tap", romeTime(29, 9, 0)))

        cache.clear()

        assertTrue(cache.rows.value.isEmpty())
        assertTrue(cache.days.value.isEmpty())
    }
}
