package app.nonnawatch.listener.local

import android.app.Activity
import android.content.Context
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.ClearCredentialException
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/** A home this account may see, to choose which one this phone listens for. */
data class HomeChoice(val id: String, val name: String)

/**
 * The family member phone-only mode writes as (docs/firestore-schema.md, "Who writes what"): the
 * security rules let a signed-in member create alerts and heartbeats, nobody else. An interface,
 * so the ViewModel is tested without Firebase.
 */
interface PhoneAccount {
    /** The signed-in email in lowercase, or null. Emits again whenever someone signs in or out. */
    val email: Flow<String?>

    /** Signs in to Firebase with the token Google gave for the chosen account. Throws if Firebase says no. */
    suspend fun signIn(idToken: String)

    suspend fun signOut()

    /** The homes whose `memberEmails` holds [email], by name. Throws if Firestore cannot say. */
    suspend fun homes(email: String): List<HomeChoice>
}

/** Firebase Auth with a Google account, as in the family app. Firebase remembers the sign-in. */
class FirebasePhoneAccount(
    context: Context,
    private val auth: FirebaseAuth = FirebaseAuth.getInstance(),
    private val db: FirebaseFirestore = FirebaseFirestore.getInstance(),
) : PhoneAccount {
    private val credentials = CredentialManager.create(context.applicationContext)

    override val email: Flow<String?> = callbackFlow {
        // Firebase calls the listener at once with the current state, then on every change.
        val listener = FirebaseAuth.AuthStateListener { trySend(it.currentUser?.email?.lowercase()) }
        auth.addAuthStateListener(listener)
        awaitClose { auth.removeAuthStateListener(listener) }
    }

    override suspend fun signIn(idToken: String) {
        auth.signInWithCredential(GoogleAuthProvider.getCredential(idToken, null)).await()
    }

    override suspend fun signOut() {
        auth.signOut()
        // Also forget the chosen account, so the next sign-in asks which account again.
        try {
            credentials.clearCredentialState(ClearCredentialStateRequest())
        } catch (e: ClearCredentialException) {
            // Signed out of Firebase all the same; the picker just suggests the same account.
        }
    }

    // The only query the rules allow on homes: the ones that list this email.
    override suspend fun homes(email: String): List<HomeChoice> =
        db.collection("homes").whereArrayContains("memberEmails", email).get().await()
            .documents.map { HomeChoice(it.id, it.getString("name").orEmpty().ifBlank { it.id }) }
            .sortedBy { it.name }
}

/** Whether someone is signed in to Firebase on this phone; phone-only mode needs it. */
fun signedInToFirebase(): Boolean = FirebaseAuth.getInstance().currentUser != null

/** What the Google account picker gave. */
sealed interface PickedAccount {
    data class Token(val idToken: String) : PickedAccount

    /** The person closed the picker; not a problem. */
    data object Cancelled : PickedAccount

    data class Failed(val reason: String) : PickedAccount
}

/**
 * Android's account picker (Credential Manager) with "Sign in with Google", as in the family app.
 * It needs the Activity on screen to show its sheet, so the screen calls it and hands the token on.
 *
 * [webClientId] is the "web client" id of the Firebase project, which the Google Services plugin
 * takes from google-services.json (`R.string.default_web_client_id`).
 */
class GoogleAccountPicker(private val webClientId: String) {
    suspend fun pick(activity: Activity): PickedAccount {
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(GetSignInWithGoogleOption.Builder(serverClientId = webClientId).build())
            .build()
        return try {
            val credential = CredentialManager.create(activity).getCredential(activity, request).credential
            if (credential is CustomCredential &&
                credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
            ) {
                PickedAccount.Token(GoogleIdTokenCredential.createFrom(credential.data).idToken)
            } else {
                PickedAccount.Failed("Android gave another kind of sign-in than a Google account")
            }
        } catch (e: GetCredentialCancellationException) {
            PickedAccount.Cancelled
        } catch (e: NoCredentialException) {
            // Also what Android says when this PC's SHA-1 is not registered in Firebase (D34).
            PickedAccount.Failed(
                "Android found no Google account to use. Add one in Settings → Accounts; if there is one, " +
                    "the SHA-1 of the PC that built this app may be missing for the listener app in Firebase",
            )
        } catch (e: GetCredentialException) {
            PickedAccount.Failed(e.message ?: e.type)
        } catch (e: GoogleIdTokenParsingException) {
            PickedAccount.Failed("Google's answer could not be read")
        }
    }
}
