package cc.yapcam.yapspeed

import org.junit.Assert.assertEquals
import org.junit.Test

class SpeedModelTest {
    @Test
    fun wholeVideoOutputDuration() {
        assertEquals(5.0, SpeedModel.outputDuration(10.0, SpeedSettings(rate = 2.0f)), 0.001)
        assertEquals(20.0, SpeedModel.outputDuration(10.0, SpeedSettings(rate = 0.5f)), 0.001)
        assertEquals(40.0, SpeedModel.outputDuration(10.0, SpeedSettings(rate = 0.25f)), 0.001)
        assertEquals(1.25, SpeedModel.outputDuration(10.0, SpeedSettings(rate = 8.0f)), 0.001)
    }

    @Test
    fun rangeSpeedOutputDuration() {
        val s = SpeedSettings(rate = 0.5f, useRange = true, rangeStart = 0.2f, rangeEnd = 0.6f)
        // 2s normal + 4s at 0.5x (=8s) + 4s normal = 14s
        assertEquals(14.0, SpeedModel.outputDuration(10.0, s), 0.001)
    }

    @Test
    fun formatRateAndClamping() {
        assertEquals("0.25x", SpeedModel.formatRate(0.1f))
        assertEquals("0.5x", SpeedModel.formatRate(0.5f))
        assertEquals("0.75x", SpeedModel.formatRate(0.75f))
        assertEquals("2x", SpeedModel.formatRate(2.0f))
        assertEquals("8x", SpeedModel.formatRate(12.0f))
    }
}
