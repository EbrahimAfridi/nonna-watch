package app.nonnawatch.family

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import app.nonnawatch.core.ui.NightTheme
import app.nonnawatch.family.data.FamilyDatabase
import app.nonnawatch.family.data.FirebaseFamilyAuth
import app.nonnawatch.family.data.FirebasePushRegistration
import app.nonnawatch.family.data.FirestoreFamilyRepository
import app.nonnawatch.family.data.GoogleAccountPicker
import app.nonnawatch.family.data.PrefsHomeChoiceStore
import app.nonnawatch.family.push.AlertNotifications

class MainActivity : ComponentActivity() {

    /** Set when the app was opened from an alert notification. */
    private var openAlerts by mutableStateOf<OpenAlerts?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The app is always dark: light status and navigation bar icons over its own ground.
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        // The channels must exist before the first push, also one Android shows by itself.
        AlertNotifications.createChannels(this)
        // After a rotation the Intent is the same one: it was already handled.
        if (savedInstanceState == null) handle(intent)

        val appContext = applicationContext
        val repository = FirestoreFamilyRepository()
        // This phone's copy of today's timelines (A9); Room opens the file at the first query.
        val cache = FamilyDatabase.get(appContext).timeline()
        // The Google Services plugin writes this id from google-services.json while the app builds.
        val picker = GoogleAccountPicker(webClientId = getString(R.string.default_web_client_id))
        setContent {
            NightTheme {
                FamilyApp(
                    viewModel = viewModel {
                        FamilyViewModel(
                            auth = FirebaseFamilyAuth(appContext),
                            repository = repository,
                            choice = PrefsHomeChoiceStore(appContext),
                            push = FirebasePushRegistration(appContext),
                            log = { Log.w(TAG, it) },
                            clearCache = cache::clear,
                        )
                    },
                    repository = repository,
                    cache = cache,
                    picker = picker,
                    openAlerts = openAlerts,
                )
            }
        }
    }

    // singleTop: a notification tapped while the app is open arrives here.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }

    /** Our notifications, and Firebase console tests with a homeId, open the Alerts tab. */
    private fun handle(intent: Intent?) {
        val homeId = intent?.getStringExtra(AlertNotifications.EXTRA_HOME_ID) ?: return
        openAlerts = OpenAlerts(homeId, count = (openAlerts?.count ?: 0) + 1)
    }

    private companion object {
        const val TAG = "Family"
    }
}
