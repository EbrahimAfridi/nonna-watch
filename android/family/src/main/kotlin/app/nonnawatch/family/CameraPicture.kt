package app.nonnawatch.family

import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.camera.core.ImageProxy
import androidx.core.graphics.scale
import app.nonnawatch.family.data.await
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A picture CameraX took, turned upright. ML Kit finds its faces on the phone, offline. */
class CameraPicture(private val bitmap: Bitmap) : Picture {
    override val width: Int get() = bitmap.width
    override val height: Int get() = bitmap.height

    override suspend fun faces(): List<FaceBox> {
        val detector = FaceDetection.getClient()
        try {
            return detector.process(InputImage.fromBitmap(bitmap, 0)).await()
                .map { face -> face.boundingBox.let { FaceBox(it.left, it.top, it.right, it.bottom) } }
        } finally {
            detector.close()
        }
    }

    override suspend fun squareJpeg(crop: CropBox, size: Int): ByteArray = withContext(Dispatchers.Default) {
        val square = Bitmap.createBitmap(bitmap, crop.left, crop.top, crop.size, crop.size)
        val scaled = square.scale(size, size)
        ByteArrayOutputStream().use { out ->
            scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
            out.toByteArray()
        }
    }

    companion object {
        private const val JPEG_QUALITY = 85

        /** The camera's image, which comes in the sensor's orientation, turned the way the phone was held. */
        fun from(image: ImageProxy): CameraPicture {
            val raw = image.toBitmap()
            val degrees = image.imageInfo.rotationDegrees
            if (degrees == 0) return CameraPicture(raw)
            val turn = Matrix().apply { postRotate(degrees.toFloat()) }
            return CameraPicture(Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, turn, true))
        }
    }
}
