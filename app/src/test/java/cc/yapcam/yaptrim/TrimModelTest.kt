package cc.yapcam.yaptrim

import org.junit.Assert.assertEquals
import org.junit.Test

class TrimModelTest {
    @Test
    fun keepSelectionReturnsSingleRange() {
        val settings = TrimSettings(mode = TrimMode.Keep, startSeconds = 1.0, endSeconds = 4.5)
        val segs = TrimModel.keptSegments(6.0, settings)
        assertEquals(1, segs.size)
        assertEquals(1.0, segs[0].startSeconds, 0.001)
        assertEquals(4.5, segs[0].endSeconds, 0.001)
        assertEquals(3.5, TrimModel.outputDuration(6.0, settings), 0.001)
        assertEquals(2.5, TrimModel.removedDuration(6.0, settings), 0.001)
    }

    @Test
    fun cutMiddleReturnsTwoCleanHalves() {
        val settings = TrimSettings(mode = TrimMode.CutMiddle, startSeconds = 1.5, endSeconds = 3.5)
        val segs = TrimModel.keptSegments(6.0, settings)
        assertEquals(2, segs.size)
        assertEquals(0.0, segs[0].startSeconds, 0.001)
        assertEquals(1.5, segs[0].endSeconds, 0.001)
        assertEquals(3.5, segs[1].startSeconds, 0.001)
        assertEquals(6.0, segs[1].endSeconds, 0.001)
        assertEquals(4.0, TrimModel.outputDuration(6.0, settings), 0.001)
        assertEquals(2.0, TrimModel.removedDuration(6.0, settings), 0.001)
    }

    @Test
    fun formatsTimestampsCleanly() {
        assertEquals("0:04.2", TrimModel.formatTime(4.2))
        assertEquals("1:05.0", TrimModel.formatTime(65.0))
    }
}
