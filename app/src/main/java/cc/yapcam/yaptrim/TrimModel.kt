package cc.yapcam.yaptrim

import java.util.Locale

enum class TrimMode(val key: String) {
    Keep("keep"),
    CutMiddle("cutMiddle");

    companion object {
        fun of(key: String?): TrimMode = entries.firstOrNull { it.key == key } ?: Keep
    }
}

data class TrimSettings(
    val mode: TrimMode = TrimMode.Keep,
    val startSeconds: Double = 0.0,
    val endSeconds: Double = 0.0,
    val muteAudio: Boolean = false,
)

data class TrimSegment(val startSeconds: Double, val endSeconds: Double)

object TrimModel {
    const val MIN_SPAN: Double = 0.25

    fun normalizedRange(duration: Double, start: Double, end: Double): Pair<Double, Double> {
        val total = duration.coerceAtLeast(0.0)
        if (total <= 0.0) return 0.0 to 0.0
        val minSpan = minOf(MIN_SPAN, total)
        val rawEnd = if (end <= 0.0) total else end
        val clampedStart = start.coerceIn(0.0, (total - minSpan).coerceAtLeast(0.0))
        val clampedEnd = rawEnd.coerceIn((clampedStart + minSpan).coerceAtMost(total), total)
        return clampedStart to clampedEnd
    }

    fun keptSegments(duration: Double, settings: TrimSettings): List<TrimSegment> {
        val total = duration.coerceAtLeast(0.0)
        if (total <= 0.0) return emptyList()
        val (s, e) = normalizedRange(total, settings.startSeconds, settings.endSeconds)
        return when (settings.mode) {
            TrimMode.Keep -> listOf(TrimSegment(s, e))
            TrimMode.CutMiddle -> buildList {
                if (s > 0.05) add(TrimSegment(0.0, s))
                if (total - e > 0.05) add(TrimSegment(e, total))
                if (isEmpty()) add(TrimSegment(0.0, total))
            }
        }
    }

    fun outputDuration(duration: Double, settings: TrimSettings): Double =
        keptSegments(duration, settings).sumOf { (it.endSeconds - it.startSeconds).coerceAtLeast(0.0) }

    fun removedDuration(duration: Double, settings: TrimSettings): Double =
        (duration.coerceAtLeast(0.0) - outputDuration(duration, settings)).coerceAtLeast(0.0)

    fun formatTime(seconds: Double): String {
        val clamped = if (seconds.isFinite() && seconds > 0.0) seconds else 0.0
        val mins = (clamped / 60.0).toInt()
        val secs = clamped - mins * 60.0
        return String.format(Locale.US, "%d:%04.1f", mins, secs)
    }
}
