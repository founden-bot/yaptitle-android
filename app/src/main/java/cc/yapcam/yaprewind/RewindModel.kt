package cc.yapcam.yaprewind

import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class RewindDirection(val key: String) {
    REVERSE("reverse"),
    BOOMERANG("boomerang"),
    REWIND_PLAY("rewindPlay");

    companion object {
        fun fromKey(k: String?): RewindDirection = entries.firstOrNull { it.key == k } ?: REVERSE
    }
}

enum class RewindAudioMode(val key: String) {
    REVERSE("reverse"),
    ORIGINAL("original"),
    MUTE("mute");

    companion object {
        fun fromKey(k: String?): RewindAudioMode = entries.firstOrNull { it.key == k } ?: REVERSE
    }
}

data class RewindSettings(
    val direction: RewindDirection = RewindDirection.REVERSE,
    val audio: RewindAudioMode = RewindAudioMode.REVERSE,
    val speed: Double = 1.0,
    val startFraction: Double = 0.0,
    val endFraction: Double = 1.0,
) {
    fun badgeSummary(): String {
        val dir = when (direction) {
            RewindDirection.REVERSE -> "Reverse"
            RewindDirection.BOOMERANG -> "Boomerang"
            RewindDirection.REWIND_PLAY -> "Rewind + Play"
        }
        return if (abs(speed - 1.0) > 0.01) "$dir ${RewindModel.formatSpeed(speed)}" else dir
    }
}

object RewindModel {
    val speeds = listOf(0.5, 1.0, 1.5, 2.0)

    fun clampSpeed(speed: Double): Double = speed.coerceIn(0.5, 2.0)

    fun clampRange(start: Double, end: Double): Pair<Double, Double> {
        val s = start.coerceIn(0.0, 0.92)
        val e = end.coerceIn(max(s + 0.08, 0.08), 1.0)
        return s to e
    }

    fun clipDuration(sourceSeconds: Double, settings: RewindSettings): Double {
        val (s, e) = clampRange(settings.startFraction, settings.endFraction)
        return max(0.25, sourceSeconds * (e - s))
    }

    fun outputDuration(sourceSeconds: Double, settings: RewindSettings): Double {
        val base = clipDuration(sourceSeconds, settings)
        val mult = when (settings.direction) {
            RewindDirection.REVERSE -> 1.0
            RewindDirection.BOOMERANG, RewindDirection.REWIND_PLAY -> 2.0
        }
        return max(0.2, (base * mult) / clampSpeed(settings.speed))
    }

    fun formatDuration(seconds: Double): String {
        val s = max(0.0, seconds)
        val mins = (s / 60.0).toInt()
        val rem = s - mins * 60.0
        return if (mins > 0) String.format(Locale.US, "%d:%04.1f", mins, rem)
        else String.format(Locale.US, "%.1fs", s)
    }

    fun formatSpeed(speed: Double): String {
        val clamped = clampSpeed(speed)
        return if (abs(clamped - clamped.roundToInt()) < 0.01) "${clamped.roundToInt()}x"
        else String.format(Locale.US, "%.1fx", clamped)
    }

    /** Generates source timestamps in microseconds for the selected direction, trim range, and speed. */
    fun frameTimestampsUs(
        sourceSeconds: Double,
        settings: RewindSettings,
        fps: Int = 20,
    ): List<Long> {
        val (s, e) = clampRange(settings.startFraction, settings.endFraction)
        val startSec = sourceSeconds * s
        val endSec = sourceSeconds * e
        val span = max(0.2, endSec - startSec)
        val outSingleSec = max(0.15, span / clampSpeed(settings.speed))
        val singleCount = (outSingleSec * fps).roundToInt().coerceIn(8, 360)

        fun forward(): List<Long> = (0 until singleCount).map { i ->
            val t = if (singleCount <= 1) startSec else startSec + span * (i.toDouble() / (singleCount - 1))
            (t * 1_000_000.0).toLong().coerceIn(0L, (sourceSeconds * 1_000_000.0).toLong())
        }

        val fwd = forward()
        val rev = fwd.asReversed()
        return when (settings.direction) {
            RewindDirection.REVERSE -> rev
            RewindDirection.BOOMERANG -> fwd + rev.drop(1)
            RewindDirection.REWIND_PLAY -> rev + fwd.drop(1)
        }
    }

    /** Transforms interleaved 16-bit PCM frames according to direction, audio mode, and speed. */
    fun transformPcm(
        pcm: ShortArray,
        channels: Int,
        direction: RewindDirection,
        audioMode: RewindAudioMode,
        speed: Double,
    ): ShortArray {
        val ch = max(1, channels)
        val totalFrames = pcm.size / ch
        if (totalFrames == 0 || audioMode == RewindAudioMode.MUTE) return ShortArray(0)

        fun reverseFrames(src: ShortArray): ShortArray {
            val frames = src.size / ch
            val out = ShortArray(frames * ch)
            for (i in 0 until frames) {
                val srcFrame = frames - 1 - i
                for (c in 0 until ch) {
                    out[i * ch + c] = src[srcFrame * ch + c]
                }
            }
            return out
        }

        val ordered: ShortArray = when (audioMode) {
            RewindAudioMode.MUTE -> ShortArray(0)
            RewindAudioMode.ORIGINAL -> when (direction) {
                RewindDirection.REVERSE -> pcm.copyOf()
                RewindDirection.BOOMERANG, RewindDirection.REWIND_PLAY -> pcm + pcm
            }
            RewindAudioMode.REVERSE -> {
                val rev = reverseFrames(pcm)
                when (direction) {
                    RewindDirection.REVERSE -> rev
                    RewindDirection.BOOMERANG -> pcm + rev
                    RewindDirection.REWIND_PLAY -> rev + pcm
                }
            }
        }

        val spd = clampSpeed(speed)
        if (abs(spd - 1.0) < 0.01) return ordered

        val inFrames = ordered.size / ch
        val outFrames = max(1, (inFrames / spd).roundToInt())
        val out = ShortArray(outFrames * ch)
        for (i in 0 until outFrames) {
            val pos = i * spd
            val idx0 = min(inFrames - 1, pos.toInt())
            val idx1 = min(inFrames - 1, idx0 + 1)
            val frac = (pos - idx0).toFloat()
            for (c in 0 until ch) {
                val s0 = ordered[idx0 * ch + c].toFloat()
                val s1 = ordered[idx1 * ch + c].toFloat()
                out[i * ch + c] = (s0 + (s1 - s0) * frac).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            }
        }
        return out
    }
}
