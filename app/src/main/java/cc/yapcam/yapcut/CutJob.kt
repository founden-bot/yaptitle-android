package cc.yapcam.yapcut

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
class CutJob(private val context: Context, initial: Project) {
    sealed interface Phase {
        data object Analyzing : Phase
        data object Idle : Phase
        class Rendering(val done: Double) : Phase
        data object Ready : Phase
    }

    data class Saved(val uri: Uri, val mime: String)

    private val library = Library.of(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    var project by mutableStateOf(initial)
        private set
    var envelope by mutableStateOf<AudioEnvelope?>(null)
        private set
    var phase by mutableStateOf<Phase>(
        if (library.rendered(initial).exists() && initial.outputBytes > 0L) Phase.Ready else Phase.Analyzing
    )
        private set
    var showingOriginal by mutableStateOf(false)
        private set
    var playing by mutableStateOf(false)
        private set
    var saved by mutableStateOf<Saved?>(null)
    var trouble by mutableStateOf<String?>(null)

    var player: ExoPlayer? by mutableStateOf(null)
        private set

    val plan: CutPlan
        get() {
            val env = envelope
            if (env != null) return CutModel.plan(env, project.settings)
            val out = if (project.outputSeconds > 0.0) project.outputSeconds else project.seconds
            val sv = project.savedSeconds.coerceAtLeast(0.0)
            val pct = if (project.seconds > 0.0) ((sv / project.seconds) * 100.0).toInt().coerceIn(0, 99) else 0
            return CutPlan(project.seconds, out, sv, pct, emptyList(), listOf(SpeechSegment(0.0, project.seconds)))
        }

    init {
        val target = if (phase is Phase.Ready) library.rendered(project) else library.original(project)
        setupPlayer(target, autoplay = false)
        scope.launch {
            try {
                val env = AudioAnalyzer.analyze(library.original(project), project.seconds)
                envelope = env
                if (phase is Phase.Analyzing) phase = Phase.Idle
            } catch (e: Throwable) {
                android.util.Log.e("Yapcut", "Audio analyze failed", e)
                trouble = context.getString(R.string.analyze_failed)
                if (phase is Phase.Analyzing) phase = Phase.Idle
            }
        }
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
        if (phase !is Phase.Ready) return
        showingOriginal = !showingOriginal
        val file = if (showingOriginal) library.original(project) else library.rendered(project)
        setupPlayer(file, autoplay = playing)
    }

    fun selectPreset(preset: CutPreset) = updateSettings(CutSettings.forPreset(preset))

    fun setThresholdDB(db: Double) = updateSettings(
        project.settings.copy(thresholdDB = CutModel.clampThreshold(db), keptPauseIds = emptyList())
    )

    fun setMinSilence(sec: Double) = updateSettings(
        project.settings.copy(minSilence = CutModel.clampMinSilence(sec), keptPauseIds = emptyList())
    )

    fun setPadding(sec: Double) = updateSettings(
        project.settings.copy(padding = CutModel.clampPadding(sec))
    )

    fun toggleKeepPause(id: Int) {
        val cur = project.settings.keptPauseIds
        val next = if (cur.contains(id)) cur - id else cur + id
        updateSettings(project.settings.copy(keptPauseIds = next))
    }

    private fun updateSettings(next: CutSettings) {
        val wasReady = phase is Phase.Ready
        project = project.copy(settings = next, outputBytes = 0L, outputSeconds = 0.0, savedSeconds = 0.0)
        if (wasReady) phase = Phase.Idle
        showingOriginal = false
        saved = null
        library.keep(project)
        if (wasReady) {
            setupPlayer(library.original(project), autoplay = false)
        }
    }

    fun renderCut() {
        if (phase is Phase.Rendering || phase is Phase.Analyzing) return
        val currentPlan = plan
        if (currentPlan.keptSegments.isEmpty()) {
            trouble = context.getString(R.string.export_failed)
            return
        }
        player?.pause()
        trouble = null
        phase = Phase.Rendering(0.05)
        android.util.Log.i("Yapcut", "Starting renderCut: ${currentPlan.keptSegments.size} segments, ${currentPlan.cutPauseCount} pauses cut")
        val snap = project
        val source = library.original(snap)
        val dest = library.rendered(snap)

        scope.launch {
            try {
                dest.delete()
                runTransformer(source, dest, currentPlan.keptSegments) { p ->
                    if (phase is Phase.Rendering) phase = Phase.Rendering(p)
                }
                val outBytes = dest.length()
                require(outBytes > 0L) { "Empty output video" }
                project = project.copy(
                    outputBytes = outBytes,
                    outputSeconds = currentPlan.outputDuration,
                    savedSeconds = currentPlan.savedDuration,
                )
                library.keep(project)
                showingOriginal = false
                phase = Phase.Ready
                setupPlayer(dest, autoplay = false)
                android.util.Log.i("Yapcut", "Cut ${currentPlan.cutPauseCount} pauses -> ${CutModel.formatTime(currentPlan.outputDuration)} ($outBytes bytes)")
            } catch (e: Throwable) {
                android.util.Log.e("Yapcut", "Cut failed", e)
                trouble = context.getString(R.string.export_failed) + " " + (e.message ?: "")
                phase = Phase.Idle
            }
        }
    }

    fun saveToGallery(onSaved: () -> Unit = {}) {
        if (phase !is Phase.Ready) return
        val dest = library.rendered(project)
        if (!dest.exists()) { renderCut(); return }
        scope.launch {
            try {
                val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val uri = withContext(Dispatchers.IO) { publishToMediaStore(dest, "Yapcut_$stamp.mp4") }
                project = project.copy(saved = true)
                library.keep(project)
                library.countSaved(project)
                android.util.Log.i("Yapcut", "Saved video/mp4 to $uri (${CutModel.formatTime(project.outputSeconds)})")
                saved = Saved(uri, "video/mp4")
                onSaved()
            } catch (e: Throwable) {
                android.util.Log.e("Yapcut", "Gallery save failed", e)
                trouble = context.getString(R.string.export_failed) + " " + (e.message ?: "")
            }
        }
    }

    private suspend fun runTransformer(
        source: File,
        destination: File,
        segments: List<SpeechSegment>,
        onProgress: (Double) -> Unit,
    ) = suspendCancellableCoroutine<Unit> { cont ->
        val items = segments.map { seg ->
            val startMs = (seg.start * 1000.0).toLong().coerceAtLeast(0L)
            val endMs = (seg.end * 1000.0).toLong().coerceAtLeast(startMs + 50L)
            val clip = MediaItem.ClippingConfiguration.Builder()
                .setStartPositionMs(startMs)
                .setEndPositionMs(endMs)
                .build()
            val media = MediaItem.Builder()
                .setUri(Uri.fromFile(source))
                .setClippingConfiguration(clip)
                .build()
            EditedMediaItem.Builder(media).build()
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
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Yapcut")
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
