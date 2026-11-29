package app.nonnawatch.listener.local

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

/** The windows YAMNet hears in phone-only mode: the hub's, wherever the chunk edges fall. */
class WindowSlicerTest {

    @Test
    fun windowsOverlapAndIgnoreChunkEdges() {
        val stream = FloatArray(3 * 16_000) { it.toFloat() }
        val slicer = WindowSlicer(window = 15_600, hop = 8_000)

        val windows = listOf(0 until 5_000, 5_000 until 21_000, 21_000 until 30_000, 30_000 until 48_000)
            .flatMap { slicer.push(stream.copyOfRange(it.first, it.last + 1)) }

        assertEquals(listOf(0L, 8_000L, 16_000L, 24_000L, 32_000L), windows.map { it.start })
        for (window in windows) {
            val start = window.start.toInt()
            assertArrayEquals(stream.copyOfRange(start, start + 15_600), window.samples, 0f)
        }
        assertEquals(48_000L, slicer.samplesPushed)
    }

    @Test
    fun samplesBecomeFloatsAsTheHubReadsThem() {
        val floats = pcmToFloats(shortArrayOf(Short.MIN_VALUE, -16_384, 0, 16_384, Short.MAX_VALUE))

        assertArrayEquals(floatArrayOf(-1f, -0.5f, 0f, 0.5f, 32_767f / 32_768f), floats, 0f)
    }
}
