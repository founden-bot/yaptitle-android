package cc.yapcam.yapjoin

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class JoinAspect(val key: String) {
    MATCH_FIRST("matchFirst"),
    PORTRAIT_9X16("portrait9x16"),
    LANDSCAPE_16X9("landscape16x9"),
    SQUARE_1X1("square1x1");

    companion object {
        fun fromKey(key: String): JoinAspect = entries.firstOrNull { it.key == key } ?: MATCH_FIRST
    }
}

enum class JoinTransition(val key: String) {
    CUT("cut"),
    FADE("fade");

    companion object {
        fun fromKey(key: String): JoinTransition = entries.firstOrNull { it.key == key } ?: CUT
    }
}

data class ClipItem(
    val id: String,
    val title: String,
    val fileName: String,
    val thumbName: String,
    val seconds: Double,
    val width: Int,
    val height: Int,
    val bytes: Long,
    val muted: Boolean = false,
)

data class JoinSettings(
    val aspect: JoinAspect = JoinAspect.MATCH_FIRST,
    val transition: JoinTransition = JoinTransition.CUT,
)

object JoinModel {
    const val FADE_OVERLAP_SECONDS: Double = 0.35

    fun totalDuration(clips: List<ClipItem>, settings: JoinSettings): Double {
        val sum = clips.sumOf { max(0.0, it.seconds) }
        if (clips.size <= 1 || settings.transition != JoinTransition.FADE) return sum
        val minQuarter = clips.minOfOrNull { it.seconds * 0.25 } ?: 0.0
        val overlap = min(FADE_OVERLAP_SECONDS, minQuarter)
        return max(0.1, sum - (clips.size - 1) * overlap)
    }

    fun targetCanvas(clips: List<ClipItem>, aspect: JoinAspect): Pair<Int, Int> = when (aspect) {
        JoinAspect.PORTRAIT_9X16 -> 1080 to 1920
        JoinAspect.LANDSCAPE_16X9 -> 1920 to 1080
        JoinAspect.SQUARE_1X1 -> 1080 to 1080
        JoinAspect.MATCH_FIRST -> {
            val first = clips.firstOrNull()
            if (first == null || first.width <= 0 || first.height <= 0) 1080 to 1920
            else {
                val maxSide = max(first.width, first.height).toDouble()
                val scale = if (maxSide > 1920.0) 1920.0 / maxSide else 1.0
                val w = max(2, (first.width * scale).roundToInt() and 1.inv())
                val h = max(2, (first.height * scale).roundToInt() and 1.inv())
                w to h
            }
        }
    }

    fun aspectRatio(clips: List<ClipItem>, aspect: JoinAspect): Float {
        val (w, h) = targetCanvas(clips, aspect)
        return w.toFloat() / h.toFloat().coerceAtLeast(1f)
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
