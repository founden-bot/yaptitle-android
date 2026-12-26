package cc.yapcam.yapmark

import org.junit.Assert.assertEquals
import org.junit.Test

class MarkModelTest {
    @Test
    fun clampsOpacityAndScale() {
        assertEquals(0.20f, MarkModel.clampOpacity(0.05f), 0.001f)
        assertEquals(1.00f, MarkModel.clampOpacity(1.50f), 0.001f)
        assertEquals(0.20f, MarkModel.clampScale(0.01f), 0.001f)
        assertEquals(1.00f, MarkModel.clampScale(2.00f), 0.001f)
    }

    @Test
    fun normalizesTextAndPercents() {
        assertEquals("@yapcam", MarkModel.effectiveText("   "))
        assertEquals("@studio", MarkModel.effectiveText("  @studio  "))
        assertEquals(80, MarkModel.opacityPercent(0.80f))
        assertEquals(50, MarkModel.scalePercent(0.50f))
        assertEquals("1080x1920", MarkModel.formatResolution(1080, 1920))
        assertEquals("1:05", MarkModel.formatTime(65.2))
    }
}
