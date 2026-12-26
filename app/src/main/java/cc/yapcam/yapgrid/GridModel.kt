package cc.yapcam.yapgrid

import android.graphics.RectF
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/** Pure Kotlin rectangle so geometry stays JVM unit-testable without android.graphics mocks. */
data class SlotRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    fun width(): Float = right - left
    fun height(): Float = bottom - top
    fun centerX(): Float = (left + right) * 0.5f
    fun centerY(): Float = (top + bottom) * 0.5f
    fun toRectF(): RectF = RectF(left, top, right, bottom)
}

enum class GridLayout(val key: String, val slotCount: Int) {
    SIDE_BY_SIDE("sideBySide", 2),
    TOP_BOTTOM("topBottom", 2),
    TRIPLE("triple", 3),
    QUAD("quad", 4),
    PIP("pip", 2);

    companion object {
        fun fromKey(k: String?): GridLayout = entries.firstOrNull { it.key == k } ?: SIDE_BY_SIDE
    }
}

enum class GridAspect(val key: String, val label: String, val ratioW: Int, val ratioH: Int) {
    PORTRAIT("portrait", "9:16", 9, 16),
    SQUARE("square", "1:1", 1, 1),
    SOCIAL("social", "4:5", 4, 5),
    LANDSCAPE("landscape", "16:9", 16, 9);

    val ratio: Float get() = ratioW.toFloat() / ratioH.toFloat()

    companion object {
        fun fromKey(k: String?): GridAspect = entries.firstOrNull { it.key == k } ?: PORTRAIT
    }
}

enum class GridAudioMix(val key: String) {
    ALL("all"),
    FIRST_ONLY("firstOnly"),
    SECOND_ONLY("secondOnly"),
    MUTE("mute");

    companion object {
        fun fromKey(k: String?): GridAudioMix = entries.firstOrNull { it.key == k } ?: ALL
    }
}

enum class GridFrameColor(val key: String, val argb: Int) {
    DARK("dark", 0xFF061320.toInt()),
    BLACK("black", 0xFF000000.toInt()),
    WHITE("white", 0xFFFFFFFF.toInt()),
    CYAN("cyan", 0xFF38BDF8.toInt());

    companion object {
        fun fromKey(k: String?): GridFrameColor = entries.firstOrNull { it.key == k } ?: DARK
    }
}

data class GridSettings(
    val layout: GridLayout = GridLayout.SIDE_BY_SIDE,
    val aspect: GridAspect = GridAspect.PORTRAIT,
    val audio: GridAudioMix = GridAudioMix.ALL,
    val spacing: Float = 8f,
    val cornerRadius: Float = 14f,
    val frameColor: GridFrameColor = GridFrameColor.DARK,
) {
    fun badgeSummary(): String = when (layout) {
        GridLayout.SIDE_BY_SIDE -> "Side by side"
        GridLayout.TOP_BOTTOM -> "Top & bottom"
        GridLayout.TRIPLE -> "3-clip"
        GridLayout.QUAD -> "2x2 grid"
        GridLayout.PIP -> "PiP"
    } + " · ${aspect.label}"
}

object GridModel {
    /** Computes exact pixel SlotRect slots for the chosen layout inside (width x height) with spacing. */
    fun slotRects(layout: GridLayout, width: Float, height: Float, spacing: Float): List<SlotRect> {
        val w = max(2f, width)
        val h = max(2f, height)
        val pad = spacing.coerceIn(0f, min(w, h) * 0.08f)

        return when (layout) {
            GridLayout.SIDE_BY_SIDE -> {
                val tileW = (w - pad * 3f) / 2f
                val tileH = h - pad * 2f
                listOf(
                    SlotRect(pad, pad, pad + tileW, pad + tileH),
                    SlotRect(pad * 2f + tileW, pad, pad * 2f + tileW * 2f, pad + tileH),
                )
            }
            GridLayout.TOP_BOTTOM -> {
                val tileW = w - pad * 2f
                val tileH = (h - pad * 3f) / 2f
                listOf(
                    SlotRect(pad, pad, pad + tileW, pad + tileH),
                    SlotRect(pad, pad * 2f + tileH, pad + tileW, pad * 2f + tileH * 2f),
                )
            }
            GridLayout.TRIPLE -> {
                val topH = (h - pad * 3f) * 0.54f
                val botH = (h - pad * 3f) - topH
                val halfW = (w - pad * 3f) / 2f
                listOf(
                    SlotRect(pad, pad, w - pad, pad + topH),
                    SlotRect(pad, pad * 2f + topH, pad + halfW, pad * 2f + topH + botH),
                    SlotRect(pad * 2f + halfW, pad * 2f + topH, pad * 2f + halfW * 2f, pad * 2f + topH + botH),
                )
            }
            GridLayout.QUAD -> {
                val halfW = (w - pad * 3f) / 2f
                val halfH = (h - pad * 3f) / 2f
                listOf(
                    SlotRect(pad, pad, pad + halfW, pad + halfH),
                    SlotRect(pad * 2f + halfW, pad, pad * 2f + halfW * 2f, pad + halfH),
                    SlotRect(pad, pad * 2f + halfH, pad + halfW, pad * 2f + halfH * 2f),
                    SlotRect(pad * 2f + halfW, pad * 2f + halfH, pad * 2f + halfW * 2f, pad * 2f + halfH * 2f),
                )
            }
            GridLayout.PIP -> {
                val full = SlotRect(pad, pad, w - pad, h - pad)
                val insetW = full.width() * 0.36f
                val insetH = full.height() * 0.36f
                val margin = max(pad, min(w, h) * 0.04f)
                val pip = SlotRect(
                    full.right - insetW - margin,
                    full.bottom - insetH - margin,
                    full.right - margin,
                    full.bottom - margin,
                )
                listOf(full, pip)
            }
        }
    }

    /** Computes 16-aligned export width & height capped at maxLongSide. */
    fun exportDimensions(aspect: GridAspect, maxLongSide: Int): Pair<Int, Int> {
        val (baseW, baseH) = when (aspect) {
            GridAspect.PORTRAIT -> 720 to 1280
            GridAspect.SQUARE -> 720 to 720
            GridAspect.SOCIAL -> 720 to 900
            GridAspect.LANDSCAPE -> 1280 to 720
        }
        val scale = min(1.0, maxLongSide.toDouble() / max(baseW, baseH).toDouble())
        val w = max(160, ((baseW * scale).toInt() / 16) * 16)
        val h = max(160, ((baseH * scale).toInt() / 16) * 16)
        return w to h
    }

    fun formatDuration(seconds: Double): String {
        val s = max(0.0, seconds)
        val mins = (s / 60.0).toInt()
        val rem = s - mins * 60.0
        return if (mins > 0) String.format(Locale.US, "%d:%04.1f", mins, rem)
        else String.format(Locale.US, "%.1fs", s)
    }
}
