package cc.yapcam.yapboost

import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.tanh

data class BoostSettings(
    val gainDB: Double = 12.0,
    val muted: Boolean = false,
    val limiterOn: Boolean = true,
    val voiceClarity: Boolean = false,
) {
    val linearGain: Double
        get() = if (muted) 0.0 else 10.0.pow(gainDB / 20.0)

    fun badgeSummary(): String {
        if (muted) return "0%"
        val r = gainDB.roundToInt()
        return if (r >= 0) "+${r} dB" else "${r} dB"
    }

    fun percentLabel(): String {
        if (muted) return "0%"
        val pct = (10.0.pow(gainDB / 20.0) * 100.0).roundToInt().coerceIn(0, 400)
        return "$pct%"
    }
}

data class AudioAnalysis(
    val bars: FloatArray,
    val rmsDB: Double,
    val peakDB: Double,
    val autoGainDB: Double,
) {
    companion object {
        val EMPTY = AudioAnalysis(
            bars = FloatArray(48) { 0.16f },
            rmsDB = -26.0,
            peakDB = -12.0,
            autoGainDB = 12.0,
        )
    }
}

object BoostModel {
    const val MIN_GAIN_DB = -12.0
    const val MAX_GAIN_DB = 24.0
    const val TARGET_LOUDNESS_DB = -14.0

    fun clampGain(db: Double): Double = db.coerceIn(MIN_GAIN_DB, MAX_GAIN_DB)

    fun recommendedAutoGain(rmsDB: Double): Double {
        val clamped = rmsDB.coerceIn(-50.0, -4.0)
        val delta = TARGET_LOUDNESS_DB - clamped
        val halfStep = (delta * 2.0).roundToInt() / 2.0
        return clampGain(halfStep)
    }

    fun softLimit(sample: Float, ceiling: Float = 0.891f): Float {
        val a = abs(sample)
        val threshold = ceiling * 0.72f
        if (a <= threshold) return sample
        val sign = if (sample < 0f) -1f else 1f
        val excess = (a - threshold) / (ceiling - threshold)
        val shaped = threshold + (ceiling - threshold) * tanh(excess.toDouble()).toFloat()
        return sign * min(ceiling, shaped)
    }

    fun projectedLoudnessDB(originalRMSDB: Double, settings: BoostSettings): Double {
        if (settings.muted) return -60.0
        val raw = originalRMSDB + settings.gainDB
        if (settings.limiterOn && raw > -6.0) {
            return (-6.0 + (raw + 6.0) * 0.25).coerceIn(-60.0, -0.5)
        }
        return raw.coerceIn(-60.0, -0.5)
    }

    fun formatDB(db: Double): String {
        if (db <= -59.5) return "-inf dB"
        return String.format(Locale.US, "%.1f dB", db)
    }

    fun formatDuration(seconds: Double): String {
        val s = max(0.0, seconds)
        if (s < 60.0) return String.format(Locale.US, "%.1fs", s)
        val mins = (s / 60.0).toInt()
        val rem = (s % 60.0).toInt()
        return String.format(Locale.US, "%d:%02d", mins, rem)
    }

    fun formatBytes(bytes: Long): String {
        val mb = bytes / 1_048_576.0
        if (mb >= 1.0) return String.format(Locale.US, "%.1f MB", mb)
        val kb = max(1.0, bytes / 1024.0)
        return String.format(Locale.US, "%.0f KB", kb)
    }
}
