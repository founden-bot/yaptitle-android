package cc.yapcam.yapgif

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class GifModelTest {
    @Test
    fun bounceModeMirrorsInnerFrames() {
        val settings = GifSettings(startSeconds = 0.0, endSeconds = 1.0, fps = 10, loopMode = GifLoopMode.Bounce)
        val times = GifModel.sampleTimes(3.0, settings)
        assertEquals(18, times.size)
        assertEquals(0.0, times.first(), 0.001)
        assertTrue(times[9] > times[8])
        assertTrue(times.last() < times[9])
    }

    @Test
    fun encodesValidGif89aBytes() {
        val baos = ByteArrayOutputStream()
        val enc = GifEncoder(baos, 16, 16)
        val px = IntArray(16 * 16) { 0xFFFF5757.toInt() }
        enc.addFrame(px, 8)
        enc.addFrame(IntArray(16 * 16) { 0xFF16090A.toInt() }, 8)
        enc.finish()
        val bytes = baos.toByteArray()
        assertTrue(bytes.size > 800)
        assertEquals("GIF89a", String(bytes, 0, 6, Charsets.US_ASCII))
        assertEquals(0x3B.toByte(), bytes.last())
    }
}
