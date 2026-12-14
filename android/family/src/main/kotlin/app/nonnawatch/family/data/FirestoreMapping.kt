package app.nonnawatch.family.data

import com.google.firebase.Timestamp
import com.google.firebase.firestore.GeoPoint
import java.util.Base64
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
    clip = clipFrom(data["checkInClip"]),
    photo = photoFrom(data["photo"]),
    location = (data["location"] as? GeoPoint)?.let { HomeLocation(it.latitude, it.longitude) },
)

private fun photoFrom(value: Any?): SavedPhoto? {
    val photo = value as? Map<*, *> ?: return null
    val base64 = photo.text("base64").ifBlank { return null }
    return SavedPhoto(base64, epochMs(photo["takenAt"]))
}

/** `homes/{id}.photo` for a new photo; the security rules allow exactly these fields. */
internal fun photoValue(jpeg: ByteArray, takenAt: Any): Map<String, Any> = mapOf(
    "mime" to "image/jpeg",
    "base64" to Base64.getEncoder().encodeToString(jpeg),
    "takenAt" to takenAt,
)

internal fun locationValue(location: HomeLocation) = GeoPoint(location.latitude, location.longitude)

/** Null when there is no recording, or only a Cloud Storage path (Path A), which A8 does not read. */
private fun clipFrom(value: Any?): SavedClip? {
    val clip = value as? Map<*, *> ?: return null
    val base64 = clip.text("base64").ifBlank { return null }
    return SavedClip(clip.text("lang"), clip.text("mime"), base64, epochMs(clip["recordedAt"]))
}

/**
 * The update that moves an alert forward (A8): `sent` → `seen` → `resolved`, signed with
 * [email]. The security rules allow only these four fields, only forward, and only with the
 * member's own email. Null when [next] is not a step forward. Resolving a new alert also counts
 * as seeing it. [now] is Firestore's server time in the app, any value in tests.
 */
internal fun alertStatusUpdate(current: String, next: String, email: String, now: Any): Map<String, Any>? {
    val from = STATUSES.indexOf(current).coerceAtLeast(0)
    val to = STATUSES.indexOf(next)
    if (to <= from) return null
    return buildMap {
        put("status", next)
        put("answeredBy", email)
        if (from == 0) put("seenAt", now)
        if (next == "resolved") put("resolvedAt", now)
    }
}

private val STATUSES = listOf("sent", "seen", "resolved")

/**
 * `homes/{id}.checkInClip` for a new recording. `recordedAt` is not in the schema's example; the
 * hub can use it as the `clip_id` it sends to the listeners (docs/api-contract.md, `checkin_clip`).
 */
internal fun clipValue(clip: NewClip, recordedAt: Any): Map<String, Any> = mapOf(
    "lang" to clip.lang,
    "mime" to clip.mime,
    "base64" to Base64.getEncoder().encodeToString(clip.audio),
    "recordedAt" to recordedAt,
)

/**
 * `users/{uid}` as the family app writes it at sign-in; merged, so the phones' push ids
 * (`fcmInstallationIds`, written when FCM registers a phone) stay. [homes] adds a home id.
 */
internal fun userRecord(user: FamilyUser, homes: Any): Map<String, Any> = mapOf(
    "email" to user.email,
    "displayName" to user.name,
    "homes" to homes,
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
