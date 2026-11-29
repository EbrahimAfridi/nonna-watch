package app.nonnawatch.family

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.nonnawatch.family.data.FamilyRepository
import app.nonnawatch.family.data.NewClip
import app.nonnawatch.family.data.SavedClip
import java.time.ZoneId
import java.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

/** Records the phone's microphone. Android's MediaRecorder in the app, a fake in tests. */
interface VoiceRecorder {
    /** Starts recording; throws if the microphone cannot be used. */
    fun start()

    /** Stops and gives the recording; throws if nothing was recorded. */
    fun stop(): ByteArray

    /** Stops and throws the recording away. */
    fun cancel()
}

/** Plays a recording; returns when it has finished. */
interface VoicePlayer {
    suspend fun play(audio: ByteArray)
}

/** Where the recording is. */
sealed interface ClipStage {
    data object Idle : ClipStage

    data class Recording(val seconds: Int) : ClipStage

    /** Recorded, not saved yet: play it, save it, or throw it away. */
    class Review(val audio: ByteArray, val seconds: Int) : ClipStage

    data object Saving : ClipStage
}

/**
 * The family's check-in question in their own voice (A8): when the hub asks after a fall, the
 * listener plays it instead of the phone's voice (A6, `checkin_clip`). At most [MAX_SECONDS],
 * saved in the home as base64 (`homes/{id}.checkInClip`, Path B), in the home's first language.
 */
class ClipViewModel(
    private val homeId: String,
    private val repository: FamilyRepository,
    private val recorder: VoiceRecorder,
    private val player: VoicePlayer,
    private val clock: () -> Long = System::currentTimeMillis,
    private val zone: ZoneId = ZoneId.systemDefault(),
) : ViewModel() {

    var stage by mutableStateOf<ClipStage>(ClipStage.Idle)
        private set

    /** The recording saved in the home, or null. */
    var saved by mutableStateOf<SavedClip?>(null)
        private set

    /** The home's first language, in which the question is asked (D27). */
    var language by mutableStateOf("it")
        private set

    var playing by mutableStateOf(false)
        private set

    var notice by mutableStateOf<String?>(null)
        private set

    private var stopAt: Job? = null

    init {
        viewModelScope.launch {
            repository.home(homeId)
                .catch { notice = it.message ?: "the recording could not be read" }
                .collect { home ->
                    saved = home?.clip
                    language = home?.languages?.firstOrNull() ?: "it"
                }
        }
    }

    /** "Recorded Today 14:03"; null without a recording. */
    val savedText: String?
        get() = saved?.let { clip ->
            clip.recordedAtMs?.let { "Recorded ${dayAndTime(it, clock(), zone)}" } ?: "Recorded"
        }

    /** Call once the microphone permission is granted. */
    fun record() {
        if (stage !is ClipStage.Idle && stage !is ClipStage.Review || playing) return
        try {
            recorder.start()
        } catch (e: Exception) {
            notice = "The microphone could not start: ${e.message}"
            return
        }
        notice = null
        stage = ClipStage.Recording(0)
        stopAt = viewModelScope.launch {
            for (second in 1..MAX_SECONDS) {
                delay(1_000)
                stage = ClipStage.Recording(second)
            }
            stop() // the most the hub waits for: the listener reports when the question ended
        }
    }

    fun stop() {
        val recording = stage as? ClipStage.Recording ?: return
        stopAt?.cancel()
        val audio = try {
            recorder.stop()
        } catch (e: Exception) {
            stage = ClipStage.Idle
            notice = "Nothing was recorded. Try again, and speak a little longer."
            return
        }
        stage = when {
            audio.isEmpty() || recording.seconds < 1 -> {
                notice = "Too short. Hold on until you have said the whole question."
                ClipStage.Idle
            }
            audio.size > MAX_BYTES -> {
                notice = "Too long to save; record it again, shorter."
                ClipStage.Idle
            }
            else -> ClipStage.Review(audio, recording.seconds)
        }
    }

    fun micDenied() {
        notice = "Recording needs the microphone. Allow it in Settings → Apps → Nonna Family → Permissions."
    }

    fun playNew() {
        val review = stage as? ClipStage.Review ?: return
        play(review.audio)
    }

    fun playSaved() {
        val clip = saved ?: return
        val audio = try {
            Base64.getDecoder().decode(clip.base64)
        } catch (e: IllegalArgumentException) {
            notice = "The saved recording is damaged; record a new one."
            return
        }
        play(audio)
    }

    fun discard() {
        if (stage is ClipStage.Review) stage = ClipStage.Idle
    }

    fun save() {
        val review = stage as? ClipStage.Review ?: return
        stage = ClipStage.Saving
        viewModelScope.launch {
            try {
                repository.saveClip(homeId, NewClip(lang = language, mime = MIME, audio = review.audio))
                stage = ClipStage.Idle
                notice = "Saved. The listener phones play it once the hub sends it to them."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                stage = review // nothing lost: save again
                notice = "Not saved: ${e.message}"
            }
        }
    }

    fun delete() {
        if (saved == null || stage !is ClipStage.Idle) return
        stage = ClipStage.Saving
        viewModelScope.launch {
            try {
                repository.deleteClip(homeId)
                notice = "Deleted. The listener phones speak the question with the phone's voice again."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                notice = "Not deleted: ${e.message}"
            } finally {
                stage = ClipStage.Idle
            }
        }
    }

    override fun onCleared() {
        stopAt?.cancel()
        if (stage is ClipStage.Recording) recorder.cancel()
    }

    private fun play(audio: ByteArray) {
        if (playing || stage is ClipStage.Recording) return
        playing = true
        viewModelScope.launch {
            try {
                player.play(audio)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                notice = "Could not play it: ${e.message}"
            } finally {
                playing = false
            }
        }
    }

    companion object {
        const val MAX_SECONDS = 10

        /** docs/api-contract.md: `checkin_clip` clips are at most about 200 KB. 10 s is about 40 KB. */
        const val MAX_BYTES = 200_000

        /** AAC in an MP4 file, as the contract's `checkin_clip` example. */
        const val MIME = "audio/mp4"
    }
}
