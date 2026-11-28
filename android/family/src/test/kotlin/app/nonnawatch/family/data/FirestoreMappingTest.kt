package app.nonnawatch.family.data

import com.google.firebase.Timestamp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Documents shaped as docs/firestore-schema.md describes them, as the Firestore SDK hands them over. */
class FirestoreMappingTest {
    private val at = Timestamp(1_795_698_192L, 400_000_000) // 1_795_698_192_400 ms

    @Test
    fun aHomeIsRead() {
        val home = homeFrom(
            "maria",
            mapOf(
                "name" to "Maria",
                "timezone" to "Europe/Rome",
                "languages" to listOf("it", "en"),
                "helpWords" to mapOf("it" to listOf("aiuto", "aiutami"), "en" to listOf("help")),
                "familyContacts" to listOf(mapOf("name" to "Luca", "phone" to "+39 000 000 0000", "role" to "son")),
                "memberEmails" to listOf("luca@example.com"),
                "settings" to mapOf("minConfidence" to 0.3),
            ),
        )

        assertEquals(
            Home(
                id = "maria",
                name = "Maria",
                timezone = "Europe/Rome",
                languages = listOf("it", "en"),
                helpWords = mapOf("it" to listOf("aiuto", "aiutami"), "en" to listOf("help")),
                contacts = listOf(Contact("Luca", "+39 000 000 0000", "son")),
            ),
            home,
        )
    }

    @Test
    fun oddFieldsBecomeSafeDefaults() {
        val home = homeFrom("piero", mapOf("languages" to "it", "helpWords" to listOf("aiuto"), "familyContacts" to listOf("Luca")))

        assertEquals(Home("piero", "piero", "", emptyList(), emptyMap(), emptyList()), home)
    }

    @Test
    fun anEventIsRead() {
        val event = eventFrom(
            "listener-kitchen_1795698192400_water",
            mapOf(
                "room" to "kitchen",
                "deviceId" to "listener-kitchen",
                "sound" to "Water tap, faucet",
                "category" to "water",
                "confidence" to 0.91,
                "start" to at,
                "end" to Timestamp(1_795_698_312L, 400_000_000),
                "source" to "hub",
            ),
        )

        assertEquals(
            TimelineEvent(
                id = "listener-kitchen_1795698192400_water",
                room = "kitchen",
                sound = "Water tap, faucet",
                category = "water",
                startMs = 1_795_698_192_400L,
                endMs = 1_795_698_312_400L,
            ),
            event,
        )
    }

    @Test
    fun anEventWithoutAStartIsLeftOutAndAnEndBeforeTheStartIsTheStart() {
        assertNull(eventFrom("x", mapOf("room" to "kitchen")))
        assertEquals(
            1_795_698_192_400L,
            eventFrom("y", mapOf("start" to at, "end" to Timestamp(1_795_698_000L, 0)))?.endMs,
        )
    }

    @Test
    fun anAlertIsRead() {
        val alert = alertFrom(
            "help_word_bathroom_1795698192400",
            mapOf(
                "type" to "help_word",
                "severity" to "alert",
                "room" to "bathroom",
                "time" to at,
                "message" to "Maria may need help. Heard 'aiuto' in the bathroom at 14:03.",
                "status" to "sent",
                "answeredBy" to null,
                "voiceCheck" to mapOf("asked" to true, "result" to "pending"),
                "followUp" to null,
                "source" to "hub",
            ),
        )

        assertEquals(
            Alert(
                id = "help_word_bathroom_1795698192400",
                type = "help_word",
                severity = "alert",
                room = "bathroom",
                timeMs = 1_795_698_192_400L,
                message = "Maria may need help. Heard 'aiuto' in the bathroom at 14:03.",
                status = "sent",
                answeredBy = null,
                voiceCheck = "pending",
                followUp = null,
            ),
            alert,
        )
    }

    @Test
    fun anAlertWithoutAVoiceCheckOrStatus() {
        val alert = alertFrom("routine_missing_kitchen_2026-11-29", mapOf("type" to "routine_missing", "time" to at))
        assertNull(alert?.voiceCheck)
        assertEquals("sent", alert?.status)
    }

    @Test
    fun theSettingsUpdateHasOnlyTheThreeFieldsTheRulesAllow() {
        val update = settingsUpdate(
            SettingsChange(
                languages = listOf("it"),
                helpWords = mapOf("it" to listOf("aiuto")),
                contacts = listOf(Contact("Luca", "+39 000 000 0000", "son")),
            ),
        )

        assertEquals(
            mapOf(
                "languages" to listOf("it"),
                "helpWords" to mapOf("it" to listOf("aiuto")),
                "familyContacts" to listOf(mapOf("name" to "Luca", "phone" to "+39 000 000 0000", "role" to "son")),
            ),
            update,
        )
    }
}
