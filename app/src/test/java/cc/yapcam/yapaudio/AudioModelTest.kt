package cc.yapcam.yapaudio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioModelTest {
    @Test
    fun formatClockAndPrecise() {
        assertEquals("0:09", AudioModel.formatClock(9.0))
        assertEquals("2:05", AudioModel.formatClock(125.0))
        assertEquals("1:01:05", AudioModel.formatClock(3665.0))
        assertEquals("0:12.4", AudioModel.formatPreciseClock(12.4))
    }

    @Test
    fun clampTrimEnforcesBoundsAndMinSpan() {
        val r = AudioModel.clampTrim(-2.0, 20.0, 10.0)
        assertEquals(0.0, r.startSec, 0.001)
        assertEquals(10.0, r.endSec, 0.001)

        val r2 = AudioModel.clampTrim(5.0, 5.1, 10.0, minSpan = 0.5)
        assertEquals(5.0, r2.startSec, 0.001)
        assertEquals(5.5, r2.endSec, 0.001)
    }

    @Test
    fun estimateBytesDifferentiatesWavAndM4a() {
        val m4a = AudioModel.estimateBytes(10.0, AudioFormat.M4A, 256)
        val wav = AudioModel.estimateBytes(10.0, AudioFormat.WAV, 256, 44100, 2)
        assertTrue("WAV should be much larger than 256 kbps M4A", wav > m4a * 4)
        assertEquals("1.7 MB", AudioModel.formatSize(wav))
    }

    @Test
    fun normalizeGainCapsAtMaxBoost() {
        assertEquals(1.0f, AudioModel.computeNormalizeGain(0.98f), 0.001f)
        val quiet = AudioModel.computeNormalizeGain(0.01f, maxBoostDb = 12.0)
        assertTrue("Boost should cap at ~+12 dB (3.98x)", quiet in 3.95f..4.01f)
    }

    @Test
    fun fadeEnvelopeRampsSmoothly() {
        assertEquals(0.0f, AudioModel.fadeMultiplier(0, 1000, 100), 0.001f)
        assertEquals(1.0f, AudioModel.fadeMultiplier(500, 1000, 100), 0.001f)
        assertTrue(AudioModel.fadeMultiplier(999, 1000, 100) < 0.05f)
    }

    @Test
    fun downsamplePeaksNormalizesOutput() {
        val bars = AudioModel.downsamplePeaks(floatArrayOf(0.1f, 0.5f, 0.25f, 0.05f), targetBins = 4)
        assertEquals(4, bars.size)
        assertEquals(1.0f, bars[1], 0.001f)
        assertTrue(bars.all { it in 0.08f..1.0f })
    }
}
