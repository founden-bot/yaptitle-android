package cc.yapcam.yapclear

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultAssetLoaderFactory
import androidx.media3.transformer.DefaultDecoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.min
import kotlin.math.roundToInt

/** Writes the mixed clean sound (.m4a) and remuxes the untouched video track (.mp4) with it. */
@androidx.annotation.OptIn(UnstableApi::class)
object Save {
    private val MP4_VIDEO_MIMES = setOf(
        MimeTypes.VIDEO_H264, MimeTypes.VIDEO_H265, MimeTypes.VIDEO_MP4V,
        MimeTypes.VIDEO_H263, MimeTypes.VIDEO_AV1,
    )

    /** Encodes voice.pcm + rest.pcm with `mix` and optional evening gains into a 48 kHz AAC .m4a file. */
    fun writeSound(
        voiceFile: File,
        restFile: File,
        channels: Int,
        levels: Levels,
        mix: Mix,
        to: File,
        cancelled: () -> Boolean,
        progress: (Double) -> Unit,
    ) {
        val bytesPerFrame = channels * 2
        val totalFrames = min(voiceFile.length(), restFile.length()) / bytesPerFrame
        if (totalFrames <= 0L) error("empty clean sound")
        val restShare = (1.0 - mix.removed).toFloat()
        val gains = if (mix.even) levels.evening() else FloatArray(0)

        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, Engine.RATE, channels).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, if (channels == 1) 192_000 else 256_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384 * channels)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        val muxer = MediaMuxer(to.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var muxerStarted = false
        var audioTrack = -1

        val vIn = BufferedInputStream(FileInputStream(voiceFile), 1 shl 16)
        val rIn = BufferedInputStream(FileInputStream(restFile), 1 shl 16)
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()

            val chunkFrames = 1024
            val vBytes = ByteArray(chunkFrames * bytesPerFrame)
            val rBytes = ByteArray(chunkFrames * bytesPerFrame)
            val outBytes = ByteArray(chunkFrames * bytesPerFrame)
            val info = MediaCodec.BufferInfo()
            var framePos = 0L
            var inputDone = false
            var outputDone = false

            fun drain(end: Boolean) {
                var idle = 0
                while (!outputDone && !cancelled()) {
                    val slot = codec.dequeueOutputBuffer(info, if (end) 10_000 else 0)
                    if (slot == MediaCodec.INFO_TRY_AGAIN_LATER) {
                        if (!end || ++idle > 100) break
                    } else if (slot == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        audioTrack = muxer.addTrack(codec.outputFormat)
                        muxer.start()
                        muxerStarted = true
                    } else if (slot >= 0) {
                        idle = 0
                        val buf = codec.getOutputBuffer(slot)!!
                        if ((info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && info.size > 0 && muxerStarted) {
                            buf.position(info.offset)
                            buf.limit(info.offset + info.size)
                            muxer.writeSampleData(audioTrack, buf, info)
                        }
                        codec.releaseOutputBuffer(slot, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                            break
                        }
                    }
                }
            }

            while (!inputDone && !cancelled()) {
                val slot = codec.dequeueInputBuffer(10_000)
                if (slot >= 0) {
                    val wantFrames = min(chunkFrames.toLong(), totalFrames - framePos).toInt()
                    if (wantFrames <= 0) {
                        codec.queueInputBuffer(slot, 0, 0, framePos * 1_000_000L / Engine.RATE, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        val wantBytes = wantFrames * bytesPerFrame
                        val readV = readFully(vIn, vBytes, wantBytes)
                        val readR = readFully(rIn, rBytes, wantBytes)
                        val gotFrames = min(readV, readR) / bytesPerFrame
                        if (gotFrames <= 0) {
                            codec.queueInputBuffer(slot, 0, 0, framePos * 1_000_000L / Engine.RATE, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            val inBuf = codec.getInputBuffer(slot)!!
                            inBuf.clear()
                            var bIdx = 0
                            for (f in 0 until gotFrames) {
                                val g = if (gains.isNotEmpty()) levels.gainAt(gains, framePos + f) else 1f
                                for (c in 0 until channels) {
                                    val sv = ((vBytes[bIdx + 1].toInt() shl 8) or (vBytes[bIdx].toInt() and 0xFF)).toShort() / 32768f
                                    val sr = ((rBytes[bIdx + 1].toInt() shl 8) or (rBytes[bIdx].toInt() and 0xFF)).toShort() / 32768f
                                    val mixed = ((sv + sr * restShare) * g).coerceIn(-1f, 1f)
                                    val s16 = (mixed * 32767f).roundToInt().coerceIn(-32768, 32767)
                                    outBytes[bIdx] = (s16 and 0xFF).toByte()
                                    outBytes[bIdx + 1] = ((s16 shr 8) and 0xFF).toByte()
                                    bIdx += 2
                                }
                            }
                            inBuf.put(outBytes, 0, bIdx)
                            codec.queueInputBuffer(slot, 0, bIdx, framePos * 1_000_000L / Engine.RATE, 0)
                            framePos += gotFrames
                            if (framePos % (Engine.RATE / 2) < gotFrames) {
                                progress((framePos.toDouble() / totalFrames).coerceIn(0.0, 1.0))
                            }
                        }
                    }
                }
                drain(false)
            }
            if (!cancelled()) drain(true)
            progress(1.0)
        } finally {
            runCatching { vIn.close() }
            runCatching { rIn.close() }
            runCatching { codec.stop() }
            runCatching { codec.release() }
            if (muxerStarted) runCatching { muxer.stop() }
            runCatching { muxer.release() }
        }
    }

    private fun readFully(stream: BufferedInputStream, dst: ByteArray, length: Int): Int {
        var total = 0
        while (total < length) {
            val n = stream.read(dst, total, length - total)
            if (n < 0) break
            total += n
        }
        return total
    }

    /** Muxes the original video track untouched with the clean AAC .m4a track into `to`.
     *  Falls back to Media3 Transformer only for video codecs MP4 cannot carry directly (e.g. WebM VP8/VP9). */
    suspend fun writeVideo(
        context: Context,
        original: File,
        cleanM4a: File,
        to: File,
        cancelled: () -> Boolean,
        progress: (Double) -> Unit,
    ) {
        val videoMime = Cleaner.open(original) { ex ->
            val vt = Cleaner.videoTrack(ex) ?: error("no video track")
            ex.getTrackFormat(vt).getString(MediaFormat.KEY_MIME) ?: ""
        }
        if (videoMime in MP4_VIDEO_MIMES) {
            try {
                withContext(Dispatchers.IO) { remuxVerbatim(original, cleanM4a, to, cancelled, progress) }
                return
            } catch (e: Throwable) {
                if (cancelled()) throw e
                to.delete()
                android.util.Log.w(SoundJob.TAG, "remux fallback for $videoMime: ${e.message}")
            }
        }
        // Fallback for WebM (VP8/VP9) or exotic containers: replace audio track cleanly with Media3 Transformer.
        transcodeWithCleanAudio(context, original, cleanM4a, to, progress)
    }

    /** Zero-reencode video passthrough: copies every compressed video frame and metadata orientation verbatim. */
    private fun remuxVerbatim(
        original: File,
        cleanM4a: File,
        to: File,
        cancelled: () -> Boolean,
        progress: (Double) -> Unit,
    ) {
        val rotation = MediaMetadataRetriever().run {
            try { setDataSource(original.path); extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0 }
            catch (_: Exception) { 0 } finally { release() }
        }
        val muxer = MediaMuxer(to.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var started = false
        try {
            if (rotation != 0) muxer.setOrientationHint(rotation)
            Cleaner.open(original) { vEx ->
                Cleaner.open(cleanM4a) { aEx ->
                    val vTrack = Cleaner.videoTrack(vEx) ?: error("no video track")
                    val aTrack = Cleaner.audioTrack(aEx) ?: error("no audio track")
                    vEx.selectTrack(vTrack)
                    aEx.selectTrack(aTrack)
                    val vFmt = vEx.getTrackFormat(vTrack)
                    val aFmt = aEx.getTrackFormat(aTrack)
                    val durUs = if (vFmt.containsKey(MediaFormat.KEY_DURATION)) vFmt.getLong(MediaFormat.KEY_DURATION) else 0L
                    val outV = muxer.addTrack(vFmt)
                    val outA = muxer.addTrack(aFmt)
                    muxer.start()
                    started = true

                    val buf = ByteBuffer.allocateDirect(2 shl 20).order(ByteOrder.nativeOrder())
                    val info = MediaCodec.BufferInfo()
                    var count = 0
                    while (!cancelled()) {
                        buf.clear()
                        val n = vEx.readSampleData(buf, 0)
                        if (n < 0) break
                        info.offset = 0
                        info.size = n
                        info.presentationTimeUs = vEx.sampleTime.coerceAtLeast(0L)
                        info.flags = vEx.sampleFlags
                        muxer.writeSampleData(outV, buf, info)
                        vEx.advance()
                        if (++count % 60 == 0 && durUs > 0) progress((info.presentationTimeUs.toDouble() / durUs * 0.7).coerceIn(0.0, 0.7))
                    }
                    while (!cancelled()) {
                        buf.clear()
                        val n = aEx.readSampleData(buf, 0)
                        if (n < 0) break
                        info.offset = 0
                        info.size = n
                        info.presentationTimeUs = aEx.sampleTime.coerceAtLeast(0L)
                        info.flags = aEx.sampleFlags
                        muxer.writeSampleData(outA, buf, info)
                        aEx.advance()
                    }
                    progress(1.0)
                }
            }
        } finally {
            if (started) runCatching { muxer.stop() }
            runCatching { muxer.release() }
        }
    }

    private suspend fun transcodeWithCleanAudio(
        context: Context,
        original: File,
        cleanM4a: File,
        to: File,
        progress: (Double) -> Unit,
    ): Unit = withContext(Dispatchers.Main) {
        val videoSeq = EditedMediaItemSequence.Builder(
            listOf(EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(original))).setRemoveAudio(true).build())
        ).build()
        val audioSeq = EditedMediaItemSequence.Builder(
            listOf(EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(cleanM4a))).setRemoveVideo(true).build())
        ).build()
        val composition = Composition.Builder(listOf(videoSeq, audioSeq)).build()
        val loader = DefaultAssetLoaderFactory(context, DefaultDecoderFactory.Builder(context).setEnableDecoderFallback(true).build(), Clock.DEFAULT, null)
        suspendCancellableCoroutine { done ->
            val main = Handler(Looper.getMainLooper())
            val transformer = Transformer.Builder(context)
                .setVideoMimeType(MimeTypes.VIDEO_H264)
                .setAudioMimeType(MimeTypes.AUDIO_AAC)
                .setAssetLoaderFactory(loader)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, result: ExportResult) {
                        main.removeCallbacksAndMessages(null)
                        if (done.isActive) done.resume(Unit)
                    }
                    override fun onError(composition: Composition, result: ExportResult, exception: ExportException) {
                        main.removeCallbacksAndMessages(null)
                        if (done.isActive) done.resumeWithException(exception)
                    }
                })
                .build()
            val holder = ProgressHolder()
            fun look() {
                if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) progress(holder.progress / 100.0)
                main.postDelayed(::look, 200)
            }
            transformer.start(composition, to.path)
            look()
            done.invokeOnCancellation { main.removeCallbacksAndMessages(null); main.post { transformer.cancel() } }
        }
    }

    /** Publishes a saved video to Movies/Yapclear via MediaStore (zero permissions needed on Android 10+). */
    fun publishVideo(context: Context, file: File, name: String): Uri {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/" + context.getString(R.string.app_name))
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val at = resolver.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values) ?: error("no place for the video")
        try {
            resolver.openOutputStream(at)!!.use { out -> file.inputStream().use { it.copyTo(out, 1 shl 18) } }
            resolver.update(at, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) { resolver.delete(at, null, null); throw e }
        return at
    }

    /** Publishes a saved recording to Music/Yapclear via MediaStore (works on Android 10+ with zero permissions). */
    fun publishAudio(context: Context, file: File, name: String): Uri {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, name)
            put(MediaStore.Audio.Media.MIME_TYPE, "audio/mp4")
            put(MediaStore.Audio.Media.RELATIVE_PATH, Environment.DIRECTORY_MUSIC + "/" + context.getString(R.string.app_name))
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }
        val at = resolver.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values) ?: error("no place for the recording")
        try {
            resolver.openOutputStream(at)!!.use { out -> file.inputStream().use { it.copyTo(out, 1 shl 18) } }
            resolver.update(at, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) { resolver.delete(at, null, null); throw e }
        return at
    }
}
