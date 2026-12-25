package cc.yapcam.yapclear

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Unit checks for loudness leveling, waveform bars, and mix serialization. */
class LevelsTest {
    @Test fun eveningLiftsQuietSpeechWithoutClippingPeaks() {
        val n = 60 // 3 seconds at 20 Hz
        val voice = FloatArray(n) { if (it in 10..50) 0.03f else 0.0005f }
        val rest = FloatArray(n) { 0.001f }
        val peak = FloatArray(n) { if (it == 30) 0.5f else 0.05f }
        val gains = Levels(voice, rest, peak).evening()
        assertEquals(n, gains.size)
        // Quiet speech (~0.03 RMS) should be lifted toward target 0.126 (about 4.2x) away from the loud peak
        assertTrue("expected lift > 3x, got ${gains[15]}", gains[15] > 3.0f)
        // Near peak 0.5 at index 30, gain must stay <= 0.89 / 0.5 = 1.78
        assertTrue("expected peak cap <= 1.85, got ${gains[30]}", gains[30] <= 1.85f)
        // Never exceeds max 8.0 or drops below 0.5
        assertTrue(gains.all { it in 0.5f..8.0f })
    }

    @Test fun silentTrackProducesUnitGainAndFlagsSilent() {
        val lvl = Levels(FloatArray(20) { 0.001f }, FloatArray(20) { 0.05f }, FloatArray(20) { 0.05f })
        assertTrue(lvl.isSilent)
        val gains = lvl.evening()
        assertTrue(gains.all { it == 1f })
    }

    @Test fun barsReflectNoiseReduction() {
        val lvl = Levels(
            voice = FloatArray(40) { if (it % 4 < 2) 0.2f else 0.001f },
            rest = FloatArray(40) { 0.15f },
            peak = FloatArray(40) { 0.35f },
        )
        assertFalse(lvl.isSilent)
        val bars = lvl.bars(20)
        assertEquals(20, bars.size)
        assertTrue(bars.all { it.before >= it.after - 0.001f })
        assertTrue(bars.any { it.before - it.after > 0.2f })
    }

    @Test fun gainInterpolationIsSmooth() {
        val lvl = Levels(FloatArray(3) { 0.05f }, FloatArray(3), FloatArray(3) { 0.1f })
        val g = floatArrayOf(1f, 3f, 3f)
        assertEquals(1f, lvl.gainAt(g, 0L), 0.001f)
        assertEquals(2f, lvl.gainAt(g, Levels.WINDOW / 2L), 0.01f)
        assertEquals(3f, lvl.gainAt(g, Levels.WINDOW.toLong()), 0.001f)
    }

    @Test fun meterComputesRmsAndPeakPerWindow() {
        val meter = Levels.Meter(channels = 1)
        val voice = FloatArray(Levels.WINDOW) { 0.25f }
        val rest = FloatArray(Levels.WINDOW) { 0.1f }
        meter.hear(voice, rest, Levels.WINDOW)
        val lvl = meter.finish()
        assertEquals(1, lvl.voice.size)
        assertEquals(0.25f, lvl.voice[0], 0.001f)
        assertEquals(0.1f, lvl.rest[0], 0.001f)
        assertEquals(0.35f, lvl.peak[0], 0.001f)
    }
}
