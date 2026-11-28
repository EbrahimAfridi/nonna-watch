package app.nonnawatch.family

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import app.nonnawatch.family.data.FirebaseFamilyAuth
import app.nonnawatch.family.data.FirestoreFamilyRepository
import app.nonnawatch.family.data.GoogleAccountPicker
import app.nonnawatch.family.data.PrefsHomeChoiceStore

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val appContext = applicationContext
        val repository = FirestoreFamilyRepository()
        // The Google Services plugin writes this id from google-services.json while the app builds.
        val picker = GoogleAccountPicker(webClientId = getString(R.string.default_web_client_id))
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) {
                    FamilyApp(
                        viewModel = viewModel {
                            FamilyViewModel(FirebaseFamilyAuth(appContext), repository, PrefsHomeChoiceStore(appContext))
                        },
                        repository = repository,
                        picker = picker,
                    )
                }
            }
        }
    }
}
