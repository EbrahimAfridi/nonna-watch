package app.nonnawatch.listener.local

import android.content.Context
import app.nonnawatch.listener.audio.SAMPLE_RATE
import com.google.mediapipe.tasks.audio.audioclassifier.AudioClassifier
import com.google.mediapipe.tasks.audio.core.RunningMode
import com.google.mediapipe.tasks.components.containers.AudioData
import com.google.mediapipe.tasks.core.BaseOptions

/**
 * YAMNet on this phone, through MediaPipe's audio classifier: the form's "on-device NN model".
 *
 * The model and its label list are assets the build downloads and checks (build.gradle.kts,
 * downloadSoundModel): Google's yamnet.tflite, the same file the hub runs (D21).
 *
 * Each window is classified on its own ("audio clips" mode), so the windows and their overlap are
 * ours and match the hub's. All 521 scores come back, not just the top few: the categories need
 * the scores of labels that are not at the top.
 */
class MediaPipeSoundModel private constructor(
    private val classifier: AudioClassifier,
    override val labels: List<String>,
) : SoundModel {

    private val audio = AudioData.create(
        AudioData.AudioDataFormat.builder().setNumOfChannels(1).setSampleRate(SAMPLE_RATE.toFloat()).build(),
        WINDOW_SAMPLES,
    )

    /** Not thread-safe: one window at a time, which is how phone-only mode calls it. */
    override fun scores(window: FloatArray): FloatArray {
        audio.load(window)
        val scores = FloatArray(labels.size)
        val result = classifier.classify(audio).classificationResults().firstOrNull() ?: return scores
        for (category in result.classifications().firstOrNull()?.categories().orEmpty()) {
            if (category.index() in scores.indices) scores[category.index()] = category.score()
        }
        return scores
    }

    override fun close() = classifier.close()

    companion object {
        private const val MODEL_FILE = "yamnet.tflite"
        private const val LABELS_FILE = "yamnet_labels.txt"

        /** Loads the model; takes a moment, so not on the main thread. Throws if it cannot. */
        fun open(context: Context): MediaPipeSoundModel {
            val labels = context.assets.open(LABELS_FILE).bufferedReader().use { it.readLines() }
            val options = AudioClassifier.AudioClassifierOptions.builder()
                .setBaseOptions(BaseOptions.builder().setModelAssetPath(MODEL_FILE).build())
                .setRunningMode(RunningMode.AUDIO_CLIPS)
                .build()
            return MediaPipeSoundModel(AudioClassifier.createFromOptions(context, options), labels)
        }
    }
}
