package cc.yapcam.yapshrink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShrinkModelTest {

    @Test
    fun balancedAndTinyShrinkLarge4KVideoWithoutUpscaling() {
        val sourceBytes = 120_000_000L // 120 MB for 30s 4K clip
        val balanced = ShrinkPlanner.plan(sourceBytes, 30.0, 2160, 3840, ShrinkSettings(preset = ShrinkPreset.BALANCED, resolution = ResolutionCap.P1080))
        assertEquals(1080, balanced.outputWidth)
        assertEquals(1920, balanced.outputHeight)
        assertTrue("Expected >50% savings, got ${balanced.savedPercent}", balanced.savedPercent >= 50)
        assertTrue("Output must be smaller than source", balanced.estimatedBytes < sourceBytes)

        val tiny = ShrinkPlanner.plan(sourceBytes, 30.0, 2160, 3840, ShrinkSettings(preset = ShrinkPreset.TINY, resolution = ResolutionCap.P720, quality = 0.25f))
        assertEquals(720, tiny.outputWidth)
        assertEquals(1280, tiny.outputHeight)
        assertTrue("Tiny should be smaller than Balanced", tiny.estimatedBytes < balanced.estimatedBytes)
    }

    @Test
    fun targetMBModeComputesBitrateUnderLimit() {
        val sourceBytes = 80_000_000L // 80 MB for 20s 1080p clip
        val target = ShrinkPlanner.plan(sourceBytes, 20.0, 1080, 1920, ShrinkSettings(preset = ShrinkPreset.TARGET, resolution = ResolutionCap.P720, targetMB = 10f))
        assertTrue("Estimated bytes ${target.estimatedBytes} should be near/under 10.5 MB", target.estimatedBytes <= 10_500_000L)
        assertTrue("Expected >80% saved", target.savedPercent >= 80)
    }

    @Test
    fun neverUpscalesSmallSourceVideo() {
        val plan = ShrinkPlanner.plan(5_000_000L, 10.0, 480, 854, ShrinkSettings(preset = ShrinkPreset.SHARP, resolution = ResolutionCap.P1080))
        assertEquals(480, plan.outputWidth)
        assertEquals(854, plan.outputHeight)
    }

    @Test
    fun settingsRoundTripJson() {
        val s = ShrinkSettings(preset = ShrinkPreset.TARGET, resolution = ResolutionCap.P720, codec = VideoCodecChoice.H264, quality = 0.42f, targetMB = 16.5f)
        val s2 = ShrinkSettings.of(s.json())
        assertEquals(s, s2)
    }
}
