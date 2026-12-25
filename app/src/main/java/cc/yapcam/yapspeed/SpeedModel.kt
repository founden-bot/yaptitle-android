package cc.yapcam.yapspeed

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

enum class SpeedAudioMode(val key: String) {
    KEEP_PITCH("keepPitch"),
    NATURAL_PITCH("naturalPitch"),
    MUTE("mute");

    companion object {
        fun fromKey(raw: String?): SpeedAudioMode =
            entries.firstOrNull { it.key == raw } ?: KEEP_PITCH
    }
}

data class SpeedSettings(
    val rate: Float = 2.0f,
    val useRange: Boolean = false,
    val rangeStart: Float = 0.0f,
    val rangeEnd: Float = 1.0f,
    val audioMode: SpeedAudioMode = SpeedAudioMode.KEEP_PITCH,
) {
    companion object {
        val PRESETS = listOf(0.25f, 0.5f, 0.75f, 1.5f, 2.0f, 4.0f, 8.0f)
    }
}

object SpeedModel {
    fun clampRate(rate: Float): Float = rate.coerceIn(0.25f, 8.0f)

    fun effectiveRange(totalSeconds: Double, settings: SpeedSettings): Pair<Double, Double> {
        val total = totalSeconds.coerceAtLeast(0.1)
        if (!settings.useRange) return 0.0 to total
        val s = (settings.rangeStart.toDouble() * total).coerceIn(0.0, (total - 0.1).coerceAtLeast(0.0))
        val e = (settings.rangeEnd.toDouble() * total).coerceIn(s + 0.1, total)
        return s to e
    }

    fun outputDuration(totalSeconds: Double, settings: SpeedSettings): Double {
        if (!totalSeconds.isFinite() || totalSeconds <= 0.0) return 0.0
        val r = clampRate(settings.rate).toDouble()
        if (!settings.useRange) return totalSeconds / r
        val (s, e) = effectiveRange(totalSeconds, settings)
        return s + (e - s) / r + (totalSeconds - e).coerceAtLeast(0.0)
    }

    fun formatRate(rate: Float): String {
        val r = clampRate(rate)
        val rounded = r.roundToInt().toFloat()
        if (abs(r - rounded) < 0.01f) return "${rounded.toInt()}x"
        val quarter = (r * 4f).roundToInt() / 4f
        val half = (r * 2f).roundToInt() / 2f
        if (abs(r - quarter) < 0.01f && abs(r - half) >= 0.01f) {
            return String.format(Locale.US, "%.2fx", r)
        }
        return String.format(Locale.US, "%.1fx", r)
    }

    fun formatBytes(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        val mb = safe / 1_000_000.0
        if (mb >= 10.0) return String.format(Locale.US, "%.0f MB", mb)
        if (mb >= 1.0) return String.format(Locale.US, "%.1f MB", mb)
        val kb = Math.round(safe / 1000.0).coerceAtLeast(1L)
        return "$kb KB"
    }
}
