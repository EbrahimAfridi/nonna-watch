package app.nonnawatch.family.data

import android.content.Context
import androidx.core.content.edit
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.CancellationException

/**
 * Whether this phone gets the alert pushes (A8). An interface, so the ViewModel is tested without
 * Firebase.
 */
interface PushRegistration {
    /** Registers this phone with FCM for [user], and adds [homeId] to their homes. */
    suspend fun register(user: FamilyUser, homeId: String)

    /** Stops the pushes to this phone. Call before signing out: the rules need the person signed in. */
    suspend fun unregister(user: FamilyUser)
}

/**
 * FCM's registration by Firebase installation ID (FCM 25.1.0+, which deprecated the old token API):
 * the phone's address for pushes is its installation ID, which FCM hands to
 * `AlertMessagingService.onRegistered`. It is stored in `users/{uid}.fcmInstallationIds`, where
 * the sender finds it (android/README.md, "The push message"). The manifest turns this on with
 * `firebase_messaging_installation_id_enabled`.
 */
class FirebasePushRegistration(
    context: Context,
    private val db: FirebaseFirestore = FirebaseFirestore.getInstance(),
    private val messaging: FirebaseMessaging = FirebaseMessaging.getInstance(),
) : PushRegistration {
    private val prefs = prefsOf(context)

    override suspend fun register(user: FamilyUser, homeId: String) {
        db.collection(USERS).document(user.uid)
            .set(userRecord(user, homes = FieldValue.arrayUnion(homeId)), SetOptions.merge())
            .await()
        // FCM then calls onRegistered with this phone's id, and saved() stores it for the person.
        messaging.register().await()
    }

    override suspend fun unregister(user: FamilyUser) {
        val id = prefs.getString(KEY_ID, null)
        if (id != null) {
            try {
                db.collection(USERS).document(user.uid).update(IDS, FieldValue.arrayRemove(id)).await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Not stored, or no network: unregistering below stops the pushes all the same.
            }
        }
        // From now on FCM refuses messages to this phone's id (the sender gets "not found").
        messaging.unregister().await()
    }

    companion object {
        private const val USERS = "users"
        private const val IDS = "fcmInstallationIds"
        private const val KEY_ID = "installation_id"

        private fun prefsOf(context: Context) =
            context.applicationContext.getSharedPreferences("push", Context.MODE_PRIVATE)

        /**
         * From `AlertMessagingService.onRegistered`: remembers the id, for unregistering, and stores
         * it for whoever is signed in. Nobody signed in (the app's first start): only remembered;
         * signing in registers again. Not waited for: Firestore sends it when it can.
         */
        fun registered(context: Context, installationId: String) {
            prefsOf(context).edit { putString(KEY_ID, installationId) }
            val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
            FirebaseFirestore.getInstance().collection(USERS).document(uid)
                .set(mapOf(IDS to FieldValue.arrayUnion(installationId)), SetOptions.merge())
        }

        /** From `AlertMessagingService.onUnregistered`. */
        fun unregistered(context: Context) {
            prefsOf(context).edit { remove(KEY_ID) }
        }
    }
}
