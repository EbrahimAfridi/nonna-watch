package app.nonnawatch.family.push

import android.annotation.SuppressLint
import android.util.Log
import app.nonnawatch.family.data.FirebasePushRegistration
import app.nonnawatch.family.data.Home
import app.nonnawatch.family.data.homeFrom
import com.google.android.gms.tasks.Tasks
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import java.util.concurrent.TimeUnit

/**
 * Receives the push messages (FCM) and shows them, also when the app is closed. Android starts
 * this service by itself when a message comes; data messages always land here, so the app builds
 * the notification with its call buttons.
 *
 * Lint's check for onNewToken predates FCM's registration by installation ID: here onRegistered
 * takes its place, and onNewToken is deprecated.
 */
@SuppressLint("MissingFirebaseInstanceTokenRefresh")
class AlertMessagingService : FirebaseMessagingService() {

    // FCM calls this on a background thread and gives it a few seconds, so waiting here is allowed.
    override fun onMessageReceived(message: RemoteMessage) {
        AlertNotifications.createChannels(this)
        val push = PushAlert.from(message.data)
        if (push == null) {
            // Not about one of our alerts, such as a plain test from the Firebase console.
            val notification = message.notification ?: return
            AlertNotifications.showPlain(this, notification.title ?: "Nonna Watch", notification.body.orEmpty())
            return
        }
        val home = readHome(push.homeId)
        AlertNotifications.show(this, push, callButtons(home?.name.orEmpty(), home?.contacts.orEmpty()))
    }

    // FCM registers this phone by its Firebase installation ID (the manifest turns this on); the
    // old onNewToken is deprecated.
    override fun onRegistered(installationId: String) {
        FirebasePushRegistration.registered(this, installationId)
    }

    override fun onUnregistered(installationId: String) {
        FirebasePushRegistration.unregistered(this)
    }

    /**
     * The home's name and contacts for the call buttons: from the copy Firestore keeps on the
     * phone, else from the server for a moment. Without either, only "Call 112" shows.
     */
    private fun readHome(homeId: String): Home? {
        val doc = FirebaseFirestore.getInstance().collection("homes").document(homeId)
        for ((source, seconds) in listOf(Source.CACHE to 1L, Source.DEFAULT to 3L)) {
            try {
                val snapshot = Tasks.await(doc.get(source), seconds, TimeUnit.SECONDS)
                if (snapshot.exists()) return homeFrom(snapshot.id, snapshot.data.orEmpty())
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt() // Android is stopping the service: show what we have
                return null
            } catch (e: Exception) {
                // Not in the cache, no network, or too slow: try the next source.
                Log.i(TAG, "No home for the call buttons from $source: $e")
            }
        }
        return null
    }

    private companion object {
        const val TAG = "AlertMessaging"
    }
}
