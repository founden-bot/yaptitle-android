package cc.yapcam.yapjoin

import org.junit.Assert.assertEquals
import org.junit.Test

class JoinModelTest {
    private val c1 = ClipItem("1", "A", "a.mp4", "a.jpg", 6.0, 1080, 1920, 1_500_000)
    private val c2 = ClipItem("2", "B", "b.mp4", "b.jpg", 8.0, 1920, 1080, 2_500_000)

    @Test
    fun totalDurationMatchesCutAndFade() {
        assertEquals(14.0, JoinModel.totalDuration(listOf(c1, c2), JoinSettings(transition = JoinTransition.CUT)), 0.01)
        assertEquals(13.65, JoinModel.totalDuration(listOf(c1, c2), JoinSettings(transition = JoinTransition.FADE)), 0.01)
    }

    @Test
    fun targetCanvasMatchesAspect() {
        assertEquals(1080 to 1920, JoinModel.targetCanvas(listOf(c1, c2), JoinAspect.MATCH_FIRST))
        assertEquals(1920 to 1080, JoinModel.targetCanvas(listOf(c1, c2), JoinAspect.LANDSCAPE_16X9))
        assertEquals(1080 to 1080, JoinModel.targetCanvas(listOf(c1, c2), JoinAspect.SQUARE_1X1))
    }

    @Test
    fun formatsBytesCleanly() {
        assertEquals("1.5 MB", JoinModel.formatBytes(1_500_000))
        assertEquals("500 KB", JoinModel.formatBytes(500_000))
    }
}
