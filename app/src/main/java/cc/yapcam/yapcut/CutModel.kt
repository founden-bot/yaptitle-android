package cc.yapcam.yapcut

import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class CutPreset(val key: String, val thresholdDB: Double, val minSilence: Double, val padding: Double) {
    Tight("tight", -30.0, 0.30, 0.08),
    Natural("natural", -34.0, 0.45, 0.12),
    Gentle("gentle", -40.0, 0.75, 0.18);

    companion object {
        fun of(raw: String?): CutPreset = entries.firstOrNull { it.key == raw } ?: Natural
    }
}

data class CutSettings(
    val preset: CutPreset = CutPreset.Natural,
    val thresholdDB: Double = CutPreset.Natural.thresholdDB,
    val minSilence: Double = CutPreset.Natural.minSilence,
    val padding: Double = CutPreset.Natural.padding,
    val keptPauseIds: List<Int> = emptyList(),
) {
    companion object {
        fun forPreset(preset: CutPreset) = CutSettings(
            preset = preset,
            thresholdDB = preset.thresholdDB,
            minSilence = preset.minSilence,
            padding = preset.padding,
            keptPauseIds = emptyList(),
        )
    }
}

data class AudioEnvelope(
    val bucketDuration: Double,
    val duration: Double,
    val levelsDB: FloatArray,
) {
    fun displayBars(count: Int = 72): FloatArray {
        val n = levelsDB.size
        val target = max(1, count)
        if (n == 0) return FloatArray(target) { -60f }
        val out = FloatArray(target) { -60f }
        for (i in 0 until target) {
            val start = (i * n) / target
            val end = max(start + 1, ((i + 1) * n) / target)
            var peak = -60f
            for (j in start until min(end, n)) {
                if (levelsDB[j] > peak) peak = levelsDB[j]
            }
            out[i] = peak
        }
        return out
    }
}

data class SilenceRegion(
    val id: Int,
    val start: Double,
    val end: Double,
    val kept: Boolean,
) {
    val duration: Double get() = max(0.0, end - start)
}

data class SpeechSegment(
    val start: Double,
    val end: Double,
) {
    val duration: Double get() = max(0.0, end - start)
}

data class CutPlan(
    val originalDuration: Double,
    val outputDuration: Double,
    val savedDuration: Double,
    val savedPercent: Int,
    val pauses: List<SilenceRegion>,
    val keptSegments: List<SpeechSegment>,
) {
    val cutPauseCount: Int get() = pauses.count { !it.kept }
}

object CutModel {
    const val MIN_THRESHOLD_DB = -50.0
    const val MAX_THRESHOLD_DB = -18.0
    const val MIN_PAUSE_FLOOR = 0.20
    const val MAX_PAUSE_CEIL = 1.50
    const val MIN_PADDING = 0.04
    const val MAX_PADDING = 0.30

    fun clampThreshold(v: Double): Double = v.coerceIn(MIN_THRESHOLD_DB, MAX_THRESHOLD_DB)
    fun clampMinSilence(v: Double): Double = v.coerceIn(MIN_PAUSE_FLOOR, MAX_PAUSE_CEIL)
    fun clampPadding(v: Double): Double = v.coerceIn(MIN_PADDING, MAX_PADDING)

    fun plan(envelope: AudioEnvelope, settings: CutSettings): CutPlan {
        val total = max(0.1, envelope.duration)
        val levels = envelope.levelsDB
        val step = max(0.005, envelope.bucketDuration)
        if (levels.isEmpty()) {
            return CutPlan(total, total, 0.0, 0, emptyList(), listOf(SpeechSegment(0.0, total)))
        }

        val thresh = clampThreshold(settings.thresholdDB).toFloat()
        val minSil = clampMinSilence(settings.minSilence)
        val pad = clampPadding(settings.padding)
        val keptSet = settings.keptPauseIds.toSet()

        val rawSilences = ArrayList<Pair<Double, Double>>()
        var runStart: Int? = null
        for (i in levels.indices) {
            if (levels[i] < thresh) {
                if (runStart == null) runStart = i
            } else if (runStart != null) {
                val t0 = runStart * step
                val t1 = min(total, i * step)
                if (t1 - t0 >= minSil) rawSilences.add(t0 to t1)
                runStart = null
            }
        }
        if (runStart != null) {
            val t0 = runStart * step
            if (total - t0 >= minSil) rawSilences.add(t0 to total)
        }

        val pauses = ArrayList<SilenceRegion>()
        var nextId = 0
        for ((rawStart, rawEnd) in rawSilences) {
            val cutStart = if (rawStart <= 0.04) rawStart else rawStart + pad
            val cutEnd = if (rawEnd >= total - 0.04) rawEnd else rawEnd - pad
            if (cutEnd - cutStart >= 0.12) {
                pauses.add(SilenceRegion(nextId, cutStart, cutEnd, keptSet.contains(nextId)))
                nextId++
            }
        }

        val activeCuts = pauses.filter { !it.kept }
        val segments = ArrayList<SpeechSegment>()
        var cursor = 0.0
        for (cut in activeCuts) {
            if (cut.start > cursor + 0.04) {
                segments.add(SpeechSegment(cursor, cut.start))
            }
            cursor = max(cursor, cut.end)
        }
        if (total > cursor + 0.04) {
            segments.add(SpeechSegment(cursor, total))
        }
        if (segments.isEmpty()) {
            segments.add(SpeechSegment(0.0, total))
        }

        val output = segments.sumOf { it.duration }
        val saved = max(0.0, total - output)
        val pct = if (total > 0.0) ((saved / total) * 100.0).roundToInt().coerceIn(0, 99) else 0
        return CutPlan(total, output, saved, pct, pauses, segments)
    }

    fun formatTime(seconds: Double): String {
        val s = max(0.0, seconds)
        if (s < 60.0) return String.format(Locale.US, "%.1fs", s)
        val mins = (s / 60.0).toInt()
        val rem = (s % 60.0).toInt()
        return String.format(Locale.US, "%d:%02d", mins, rem)
    }
}
