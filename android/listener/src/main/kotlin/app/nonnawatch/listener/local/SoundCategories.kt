package app.nonnawatch.listener.local

/**
 * Household sound categories: groups of YAMNet labels that mean one thing in a home.
 *
 * A copy of the hub's `hub/nonna_hub/categories.py`, labels and thresholds included, so phone-only
 * mode (A10) hears a scream or a thud exactly where the hub would. If one changes, change both.
 */
data class SoundCategory(val name: String, val labels: List<String>, val threshold: Float = 0.3f)

/** One category heard in one window: the label that scored highest within it, and its score. */
data class Detection(val category: String, val score: Float, val label: String)

val SOUND_CATEGORIES = listOf(
    // Safety. The alert rules start from these, and YAMNet scores thuds and glass weakly.
    SoundCategory("scream", listOf("Screaming", "Shout", "Yell")),
    SoundCategory("distress", listOf("Crying, sobbing", "Wail, moan", "Groan", "Whimper", "Wheeze")),
    SoundCategory("thud", listOf("Thump, thud", "Thunk", "Smash, crash"), threshold = 0.2f),
    SoundCategory("glass", listOf("Glass", "Shatter", "Breaking"), threshold = 0.15f),
    SoundCategory("smoke_alarm", listOf("Smoke detector, smoke alarm", "Fire alarm")),
    // Daily life. The phone writes no timeline, but a thud is cancelled by these signs of life.
    SoundCategory("speech", listOf("Speech", "Conversation", "Narration, monologue"), threshold = 0.6f),
    SoundCategory("cough", listOf("Cough", "Throat clearing", "Sneeze")),
    SoundCategory("snoring", listOf("Snoring")),
    SoundCategory("footsteps", listOf("Walk, footsteps", "Shuffle")),
    SoundCategory(
        "door",
        listOf("Door", "Knock", "Slam", "Sliding door", "Cupboard open or close", "Drawer open or close"),
    ),
    SoundCategory("doorbell", listOf("Doorbell", "Ding-dong")),
    SoundCategory("phone", listOf("Telephone", "Telephone bell ringing", "Ringtone")),
    SoundCategory("alarm", listOf("Alarm", "Alarm clock", "Buzzer", "Beep, bleep")),
    SoundCategory(
        "water",
        listOf(
            "Water tap, faucet",
            "Sink (filling or washing)",
            "Bathtub (filling or washing)",
            "Pour",
            "Fill (with liquid)",
        ),
    ),
    SoundCategory("toilet", listOf("Toilet flush")),
    SoundCategory(
        "cooking",
        listOf(
            "Dishes, pots, and pans",
            "Cutlery, silverware",
            "Frying (food)",
            "Chopping (food)",
            "Microwave oven",
            "Blender",
            "Boiling",
            "Sizzle",
        ),
    ),
    SoundCategory("cleaning", listOf("Vacuum cleaner")),
    SoundCategory(
        "grooming",
        listOf("Toothbrush", "Electric toothbrush", "Hair dryer", "Electric shaver, electric razor"),
    ),
    SoundCategory("tv_music", listOf("Television", "Radio", "Music"), threshold = 0.6f),
)

/**
 * Turns YAMNet's 521 scores into the categories that pass their thresholds.
 *
 * Every label is looked up once, here, so a misspelt label fails when listening starts instead of
 * never matching.
 */
class Categorizer(private val labels: List<String>) {
    private val members: List<Pair<SoundCategory, IntArray>> = SOUND_CATEGORIES.map { category ->
        category to IntArray(category.labels.size) { i ->
            val index = labels.indexOf(category.labels[i])
            require(index >= 0) { "the sound model has no label \"${category.labels[i]}\"" }
            index
        }
    }

    fun detect(scores: FloatArray): List<Detection> = members.mapNotNull { (category, indices) ->
        val best = indices.maxBy { scores[it] } // the first one on a tie, as in the hub
        if (scores[best] >= category.threshold) Detection(category.name, scores[best], labels[best]) else null
    }
}
