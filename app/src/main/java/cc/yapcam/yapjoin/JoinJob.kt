package cc.yapcam.yapjoin

import android.content.ContentValues
import android.content.Context
import android.media.MediaMetadataRetriever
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
import androidx.media3.effect.Presentation
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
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
class JoinJob(private val context: Context, initial: Project) {
    sealed interface Phase {
        data object Ready : Phase
        class Merging(val done: Double) : Phase
    }

    data class Saved(val uri: Uri, val mime: String)

    private val library = Library.of(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    var project by mutableStateOf(initial)
        private set
    var selectedIndex by mutableStateOf(0)
        private set
    var phase by mutableStateOf<Phase>(Phase.Ready)
        private set
    var hasMerged by mutableStateOf(library.merged(initial).exists() && initial.outputBytes > 0L)
        private set
    var playing by mutableStateOf(false)
        private set
    var saved by mutableStateOf<Saved?>(null)
    var usedFreeOne by mutableStateOf(false)
        private set
    var trouble by mutableStateOf<String?>(null)

    var player: ExoPlayer? by mutableStateOf(null)
        private set

    val predictedDuration: Double
        get() = JoinModel.totalDuration(project.clips, project.settings)

    val displayedDuration: Double
        get() = if (hasMerged && project.outputDuration > 0.0) project.outputDuration else predictedDuration

    init {
        if (hasMerged) {
            setupPlayer(library.merged(project), muted = false, autoplay = true)
        } else {
            project.clips.firstOrNull()?.let { clip ->
                setupPlayer(library.clipFile(project, clip), muted = clip.muted, autoplay = true)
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

    private fun setupPlayer(file: File, muted: Boolean, autoplay: Boolean) {
        player?.release()
        val exo = ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
            repeatMode = Player.REPEAT_MODE_ONE
            volume = if (isEmulator() || muted) 0f else 1f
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

    fun selectClip(index: Int) {
        if (index !in project.clips.indices) return
        selectedIndex = index
        if (!hasMerged) {
            val clip = project.clips[index]
            setupPlayer(library.clipFile(project, clip), muted = clip.muted, autoplay = playing)
        }
    }

    fun setAspect(aspect: JoinAspect) = updateProject(project.copy(settings = project.settings.copy(aspect = aspect)))
    fun setTransition(transition: JoinTransition) = updateProject(project.copy(settings = project.settings.copy(transition = transition)))

    fun moveClip(index: Int, delta: Int) {
        val dest = index + delta
        if (index !in project.clips.indices || dest !in project.clips.indices) return
        val next = project.clips.toMutableList()
        val tmp = next[index]
        next[index] = next[dest]
        next[dest] = tmp
        selectedIndex = dest
        updateProject(project.copy(clips = next))
    }

    fun toggleMute(index: Int) {
        if (index !in project.clips.indices) return
        val next = project.clips.mapIndexed { i, c -> if (i == index) c.copy(muted = !c.muted) else c }
        updateProject(project.copy(clips = next))
    }

    fun removeClip(index: Int) {
        if (project.clips.size <= 1 || index !in project.clips.indices) return
        val next = project.clips.filterIndexed { i, _ -> i != index }
        selectedIndex = selectedIndex.coerceAtMost(next.lastIndex)
        updateProject(project.copy(clips = next))
        val active = next[selectedIndex]
        setupPlayer(library.clipFile(project, active), muted = active.muted, autoplay = playing)
    }

    fun addClips(uris: List<Uri>) {
        if (uris.isEmpty() || phase !is Phase.Ready) return
        scope.launch {
            try {
                val updated = library.append(project, uris)
                project = updated
                hasMerged = false
                saved = null
            } catch (e: Throwable) {
                trouble = context.getString(R.string.unreadable)
            }
        }
    }

    private fun updateProject(next: Project) {
        val wasMerged = hasMerged
        project = next
        hasMerged = false
        saved = null
        library.keep(next)
        if (wasMerged && next.clips.isNotEmpty()) {
            val active = next.clips[selectedIndex.coerceIn(0, next.clips.lastIndex)]
            setupPlayer(library.clipFile(next, active), muted = active.muted, autoplay = playing)
        }
    }

    fun merge() {
        if (phase !is Phase.Ready || project.clips.isEmpty()) return
        player?.pause()
        trouble = null
        phase = Phase.Merging(0.05)
        val snap = project
        val dest = library.merged(snap)

        scope.launch {
            try {
                dest.delete()
                runTransformer(snap, dest) { p ->
                    if (phase is Phase.Merging) phase = Phase.Merging(p)
                }
                val outBytes = dest.length()
                require(outBytes > 0L) { "Empty output video" }
                val outDur = withContext(Dispatchers.IO) { readDuration(dest) } ?: JoinModel.totalDuration(snap.clips, snap.settings)
                project = project.copy(outputBytes = outBytes, outputDuration = outDur)
                library.keep(project)
                hasMerged = true
                phase = Phase.Ready
                setupPlayer(dest, muted = false, autoplay = true)
                android.util.Log.i("Yapjoin", "Merged ${snap.clips.size} clips -> $outBytes bytes (${"%.1f".format(Locale.US, outDur)}s)")
            } catch (e: Throwable) {
                android.util.Log.e("Yapjoin", "Merge failed", e)
                trouble = context.getString(R.string.merge_failed) + " " + (e.message ?: "")
                phase = Phase.Ready
            }
        }
    }

    fun saveToGallery() {
        if (phase !is Phase.Ready || !hasMerged) return
        val dest = library.merged(project)
        if (!dest.exists()) { merge(); return }
        val wasSaved = project.saved
        val isSample = project.sample
        scope.launch {
            try {
                val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val uri = withContext(Dispatchers.IO) { publishToMediaStore(dest, "Yapjoin_$stamp.mp4") }
                project = project.copy(saved = true)
                library.keep(project)
                usedFreeOne = !library.pro && !wasSaved && !isSample
                library.countSaved(project)
                android.util.Log.i("Yapjoin", "Saved video/mp4 to $uri (${project.clips.size} clips)")
                saved = Saved(uri, "video/mp4")
            } catch (e: Throwable) {
                android.util.Log.e("Yapjoin", "Gallery save failed", e)
                trouble = context.getString(R.string.merge_failed) + " " + (e.message ?: "")
            }
        }
    }

    private fun readDuration(file: File): Double? {
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(file.path)
            (mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) / 1000.0
        } catch (_: Throwable) {
            null
        } finally {
            mmr.release()
        }
    }

    private suspend fun runTransformer(
        proj: Project,
        destination: File,
        onProgress: (Double) -> Unit,
    ) = suspendCancellableCoroutine<Unit> { cont ->
        val (targetW, targetH) = JoinModel.targetCanvas(proj.clips, proj.settings.aspect)
        val aspectRatio = targetW.toFloat() / targetH.toFloat().coerceAtLeast(1f)
        // Use modest max height on software-encoder emulators so Media3 encodes reliably under 60s
        val encodeH = if (isEmulator()) minOf(targetH, 720) else targetH
        val presentation = Presentation.createForAspectRatio(aspectRatio, Presentation.LAYOUT_SCALE_TO_FIT)
        val heightFit = Presentation.createForHeight(encodeH)

        val editedItems = proj.clips.map { clip ->
            val file = library.clipFile(proj, clip)
            val effects = Effects(emptyList(), listOf<Effect>(presentation, heightFit))
            EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(file)))
                .setRemoveAudio(clip.muted)
                .setEffects(effects)
                .build()
        }

        val sequenceBuilder = EditedMediaItemSequence.Builder(editedItems)
        if (proj.clips.any { !it.muted }) {
            sequenceBuilder.experimentalSetForceAudioTrack(true)
        }
        val sequence = sequenceBuilder.build()
        val composition = Composition.Builder(listOf(sequence)).build()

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

        transformer.start(composition, destination.path)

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
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Yapjoin")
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
