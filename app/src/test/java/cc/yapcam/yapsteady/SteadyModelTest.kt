package cc.yapcam.yapsteady

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sin

class SteadyModelTest {

    @Test
    fun solveReducesHighFrequencyShakeWithoutBlackBorders() {
        val n = 120
        val times = DoubleArray(n) { it / 30.0 }
        // Slow smooth pan + strong high-frequency hand jitter
        val rawX = DoubleArray(n) { i -> 0.001 * i + 0.03 * sin(i * 1.1) }
        val rawY = DoubleArray(n) { i -> 0.025 * sin(i * 1.45) }
        val track = MotionTrack(fps = 30.0, width = 1080, height = 1920, times = times, rawX = rawX, rawY = rawY)

        val balanced = SteadyEngine.solve(track, SteadySettings(preset = SmoothPreset.BALANCED))
        assertTrue("Expected >70% shake reduction, got ${balanced.shakeReductionPercent}", balanced.shakeReductionPercent >= 70)
        assertTrue("Zoom must stay within maxZoom", balanced.zoom <= 1.221f)
        // Verify edge safety: for every frame, |shift| <= (zoom - 1)/2
        val maxMargin = (balanced.zoom - 1.0) / 2.0 + 1e-4
        for (i in 0 until n) {
            assertTrue("shiftX[$i] exceeds zoom margin", abs(balanced.shiftX[i]) <= maxMargin)
            assertTrue("shiftY[$i] exceeds zoom margin", abs(balanced.shiftY[i]) <= maxMargin)
        }
        assertEquals(48, balanced.rawWave.size)
        assertEquals(48, balanced.smoothWave.size)
    }

    @Test
    fun tripodLockStabilizesStationaryDrift() {
        val n = 90
        val times = DoubleArray(n) { it / 30.0 }
        val rawX = DoubleArray(n) { i -> 0.015 * sin(i * 0.25) + 0.01 * sin(i * 1.3) }
        val rawY = DoubleArray(n) { i -> 0.015 * sin(i * 0.3) }
        val track = MotionTrack(fps = 30.0, width = 1080, height = 1920, times = times, rawX = rawX, rawY = rawY)

        val locked = SteadyEngine.solve(track, SteadySettings(preset = SmoothPreset.CINEMA, smoothness = 0.92f, maxZoom = 1.32f, lockFrame = true))
        assertTrue("Tripod lock should cut shake >80%", locked.shakeReductionPercent >= 80)
    }

    @Test
    fun pyramidalBlockMatchingRecoversSyntheticShift() {
        val w = 96
        val h = 96
        val prev = ByteArray(w * h)
        val cur = ByteArray(w * h)
        val trueDx = 5
        val trueDy = -3
        fun pattern(x: Int, y: Int): Int {
            val v = 128.0 + 60.0 * sin(x * 0.27) * sin(y * 0.23) + 40.0 * sin((x + y) * 0.19)
            return v.toInt().coerceIn(0, 255)
        }
        for (y in 0 until h) {
            for (x in 0 until w) {
                prev[y * w + x] = pattern(x, y).toByte()
                cur[y * w + x] = pattern(x - trueDx, y - trueDy).toByte()
            }
        }
        val prevC = SteadyEngine.downsampleHalf(prev, w, h)
        val curC = SteadyEngine.downsampleHalf(cur, w, h)
        val (ox, oy) = SteadyEngine.estimateShift(prev, prevC, cur, curC, w, h, w / 2, h / 2)
        assertTrue("Expected ox near $trueDx, got $ox", abs(ox - trueDx) < 0.6)
        assertTrue("Expected oy near $trueDy, got $oy", abs(oy - trueDy) < 0.6)
    }

    @Test
    fun settingsAndMotionTrackRoundTripJson() {
        val s = SteadySettings(preset = SmoothPreset.CINEMA, smoothness = 0.91f, maxZoom = 1.30f, lockFrame = true)
        val s2 = SteadySettings.of(s.json())
        assertEquals(s, s2)

        val t = MotionTrack(30.0, 1080, 1920, doubleArrayOf(0.0, 0.033), doubleArrayOf(0.0, 0.01), doubleArrayOf(0.0, -0.02))
        val t2 = MotionTrack.of(t.json())
        assertEquals(t.times.size, t2.times.size)
        assertEquals(0.01, t2.rawX[1], 1e-9)
        assertEquals(-0.02, t2.rawY[1], 1e-9)
    }
}
