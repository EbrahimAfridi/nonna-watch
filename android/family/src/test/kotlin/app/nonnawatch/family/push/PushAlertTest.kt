package app.nonnawatch.family.push

import app.nonnawatch.family.data.Contact
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The push message exactly as android/README.md, "The push message", describes it. */
class PushAlertTest {

    @Test
    fun theReadmesExampleIsRead() {
        val push = PushAlert.from(
            mapOf(
                "homeId" to "maria",
                "alertId" to "help_word_bathroom_1795698192400",
                "type" to "help_word",
                "severity" to "alert",
                "room" to "bathroom",
                "message" to "Maria may need help. Heard 'aiuto' in the bathroom at 14:03.",
                "timeMs" to "1795698192400",
            ),
        )

        assertEquals(
            PushAlert(
                homeId = "maria",
                alertId = "help_word_bathroom_1795698192400",
                type = "help_word",
                severity = "alert",
                room = "bathroom",
                message = "Maria may need help. Heard 'aiuto' in the bathroom at 14:03.",
                timeMs = 1_795_698_192_400L,
            ),
            push,
        )
        assertEquals("Help word heard · Bathroom", push?.title)
        assertEquals(true, push?.urgent)
    }

    @Test
    fun withoutAHomeOrAnAlertItIsNotOurs() {
        assertNull(PushAlert.from(mapOf("alertId" to "a")))
        assertNull(PushAlert.from(mapOf("homeId" to "maria", "alertId" to " ")))
        assertNull(PushAlert.from(emptyMap()))
    }

    @Test
    fun onlyTheTwoIdsAreNeeded() {
        val push = PushAlert.from(mapOf("homeId" to "maria", "alertId" to "hub_offline_hub_1", "type" to "hub_offline", "timeMs" to "soon"))

        assertEquals("Hub offline", push?.title) // no room
        assertEquals("Hub offline", push?.text) // no message: the title
        assertEquals(true, push?.urgent) // no severity: urgent, to be safe
        assertNull(push?.timeMs)
    }

    @Test
    fun aNoticeIsGentle() {
        val push = PushAlert.from(mapOf("homeId" to "maria", "alertId" to "w", "type" to "water_running", "severity" to "notice"))
        assertEquals(false, push?.urgent)
    }

    @Test
    fun theCallButtonsComeFromTheContacts() {
        val contacts = listOf(
            Contact("Luca", "+39 000 000 0000", "son"),
            Contact("Rosa", "+39 000 000-0001", "Neighbour "),
            Contact("Maria", "06 1234 5678", "self"),
        )

        assertEquals(
            listOf(
                CallButton("Call Maria", "0612345678"),
                CallButton("Call Rosa", "+390000000001"),
                CallButton("Call 112", "112"),
            ),
            callButtons(homeName = "Maria", contacts = contacts),
        )
    }

    @Test
    fun aMissingContactIsLeftOutAnd112IsAlwaysThere() {
        assertEquals(listOf(CallButton("Call 112", "112")), callButtons("Maria", emptyList()))
        assertEquals(
            listOf(CallButton("Call neighbour", "0123"), CallButton("Call 112", "112")),
            callButtons("Maria", listOf(Contact("", "0123", "neighbor"), Contact("Maria", "unknown", "self"))),
        )
    }

    @Test
    fun numbersAreCleanedForTheDialer() {
        assertEquals("+390000000000", dialNumber(" +39 (000) 000-0000 "))
        assertEquals("112", dialNumber("112"))
        assertEquals("", dialNumber("ask Luca"))
    }
}
