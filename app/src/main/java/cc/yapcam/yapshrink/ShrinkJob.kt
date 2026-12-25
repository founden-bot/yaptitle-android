package cc.yapcam.yapshrink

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
import androidx.media3.effect.Presentation
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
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
import kotlin.math.roundToInt

@OptIn(UnstableApi::class)
class ShrinkJob(private val context: Context, initial: Project) {
    sealed interface Phase {
        data object Ready : Phase
        class Compressing(val done: Double) : Phase
    }

    data class Saved(val uri: Uri, val mime: String)

    private val library = Library.of(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    var project by mutableStateOf(initial)
        private set
    var phase by mutableStateOf<Phase>(Phase.Ready)
        private set
    var hasEncoded by mutableStateOf(library.compressed(initial).exists() && initial.outputBytes > 0L)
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

    val plan: CompressionPlan
        get() = ShrinkPlanner.plan(
            sourceBytes = project.sourceBytes,
            duration = project.seconds,
            width = project.width,
            height = project.height,
            settings = project.settings,
        )

    val displayedOutputBytes: Long
        get() = if (hasEncoded && project.outputBytes > 0L) project.outputBytes else plan.estimatedBytes

    val displayedSavedPercent: Int
        get() = if (hasEncoded && project.outputBytes > 0L) project.savedPercent else plan.savedPercent

    init {
        val target = if (hasEncoded) library.compressed(project) else library.original(project)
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
            volume = if (isEmulator()) 0f else 1f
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
        if (!hasEncoded) return
        showingOriginal = !showingOriginal
        val file = if (showingOriginal) library.original(project) else library.compressed(project)
        setupPlayer(file, autoplay = playing)
    }

    fun selectPreset(preset: ShrinkPreset) {
        val srcMB = (project.sourceBytes / 1_000_000.0).coerceAtLeast(0.5)
        updateSettings(project.settings.withPreset(preset, srcMB))
    }

    fun updateQuality(value: Float) {
        updateSettings(project.settings.copy(quality = value.coerceIn(0.15f, 0.95f)))
    }

    fun updateTargetMB(value: Float) {
        updateSettings(project.settings.copy(targetMB = value.coerceIn(0.2f, 500f)))
    }

    fun selectResolution(res: ResolutionCap) {
        updateSettings(project.settings.copy(resolution = res))
    }

    fun toggleCodec() {
        val next = if (project.settings.codec == VideoCodecChoice.HEVC) VideoCodecChoice.H264 else VideoCodecChoice.HEVC
        updateSettings(project.settings.copy(codec = next))
    }

    private fun updateSettings(next: ShrinkSettings) {
        val wasEncoded = hasEncoded
        project = project.copy(settings = next)
        hasEncoded = false
        showingOriginal = false
        saved = null
        library.keep(project)
        if (wasEncoded) setupPlayer(library.original(project), autoplay = playing)
    }

    fun compress() {
        if (phase !is Phase.Ready) return
        player?.pause()
        trouble = null
        phase = Phase.Compressing(0.0)
        val currentPlan = plan
        val settings = project.settings
        val source = library.original(project)
        val dest = library.compressed(project)

        scope.launch {
            try {
                dest.delete()
                val useHevc = settings.codec == VideoCodecChoice.HEVC && !isEmulator()
                val mime = if (useHevc) MimeTypes.VIDEO_H265 else MimeTypes.VIDEO_H264
                try {
                    runTransformer(source, dest, currentPlan, mime) { p ->
                        if (phase is Phase.Compressing) phase = Phase.Compressing(p)
                    }
                } catch (hevcErr: Throwable) {
                    if (!useHevc) throw hevcErr
                    // Fallback cleanly to H.264 if device lacks HEVC encoder for this profile.
                    dest.delete()
                    runTransformer(source, dest, currentPlan, MimeTypes.VIDEO_H264) { p ->
                        if (phase is Phase.Compressing) phase = Phase.Compressing(p)
                    }
                }

                val outBytes = dest.length()
                require(outBytes > 0L) { "Empty compressed output" }
                val pct = if (project.sourceBytes > 0L) {
                    (((1.0 - outBytes.toDouble() / project.sourceBytes.toDouble()) * 100.0).roundToInt()).coerceIn(0, 98)
                } else 0
                project = project.copy(outputBytes = outBytes, savedPercent = pct)
                library.keep(project)
                hasEncoded = true
                showingOriginal = false
                phase = Phase.Ready
                setupPlayer(dest, autoplay = true)
                android.util.Log.i("Yapshrink", "Compressed ${project.sourceBytes} -> $outBytes (-$pct%)")
            } catch (e: Throwable) {
                android.util.Log.e("Yapshrink", "Compress failed", e)
                trouble = context.getString(R.string.not_saved) + " " + (e.message ?: "")
                phase = Phase.Ready
            }
        }
    }

    fun saveToGallery() {
        if (phase !is Phase.Ready || !hasEncoded) return
        val dest = library.compressed(project)
        if (!dest.exists()) { compress(); return }
        val wasSaved = project.saved
        val isSample = project.sample
        scope.launch {
            try {
                val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val uri = withContext(Dispatchers.IO) { publishToMediaStore(dest, "Yapshrink_$stamp.mp4") }
                project = project.copy(saved = true)
                library.keep(project)
                usedFreeOne = !library.pro && !wasSaved && !isSample
                library.countSaved(project)
                android.util.Log.i("Yapshrink", "Saved video/mp4 to $uri (-${project.savedPercent}%)")
                saved = Saved(uri, "video/mp4")
            } catch (e: Throwable) {
                android.util.Log.e("Yapshrink", "Gallery save failed", e)
                trouble = context.getString(R.string.not_saved) + " " + (e.message ?: "")
            }
        }
    }

    private suspend fun runTransformer(
        source: File,
        destination: File,
        currentPlan: CompressionPlan,
        videoMime: String,
        onProgress: (Double) -> Unit,
    ) = suspendCancellableCoroutine<Unit> { cont ->
        val videoEffects = if (currentPlan.outputHeight < project.height || currentPlan.outputWidth < project.width) {
            listOf(Presentation.createForHeight(currentPlan.outputHeight))
        } else emptyList()

        val edited = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(source)))
            .setEffects(Effects(emptyList(), videoEffects))
            .build()

        val encoderFactory = DefaultEncoderFactory.Builder(context)
            .setRequestedVideoEncoderSettings(
                VideoEncoderSettings.Builder()
                    .setBitrate(currentPlan.videoBitrate)
                    .build(),
            )
            .build()

        val holder = ProgressHolder()
        var pollJob: Job? = null
        val transformer = Transformer.Builder(context)
            .setVideoMimeType(videoMime)
            .setEncoderFactory(encoderFactory)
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
                    onProgress((holder.progress / 100.0).coerceIn(0.0, 0.99))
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
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Yapshrink")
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
