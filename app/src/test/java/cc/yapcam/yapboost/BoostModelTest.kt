package cc.yapcam.yapboost

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class BoostModelTest {
    @Test
    fun softLimiterNeverExceedsCeiling() {
        val samples = listOf(-4.5f, -1.5f, -0.9f, 0.0f, 0.5f, 1.2f, 3.8f, 12.0f)
        for (s in samples) {
            val out = BoostModel.softLimit(s, ceiling = 0.891f)
            assertTrue("Expected |out| <= 0.891 for input $s, got $out", abs(out) <= 0.8911f)
        }
        // Small signals below threshold pass through untouched
        assertEquals(0.25f, BoostModel.softLimit(0.25f, ceiling = 0.891f), 1e-5f)
    }

    @Test
    fun autoGainTargetsMinus14DB() {
        assertEquals(12.0, BoostModel.recommendedAutoGain(-26.0), 0.01)
        assertEquals(0.0, BoostModel.recommendedAutoGain(-14.0), 0.01)
        assertEquals(24.0, BoostModel.recommendedAutoGain(-48.0), 0.01)
    }

    @Test
    fun gainBadgeAndPercentLabelsFormatCleanly() {
        assertEquals("+12 dB", BoostSettings(gainDB = 12.0).badgeSummary())
        assertEquals("398%", BoostSettings(gainDB = 12.0).percentLabel())
        assertEquals("0%", BoostSettings(muted = true).badgeSummary())
        assertEquals("0%", BoostSettings(muted = true).percentLabel())
    }
}
