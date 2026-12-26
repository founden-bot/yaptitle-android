package cc.yapcam.yapslide

import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

enum class SlideAspect(val key: String, val label: String, val width: Int, val height: Int) {
    VERTICAL("vertical", "9:16", 544, 960),
    PORTRAIT("portrait", "4:5", 640, 800),
    SQUARE("square", "1:1", 720, 720),
    LANDSCAPE("landscape", "16:9", 960, 544);

    companion object {
        fun fromKey(k: String?): SlideAspect = entries.firstOrNull { it.key == k } ?: VERTICAL
    }
}

enum class SlideTransition(val key: String, val overlapSec: Double) {
    CROSSFADE("crossfade", 0.45),
    SLIDE("slide", 0.40),
    FADE("fade", 0.40),
    CUT("cut", 0.0);

    companion object {
        fun fromKey(k: String?): SlideTransition = entries.firstOrNull { it.key == k } ?: CROSSFADE
    }
}

enum class SlideMotion(val key: String) {
    ZOOM_IN("zoomIn"),
    PAN("pan"),
    STILL("still");

    companion object {
        fun fromKey(k: String?): SlideMotion = entries.firstOrNull { it.key == k } ?: ZOOM_IN
    }
}

enum class SlideFit(val key: String) {
    FILL("fill"),
    BLUR("blur");

    companion object {
        fun fromKey(k: String?): SlideFit = entries.firstOrNull { it.key == k } ?: FILL
    }
}

enum class BuiltInTrack(val key: String) {
    NONE("none"),
    LOFI("lofi"),
    PULSE("pulse"),
    AMBIENT("ambient"),
    GROOVE("groove");

    companion object {
        fun fromKey(k: String?): BuiltInTrack = entries.firstOrNull { it.key == k } ?: LOFI
    }
}

data class SlideSettings(
    val aspect: SlideAspect = SlideAspect.VERTICAL,
    val transition: SlideTransition = SlideTransition.CROSSFADE,
    val motion: SlideMotion = SlideMotion.ZOOM_IN,
    val fit: SlideFit = SlideFit.FILL,
    val secondsPerSlide: Double = 2.0,
    val builtInTrack: BuiltInTrack = BuiltInTrack.LOFI,
    val customAudioFileName: String? = null,
    val customAudioTitle: String? = null,
    val musicVolume: Double = 0.75,
)

object SlideModel {
    const val MIN_SECONDS = 1.0
    const val MAX_SECONDS = 5.0

    fun clampSeconds(v: Double): Double = min(MAX_SECONDS, max(MIN_SECONDS, round(v * 2.0) / 2.0))

    fun clampVolume(v: Double): Float = min(1.0, max(0.0, v)).toFloat()

    fun totalDuration(photoCount: Int, secondsPerSlide: Double, transition: SlideTransition): Double {
        if (photoCount <= 0) return 0.0
        val per = clampSeconds(secondsPerSlide)
        val overlap = if (transition == SlideTransition.CUT) 0.0 else min(transition.overlapSec, per * 0.35)
        return max(1.0, photoCount * per - max(0, photoCount - 1) * overlap)
    }

    fun formatDuration(seconds: Double): String {
        val c = max(0.0, seconds)
        if (c < 60.0) return String.format("%.1fs", c)
        val m = (c / 60.0).toInt()
        val s = (c % 60.0).toInt()
        return String.format("%d:%02d", m, s)
    }
}
