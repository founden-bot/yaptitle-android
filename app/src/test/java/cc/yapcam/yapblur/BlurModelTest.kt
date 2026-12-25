package cc.yapcam.yapblur

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BlurModelTest {
    @Test
    fun faceExpansionStaysWithinBounds() {
        val tight = NormalizedRect(0.2, 0.2, 0.2, 0.2)
        val expanded = tight.expandedForFace()
        assertTrue(expanded.width > tight.width)
        assertTrue(expanded.height > tight.height)
        assertTrue(expanded.x >= 0.0 && expanded.maxX <= 1.0)
        assertTrue(expanded.y >= 0.0 && expanded.maxY <= 1.0)
    }

    @Test
    fun trackInterpolatesSmoothlyBetweenSamples() {
        val track = BlurTrack(
            kind = BlurTrack.Kind.FACE,
            number = 1,
            shape = BlurShape.OVAL,
            samples = listOf(
                KeyRect(1.0, NormalizedRect(0.1, 0.2, 0.2, 0.2)),
                KeyRect(1.5, NormalizedRect(0.3, 0.4, 0.2, 0.2)),
            ),
        )
        val mid = track.rectAt(1.25)
        assertNotNull(mid)
        assertEquals(0.2, mid!!.x, 0.001)
        assertEquals(0.3, mid.y, 0.001)
        assertNull(track.rectAt(3.0))
    }

    @Test
    fun trackJsonRoundTrips() {
        val track = BlurTrack(
            kind = BlurTrack.Kind.AREA,
            number = 2,
            enabled = true,
            shape = BlurShape.RECTANGLE,
            fixed = true,
            samples = listOf(KeyRect(0.5, NormalizedRect(0.25, 0.4, 0.5, 0.2))),
        )
        val decoded = BlurTrack.of(track.json())
        assertEquals(track, decoded)
    }
}
