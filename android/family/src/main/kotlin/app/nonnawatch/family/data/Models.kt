package app.nonnawatch.family.data

/*
 * What the family app reads from Firestore, as plain Kotlin (docs/firestore-schema.md). Times are
 * Unix milliseconds; Firestore's Timestamps are turned into these as they are read, so the rest of
 * the app never touches a Firebase class.
 */

/**
 * The signed-in family member. [email] is lowercase, as the security rules compare it. [uid] is
 * Firebase's id for the person: their `users/{uid}` document holds this phone's push token.
 */
data class FamilyUser(val email: String, val name: String, val uid: String = "")

/** A home the signed-in person may see (their email is in its `memberEmails`). */
data class HomeSummary(val id: String, val name: String)

data class Contact(val name: String, val phone: String, val role: String)

/** `homes/{id}`: only the fields A7 shows or edits. */
data class Home(
    val id: String,
    val name: String,
    /** An IANA name such as `Europe/Rome`; "today" and every time shown are in this zone. */
    val timezone: String,
    /** ISO 639-1 codes: `it`, `en`, `hi`, `ur`, `bs`. */
    val languages: List<String>,
    /** Language code → help words. */
    val helpWords: Map<String, List<String>>,
    val contacts: List<Contact>,
    /** The family's recorded check-in question (A8); null when there is none. */
    val clip: SavedClip? = null,
    /** The family's photo of the person; null when there is none. */
    val photo: SavedPhoto? = null,
    /** Where the home is, for directions; null until someone saves it. */
    val location: HomeLocation? = null,
)

/**
 * `homes/{id}.photo` under Path B: a small JPEG as base64 (docs/firestore-schema.md). [base64]
 * stays a string here, so two Homes compare by content.
 */
data class SavedPhoto(val base64: String, val takenAtMs: Long?)

/** `homes/{id}.location`: a point on the map, in degrees. */
data class HomeLocation(val latitude: Double, val longitude: Double)

/**
 * `homes/{id}.checkInClip` under Path B: the recording as base64 (docs/firestore-schema.md).
 * [base64] stays a string here, so two Homes compare by content.
 */
data class SavedClip(val lang: String, val mime: String, val base64: String, val recordedAtMs: Long?)

/** A new recording to save; [audio] is the AAC file's bytes. */
class NewClip(val lang: String, val mime: String, val audio: ByteArray)

/** `homes/{id}/events/{id}`: one sound the hub heard (D30). */
data class TimelineEvent(
    val id: String,
    val room: String,
    /** YAMNet's name for the sound, such as "Water tap, faucet". Never what was said (D25). */
    val sound: String,
    /** The hub's category, such as `water`; may be empty. */
    val category: String,
    val startMs: Long,
    val endMs: Long,
)

/**
 * One answer from Firestore to "today's events". [fromServer] is false when the answer comes
 * from Firestore's own copy on the phone, as it does without internet.
 */
data class EventsSnapshot(val events: List<TimelineEvent>, val fromServer: Boolean)

/** `homes/{id}/alerts/{id}`. */
data class Alert(
    val id: String,
    /** The hub's or the cloud's name for it (D32), such as `help_word` or `routine_missing`. */
    val type: String,
    /** `alert` (urgent) or `notice` (gentle). */
    val severity: String,
    /** Empty when it is not about one room. */
    val room: String,
    val timeMs: Long,
    /** Exactly the text the family received. */
    val message: String,
    /** `sent`, `seen` or `resolved`. */
    val status: String,
    val answeredBy: String?,
    /** `fine`, `help`, `not_fine`, `no_answer`, `not_played` or `pending`; null when no voice check ran. */
    val voiceCheck: String?,
    /** Set when she answered after an instant alert. */
    val followUp: String?,
)

/** The three things the Settings tab changes; the security rules let a member change them. */
data class SettingsChange(
    val languages: List<String>,
    val helpWords: Map<String, List<String>>,
    val contacts: List<Contact>,
)
