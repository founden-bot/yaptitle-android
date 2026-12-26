package cc.yapcam.yapframe

import java.util.Locale
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class PhotoFormat(val key: String, val label: String, val ext: String, val mime: String) {
    Jpeg("jpeg", "JPEG", "jpg", "image/jpeg"),
    Png("png", "PNG", "png", "image/png"),
    Webp("webp", "WEBP", "webp", "image/webp");

    companion object {
        fun of(raw: String?): PhotoFormat = entries.firstOrNull { it.key == raw } ?: Jpeg
    }
}

enum class FrameCrop(val key: String, val ratio: Double?) {
    Original("original", null),
    Landscape16x9("16x9", 16.0 / 9.0),
    Portrait9x16("9x16", 9.0 / 16.0),
    Portrait4x5("4x5", 4.0 / 5.0),
    Square1x1("1x1", 1.0);

    companion object {
        fun of(raw: String?): FrameCrop = entries.firstOrNull { it.key == raw } ?: Original
    }
}

data class FrameSettings(
    val timeSeconds: Double = 0.0,
    val format: PhotoFormat = PhotoFormat.Jpeg,
    val crop: FrameCrop = FrameCrop.Original,
)

object FrameModel {
    fun clampTime(seconds: Double, duration: Double): Double {
        val maxT = max(0.0, duration - 0.02)
        return seconds.coerceIn(0.0, maxT)
    }

    fun stepFrame(current: Double, deltaFrames: Int, fps: Double, duration: Double): Double {
        val safeFps = if (fps >= 1.0) fps else 30.0
        return clampTime(current + deltaFrames / safeFps, duration)
    }

    fun frameNumber(seconds: Double, fps: Double): Int {
        val safeFps = if (fps >= 1.0) fps else 30.0
        return max(1, (max(0.0, seconds) * safeFps).roundToInt() + 1)
    }

    fun outputDimensions(sourceWidth: Int, sourceHeight: Int, crop: FrameCrop): Pair<Int, Int> {
        val sw = max(2, sourceWidth)
        val sh = max(2, sourceHeight)
        val targetRatio = crop.ratio ?: return sw to sh
        val srcRatio = sw.toDouble() / sh.toDouble()
        return if (srcRatio > targetRatio) {
            max(2, (sh * targetRatio).roundToInt()) to sh
        } else {
            sw to max(2, (sw / targetRatio).roundToInt())
        }
    }

    fun formatPreciseTime(seconds: Double): String {
        val s = max(0.0, seconds)
        val mins = (s / 60.0).toInt()
        val secs = (s % 60.0).toInt()
        val hundredths = (((s - floor(s)) * 100.0).roundToInt()) % 100
        return String.format(Locale.US, "%02d:%02d.%02d", mins, secs, hundredths)
    }

    fun formatDuration(seconds: Double): String {
        val s = max(0.0, seconds)
        if (s < 60.0) return String.format(Locale.US, "%.1fs", s)
        return String.format(Locale.US, "%d:%02d", (s / 60.0).toInt(), (s % 60.0).toInt())
    }
}
