package cc.yapcam.yapclear

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.util.Log
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.FileDataSource
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.inspector.MediaExtractorCompat
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** Decodes a video or recording's audio track and splits it into voice.pcm and rest.pcm at 48 kHz on the device. */
@androidx.annotation.OptIn(UnstableApi::class)
object Cleaner {
    enum class Problem { NO_SOUND, UNREADABLE, ENGINE }
    class Failed(val why: Problem) : Exception(why.name)
    private class DecodeStalled(msg: String) : Exception(msg)

    private const val CHUNK_STEPS = 16
    private const val CHUNK_FRAMES = Engine.STEP * CHUNK_STEPS // 7680 samples = 160 ms

    fun hasAudio(file: File): Boolean = runCatching {
        open(file) { audioTrack(it) != null }
    }.getOrDefault(false) || runCatching {
        openNative(file) { audioTrackNative(it) != null }
    }.getOrDefault(false)

    fun audioTrack(extractor: MediaExtractorCompat): Int? =
        (0 until extractor.trackCount).firstOrNull { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }

    fun videoTrack(extractor: MediaExtractorCompat): Int? =
        (0 until extractor.trackCount).firstOrNull { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }

    private fun audioTrackNative(extractor: MediaExtractor): Int? =
        (0 until extractor.trackCount).firstOrNull { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }

    inline fun <T> open(file: File, block: (MediaExtractorCompat) -> T): T =
        MediaExtractorCompat(DefaultExtractorsFactory(), FileDataSource.Factory()).run {
            try { setDataSource(Uri.fromFile(file), 0); block(this) } finally { release() }
        }

    private inline fun <T> openNative(file: File, block: (MediaExtractor) -> T): T =
        MediaExtractor().run {
            try { setDataSource(file.path); block(this) } finally { release() }
        }

    private interface TrackReader : AutoCloseable {
        val format: MediaFormat
        fun read(dst: ByteBuffer): Int
        val sampleTimeUs: Long
        fun advance(): Boolean
    }

    private fun openCompatTrack(file: File): TrackReader {
        val ex = MediaExtractorCompat(DefaultExtractorsFactory(), FileDataSource.Factory())
        try {
            ex.setDataSource(Uri.fromFile(file), 0)
            val track = audioTrack(ex) ?: throw Failed(Problem.NO_SOUND)
            ex.selectTrack(track)
            val fmt = ex.getTrackFormat(track)
            return object : TrackReader {
                override val format = fmt
                override fun read(dst: ByteBuffer) = ex.readSampleData(dst, 0)
                override val sampleTimeUs get() = ex.sampleTime
                override fun advance() = ex.advance()
                override fun close() = ex.release()
            }
        } catch (e: Throwable) {
            ex.release()
            throw e
        }
    }

    private fun openNativeTrack(file: File): TrackReader {
        val ex = MediaExtractor()
        try {
            ex.setDataSource(file.path)
            val track = audioTrackNative(ex) ?: throw Failed(Problem.NO_SOUND)
            ex.selectTrack(track)
            val fmt = ex.getTrackFormat(track)
            return object : TrackReader {
                override val format = fmt
                override fun read(dst: ByteBuffer) = ex.readSampleData(dst, 0)
                override val sampleTimeUs get() = ex.sampleTime
                override fun advance() = ex.advance()
                override fun close() = ex.release()
            }
        } catch (e: Throwable) {
            ex.release()
            throw e
        }
    }

    data class SplitResult(val levels: Levels, val channels: Int, val frames: Long)

    /** Splits `source` into 48 kHz signed 16-bit interleaved PCM `voiceOut` and `restOut`, keeping exact media timing. */
    fun split(
        context: Context,
        source: File,
        voiceOut: File,
        restOut: File,
        durationSeconds: Double,
        cancelled: () -> Boolean,
        progress: (Double) -> Unit,
    ): SplitResult {
        val hasVideo = runCatching { open(source) { videoTrack(it) != null } }.getOrDefault(false)
        // Video files use MediaExtractorCompat first to preserve Android 10 edit-list start offsets;
        // audio-only files (FLAC, WAV, M4A, MP3, OGG) use Android's native MediaExtractor first for full MediaCodec compatibility.
        val order = if (hasVideo) listOf(true, false) else listOf(false, true)
        var lastErr: Throwable? = null
        for ((idx, useCompat) in order.withIndex()) {
            try {
                return splitWith(context, source, voiceOut, restOut, durationSeconds, useCompat, cancelled, progress)
            } catch (e: Failed) {
                if (e.why == Problem.NO_SOUND || e.why == Problem.ENGINE || idx == order.lastIndex) throw e
                lastErr = e
            } catch (e: Throwable) {
                if (cancelled() || idx == order.lastIndex) throw e
                Log.w(SoundJob.TAG, "split(compat=$useCompat) failed, trying fallback: ${e.message}")
                lastErr = e
            }
        }
        throw lastErr ?: Failed(Problem.UNREADABLE)
    }

    private fun splitWith(
        context: Context,
        source: File,
        voiceOut: File,
        restOut: File,
        durationSeconds: Double,
        useCompat: Boolean,
        cancelled: () -> Boolean,
        progress: (Double) -> Unit,
    ): SplitResult {
        Engine.load()
        val model = Engine.modelBytes(context)
        val firstHandle = Engine.open(model, model.capacity())
        if (firstHandle == 0L) throw Failed(Problem.ENGINE)
        var secondHandle = 0L
        try {
            val late = Engine.late(firstHandle)
            if (late < 0) throw Failed(Problem.ENGINE)
            (if (useCompat) openCompatTrack(source) else openNativeTrack(source)).use { reader ->
                val format = reader.format
                val mime = format.getString(MediaFormat.KEY_MIME) ?: throw Failed(Problem.UNREADABLE)
                val initialRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                val initialCh = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                val outChannels = initialCh.coerceIn(1, 2)
                if (outChannels == 2) {
                    secondHandle = Engine.twin(firstHandle)
                    if (secondHandle == 0L) throw Failed(Problem.ENGINE)
                }
                val handles = if (outChannels == 2) longArrayOf(firstHandle, secondHandle) else longArrayOf(firstHandle)
                val totalEst = (maxOf(0.1, durationSeconds) * Engine.RATE).roundToLong()

                val meter = Levels.Meter(outChannels)
                val voiceStream = BufferedOutputStream(FileOutputStream(voiceOut), 1 shl 16)
                val restStream = BufferedOutputStream(FileOutputStream(restOut), 1 shl 16)
                try {
                    var inRate = initialRate
                    var inCh = initialCh
                    var isFloat = format.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                        format.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                    var mediaPos48k = 0L

                    val jniBufs = Array(outChannels) { ByteBuffer.allocateDirect(CHUNK_FRAMES * 4).order(ByteOrder.nativeOrder()) }
                    val jniFloats = Array(outChannels) { jniBufs[it].asFloatBuffer() }
                    val inChunk = Array(outChannels) { FloatArray(CHUNK_FRAMES) }
                    var chunkFill = 0

                    val dryRing = Array(outChannels) { FloatArray(late + CHUNK_FRAMES * 2) }
                    var dryHead = 0
                    var dryTail = 0
                    var drySize = 0
                    var discardLate = late
                    var writtenFrames = 0L
                    var lastProgressFrames = 0L

                    val meterVoice = FloatArray(CHUNK_FRAMES * outChannels)
                    val meterRest = FloatArray(CHUNK_FRAMES * outChannels)
                    val pcmBytes = ByteArray(CHUNK_FRAMES * outChannels * 2)
                    val restBytes = ByteArray(CHUNK_FRAMES * outChannels * 2)

                    fun emitAligned(cleanPerCh: Array<FloatArray>, frames: Int) {
                        var start = 0
                        if (discardLate > 0) {
                            val skip = min(discardLate, frames)
                            discardLate -= skip
                            start = skip
                        }
                        val emit = frames - start
                        if (emit <= 0) return
                        var mIdx = 0
                        var bIdx = 0
                        val cap = dryRing[0].size
                        for (i in start until frames) {
                            for (c in 0 until outChannels) {
                                val clean = cleanPerCh[c][i].coerceIn(-1f, 1f)
                                val dry = if (drySize > 0) dryRing[c][dryHead] else 0f
                                val rest = (dry - clean).coerceIn(-1f, 1f)
                                meterVoice[mIdx] = clean
                                meterRest[mIdx] = rest
                                mIdx++
                                val sv = (clean * 32767f).roundToInt().coerceIn(-32768, 32767)
                                val sr = (rest * 32767f).roundToInt().coerceIn(-32768, 32767)
                                pcmBytes[bIdx] = (sv and 0xFF).toByte()
                                pcmBytes[bIdx + 1] = ((sv shr 8) and 0xFF).toByte()
                                restBytes[bIdx] = (sr and 0xFF).toByte()
                                restBytes[bIdx + 1] = ((sr shr 8) and 0xFF).toByte()
                                bIdx += 2
                            }
                            if (drySize > 0) {
                                dryHead = (dryHead + 1) % cap
                                drySize--
                            }
                        }
                        voiceStream.write(pcmBytes, 0, bIdx)
                        restStream.write(restBytes, 0, bIdx)
                        meter.hear(meterVoice, meterRest, emit)
                        writtenFrames += emit
                        if (writtenFrames - lastProgressFrames >= Engine.RATE) {
                            lastProgressFrames = writtenFrames
                            progress((writtenFrames.toDouble() / totalEst).coerceIn(0.0, 0.99))
                        }
                    }

                    fun flushChunk(steps: Int) {
                        val frames = steps * Engine.STEP
                        val outPerCh = Array(outChannels) { FloatArray(frames) }
                        for (c in 0 until outChannels) {
                            jniFloats[c].clear()
                            jniFloats[c].put(inChunk[c], 0, frames)
                            val rc = Engine.clean(handles[c], jniBufs[c], steps)
                            if (rc != 0) throw Failed(Problem.ENGINE)
                            jniFloats[c].clear()
                            jniFloats[c].get(outPerCh[c], 0, frames)
                        }
                        emitAligned(outPerCh, frames)
                    }

                    fun pushFrame48k(s0: Float, s1: Float, recordDry: Boolean) {
                        if (recordDry) {
                            val cap = dryRing[0].size
                            dryRing[0][dryTail] = s0
                            if (outChannels == 2) dryRing[1][dryTail] = s1
                            dryTail = (dryTail + 1) % cap
                            drySize++
                        }
                        inChunk[0][chunkFill] = s0
                        if (outChannels == 2) inChunk[1][chunkFill] = s1
                        chunkFill++
                        if (chunkFill == CHUNK_FRAMES) {
                            flushChunk(CHUNK_STEPS)
                            chunkFill = 0
                        }
                    }

                    var prev0 = 0f
                    var prev1 = 0f
                    var hasPrev = false
                    var resamplePos = 0.0

                    fun pushSilence48k(count: Long) {
                        var rem = count
                        while (rem > 0) {
                            if (cancelled()) return
                            pushFrame48k(0f, 0f, recordDry = true)
                            rem--
                        }
                        hasPrev = false
                        resamplePos = 0.0
                    }

                    fun feedDecoded(c0: FloatArray, c1: FloatArray, frames: Int, rate: Int) {
                        if (frames <= 0) return
                        if (rate == Engine.RATE) {
                            for (i in 0 until frames) pushFrame48k(c0[i], if (outChannels == 2) c1[i] else 0f, recordDry = true)
                            mediaPos48k += frames
                            return
                        }
                        val step = rate.toDouble() / Engine.RATE
                        if (!hasPrev) {
                            prev0 = c0[0]
                            prev1 = if (outChannels == 2) c1[0] else 0f
                            hasPrev = true
                            resamplePos = 0.0
                        }
                        while (resamplePos < frames) {
                            val idx = resamplePos.toInt()
                            val frac = (resamplePos - idx).toFloat()
                            val a0 = if (idx == 0) prev0 else c0[idx - 1]
                            val b0 = c0[idx]
                            val s0 = a0 + (b0 - a0) * frac
                            val s1 = if (outChannels == 2) {
                                val a1 = if (idx == 0) prev1 else c1[idx - 1]
                                val b1 = c1[idx]
                                a1 + (b1 - a1) * frac
                            } else 0f
                            pushFrame48k(s0, s1, recordDry = true)
                            mediaPos48k++
                            resamplePos += step
                        }
                        resamplePos -= frames
                        prev0 = c0[frames - 1]
                        prev1 = if (outChannels == 2) c1[frames - 1] else 0f
                    }

                    var ch0 = FloatArray(0)
                    var ch1 = FloatArray(0)

                    fun decodePcmBuffer(raw: ByteBuffer, byteSize: Int, ptsUs: Long) {
                        val ptsFrame48k = (ptsUs.coerceAtLeast(0L) * Engine.RATE) / 1_000_000L
                        val gap = ptsFrame48k - mediaPos48k
                        if (gap > Engine.STEP && gap < Engine.RATE.toLong() * 3600L) {
                            pushSilence48k(gap)
                            mediaPos48k += gap
                        }
                        val bps = if (isFloat) 4 else 2
                        val frames = byteSize / (bps * inCh)
                        if (frames <= 0) return
                        if (ch0.size < frames) {
                            ch0 = FloatArray(frames)
                            ch1 = FloatArray(frames)
                        }
                        if (isFloat) {
                            val fb = raw.asFloatBuffer()
                            for (i in 0 until frames) {
                                if (inCh == 1) {
                                    val v = fb.get(); ch0[i] = v; ch1[i] = v
                                } else if (inCh == 2) {
                                    val a = fb.get(); val b = fb.get()
                                    if (outChannels == 1) ch0[i] = (a + b) * 0.5f else { ch0[i] = a; ch1[i] = b }
                                } else {
                                    var l = 0f; var r = 0f
                                    for (c in 0 until inCh) { val v = fb.get(); if (c % 2 == 0) l += v else r += v }
                                    val lc = (inCh + 1) / 2; val rc = inCh / 2
                                    if (outChannels == 1) ch0[i] = (l + r) / inCh else { ch0[i] = l / lc; ch1[i] = r / rc }
                                }
                            }
                        } else {
                            val sb = raw.asShortBuffer()
                            for (i in 0 until frames) {
                                if (inCh == 1) {
                                    val v = sb.get() / 32768f; ch0[i] = v; ch1[i] = v
                                } else if (inCh == 2) {
                                    val a = sb.get() / 32768f; val b = sb.get() / 32768f
                                    if (outChannels == 1) ch0[i] = (a + b) * 0.5f else { ch0[i] = a; ch1[i] = b }
                                } else {
                                    var l = 0f; var r = 0f
                                    for (c in 0 until inCh) { val v = sb.get() / 32768f; if (c % 2 == 0) l += v else r += v }
                                    val lc = (inCh + 1) / 2; val rc = inCh / 2
                                    if (outChannels == 1) ch0[i] = (l + r) / inCh else { ch0[i] = l / lc; ch1[i] = r / rc }
                                }
                            }
                        }
                        feedDecoded(ch0, ch1, frames, inRate)
                    }

                    if (mime == MediaFormat.MIMETYPE_AUDIO_RAW) {
                        val rawBuf = ByteBuffer.allocate(1 shl 16).order(ByteOrder.nativeOrder())
                        while (!cancelled()) {
                            rawBuf.clear()
                            val n = reader.read(rawBuf)
                            if (n <= 0) break
                            rawBuf.position(0); rawBuf.limit(n)
                            decodePcmBuffer(rawBuf, n, reader.sampleTimeUs)
                            if (!reader.advance()) break
                        }
                    } else {
                        val codec = MediaCodec.createDecoderByType(mime)
                        try {
                            codec.configure(format, null, null, 0)
                            codec.start()
                            val info = MediaCodec.BufferInfo()
                            var exhausted = false
                            var fed = false
                            var idle = 0

                            while (!cancelled()) {
                                var progressed = false
                                if (!fed) {
                                    val slot = codec.dequeueInputBuffer(5_000)
                                    if (slot >= 0) {
                                        progressed = true
                                        if (exhausted) {
                                            codec.queueInputBuffer(slot, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                            fed = true
                                        } else {
                                            val inBuf = codec.getInputBuffer(slot)!!
                                            val n = reader.read(inBuf)
                                            if (n <= 0) {
                                                codec.queueInputBuffer(slot, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                                fed = true
                                            } else {
                                                codec.queueInputBuffer(slot, 0, n, reader.sampleTimeUs, 0)
                                                if (!reader.advance()) exhausted = true
                                            }
                                        }
                                    }
                                }
                                val outSlot = codec.dequeueOutputBuffer(info, 5_000)
                                if (outSlot == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                                    progressed = true
                                    val now = codec.outputFormat
                                    inRate = now.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                                    inCh = now.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                                    isFloat = now.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                                        now.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                                } else if (outSlot >= 0) {
                                    if (info.size > 0) {
                                        progressed = true
                                        val raw = codec.getOutputBuffer(outSlot)!!.order(ByteOrder.nativeOrder())
                                        raw.position(info.offset)
                                        raw.limit(info.offset + info.size)
                                        decodePcmBuffer(raw, info.size, info.presentationTimeUs)
                                    }
                                    codec.releaseOutputBuffer(outSlot, false)
                                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                                }
                                if (progressed) {
                                    idle = 0
                                } else if (++idle > 200) {
                                    if (fed && mediaPos48k > 0L) break
                                    throw DecodeStalled("decoder stalled on $mime (compat=$useCompat, fed=$fed, frames=$mediaPos48k)")
                                }
                            }
                        } finally {
                            runCatching { codec.stop() }
                            codec.release()
                        }
                    }

                    if (cancelled()) return SplitResult(Levels(), outChannels, 0L)
                    if (mediaPos48k == 0L) throw Failed(Problem.NO_SOUND)

                    // Flush remaining latency + partial step so every dry sample has its aligned clean sample.
                    val padTail = late + ((Engine.STEP - (chunkFill % Engine.STEP)) % Engine.STEP)
                    for (i in 0 until padTail) pushFrame48k(0f, 0f, recordDry = false)
                    if (chunkFill > 0) {
                        val rem = (Engine.STEP - (chunkFill % Engine.STEP)) % Engine.STEP
                        for (i in 0 until rem) {
                            inChunk[0][chunkFill] = 0f
                            if (outChannels == 2) inChunk[1][chunkFill] = 0f
                            chunkFill++
                        }
                        flushChunk(chunkFill / Engine.STEP)
                        chunkFill = 0
                    }

                    voiceStream.flush()
                    restStream.flush()
                    progress(1.0)
                    Log.i(SoundJob.TAG, "split ok: mime=$mime compat=$useCompat ch=$outChannels frames=$writtenFrames")
                    return SplitResult(meter.finish(), outChannels, writtenFrames)
                } finally {
                    runCatching { voiceStream.close() }
                    runCatching { restStream.close() }
                }
            }
        } finally {
            Engine.close(firstHandle)
            if (secondHandle != 0L) Engine.close(secondHandle)
        }
    }
}
