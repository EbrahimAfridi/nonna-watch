package app.nonnawatch.family.data

import com.google.firebase.Timestamp
import java.util.Date

/*
 * Firestore documents to Kotlin and back. A document is a map of field name to value: strings,
 * numbers (Long or Double), Timestamps, lists and maps. Anything missing or of the wrong kind
 * becomes a safe default, so one odd document cannot break the screen.
 */

internal fun homeSummaryFrom(id: String, data: Map<String, Any?>) =
    HomeSummary(id, name = data.text("name").ifBlank { id })

internal fun homeFrom(id: String, data: Map<String, Any?>) = Home(
    id = id,
    name = data.text("name").ifBlank { id },
    timezone = data.text("timezone"),
    languages = textsOf(data["languages"]),
    helpWords = (data["helpWords"] as? Map<*, *>).orEmpty()
        .mapNotNull { (language, words) -> (language as? String)?.let { it to textsOf(words) } }
        .toMap(),
    contacts = (data["familyContacts"] as? List<*>).orEmpty().mapNotNull { contact ->
        (contact as? Map<*, *>)?.let { Contact(it.text("name"), it.text("phone"), it.text("role")) }
    },
)

/** Null when the event has no start time: it could not be placed on the timeline. */
internal fun eventFrom(id: String, data: Map<String, Any?>): TimelineEvent? {
    val start = epochMs(data["start"]) ?: return null
    val end = epochMs(data["end"]) ?: start
    return TimelineEvent(
        id = id,
        room = data.text("room"),
        sound = data.text("sound"),
        category = data.text("category"),
        startMs = start,
        endMs = maxOf(start, end),
    )
}

/** Null when the alert has no time: it could not be put in order. */
internal fun alertFrom(id: String, data: Map<String, Any?>): Alert? {
    val time = epochMs(data["time"]) ?: return null
    return Alert(
        id = id,
        type = data.text("type"),
        severity = data.text("severity"),
        room = data.text("room"),
        timeMs = time,
        message = data.text("message"),
        status = data.text("status").ifBlank { "sent" },
        answeredBy = data.text("answeredBy").ifBlank { null },
        voiceCheck = (data["voiceCheck"] as? Map<*, *>)?.text("result")?.ifBlank { null },
        followUp = data.text("followUp").ifBlank { null },
    )
}

/**
 * The update for `homes/{id}`: only these three fields change, which the security rules allow.
 * A map replaces the whole field, so a deleted help word is really gone.
 */
internal fun settingsUpdate(change: SettingsChange): Map<String, Any> = mapOf(
    "languages" to change.languages,
    "helpWords" to change.helpWords,
    "familyContacts" to change.contacts.map { mapOf("name" to it.name, "phone" to it.phone, "role" to it.role) },
)

internal fun timestampOf(epochMs: Long) = Timestamp(Date(epochMs))

internal fun epochMs(value: Any?): Long? = when (value) {
    is Timestamp -> value.seconds * 1_000 + value.nanoseconds / 1_000_000
    is Date -> value.time
    else -> null
}

private fun Map<*, *>.text(key: String): String = (this[key] as? String).orEmpty()

private fun textsOf(value: Any?): List<String> = (value as? List<*>).orEmpty().filterIsInstance<String>()
