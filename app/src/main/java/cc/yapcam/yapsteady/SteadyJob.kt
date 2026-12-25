package cc.yapcam.yapsteady

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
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
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

@OptIn(UnstableApi::class)
class SteadyJob(private val context: Context, initial: Project) {
    sealed interface Phase {
        class Analyzing(val done: Double) : Phase
        data object Ready : Phase
        class Saving(val done: Double) : Phase
        class Failed(val reason: String) : Phase
    }

    data class Saved(val uri: Uri, val mime: String)

    private val library = Library.of(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val stateRef = AtomicReference(SteadyRenderState())

    var project by mutableStateOf(initial)
        private set
    var phase by mutableStateOf<Phase>(Phase.Analyzing(0.0))
        private set
    var plan by mutableStateOf(StabilizationPlan.IDENTITY)
        private set
    var compareOriginal by mutableStateOf(false)
        private set
    var splitCompare by mutableStateOf(false)
        private set
    var playing by mutableStateOf(false)
        private set
    var time by mutableDoubleStateOf(0.0)
        private set
    var saved by mutableStateOf<Saved?>(null)
    var usedFreeOne by mutableStateOf(false)
        private set
    var trouble by mutableStateOf<String?>(null)

    var player: ExoPlayer? by mutableStateOf(null)
        private set

    private var motionTrack: MotionTrack? = null
    private var analyzeJob: Job? = null
    private var clockJob: Job? = null

    init { open() }

    fun open() {
        if (analyzeJob != null || player != null) return
        analyzeJob = scope.launch {
            try {
                phase = Phase.Analyzing(0.0)
                val orig = library.original(project)
                val track = withContext(Dispatchers.IO) { library.loadMotion(project) }
                    ?: SteadyEngine.analyze(orig, project.seconds) { p ->
                        scope.launch { if (phase is Phase.Analyzing) phase = Phase.Analyzing(p.toDouble()) }
                    }.also { t -> withContext(Dispatchers.IO) { library.saveMotion(project, t) } }

                motionTrack = track
                recomputePlan(project.settings)
                setupPlayer(autoplay = true)
                phase = Phase.Ready
            } catch (e: Throwable) {
                if (e is kotlinx.coroutines.CancellationException) return@launch
                phase = Phase.Failed(e.message ?: context.getString(R.string.unreadable))
            } finally {
                analyzeJob = null
            }
        }
    }

    fun again() {
        phase = Phase.Analyzing(0.0)
        open()
    }

    private fun isEmulator(): Boolean =
        Build.FINGERPRINT.contains("generic", true) ||
            Build.FINGERPRINT.contains("emulator", true) ||
            Build.MODEL.contains("Emulator", true) ||
            Build.MODEL.contains("Android SDK built for", true) ||
            Build.HARDWARE.contains("ranchu", true) ||
            Build.HARDWARE.contains("goldfish", true) ||
            Build.PRODUCT.contains("sdk_gphone", true)

    private fun setupPlayer(autoplay: Boolean) {
        val exo = ExoPlayer.Builder(context).build().apply {
            setVideoEffects(listOf(SteadyGlEffect(stateRef)))
            setMediaItem(MediaItem.fromUri(Uri.fromFile(library.original(project))))
            repeatMode = Player.REPEAT_MODE_ONE
            volume = if (isEmulator()) 0f else 1f
            addListener(object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
            })
            prepare()
            playWhenReady = autoplay
        }
        player = exo
        clockJob?.cancel()
        clockJob = scope.launch {
            while (isActive) {
                time = (exo.currentPosition / 1000.0).coerceIn(0.0, project.seconds.coerceAtLeast(0.01))
                delay(50)
            }
        }
    }

    fun playOrPause() {
        val p = player ?: return
        if (p.isPlaying) p.pause() else p.play()
    }

    fun pause() { player?.pause() }

    fun seekTo(seconds: Double) {
        val clamped = seconds.coerceIn(0.0, project.seconds.coerceAtLeast(0.01))
        time = clamped
        player?.seekTo((clamped * 1000.0).toLong())
    }

    fun setCompareOriginalHeld(held: Boolean) {
        if (compareOriginal == held) return
        compareOriginal = held
        syncState()
        nudgeFrame()
    }

    fun toggleCompareOriginal() = setCompareOriginalHeld(!compareOriginal)

    fun toggleSplitCompare() {
        splitCompare = !splitCompare
        compareOriginal = false
        syncState()
        nudgeFrame()
    }

    fun selectPreset(preset: SmoothPreset) {
        updateSettings(project.settings.withPreset(preset))
    }

    fun toggleLockFrame() {
        updateSettings(project.settings.copy(lockFrame = !project.settings.lockFrame))
    }

    fun updateSmoothness(value: Float) {
        updateSettings(project.settings.copy(smoothness = value.coerceIn(0.10f, 1.0f)))
    }

    fun updateMaxZoom(value: Float) {
        updateSettings(project.settings.copy(maxZoom = value.coerceIn(1.06f, 1.35f)))
    }

    private fun updateSettings(next: SteadySettings) {
        project = project.copy(settings = next)
        compareOriginal = false
        saved = null
        recomputePlan(next)
        library.keep(project)
        nudgeFrame()
    }

    private fun recomputePlan(settings: SteadySettings) {
        val track = motionTrack ?: return
        val solved = SteadyEngine.solve(track, settings)
        plan = solved
        project = project.copy(reductionPercent = solved.shakeReductionPercent)
        syncState()
    }

    private fun syncState() {
        stateRef.set(SteadyRenderState(plan = plan, compareOriginal = compareOriginal, splitCompare = splitCompare))
    }

    private fun nudgeFrame() {
        val p = player ?: return
        if (!p.isPlaying) p.seekTo(p.currentPosition)
    }

    fun save() {
        if (phase !is Phase.Ready) return
        player?.pause()
        trouble = null
        phase = Phase.Saving(0.0)
        val exportState = SteadyRenderState(plan = plan, compareOriginal = false, splitCompare = false)
        val wasSaved = project.saved
        val isSample = project.sample

        scope.launch {
            try {
                val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val tempOut = File(context.cacheDir, "yapsteady-$stamp.mp4").apply { delete() }
                exportVideo(library.original(project), tempOut, exportState) { p ->
                    if (phase is Phase.Saving) phase = Phase.Saving(p)
                }
                val uri = withContext(Dispatchers.IO) { publishToMediaStore(tempOut, "Yapsteady_$stamp.mp4") }
                tempOut.delete()
                project = project.copy(saved = true)
                library.keep(project)
                usedFreeOne = !library.pro && !wasSaved && !isSample
                library.countSaved(project)
                android.util.Log.i("Yapsteady", "Saved video/mp4 to $uri (-${plan.shakeReductionPercent}% shake)")
                saved = Saved(uri, "video/mp4")
                phase = Phase.Ready
            } catch (e: Throwable) {
                android.util.Log.e("Yapsteady", "Save failed", e)
                trouble = context.getString(R.string.not_saved) + " " + (e.message ?: "")
                phase = Phase.Ready
            }
        }
    }

    private suspend fun exportVideo(
        source: File,
        destination: File,
        snapshot: SteadyRenderState,
        onProgress: (Double) -> Unit,
    ) = suspendCancellableCoroutine<Unit> { cont ->
        val effect = SteadyGlEffect(AtomicReference(snapshot))
        val edited = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(source)))
            .setEffects(Effects(emptyList(), listOf(effect)))
            .build()
        val holder = ProgressHolder()
        var pollJob: Job? = null
        val transformer = Transformer.Builder(context)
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
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Yapsteady")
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
        clockJob?.cancel()
        analyzeJob?.cancel()
        player?.release()
        player = null
        scope.cancel()
    }
}
