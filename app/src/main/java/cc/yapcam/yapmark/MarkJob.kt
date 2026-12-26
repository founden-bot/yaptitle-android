package cc.yapcam.yapmark

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlayEffect
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import java.io.File
import java.io.FileInputStream
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

class MarkJob(private val context: Context, initial: Project) {
    sealed interface Phase {
        data object Idle : Phase
        data class Rendering(val progress: Float) : Phase
        data object Ready : Phase
        data class Failed(val message: String) : Phase
    }

    private val library = Library.of(context)
    private val main = Handler(Looper.getMainLooper())

    var project by mutableStateOf(initial)
        private set
    var phase by mutableStateOf<Phase>(if (library.renderedFile(initial).exists()) Phase.Ready else Phase.Idle)
        private set
    var playing by mutableStateOf(false)
        private set
    var showOriginal by mutableStateOf(false)
        private set
    var saved by mutableStateOf(false)
        private set
    var previewVersion by mutableFloatStateOf(0f)
        private set

    val player: ExoPlayer = ExoPlayer.Builder(context).build().apply {
        repeatMode = Player.REPEAT_MODE_ALL
        volume = 0f
        addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
        })
    }

    private var transformer: Transformer? = null
    private var progressTick: Runnable? = null

    init {
        loadSource(if (phase is Phase.Ready) library.renderedFile(project) else library.sourceFile(project))
    }

    private fun loadSource(file: File) {
        player.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
        player.prepare()
    }

    fun togglePlay() {
        if (player.isPlaying) player.pause() else player.play()
    }

    fun pause() {
        player.pause()
    }

    fun compareOriginal(orig: Boolean) {
        if (showOriginal == orig) return
        showOriginal = orig
        val file = if (orig || !library.renderedFile(project).exists()) library.sourceFile(project) else library.renderedFile(project)
        loadSource(file)
    }

    fun updateSettings(transform: (MarkSettings) -> MarkSettings) {
        val next = project.copy(settings = transform(project.settings), renderedBytes = null)
        library.renderedFile(next).delete()
        project = next
        library.update(next)
        phase = Phase.Idle
        saved = false
        showOriginal = false
        previewVersion += 1f
    }

    fun setLogo(bitmap: Bitmap) {
        val updated = library.saveLogo(project, bitmap).copy(renderedBytes = null)
        library.renderedFile(updated).delete()
        project = updated
        library.update(updated)
        phase = Phase.Idle
        saved = false
        showOriginal = false
        previewVersion += 1f
    }

    fun renderOverlayBitmap(width: Int, height: Int): Bitmap {
        val w = max(2, width)
        val h = max(2, height)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val settings = project.settings
        val alphaInt = (MarkModel.clampOpacity(settings.opacity) * 255f).toInt().coerceIn(20, 255)
        val shortSide = min(w, h).toFloat()
        val margin = max(16f, shortSide * 0.045f)
        val scale = MarkModel.clampScale(settings.scale)
        val logo = if (settings.kind == MarkKind.LOGO) library.logoBitmap(project) else null

        if (settings.style == MarkStyle.TILED) {
            drawTiled(canvas, w.toFloat(), h.toFloat(), shortSide, scale, alphaInt, settings, logo)
        } else {
            drawSingle(canvas, w.toFloat(), h.toFloat(), shortSide, margin, scale, alphaInt, settings, logo)
        }
        return bmp
    }

    private fun drawSingle(
        canvas: Canvas,
        w: Float,
        h: Float,
        shortSide: Float,
        margin: Float,
        scale: Float,
        alphaInt: Int,
        settings: MarkSettings,
        logo: Bitmap?,
    ) {
        if (settings.kind == MarkKind.LOGO && logo != null) {
            val maxW = shortSide * (0.14f + scale * 0.24f)
            val aspect = max(0.2f, logo.width.toFloat() / max(1, logo.height))
            val drawW = if (aspect >= 1f) maxW else maxW * aspect
            val drawH = if (aspect >= 1f) maxW / aspect else maxW
            val (ox, oy) = anchorOrigin(drawW, drawH, w, h, margin, settings.position)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { alpha = alphaInt }
            canvas.drawBitmap(logo, null, RectF(ox, oy, ox + drawW, oy + drawH), paint)
            return
        }

        val label = MarkModel.effectiveText(settings.text)
        val textSize = max(14f, shortSide * (0.032f + scale * 0.048f))
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.textSize = textSize
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            color = settings.color.argb
            alpha = alphaInt
        }
        val textW = paint.measureText(label)
        val fm = paint.fontMetrics
        val textH = fm.descent - fm.ascent
        val padH = if (settings.style == MarkStyle.BADGE) textSize * 0.55f else 6f
        val padV = if (settings.style == MarkStyle.BADGE) textSize * 0.28f else 4f
        val boxW = textW + padH * 2f
        val boxH = textH + padV * 2f
        val (ox, oy) = anchorOrigin(boxW, boxH, w, h, margin, settings.position)

        if (settings.style == MarkStyle.BADGE) {
            val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (settings.color == MarkColor.BLACK) Color.WHITE else Color.BLACK
                alpha = (alphaInt * 0.72f).toInt()
            }
            val r = RectF(ox, oy, ox + boxW, oy + boxH)
            canvas.drawRoundRect(r, boxH * 0.5f, boxH * 0.5f, bg)
        } else if (settings.style == MarkStyle.OUTLINE) {
            val stroke = Paint(paint).apply {
                style = Paint.Style.STROKE
                strokeWidth = max(2f, textSize * 0.12f)
                color = if (settings.color == MarkColor.BLACK) Color.WHITE else Color.BLACK
                alpha = alphaInt
            }
            canvas.drawText(label, ox + padH, oy + padV - fm.ascent, stroke)
        } else {
            paint.setShadowLayer(max(2f, textSize * 0.14f), 0f, max(1f, textSize * 0.05f), Color.argb((alphaInt * 0.65f).toInt(), 0, 0, 0))
        }
        canvas.drawText(label, ox + padH, oy + padV - fm.ascent, paint)
    }

    private fun drawTiled(
        canvas: Canvas,
        w: Float,
        h: Float,
        shortSide: Float,
        scale: Float,
        alphaInt: Int,
        settings: MarkSettings,
        logo: Bitmap?,
    ) {
        canvas.save()
        canvas.translate(w / 2f, h / 2f)
        canvas.rotate(-30f)
        val diag = hypot(w.toDouble(), h.toDouble()).toFloat()

        if (settings.kind == MarkKind.LOGO && logo != null) {
            val itemW = shortSide * (0.10f + scale * 0.14f)
            val aspect = max(0.2f, logo.width.toFloat() / max(1, logo.height))
            val drawW = if (aspect >= 1f) itemW else itemW * aspect
            val drawH = if (aspect >= 1f) itemW / aspect else itemW
            val stepX = max(drawW * 1.9f, shortSide * 0.34f)
            val stepY = max(drawH * 2.2f, shortSide * 0.28f)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { alpha = alphaInt }
            var row = 0
            var y = -diag * 0.65f
            while (y < diag * 0.65f) {
                var x = -diag * 0.65f + (if (row % 2 == 0) 0f else stepX * 0.5f)
                while (x < diag * 0.65f) {
                    canvas.drawBitmap(logo, null, RectF(x - drawW / 2f, y - drawH / 2f, x + drawW / 2f, y + drawH / 2f), paint)
                    x += stepX
                }
                y += stepY
                row++
            }
        } else {
            val label = MarkModel.effectiveText(settings.text)
            val textSize = max(13f, shortSide * (0.028f + scale * 0.036f))
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.textSize = textSize
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                color = settings.color.argb
                alpha = alphaInt
            }
            val textW = paint.measureText(label)
            val fm = paint.fontMetrics
            val textH = fm.descent - fm.ascent
            val stepX = max(textW + shortSide * 0.16f, shortSide * 0.36f)
            val stepY = max(textH * 3.4f, shortSide * 0.24f)
            var row = 0
            var y = -diag * 0.65f
            while (y < diag * 0.65f) {
                var x = -diag * 0.65f + (if (row % 2 == 0) 0f else stepX * 0.5f)
                while (x < diag * 0.65f) {
                    canvas.drawText(label, x - textW / 2f, y - textH / 2f - fm.ascent, paint)
                    x += stepX
                }
                y += stepY
                row++
            }
        }
        canvas.restore()
    }

    private fun anchorOrigin(boxW: Float, boxH: Float, w: Float, h: Float, margin: Float, pos: MarkPosition): Pair<Float, Float> = when (pos) {
        MarkPosition.TOP_LEFT -> margin to margin
        MarkPosition.TOP_RIGHT -> max(margin, w - boxW - margin) to margin
        MarkPosition.CENTER -> ((w - boxW) / 2f) to ((h - boxH) / 2f)
        MarkPosition.BOTTOM_LEFT -> margin to max(margin, h - boxH - margin)
        MarkPosition.BOTTOM_RIGHT -> max(margin, w - boxW - margin) to max(margin, h - boxH - margin)
    }

    @OptIn(UnstableApi::class)
    fun applyWatermark(onDone: () -> Unit = {}) {
        pause()
        saved = false
        phase = Phase.Rendering(0.05f)
        val src = library.sourceFile(project)
        val dst = library.renderedFile(project)
        dst.delete()

        val overlayBmp = renderOverlayBitmap(project.width, project.height)
        val overlay = BitmapOverlay.createStaticBitmapOverlay(overlayBmp)
        val edited = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(src)))
            .setEffects(Effects(emptyList(), listOf(OverlayEffect(listOf(overlay)))))
            .build()

        val t = Transformer.Builder(context)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    stopTick()
                    val bytes = dst.length()
                    val updated = project.copy(renderedBytes = bytes)
                    project = updated
                    library.update(updated)
                    library.recordSave(updated)
                    phase = Phase.Ready
                    showOriginal = false
                    loadSource(dst)
                    onDone()
                }

                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    stopTick()
                    phase = Phase.Failed(exportException.localizedMessage ?: context.getString(R.string.export_failed))
                }
            })
            .build()
        transformer = t
        t.start(edited, dst.absolutePath)

        val holder = ProgressHolder()
        val r = object : Runnable {
            override fun run() {
                if (phase !is Phase.Rendering) return
                val state = t.getProgress(holder)
                if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                    phase = Phase.Rendering((holder.progress / 100f).coerceIn(0.05f, 0.99f))
                }
                main.postDelayed(this, 120L)
            }
        }
        progressTick = r
        main.postDelayed(r, 120L)
    }

    fun saveToGallery(onSaved: () -> Unit = {}) {
        val file = library.renderedFile(project)
        if (!file.exists()) {
            applyWatermark { saveToGallery(onSaved) }
            return
        }
        runCatching {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, "${project.title}_yapmark.mp4")
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Yapmark")
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return
            resolver.openOutputStream(uri)?.use { out ->
                FileInputStream(file).use { it.copyTo(out) }
            }
            saved = true
            onSaved()
        }.onFailure {
            phase = Phase.Failed(it.localizedMessage ?: context.getString(R.string.export_failed))
        }
    }

    fun shareIntent(): Intent? {
        val file = library.renderedFile(project)
        if (!file.exists()) return null
        val uri = FileProvider.getUriForFile(context, "${BuildConfig.APPLICATION_ID}.files", file)
        return Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private fun stopTick() {
        progressTick?.let { main.removeCallbacks(it) }
        progressTick = null
    }

    fun leave() {
        stopTick()
        runCatching { transformer?.cancel() }
        transformer = null
        player.release()
    }
}
