package cc.yapcam.yapcrop

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Crop
import androidx.media3.effect.Presentation
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

@OptIn(UnstableApi::class)
class CropJob(private val context: Context, initial: Project) {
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
    var showingOriginal by mutableStateOf(false)
        private set
    var playing by mutableStateOf(false)
        private set
    var saved by mutableStateOf<Saved?>(null)
    var usedFreeOne by mutableStateOf(false)
        private set
    var trouble by mutableStateOf<String?>(null)

    var player: ExoPlayer? by mutableStateOf(null)
        private set

    val outputSize: Pair<Int, Int>
        get() = CropModel.outputSize(project.width, project.height, project.settings)

    init {
        val target = if (hasRendered) library.rendered(project) else library.original(project)
        setupPlayer(target, autoplay = true)
    }

    private fun isEmulator(): Boolean =
        Build.FINGERPRINT.contains("generic", true) ||
            Build.FINGERPRINT.contains("emulator", true) ||
            Build.MODEL.contains("Emulator", true) ||
            Build.MODEL.contains("Android SDK built for", true) ||
            Build.HARDWARE.contains("ranchu", true) ||
            Build.HARDWARE.contains("goldfish", true) ||
            Build.PRODUCT.contains("sdk_gphone", true)

    private fun setupPlayer(file: File, autoplay: Boolean) {
        player?.release()
        val exo = ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
            repeatMode = Player.REPEAT_MODE_ONE
            volume = if (isEmulator() || project.settings.muteAudio) 0f else 1f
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

    fun toggleCompareOriginal() {
        if (!hasRendered) return
        showingOriginal = !showingOriginal
        val file = if (showingOriginal) library.original(project) else library.rendered(project)
        setupPlayer(file, autoplay = playing)
    }

    fun setAspect(aspect: CropAspect) = updateSettings(project.settings.copy(aspect = aspect))
    fun rotate90() = updateSettings(project.settings.copy(rotationDegrees = CropModel.normalizedRotation(project.settings.rotationDegrees + 90)))
    fun toggleFlipH() = updateSettings(project.settings.copy(flipHorizontal = !project.settings.flipHorizontal))
    fun toggleFlipV() = updateSettings(project.settings.copy(flipVertical = !project.settings.flipVertical))
    fun toggleMute() = updateSettings(project.settings.copy(muteAudio = !project.settings.muteAudio))
    fun setZoom(zoom: Float) = updateSettings(project.settings.copy(zoom = zoom.coerceIn(1f, 2.5f)))
    fun setPanX(pan: Float) = updateSettings(project.settings.copy(panX = pan.coerceIn(-1f, 1f)))
    fun setPanY(pan: Float) = updateSettings(project.settings.copy(panY = pan.coerceIn(-1f, 1f)))
    fun resetTransform() = updateSettings(project.settings.copy(rotationDegrees = 0, flipHorizontal = false, flipVertical = false, zoom = 1f, panX = 0f, panY = 0f))

    private fun updateSettings(next: CropSettings) {
        val wasRendered = hasRendered
        project = project.copy(settings = next)
        hasRendered = false
        showingOriginal = false
        saved = null
        library.keep(project)
        if (wasRendered) {
            setupPlayer(library.original(project), autoplay = playing)
        } else {
            player?.volume = if (isEmulator() || next.muteAudio) 0f else 1f
        }
    }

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
                dest.delete()
                val (outW, outH) = CropModel.outputSize(snap.width, snap.height, snap.settings)
                runTransformer(source, dest, snap.width, snap.height, snap.settings, outW, outH) { p ->
                    if (phase is Phase.Rendering) phase = Phase.Rendering(p)
                }
                val outBytes = dest.length()
                require(outBytes > 0L) { "Empty output video" }
                project = project.copy(outputBytes = outBytes, outputWidth = outW, outputHeight = outH)
                library.keep(project)
                hasRendered = true
                showingOriginal = false
                phase = Phase.Ready
                setupPlayer(dest, autoplay = true)
                android.util.Log.i("Yapcrop", "Cropped ${outW}x${outH} -> $outBytes bytes")
            } catch (e: Throwable) {
                android.util.Log.e("Yapcrop", "Crop failed", e)
                trouble = context.getString(R.string.export_failed) + " " + (e.message ?: "")
                phase = Phase.Ready
            }
        }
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
                val uri = withContext(Dispatchers.IO) { publishToMediaStore(dest, "Yapcrop_$stamp.mp4") }
                project = project.copy(saved = true)
                library.keep(project)
                usedFreeOne = !library.pro && !wasSaved && !isSample
                library.countSaved(project)
                android.util.Log.i("Yapcrop", "Saved video/mp4 to $uri (${project.outputWidth}x${project.outputHeight})")
                saved = Saved(uri, "video/mp4")
            } catch (e: Throwable) {
                android.util.Log.e("Yapcrop", "Gallery save failed", e)
                trouble = context.getString(R.string.export_failed) + " " + (e.message ?: "")
            }
        }
    }

    private suspend fun runTransformer(
        source: File,
        destination: File,
        sourceWidth: Int,
        sourceHeight: Int,
        settings: CropSettings,
        outW: Int,
        outH: Int,
        onProgress: (Double) -> Unit,
    ) = suspendCancellableCoroutine<Unit> { cont ->
        val videoEffects = ArrayList<Effect>()

        // 1. Rotate (Media3 uses counter-clockwise degrees, so clockwise = -deg) and optional flip
        val rot = CropModel.normalizedRotation(settings.rotationDegrees)
        if (rot != 0 || settings.flipHorizontal || settings.flipVertical) {
            val ccw = ((360 - rot) % 360).toFloat()
            val sx = if (settings.flipHorizontal) -1f else 1f
            val sy = if (settings.flipVertical) -1f else 1f
            videoEffects += ScaleAndRotateTransformation.Builder()
                .setRotationDegrees(ccw)
                .setScale(sx, sy)
                .build()
        }

        // 2. Crop in NDC [-1, 1]
        val ndc = CropModel.ndcCrop(sourceWidth, sourceHeight, settings)
        videoEffects += Crop(ndc.left, ndc.right, ndc.bottom, ndc.top)

        // 3. Cap dimensions cleanly on software-encoder emulators and keep both width & height even for H.264
        val scale = if (isEmulator() && maxOf(outW, outH) > 720) 720.0 / maxOf(outW, outH) else 1.0
        val evenW = (kotlin.math.round(outW * scale).toInt().coerceAtLeast(2)) and 1.inv()
        val evenH = (kotlin.math.round(outH * scale).toInt().coerceAtLeast(2)) and 1.inv()
        videoEffects += Presentation.createForWidthAndHeight(evenW, evenH, Presentation.LAYOUT_SCALE_TO_FIT)

        val edited = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(source)))
            .setRemoveAudio(settings.muteAudio)
            .setEffects(Effects(emptyList(), videoEffects))
            .build()

        val holder = ProgressHolder()
        var pollJob: Job? = null
        val transformer = Transformer.Builder(context)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    pollJob?.cancel()
                    if (cont.isActive) cont.resume(Unit)
                }
                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    pollJob?.cancel()
                    if (cont.isActive) cont.resumeWithException(exportException)
                }
            })
            .build()

        transformer.start(edited, destination.path)

        pollJob = scope.launch {
            while (isActive) {
                delay(120)
                if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                    onProgress((holder.progress / 100.0).coerceIn(0.05, 0.99))
                }
            }
        }
        cont.invokeOnCancellation {
            pollJob.cancel()
            transformer.cancel()
        }
    }

    private fun publishToMediaStore(file: File, displayName: String): Uri {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Yapcrop")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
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
