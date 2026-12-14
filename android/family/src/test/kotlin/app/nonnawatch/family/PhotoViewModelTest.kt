package app.nonnawatch.family

import app.nonnawatch.family.data.DataProblem
import app.nonnawatch.family.data.Home
import app.nonnawatch.family.data.SavedPhoto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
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

/** A camera picture whose faces the test chooses; its JPEG is three made-up bytes. */
private class FakePicture(
    private val found: List<FaceBox> = listOf(FaceBox(left = 400, top = 300, right = 600, bottom = 500)),
    private val problem: Exception? = null,
    override val width: Int = 1000,
    override val height: Int = 800,
) : Picture {
    var looked = false
    var cropped: CropBox? = null
    var size: Int? = null

    override suspend fun faces(): List<FaceBox> {
        looked = true
        problem?.let { throw it }
        return found
    }

    override suspend fun squareJpeg(crop: CropBox, size: Int): ByteArray {
        cropped = crop
        this.size = size
        return JPEG
    }

    companion object {
        val JPEG = byteArrayOf(-1, -40, -1)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class PhotoViewModelTest {
    private val repository = FakeRepository()

    private fun home(photo: SavedPhoto? = null) =
        Home("maria", "Maria", "Europe/Rome", listOf("it"), emptyMap(), emptyList(), photo = photo)

    private fun TestScope.viewModel(home: Home = home()): PhotoViewModel {
        val viewModel = PhotoViewModel("maria", repository)
        repository.homeDoc.tryEmit(home)
        runCurrent()
        return viewModel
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
    fun oneFaceIsCroppedAroundThenSaved() = runTest {
        val viewModel = viewModel()
        val picture = FakePicture()

        viewModel.openCamera()
        viewModel.check(picture)

        assertEquals(CropBox(left = 320, top = 220, size = 360), picture.cropped)
        assertEquals(PhotoViewModel.SIZE, picture.size)
        assertArrayEquals(FakePicture.JPEG, (viewModel.stage as PhotoStage.Review).jpeg)

        viewModel.save()

        assertArrayEquals(FakePicture.JPEG, repository.savedPhotos.single())
        assertEquals(PhotoStage.Idle, viewModel.stage)
        assertEquals("Saved. Everyone in the family sees it at the top of the app.", viewModel.notice)
    }

    @Test
    fun noFaceGoesBackToTheCamera() = runTest {
        val viewModel = viewModel()

        viewModel.openCamera()
        viewModel.check(FakePicture(found = emptyList()))

        assertEquals(PhotoStage.Camera, viewModel.stage)
        assertEquals("No face found. Hold the phone at eye level, in good light, and try again.", viewModel.notice)
    }

    @Test
    fun twoFacesGoBackToTheCameraAndSayWhoShouldBeInIt() = runTest {
        val viewModel = viewModel()

        viewModel.openCamera()
        viewModel.check(FakePicture(found = listOf(FaceBox(0, 0, 100, 100), FaceBox(500, 0, 600, 100))))

        assertEquals(PhotoStage.Camera, viewModel.stage)
        assertEquals("2 faces found. Take the photo with only Maria in it.", viewModel.notice)
    }

    @Test
    fun aPictureThatCannotBeCheckedGoesBackToTheCamera() = runTest {
        val viewModel = viewModel()

        viewModel.openCamera()
        viewModel.check(FakePicture(problem = IllegalStateException("model not ready")))

        assertEquals(PhotoStage.Camera, viewModel.stage)
        assertEquals("The photo could not be checked: model not ready", viewModel.notice)
    }

    @Test
    fun aPictureArrivingAfterCancelIsIgnored() = runTest {
        val viewModel = viewModel()
        val picture = FakePicture()

        viewModel.openCamera()
        viewModel.closeCamera()
        viewModel.check(picture)

        assertEquals(PhotoStage.Idle, viewModel.stage)
        assertFalse(picture.looked)
    }

    @Test
    fun aFailedSaveKeepsThePhotoToSaveAgain() = runTest {
        val viewModel = viewModel()
        repository.photoProblem = DataProblem("Firestore cannot be reached; check the internet")

        viewModel.openCamera()
        viewModel.check(FakePicture())
        viewModel.save()

        assertArrayEquals(FakePicture.JPEG, (viewModel.stage as PhotoStage.Review).jpeg)
        assertEquals("Not saved: Firestore cannot be reached; check the internet", viewModel.notice)
    }

    @Test
    fun theSavedPhotoAndTheNameComeFromTheHomeAndCanBeDeleted() = runTest {
        val viewModel = viewModel(home(photo = SavedPhoto("/9j/", takenAtMs = 1L)))

        assertEquals(SavedPhoto("/9j/", takenAtMs = 1L), viewModel.saved)
        assertEquals("Maria", viewModel.name)

        viewModel.delete()

        assertEquals(1, repository.photoDeletes)
        assertEquals(PhotoStage.Idle, viewModel.stage)
    }

    @Test
    fun withoutAPhotoThereIsNothingToDelete() = runTest {
        val viewModel = viewModel()

        viewModel.delete()

        assertNull(viewModel.saved)
        assertEquals(0, repository.photoDeletes)
    }

    @Test
    fun aRefusedCameraSaysWhereToAllowIt() = runTest {
        val viewModel = viewModel()

        viewModel.cameraDenied()

        assertEquals(PhotoStage.Idle, viewModel.stage)
        assertTrue(viewModel.notice!!.startsWith("Taking a photo needs the camera."))
    }
}
