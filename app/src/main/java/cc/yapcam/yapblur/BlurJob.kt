package cc.yapcam.yapblur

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
class BlurJob(private val context: Context, initial: Project) {
    sealed interface Phase {
        class Scanning(val done: Double) : Phase
        data object Ready : Phase
        class Saving(val done: Double) : Phase
        class Failed(val reason: String) : Phase
    }

    data class Saved(val uri: Uri, val mime: String)

    private val library = Library.of(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val stateRef = AtomicReference(BlurRenderState())

    var project by mutableStateOf(initial)
        private set
    var phase by mutableStateOf<Phase>(Phase.Scanning(0.0))
        private set
    var tracks by mutableStateOf<List<BlurTrack>>(emptyList())
        private set
    var selectedTrackId by mutableStateOf<String?>(null)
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

    private var photoBase: Bitmap? = null
    private var scanJob: Job? = null
    private var clockJob: Job? = null

    val faceTracks: List<BlurTrack> get() = tracks.filter { it.kind == BlurTrack.Kind.FACE }
    val areaTracks: List<BlurTrack> get() = tracks.filter { it.kind == BlurTrack.Kind.AREA }
    val selectedTrack: BlurTrack? get() = tracks.firstOrNull { it.id == selectedTrackId }

    init { open() }

    fun open() {
        if (scanJob != null || player != null || photoBase != null) return
        scanJob = scope.launch {
            try {
                val cached = library.tracks(project)
                val found = if (cached != null) {
                    cached
                } else {
                    phase = Phase.Scanning(0.0)
                    val orig = library.original(project)
                    val dir = library.folder(project.id)
                    val detected = if (project.isVideo) {
                        BlurEngine.analyzeVideo(orig, dir, project.seconds) { p ->
                            scope.launch { if (phase is Phase.Scanning) phase = Phase.Scanning(p) }
                        }
                    } else {
                        BlurEngine.analyzePhoto(orig, dir)
                    }
                    project = project.copy(analyzed = true)
                    library.keepTracks(project, detected)
                    library.keep(project)
                    detected
                }
                tracks = found
                syncState()
                if (project.isVideo) {
                    setupPlayer(autoplay = cached == null)
                } else {
                    val base = withContext(Dispatchers.IO) { BlurEngine.loadOrientedPhoto(library.original(project), maxDimension = 1280) }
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
            setVideoEffects(listOf(BlurGlEffect(stateRef)))
            setMediaItem(MediaItem.fromUri(Uri.fromFile(library.original(project))))
            repeatMode = Player.REPEAT_MODE_OFF
            volume = 0f
            addListener(object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_ENDED) playing = false
                }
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
        if (p.isPlaying) {
            p.pause()
        } else {
            if (p.playbackState == Player.STATE_ENDED || time >= project.seconds - 0.1) p.seekTo(0)
            p.play()
        }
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

    fun updateStyle(style: BlurStyle) {
        project = project.copy(settings = project.settings.copy(style = style))
        before = false
        saved = null
        library.keep(project)
        syncState()
        nudgeFrame()
    }

    fun updateStrength(strength: Float) {
        project = project.copy(settings = project.settings.copy(strength = strength.coerceIn(0.15f, 1.0f)))
        before = false
        saved = null
        library.keep(project)
        syncState()
        nudgeFrame()
    }

    fun toggleTrack(id: String) {
        tracks = tracks.map { if (it.id == id) it.copy(enabled = !it.enabled) else it }
        before = false
        saved = null
        library.keepTracks(project, tracks)
        syncState()
        nudgeFrame()
    }

    fun selectTrack(id: String?) {
        selectedTrackId = id
        if (id != null && project.isVideo) {
            val tr = tracks.firstOrNull { it.id == id }
            if (tr != null && tr.rectAt(time) == null) seekTo(tr.bestTime)
        }
    }

    fun addArea(): BlurTrack {
        player?.pause()
        val nextNum = (areaTracks.maxOfOrNull { it.number } ?: 0) + 1
        val track = BlurTrack(
            kind = BlurTrack.Kind.AREA,
            number = nextNum,
            enabled = true,
            shape = BlurShape.RECTANGLE,
            fixed = true,
            samples = listOf(KeyRect(time, NormalizedRect(0.26, 0.44, 0.48, 0.16))),
        )
        tracks = tracks + track
        selectedTrackId = track.id
        before = false
        saved = null
        library.keepTracks(project, tracks)
        syncState()
        nudgeFrame()
        return track
    }

    fun updateAreaRect(id: String, rect: NormalizedRect) {
        val clamped = rect.clamped()
        tracks = tracks.map {
            if (it.id == id && it.kind == BlurTrack.Kind.AREA) it.copy(fixed = true, samples = listOf(KeyRect(time, clamped))) else it
        }
        before = false
        syncState()
        nudgeFrame()
    }

    fun finishAreaEdit() {
        saved = null
        library.keepTracks(project, tracks)
    }

    fun setShape(id: String, shape: BlurShape) {
        tracks = tracks.map { if (it.id == id) it.copy(shape = shape) else it }
        before = false
        saved = null
        library.keepTracks(project, tracks)
        syncState()
        nudgeFrame()
    }

    fun deleteTrack(id: String) {
        tracks = tracks.filterNot { it.id == id }
        if (selectedTrackId == id) selectedTrackId = null
        saved = null
        library.keepTracks(project, tracks)
        syncState()
        nudgeFrame()
    }

    private fun syncState() {
        stateRef.set(BlurRenderState(tracks = tracks, settings = project.settings, before = before))
    }

    private fun nudgeFrame() {
        if (project.isVideo) {
            val p = player ?: return
            if (!p.isPlaying) {
                val pos = p.currentPosition
                p.seekTo(pos)
            }
        } else {
            rerenderPhoto()
        }
    }

    private fun rerenderPhoto() {
        val base = photoBase ?: return
        val snapshot = stateRef.get()
        val rendered = PhotoBlur.render(base, snapshot)
        val old = photoPreview
        photoPreview = rendered
        if (old != null && old !== rendered) old.recycle()
    }

    fun save() {
        if (phase !is Phase.Ready) return
        player?.pause()
        selectedTrackId = null
        trouble = null
        phase = Phase.Saving(0.0)
        val snapshot = BlurRenderState(tracks = tracks, settings = project.settings, before = false)

        scope.launch {
            try {
                val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val result = if (project.isVideo) {
                    val tempOut = File(context.cacheDir, "yapblur-$stamp.mp4").apply { delete() }
                    exportVideo(library.original(project), tempOut, snapshot) { p ->
                        if (phase is Phase.Saving) phase = Phase.Saving(p)
                    }
                    val uri = withContext(Dispatchers.IO) { publishToMediaStore(tempOut, "Yapblur_$stamp.mp4", "video/mp4", true) }
                    tempOut.delete()
                    Saved(uri, "video/mp4")
                } else {
                    phase = Phase.Saving(0.35)
                    val tempOut = File(context.cacheDir, "yapblur-$stamp.jpg").apply { delete() }
                    withContext(Dispatchers.IO) {
                        val full = BlurEngine.loadOrientedPhoto(library.original(project), maxDimension = 0)
                            ?: throw IllegalStateException("Could not decode original photo")
                        val blurred = PhotoBlur.render(full, snapshot)
                        tempOut.outputStream().use { blurred.compress(Bitmap.CompressFormat.JPEG, 94, it) }
                        full.recycle()
                        blurred.recycle()
                    }
                    phase = Phase.Saving(0.85)
                    val uri = withContext(Dispatchers.IO) { publishToMediaStore(tempOut, "Yapblur_$stamp.jpg", "image/jpeg", false) }
                    tempOut.delete()
                    Saved(uri, "image/jpeg")
                }
                project = project.copy(saved = true)
                library.keep(project)
                library.countSaved(project)
                android.util.Log.i("Yapblur", "Saved ${result.mime} to ${result.uri}")
                saved = result
                phase = Phase.Ready
            } catch (e: Throwable) {
                android.util.Log.e("Yapblur", "Save failed", e)
                trouble = context.getString(R.string.not_saved) + " " + (e.message ?: "")
                phase = Phase.Ready
            }
        }
    }

    private suspend fun exportVideo(
        source: File,
        destination: File,
        snapshot: BlurRenderState,
        onProgress: (Double) -> Unit,
    ) = suspendCancellableCoroutine<Unit> { cont ->
        val effect = BlurGlEffect(AtomicReference(snapshot))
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
        val relDir = if (isVideo) "${Environment.DIRECTORY_MOVIES}/Yapblur" else "${Environment.DIRECTORY_PICTURES}/Yapblur"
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
        scope.cancel()
    }
}
