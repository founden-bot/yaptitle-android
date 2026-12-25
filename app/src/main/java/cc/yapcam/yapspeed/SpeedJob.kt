package cc.yapcam.yapspeed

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
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.SpeedChangeEffect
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
import kotlin.math.abs

@OptIn(UnstableApi::class)
class SpeedJob(private val context: Context, initial: Project) {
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

    val predictedDuration: Double
        get() = SpeedModel.outputDuration(project.seconds, project.settings)

    val displayedDuration: Double
        get() = if (hasRendered && project.outputDuration > 0.0) project.outputDuration else predictedDuration

    init {
        val target = if (hasRendered) library.rendered(project) else library.original(project)
        setupPlayer(target, autoplay = true, applyPreviewRate = !hasRendered)
    }

    private fun isEmulator(): Boolean =
        Build.FINGERPRINT.contains("generic", true) ||
            Build.FINGERPRINT.contains("emulator", true) ||
            Build.MODEL.contains("Emulator", true) ||
            Build.MODEL.contains("Android SDK built for", true) ||
            Build.HARDWARE.contains("ranchu", true) ||
            Build.HARDWARE.contains("goldfish", true) ||
            Build.PRODUCT.contains("sdk_gphone", true)

    private fun setupPlayer(file: File, autoplay: Boolean, applyPreviewRate: Boolean) {
        player?.release()
        val s = project.settings
        val previewRate = if (applyPreviewRate) s.rate.coerceIn(0.25f, 4.0f) else 1.0f
        val previewPitch = if (applyPreviewRate && s.audioMode == SpeedAudioMode.NATURAL_PITCH) previewRate else 1.0f
        val exo = ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
            repeatMode = Player.REPEAT_MODE_ONE
            volume = if (isEmulator() || s.audioMode == SpeedAudioMode.MUTE) 0f else 1f
            playbackParameters = PlaybackParameters(previewRate, previewPitch)
            addListener(object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
            })
            prepare()
            playWhenReady = autoplay
        }
        player = exo
    }

    private fun applyLivePreviewRate() {
        val p = player ?: return
        val s = project.settings
        val r = s.rate.coerceIn(0.25f, 4.0f)
        val pitch = if (s.audioMode == SpeedAudioMode.NATURAL_PITCH) r else 1.0f
        p.playbackParameters = PlaybackParameters(r, pitch)
        p.volume = if (isEmulator() || s.audioMode == SpeedAudioMode.MUTE) 0f else 1f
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
        setupPlayer(file, autoplay = playing, applyPreviewRate = false)
    }

    fun setRate(rate: Float) = updateSettings(project.settings.copy(rate = SpeedModel.clampRate(rate)))
    fun setUseRange(enabled: Boolean) = updateSettings(project.settings.copy(useRange = enabled))
    fun setRangeStart(start: Float) {
        val clamped = start.coerceIn(0f, (project.settings.rangeEnd - 0.1f).coerceAtLeast(0f))
        updateSettings(project.settings.copy(rangeStart = clamped))
    }
    fun setRangeEnd(end: Float) {
        val clamped = end.coerceIn((project.settings.rangeStart + 0.1f).coerceAtMost(1f), 1f)
        updateSettings(project.settings.copy(rangeEnd = clamped))
    }
    fun setAudioMode(mode: SpeedAudioMode) = updateSettings(project.settings.copy(audioMode = mode))

    private fun updateSettings(next: SpeedSettings) {
        val wasRendered = hasRendered
        project = project.copy(settings = next)
        hasRendered = false
        showingOriginal = false
        saved = null
        library.keep(project)
        if (wasRendered) {
            setupPlayer(library.original(project), autoplay = playing, applyPreviewRate = true)
        } else {
            applyLivePreviewRate()
        }
    }

    fun render() {
        if (phase !is Phase.Ready) return
        player?.pause()
        trouble = null
        phase = Phase.Rendering(0.05)
        val settings = project.settings
        val source = library.original(project)
        val dest = library.rendered(project)

        scope.launch {
            try {
                dest.delete()
                runTransformer(source, dest, project.seconds, settings) { p ->
                    if (phase is Phase.Rendering) phase = Phase.Rendering(p)
                }

                val outBytes = dest.length()
                require(outBytes > 0L) { "Empty output video" }
                val outDur = withContext(Dispatchers.IO) { readDuration(dest) } ?: SpeedModel.outputDuration(project.seconds, settings)
                project = project.copy(outputBytes = outBytes, outputDuration = outDur)
                library.keep(project)
                hasRendered = true
                showingOriginal = false
                phase = Phase.Ready
                setupPlayer(dest, autoplay = true, applyPreviewRate = false)
                android.util.Log.i("Yapspeed", "Rendered ${SpeedModel.formatRate(settings.rate)} -> $outBytes bytes (${"%.1f".format(Locale.US, outDur)}s)")
            } catch (e: Throwable) {
                android.util.Log.e("Yapspeed", "Render failed", e)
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
                val uri = withContext(Dispatchers.IO) { publishToMediaStore(dest, "Yapspeed_$stamp.mp4") }
                project = project.copy(saved = true)
                library.keep(project)
                usedFreeOne = !library.pro && !wasSaved && !isSample
                library.countSaved(project)
                android.util.Log.i("Yapspeed", "Saved video/mp4 to $uri (${SpeedModel.formatRate(project.settings.rate)})")
                saved = Saved(uri, "video/mp4")
            } catch (e: Throwable) {
                android.util.Log.e("Yapspeed", "Gallery save failed", e)
                trouble = context.getString(R.string.export_failed) + " " + (e.message ?: "")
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

    private fun buildEditedSegment(uri: Uri, startMs: Long?, endMs: Long?, rate: Float, audioMode: SpeedAudioMode): EditedMediaItem {
        val mediaItemBuilder = MediaItem.Builder().setUri(uri)
        if (startMs != null && endMs != null) {
            mediaItemBuilder.setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(startMs)
                    .setEndPositionMs(endMs)
                    .build(),
            )
        }
        val audioProcessors = ArrayList<AudioProcessor>()
        val videoEffects = ArrayList<Effect>()
        if (abs(rate - 1.0f) > 0.005f) {
            videoEffects += SpeedChangeEffect(rate)
            if (audioMode != SpeedAudioMode.MUTE) {
                val sonic = SonicAudioProcessor()
                sonic.setSpeed(rate)
                sonic.setPitch(if (audioMode == SpeedAudioMode.NATURAL_PITCH) rate else 1.0f)
                audioProcessors += sonic
            }
        }
        return EditedMediaItem.Builder(mediaItemBuilder.build())
            .setRemoveAudio(audioMode == SpeedAudioMode.MUTE)
            .setEffects(Effects(audioProcessors, videoEffects))
            .build()
    }

    private suspend fun runTransformer(
        source: File,
        destination: File,
        totalSeconds: Double,
        settings: SpeedSettings,
        onProgress: (Double) -> Unit,
    ) = suspendCancellableCoroutine<Unit> { cont ->
        val uri = Uri.fromFile(source)
        val rate = SpeedModel.clampRate(settings.rate)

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

        if (settings.useRange && totalSeconds > 0.4) {
            val (sSec, eSec) = SpeedModel.effectiveRange(totalSeconds, settings)
            val totalMs = (totalSeconds * 1000.0).toLong()
            val sMs = (sSec * 1000.0).toLong().coerceIn(0L, totalMs)
            val eMs = (eSec * 1000.0).toLong().coerceIn(sMs + 100L, totalMs)
            val items = ArrayList<EditedMediaItem>()
            if (sMs > 60L) items += buildEditedSegment(uri, 0L, sMs, 1.0f, settings.audioMode)
            items += buildEditedSegment(uri, sMs, eMs, rate, settings.audioMode)
            if (totalMs - eMs > 60L) items += buildEditedSegment(uri, eMs, totalMs, 1.0f, settings.audioMode)
            val sequence = EditedMediaItemSequence.Builder(items).build()
            val composition = Composition.Builder(listOf(sequence)).build()
            transformer.start(composition, destination.path)
        } else {
            val edited = buildEditedSegment(uri, null, null, rate, settings.audioMode)
            transformer.start(edited, destination.path)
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
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Yapspeed")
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
