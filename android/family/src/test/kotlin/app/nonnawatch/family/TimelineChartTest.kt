package app.nonnawatch.family

import app.nonnawatch.family.data.TimelineEvent
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Where the Canvas chart (A9) puts each sound, and what it says about it. */
class TimelineChartTest {
    private val rome: ZoneId = ZoneId.of("Europe/Rome")

    private fun romeTime(year: Int, month: Int, day: Int, hour: Int, minute: Int) =
        ZonedDateTime.of(year, month, day, hour, minute, 0, 0, rome).toInstant().toEpochMilli()

    private fun today(hour: Int, minute: Int = 0) = romeTime(2026, 11, 29, hour, minute)

    private val midnight = today(0)

    private fun event(id: String, startMs: Long, endMs: Long, room: String = "kitchen", category: String = "water") =
        TimelineEvent(id, room, "A sound", category, startMs, endMs)

    @Test
    fun barsSitWhereTheSoundsWereInTheHomesDay() {
        val chart = dayChart(listOf(event("a", today(6), today(12))), midnight, rome, nowMs = today(18))

        assertEquals(listOf(ChartRow("Kitchen", listOf(ChartBar(0.25f, 0.5f, SoundKind.WATER)))), chart.rows)
        assertEquals(
            listOf(HourMark("00", 0f), HourMark("06", 0.25f), HourMark("12", 0.5f), HourMark("18", 0.75f), HourMark("24", 1f)),
            chart.hours,
        )
        assertEquals(0.75f, chart.now)
    }

    @Test
    fun roomsComeInTheHousesOrderAndUnknownOnesLast() {
        val events = listOf("garage", "bathroom", "kitchen", "attic").mapIndexed { i, room ->
            event("e$i", today(8 + i), today(8 + i, 5), room = room)
        }

        val labels = dayChart(events, midnight, rome, nowMs = today(14)).rows.map { it.label }

        assertEquals(listOf("Kitchen", "Bathroom", "attic", "garage"), labels)
    }

    @Test
    fun everyHubCategoryHasAKind() {
        val kinds = mapOf(
            SoundKind.SAFETY to listOf("scream", "distress", "thud", "glass", "smoke_alarm"),
            SoundKind.WATER to listOf("water", "toilet"),
            SoundKind.CHORES to listOf("cooking", "cleaning", "grooming"),
            SoundKind.PEOPLE to listOf("speech", "cough", "snoring", "footsteps"),
            SoundKind.DOORS to listOf("door", "doorbell", "phone", "alarm"),
            SoundKind.OTHER to listOf("tv_music", "", "a_new_category"),
        )
        for ((kind, categories) in kinds) {
            for (category in categories) assertEquals(category, kind, soundKind(category))
        }
    }

    @Test
    fun onTheDayTheClocksGoForwardTheHoursStillFit() {
        // 28 March 2027 in Rome has 23 hours: 02:00 jumps to 03:00.
        val shortDay = romeTime(2027, 3, 28, 0, 0)
        val chart = dayChart(
            listOf(event("a", romeTime(2027, 3, 28, 3, 0), romeTime(2027, 3, 28, 3, 0))),
            shortDay,
            rome,
            nowMs = romeTime(2027, 3, 28, 12, 0),
        )

        assertEquals(listOf(0f, 5f / 23, 11f / 23, 17f / 23, 1f), chart.hours.map { it.at }, 1e-6f)
        assertEquals(2f / 23, chart.rows.single().bars.single().start, 1e-6f) // 03:00 is 2 hours in
        assertEquals(11f / 23, chart.now!!, 1e-6f)
    }

    @Test
    fun aSoundPastMidnightStopsAtTheEdgeAndAnotherDayHasNoNowLine() {
        val chart = dayChart(
            listOf(event("late", today(23, 50), romeTime(2026, 11, 30, 0, 20))),
            midnight,
            rome,
            nowMs = romeTime(2026, 11, 30, 8, 0),
        )

        assertEquals(1f, chart.rows.single().bars.single().end)
        assertNull(chart.now)
    }

    @Test
    fun aShortSoundStillShowsAndStaysOnTheTrack() {
        val water = SoundKind.WATER
        assertEquals(250f to 500f, barEdges(ChartBar(0.25f, 0.5f, water), width = 1000f, minWidth = 4f))
        assertEquals(500f to 504f, barEdges(ChartBar(0.5f, 0.5f, water), width = 1000f, minWidth = 4f)) // a 2 s door
        assertEquals(996f to 1000f, barEdges(ChartBar(1f, 1f, water), width = 1000f, minWidth = 4f)) // at midnight
        assertEquals(0f to 3f, barEdges(ChartBar(0f, 0f, water), width = 3f, minWidth = 4f)) // a tiny screen
    }

    @Test
    fun theLegendAndTalkBackSayWhatIsThere() {
        val chart = dayChart(
            listOf(
                event("tap", today(8), today(8, 2)),
                event("thud", today(9), today(9), room = "bathroom", category = "thud"),
                event("sink", today(10), today(10, 1)),
            ),
            midnight,
            rome,
            nowMs = today(14),
        )

        assertEquals(listOf(SoundKind.SAFETY, SoundKind.WATER), chart.kinds)
        assertEquals("Chart of today's sounds by room: Kitchen 2 sounds, Bathroom 1 sound.", chart.description)
    }

    private fun assertEquals(expected: List<Float>, actual: List<Float>, delta: Float) {
        assertEquals(expected.size, actual.size)
        expected.zip(actual).forEach { (e, a) -> assertEquals(e, a, delta) }
    }
}
