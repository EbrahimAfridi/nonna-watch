package app.nonnawatch.listener.settings

import android.content.Context
import androidx.core.content.edit
import app.nonnawatch.core.Room
import java.net.URI
import java.net.URISyntaxException
import java.util.UUID

/**
 * Where the sound goes, the A10 setting (`target` in docs/firestore-schema.md): streamed to the
 * hub on the home network, streamed to the hub's Cloud Run copy, or checked on this phone alone.
 */
enum class SoundTarget(val id: String, val label: String) {
    HUB("hub", "Hub"),
    CLOUD("cloud", "Cloud"),
    LOCAL("local", "Phone only"),
    ;

    companion object {
        fun fromId(id: String): SoundTarget? = entries.firstOrNull { it.id == id }
    }
}

/** The address and token of the hub the phone streams to. */
data class HubAddress(val url: String, val token: String)

/** What the person sets up once on each listener phone. */
data class ListenerSettings(
    /** As the hub prints it on start, for example ws://192.168.43.12:8000/ws/listener. */
    val hubUrl: String = "",
    /** HUB_TOKEN from the hub's .env. A secret: kept on this phone only, never logged. */
    val token: String = "",
    val room: Room = Room.KITCHEN,
    val target: SoundTarget = SoundTarget.HUB,
    /** The hub's Cloud Run copy (C8), for example wss://nonna-hub-xyz.a.run.app/ws/listener. */
    val cloudUrl: String = "",
    /** The Cloud Run hub's HUB_TOKEN. A secret, like [token]. */
    val cloudToken: String = "",
    /** The home phone-only mode writes to, chosen after signing in; empty until then. */
    val homeId: String = "",
) {
    /** Without the spaces a paste can bring along. */
    fun cleaned() = copy(
        hubUrl = hubUrl.trim(),
        token = token.trim(),
        cloudUrl = cloudUrl.trim(),
        cloudToken = cloudToken.trim(),
    )

    /** Where [target] streams to; null in phone-only mode, which streams nowhere. */
    fun hubAddress(): HubAddress? {
        val clean = cleaned()
        return when (target) {
            SoundTarget.HUB -> HubAddress(clean.hubUrl, clean.token)
            SoundTarget.CLOUD -> HubAddress(clean.cloudUrl, clean.cloudToken)
            SoundTarget.LOCAL -> null
        }
    }

    /**
     * What is missing before the phone can start, in words for the screen; null when ready.
     * Phone-only mode also needs someone signed in, which the ViewModel checks.
     */
    fun problem(): String? {
        val clean = cleaned()
        return when (target) {
            SoundTarget.HUB -> when {
                clean.hubUrl.isEmpty() ->
                    "enter the hub address the hub printed, like ws://192.168.43.12:8000/ws/listener"
                !isHubUrl(clean.hubUrl) ->
                    "the hub address must look like ws://192.168.43.12:8000/ws/listener"
                clean.token.isEmpty() -> "enter the token (HUB_TOKEN in the hub's .env file)"
                else -> null
            }
            SoundTarget.CLOUD -> when {
                clean.cloudUrl.isEmpty() ->
                    "enter the Cloud Run address, like wss://nonna-hub-xyz.a.run.app/ws/listener"
                !isHubUrl(clean.cloudUrl) ->
                    "the Cloud Run address must look like wss://nonna-hub-xyz.a.run.app/ws/listener"
                clean.cloudToken.isEmpty() -> "enter the Cloud Run hub's token (its HUB_TOKEN)"
                else -> null
            }
            SoundTarget.LOCAL -> if (homeId.isEmpty()) "choose the home this phone listens for" else null
        }
    }
}

/** Where the settings are kept. An interface so the ViewModel tests can use a fake one. */
interface SettingsStore {
    fun load(): ListenerSettings

    fun save(settings: ListenerSettings)

    /** A random id made on first use and then kept: `device_id` in hello. Not a hardware id. */
    fun deviceId(): String
}

/**
 * The settings in the app's private storage on this phone. Other apps cannot read it, and it is
 * not backed up (allowBackup is false in the manifest).
 */
class PrefsSettingsStore(context: Context) : SettingsStore {
    private val prefs = context.applicationContext.getSharedPreferences("listener", Context.MODE_PRIVATE)

    override fun load() = ListenerSettings(
        hubUrl = prefs.getString(KEY_HUB_URL, null).orEmpty(),
        token = prefs.getString(KEY_TOKEN, null).orEmpty(),
        room = Room.fromId(prefs.getString(KEY_ROOM, null).orEmpty()) ?: Room.KITCHEN,
        target = SoundTarget.fromId(prefs.getString(KEY_TARGET, null).orEmpty()) ?: SoundTarget.HUB,
        cloudUrl = prefs.getString(KEY_CLOUD_URL, null).orEmpty(),
        cloudToken = prefs.getString(KEY_CLOUD_TOKEN, null).orEmpty(),
        homeId = prefs.getString(KEY_HOME_ID, null).orEmpty(),
    )

    override fun save(settings: ListenerSettings) {
        prefs.edit {
            putString(KEY_HUB_URL, settings.hubUrl)
            putString(KEY_TOKEN, settings.token)
            putString(KEY_ROOM, settings.room.id)
            putString(KEY_TARGET, settings.target.id)
            putString(KEY_CLOUD_URL, settings.cloudUrl)
            putString(KEY_CLOUD_TOKEN, settings.cloudToken)
            putString(KEY_HOME_ID, settings.homeId)
        }
    }

    override fun deviceId(): String =
        prefs.getString(KEY_DEVICE_ID, null)
            ?: UUID.randomUUID().toString().also { prefs.edit { putString(KEY_DEVICE_ID, it) } }

    private companion object {
        const val KEY_HUB_URL = "hub_url"
        const val KEY_TOKEN = "token"
        const val KEY_ROOM = "room"
        const val KEY_TARGET = "target"
        const val KEY_CLOUD_URL = "cloud_url"
        const val KEY_CLOUD_TOKEN = "cloud_token"
        const val KEY_HOME_ID = "home_id"
        const val KEY_DEVICE_ID = "device_id"
    }
}

/** ws:// or wss:// with a host. */
internal fun isHubUrl(text: String): Boolean = try {
    val uri = URI(text)
    (uri.scheme == "ws" || uri.scheme == "wss") && !uri.host.isNullOrEmpty()
} catch (e: URISyntaxException) {
    false
}
