package app.nonnawatch.listener.local

import app.nonnawatch.listener.audio.AudioChunk
import app.nonnawatch.listener.audio.CHUNK_MS
import app.nonnawatch.listener.audio.SAMPLE_RATE

/**
 * YAMNet. An interface, so the tests can stand in a model that hears whatever the test says.
 */
interface SoundModel : AutoCloseable {
    /** The 521 label names, in the order of [scores]. */
    val labels: List<String>

    /** One score (0–1) per label for [WINDOW_SAMPLES] samples of 16 kHz mono in [-1, 1]. */
    fun scores(window: FloatArray): FloatArray

    override fun close() {}
}

/** What one second of audio held: every category heard in its windows, and any alerts. */
data class Heard(val detections: List<Detection>, val alarms: List<Alarm>)

/**
 * Phone-only mode's ears (A10): one-second chunks from the microphone in, alerts out.
 *
 * The same path as the hub's for a phone's audio (server.py): overlapping windows, YAMNet, the
 * household categories, then the rules. Each window's time comes from the chunk's capture time,
 * as the hub computes it, so an alert says when the sound was heard. [clock] says when the phone
 * decided, for Experiment 1.
 */
class PhoneDetector(private val model: SoundModel, private val clock: () -> Long) {
    private val categorizer = Categorizer(model.labels)
    private val rules = PhoneRules()
    private var slicer = WindowSlicer()
    private var nextCaptureMs: Long? = null

    fun hear(chunk: AudioChunk): Heard {
        val expected = nextCaptureMs
        if (expected != null && chunk.captureMs - expected > GAP_MS) {
            // Audio is missing (paused, or the microphone failed): start the windows afresh.
            slicer = WindowSlicer()
            rules.restart()
        }
        nextCaptureMs = chunk.captureMs + CHUNK_MS

        val chunkStart = slicer.samplesPushed
        val detections = mutableListOf<Detection>()
        val alarms = mutableListOf<Alarm>()
        for (window in slicer.push(pcmToFloats(chunk.samples))) {
            // A window can start in the chunk before, so this can be earlier than the chunk.
            val windowMs = chunk.captureMs + Math.floorDiv((window.start - chunkStart) * 1_000, SAMPLE_RATE.toLong())
            val found = categorizer.detect(model.scores(window.samples))
            detections += found
            alarms += rules.onWindow(windowMs, found).map { it.copy(detectedMs = clock()) }
        }
        return Heard(detections, alarms)
    }

    companion object {
        /**
         * More audio than this missing between two chunks counts as a gap. A slow moment on the
         * phone delays a chunk by a few hundred milliseconds at most; a pause takes seconds.
         */
        const val GAP_MS = 1_500L
    }
}
