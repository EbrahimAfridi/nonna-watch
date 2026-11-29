package app.nonnawatch.listener.local

import org.junit.Assert.assertEquals
import org.junit.Test

/** Phone-only mode's ears (A10): seconds of audio in, alerts with their times out. */
class PhoneDetectorTest {
    private var now = 50_000L
    private val clock = { now }

    /** Seconds of audio heard from [firstMs] on, one after the other, and what came of them. */
    private fun PhoneDetector.hearSeconds(count: Int, firstMs: Long = 10_000): List<Heard> =
        (0 until count).map { hear(quietSecond(firstMs + it * 1_000L)) }

    @Test
    fun windowsAreTimedAsTheHubTimesThem() {
        // Window 0 starts with the first second; window 1 half a second later, in the second one.
        val model = FakeSoundModel { window -> if (window == 1) mapOf("Screaming" to 0.9f) else emptyMap() }
        val heard = PhoneDetector(model, clock).hearSeconds(2)

        assertEquals(3, model.windows) // after two seconds: 0 at 0 s, 1 at 0.5 s, 2 at 1 s
        assertEquals(listOf(Alarm("scream", atMs = 10_500, detectedMs = 50_000)), heard.flatMap { it.alarms })
    }

    @Test
    fun eachSecondReportsWhatItsWindowsHeard() {
        val model = FakeSoundModel { mapOf("Water tap, faucet" to 0.64f) }
        val heard = PhoneDetector(model, clock).hearSeconds(1).single()

        assertEquals(listOf(Detection("water", 0.64f, "Water tap, faucet")), heard.detections)
        assertEquals(emptyList<Alarm>(), heard.alarms)
    }

    @Test
    fun aThudThenSilenceAlertsWithTheThudsTime() {
        val model = FakeSoundModel { window -> if (window == 0) mapOf("Thump, thud" to 0.5f) else emptyMap() }
        val detector = PhoneDetector(model, clock)

        val early = detector.hearSeconds(10).flatMap { it.alarms }
        now = 61_000
        val later = detector.hearSeconds(2, firstMs = 20_000).flatMap { it.alarms }

        assertEquals(emptyList<Alarm>(), early)
        assertEquals(listOf(Alarm("thud", atMs = 10_000, detectedMs = 61_000)), later)
    }

    @Test
    fun aGapInTheAudioStartsTheWindowsAfreshAndForgetsAThud() {
        val model = FakeSoundModel { window -> if (window == 0) mapOf("Thump, thud" to 0.5f) else emptyMap() }
        val detector = PhoneDetector(model, clock)
        detector.hearSeconds(2) // windows 0, 1 and 2; window 0 heard the thud

        // Paused for a minute: the next second does not join the half second left over before.
        val afterPause = detector.hearSeconds(20, firstMs = 72_000)

        // Then one window for the first new second, as at the very start, and two a second after.
        assertEquals(3 + 1 + 2 * 19, model.windows)
        assertEquals(emptyList<Alarm>(), afterPause.flatMap { it.alarms })
    }
}
