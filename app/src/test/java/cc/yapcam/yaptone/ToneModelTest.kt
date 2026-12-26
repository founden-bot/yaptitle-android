package cc.yapcam.yaptone

import org.junit.Assert.assertEquals
import org.junit.Test

class ToneModelTest {
    @Test
    fun clampsExposureAndSaturation() {
        assertEquals(-1.5, ToneModel.clampExposure(-3.0), 0.001)
        assertEquals(1.5, ToneModel.clampExposure(4.0), 0.001)
        assertEquals(0.0, ToneModel.clampSaturation(-0.5), 0.001)
        assertEquals(1.8, ToneModel.clampSaturation(3.0), 0.001)
    }

    @Test
    fun formatsExposureAndPercent() {
        assertEquals("+0.6 EV", ToneModel.formatExposure(0.6))
        assertEquals("+24%", ToneModel.formatPercent(1.24))
    }

    @Test
    fun noirPresetDesaturatesCompletely() {
        assertEquals(0.0, ColorLook.NOIR.preset().saturation, 0.001)
    }
}
