package app.nonnawatch.listener.local

import app.nonnawatch.listener.audio.AudioChunk
import app.nonnawatch.listener.audio.SAMPLES_PER_CHUNK
import java.io.File
import java.util.zip.ZipFile

/**
 * YAMNet's 521 labels, read from the model the build downloaded (models/, next to this module's
 * build file; the tests run from there and depend on the download). The same list the phone
 * and the hub use.
 */
fun yamnetLabels(): List<String> = ZipFile(File("models/yamnet.tflite")).use { zip ->
    zip.getInputStream(zip.getEntry("yamnet_label_list.txt")).bufferedReader().readLines()
}

/**
 * A model that hears what [hears] says for each window, by the window's number (0, 1, 2, ...):
 * a map of label to score. Every other label scores 0.
 */
class FakeSoundModel(
    override val labels: List<String> = yamnetLabels(),
    private val hears: (window: Int) -> Map<String, Float> = { emptyMap() },
) : SoundModel {
    var windows = 0
        private set
    var closed = false
        private set

    override fun scores(window: FloatArray): FloatArray {
        require(window.size == WINDOW_SAMPLES)
        val scores = FloatArray(labels.size)
        for ((label, score) in hears(windows)) scores[labels.indexOf(label)] = score
        windows += 1
        return scores
    }

    override fun close() {
        closed = true
    }
}

/** One second of silence, heard from [captureMs]. */
fun quietSecond(captureMs: Long) = AudioChunk(captureMs, ShortArray(SAMPLES_PER_CHUNK))
