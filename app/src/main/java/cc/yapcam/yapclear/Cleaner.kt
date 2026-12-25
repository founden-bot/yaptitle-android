package cc.yapcam.yapclear

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaFormat
import android.net.Uri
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

    private const val CHUNK_STEPS = 16
    private const val CHUNK_FRAMES = Engine.STEP * CHUNK_STEPS // 7680 samples = 160 ms

    fun hasAudio(file: File): Boolean = runCatching {
        open(file) { audioTrack(it) != null }
    }.getOrDefault(false)

    fun audioTrack(extractor: MediaExtractorCompat): Int? =
        (0 until extractor.trackCount).firstOrNull { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }

    fun videoTrack(extractor: MediaExtractorCompat): Int? =
        (0 until extractor.trackCount).firstOrNull { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }

    inline fun <T> open(file: File, block: (MediaExtractorCompat) -> T): T =
        MediaExtractorCompat(DefaultExtractorsFactory(), FileDataSource.Factory()).run {
            try { setDataSource(Uri.fromFile(file), 0); block(this) } finally { release() }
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
        Engine.load()
        val model = Engine.modelBytes(context)
        val firstHandle = Engine.open(model, model.capacity())
        if (firstHandle == 0L) throw Failed(Problem.ENGINE)
        var secondHandle = 0L
        try {
            val late = Engine.late(firstHandle)
            if (late < 0) throw Failed(Problem.ENGINE)
            return open(source) { extractor ->
                val track = audioTrack(extractor) ?: throw Failed(Problem.NO_SOUND)
                extractor.selectTrack(track)
                val format = extractor.getTrackFormat(track)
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
                    var isFloat = false
                    var mediaPos48k = 0L // output timeline position at 48 kHz (before latency)

                    // Per-channel direct buffers for JNI (CHUNK_FRAMES floats each)
                    val jniBufs = Array(outChannels) { ByteBuffer.allocateDirect(CHUNK_FRAMES * 4).order(ByteOrder.nativeOrder()) }
                    val jniFloats = Array(outChannels) { jniBufs[it].asFloatBuffer() }
                    val inChunk = Array(outChannels) { FloatArray(CHUNK_FRAMES) }
                    var chunkFill = 0

                    // Delay ring holding dry samples waiting for `late` samples of engine output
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

                    // Linear resampler state from `inRate` -> 48000 Hz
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

                    if (mime == MediaFormat.MIMETYPE_AUDIO_RAW) {
                        val rawBuf = ByteBuffer.allocate(1 shl 16).order(ByteOrder.nativeOrder())
                        val isFloatRaw = format.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                            format.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                        var ch0 = FloatArray(0)
                        var ch1 = FloatArray(0)
                        while (!cancelled()) {
                            rawBuf.clear()
                            val n = extractor.readSampleData(rawBuf, 0)
                            if (n <= 0) break
                            val ptsFrame48k = (extractor.sampleTime.coerceAtLeast(0L) * Engine.RATE) / 1_000_000L
                            val gap = ptsFrame48k - mediaPos48k
                            if (gap > Engine.STEP && gap < Engine.RATE.toLong() * 3600L) {
                                pushSilence48k(gap)
                                mediaPos48k += gap
                            }
                            rawBuf.position(0); rawBuf.limit(n)
                            val bps = if (isFloatRaw) 4 else 2
                            val frames = n / (bps * inCh)
                            if (ch0.size < frames) { ch0 = FloatArray(frames); ch1 = FloatArray(frames) }
                            if (isFloatRaw) {
                                val fb = rawBuf.asFloatBuffer()
                                for (i in 0 until frames) {
                                    if (inCh == 1) { val v = fb.get(); ch0[i] = v; ch1[i] = v }
                                    else { val a = fb.get(); val b = fb.get(); repeat(inCh - 2) { fb.get() }; if (outChannels == 1) ch0[i] = (a + b) * 0.5f else { ch0[i] = a; ch1[i] = b } }
                                }
                            } else {
                                val sb = rawBuf.asShortBuffer()
                                for (i in 0 until frames) {
                                    if (inCh == 1) { val v = sb.get() / 32768f; ch0[i] = v; ch1[i] = v }
                                    else { val a = sb.get() / 32768f; val b = sb.get() / 32768f; repeat(inCh - 2) { sb.get() }; if (outChannels == 1) ch0[i] = (a + b) * 0.5f else { ch0[i] = a; ch1[i] = b } }
                                }
                            }
                            feedDecoded(ch0, ch1, frames, inRate)
                            if (!extractor.advance()) break
                        }
                    } else {
                        val codec = MediaCodec.createDecoderByType(mime)
                        try {
                            codec.configure(format, null, null, 0)
                            codec.start()

                            val info = MediaCodec.BufferInfo()
                            var exhausted = false
                            var fed = false
                            var eosIdle = 0
                            var ch0 = FloatArray(0)
                            var ch1 = FloatArray(0)

                            while (!cancelled()) {
                                if (!fed) {
                                    val slot = codec.dequeueInputBuffer(5_000)
                                    if (slot >= 0) {
                                        if (exhausted) {
                                            codec.queueInputBuffer(slot, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                            fed = true
                                        } else {
                                            val n = extractor.readSampleData(codec.getInputBuffer(slot)!!, 0)
                                            if (n <= 0) {
                                                codec.queueInputBuffer(slot, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                                fed = true
                                            } else {
                                                codec.queueInputBuffer(slot, 0, n, extractor.sampleTime, 0)
                                                if (!extractor.advance()) exhausted = true
                                            }
                                        }
                                    }
                                }
                                val slot = codec.dequeueOutputBuffer(info, 5_000)
                                if (slot == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                                    val now = codec.outputFormat
                                    inRate = now.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                                    inCh = now.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                                    isFloat = now.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                                        now.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                                    continue
                                }
                                if (slot < 0) {
                                    if (fed && ++eosIdle > 100) break
                                    continue
                                }
                                if (info.size > 0) {
                                    eosIdle = 0
                                    // Align leading offset or audio gaps (> 10 ms) with silence so audio matches video timestamps.
                                    val ptsFrame48k = (info.presentationTimeUs.coerceAtLeast(0L) * Engine.RATE) / 1_000_000L
                                    val gap = ptsFrame48k - mediaPos48k
                                    if (gap > Engine.STEP && gap < Engine.RATE.toLong() * 3600L) {
                                        pushSilence48k(gap)
                                        mediaPos48k += gap
                                    }
                                    val raw = codec.getOutputBuffer(slot)!!.order(ByteOrder.nativeOrder())
                                    raw.position(info.offset)
                                    raw.limit(info.offset + info.size)
                                    val bps = if (isFloat) 4 else 2
                                    val frames = info.size / (bps * inCh)
                                    if (ch0.size < frames) {
                                        ch0 = FloatArray(frames)
                                        ch1 = FloatArray(frames)
                                    }
                                    if (isFloat) {
                                        val fb = raw.asFloatBuffer()
                                        for (i in 0 until frames) {
                                            if (inCh == 1) {
                                                val v = fb.get()
                                                ch0[i] = v; ch1[i] = v
                                            } else if (inCh == 2) {
                                                val a = fb.get(); val b = fb.get()
                                                if (outChannels == 1) ch0[i] = (a + b) * 0.5f else { ch0[i] = a; ch1[i] = b }
                                            } else {
                                                var l = 0f; var r = 0f
                                                for (c in 0 until inCh) {
                                                    val v = fb.get()
                                                    if (c % 2 == 0) l += v else r += v
                                                }
                                                val lc = (inCh + 1) / 2
                                                val rc = inCh / 2
                                                if (outChannels == 1) ch0[i] = (l + r) / inCh else { ch0[i] = l / lc; ch1[i] = r / rc }
                                            }
                                        }
                                    } else {
                                        val sb = raw.asShortBuffer()
                                        for (i in 0 until frames) {
                                            if (inCh == 1) {
                                                val v = sb.get() / 32768f
                                                ch0[i] = v; ch1[i] = v
                                            } else if (inCh == 2) {
                                                val a = sb.get() / 32768f; val b = sb.get() / 32768f
                                                if (outChannels == 1) ch0[i] = (a + b) * 0.5f else { ch0[i] = a; ch1[i] = b }
                                            } else {
                                                var l = 0f; var r = 0f
                                                for (c in 0 until inCh) {
                                                    val v = sb.get() / 32768f
                                                    if (c % 2 == 0) l += v else r += v
                                                }
                                                val lc = (inCh + 1) / 2
                                                val rc = inCh / 2
                                                if (outChannels == 1) ch0[i] = (l + r) / inCh else { ch0[i] = l / lc; ch1[i] = r / rc }
                                            }
                                        }
                                    }
                                    feedDecoded(ch0, ch1, frames, inRate)
                                } else if (fed && ++eosIdle > 100) {
                                    codec.releaseOutputBuffer(slot, false)
                                    break
                                }
                                codec.releaseOutputBuffer(slot, false)
                                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                            }
                        } finally {
                            runCatching { codec.stop() }
                            codec.release()
                        }
                    }

                    if (cancelled()) return@open SplitResult(Levels(), outChannels, 0L)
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
                    SplitResult(meter.finish(), outChannels, writtenFrames)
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
