package cc.yapcam.yaptone

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class ColorLook(val key: String) {
    ORIGINAL("original"),
    BRIGHTEN("brighten"),
    CINEMA("cinema"),
    GOLDEN("golden"),
    TEAL("teal"),
    VIVID("vivid"),
    MOODY("moody"),
    NOIR("noir");

    fun preset(): ToneSettings = when (this) {
        ORIGINAL -> ToneSettings(this, 0.0, 1.0, 1.0, 0.0, 0.0)
        BRIGHTEN -> ToneSettings(this, 0.65, 1.06, 1.08, 0.08, 0.0)
        CINEMA -> ToneSettings(this, 0.05, 1.18, 0.92, 0.14, 0.35)
        GOLDEN -> ToneSettings(this, 0.22, 1.10, 1.24, 0.52, 0.18)
        TEAL -> ToneSettings(this, 0.08, 1.16, 1.18, -0.36, 0.28)
        VIVID -> ToneSettings(this, 0.18, 1.16, 1.42, 0.10, 0.08)
        MOODY -> ToneSettings(this, -0.22, 1.24, 0.78, -0.18, 0.52)
        NOIR -> ToneSettings(this, 0.04, 1.32, 0.0, 0.0, 0.45)
    }

    companion object {
        fun fromKey(k: String?): ColorLook = entries.firstOrNull { it.key == k } ?: GOLDEN
    }
}

data class ToneSettings(
    val look: ColorLook = ColorLook.GOLDEN,
    val exposure: Double = 0.22,
    val contrast: Double = 1.10,
    val saturation: Double = 1.24,
    val warmth: Double = 0.52,
    val vignette: Double = 0.18,
    val splitCompare: Boolean = true,
)

object ToneModel {
    fun clampExposure(v: Double): Double = min(1.5, max(-1.5, v))
    fun clampContrast(v: Double): Double = min(1.5, max(0.6, v))
    fun clampSaturation(v: Double): Double = min(1.8, max(0.0, v))
    fun clampWarmth(v: Double): Double = min(1.0, max(-1.0, v))
    fun clampVignette(v: Double): Double = min(1.0, max(0.0, v))

    fun formatExposure(v: Double): String = String.format("%+.1f EV", clampExposure(v))

    fun formatPercent(v: Double): String {
        val p = ((v - 1.0) * 100.0).roundToInt()
        return if (p > 0) "+$p%" else "$p%"
    }

    fun formatDuration(seconds: Double): String {
        val c = max(0.0, seconds)
        if (c < 60.0) return String.format("%.1fs", c)
        val m = (c / 60.0).toInt()
        val s = (c % 60.0).toInt()
        return String.format("%d:%02d", m, s)
    }
}
