package cc.yapcam.yapmask

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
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
class MaskJob(private val context: Context, initial: Project) {
    sealed interface Phase {
        class Scanning(val done: Double) : Phase
        data object Ready : Phase
        class Saving(val done: Double) : Phase
        class Failed(val reason: String) : Phase
    }

    data class Saved(val uri: Uri, val mime: String)

    private val library = Library.of(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val stateRef = AtomicReference(MaskRenderState(initial.settings, MaskTimeline(emptyList())))

    var project by mutableStateOf(initial)
        private set
    var phase by mutableStateOf<Phase>(Phase.Scanning(0.0))
        private set
    var before by mutableStateOf(false)
        private set
    var playing by mutableStateOf(false)
        private set
    var time by mutableDoubleStateOf(0.0)
        private set
    var photoPreview by mutableStateOf<Bitmap?>(null)
        private set
    var saved by mutableStateOf<Saved?>(null)
    var trouble by mutableStateOf<String?>(null)

    var player: ExoPlayer? by mutableStateOf(null)
        private set

    private var timeline = MaskTimeline(emptyList())
    private var photoBase: Bitmap? = null
    private var bgBitmap: Bitmap? = null
    private var scanJob: Job? = null
    private var clockJob: Job? = null

    init { open() }

    fun open() {
        if (scanJob != null || player != null || photoBase != null) return
        scanJob = scope.launch {
            try {
                phase = Phase.Scanning(0.0)
                val orig = library.original(project)
                timeline = if (project.isVideo) {
                    MaskEngine.analyzeVideo(orig, project.seconds) { p ->
                        scope.launch { if (phase is Phase.Scanning) phase = Phase.Scanning(p.toDouble()) }
                    }
                } else {
                    MaskEngine.analyzePhoto(orig)
                }
                bgBitmap = library.backgroundPhoto(project)?.let { f ->
                    withContext(Dispatchers.IO) { MaskEngine.loadOrientedPhoto(f, maxDimension = 1280) }
                }
                syncState()
                if (project.isVideo) {
                    setupPlayer(autoplay = true)
                } else {
                    val base = withContext(Dispatchers.IO) { MaskEngine.loadOrientedPhoto(orig, maxDimension = 1280) }
                        ?: throw IllegalStateException("Photo could not be decoded")
                    photoBase = base
                    rerenderPhoto()
                }
                phase = Phase.Ready
            } catch (e: Throwable) {
                if (e is kotlinx.coroutines.CancellationException) return@launch
                phase = Phase.Failed(e.message ?: context.getString(R.string.unreadable))
            } finally {
                scanJob = null
            }
        }
    }

    fun again() {
        phase = Phase.Scanning(0.0)
        open()
    }

    private fun setupPlayer(autoplay: Boolean) {
        val exo = ExoPlayer.Builder(context).build().apply {
            setVideoEffects(listOf(MaskGlEffect(stateRef)))
            setMediaItem(MediaItem.fromUri(Uri.fromFile(library.original(project))))
            repeatMode = Player.REPEAT_MODE_ONE
            volume = 0f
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

    fun toggleCompare() {
        before = !before
        syncState()
        nudgeFrame()
    }

    fun updateMode(mode: BackgroundMode) {
        project = project.copy(settings = project.settings.copy(mode = mode))
        before = false
        saved = null
        library.keep(project)
        syncState()
        nudgeFrame()
    }

    fun updateBackdrop(backdrop: StudioBackdrop) {
        project = project.copy(settings = project.settings.copy(mode = BackgroundMode.COLOR, backdrop = backdrop))
        before = false
        saved = null
        library.keep(project)
        syncState()
        nudgeFrame()
    }

    fun updateBlurStrength(strength: Float) {
        project = project.copy(settings = project.settings.copy(blurStrength = strength.coerceIn(0.05f, 1.0f)))
        before = false
        saved = null
        library.keep(project)
        syncState()
        nudgeFrame()
    }

    fun updateEdgeSoftness(softness: Float) {
        project = project.copy(settings = project.settings.copy(edgeSoftness = softness.coerceIn(0.0f, 1.0f)))
        before = false
        saved = null
        library.keep(project)
        syncState()
        nudgeFrame()
    }

    fun setBackgroundPhoto(uri: Uri) {
        scope.launch {
            val savedName = library.saveBackgroundPhoto(project, uri) ?: return@launch
            val oldBg = bgBitmap
            val file = File(library.folder(project.id), savedName)
            val loaded = withContext(Dispatchers.IO) { MaskEngine.loadOrientedPhoto(file, maxDimension = 1280) }
            bgBitmap = loaded
            if (oldBg != null && oldBg !== loaded) oldBg.recycle()
            project = project.copy(settings = project.settings.copy(mode = BackgroundMode.PHOTO, photoFile = savedName))
            before = false
            saved = null
            library.keep(project)
            syncState()
            nudgeFrame()
        }
    }

    private fun syncState() {
        stateRef.set(MaskRenderState(settings = project.settings, timeline = timeline, bgBitmap = bgBitmap, before = before, forExport = false))
    }

    private fun nudgeFrame() {
        if (project.isVideo) {
            val p = player ?: return
            if (!p.isPlaying) p.seekTo(p.currentPosition)
        } else {
            rerenderPhoto()
        }
    }

    private fun rerenderPhoto() {
        val base = photoBase ?: return
        val snapshot = stateRef.get()
        val rendered = PhotoMask.render(base, snapshot)
        val old = photoPreview
        photoPreview = rendered
        if (old != null && old !== rendered) old.recycle()
    }

    fun save() {
        if (phase !is Phase.Ready) return
        player?.pause()
        trouble = null
        phase = Phase.Saving(0.0)
        val exportState = MaskRenderState(settings = project.settings, timeline = timeline, bgBitmap = bgBitmap, before = false, forExport = true)

        scope.launch {
            try {
                val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val result = if (project.isVideo) {
                    val tempOut = File(context.cacheDir, "yapmask-$stamp.mp4").apply { delete() }
                    exportVideo(library.original(project), tempOut, exportState) { p ->
                        if (phase is Phase.Saving) phase = Phase.Saving(p)
                    }
                    val uri = withContext(Dispatchers.IO) { publishToMediaStore(tempOut, "Yapmask_$stamp.mp4", "video/mp4", true) }
                    tempOut.delete()
                    Saved(uri, "video/mp4")
                } else {
                    phase = Phase.Saving(0.35)
                    val isPng = project.settings.mode == BackgroundMode.TRANSPARENT
                    val ext = if (isPng) "png" else "jpg"
                    val mime = if (isPng) "image/png" else "image/jpeg"
                    val tempOut = File(context.cacheDir, "yapmask-$stamp.$ext").apply { delete() }
                    withContext(Dispatchers.IO) {
                        val full = MaskEngine.loadOrientedPhoto(library.original(project), maxDimension = 0)
                            ?: throw IllegalStateException("Could not decode original photo")
                        val rendered = PhotoMask.render(full, exportState)
                        tempOut.outputStream().use {
                            if (isPng) rendered.compress(Bitmap.CompressFormat.PNG, 100, it)
                            else rendered.compress(Bitmap.CompressFormat.JPEG, 94, it)
                        }
                        full.recycle()
                        rendered.recycle()
                    }
                    phase = Phase.Saving(0.85)
                    val uri = withContext(Dispatchers.IO) { publishToMediaStore(tempOut, "Yapmask_$stamp.$ext", mime, false) }
                    tempOut.delete()
                    Saved(uri, mime)
                }
                project = project.copy(saved = true)
                library.keep(project)
                library.countSaved(project)
                android.util.Log.i("Yapmask", "Saved ${result.mime} to ${result.uri}")
                saved = result
                phase = Phase.Ready
            } catch (e: Throwable) {
                android.util.Log.e("Yapmask", "Save failed", e)
                trouble = context.getString(R.string.not_saved) + " " + (e.message ?: "")
                phase = Phase.Ready
            }
        }
    }

    private suspend fun exportVideo(
        source: File,
        destination: File,
        snapshot: MaskRenderState,
        onProgress: (Double) -> Unit,
    ) = suspendCancellableCoroutine<Unit> { cont ->
        val effect = MaskGlEffect(AtomicReference(snapshot))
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

    private fun publishToMediaStore(file: File, displayName: String, mime: String, isVideo: Boolean): Uri {
        val collection = if (isVideo) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val relDir = if (isVideo) "${Environment.DIRECTORY_MOVIES}/Yapmask" else "${Environment.DIRECTORY_PICTURES}/Yapmask"
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relDir)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = context.contentResolver.insert(collection, values) ?: throw IllegalStateException("MediaStore insert failed")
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
        scanJob?.cancel()
        player?.release()
        player = null
        photoPreview?.recycle()
        photoPreview = null
        photoBase?.recycle()
        photoBase = null
        bgBitmap?.recycle()
        bgBitmap = null
        scope.cancel()
    }
}
