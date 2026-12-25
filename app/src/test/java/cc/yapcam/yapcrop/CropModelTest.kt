package cc.yapcam.yapcrop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CropModelTest {
    @Test
    fun outputDimensionsMatchAspectAndRotation() {
        assertEquals(720 to 720, CropModel.outputSize(720, 1280, CropSettings(aspect = CropAspect.SQUARE_1X1)))
        assertEquals(720 to 900, CropModel.outputSize(720, 1280, CropSettings(aspect = CropAspect.PORTRAIT_4X5)))
        assertEquals(1280 to 720, CropModel.outputSize(720, 1280, CropSettings(aspect = CropAspect.WIDESCREEN_16X9, rotationDegrees = 90)))
    }

    @Test
    fun ndcCropStaysInValidBounds() {
        val ndc = CropModel.ndcCrop(720, 1280, CropSettings(aspect = CropAspect.SQUARE_1X1, zoom = 1.5f, panX = 0.5f, panY = -0.5f))
        assertTrue(ndc.left >= -1f && ndc.right <= 1f && ndc.left < ndc.right)
        assertTrue(ndc.bottom >= -1f && ndc.top <= 1f && ndc.bottom < ndc.top)
    }
}
