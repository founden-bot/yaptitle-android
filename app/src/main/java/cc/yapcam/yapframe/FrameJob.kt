package cc.yapcam.yapframe

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class SharpPick(
    val id: Int,
    val timeSeconds: Double,
    val score: Int,
    val thumb: Bitmap?,
)

class FrameJob(private val context: Context, initial: Project) {
    sealed interface Phase {
        data object Idle : Phase
        data object Exporting : Phase
        data object Ready : Phase
    }

    data class Saved(val uri: Uri, val mime: String)

    private val library = Library.of(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var previewJob: Job? = null

    var project by mutableStateOf(initial)
        private set
    var phase by mutableStateOf<Phase>(
        if (library.exported(initial)?.exists() == true && initial.exportedBytes > 0L) Phase.Ready else Phase.Idle
    )
        private set
    var previewBitmap by mutableStateOf<Bitmap?>(null)
        private set
    var sharpPicks by mutableStateOf<List<SharpPick>>(emptyList())
        private set
    var scanning by mutableStateOf(false)
        private set
    var saved by mutableStateOf<Saved?>(null)
    var trouble by mutableStateOf<String?>(null)

    init {
        loadPreview(project.settings.timeSeconds)
    }

    fun updateTime(seconds: Double) {
        val clamped = FrameModel.clampTime(seconds, project.seconds)
        updateSettings(project.settings.copy(timeSeconds = clamped))
        loadPreview(clamped)
    }

    fun stepFrames(delta: Int) {
        updateTime(FrameModel.stepFrame(project.settings.timeSeconds, delta, project.fps, project.seconds))
    }

    fun setFormat(format: PhotoFormat) = updateSettings(project.settings.copy(format = format))
    fun setCrop(crop: FrameCrop) {
        updateSettings(project.settings.copy(crop = crop))
        loadPreview(project.settings.timeSeconds)
    }

    private fun updateSettings(next: FrameSettings) {
        project = project.copy(settings = next, exportedName = "", exportedBytes = 0L)
        if (phase is Phase.Ready) phase = Phase.Idle
        saved = null
        library.keep(project)
    }

    private fun loadPreview(seconds: Double) {
        previewJob?.cancel()
        val src = library.original(project)
        val crop = project.settings.crop
        previewJob = scope.launch {
            val bmp = withContext(Dispatchers.IO) {
                extractFrame(src, seconds, scaledMax = 960)?.let { cropBitmap(it, crop) }
            }
            if (bmp != null) previewBitmap = bmp
        }
    }

    fun scanSharpest() {
        if (scanning) return
        scanning = true
        val src = library.original(project)
        val dur = project.seconds
        scope.launch {
            try {
                val picks = withContext(Dispatchers.IO) {
                    val retriever = MediaMetadataRetriever()
                    val raw = ArrayList<Triple<Double, Double, Bitmap>>()
                    try {
                        retriever.setDataSource(src.absolutePath)
                        val samples = 12
                        for (i in 0 until samples) {
                            val sec = FrameModel.clampTime(dur * (i + 0.5) / samples, dur)
                            val us = (sec * 1_000_000.0).toLong()
                            val frame = if (Build.VERSION.SDK_INT >= 27) {
                                retriever.getScaledFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST, 220, 220)
                            } else {
                                retriever.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST)
                            }
                            if (frame != null) {
                                raw.add(Triple(sec, sharpnessMetric(frame), frame))
                            }
                        }
                    } finally {
                        runCatching { retriever.release() }
                    }
                    if (raw.isEmpty()) return@withContext emptyList<SharpPick>()
                    val maxM = max(1.0, raw.maxOf { it.second })
                    raw.sortedByDescending { it.second }.take(5).mapIndexed { idx, (sec, m, bmp) ->
                        val norm = ((m / maxM) * 98.0).roundToInt().coerceIn(62, 99)
                        SharpPick(idx, sec, norm, bmp)
                    }
                }
                sharpPicks = picks
                android.util.Log.i("Yapframe", "Scanned ${picks.size} sharpest frames")
            } catch (e: Throwable) {
                android.util.Log.e("Yapframe", "Sharpest scan failed", e)
                trouble = e.message ?: context.getString(R.string.export_failed)
            } finally {
                scanning = false
            }
        }
    }

    fun extractPhoto() {
        if (phase is Phase.Exporting) return
        trouble = null
        phase = Phase.Exporting
        val snap = project
        val src = library.original(snap)
        val name = "frame.${snap.settings.format.ext}"
        val dest = File(library.folder(snap), name)

        scope.launch {
            try {
                val (bytes, w, h) = withContext(Dispatchers.IO) {
                    val full = extractFrame(src, snap.settings.timeSeconds, scaledMax = null)
                        ?: throw IllegalStateException("Frame unavailable")
                    val cropped = cropBitmap(full, snap.settings.crop)
                    if (cropped !== full) full.recycle()
                    try {
                        dest.delete()
                        dest.outputStream().use { out ->
                            val ok = when (snap.settings.format) {
                                PhotoFormat.Jpeg -> cropped.compress(Bitmap.CompressFormat.JPEG, 95, out)
                                PhotoFormat.Png -> cropped.compress(Bitmap.CompressFormat.PNG, 100, out)
                                PhotoFormat.Webp -> {
                                    @Suppress("DEPRECATION")
                                    val fmt = if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
                                    cropped.compress(fmt, 92, out)
                                }
                            }
                            if (!ok) throw IllegalStateException("Bitmap encode failed")
                        }
                        Triple(dest.length(), cropped.width, cropped.height)
                    } finally {
                        cropped.recycle()
                    }
                }
                require(bytes > 0L) { "Empty output photo" }
                project = project.copy(exportedName = name, exportedBytes = bytes, exportedWidth = w, exportedHeight = h)
                library.keep(project)
                phase = Phase.Ready
                android.util.Log.i("Yapframe", "Extracted ${w}x${h} ${snap.settings.format.label} -> $bytes bytes")
            } catch (e: Throwable) {
                android.util.Log.e("Yapframe", "Extract failed", e)
                trouble = context.getString(R.string.export_failed) + " " + (e.message ?: "")
                phase = Phase.Idle
            }
        }
    }

    fun saveToGallery(onSaved: () -> Unit = {}) {
        if (phase !is Phase.Ready) return
        val dest = library.exported(project)
        if (dest == null || !dest.exists()) { extractPhoto(); return }
        val fmt = project.settings.format
        scope.launch {
            try {
                val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val uri = withContext(Dispatchers.IO) {
                    publishToMediaStore(dest, "Yapframe_$stamp.${fmt.ext}", fmt.mime)
                }
                project = project.copy(saved = true)
                library.keep(project)
                library.countSaved(project)
                android.util.Log.i("Yapframe", "Saved ${fmt.mime} to $uri")
                saved = Saved(uri, fmt.mime)
                onSaved()
            } catch (e: Throwable) {
                android.util.Log.e("Yapframe", "Gallery save failed", e)
                trouble = context.getString(R.string.export_failed) + " " + (e.message ?: "")
            }
        }
    }

    private fun extractFrame(src: File, seconds: Double, scaledMax: Int?): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(src.absolutePath)
            val us = (max(0.0, seconds) * 1_000_000.0).toLong()
            if (scaledMax != null && Build.VERSION.SDK_INT >= 27) {
                retriever.getScaledFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST, scaledMax, scaledMax)
                    ?: retriever.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            } else {
                retriever.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST)
                    ?: retriever.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            }
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun cropBitmap(src: Bitmap, crop: FrameCrop): Bitmap {
        val ratio = crop.ratio ?: return src
        val w = src.width
        val h = src.height
        val srcRatio = w.toDouble() / h.toDouble()
        return if (srcRatio > ratio) {
            val nw = max(2, (h * ratio).roundToInt()).coerceAtMost(w)
            Bitmap.createBitmap(src, (w - nw) / 2, 0, nw, h)
        } else {
            val nh = max(2, (w / ratio).roundToInt()).coerceAtMost(h)
            Bitmap.createBitmap(src, 0, (h - nh) / 2, w, nh)
        }
    }

    private fun sharpnessMetric(bmp: Bitmap): Double {
        val w = 72
        val h = 72
        val small = Bitmap.createScaledBitmap(bmp, w, h, false)
        val pixels = IntArray(w * h)
        small.getPixels(pixels, 0, w, 0, 0, w, h)
        if (small !== bmp) small.recycle()
        val gray = IntArray(w * h) { i ->
            val p = pixels[i]
            (Color.red(p) * 30 + Color.green(p) * 59 + Color.blue(p) * 11) / 100
        }
        var sum = 0.0
        var sumSq = 0.0
        var n = 0
        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                val lap = abs(4 * gray[row + x] - gray[row + x - 1] - gray[row + x + 1] - gray[row - w + x] - gray[row + w + x]).toDouble()
                sum += lap
                sumSq += lap * lap
                n++
            }
        }
        if (n == 0) return 0.0
        val mean = sum / n
        return max(0.0, (sumSq / n) - mean * mean)
    }

    private fun publishToMediaStore(file: File, displayName: String, mime: String): Uri {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Yapframe")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("MediaStore insert failed")
        try {
            context.contentResolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
                ?: throw IllegalStateException("MediaStore stream failed")
            context.contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            return uri
        } catch (e: Throwable) {
            context.contentResolver.delete(uri, null, null)
            throw e
        }
    }

    fun leave() {
        previewJob?.cancel()
        scope.cancel()
    }
}
