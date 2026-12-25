package cc.yapcam.yapclear

import android.content.Context
import android.media.AudioFormat
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min
import kotlin.math.roundToInt

/** One project at work: splits voice and noise, plays before/after in sync with live slider remixing, and saves. */
@androidx.annotation.OptIn(UnstableApi::class)
class SoundJob(private val context: Context, initial: Project) {
    sealed interface Phase {
        data class Cleaning(val done: Double) : Phase
        data object Ready : Phase
        data class Saving(val done: Double) : Phase
        data class Failed(val reason: Int) : Phase
    }

    data class Saved(val shareUri: Uri, val soundUri: Uri?, val folderLabel: String)

    private val library = Library.of(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val main = Handler(Looper.getMainLooper())

    var project by mutableStateOf(initial)
        private set
    var phase by mutableStateOf<Phase>(Phase.Cleaning(0.0))
        private set
    var levels by mutableStateOf(Levels())
        private set
    var before by mutableStateOf(false)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var time by mutableDoubleStateOf(0.0)
        private set
    var trouble by mutableStateOf<String?>(null)
    var saved by mutableStateOf<Saved?>(null)
    var player by mutableStateOf<ExoPlayer?>(null)
        private set

    // Volatile state read directly by the audio thread inside MixAudioSink for instant (~20 ms) switches.
    @Volatile private var vBefore = false
    @Volatile private var vRemoved = initial.mix.removed.toFloat()
    @Volatile private var vEven = initial.mix.even
    @Volatile private var vGains = FloatArray(0)
    @Volatile private var vLevels = Levels()

    private var work: Job? = null
    private var sink: MixAudioSink? = null
    private var ended = false

    val isSilent: Boolean get() = phase is Phase.Ready && levels.isSilent

    private val tick = object : Runnable {
        override fun run() {
            val p = player ?: return
            time = (p.currentPosition / 1000.0).coerceIn(0.0, project.seconds)
            isPlaying = p.isPlaying
            main.postDelayed(this, 50)
        }
    }

    fun open() {
        if (player != null || work != null) return
        work = scope.launch {
            clean()
            work = null
        }
    }

    fun again() {
        phase = Phase.Cleaning(0.0)
        open()
    }

    fun selectBefore(value: Boolean) {
        before = value
        vBefore = value
    }

    fun setMix(mix: Mix) {
        if (mix == project.mix) return
        project = project.copy(mix = mix)
        saved = null
        library.keep(project)
        before = false
        vBefore = false
        vRemoved = mix.removed.toFloat()
        vEven = mix.even
    }

    fun playOrPause() {
        val p = player ?: return
        if (p.isPlaying) {
            p.pause()
            isPlaying = false
            return
        }
        if (ended || time >= project.seconds - 0.1) {
            p.seekTo(0L)
            time = 0.0
        }
        ended = false
        p.play()
        isPlaying = true
    }

    fun pause() {
        player?.pause()
        isPlaying = false
    }

    fun go(seconds: Double) {
        val clamped = seconds.coerceIn(0.0, project.seconds)
        time = clamped
        ended = false
        player?.seekTo((clamped * 1000.0).toLong())
    }

    fun dismissSaved() { saved = null }

    fun leave() {
        main.removeCallbacks(tick)
        work?.cancel()
        work = null
        player?.release()
        player = null
        sink?.closeFiles()
        sink = null
        isPlaying = false
        scope.cancel()
    }

    private suspend fun clean() {
        try {
            val cached = library.heard(project)
            val isNew: Boolean
            val resolvedLevels: Levels
            if (cached != null && project.channels > 0) {
                isNew = false
                resolvedLevels = cached
            } else {
                isNew = true
                phase = Phase.Cleaning(0.0)
                val result = withContext(Dispatchers.IO) {
                    Cleaner.split(
                        context = context,
                        source = library.original(project),
                        voiceOut = library.voice(project),
                        restOut = library.rest(project),
                        durationSeconds = project.seconds,
                        cancelled = { !isActive },
                        progress = { done ->
                            main.post { if (phase is Phase.Cleaning) phase = Phase.Cleaning(done) }
                        },
                    )
                }
                if (!scope.isActive) return
                resolvedLevels = result.levels
                library.keepLevels(project, resolvedLevels)
                project = project.copy(channels = result.channels, frames = result.frames)
                library.keep(project)
            }
            levels = resolvedLevels
            vLevels = resolvedLevels
            vGains = resolvedLevels.evening()
            vRemoved = project.mix.removed.toFloat()
            vEven = project.mix.even
            vBefore = before
            attachPlayer(autoPlay = isNew && !resolvedLevels.isSilent)
        } catch (e: Cleaner.Failed) {
            if (!scope.isActive) return
            phase = Phase.Failed(
                when (e.why) {
                    Cleaner.Problem.NO_SOUND -> R.string.silent
                    Cleaner.Problem.ENGINE -> R.string.engine
                    Cleaner.Problem.UNREADABLE -> R.string.unreadable
                }
            )
        } catch (e: Throwable) {
            if (!scope.isActive || e is kotlinx.coroutines.CancellationException) return
            android.util.Log.e(TAG, "clean failed", e)
            phase = Phase.Failed(R.string.unreadable)
        }
    }

    private fun attachPlayer(autoPlay: Boolean) {
        val voiceFile = library.voice(project)
        val restFile = library.rest(project)
        val channels = project.channels.coerceIn(1, 2)
        val factory = object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink {
                val base = DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .build()
                return MixAudioSink(
                    delegate = base,
                    voiceFile = voiceFile,
                    restFile = restFile,
                    pcmChannels = channels,
                    isBefore = { vBefore },
                    removed = { vRemoved },
                    even = { vEven },
                    levels = { vLevels },
                    gains = { vGains },
                ).also { sink = it }
            }
        }.setEnableDecoderFallback(true)

        val exo = ExoPlayer.Builder(context, factory).build()
        exo.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    ended = true
                    isPlaying = false
                }
            }
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }
        })
        exo.setMediaItem(MediaItem.fromUri(Uri.fromFile(library.original(project))))
        exo.prepare()
        if (autoPlay) exo.playWhenReady = true
        player = exo
        phase = Phase.Ready
        main.post(tick)
    }

    fun save() {
        if (phase !is Phase.Ready) return
        pause()
        trouble = null
        phase = Phase.Saving(0.0)
        scope.launch {
            try {
                val folder = File(context.cacheDir, "saved").apply { deleteRecursively(); mkdirs() }
                val baseName = listOfNotNull(project.name, context.getString(R.string.app_name)).joinToString(" - ")
                    .replace(Regex("[/\\\\:*?\"<>|]"), "_")
                val soundFile = File(folder, "$baseName.m4a")
                val isVideo = project.isVideo
                withContext(Dispatchers.IO) {
                    Save.writeSound(
                        voiceFile = library.voice(project),
                        restFile = library.rest(project),
                        channels = project.channels.coerceIn(1, 2),
                        levels = levels,
                        mix = project.mix,
                        to = soundFile,
                        cancelled = { !isActive },
                        progress = { d ->
                            val scaled = if (isVideo) d * 0.5 else d
                            main.post { if (phase is Phase.Saving) phase = Phase.Saving(scaled) }
                        },
                    )
                }
                if (!isActive) return@launch
                val soundShare = FileProvider.getUriForFile(context, "${context.packageName}.files", soundFile)
                val result = if (isVideo) {
                    val videoFile = File(folder, "$baseName.mp4")
                    Save.writeVideo(
                        context = context,
                        original = library.original(project),
                        cleanM4a = soundFile,
                        to = videoFile,
                        cancelled = { !isActive },
                        progress = { d ->
                            val scaled = 0.5 + d * 0.5
                            main.post { if (phase is Phase.Saving) phase = Phase.Saving(scaled) }
                        },
                    )
                    if (!isActive) return@launch
                    val published = withContext(Dispatchers.IO) { Save.publishVideo(context, videoFile, "$baseName.mp4") }
                    Saved(shareUri = published, soundUri = soundShare, folderLabel = "Movies/${context.getString(R.string.app_name)}")
                } else {
                    val published = withContext(Dispatchers.IO) { Save.publishAudio(context, soundFile, "$baseName.m4a") }
                    Saved(shareUri = published, soundUri = null, folderLabel = "Music/${context.getString(R.string.app_name)}")
                }
                project = project.copy(saved = true)
                library.keep(project)
                library.countSaved(project)
                saved = result
                phase = Phase.Ready
            } catch (e: Throwable) {
                if (e is kotlinx.coroutines.CancellationException) return@launch
                android.util.Log.e(TAG, "save failed", e)
                trouble = context.getString(R.string.not_saved)
                phase = Phase.Ready
            }
        }
    }

    companion object {
        const val TAG = "Yapclear"
    }
}

/** Intercepts ExoPlayer's audio buffers and replaces them in real time with the mixed voice+rest PCM at the exact media timestamp. */
@androidx.annotation.OptIn(UnstableApi::class)
private class MixAudioSink(
    delegate: AudioSink,
    private val voiceFile: File,
    private val restFile: File,
    private val pcmChannels: Int,
    private val isBefore: () -> Boolean,
    private val removed: () -> Float,
    private val even: () -> Boolean,
    private val levels: () -> Levels,
    private val gains: () -> FloatArray,
) : ForwardingAudioSink(delegate) {
    private var sinkRate = Engine.RATE
    private var sinkChannels = pcmChannels
    private var sinkEncoding = C.ENCODING_PCM_16BIT
    private var streamOffsetUs = 0L
    private var voiceRaf: RandomAccessFile? = null
    private var restRaf: RandomAccessFile? = null
    private var totalPcmFrames = 0L

    private var outBuf: ByteBuffer = ByteBuffer.allocateDirect(0).order(ByteOrder.nativeOrder())
    private var vRaw = ByteArray(0)
    private var rRaw = ByteArray(0)
    private var pendingBuffer: ByteBuffer? = null
    private var pendingPtsUs = Long.MIN_VALUE

    private fun ensureOpen() {
        if (voiceRaf == null && voiceFile.exists() && restFile.exists()) {
            voiceRaf = RandomAccessFile(voiceFile, "r")
            restRaf = RandomAccessFile(restFile, "r")
            totalPcmFrames = min(voiceFile.length(), restFile.length()) / (pcmChannels * 2)
        }
    }

    fun closeFiles() {
        runCatching { voiceRaf?.close() }
        runCatching { restRaf?.close() }
        voiceRaf = null
        restRaf = null
    }

    override fun configure(inputFormat: Format, specifiedBufferSize: Int, outputChannels: IntArray?) {
        sinkRate = if (inputFormat.sampleRate != Format.NO_VALUE) inputFormat.sampleRate else Engine.RATE
        sinkChannels = if (inputFormat.channelCount != Format.NO_VALUE) inputFormat.channelCount else pcmChannels
        sinkEncoding = if (inputFormat.pcmEncoding != Format.NO_VALUE) inputFormat.pcmEncoding else C.ENCODING_PCM_16BIT
        pendingBuffer = null
        super.configure(inputFormat, specifiedBufferSize, outputChannels)
    }

    override fun setOutputStreamOffsetUs(outputStreamOffsetUs: Long) {
        streamOffsetUs = outputStreamOffsetUs
        super.setOutputStreamOffsetUs(outputStreamOffsetUs)
    }

    override fun flush() {
        pendingBuffer = null
        pendingPtsUs = Long.MIN_VALUE
        super.flush()
    }

    override fun reset() {
        pendingBuffer = null
        closeFiles()
        super.reset()
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        if (isBefore()) {
            pendingBuffer = null
            return super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
        }
        val bytesPerSample = when (sinkEncoding) {
            C.ENCODING_PCM_16BIT -> 2
            C.ENCODING_PCM_FLOAT -> 4
            else -> return super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
        }
        val remBytes = buffer.remaining()
        if (remBytes <= 0) return super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)

        // Reuse the same mixed buffer if the underlying AudioTrack asks to retry the same PTS.
        val ready = if (pendingBuffer != null && pendingPtsUs == presentationTimeUs) {
            pendingBuffer!!
        } else {
            val mixed = mixBuffer(remBytes, bytesPerSample, presentationTimeUs)
            pendingBuffer = mixed
            pendingPtsUs = presentationTimeUs
            mixed
        }
        val accepted = super.handleBuffer(ready, presentationTimeUs, encodedAccessUnitCount)
        if (accepted) {
            buffer.position(buffer.limit())
            pendingBuffer = null
            pendingPtsUs = Long.MIN_VALUE
        }
        return accepted
    }

    private fun mixBuffer(byteCount: Int, bytesPerSample: Int, presentationTimeUs: Long): ByteBuffer {
        ensureOpen()
        if (outBuf.capacity() < byteCount) {
            outBuf = ByteBuffer.allocateDirect(byteCount).order(ByteOrder.nativeOrder())
        }
        outBuf.clear()
        outBuf.limit(byteCount)

        val sinkFrames = byteCount / (bytesPerSample * sinkChannels)
        val vFile = voiceRaf
        val rFile = restRaf
        if (vFile == null || rFile == null || totalPcmFrames <= 0L || sinkFrames <= 0) {
            for (i in 0 until byteCount) outBuf.put(0)
            outBuf.flip()
            return outBuf
        }

        val mediaUs = (presentationTimeUs - streamOffsetUs).coerceAtLeast(0L)
        val startFrame48k = (mediaUs * Engine.RATE) / 1_000_000L
        val ratio = Engine.RATE.toDouble() / sinkRate
        val needPcmFrames = ((sinkFrames * ratio).toInt() + 2).coerceAtLeast(1)
        val clampedStart = startFrame48k.coerceIn(0L, totalPcmFrames)
        val availFrames = min(needPcmFrames.toLong(), totalPcmFrames - clampedStart).toInt().coerceAtLeast(0)
        val readBytes = availFrames * pcmChannels * 2

        if (readBytes > 0) {
            if (vRaw.size < readBytes) { vRaw = ByteArray(readBytes); rRaw = ByteArray(readBytes) }
            val offset = clampedStart * pcmChannels * 2
            vFile.seek(offset); vFile.readFully(vRaw, 0, readBytes)
            rFile.seek(offset); rFile.readFully(rRaw, 0, readBytes)
        }

        val restShare = 1f - removed()
        val applyEven = even()
        val lvl = levels()
        val gArr = gains()
        val isFloat = sinkEncoding == C.ENCODING_PCM_FLOAT

        fun sampleAt(arr: ByteArray, frameIdx: Int, ch: Int): Float {
            if (frameIdx < 0 || frameIdx >= availFrames) return 0f
            val c = ch.coerceAtMost(pcmChannels - 1)
            val b = (frameIdx * pcmChannels + c) * 2
            return ((arr[b + 1].toInt() shl 8) or (arr[b].toInt() and 0xFF)).toShort() / 32768f
        }

        for (f in 0 until sinkFrames) {
            val relPos = f * ratio
            val f0 = relPos.toInt()
            val f1 = min(availFrames - 1, f0 + 1)
            val frac = (relPos - f0).toFloat()
            val gain = if (applyEven && gArr.isNotEmpty()) lvl.gainAt(gArr, clampedStart + f0) else 1f
            for (c in 0 until sinkChannels) {
                val sv = if (availFrames == 0) 0f else {
                    val a = sampleAt(vRaw, f0, c); val b = sampleAt(vRaw, f1, c); a + (b - a) * frac
                }
                val sr = if (availFrames == 0) 0f else {
                    val a = sampleAt(rRaw, f0, c); val b = sampleAt(rRaw, f1, c); a + (b - a) * frac
                }
                val mixed = ((sv + sr * restShare) * gain).coerceIn(-1f, 1f)
                if (isFloat) {
                    outBuf.putFloat(mixed)
                } else {
                    val s16 = (mixed * 32767f).roundToInt().coerceIn(-32768, 32767)
                    outBuf.putShort(s16.toShort())
                }
            }
        }
        outBuf.flip()
        return outBuf
    }
}
