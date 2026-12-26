package cc.yapcam.yapgrid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GridModelTest {
    @Test
    fun slotRectsMatchSlotCountAndStayInsideCanvas() {
        for (lay in GridLayout.entries) {
            val rects = GridModel.slotRects(lay, 720f, 1280f, 8f)
            assertEquals(lay.slotCount, rects.size)
            for (r in rects) {
                assertTrue(r.left >= 0f && r.top >= 0f)
                assertTrue(r.right <= 720.1f && r.bottom <= 1280.1f)
                assertTrue(r.width() > 50f && r.height() > 50f)
            }
        }
    }

    @Test
    fun exportDimensionsAreSixteenAlignedAndCapped() {
        for (asp in GridAspect.entries) {
            val (w, h) = GridModel.exportDimensions(asp, 640)
            assertEquals(0, w % 16)
            assertEquals(0, h % 16)
            assertTrue(w <= 640 && h <= 640)
        }
    }

    @Test
    fun badgeSummaryIncludesLayoutAndAspect() {
        val s = GridSettings(layout = GridLayout.QUAD, aspect = GridAspect.SQUARE)
        assertEquals("2x2 grid · 1:1", s.badgeSummary())
    }
}
