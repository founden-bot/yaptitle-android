package cc.yapcam.yaptitle

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** Draws a video's captions. What plays in the app and what is written into the saved video both come from [at], so the saved video is what was seen. */
class Artist(private val faces: Faces) {
    /** A caption on a picture: its drawing, the middle of it from the top left, and how it comes in. */
    class Placed(val bitmap: Bitmap, val x: Float, val y: Float, val scale: Float, val alpha: Float)

    private var lines: List<Line> = emptyList()
    private var style = Style()
    private var locale: Locale = Locale.getDefault()
    private var drawn: Pair<String, Bitmap?>? = null

    @Synchronized fun show(lines: List<Line>, style: Style, language: String) {
        // Moved up or down only: the drawing stays as it is.
        if (lines !== this.lines || style.copy(height = this.style.height) != this.style) drawn = null
        this.lines = lines; this.style = style; locale = Locale.forLanguageTag(language)
    }

    /** The caption showing at [time] on a picture of this size. It is drawn once for each word that lights up in it; the way it comes in only moves that drawing. */
    @Synchronized fun at(time: Double, width: Int, height: Int): Placed? {
        val line = lines.lastOrNull { it.start <= time && time < it.end }?.takeIf { it.words.isNotEmpty() } ?: return null
        val look = style.chosen
        val spoken = if (look.spoken == Look.Spoken.STILL) null else line.spoken(time)
        val key = "${line.id}/${spoken ?: -1}/${width}x$height"
        if (drawn?.first != key) drawn = key to draw(line, spoken, style, width, height, locale)
        return place(drawn?.second ?: return null, width, height, time - line.start)
    }

    private fun place(bitmap: Bitmap, width: Int, height: Int, since: Double): Placed {
        val half = bitmap.height / 2f
        val x = width / 2f
        // A caption stays whole inside the picture, however low or high it was put.
        val y = if (bitmap.height >= height) height / 2f else (height * (1 - style.height)).toFloat().coerceIn(half, height - half)
        val share = since / 0.16
        if (share < 0 || share >= 1) return Placed(bitmap, x, y, 1f, 1f)
        return when (style.chosen.motion) {
            Look.Motion.NONE -> Placed(bitmap, x, y, 1f, 1f)
            // Grows a little past its size and settles.
            Look.Motion.POP -> Placed(bitmap, x, y, (if (share < 0.7) 0.72 + 0.34 * (share / 0.7) else 1.06 - 0.06 * ((share - 0.7) / 0.3)).toFloat(), 1f)
            Look.Motion.RISE -> { val eased = 1 - (1 - share).pow(3); Placed(bitmap, x, (y + bitmap.height * 0.16 * (1 - eased)).toFloat(), 1f, eased.toFloat()) }
        }
    }

    /** The caption alone, on nothing. */
    fun draw(line: Line, spoken: Int?, style: Style, width: Int, height: Int, locale: Locale = Locale.getDefault()): Bitmap? {
        if (width < 2 || height < 2) return null
        // Sized by the short side, so a caption reads the same on a phone held either way.
        return draw(line, spoken, style, (min(width, height) * style.chosen.scale * style.size).toFloat(), width * (if (height > width) 0.88f else 0.8f), locale)
    }

    fun draw(line: Line, spoken: Int?, style: Style, wanted: Float, widest: Float, locale: Locale = Locale.getDefault()): Bitmap? {
        val look = style.chosen
        val words = line.words.map { if (look.capitals) it.text.uppercase(locale) else it.text }
        if (words.isEmpty()) return null
        var points = wanted
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { typeface = faces.of(look.face); textSize = points; textLocale = locale; strokeJoin = Paint.Join.ROUND }
        // A long word in a long language shrinks to fit instead of breaking inside.
        repeat(4) {
            val longest = words.maxOf { paint.measureText(it) }
            if (longest > widest) { points *= max(0.5f, widest / longest * 0.98f); paint.textSize = points }
        }
        // Broken into rows here and only between words: Android would also break inside a word, after a hyphen or between any two Chinese characters, while a word is drawn whole.
        val rows = Captions.rows(words.map { paint.measureText(it) }, line.words.map { it.spaced }, paint.measureText(" "), widest)
        val text = StringBuilder()
        val begins = IntArray(words.size)
        words.forEachIndexed { i, w -> begins[i] = text.length; text.append(w); if (i + 1 in rows) text.append('\n') else if (line.words[i].spaced && i < words.size - 1) text.append(' ') }
        val direction = if (TextDirectionHeuristics.FIRSTSTRONG_LTR.isRtl(text, 0, text.length)) TextDirectionHeuristics.RTL else TextDirectionHeuristics.LTR
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, ceil(widest * 1.5f).toInt()).setAlignment(Layout.Alignment.ALIGN_CENTER).setIncludePad(false)
            .setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE).setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE).setTextDirection(direction).build()
        val left = (0 until layout.lineCount).minOf { layout.getLineLeft(it) }
        val right = (0 until layout.lineCount).maxOf { layout.getLineRight(it) }
        val edge = ceil(points * (if (look.backing == Look.Backing.GLOW) 0.9f else 0.5f))
        val wide = ceil(right - left + edge * 2).toInt() + 2
        val high = ceil(layout.height + edge * 2).toInt() + 2
        if (wide > 8000 || high > 8000) return null
        val bitmap = Bitmap.createBitmap(wide, high, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val places = words.indices.map { i ->
            val row = layout.getLineForOffset(begins[i]); val long = paint.measureText(words[i])
            val x = layout.getPrimaryHorizontal(begins[i]) - (if (layout.isRtlCharAt(begins[i])) long else 0f) - left + edge
            val base = layout.getLineBaseline(row) + edge
            Place(x, base, RectF(x, base + paint.ascent(), x + long, base + paint.descent()))
        }
        /** What the word shows of itself: 0 for one that has not come in yet. */
        fun seen(i: Int) = look.spoken != Look.Spoken.ARRIVING || (spoken != null && i <= spoken)
        fun each(color: (Int) -> Int, offset: Float = 0f) { for (i in words.indices) if (seen(i)) { paint.color = color(i); canvas.drawText(words[i], places[i].x + offset, places[i].base, paint) } }
        fun plate(color: Int) {
            paint.color = color
            val inset = points * 0.06f; val tall = points * 0.2f
            canvas.drawRoundRect(RectF(inset, tall, wide - inset, high - tall), points * 0.34f, points * 0.34f, paint)
        }
        fun shadow(down: Float, blur: Float, color: Int, times: Int) {
            // Only the shadow is wanted here: the letters themselves are drawn outside the picture, so half-lit words are not laid over each other and grow bright.
            val away = wide * 2f
            paint.setShadowLayer(points * blur * 0.86f, -away, points * down, color)
            repeat(times) { each({ Color.BLACK }, away) }
            paint.clearShadowLayer()
        }
        when (look.backing) {
            Look.Backing.PLATE -> plate(look.plate)
            Look.Backing.TINTED -> plate(style.tintColor)
            Look.Backing.OUTLINE -> {
                shadow(0.04f, 0.2f, alpha(Look.BLACK, 0.45), 1)
                // The outline lies under the words, so letters keep their full weight.
                paint.style = Paint.Style.STROKE; paint.strokeWidth = points * if (look.capitals) 0.2f else 0.17f
                each({ alpha(Look.BLACK, 0.92) })
                paint.style = Paint.Style.FILL
            }
            Look.Backing.SHADOW -> shadow(0.05f, 0.22f, alpha(Look.BLACK, 0.85), 2)
            Look.Backing.GLOW -> { shadow(0.03f, 0.2f, alpha(Look.BLACK, 0.7), 1); shadow(0f, 0.7f, alpha(style.tintColor, 0.95), 2) }
        }
        val ink = style.inkColor; val tint = style.tintColor
        if (look.spoken == Look.Spoken.PLATE && spoken != null) places.getOrNull(spoken)?.let {
            paint.color = tint
            canvas.drawRoundRect(RectF(it.box).apply { inset(-points * 0.12f, points * 0.02f) }, points * 0.2f, points * 0.2f, paint)
        }
        each({ i -> when (look.spoken) {
            Look.Spoken.STILL, Look.Spoken.ARRIVING -> ink
            Look.Spoken.COLOR -> if (i == spoken) tint else ink
            Look.Spoken.PLATE -> if (i == spoken) Look.on(tint) else ink
            Look.Spoken.LIT -> if (spoken != null && i <= spoken) ink else alpha(ink, 0.45)
        } })
        return bitmap
    }

    private class Place(val x: Float, val base: Float, val box: RectF)
    private fun alpha(color: Int, share: Double) = Color.argb((255 * share).toInt(), Color.red(color), Color.green(color), Color.blue(color))
}
