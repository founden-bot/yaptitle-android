package cc.yapcam.yaprewind

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RewindModelTest {
    @Test
    fun outputDurationScalesWithModeAndSpeed() {
        val rev = RewindSettings(direction = RewindDirection.REVERSE, speed = 1.0, startFraction = 0.0, endFraction = 1.0)
        assertEquals(6.0, RewindModel.outputDuration(6.0, rev), 0.01)

        val boom = RewindSettings(direction = RewindDirection.BOOMERANG, speed = 2.0, startFraction = 0.0, endFraction = 1.0)
        assertEquals(6.0, RewindModel.outputDuration(6.0, boom), 0.01)

        val trimmed = RewindSettings(direction = RewindDirection.REWIND_PLAY, speed = 0.5, startFraction = 0.25, endFraction = 0.75)
        assertEquals(12.0, RewindModel.outputDuration(6.0, trimmed), 0.01)
    }

    @Test
    fun reverseTimestampsGoBackwards() {
        val ts = RewindModel.frameTimestampsUs(4.0, RewindSettings(direction = RewindDirection.REVERSE), fps = 10)
        assertTrue(ts.size >= 10)
        assertTrue(ts.first() > ts.last())
    }

    @Test
    fun boomerangTimestampsGoForwardThenBack() {
        val ts = RewindModel.frameTimestampsUs(4.0, RewindSettings(direction = RewindDirection.BOOMERANG), fps = 10)
        assertTrue(ts.first() < ts[ts.size / 2])
        assertTrue(ts[ts.size / 2] > ts.last())
    }

    @Test
    fun pcmReversesStereoFramesCleanly() {
        val input = shortArrayOf(10, 20, 30, 40, 50, 60)
        val reversed = RewindModel.transformPcm(input, channels = 2, RewindDirection.REVERSE, RewindAudioMode.REVERSE, 1.0)
        assertArrayEquals(shortArrayOf(50, 60, 30, 40, 10, 20), reversed)
    }

    @Test
    fun pcmMutesWhenRequested() {
        val input = shortArrayOf(10, 20, 30, 40)
        val muted = RewindModel.transformPcm(input, channels = 2, RewindDirection.REVERSE, RewindAudioMode.MUTE, 1.0)
        assertEquals(0, muted.size)
    }
}
