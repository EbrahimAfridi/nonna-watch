package app.nonnawatch.family.push

import app.nonnawatch.family.alertTitle
import app.nonnawatch.family.data.Contact
import app.nonnawatch.family.roomLabel

/**
 * One push message about an alert, as android/README.md ("The push message") describes it: an
 * FCM data message whose values are all strings. The alert itself is in Firestore; the message
 * carries enough to show the notification without waiting for the network.
 */
data class PushAlert(
    val homeId: String,
    val alertId: String,
    val type: String,
    /** `alert` (urgent) or `notice` (gentle). */
    val severity: String,
    val room: String,
    val message: String,
    val timeMs: Long?,
) {
    val urgent get() = severity != "notice"

    /** "Help word heard · Bathroom". */
    val title get() = listOf(alertTitle(type), roomLabel(room)).filter { it.isNotBlank() }.joinToString(" · ")

    /** The text the family received; the title if the sender left it out. */
    val text get() = message.ifBlank { title }

    companion object {
        /** Null when [data] does not say which home and alert it is about: not one of ours. */
        fun from(data: Map<String, String>): PushAlert? {
            val homeId = data["homeId"]?.trim().orEmpty()
            val alertId = data["alertId"]?.trim().orEmpty()
            if (homeId.isEmpty() || alertId.isEmpty()) return null
            return PushAlert(
                homeId = homeId,
                alertId = alertId,
                type = data["type"].orEmpty(),
                severity = data["severity"].orEmpty().ifBlank { "alert" },
                room = data["room"].orEmpty(),
                message = data["message"].orEmpty(),
                timeMs = data["timeMs"]?.toLongOrNull(),
            )
        }
    }
}

/** One button on the notification: [label] such as "Call Maria"; [number] for the dialer. */
data class CallButton(val label: String, val number: String)

/**
 * The notification's call buttons, at most three (Android shows no more):
 * - "Call Maria": the family contact whose role is `self` (Maria's own phone), named after the home;
 * - "Call Rosa": the first contact whose role is `neighbour` (or `neighbor`);
 * - "Call 112", always.
 * A contact without a number that can be dialled is left out.
 */
internal fun callButtons(homeName: String, contacts: List<Contact>): List<CallButton> {
    fun withRole(vararg roles: String) =
        contacts.firstOrNull { it.role.trim().lowercase() in roles && dialNumber(it.phone).isNotEmpty() }

    val self = withRole("self")
    val neighbour = withRole("neighbour", "neighbor")
    return listOfNotNull(
        self?.let { CallButton("Call ${homeName.ifBlank { it.name }.ifBlank { "home" }}", dialNumber(it.phone)) },
        neighbour?.let { CallButton("Call ${it.name.ifBlank { "neighbour" }}", dialNumber(it.phone)) },
        CallButton("Call 112", EMERGENCY),
    )
}

/** "+39 000 000-0000" → "+390000000000": what a `tel:` link may hold. Empty if no digits. */
internal fun dialNumber(phone: String): String {
    val digits = phone.filter { it.isDigit() }
    if (digits.isEmpty()) return ""
    return if (phone.trim().startsWith("+")) "+$digits" else digits
}

/** Europe's emergency number, which also works in Italy and Bosnia. */
internal const val EMERGENCY = "112"
