package app.nonnawatch.family

import app.nonnawatch.family.data.DataProblem
import app.nonnawatch.family.data.Home
import app.nonnawatch.family.data.SavedClip
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ClipViewModelTest {
    private val rome: ZoneId = ZoneId.of("Europe/Rome")
    private val now = ZonedDateTime.of(2026, 11, 29, 14, 30, 0, 0, rome).toInstant().toEpochMilli()
    private val repository = FakeRepository()
    private val recorder = FakeRecorder()
    private val player = FakePlayer()

    private fun home(clip: SavedClip? = null, languages: List<String> = listOf("it", "en")) =
        Home("maria", "Maria", "Europe/Rome", languages, emptyMap(), emptyList(), clip)

    private fun TestScope.viewModel(): ClipViewModel {
        val viewModel = ClipViewModel("maria", repository, recorder, player, clock = { now }, zone = rome)
        repository.homeDoc.tryEmit(home())
        runCurrent()
        return viewModel
    }

    /** Records [seconds] and stops. */
    private fun TestScope.recordFor(viewModel: ClipViewModel, seconds: Int) {
        viewModel.record()
        advanceTimeBy(seconds * 1_000L)
        runCurrent()
        viewModel.stop()
    }

    @Before
    fun useTestMainThread() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun restoreMainThread() {
        Dispatchers.resetMain()
    }

    @Test
    fun recordListenSaveInTheHomesFirstLanguage() = runTest {
        val viewModel = viewModel()
        assertNull(viewModel.savedText)

        viewModel.record()
        assertTrue(recorder.recordingNow)
        advanceTimeBy(3_000)
        runCurrent()
        assertEquals(ClipStage.Recording(3), viewModel.stage)
        viewModel.stop()

        val review = viewModel.stage as ClipStage.Review
        assertEquals(3, review.seconds)
        viewModel.playNew()
        assertTrue(viewModel.playing)
        player.done.complete(Unit)
        assertFalse(viewModel.playing)

        viewModel.save()

        val saved = repository.savedClips.single()
        assertEquals("it", saved.lang)
        assertEquals("audio/mp4", saved.mime)
        assertArrayEquals(recorder.recording, saved.audio)
        assertEquals(ClipStage.Idle, viewModel.stage)
        assertEquals("Saved. The listener phones play it once the hub sends it to them.", viewModel.notice)
    }

    @Test
    fun recordingStopsByItselfAfterTenSeconds() = runTest {
        val viewModel = viewModel()

        viewModel.record()
        advanceTimeBy(10_000)
        runCurrent()

        assertFalse(recorder.recordingNow)
        assertEquals(10, (viewModel.stage as ClipStage.Review).seconds)
    }

    @Test
    fun underASecondIsTooShort() = runTest {
        val viewModel = viewModel()

        recordFor(viewModel, seconds = 0)

        assertEquals(ClipStage.Idle, viewModel.stage)
        assertEquals("Too short. Hold on until you have said the whole question.", viewModel.notice)
    }

    @Test
    fun aMicrophoneThatWillNotStartOrRecordSaysSo() = runTest {
        val viewModel = viewModel()

        recorder.startProblem = IllegalStateException("in use by another app")
        viewModel.record()
        assertEquals(ClipStage.Idle, viewModel.stage)
        assertEquals("The microphone could not start: in use by another app", viewModel.notice)

        recorder.startProblem = null
        recorder.stopProblem = RuntimeException("stop failed")
        recordFor(viewModel, seconds = 2)
        assertEquals(ClipStage.Idle, viewModel.stage)
        assertEquals("Nothing was recorded. Try again, and speak a little longer.", viewModel.notice)
    }

    @Test
    fun aRecordingTooBigForTheHomeIsRefused() = runTest {
        recorder.recording = ByteArray(ClipViewModel.MAX_BYTES + 1)
        val viewModel = viewModel()

        recordFor(viewModel, seconds = 5)

        assertEquals(ClipStage.Idle, viewModel.stage)
        assertEquals("Too long to save; record it again, shorter.", viewModel.notice)
    }

    @Test
    fun theLimitIsTheContracts200KB() = runTest {
        val viewModel = viewModel()

        recorder.recording = ByteArray(200_000)
        recordFor(viewModel, seconds = 5)
        assertEquals(200_000, (viewModel.stage as ClipStage.Review).audio.size) // exactly 200 KB: kept

        viewModel.discard()
        recorder.recording = ByteArray(200_001)
        recordFor(viewModel, seconds = 5)
        assertEquals(ClipStage.Idle, viewModel.stage) // one byte more: refused
        assertEquals("Too long to save; record it again, shorter.", viewModel.notice)
    }

    @Test
    fun aRefusedSaveKeepsTheRecording() = runTest {
        val viewModel = viewModel()
        recordFor(viewModel, seconds = 2)
        repository.clipProblem = DataProblem("Firestore refused: this account is not in the home's memberEmails")

        viewModel.save()

        assertTrue(viewModel.stage is ClipStage.Review)
        assertEquals("Not saved: Firestore refused: this account is not in the home's memberEmails", viewModel.notice)
    }

    @Test
    fun discardThrowsTheNewOneAway() = runTest {
        val viewModel = viewModel()
        recordFor(viewModel, seconds = 2)

        viewModel.discard()

        assertEquals(ClipStage.Idle, viewModel.stage)
        assertTrue(repository.savedClips.isEmpty())
    }

    @Test
    fun theSavedOneCanBePlayedAndDeleted() = runTest {
        val audio = byteArrayOf(0, 0, 0, 32, 102, 116, 121, 112)
        val viewModel = viewModel()
        repository.homeDoc.emit(home(SavedClip("it", "audio/mp4", Base64.getEncoder().encodeToString(audio), recordedAtMs = now - 60_000)))

        assertEquals("Recorded Today 14:29", viewModel.savedText)
        viewModel.playSaved()
        assertArrayEquals(audio, player.played.single())
        player.done.complete(Unit)

        viewModel.delete()
        assertEquals(1, repository.clipDeletes)
        assertEquals("Deleted. The listener phones speak the question with the phone's voice again.", viewModel.notice)
    }

    @Test
    fun aDamagedSavedOneSaysSo() = runTest {
        val viewModel = viewModel()
        repository.homeDoc.emit(home(SavedClip("it", "audio/mp4", "not base64!", recordedAtMs = null)))

        assertEquals("Recorded", viewModel.savedText)
        viewModel.playSaved()

        assertTrue(player.played.isEmpty())
        assertEquals("The saved recording is damaged; record a new one.", viewModel.notice)
    }

    @Test
    fun theQuestionIsInTheHomesFirstLanguage() = runTest {
        val viewModel = viewModel()
        repository.homeDoc.emit(home(languages = listOf("bs", "it")))
        assertEquals("bs", viewModel.language)

        recordFor(viewModel, seconds = 2)
        viewModel.save()
        assertEquals("bs", repository.savedClips.single().lang)
    }
}
