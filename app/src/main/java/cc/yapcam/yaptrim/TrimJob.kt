package cc.yapcam.yaptrim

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
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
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
class TrimJob(private val context: Context, initial: Project) {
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

    val range: Pair<Double, Double>
        get() = TrimModel.normalizedRange(project.seconds, project.settings.startSeconds, project.settings.endSeconds)

    val outputDuration: Double
        get() = TrimModel.outputDuration(project.seconds, project.settings)

    val removedDuration: Double
        get() = TrimModel.removedDuration(project.seconds, project.settings)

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

    fun setMode(mode: TrimMode) = updateSettings(project.settings.copy(mode = mode))
    fun toggleMute() = updateSettings(project.settings.copy(muteAudio = !project.settings.muteAudio))

    fun setStart(sec: Double) {
        val (_, e) = range
        val clamped = sec.coerceIn(0.0, (e - TrimModel.MIN_SPAN).coerceAtLeast(0.0))
        updateSettings(project.settings.copy(startSeconds = clamped))
        if (!hasRendered) player?.seekTo((clamped * 1000.0).toLong())
    }

    fun setEnd(sec: Double) {
        val (s, _) = range
        val total = project.seconds.coerceAtLeast(TrimModel.MIN_SPAN)
        val clamped = sec.coerceIn((s + TrimModel.MIN_SPAN).coerceAtMost(total), total)
        updateSettings(project.settings.copy(endSeconds = clamped))
        if (!hasRendered) player?.seekTo((clamped * 1000.0).toLong())
    }

    fun nudgeStart(delta: Double) = setStart(range.first + delta)
    fun nudgeEnd(delta: Double) = setEnd(range.second + delta)

    fun resetTrim() = updateSettings(TrimSettings(mode = TrimMode.Keep, startSeconds = 0.0, endSeconds = project.seconds, muteAudio = false))

    private fun updateSettings(next: TrimSettings) {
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
                val outDur = TrimModel.outputDuration(snap.seconds, snap.settings)
                runTransformer(source, dest, snap.seconds, snap.settings) { p ->
                    if (phase is Phase.Rendering) phase = Phase.Rendering(p)
                }
                val outBytes = dest.length()
                require(outBytes > 0L) { "Empty output video" }
                project = project.copy(outputBytes = outBytes, outputSeconds = outDur)
                library.keep(project)
                hasRendered = true
                showingOriginal = false
                phase = Phase.Ready
                setupPlayer(dest, autoplay = true)
                android.util.Log.i("Yaptrim", "Trimmed ${TrimModel.formatTime(outDur)} -> $outBytes bytes")
            } catch (e: Throwable) {
                android.util.Log.e("Yaptrim", "Trim failed", e)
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
                val uri = withContext(Dispatchers.IO) { publishToMediaStore(dest, "Yaptrim_$stamp.mp4") }
                project = project.copy(saved = true)
                library.keep(project)
                usedFreeOne = !library.pro && !wasSaved && !isSample
                library.countSaved(project)
                android.util.Log.i("Yaptrim", "Saved video/mp4 to $uri (${TrimModel.formatTime(project.outputSeconds)})")
                saved = Saved(uri, "video/mp4")
            } catch (e: Throwable) {
                android.util.Log.e("Yaptrim", "Gallery save failed", e)
                trouble = context.getString(R.string.export_failed) + " " + (e.message ?: "")
            }
        }
    }

    private suspend fun runTransformer(
        source: File,
        destination: File,
        totalSeconds: Double,
        settings: TrimSettings,
        onProgress: (Double) -> Unit,
    ) = suspendCancellableCoroutine<Unit> { cont ->
        val segments = TrimModel.keptSegments(totalSeconds, settings)
        require(segments.isNotEmpty()) { "No kept segment" }

        val items = segments.map { seg ->
            val clip = MediaItem.ClippingConfiguration.Builder()
                .setStartPositionMs((seg.startSeconds * 1000.0).toLong().coerceAtLeast(0L))
                .setEndPositionMs((seg.endSeconds * 1000.0).toLong().coerceAtLeast(50L))
                .build()
            val media = MediaItem.Builder()
                .setUri(Uri.fromFile(source))
                .setClippingConfiguration(clip)
                .build()
            EditedMediaItem.Builder(media)
                .setRemoveAudio(settings.muteAudio)
                .build()
        }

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

        if (items.size == 1) {
            transformer.start(items.first(), destination.path)
        } else {
            val sequence = EditedMediaItemSequence.Builder(items).build()
            val composition = Composition.Builder(listOf(sequence)).build()
            transformer.start(composition, destination.path)
        }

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
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Yaptrim")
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
