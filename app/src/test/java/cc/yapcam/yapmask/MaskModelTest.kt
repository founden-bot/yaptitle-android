package cc.yapcam.yapmask

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MaskModelTest {
    @Test
    fun settingsRoundTripPreservesFields() {
        val orig = MaskSettings(
            mode = BackgroundMode.COLOR,
            blurStrength = 0.72f,
            edgeSoftness = 0.45f,
            backdrop = StudioBackdrop.STUDIO_NAVY,
            photoFile = "bg_12345678.jpg",
        )
        val parsed = MaskSettings.of(orig.json())
        assertEquals(orig.mode, parsed.mode)
        assertEquals(orig.blurStrength, parsed.blurStrength, 0.001f)
        assertEquals(orig.edgeSoftness, parsed.edgeSoftness, 0.001f)
        assertEquals(orig.backdrop, parsed.backdrop)
        assertEquals(orig.photoFile, parsed.photoFile)
    }

    @Test
    fun timelineFindsNearestSample() {
        assertNull(MaskTimeline(emptyList()).nearestAt(1.0))
        val s0 = MaskSample(0.0, 2, 2, ByteArray(4) { 10 })
        val s1 = MaskSample(1.0, 2, 2, ByteArray(4) { 100 })
        val s2 = MaskSample(2.0, 2, 2, ByteArray(4) { 200.toByte() })
        val tl = MaskTimeline(listOf(s0, s1, s2))
        assertEquals(0.0, tl.nearestAt(-0.5)!!.timeSec, 0.001)
        assertEquals(0.0, tl.nearestAt(0.4)!!.timeSec, 0.001)
        assertEquals(1.0, tl.nearestAt(0.6)!!.timeSec, 0.001)
        assertEquals(2.0, tl.nearestAt(5.0)!!.timeSec, 0.001)
    }
}
