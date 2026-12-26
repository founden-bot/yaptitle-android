package cc.yapcam.yapmark

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class MarkKind(val id: String) {
    TEXT("text"),
    LOGO("logo");

    companion object {
        fun of(raw: String?): MarkKind = entries.firstOrNull { it.id == raw } ?: TEXT
    }
}

enum class MarkStyle(val id: String) {
    CLEAN("clean"),
    BADGE("badge"),
    OUTLINE("outline"),
    TILED("tiled");

    companion object {
        fun of(raw: String?): MarkStyle = entries.firstOrNull { it.id == raw } ?: BADGE
    }
}

enum class MarkPosition(val id: String) {
    TOP_LEFT("topLeft"),
    TOP_RIGHT("topRight"),
    CENTER("center"),
    BOTTOM_LEFT("bottomLeft"),
    BOTTOM_RIGHT("bottomRight");

    companion object {
        fun of(raw: String?): MarkPosition = entries.firstOrNull { it.id == raw } ?: BOTTOM_RIGHT
    }
}

enum class MarkColor(val id: String, val argb: Int) {
    WHITE("white", 0xFFFFFFFF.toInt()),
    AMBER("amber", 0xFFFBBF24.toInt()),
    BLACK("black", 0xFF14141A.toInt()),
    SKY("sky", 0xFF38BDF8.toInt()),
    CORAL("coral", 0xFFFF6161.toInt());

    companion object {
        fun of(raw: String?): MarkColor = entries.firstOrNull { it.id == raw } ?: WHITE
    }
}

data class MarkSettings(
    val kind: MarkKind = MarkKind.TEXT,
    val text: String = "@yapcam",
    val style: MarkStyle = MarkStyle.BADGE,
    val position: MarkPosition = MarkPosition.BOTTOM_RIGHT,
    val color: MarkColor = MarkColor.WHITE,
    val opacity: Float = 0.80f,
    val scale: Float = 0.50f,
)

object MarkModel {
    fun clampOpacity(v: Float): Float = min(1.0f, max(0.20f, v))
    fun clampScale(v: Float): Float = min(1.0f, max(0.20f, v))

    fun effectiveText(raw: String): String {
        val t = raw.trim()
        return if (t.isEmpty()) "@yapcam" else t.take(48)
    }

    fun opacityPercent(opacity: Float): Int = (clampOpacity(opacity) * 100f).roundToInt()
    fun scalePercent(scale: Float): Int = (clampScale(scale) * 100f).roundToInt()

    fun formatTime(seconds: Double): String {
        val s = max(0, seconds.toInt())
        return "%d:%02d".format(s / 60, s % 60)
    }

    fun formatResolution(width: Int, height: Int): String = "${max(1, width)}x${max(1, height)}"
}
