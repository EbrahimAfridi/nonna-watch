package app.nonnawatch.family

import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class TextsTest {
    private val rome: ZoneId = ZoneId.of("Europe/Rome")

    private fun romeTime(month: Int, day: Int, hour: Int, minute: Int = 0) =
        ZonedDateTime.of(2026, month, day, hour, minute, 0, 0, rome).toInstant().toEpochMilli()

    @Test
    fun everyAlertTheHubAndTheCloudWriteHasAName() {
        // D32's whole vocabulary.
        val types = listOf(
            "help_word", "scream", "distress", "thud", "glass", "smoke_alarm", "water_running", "offline",
            "back_online", "routine_missing", "long_silence", "hub_offline",
        )
        types.forEach { type -> assertFalse("$type has no name", alertTitle(type).contains('_')) }
        assertEquals("Help word heard", alertTitle("help_word"))
        assertEquals("something new", alertTitle("something_new")) // never hidden
    }

    @Test
    fun voiceCheckResults() {
        assertNull(voiceCheckText(null))
        assertEquals("Voice check: answered that all is well", voiceCheckText("fine"))
        assertEquals("Voice check: asked for help", voiceCheckText("help"))
        assertEquals("Voice check: no answer", voiceCheckText("no_answer"))
        assertEquals("Voice check: the phone could not play the question", voiceCheckText("not_played"))
        assertEquals("Voice check: waiting for an answer…", voiceCheckText("pending"))
    }

    @Test
    fun statusSaysWhoActed() {
        assertEquals("New", statusText("sent", null))
        assertEquals("Seen by luca@example.com", statusText("seen", "luca@example.com"))
        assertEquals("Resolved", statusText("resolved", null))
    }

    @Test
    fun howLongASoundLasted() {
        assertEquals("under 1 s", lasted(400))
        assertEquals("12 s", lasted(12_900))
        assertEquals("2 min", lasted(150_000))
        assertEquals("1 h 5 min", lasted(3_900_000))
    }

    @Test
    fun theDayIsCountedInTheHomesZone() {
        val now = romeTime(11, 29, 0, 30) // just after midnight in Rome, still the 28th in London
        assertEquals("Today 00:10", dayAndTime(romeTime(11, 29, 0, 10), now, rome))
        assertEquals("Yesterday 23:50", dayAndTime(romeTime(11, 28, 23, 50), now, rome))
        assertEquals("26 Nov 08:12", dayAndTime(romeTime(11, 26, 8, 12), now, rome))
        // The same moment counted in London: 23:10 on the 28th, which is London's today.
        assertEquals("Today 23:10", dayAndTime(romeTime(11, 29, 0, 10), now, ZoneOffset.UTC))
    }

    @Test
    fun theDayTheClocksGoForwardIsTwentyThreeHoursLong() {
        // Italy moves to summer time on 29 March 2026.
        val noon = romeTime(3, 29, 12)
        assertEquals(romeTime(3, 29, 0), startOfDay(noon, rome))
        assertEquals(23 * 3_600_000L, nextDayStart(noon, rome) - startOfDay(noon, rome))
    }

    @Test
    fun anUnknownTimeZoneFallsBackToThePhones() {
        assertEquals(rome, zoneOf("Europe/Rome", ZoneOffset.UTC))
        assertEquals(ZoneOffset.UTC, zoneOf("", ZoneOffset.UTC))
        assertEquals(ZoneOffset.UTC, zoneOf("Mars/Olympus", ZoneOffset.UTC))
    }
}
