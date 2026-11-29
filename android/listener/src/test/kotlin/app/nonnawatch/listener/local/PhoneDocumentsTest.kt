package app.nonnawatch.listener.local

import app.nonnawatch.core.Room
import com.google.firebase.Timestamp
import java.io.File
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What phone-only mode writes to Firestore (A10), checked against the security rules themselves
 * (cloud/firestore.rules): a field the rules do not allow would make Firestore refuse the alert.
 */
class PhoneDocumentsTest {
    private val rules = File("../../cloud/firestore.rules").readText()
    private val rome = ZoneId.of("Europe/Rome")
    private val heardAt = ZonedDateTime.of(2026, 11, 29, 14, 3, 12, 400_000_000, rome).toInstant().toEpochMilli()

    /**
     * The body of a function in the rules, such as validPhoneAlert, found by its name whatever its
     * parameters, so a new parameter does not lose it. Fails clearly if there is no such function.
     */
    private fun rule(name: String): String {
        val start = checkNotNull(Regex("""function $name\([^)]*\)\s*\{""").find(rules)) {
            "cloud/firestore.rules has no function $name"
        }
        return rules.substring(start.range.last + 1).substringBefore("}")
    }

    /** The quoted names in the first `[...]` after [before] in [body]. */
    private fun names(body: String, before: String) =
        Regex("""'(\w+)'""").findAll(body.substringAfter(before).substringBefore("]")).map { it.groupValues[1] }.toList()

    @Test
    fun thePhoneRaisesExactlyTheAlertsTheRulesAllowIt() {
        assertEquals(names(rule("validPhoneAlert"), "d.type in ["), PHONE_ALERTS)
    }

    @Test
    fun anAlertHasOnlyTheFieldsTheRulesAllow() {
        val alarm = Alarm("thud", atMs = heardAt, detectedMs = heardAt + 10_600)
        val document = alertDocument("bathroom", alarm, rome, sentMs = heardAt + 10_650)
        val body = rule("validPhoneAlert")

        assertTrue(document.keys.containsAll(names(body, "hasAll([")))
        assertTrue(names(body, "hasOnly([").containsAll(document.keys))
        assertEquals("phone", document["source"]) // d.source == 'phone'
        assertEquals("sent", document["status"]) // d.status == 'sent'
        assertTrue(document["severity"] in names(body, "d.severity in ["))
        assertEquals("thud", document["type"])
        assertEquals("bathroom", document["room"])
        assertEquals(Timestamp(1_795_957_392L, 400_000_000), document["time"])
        assertEquals(
            "Nonna Watch: A heavy thud in the bathroom at 14:03:12, then 10 s without movement: possible fall.",
            document["message"],
        )
        assertEquals(
            mapOf("capturedMs" to heardAt, "aiDoneMs" to heardAt + 10_600, "alertSentMs" to heardAt + 10_650),
            document["timings"],
        )
    }

    @Test
    fun alertIdsAreTheHubs() {
        assertEquals("glass_kitchen_1795698192400", alertId("kitchen", Alarm("glass", 1_795_698_192_400)))
        assertEquals("listener-living_room", deviceId("living_room"))
    }

    @Test
    fun aHeartbeatHasOnlyTheFieldsTheRulesAllow() {
        val body = rule("validListener")
        val document = heartbeatDocument("kitchen", heardAt, online = true, battery = 87)

        assertTrue(document.keys.containsAll(names(body, "hasAll([")))
        assertTrue(names(body, "hasOnly([").containsAll(document.keys))
        assertEquals(
            mapOf(
                "kind" to "listener",
                "room" to "kitchen",
                "lastHeartbeat" to Timestamp(1_795_957_392L, 400_000_000),
                "online" to true,
                "target" to "local",
                "battery" to 87,
            ),
            document,
        )
    }

    /**
     * B's rules: a heartbeat's room must be one of the five room ids, and its document must be
     * named listener-<room>, so a phone cannot overwrite another device's document.
     */
    @Test
    fun everyRoomsHeartbeatGoesWhereTheRulesExpectIt() {
        val body = rule("validListener")
        assertTrue("validListener no longer checks the room id", "isRoom(d.room)" in body)
        assertTrue("validListener no longer checks the document name", "deviceId == 'listener-' + d.room" in body)
        assertEquals(Room.entries.map { it.id }.toSet(), names(rule("isRoom"), "[").toSet())

        for (room in Room.entries) {
            val document = heartbeatDocument(room.id, heardAt, online = true, battery = 87)
            assertEquals(room.id, document["room"])
            assertEquals("listener-${document["room"]}", deviceId(room.id))
        }
    }

    @Test
    fun aBatteryThePhoneCannotReadIsLeftOut() {
        val document = heartbeatDocument("kitchen", heardAt, online = false, battery = null)

        assertFalse("battery" in document)
        assertEquals(false, document["online"])
    }
}
