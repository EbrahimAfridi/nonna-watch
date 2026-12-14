package app.nonnawatch.family

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.nonnawatch.family.data.FamilyRepository
import app.nonnawatch.family.data.SavedPhoto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

/** A picture the camera took, upright. CameraX, ML Kit and Android's Bitmap in the app, a fake in tests. */
interface Picture {
    val width: Int
    val height: Int

    /** The faces ML Kit finds in it; throws if it cannot look. */
    suspend fun faces(): List<FaceBox>

    /** The [crop] part of it, scaled to [size] × [size] pixels, as JPEG bytes. */
    suspend fun squareJpeg(crop: CropBox, size: Int): ByteArray
}

/** Where taking the photo is. */
sealed interface PhotoStage {
    data object Idle : PhotoStage

    /** The camera's preview shows, waiting for Capture. */
    data object Camera : PhotoStage

    /** ML Kit is looking for the face. */
    data object Checking : PhotoStage

    /** Cropped around the one face, not saved yet: save it, or take another. */
    class Review(val jpeg: ByteArray) : PhotoStage

    data object Saving : PhotoStage
}

/**
 * The family's photo of the person, shown at the top of the app. Taken with the camera, kept only
 * if ML Kit finds exactly one face, cropped to a square around it, and saved in the home as a small
 * JPEG (`homes/{id}.photo`, Path B).
 */
class PhotoViewModel(
    private val homeId: String,
    private val repository: FamilyRepository,
) : ViewModel() {

    var stage by mutableStateOf<PhotoStage>(PhotoStage.Idle)
        private set

    /** The photo saved in the home, or null. */
    var saved by mutableStateOf<SavedPhoto?>(null)
        private set

    /** The person's name, as the home calls them. */
    var name by mutableStateOf("")
        private set

    var notice by mutableStateOf<String?>(null)
        private set

    init {
        viewModelScope.launch {
            repository.home(homeId)
                .catch { notice = it.message ?: "the photo could not be read" }
                .collect { home ->
                    saved = home?.photo
                    name = home?.name.orEmpty()
                }
        }
    }

    /** Call once the camera permission is granted. */
    fun openCamera() {
        if (stage !is PhotoStage.Idle && stage !is PhotoStage.Review) return
        notice = null
        stage = PhotoStage.Camera
    }

    fun cameraDenied() {
        notice = "Taking a photo needs the camera. Allow it in Settings → Apps → Nonna Family → Permissions."
    }

    fun closeCamera() {
        if (stage is PhotoStage.Camera) stage = PhotoStage.Idle
    }

    fun captureFailed(reason: String) {
        if (stage !is PhotoStage.Camera) return
        notice = "The camera could not take the photo: $reason"
    }

    /** The camera took [picture]: keep it only with exactly one face, cropped around it. */
    fun check(picture: Picture) {
        if (stage !is PhotoStage.Camera) return
        stage = PhotoStage.Checking
        viewModelScope.launch {
            try {
                val faces = picture.faces()
                if (faces.size != 1) {
                    notice = if (faces.isEmpty()) {
                        "No face found. Hold the phone at eye level, in good light, and try again."
                    } else {
                        "${faces.size} faces found. Take the photo with only ${name.ifBlank { "the person" }} in it."
                    }
                    stage = PhotoStage.Camera
                    return@launch
                }
                val jpeg = picture.squareJpeg(squareAround(faces.single(), picture.width, picture.height), SIZE)
                notice = null
                stage = PhotoStage.Review(jpeg)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                notice = "The photo could not be checked: ${e.message}"
                stage = PhotoStage.Camera
            }
        }
    }

    fun discard() {
        if (stage is PhotoStage.Review) stage = PhotoStage.Idle
    }

    fun save() {
        val review = stage as? PhotoStage.Review ?: return
        stage = PhotoStage.Saving
        viewModelScope.launch {
            try {
                repository.savePhoto(homeId, review.jpeg)
                stage = PhotoStage.Idle
                notice = "Saved. Everyone in the family sees it at the top of the app."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                stage = review // nothing lost: save again
                notice = "Not saved: ${e.message}"
            }
        }
    }

    fun delete() {
        if (saved == null || stage !is PhotoStage.Idle) return
        stage = PhotoStage.Saving
        viewModelScope.launch {
            try {
                repository.deletePhoto(homeId)
                notice = "Deleted."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                notice = "Not deleted: ${e.message}"
            } finally {
                stage = PhotoStage.Idle
            }
        }
    }

    companion object {
        /** The saved photo's side in pixels: sharp at the top of the app, a few tens of KB as JPEG. */
        const val SIZE = 320
    }
}
