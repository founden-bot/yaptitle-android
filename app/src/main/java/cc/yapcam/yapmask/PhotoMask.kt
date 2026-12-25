package cc.yapcam.yapmask

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Renders person cutout & background replacement onto a Bitmap for live photo preview and full-res export. */
object PhotoMask {
    fun render(source: Bitmap, state: MaskRenderState): Bitmap {
        val w = source.width
        val h = source.height
        val sample = if (state.before) null else state.timeline.nearestAt(0.0)
        if (sample == null) return source.copy(Bitmap.Config.ARGB_8888, false)

        val bgBitmap: Bitmap? = when (state.settings.mode) {
            BackgroundMode.TRANSPARENT -> if (state.forExport) null else makeCheckerboard(w, h)
            BackgroundMode.BLUR -> makeBlurBackground(source, state.settings.blurStrength)
            BackgroundMode.COLOR -> makeColorBackground(w, h, state.settings.backdrop)
            BackgroundMode.PHOTO -> makePhotoBackground(w, h, state.bgBitmap)
        }

        val fgPixels = IntArray(w * h)
        source.getPixels(fgPixels, 0, w, 0, 0, w, h)
        val bgPixels = if (bgBitmap != null) {
            IntArray(w * h).also { bgBitmap.getPixels(it, 0, w, 0, 0, w, h) }
        } else null
        bgBitmap?.recycle()

        val outPixels = IntArray(w * h)
        val mw = sample.width
        val mh = sample.height
        val alphaData = sample.alpha
        val halfBand = 0.06f + state.settings.edgeSoftness.coerceIn(0f, 1f) * 0.24f
        val lo = 0.5f - halfBand
        val hi = 0.5f + halfBand
        val invSpan = 1f / max(0.001f, hi - lo)

        for (y in 0 until h) {
            val my = (y * mh / h).coerceIn(0, mh - 1)
            val mRow = my * mw
            val pRow = y * w
            for (x in 0 until w) {
                val mx = (x * mw / w).coerceIn(0, mw - 1)
                val raw = (alphaData[mRow + mx].toInt() and 0xFF) / 255f
                val t = ((raw - lo) * invSpan).coerceIn(0f, 1f)
                val a = t * t * (3f - 2f * t)
                val fg = fgPixels[pRow + x]
                if (bgPixels == null) {
                    val outA = (a * 255f).roundToInt().coerceIn(0, 255)
                    outPixels[pRow + x] = (outA shl 24) or (fg and 0x00FFFFFF)
                } else {
                    val bg = bgPixels[pRow + x]
                    val fr = (fg shr 16) and 0xFF
                    val fgC = (fg shr 8) and 0xFF
                    val fb = fg and 0xFF
                    val br = (bg shr 16) and 0xFF
                    val bgC = (bg shr 8) and 0xFF
                    val bb = bg and 0xFF
                    val r = (br + (fr - br) * a).roundToInt().coerceIn(0, 255)
                    val g = (bgC + (fgC - bgC) * a).roundToInt().coerceIn(0, 255)
                    val b = (bb + (fb - bb) * a).roundToInt().coerceIn(0, 255)
                    outPixels[pRow + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                }
            }
        }
        return Bitmap.createBitmap(outPixels, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun makeBlurBackground(source: Bitmap, strength: Float): Bitmap {
        val factor = 8f + strength.coerceIn(0.05f, 1f) * 28f
        val sw = max(8, (source.width / factor).roundToInt())
        val sh = max(8, (source.height / factor).roundToInt())
        val tiny = Bitmap.createScaledBitmap(source, sw, sh, true)
        val soft = Bitmap.createScaledBitmap(tiny, source.width, source.height, true)
        if (tiny !== source) tiny.recycle()
        return soft
    }

    private fun makeColorBackground(w: Int, h: Int, backdrop: StudioBackdrop): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val sec = backdrop.secondaryArgb
        if (sec != null) {
            val p = Paint().apply {
                shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), backdrop.primaryArgb, sec, Shader.TileMode.CLAMP)
            }
            c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        } else {
            c.drawColor(backdrop.primaryArgb)
        }
        return bmp
    }

    private fun makePhotoBackground(w: Int, h: Int, bg: Bitmap?): Bitmap {
        if (bg == null || bg.isRecycled) return makeColorBackground(w, h, StudioBackdrop.EMERALD_STUDIO)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val scale = max(w.toFloat() / bg.width.toFloat(), h.toFloat() / bg.height.toFloat())
        val dw = (bg.width * scale).roundToInt()
        val dh = (bg.height * scale).roundToInt()
        val left = (w - dw) / 2
        val top = (h - dh) / 2
        c.drawBitmap(bg, null, Rect(left, top, left + dw, top + dh), Paint(Paint.FILTER_BITMAP_FLAG))
        return bmp
    }

    private fun makeCheckerboard(w: Int, h: Int): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p0 = Paint().apply { color = Color.rgb(36, 41, 41) }
        val p1 = Paint().apply { color = Color.rgb(56, 64, 61) }
        val tile = max(16, min(w, h) / 20)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p0)
        var y = 0
        var row = 0
        while (y < h) {
            var x = (row % 2) * tile
            while (x < w) {
                c.drawRect(x.toFloat(), y.toFloat(), (x + tile).toFloat(), (y + tile).toFloat(), p1)
                x += tile * 2
            }
            y += tile
            row++
        }
        return bmp
    }
}
