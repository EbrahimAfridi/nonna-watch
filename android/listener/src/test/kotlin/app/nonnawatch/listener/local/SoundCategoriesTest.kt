package app.nonnawatch.listener.local

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** Phone-only mode's sound categories (A10): the hub's, with the real YAMNet labels. */
class SoundCategoriesTest {
    private val labels = yamnetLabels()

    private fun scoresWith(vararg named: Pair<String, Float>) = FloatArray(labels.size).also { scores ->
        for ((label, score) in named) scores[labels.indexOf(label)] = score
    }

    @Test
    fun everyCategoryLabelIsAYamnetLabel() {
        assertEquals(521, labels.size)
        val misspelt = SOUND_CATEGORIES.flatMap { it.labels }.filter { it !in labels }
        assertEquals(emptyList<String>(), misspelt)
    }

    @Test
    fun aCategoryScoresItsBestLabel() {
        val detections = Categorizer(labels).detect(scoresWith("Glass" to 0.125f, "Shatter" to 0.25f))

        assertEquals(listOf(Detection("glass", 0.25f, "Shatter")), detections)
    }

    @Test
    fun silenceAndScoresBelowAThresholdAreDropped() {
        val scores = scoresWith("Toilet flush" to 0.75f, "Speech" to 0.375f, "Silence" to 0.75f)

        assertEquals(listOf("toilet"), Categorizer(labels).detect(scores).map { it.category })
    }

    @Test
    fun thudsAndGlassCountFromWeakerScoresThanScreams() {
        val scores = scoresWith("Thump, thud" to 0.2f, "Glass" to 0.15f, "Screaming" to 0.29f)

        assertEquals(listOf("thud", "glass"), Categorizer(labels).detect(scores).map { it.category })
    }

    @Test
    fun aModelWithoutALabelFailsWhenListeningStarts() {
        val error = assertThrows(IllegalArgumentException::class.java) { Categorizer(listOf("Speech")) }

        assertEquals("the sound model has no label \"Screaming\"", error.message)
    }

    /** "If one changes, change both": this fails when the hub's categories.py and this copy differ. */
    @Test
    fun theCategoriesAreTheHubs() {
        val hub = hubCategories(File("../../hub/nonna_hub/categories.py").readText())

        assertEquals(hub, SOUND_CATEGORIES)
    }

    /**
     * The `Category("name", ("label", ...), threshold=0.2)` entries of the hub's categories.py.
     * Labels can hold commas and brackets ("Sink (filling or washing)"), so quotes are tracked.
     */
    private fun hubCategories(python: String): List<SoundCategory> {
        val list = python.substringAfter("CATEGORIES = (")
        return Regex("""Category\(""").findAll(list).map { match ->
            var depth = 1
            var quoted = false
            var end = match.range.last + 1
            while (depth > 0) {
                when (list[end]) {
                    '"' -> quoted = !quoted
                    '(' -> if (!quoted) depth += 1
                    ')' -> if (!quoted) depth -= 1
                }
                end += 1
            }
            val call = list.substring(match.range.last + 1, end - 1)
            val texts = Regex(""""([^"]*)"""").findAll(call).map { it.groupValues[1] }.toList()
            val threshold = Regex("""threshold=([\d.]+)""").find(call)?.groupValues?.get(1)?.toFloat() ?: 0.3f
            SoundCategory(texts.first(), texts.drop(1), threshold)
        }.toList()
    }
}
