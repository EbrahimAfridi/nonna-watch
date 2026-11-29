package app.nonnawatch.listener.local

/** YAMNet's window: 15,600 samples, 0.975 s at 16 kHz, what yamnet.tflite takes in one go. */
const val WINDOW_SAMPLES = 15_600

/** Windows overlap by half, as in the hub (sound.py), so a short bang always lands whole in one. */
const val HOP_SAMPLES = 8_000

/** One window of audio for the model, and where it starts in the stream, in samples. */
class Window(val start: Long, val samples: FloatArray)

/**
 * Turns a stream of one-second chunks into overlapping fixed-size windows, wherever the chunk
 * edges fall. The same as the hub's `WindowSlicer` (hub/nonna_hub/audio.py).
 */
class WindowSlicer(private val window: Int = WINDOW_SAMPLES, private val hop: Int = HOP_SAMPLES) {
    private var pending = FloatArray(0)
    private var pendingStart = 0L // stream position, in samples, of pending[0]

    /** How many samples have been pushed so far. */
    val samplesPushed: Long get() = pendingStart + pending.size

    /** Adds a chunk; returns every window it completes. */
    fun push(chunk: FloatArray): List<Window> {
        pending += chunk
        val windows = mutableListOf<Window>()
        var offset = 0
        while (pending.size - offset >= window) {
            windows += Window(pendingStart + offset, pending.copyOfRange(offset, offset + window))
            offset += hop
        }
        if (offset > 0) {
            pending = pending.copyOfRange(offset, pending.size)
            pendingStart += offset
        }
        return windows
    }
}

/** 16-bit samples as floats in [-1, 1], as the hub reads a phone's audio frames (protocol.py). */
fun pcmToFloats(samples: ShortArray): FloatArray = FloatArray(samples.size) { samples[it] / FULL_SCALE }

private const val FULL_SCALE = 32_768f
