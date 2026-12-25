package cc.yapcam.yapaudio

import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

enum class AudioFormat(
    val id: String,
    val ext: String,
    val mime: String,
    val label: String,
    val lossless: Boolean,
) {
    M4A("m4a", "m4a", "audio/mp4", "M4A", false),
    WAV("wav", "wav", "audio/wav", "WAV", true);

    companion object {
        fun fromId(id: String?): AudioFormat = entries.firstOrNull { it.id == id } ?: M4A
    }
}

data class TrimRange(val startSec: Double, val endSec: Double) {
    val duration: Double get() = (endSec - startSec).coerceAtLeast(0.0)
}

object AudioModel {
    val BITRATES = listOf(128, 192, 256, 320)

    fun formatClock(seconds: Double): String {
        val total = seconds.toInt().coerceAtLeast(0)
        return if (total >= 3600) {
            String.format(Locale.US, "%d:%02d:%02d", total / 3600, (total / 60) % 60, total % 60)
        } else {
            String.format(Locale.US, "%d:%02d", total / 60, total % 60)
        }
    }

    fun formatPreciseClock(seconds: Double): String {
        val clamped = seconds.coerceAtLeast(0.0)
        val mins = (clamped / 60.0).toInt()
        val secs = clamped - mins * 60.0
        return String.format(Locale.US, "%d:%04.1f", mins, secs)
    }

    fun clampTrim(start: Double, end: Double, total: Double, minSpan: Double = 0.5): TrimRange {
        if (total <= 0.0) return TrimRange(0.0, 0.0)
        val span = min(minSpan, total)
        val s = start.coerceIn(0.0, (total - span).coerceAtLeast(0.0))
        val e = end.coerceIn(s + span, total)
        return TrimRange(s, e)
    }

    fun estimateBytes(
        durationSec: Double,
        format: AudioFormat,
        bitrateKbps: Int,
        sampleRate: Int = 44100,
        channels: Int = 2,
    ): Long {
        val d = durationSec.coerceAtLeast(0.0)
        return if (format.lossless) {
            44L + (d * sampleRate * channels * 2).toLong()
        } else {
            val kbps = bitrateKbps.coerceIn(64, 512)
            4096L + ((d * kbps * 1000.0) / 8.0).toLong()
        }
    }

    fun formatSize(bytes: Long): String {
        val b = bytes.coerceAtLeast(0L)
        return when {
            b >= 1_048_576L -> String.format(Locale.US, "%.1f MB", b / 1_048_576.0)
            b >= 1024L -> String.format(Locale.US, "%d KB", (b + 512L) / 1024L)
            else -> "$b B"
        }
    }

    fun computeNormalizeGain(peakNormalized: Float, maxBoostDb: Double = 12.0): Float {
        if (peakNormalized <= 1e-5f) return 1.0f
        val target = 0.944f // ~ -0.5 dBFS headroom
        if (peakNormalized >= target) return 1.0f
        val maxGain = 10.0.pow(maxBoostDb / 20.0).toFloat()
        return min(target / peakNormalized, maxGain)
    }

    fun fadeMultiplier(frameIndex: Int, totalFrames: Int, fadeFrames: Int): Float {
        if (fadeFrames <= 0 || totalFrames <= 0) return 1.0f
        val eff = min(fadeFrames, totalFrames / 4)
        if (eff <= 0) return 1.0f
        return when {
            frameIndex < eff -> {
                val t = frameIndex.toFloat() / eff.toFloat()
                (0.5f - 0.5f * cos(Math.PI * t).toFloat()).coerceIn(0f, 1f)
            }
            frameIndex >= totalFrames - eff -> {
                val remain = (totalFrames - 1 - frameIndex).coerceAtLeast(0)
                val t = remain.toFloat() / eff.toFloat()
                (0.5f - 0.5f * cos(Math.PI * t).toFloat()).coerceIn(0f, 1f)
            }
            else -> 1.0f
        }
    }

    fun downsamplePeaks(raw: FloatArray, targetBins: Int = 64): List<Float> {
        if (targetBins <= 0) return emptyList()
        if (raw.isEmpty()) return List(targetBins) { 0.14f }
        val bins = FloatArray(targetBins)
        var globalMax = 0.001f
        for (i in 0 until targetBins) {
            val from = (i.toLong() * raw.size / targetBins).toInt().coerceIn(0, raw.size - 1)
            val to = (((i + 1).toLong() * raw.size / targetBins).toInt()).coerceIn(from + 1, raw.size)
            var peak = 0f
            for (j in from until to) peak = max(peak, abs(raw[j]))
            bins[i] = peak
            if (peak > globalMax) globalMax = peak
        }
        return bins.map { (it / globalMax).coerceIn(0.08f, 1.0f) }
    }
}
