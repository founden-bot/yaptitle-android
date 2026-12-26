package cc.yapcam.yapslide

import org.junit.Assert.assertEquals
import org.junit.Test

class SlideModelTest {
    @Test
    fun clampsSecondsPerSlide() {
        assertEquals(1.0, SlideModel.clampSeconds(0.2), 0.001)
        assertEquals(5.0, SlideModel.clampSeconds(9.0), 0.001)
        assertEquals(2.5, SlideModel.clampSeconds(2.4), 0.001)
    }

    @Test
    fun computesTotalDurationWithAndWithoutOverlap() {
        assertEquals(8.0, SlideModel.totalDuration(4, 2.0, SlideTransition.CUT), 0.001)
        assertEquals(6.65, SlideModel.totalDuration(4, 2.0, SlideTransition.CROSSFADE), 0.01)
    }

    @Test
    fun formatsDurationCleanly() {
        assertEquals("8.0s", SlideModel.formatDuration(8.0))
        assertEquals("1:05", SlideModel.formatDuration(65.0))
    }
}
