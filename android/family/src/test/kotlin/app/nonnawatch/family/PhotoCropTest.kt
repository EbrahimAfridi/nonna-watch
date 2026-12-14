package app.nonnawatch.family

import org.junit.Assert.assertEquals
import org.junit.Test

class PhotoCropTest {
    @Test
    fun aFaceInTheMiddleKeepsASquareAroundItWithRoomForHairAndChin() {
        val crop = squareAround(FaceBox(left = 400, top = 300, right = 600, bottom = 500), width = 1000, height = 800)

        assertEquals(CropBox(left = 320, top = 220, size = 360), crop)
    }

    @Test
    fun aTallFaceIsMeasuredByItsLongerSide() {
        val crop = squareAround(FaceBox(left = 450, top = 250, right = 550, bottom = 450), width = 1000, height = 800)

        assertEquals(360, crop.size)
    }

    @Test
    fun aFaceNearTheEdgeMovesTheSquareInsideInsteadOfCuttingIt() {
        val atTopLeft = squareAround(FaceBox(left = 0, top = 0, right = 200, bottom = 200), width = 1000, height = 800)
        val atBottomRight = squareAround(FaceBox(left = 800, top = 600, right = 1000, bottom = 800), width = 1000, height = 800)

        assertEquals(CropBox(left = 0, top = 0, size = 360), atTopLeft)
        assertEquals(CropBox(left = 640, top = 440, size = 360), atBottomRight)
    }

    @Test
    fun aFaceReachingPastThePictureStillGivesASquareInsideIt() {
        val crop = squareAround(FaceBox(left = -50, top = -80, right = 150, bottom = 120), width = 1000, height = 800)

        assertEquals(CropBox(left = 0, top = 0, size = 360), crop)
    }

    @Test
    fun aFaceFillingThePictureKeepsTheWholeShorterSide() {
        val crop = squareAround(FaceBox(left = 100, top = 0, right = 900, bottom = 800), width = 1000, height = 800)

        assertEquals(CropBox(left = 100, top = 0, size = 800), crop)
    }
}
