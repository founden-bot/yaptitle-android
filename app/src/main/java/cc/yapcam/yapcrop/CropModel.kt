package cc.yapcam.yapcrop

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class CropAspect(val key: String, val ratio: Double?) {
    ORIGINAL("original", null),
    SQUARE_1X1("square1x1", 1.0),
    PORTRAIT_4X5("portrait4x5", 4.0 / 5.0),
    VERTICAL_9X16("vertical9x16", 9.0 / 16.0),
    WIDESCREEN_16X9("widescreen16x9", 16.0 / 9.0),
    CLASSIC_4X3("classic4x3", 4.0 / 3.0);

    companion object {
        fun fromKey(key: String): CropAspect = entries.firstOrNull { it.key == key } ?: SQUARE_1X1
    }
}

data class CropSettings(
    val aspect: CropAspect = CropAspect.SQUARE_1X1,
    val rotationDegrees: Int = 0,
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false,
    val zoom: Float = 1.0f,
    val panX: Float = 0.0f,
    val panY: Float = 0.0f,
    val muteAudio: Boolean = false,
)

data class NdcCrop(val left: Float, val right: Float, val bottom: Float, val top: Float)

object CropModel {
    fun normalizedRotation(degrees: Int): Int {
        val m = degrees % 360
        return if (m < 0) m + 360 else m
    }

    fun rotatedSize(width: Int, height: Int, rotationDegrees: Int): Pair<Int, Int> {
        val rot = normalizedRotation(rotationDegrees)
        val w = max(2, width)
        val h = max(2, height)
        return if (rot == 90 || rot == 270) h to w else w to h
    }

    fun outputSize(sourceWidth: Int, sourceHeight: Int, settings: CropSettings): Pair<Int, Int> {
        val (ow, oh) = rotatedSize(sourceWidth, sourceHeight, settings.rotationDegrees)
        val srcRatio = ow.toDouble() / oh.toDouble()
        val targetRatio = settings.aspect.ratio ?: srcRatio
        var outW: Double
        var outH: Double
        if (targetRatio > srcRatio) {
            outW = ow.toDouble()
            outH = outW / targetRatio
        } else {
            outH = oh.toDouble()
            outW = outH * targetRatio
        }
        val maxSide = max(outW, outH)
        if (maxSide > 1920.0) {
            val scale = 1920.0 / maxSide
            outW *= scale
            outH *= scale
        }
        val evenW = max(2, outW.roundToInt() and 1.inv())
        val evenH = max(2, outH.roundToInt() and 1.inv())
        return evenW to evenH
    }

    /** Normalized Device Coordinates [-1, 1] crop bounds for Media3 Effect `Crop(left, right, bottom, top)`. */
    fun ndcCrop(sourceWidth: Int, sourceHeight: Int, settings: CropSettings): NdcCrop {
        val (ow, oh) = rotatedSize(sourceWidth, sourceHeight, settings.rotationDegrees)
        val (outW, outH) = outputSize(sourceWidth, sourceHeight, settings)
        val zoom = settings.zoom.coerceIn(1.0f, 2.5f).toDouble()
        val baseScale = max(outW.toDouble() / ow.toDouble(), outH.toDouble() / oh.toDouble())
        val visW = min(ow.toDouble(), (outW.toDouble() / baseScale) / zoom)
        val visH = min(oh.toDouble(), (outH.toDouble() / baseScale) / zoom)

        val nw = (visW / ow.toDouble()).coerceIn(0.05, 1.0)
        val nh = (visH / oh.toDouble()).coerceIn(0.05, 1.0)
        val slackX = max(0.0, 1.0 - nw)
        val slackY = max(0.0, 1.0 - nh)
        val px = settings.panX.coerceIn(-1f, 1f).toDouble()
        val py = settings.panY.coerceIn(-1f, 1f).toDouble()
        val x = (slackX * 0.5) * (1.0 + px)
        val y = (slackY * 0.5) * (1.0 + py)

        val left = (-1.0 + 2.0 * x).toFloat().coerceIn(-1f, 0.95f)
        val right = (-1.0 + 2.0 * (x + nw)).toFloat().coerceIn(left + 0.05f, 1f)
        val top = (1.0 - 2.0 * y).toFloat().coerceIn(-0.95f, 1f)
        val bottom = (1.0 - 2.0 * (y + nh)).toFloat().coerceIn(-1f, top - 0.05f)
        return NdcCrop(left, right, bottom, top)
    }

    fun formatBytes(bytes: Long): String {
        val safe = max(0L, bytes)
        val mb = safe / 1_000_000.0
        if (mb >= 10.0) return "%.0f MB".format(java.util.Locale.US, mb)
        if (mb >= 1.0) return "%.1f MB".format(java.util.Locale.US, mb)
        val kb = max(1, (safe / 1000.0).roundToInt())
        return "$kb KB"
    }
}
