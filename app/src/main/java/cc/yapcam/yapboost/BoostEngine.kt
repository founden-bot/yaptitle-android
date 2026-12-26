package cc.yapcam.yapboost

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Pure on-device Android audio analyzer & lossless-video-passthrough volume booster.
 * Uses platform MediaExtractor + MediaCodec + MediaMuxer for fast, reliable execution on API 29-36.
 */
object BoostEngine {
    suspend fun analyze(file: File, barCount: Int = 48): AudioAnalysis = withContext(Dispatchers.Default) {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        try {
            extractor.setDataSource(file.absolutePath)
            var audioIdx = -1
            var audioFmt: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioIdx = i
                    audioFmt = fmt
                    break
                }
            }
            if (audioIdx < 0 || audioFmt == null) return@withContext AudioAnalysis.EMPTY

            extractor.selectTrack(audioIdx)
            val mime = audioFmt.getString(MediaFormat.KEY_MIME)!!
            var channels = if (audioFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                max(1, audioFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT))
            } else 1

            decoder = MediaCodec.createDecoderByType(mime)
            decoder.configure(audioFmt, null, null, 0)
            decoder.start()

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var eosTries = 0

            val envelopes = ArrayList<Float>(4096)
            var sumSq = 0.0
            var totalSamples = 0L
            var peak = 0f

            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = decoder.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        val buf = decoder.getInputBuffer(inIdx)!!
                        val sz = extractor.readSampleData(buf, 0)
                        if (sz < 0) {
                            decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(inIdx, 0, sz, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val outIdx = decoder.dequeueOutputBuffer(info, 10_000)
                when {
                    outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        if (inputDone && ++eosTries > 150) outputDone = true
                    }
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        eosTries = 0
                        val of = decoder.outputFormat
                        if (of.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            channels = max(1, of.getInteger(MediaFormat.KEY_CHANNEL_COUNT))
                        }
                    }
                    outIdx >= 0 -> {
                        eosTries = 0
                        val buf = decoder.getOutputBuffer(outIdx)
                        if (buf != null && info.size > 0) {
                            buf.position(info.offset)
                            buf.limit(info.offset + info.size)
                            val shorts = buf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                            val n = shorts.remaining()
                            var localSq = 0.0
                            var localPeak = 0f
                            for (i in 0 until n) {
                                val v = shorts.get(i) / 32768.0f
                                val a = abs(v)
                                if (a > peak) peak = a
                                if (a > localPeak) localPeak = a
                                sumSq += (v * v).toDouble()
                                localSq += (v * v).toDouble()
                                totalSamples++
                            }
                            if (n > 0) {
                                val localRms = sqrt(localSq / n).toFloat()
                                envelopes.add(min(1f, max(0.06f, localRms * 1.8f + localPeak * 0.35f)))
                            }
                        }
                        decoder.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true
                    }
                }
            }

            if (totalSamples == 0L || envelopes.isEmpty()) return@withContext AudioAnalysis.EMPTY

            val rms = sqrt(sumSq / totalSamples.toDouble())
            val rmsDB = if (rms > 1e-6) (20.0 * log10(rms)).coerceIn(-60.0, 0.0) else -60.0
            val peakDB = if (peak > 1e-6f) (20.0 * log10(peak.toDouble())).coerceIn(-60.0, 0.0) else -60.0

            val bars = FloatArray(barCount)
            for (i in 0 until barCount) {
                val start = (i * envelopes.size) / barCount
                val end = max(start + 1, ((i + 1) * envelopes.size) / barCount)
                var maxVal = 0.06f
                for (j in start until min(end, envelopes.size)) {
                    if (envelopes[j] > maxVal) maxVal = envelopes[j]
                }
                bars[i] = maxVal
            }

            val autoGain = BoostModel.recommendedAutoGain(rmsDB)
            android.util.Log.i("Yapboost", "Analyzed audio: rms=${BoostModel.formatDB(rmsDB)}, peak=${BoostModel.formatDB(peakDB)}, auto=${autoGain}dB")
            AudioAnalysis(bars = bars, rmsDB = rmsDB, peakDB = peakDB, autoGainDB = autoGain)
        } catch (t: Throwable) {
            android.util.Log.e("Yapboost", "Analyze failed, using fallback", t)
            AudioAnalysis.EMPTY
        } finally {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { extractor.release() }
        }
    }

    /**
     * Exports MP4 with untouched compressed video passthrough and DSP-processed stereo AAC audio.
     */
    suspend fun export(
        source: File,
        destination: File,
        settings: BoostSettings,
        onProgress: (Double) -> Unit,
    ): Long = withContext(Dispatchers.Default) {
        if (destination.exists()) destination.delete()

        val videoExtractor = MediaExtractor()
        val audioExtractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null

        try {
            videoExtractor.setDataSource(source.absolutePath)
            audioExtractor.setDataSource(source.absolutePath)

            var videoTrackIndex = -1
            var videoFormat: MediaFormat? = null
            var audioTrackIndex = -1
            var audioFormat: MediaFormat? = null
            var rotation = 0

            for (i in 0 until videoExtractor.trackCount) {
                val fmt = videoExtractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("video/") && videoTrackIndex < 0) {
                    videoTrackIndex = i
                    videoFormat = fmt
                    if (fmt.containsKey(MediaFormat.KEY_ROTATION)) {
                        rotation = fmt.getInteger(MediaFormat.KEY_ROTATION)
                    }
                } else if (mime.startsWith("audio/") && audioTrackIndex < 0) {
                    audioTrackIndex = i
                    audioFormat = fmt
                }
            }
            require(videoTrackIndex >= 0 && videoFormat != null) { "No video track" }

            // Decode & DSP-process audio into AAC packets in memory (cleanly decouples muxer track setup)
            var outAudioFormat: MediaFormat? = null
            val aacPackets = ArrayList<Pair<ByteArray, MediaCodec.BufferInfo>>()

            if (audioTrackIndex >= 0 && audioFormat != null) {
                audioExtractor.selectTrack(audioTrackIndex)
                val inMime = audioFormat.getString(MediaFormat.KEY_MIME)!!
                var sampleRate = if (audioFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                    audioFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                } else 44100
                var channels = if (audioFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                    max(1, audioFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT))
                } else 1

                // 1. Decode PCM shorts
                decoder = MediaCodec.createDecoderByType(inMime)
                decoder.configure(audioFormat, null, null, 0)
                decoder.start()

                val pcmChunks = ArrayList<ShortArray>()
                var totalShorts = 0
                val decInfo = MediaCodec.BufferInfo()
                var decInDone = false
                var decOutDone = false
                var decEosTries = 0

                while (!decOutDone) {
                    if (!decInDone) {
                        val inIdx = decoder.dequeueInputBuffer(10_000)
                        if (inIdx >= 0) {
                            val buf = decoder.getInputBuffer(inIdx)!!
                            val sz = audioExtractor.readSampleData(buf, 0)
                            if (sz < 0) {
                                decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                decInDone = true
                            } else {
                                decoder.queueInputBuffer(inIdx, 0, sz, audioExtractor.sampleTime, 0)
                                audioExtractor.advance()
                            }
                        }
                    }
                    val outIdx = decoder.dequeueOutputBuffer(decInfo, 10_000)
                    when {
                        outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (decInDone && ++decEosTries > 150) decOutDone = true
                        }
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            decEosTries = 0
                            val of = decoder.outputFormat
                            if (of.containsKey(MediaFormat.KEY_SAMPLE_RATE)) sampleRate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            if (of.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) channels = max(1, of.getInteger(MediaFormat.KEY_CHANNEL_COUNT))
                        }
                        outIdx >= 0 -> {
                            decEosTries = 0
                            val buf = decoder.getOutputBuffer(outIdx)
                            if (buf != null && decInfo.size > 0) {
                                buf.position(decInfo.offset)
                                buf.limit(decInfo.offset + decInfo.size)
                                val sb = buf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                                val arr = ShortArray(sb.remaining())
                                sb.get(arr)
                                pcmChunks.add(arr)
                                totalShorts += arr.size
                            }
                            decoder.releaseOutputBuffer(outIdx, false)
                            if ((decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) decOutDone = true
                        }
                    }
                }
                decoder.stop()
                decoder.release()
                decoder = null
                onProgress(0.35)

                // 2. Apply DSP gain + optional Voice Clarity + Soft Limiter in-place
                val gain = settings.linearGain.toFloat()
                val limiterOn = settings.limiterOn
                val voiceClarity = settings.voiceClarity
                val muted = settings.muted
                val hpAlpha = 0.985f
                val presAlpha = 0.72f
                val hpPrevX = FloatArray(channels)
                val hpPrevY = FloatArray(channels)
                val lpState = FloatArray(channels)

                val pcmBytes = ByteArray(totalShorts * 2)
                var outPos = 0
                for (chunk in pcmChunks) {
                    for (i in chunk.indices) {
                        val sOut: Short = if (muted) {
                            0
                        } else {
                            val ch = i % channels
                            var x = chunk[i] / 32768.0f
                            if (voiceClarity) {
                                val hp = hpAlpha * (hpPrevY[ch] + x - hpPrevX[ch])
                                hpPrevX[ch] = x
                                hpPrevY[ch] = hp
                                lpState[ch] = presAlpha * lpState[ch] + (1f - presAlpha) * hp
                                val hi = hp - lpState[ch]
                                x = hp + hi * 0.42f
                            }
                            var y = x * gain
                            y = if (limiterOn) BoostModel.softLimit(y) else y.coerceIn(-1f, 1f)
                            (y * 32767.0f).roundToInt().coerceIn(-32768, 32767).toShort()
                        }
                        val v = sOut.toInt()
                        pcmBytes[outPos++] = (v and 0xFF).toByte()
                        pcmBytes[outPos++] = ((v ushr 8) and 0xFF).toByte()
                    }
                }
                onProgress(0.55)

                // 3. Encode processed PCM to AAC
                val encFmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, channels).apply {
                    setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                    setInteger(MediaFormat.KEY_BIT_RATE, 192_000)
                    setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
                }
                encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
                encoder.configure(encFmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                encoder.start()

                val bytesPerFrame = channels * 2
                var readOffset = 0
                var encInDone = false
                var encOutDone = false
                var encEosTries = 0
                val encInfo = MediaCodec.BufferInfo()

                while (!encOutDone) {
                    if (!encInDone) {
                        val inIdx = encoder.dequeueInputBuffer(10_000)
                        if (inIdx >= 0) {
                            val buf = encoder.getInputBuffer(inIdx)!!
                            buf.clear()
                            val remaining = pcmBytes.size - readOffset
                            if (remaining <= 0) {
                                val ptsUs = (readOffset.toLong() / bytesPerFrame) * 1_000_000L / sampleRate
                                encoder.queueInputBuffer(inIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                encInDone = true
                            } else {
                                val toCopy = min(remaining, buf.remaining())
                                val aligned = toCopy - (toCopy % bytesPerFrame)
                                val send = if (aligned > 0) aligned else remaining
                                val ptsUs = (readOffset.toLong() / bytesPerFrame) * 1_000_000L / sampleRate
                                buf.put(pcmBytes, readOffset, send)
                                readOffset += send
                                encoder.queueInputBuffer(inIdx, 0, send, ptsUs, 0)
                            }
                        }
                    }
                    val outIdx = encoder.dequeueOutputBuffer(encInfo, 10_000)
                    when {
                        outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (encInDone && ++encEosTries > 150) encOutDone = true
                        }
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            encEosTries = 0
                            outAudioFormat = encoder.outputFormat
                        }
                        outIdx >= 0 -> {
                            encEosTries = 0
                            val buf = encoder.getOutputBuffer(outIdx)
                            if (buf != null && encInfo.size > 0 && (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                                buf.position(encInfo.offset)
                                buf.limit(encInfo.offset + encInfo.size)
                                val packet = ByteArray(encInfo.size)
                                buf.get(packet)
                                val copyInfo = MediaCodec.BufferInfo().apply {
                                    set(0, packet.size, encInfo.presentationTimeUs, encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM.inv())
                                }
                                aacPackets.add(packet to copyInfo)
                            }
                            encoder.releaseOutputBuffer(outIdx, false)
                            if ((encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) encOutDone = true
                        }
                    }
                }
                encoder.stop()
                encoder.release()
                encoder = null
                onProgress(0.80)
            }

            // 4. Mux untouched video track + boosted AAC track into destination MP4
            muxer = MediaMuxer(destination.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            if (rotation != 0) muxer.setOrientationHint(rotation)
            val muxVideoTrack = muxer.addTrack(videoFormat)
            val muxAudioTrack = if (outAudioFormat != null && aacPackets.isNotEmpty()) {
                muxer.addTrack(outAudioFormat)
            } else -1
            muxer.start()

            videoExtractor.selectTrack(videoTrackIndex)
            val maxBuf = if (videoFormat.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                max(512 * 1024, videoFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
            } else 1024 * 1024
            val vBuf = ByteBuffer.allocateDirect(maxBuf)
            val vInfo = MediaCodec.BufferInfo()
            while (true) {
                vBuf.clear()
                val sz = videoExtractor.readSampleData(vBuf, 0)
                if (sz < 0) break
                vInfo.offset = 0
                vInfo.size = sz
                vInfo.presentationTimeUs = videoExtractor.sampleTime
                vInfo.flags = videoExtractor.sampleFlags
                muxer.writeSampleData(muxVideoTrack, vBuf, vInfo)
                videoExtractor.advance()
            }

            if (muxAudioTrack >= 0) {
                for ((packet, info) in aacPackets) {
                    muxer.writeSampleData(muxAudioTrack, ByteBuffer.wrap(packet), info)
                }
            }

            muxer.stop()
            muxer.release()
            muxer = null
            onProgress(1.0)
            android.util.Log.i("Yapboost", "Exported boosted MP4: ${destination.length()} bytes (${aacPackets.size} AAC frames)")
            destination.length()
        } finally {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { videoExtractor.release() }
            runCatching { audioExtractor.release() }
        }
    }
}
