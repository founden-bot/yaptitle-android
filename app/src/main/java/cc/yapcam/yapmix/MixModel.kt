package cc.yapcam.yapmix

import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class BuiltInTrack(val key: String, val bpm: Int) {
    LOFI("lofi", 84),
    PULSE("pulse", 118),
    AMBIENT("ambient", 72),
    GROOVE("groove", 104);

    companion object {
        fun fromKey(k: String?): BuiltInTrack = entries.firstOrNull { it.key == k } ?: LOFI
    }
}

enum class MixPreset(val key: String, val origVol: Float, val musicVol: Float) {
    MIX("mix", 0.70f, 0.65f),
    REPLACE("replace", 0.0f, 1.0f),
    DUCK("duck", 1.0f, 0.25f);

    companion object {
        fun fromKey(k: String?): MixPreset = entries.firstOrNull { it.key == k } ?: MIX
    }
}

data class MixSettings(
    val track: BuiltInTrack = BuiltInTrack.LOFI,
    val customAudioName: String? = null,
    val customAudioTitle: String? = null,
    val customAudioSeconds: Double = 10.0,
    val originalVolume: Float = 0.70f,
    val musicVolume: Float = 0.65f,
    val startSeconds: Float = 0.0f,
    val fadeEdges: Boolean = true,
    val loopMusic: Boolean = true,
) {
    fun activePreset(): MixPreset? = MixPreset.entries.firstOrNull {
        abs(originalVolume - it.origVol) < 0.04f && abs(musicVolume - it.musicVol) < 0.04f
    }

    fun trackDuration(): Double = if (customAudioName != null) max(1.0, customAudioSeconds) else 10.0
    fun maxStartOffset(): Float = max(0.0, trackDuration() - 1.5).toFloat()

    fun withPreset(preset: MixPreset): MixSettings =
        copy(originalVolume = preset.origVol, musicVolume = preset.musicVol)

    fun badgeSummary(): String {
        val name = customAudioTitle ?: when (track) {
            BuiltInTrack.LOFI -> "Warm Lo-Fi"
            BuiltInTrack.PULSE -> "Upbeat Pulse"
            BuiltInTrack.AMBIENT -> "Ambient Pad"
            BuiltInTrack.GROOVE -> "Clean Groove"
        }
        return "$name · ${MixModel.formatPercent(musicVolume)}"
    }
}

object MixModel {
    fun clampVolume(v: Float): Float = v.coerceIn(0f, 1f)

    /** Smooth fade-in and fade-out envelope (0..1) for a sample at `timeSec` within `totalSec`. */
    fun fadeGain(timeSec: Double, totalSec: Double, fadeEdges: Boolean): Float {
        if (!fadeEdges || totalSec <= 0.3) return 1f
        val fadeSec = min(1.2, totalSec * 0.25)
        if (fadeSec < 0.1) return 1f
        val inGain = (timeSec / fadeSec).coerceIn(0.0, 1.0)
        val outGain = ((totalSec - timeSec) / fadeSec).coerceIn(0.0, 1.0)
        return min(inGain, outGain).toFloat()
    }

    /** Soft-clipping stereo mix of original sample and music sample (each in -32768..32767). */
    fun mixSample(orig: Short, music: Short, origVol: Float, musicVol: Float, musicFade: Float): Short {
        val mixed = orig.toFloat() * clampVolume(origVol) + music.toFloat() * clampVolume(musicVol) * musicFade.coerceIn(0f, 1f)
        return mixed.roundToInt().coerceIn(-32767, 32767).toShort()
    }

    fun formatPercent(v: Float): String = "${(clampVolume(v) * 100f).roundToInt()}%"

    fun formatDuration(seconds: Double): String {
        val s = max(0.0, seconds)
        val mins = (s / 60.0).toInt()
        val rem = s - mins * 60.0
        return if (mins > 0) String.format(Locale.US, "%d:%04.1f", mins, rem)
        else String.format(Locale.US, "%.1fs", s)
    }

    fun formatClock(seconds: Float): String {
        val s = max(0f, seconds).toInt()
        return String.format(Locale.US, "%d:%02d", s / 60, s % 60)
    }
}
