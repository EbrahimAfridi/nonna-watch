package app.nonnawatch.family

import kotlin.math.roundToInt

/** A face ML Kit found, in the picture's pixels. It may reach past the picture's edges. */
data class FaceBox(val left: Int, val top: Int, val right: Int, val bottom: Int)

/** A square part of a picture, in its pixels, always inside the picture. */
data class CropBox(val left: Int, val top: Int, val size: Int)

/** How much bigger than the face the kept square is, so the hair and the chin fit. */
const val SQUARE_PER_FACE = 1.8f

/**
 * The square of a [width] × [height] picture to keep for [face]: centred on the face and
 * [SQUARE_PER_FACE] times its size, moved (not shrunk) to stay inside the picture, and at most the
 * picture's shorter side.
 */
fun squareAround(face: FaceBox, width: Int, height: Int): CropBox {
    val faceSize = maxOf(face.right - face.left, face.bottom - face.top)
    val size = (faceSize * SQUARE_PER_FACE).roundToInt().coerceIn(1, minOf(width, height))
    val centreX = (face.left + face.right) / 2
    val centreY = (face.top + face.bottom) / 2
    return CropBox(
        left = (centreX - size / 2).coerceIn(0, width - size),
        top = (centreY - size / 2).coerceIn(0, height - size),
        size = size,
    )
}
