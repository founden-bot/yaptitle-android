package cc.yapcam.yapblur

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Renders active blur tracks onto a Bitmap for live photo preview and full-resolution export. */
object PhotoBlur {
    fun render(source: Bitmap, state: BlurRenderState): Bitmap {
        val out = source.copy(Bitmap.Config.ARGB_8888, true)
        if (state.before) return out
        val active = state.tracks.mapNotNull { track ->
            if (!track.enabled) null else track.renderRectAt(0.0)?.let { it to track.shape }
        }
        if (active.isEmpty()) return out

        val w = out.width
        val h = out.height
        val shortSide = min(w, h).toFloat()
        val strength = state.settings.strength.coerceIn(0.15f, 1.0f)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        for ((norm, shape) in active) {
            val left = (norm.x * w).toFloat().coerceIn(0f, w.toFloat())
            val top = (norm.y * h).toFloat().coerceIn(0f, h.toFloat())
            val right = (norm.maxX * w).toFloat().coerceIn(left, w.toFloat())
            val bottom = (norm.maxY * h).toFloat().coerceIn(top, h.toFloat())
            val rectF = RectF(left, top, right, bottom)
            if (rectF.width() < 2f || rectF.height() < 2f) continue

            val clip = Path().apply {
                if (shape == BlurShape.OVAL) {
                    addOval(rectF, Path.Direction.CW)
                } else {
                    val r = min(rectF.width(), rectF.height()) * 0.16f
                    addRoundRect(rectF, r, r, Path.Direction.CW)
                }
            }

            canvas.save()
            canvas.clipPath(clip)
            when (state.settings.style) {
                BlurStyle.SOLID -> {
                    paint.color = Color.rgb(13, 13, 23)
                    canvas.drawRect(rectF, paint)
                }
                BlurStyle.PIXELATE -> {
                    val block = max(6f, shortSide * 0.045f * strength)
                    val srcRect = Rect(
                        left.toInt().coerceIn(0, w - 1),
                        top.toInt().coerceIn(0, h - 1),
                        right.roundToInt().coerceIn(1, w),
                        bottom.roundToInt().coerceIn(1, h),
                    )
                    val cw = max(1, srcRect.width())
                    val ch = max(1, srcRect.height())
                    val smallW = max(2, (cw / block).roundToInt())
                    val smallH = max(2, (ch / block).roundToInt())
                    val crop = Bitmap.createBitmap(source, srcRect.left, srcRect.top, cw, ch)
                    val tiny = Bitmap.createScaledBitmap(crop, smallW, smallH, true)
                    val pixelated = Bitmap.createScaledBitmap(tiny, cw, ch, false)
                    paint.isFilterBitmap = false
                    canvas.drawBitmap(pixelated, null, rectF, paint)
                    paint.isFilterBitmap = true
                    crop.recycle(); tiny.recycle(); pixelated.recycle()
                }
                BlurStyle.GAUSSIAN -> {
                    val pad = max(8, (shortSide * 0.04f * strength).roundToInt())
                    val sx = (left.toInt() - pad).coerceIn(0, w - 1)
                    val sy = (top.toInt() - pad).coerceIn(0, h - 1)
                    val ex = (right.roundToInt() + pad).coerceIn(sx + 1, w)
                    val ey = (bottom.roundToInt() + pad).coerceIn(sy + 1, h)
                    val cw = ex - sx
                    val ch = ey - sy
                    val downScale = max(4f, shortSide * 0.045f * strength)
                    val smallW = max(3, (cw / downScale).roundToInt())
                    val smallH = max(3, (ch / downScale).roundToInt())
                    val crop = Bitmap.createBitmap(source, sx, sy, cw, ch)
                    val tiny = Bitmap.createScaledBitmap(crop, smallW, smallH, true)
                    val soft = Bitmap.createScaledBitmap(tiny, cw, ch, true)
                    canvas.drawBitmap(soft, null, RectF(sx.toFloat(), sy.toFloat(), ex.toFloat(), ey.toFloat()), paint)
                    crop.recycle(); tiny.recycle(); soft.recycle()
                }
            }
            canvas.restore()
        }
        return out
    }
}
