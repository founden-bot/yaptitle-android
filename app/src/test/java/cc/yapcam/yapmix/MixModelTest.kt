package cc.yapcam.yapmix

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MixModelTest {
    @Test
    fun fadeGainRampsAtEdgesAndStaysUnityInMiddle() {
        assertEquals(0f, MixModel.fadeGain(0.0, 4.0, true), 0.001f)
        assertEquals(1f, MixModel.fadeGain(2.0, 4.0, true), 0.001f)
        assertEquals(0f, MixModel.fadeGain(4.0, 4.0, true), 0.001f)
        assertEquals(1f, MixModel.fadeGain(0.0, 4.0, false), 0.001f)
    }

    @Test
    fun mixSampleClampsAndAppliesPresets() {
        val clipped = MixModel.mixSample(30000, 30000, 1f, 1f, 1f)
        assertEquals(32767.toShort(), clipped)
        val replaced = MixModel.mixSample(20000, 10000, 0f, 1f, 1f)
        assertEquals(10000.toShort(), replaced)
    }

    @Test
    fun badgeSummaryReflectsTrackAndMusicPercent() {
        val s = MixSettings(track = BuiltInTrack.PULSE).withPreset(MixPreset.REPLACE)
        assertEquals(MixPreset.REPLACE, s.activePreset())
        assertTrue(s.badgeSummary().contains("Upbeat Pulse"))
        assertTrue(s.badgeSummary().contains("100%"))
    }
}
