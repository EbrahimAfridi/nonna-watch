package app.nonnawatch.family

import app.nonnawatch.core.Room
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/*
 * Every text the family sees for an event or an alert. The alert and voice-check names are the
 * hub's and the cloud's (D32); an unknown one is shown as it is, so a new kind is never hidden.
 */

/** "Kitchen"; empty for an alert about the whole home; an unknown id as it is. */
internal fun roomLabel(roomId: String): String = Room.fromId(roomId)?.label ?: roomId

internal fun alertTitle(type: String): String = when (type) {
    "help_word" -> "Help word heard"
    "scream" -> "Screaming"
    "distress" -> "Crying or moaning"
    "thud" -> "Thud, maybe a fall"
    "glass" -> "Breaking glass"
    "smoke_alarm" -> "Smoke alarm"
    "water_running" -> "Water left running"
    "offline" -> "Listener phone offline"
    "back_online" -> "Listener phone working again"
    "routine_missing" -> "Usual routine missing"
    "long_silence" -> "Long silence"
    "hub_offline" -> "Hub offline"
    else -> type.replace('_', ' ').ifBlank { "Alert" }
}

/** The voice check (D27); null when none ran. */
internal fun voiceCheckText(result: String?): String? = when (result) {
    null -> null
    "fine" -> "Voice check: answered that all is well"
    "help" -> "Voice check: asked for help"
    "no_answer" -> "Voice check: no answer"
    "not_played" -> "Voice check: the phone could not play the question"
    "pending" -> "Voice check: waiting for an answer…"
    else -> "Voice check: ${result.replace('_', ' ')}"
}

/** Marking seen or resolved comes in A8; A7 only shows it. */
internal fun statusText(status: String, answeredBy: String?): String {
    val by = answeredBy?.let { " by $it" }.orEmpty()
    return when (status) {
        "sent" -> "New"
        "seen" -> "Seen$by"
        "resolved" -> "Resolved$by"
        else -> status
    }
}

/** "14:03" in the home's zone. */
internal fun clockTime(epochMs: Long, zone: ZoneId): String =
    CLOCK.format(Instant.ofEpochMilli(epochMs).atZone(zone))

/** "Today 14:03", "Yesterday 22:40", or "27 Nov 08:12", counted in the home's zone. */
internal fun dayAndTime(epochMs: Long, nowMs: Long, zone: ZoneId): String {
    val time = Instant.ofEpochMilli(epochMs).atZone(zone)
    val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
    val day = when (time.toLocalDate()) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        else -> DAY.format(time)
    }
    return "$day ${CLOCK.format(time)}"
}

/** How long a sound lasted: "under 1 s", "12 s", "2 min", "1 h 5 min". */
internal fun lasted(ms: Long): String {
    val seconds = ms / 1_000
    return when {
        seconds < 1 -> "under 1 s"
        seconds < 60 -> "$seconds s"
        seconds < 3_600 -> "${seconds / 60} min"
        else -> "${seconds / 3_600} h ${seconds % 3_600 / 60} min"
    }
}

/** Midnight at the start of [nowMs]'s day in [zone]. Also right on the days the clocks change. */
internal fun startOfDay(nowMs: Long, zone: ZoneId): Long =
    dayOf(nowMs, zone).atStartOfDay(zone).toInstant().toEpochMilli()

/** The next midnight after [nowMs] in [zone]. */
internal fun nextDayStart(nowMs: Long, zone: ZoneId): Long =
    dayOf(nowMs, zone).plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()

/** The home's zone; the phone's if the home has none or names one Java does not know. */
internal fun zoneOf(timezone: String?, fallback: ZoneId): ZoneId =
    timezone?.takeIf { it.isNotBlank() }?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: fallback

private fun dayOf(epochMs: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDate()

private val CLOCK = DateTimeFormatter.ofPattern("HH:mm")

// English month names whatever the phone's language, like the rest of the app.
private val DAY = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
