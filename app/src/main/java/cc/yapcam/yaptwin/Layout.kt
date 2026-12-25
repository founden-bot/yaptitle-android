package cc.yapcam.yaptwin

import org.json.JSONObject
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** A camera: the one on the back, or the one that sees whoever holds the phone. */
enum class Side(val file: String) { BACK("back"), FRONT("front"); val other: Side get() = if (this == BACK) FRONT else BACK }

/** A place in a frame, measured from its top left. */
data class Place(val x: Float, val y: Float, val width: Float, val height: Float) { val middleX get() = x + width / 2; val middleY get() = y + height / 2 }

/** How the two pictures share one frame. The camera screen, the editor and the saved file all lay out by `pieces`, so what was seen is what is saved.
 *  @param x the middle of the small picture, as a share of the frame from its left. @param y the same from its top.
 *  @param size the small picture's width as a share of the frame's short side.
 *  @param mirrored the front camera as a mirror, the way the camera screen shows it. */
data class Layout(val style: Style = Style.WINDOW, val shape: Shape = Shape.UPRIGHT, val x: Float = 0.78f, val y: Float = 0.19f, val size: Float = 0.36f, val round: Boolean = false, val mirrored: Boolean = true) {
    /** WINDOW: one fills the frame, the other lies small over it. SINGLE: only the one that leads. */
    enum class Style { WINDOW, STACKED, SIDES, SINGLE }
    enum class Shape(val width: Int, val height: Int, val label: String) { UPRIGHT(1080, 1920, "9:16"), CLASSIC(1440, 1920, "3:4"), SQUARE(1440, 1440, "1:1"), WIDE(1920, 1080, "16:9") }

    class Pieces(val lead: Place, val other: Place?, val corner: Float)

    /** Where each picture goes on a frame of this size. `aspect` is width over height of the smaller picture. */
    fun pieces(width: Float, height: Float, aspect: Float = 0.75f): Pieces = when (style) {
        Style.SINGLE -> Pieces(Place(0f, 0f, width, height), null, 0f)
        Style.STACKED -> { val half = (height / 2).roundToInt().toFloat(); Pieces(Place(0f, 0f, width, half), Place(0f, half, width, height - half), 0f) }
        Style.SIDES -> { val half = (width / 2).roundToInt().toFloat(); Pieces(Place(0f, 0f, half, height), Place(half, 0f, width - half, height), 0f) }
        Style.WINDOW -> {
            val short = min(width, height); val edge = short * 0.035f
            // Sized by area, so a wide small picture is not a giant beside an upright one.
            val wide = short * size * (if (round) 1f else max(1f, sqrt(aspect / 0.75f))); val high = if (round) wide else wide / aspect
            val most = minOf(1f, (width - edge * 2) / wide, (height - edge * 2) / high)
            val w = wide * most; val h = high * most
            Pieces(Place(0f, 0f, width, height), Place((x * width - w / 2).coerceIn(edge, max(edge, width - edge - w)), (y * height - h / 2).coerceIn(edge, max(edge, height - edge - h)), w, h), if (round) w / 2 else min(w, h) * 0.14f)
        }
    }

    fun json(): JSONObject = JSONObject().put("style", style.name).put("shape", shape.name).put("x", x.toDouble()).put("y", y.toDouble()).put("size", size.toDouble()).put("round", round).put("mirrored", mirrored)

    companion object {
        const val SMALLEST = 0.2f
        const val LARGEST = 0.62f
        fun of(o: JSONObject?): Layout {
            val d = Layout(); o ?: return d
            return Layout(Style.entries.firstOrNull { it.name == o.optString("style") } ?: d.style, Shape.entries.firstOrNull { it.name == o.optString("shape") } ?: d.shape, o.optDouble("x", d.x.toDouble()).toFloat().coerceIn(0f, 1f), o.optDouble("y", d.y.toDouble()).toFloat().coerceIn(0f, 1f),
                o.optDouble("size", d.size.toDouble()).toFloat().coerceIn(SMALLEST, LARGEST), o.optBoolean("round"), o.optBoolean("mirrored", true))
        }
    }
}
