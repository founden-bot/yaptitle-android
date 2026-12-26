package cc.yapcam.yapgif

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

class GifJob(private val context: Context, initial: Project) {
    sealed interface Phase {
        data object Ready : Phase
        class Rendering(val done: Double) : Phase
    }

    data class Saved(val uri: Uri, val mime: String)

    private val library = Library.of(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    var project by mutableStateOf(initial)
        private set
    var phase by mutableStateOf<Phase>(Phase.Ready)
        private set
    var hasRendered by mutableStateOf(library.rendered(initial).exists() && initial.outputBytes > 0L)
        private set
    var playing by mutableStateOf(false)
        private set
    var saved by mutableStateOf<Saved?>(null)
    var usedFreeOne by mutableStateOf(false)
        private set
    var trouble by mutableStateOf<String?>(null)

    var player: ExoPlayer? by mutableStateOf(null)
        private set

    val range: Pair<Double, Double>
        get() = GifModel.normalizedRange(project.seconds, project.settings.startSeconds, project.settings.endSeconds)

    val outputDimensions: Pair<Int, Int>
        get() = GifModel.outputDimensions(project.width, project.height, project.settings.maxDimension)

    val frameCount: Int
        get() = if (hasRendered && project.outputFrames > 0) project.outputFrames
        else GifModel.sampleTimes(project.seconds, project.settings).size

    init {
        setupPlayer(library.original(project), autoplay = true)
    }

    private fun setupPlayer(file: File, autoplay: Boolean) {
        player?.release()
        val exo = ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
            repeatMode = Player.REPEAT_MODE_ONE
            volume = 0f
            addListener(object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
            })
            prepare()
            playWhenReady = autoplay
        }
        player = exo
    }

    fun playOrPause() {
        val p = player ?: return
        if (p.isPlaying) p.pause() else p.play()
    }

    fun pause() { player?.pause() }

    fun setLoopMode(mode: GifLoopMode) = updateSettings(project.settings.copy(loopMode = mode))
    fun setFps(fps: Int) = updateSettings(project.settings.copy(fps = fps))
    fun setMaxDimension(dim: Int) = updateSettings(project.settings.copy(maxDimension = dim))
    fun setSpeed(speed: Double) = updateSettings(project.settings.copy(speed = speed))

    fun setStart(sec: Double) {
        val (_, e) = range
        val clamped = sec.coerceIn(0.0, (e - GifModel.MIN_SPAN).coerceAtLeast(0.0))
        updateSettings(project.settings.copy(startSeconds = clamped))
        player?.seekTo((clamped * 1000.0).toLong())
    }

    fun setEnd(sec: Double) {
        val (s, _) = range
        val total = project.seconds.coerceAtLeast(GifModel.MIN_SPAN)
        val maxEnd = minOf(total, s + GifModel.MAX_SPAN)
        val clamped = sec.coerceIn((s + GifModel.MIN_SPAN).coerceAtMost(maxEnd), maxEnd)
        updateSettings(project.settings.copy(endSeconds = clamped))
        player?.seekTo((clamped * 1000.0).toLong())
    }

    private fun updateSettings(next: GifSettings) {
        project = project.copy(settings = next)
        hasRendered = false
        saved = null
        library.keep(project)
    }

    private fun isEmulator(): Boolean =
        Build.FINGERPRINT.contains("generic", true) ||
            Build.FINGERPRINT.contains("emulator", true) ||
            Build.MODEL.contains("Emulator", true) ||
            Build.HARDWARE.contains("ranchu", true) ||
            Build.HARDWARE.contains("goldfish", true)

    fun render() {
        if (phase !is Phase.Ready) return
        player?.pause()
        trouble = null
        phase = Phase.Rendering(0.05)
        val snap = project
        val source = library.original(snap)
        val dest = library.rendered(snap)

        scope.launch {
            try {
                val (bytes, frames) = withContext(Dispatchers.Default) {
                    encodeGif(source, dest, snap) { frac ->
                        scope.launch(Dispatchers.Main.immediate) {
                            if (phase is Phase.Rendering) phase = Phase.Rendering(frac)
                        }
                    }
                }
                project = project.copy(outputBytes = bytes, outputFrames = frames)
                library.keep(project)
                hasRendered = true
                phase = Phase.Ready
                android.util.Log.i("Yapgif", "Encoded GIF $frames frames -> $bytes bytes")
            } catch (e: Throwable) {
                android.util.Log.e("Yapgif", "GIF encode failed", e)
                trouble = context.getString(R.string.export_failed) + " " + (e.message ?: "")
                phase = Phase.Ready
            }
        }
    }

    private fun encodeGif(source: File, dest: File, snap: Project, onProgress: (Double) -> Unit): Pair<Long, Int> {
        val times = GifModel.sampleTimes(snap.seconds, snap.settings)
        val capDim = if (isEmulator()) minOf(snap.settings.maxDimension, 360) else snap.settings.maxDimension
        val (outW, outH) = GifModel.outputDimensions(snap.width, snap.height, capDim)
        val unique = times.distinct().sorted()
        val cache = HashMap<Double, IntArray>(unique.size)
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(source.path)
            unique.forEachIndexed { idx, sec ->
                val us = (sec * 1_000_000.0).toLong().coerceAtLeast(0L)
                val raw = if (Build.VERSION.SDK_INT >= 27) {
                    retriever.getScaledFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, outW, outH)
                        ?: retriever.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                } else {
                    retriever.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                }
                if (raw != null) {
                    val scaled = if (raw.width == outW && raw.height == outH) raw
                    else Bitmap.createScaledBitmap(raw, outW, outH, true)
                    val pixels = IntArray(outW * outH)
                    scaled.getPixels(pixels, 0, outW, 0, 0, outW, outH)
                    cache[sec] = pixels
                    if (scaled !== raw) scaled.recycle()
                    raw.recycle()
                }
                onProgress(0.08 + 0.60 * (idx + 1).toDouble() / unique.size.coerceAtLeast(1))
            }
        } finally {
            runCatching { retriever.release() }
        }

        val ordered = times.mapNotNull { cache[it] }
        require(ordered.isNotEmpty()) { "No frames decoded" }

        dest.delete()
        val delayCs = (100.0 / snap.settings.fps.coerceIn(5, 24)).roundToInt().coerceAtLeast(2)
        BufferedOutputStream(dest.outputStream(), 65536).use { bos ->
            val enc = GifEncoder(bos, outW, outH)
            ordered.forEachIndexed { idx, px ->
                enc.addFrame(px, delayCs)
                if (idx % 3 == 0 || idx == ordered.lastIndex) {
                    onProgress(0.68 + 0.30 * (idx + 1).toDouble() / ordered.size)
                }
            }
            enc.finish()
        }
        val bytes = dest.length()
        require(bytes > 0L) { "Empty GIF output" }
        return bytes to ordered.size
    }

    fun saveToGallery() {
        if (phase !is Phase.Ready || !hasRendered) return
        val dest = library.rendered(project)
        if (!dest.exists()) { render(); return }
        val wasSaved = project.saved
        val isSample = project.sample
        scope.launch {
            try {
                val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val uri = withContext(Dispatchers.IO) { publishToMediaStore(dest, "Yapgif_$stamp.gif") }
                project = project.copy(saved = true)
                library.keep(project)
                usedFreeOne = !library.pro && !wasSaved && !isSample
                library.countSaved(project)
                android.util.Log.i("Yapgif", "Saved image/gif to $uri (${project.outputFrames} frames)")
                saved = Saved(uri, "image/gif")
            } catch (e: Throwable) {
                android.util.Log.e("Yapgif", "Gallery save failed", e)
                trouble = context.getString(R.string.export_failed) + " " + (e.message ?: "")
            }
        }
    }

    private fun publishToMediaStore(file: File, displayName: String): Uri {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/gif")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Yapgif")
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
        player?.release()
        player = null
        scope.cancel()
    }
}
