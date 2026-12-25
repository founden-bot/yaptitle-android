package cc.yapcam.yaptwin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RulesTest {
    @Test fun theSmallPictureStaysInsideEveryShape() {
        for (shape in Layout.Shape.entries) for (size in listOf(Layout.SMALLEST, 0.36f, Layout.LARGEST)) for (aspect in listOf(0.5625f, 0.75f, 1.333f, 1.778f)) for (round in listOf(true, false)) for ((x, y) in listOf(0f to 0f, 1f to 1f, 0.5f to 0.5f)) {
            val w = shape.width.toFloat(); val h = shape.height.toFloat()
            val p = Layout(shape = shape, size = size, round = round, x = x, y = y).pieces(w, h, aspect).other!!
            assertTrue("$shape $size $aspect $round $x $y: $p", p.x >= 0 && p.y >= 0 && p.x + p.width <= w + 0.5f && p.y + p.height <= h + 0.5f && p.width > 40)
            if (!round) assertEquals(aspect, p.width / p.height, 0.01f) else assertEquals(p.width, p.height, 0.01f)
        }
    }
    @Test fun halvesFillTheFrame() {
        val s = Layout(style = Layout.Style.STACKED).pieces(1080f, 1921f); assertEquals(1921f, s.lead.height + s.other!!.height, 0f); assertEquals(s.lead.height, s.other.y, 0f)
        val b = Layout(style = Layout.Style.SIDES).pieces(1081f, 1920f); assertEquals(1081f, b.lead.width + b.other!!.width, 0f)
        assertNull(Layout(style = Layout.Style.SINGLE).pieces(10f, 10f).other)
    }
    @Test fun camerasChangePlacesAndBack() {
        var t = Take(seconds = 9.0)
        t = t.changedAt(3.2).changedAt(6.1); assertEquals(listOf(3.2, 6.1), t.switches)
        assertEquals(Side.BACK, t.leadAt(0.0)); assertEquals(Side.FRONT, t.leadAt(3.2)); assertEquals(Side.BACK, t.leadAt(8.0))
        t = t.changedAt(3.0); assertEquals(listOf(6.1), t.switches)
        assertEquals(Side.FRONT, t.changedAt(0.1).lead); assertEquals(Side.FRONT, t.changedAt(0.1).leadAt(0.0))
    }
}
