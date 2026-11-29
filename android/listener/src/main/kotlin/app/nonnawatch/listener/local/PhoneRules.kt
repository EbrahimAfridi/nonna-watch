package app.nonnawatch.listener.local

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * An alert raised by phone-only mode. [kind] is one of [PHONE_ALERTS]; [atMs] is when the sound
 * was heard (the start of its window); [detectedMs] is when the phone decided to alert.
 */
data class Alarm(val kind: String, val atMs: Long, val detectedMs: Long = 0) {
    /** "Nonna Watch: Screaming heard in the kitchen at 14:03:12.", as the hub words it. */
    fun message(room: String, zone: ZoneId): String {
        val time = CLOCK_TIME.format(Instant.ofEpochMilli(atMs).atZone(zone))
        val where = room.replace("_", " ")
        return "Nonna Watch: " + MESSAGES.getValue(kind).replace("{room}", where).replace("{time}", time)
    }
}

/**
 * The alerts YAMNet alone can detect: the hub's names (D26), and the only ones the security rules
 * let a phone create. No help words: phone-only mode has no Whisper (D4).
 */
val PHONE_ALERTS = listOf("scream", "distress", "thud", "glass", "smoke_alarm")

/**
 * One room's rules for phone-only mode (A10): detections per window in, alerts out.
 *
 * The same rules as the hub's `RoomRules` (hub/nonna_hub/rules.py) for the sounds YAMNet can hear:
 * - a scream, crying or moaning, breaking glass or a smoke alarm alerts at once;
 * - a thud alerts if 10 s pass without a sign of life (speech, steps, a door and so on);
 * - each kind alerts at most once a minute, however long the sound lasts.
 *
 * Unlike the hub, the phone never asks "Are you okay?" first: without Whisper it could not
 * understand the answer. So a thud or glass alerts without the question.
 */
class PhoneRules {
    private val lastAlertMs = mutableMapOf<String, Long>()
    private var thudMs: Long? = null // a thud still waiting to see whether anyone moves

    fun onWindow(windowMs: Long, detections: List<Detection>): List<Alarm> {
        val heard = detections.mapTo(mutableSetOf()) { it.category }
        val alarms = mutableListOf<Alarm>()
        for (kind in INSTANT) {
            if (kind in heard) alarms += alert(kind, windowMs)
        }
        return alarms + thud(windowMs, heard)
    }

    /**
     * After a gap in the audio (a pause, a microphone problem): a thud from before cannot be said
     * to be followed by 10 s without movement, because the phone was not listening.
     */
    fun restart() {
        thudMs = null
    }

    private fun thud(windowMs: Long, heard: Set<String>): List<Alarm> {
        val since = thudMs
        when {
            "thud" in heard -> thudMs = windowMs
            since == null -> Unit
            heard.any { it in SIGNS_OF_LIFE } -> thudMs = null
            windowMs - since >= THUD_SILENCE_MS -> {
                thudMs = null
                return alert("thud", since)
            }
        }
        return emptyList()
    }

    private fun alert(kind: String, atMs: Long): List<Alarm> {
        val last = lastAlertMs[kind]
        if (last != null && atMs - last < COOLDOWN_MS) return emptyList()
        lastAlertMs[kind] = atMs
        return listOf(Alarm(kind, atMs))
    }

    companion object {
        /** Alert on the first window that hears them. */
        val INSTANT = listOf("scream", "distress", "glass", "smoke_alarm")

        /** Sounds that show someone is up and about after a thud. A TV or a running tap does not count. */
        val SIGNS_OF_LIFE = setOf("speech", "footsteps", "door", "cough", "cooking", "toilet", "grooming")

        const val THUD_SILENCE_MS = 10_000L

        /** At most one alert of each kind per room per minute. */
        const val COOLDOWN_MS = 60_000L
    }
}

/** The hub's texts (rules.py, MESSAGES), so the family reads the same words from either. */
private val MESSAGES = mapOf(
    "scream" to "Screaming heard in the {room} at {time}.",
    "distress" to "Crying or moaning heard in the {room} at {time}.",
    "thud" to "A heavy thud in the {room} at {time}, then 10 s without movement: possible fall.",
    "glass" to "Glass breaking in the {room} at {time}.",
    "smoke_alarm" to "Smoke alarm sounding in the {room} at {time}.",
)

private val CLOCK_TIME = DateTimeFormatter.ofPattern("HH:mm:ss")
