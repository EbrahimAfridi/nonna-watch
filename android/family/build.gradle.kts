plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    // Reads google-services.json (this folder, never committed, D34) while the app builds.
    alias(libs.plugins.google.services)
    alias(libs.plugins.ksp) // Room's code generator
}

android {
    namespace = "app.nonnawatch.family"
    compileSdk = 37

    defaultConfig {
        applicationId = "app.nonnawatch.family"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
    }

    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(project(":core"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)

    // Sign-in (A7): Credential Manager shows the Google account picker, Firebase Auth checks it.
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth)
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services.auth)
    implementation(libs.googleid)
    // The home, today's timeline and the alerts, live from Firestore (A7).
    implementation(libs.firebase.firestore)
    // Push notifications for new alerts (A8).
    implementation(libs.firebase.messaging)
    // This phone's copy of today's timeline, for viewing without internet (A9): the form's
    // "Local DB (Room)", the same Room as the listener's buffer.
    implementation(libs.androidx.room.runtime)
    ksp(libs.androidx.room.compiler)
    // The photo of the person: CameraX takes it, ML Kit finds the face to crop around.
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.mlkit.face.detection)
    // Where the home is, for the Directions button on alerts.
    implementation(libs.play.services.location)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
