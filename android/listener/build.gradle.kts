import java.net.URI
import java.security.MessageDigest
import java.util.zip.ZipFile

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    // Reads google-services.json (this folder, never committed, D34) while the app builds. Only
    // phone-only mode (A10) uses Firebase; streaming to the hub does not.
    alias(libs.plugins.google.services)
    alias(libs.plugins.ksp) // Room's code generator
}

android {
    namespace = "app.nonnawatch.listener"
    compileSdk = 37

    defaultConfig {
        applicationId = "app.nonnawatch.listener"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"

        ndk {
            // MediaPipe's engine is about 30 MB for each kind of processor. Phones are arm64 or
            // 32-bit ARM, emulators x86_64; 32-bit x86 is only for old emulators, so it is left out.
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true // BuildConfig.VERSION_NAME goes into the hello message
    }

    androidResources {
        // MediaPipe reads the sound model straight out of the app, which needs it uncompressed.
        noCompress += "tflite"
    }
}

/**
 * The sound model of phone-only mode (A10): Google's yamnet.tflite, the same file the hub uses
 * (hub/nonna_hub/sound.py, D21), so the phone hears the same 521 labels. It is downloaded while
 * the app builds and never committed. The versioned address and the SHA-256 mean the file cannot
 * change or be swapped under us. A copy stays in models/ (ignored by git), so only the first
 * build needs the internet, also after a clean.
 *
 * The 521 label names are stored inside the model as a zip archive; they are unpacked next to it,
 * as the hub reads them (sound.py, read_labels), because Android cannot open a zip in an asset.
 */
abstract class DownloadSoundModel : DefaultTask() {
    @get:Input
    abstract val url: Property<String>

    @get:Input
    abstract val sha256: Property<String>

    @get:Input
    abstract val fileName: Property<String>

    @get:Input
    abstract val labelsFileName: Property<String>

    @get:Internal
    abstract val keptCopy: RegularFileProperty

    @get:OutputDirectory
    abstract val assetsDir: DirectoryProperty

    @TaskAction
    fun download() {
        val kept = keptCopy.get().asFile
        if (!kept.isFile || sha256Of(kept.readBytes()) != sha256.get()) {
            logger.lifecycle("Downloading ${url.get()}")
            val model = URI(url.get()).toURL().openStream().use { it.readBytes() }
            check(sha256Of(model) == sha256.get()) {
                "${url.get()} does not match the expected SHA-256; not using it"
            }
            kept.parentFile.mkdirs()
            val partial = File(kept.path + ".part")
            partial.writeBytes(model)
            kept.delete()
            check(partial.renameTo(kept)) { "could not save the sound model as $kept" }
        }
        kept.copyTo(assetsDir.get().file(fileName.get()).asFile, overwrite = true)
        ZipFile(kept).use { zip ->
            val labels = checkNotNull(zip.getEntry("yamnet_label_list.txt")) { "$kept holds no label list" }
            assetsDir.get().file(labelsFileName.get()).asFile.writeBytes(zip.getInputStream(labels).readBytes())
        }
    }

    private fun sha256Of(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}

val downloadSoundModel = tasks.register<DownloadSoundModel>("downloadSoundModel") {
    url = "https://storage.googleapis.com/mediapipe-models/audio_classifier/yamnet/float32/1/yamnet.tflite"
    sha256 = "4d8b4a53282dc83ef04e3e7dbc4fbc98082e34e44ed798e16c3a0cdd4c584faf"
    // The names the app opens them by (MediaPipeSoundModel).
    fileName = "yamnet.tflite"
    labelsFileName = "yamnet_labels.txt"
    keptCopy = layout.projectDirectory.file("models/yamnet.tflite")
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(downloadSoundModel, DownloadSoundModel::assetsDir)
    }
}

// The unit tests check the sound categories against the real label list in models/, and the
// phone's copies against the hub's categories and rules and the security rules, which they read
// from these files. Declared as inputs, so a teammate's change to them makes the tests run again
// instead of Gradle reusing an old result.
tasks.withType<Test>().configureEach {
    dependsOn(downloadSoundModel)
    inputs.files(
        rootProject.file("../hub/nonna_hub/categories.py"),
        rootProject.file("../hub/nonna_hub/rules.py"),
        rootProject.file("../cloud/firestore.rules"),
    ).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("hubAndCloudFiles")
}

dependencies {
    implementation(project(":core"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.okhttp)
    // The offline buffer for light changes (A5): a local database, the form's "Local DB (Room)".
    implementation(libs.androidx.room.runtime)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)

    // Phone-only mode (A10): sign in as a family member, as the family app does (A7), and write
    // alerts and heartbeats to Firestore, which the security rules allow for this mode.
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth)
    implementation(libs.firebase.firestore)
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services.auth)
    implementation(libs.googleid)
    // Phone-only mode (A10): YAMNet on the phone itself, the form's "on-device NN model".
    implementation(libs.mediapipe.tasks.audio)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
}
