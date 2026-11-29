package app.nonnawatch.listener.local

import java.io.File
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

/** Phone-only mode's rules (A10): the hub's tests (test_rules.py), and where the phone differs. */
class PhoneRulesTest {

    private fun heard(vararg categories: String) = categories.map { Detection(it, 0.9f, it) }

    /** One list of detections per window, 0.5 s apart, as the windows overlap by half. */
    private fun PhoneRules.run(windows: List<List<Detection>>, startMs: Long = 0): List<Alarm> =
        windows.flatMapIndexed { index, detections -> onWindow(startMs + index * HOP_MS, detections) }

    private fun quiet(count: Int) = List(count) { emptyList<Detection>() }

    @Test
    fun aLongScreamAlertsOnce() {
        assertEquals(listOf(Alarm("scream", 0)), PhoneRules().run(List(10) { heard("scream") }))
    }

    @Test
    fun theSameKindAlertsOnceAMinute() {
        val rules = PhoneRules()
        val alarms = rules.run(listOf(heard("distress"))) +
            rules.run(listOf(heard("distress")), startMs = 30_000) +
            rules.run(listOf(heard("distress")), startMs = 60_000)

        assertEquals(listOf(0L, 60_000L), alarms.map { it.atMs })
    }

    @Test
    fun glassAndASmokeAlarmAlertAtOnceWithoutAQuestion() {
        // The hub asks "Are you okay?" before a glass alert; the phone cannot hear the answer.
        val alarms = PhoneRules().run(listOf(heard("glass", "smoke_alarm")), startMs = 2_000)

        assertEquals(listOf(Alarm("glass", 2_000), Alarm("smoke_alarm", 2_000)), alarms)
    }

    @Test
    fun aThudThenTenSecondsOfSilenceAlertsAtTheTimeOfTheThud() {
        assertEquals(listOf(Alarm("thud", 1_000)), PhoneRules().run(listOf(heard("thud")) + quiet(20), startMs = 1_000))
    }

    @Test
    fun aThudDoesNotAlertBeforeTenSecondsHavePassed() {
        assertEquals(emptyList<Alarm>(), PhoneRules().run(listOf(heard("thud")) + quiet(19)))
    }

    @Test
    fun footstepsAfterAThudCancelIt() {
        val windows = listOf(heard("thud")) + quiet(5) + listOf(heard("footsteps")) + quiet(30)

        assertEquals(emptyList<Alarm>(), PhoneRules().run(windows))
    }

    @Test
    fun aTvAfterAThudDoesNotCountAsMovement() {
        val alarms = PhoneRules().run(listOf(heard("thud")) + List(20) { heard("tv_music") })

        assertEquals(listOf("thud"), alarms.map { it.kind })
    }

    @Test
    fun afterAGapAThudIsForgotten() {
        val rules = PhoneRules()
        rules.run(listOf(heard("thud")))

        rules.restart() // paused: the phone did not hear whether anyone moved

        assertEquals(emptyList<Alarm>(), rules.run(quiet(30), startMs = 20_000))
    }

    @Test
    fun runningWaterAndOtherSoundsNeverAlert() {
        // Water notices and help words need the hub; the rules let a phone raise only five kinds.
        val alarms = PhoneRules().run(List(3_000) { heard("water", "speech", "door", "tv_music") })

        assertEquals(emptyList<Alarm>(), alarms)
    }

    @Test
    fun theMessageNamesTheRoomAndTheTimeAsTheHubDoes() {
        val rome = ZoneId.of("Europe/Rome")
        val at = ZonedDateTime.of(2026, 11, 29, 14, 3, 12, 0, rome).toInstant().toEpochMilli()

        assertEquals(
            "Nonna Watch: A heavy thud in the living room at 14:03:12, then 10 s without movement: possible fall.",
            Alarm("thud", at).message("living_room", rome),
        )
        assertEquals("Nonna Watch: Screaming heard in the kitchen at 14:03:12.", Alarm("scream", at).message("kitchen", rome))
    }

    /** "The same rules as the hub": its timings, sound lists and texts, read from rules.py. */
    @Test
    fun theRulesAreTheHubs() {
        val python = File("../../hub/nonna_hub/rules.py").readText()
        fun number(name: String) = Regex("""(?m)^$name = ([\d_]+)""").find(python)!!.groupValues[1].replace("_", "").toLong()
        fun words(name: String) =
            Regex(""""(\w+)"""").findAll(Regex("""(?m)^$name = [({]([^)}]*)""").find(python)!!.groupValues[1])
                .map { it.groupValues[1] }.toList()

        assertEquals(PhoneRules.THUD_SILENCE_MS, number("THUD_SILENCE_MS"))
        assertEquals(PhoneRules.COOLDOWN_MS, number("COOLDOWN_MS"))
        assertEquals(PhoneRules.INSTANT, words("INSTANT"))
        assertEquals(PhoneRules.SIGNS_OF_LIFE, words("SIGNS_OF_LIFE").toSet())
        for (kind in PHONE_ALERTS) {
            val text = Regex(""""$kind": "([^"]*)"""").find(python)!!.groupValues[1]
            val expected = "Nonna Watch: " + text.replace("{room}", "kitchen").replace("{time}", "00:00:00")
            assertEquals(expected, Alarm(kind, 0).message("kitchen", ZoneId.of("UTC")))
        }
    }

    private companion object {
        const val HOP_MS = 500L
    }
}
