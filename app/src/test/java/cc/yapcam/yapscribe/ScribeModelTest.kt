package cc.yapcam.yapscribe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScribeModelTest {
    @Test
    fun segmentsGroupWordsAndFormatExports() {
        val words = listOf(
            Word("Hello", 0.0, 0.4, true),
            Word("world.", 0.45, 0.9, true),
            Word("Second", 2.4, 2.8, true),
            Word("line.", 2.85, 3.3, true),
        )
        val segs = ScribeModel.segments(words)
        assertEquals(2, segs.size)
        assertEquals("Hello world.", segs[0].text)
        assertEquals("Second line.", segs[1].text)
        assertEquals(4, ScribeModel.wordCount(segs))

        val srt = ScribeModel.render(ExportFormat.SRT, "Clip", "English", segs)
        assertTrue(srt.contains("00:00:00,000 --> 00:00:00,900"))
        assertTrue(srt.contains("Hello world."))

        val vtt = ScribeModel.render(ExportFormat.VTT, "Clip", "English", segs)
        assertTrue(vtt.startsWith("WEBVTT"))
        assertTrue(vtt.contains("00:00:02.400 --> 00:00:03.300"))

        val md = ScribeModel.render(ExportFormat.MARKDOWN, "Interview", "English", segs)
        assertTrue(md.contains("# Interview"))
        assertTrue(md.contains("**[0:00]** Hello world."))

        assertEquals(listOf(segs[1].id), ScribeModel.matchingIds("second", segs))
        assertEquals(segs[1].id, ScribeModel.activeSegmentId(2.6, segs))
    }
}
