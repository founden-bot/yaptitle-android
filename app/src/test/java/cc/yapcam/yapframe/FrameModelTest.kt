package cc.yapcam.yapframe

import org.junit.Assert.assertEquals
import org.junit.Test

class FrameModelTest {
    @Test
    fun stepsSingleFramesAndComputesExactDimensions() {
        val next = FrameModel.stepFrame(1.0, 1, 30.0, 10.0)
        assertEquals(1.0333, next, 0.002)
        assertEquals(32, FrameModel.frameNumber(next, 30.0))

        // Cropping 1080x1920 vertical video to 16:9 keeps width 1080 and computes height 608
        val (w16, h16) = FrameModel.outputDimensions(1080, 1920, FrameCrop.Landscape16x9)
        assertEquals(1080, w16)
        assertEquals(608, h16)

        val (wSq, hSq) = FrameModel.outputDimensions(1080, 1920, FrameCrop.Square1x1)
        assertEquals(1080, wSq)
        assertEquals(1080, hSq)
    }

    @Test
    fun formatsPreciseTimestampsCleanly() {
        assertEquals("00:02.45", FrameModel.formatPreciseTime(2.45))
        assertEquals("01:05.00", FrameModel.formatPreciseTime(65.0))
    }
}
