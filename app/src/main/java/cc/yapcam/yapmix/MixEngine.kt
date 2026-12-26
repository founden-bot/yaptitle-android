package cc.yapcam.yapmix

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min

/**
 * Adds background music or voiceover to a video completely on-device with lossless video passthrough.
 * Decodes original video audio + music track to stereo 44.1 kHz PCM, applies independent volume sliders,
 * start-offset trimming, optional looping, and smooth fade-in/fade-out ramps, encodes AAC, and muxes
 * untouched compressed video frames + mixed AAC into a clean MP4 across Android API 29-36.
 */
object MixEngine {
    private const val OUT_RATE = 44100
    private const val OUT_CHANNELS = 2
    private const val OUT_BITRATE = 128_000

    private data class PcmData(val samples: ShortArray, val sampleRate: Int, val channels: Int)

    fun render(
        videoFile: File,
        musicFile: File,
        output: File,
        durationSeconds: Double,
        settings: MixSettings,
        onProgress: (Float) -> Unit,
    ) {
        if (!videoFile.exists()) error("Video missing")
        if (!musicFile.exists()) error("Audio track missing")
        if (output.exists()) output.delete()
        onProgress(0.06f)

        val totalSec = max(0.4, durationSeconds)
        val totalFrames = (totalSec * OUT_RATE).toInt().coerceAtLeast(OUT_RATE / 2)

        // 1. Decode original video audio if originalVolume > 0.005
        val origPcm = if (settings.originalVolume > 0.005f) {
            runCatching { decodeAudioToStereo44k(videoFile, totalSec + 0.5) }.getOrNull()
        } else null
        onProgress(0.26f)

        // 2. Decode music track (starting at offset, up to totalSec + offset + 1s)
        val musicPcm = if (settings.musicVolume > 0.005f) {
            decodeAudioToStereo44k(musicFile, max(12.0, settings.startSeconds.toDouble() + totalSec + 1.0))
        } else null
        onProgress(0.48f)

        // 3. Mix stereo 44.1 kHz PCM buffer
        val mixed = ShortArray(totalFrames * OUT_CHANNELS)
        val musicLenFrames = (musicPcm?.samples?.size ?: 0) / OUT_CHANNELS
        val origLenFrames = (origPcm?.samples?.size ?: 0) / OUT_CHANNELS
        val startFrame = (settings.startSeconds * OUT_RATE).toInt().coerceIn(0, max(0, musicLenFrames - 1))

        for (f in 0 until totalFrames) {
            val tSec = f.toDouble() / OUT_RATE.toDouble()
            val fade = MixModel.fadeGain(tSec, totalSec, settings.fadeEdges)

            val mIdx = if (musicLenFrames > 0) {
                val raw = startFrame + f
                if (raw < musicLenFrames) raw
                else if (settings.loopMusic) raw % musicLenFrames
                else -1
            } else -1

            val base = f * OUT_CHANNELS
            for (c in 0 until OUT_CHANNELS) {
                val origS: Short = if (origPcm != null && f < origLenFrames) origPcm.samples[base + c] else 0
                val musS: Short = if (musicPcm != null && mIdx >= 0) musicPcm.samples[mIdx * OUT_CHANNELS + c] else 0
                mixed[base + c] = MixModel.mixSample(origS, musS, settings.originalVolume, settings.musicVolume, fade)
            }
        }
        onProgress(0.62f)

        // 4. Encode mixed PCM to AAC temp file, then mux lossless video + new AAC audio
        val aacTemp = File(output.parentFile, "mixed_audio_tmp.m4a")
        aacTemp.delete()
        try {
            encodePcmToAac(mixed, aacTemp) { p -> onProgress(0.62f + p * 0.24f) }
            muxVideoAndAudio(videoFile, aacTemp, output, (totalSec * 1_000_000.0).toLong())
            onProgress(1.0f)
        } finally {
            aacTemp.delete()
        }
    }

    private fun decodeAudioToStereo44k(file: File, maxSeconds: Double): PcmData? {
        val extractor = MediaExtractor()
        extractor.setDataSource(file.absolutePath)
        var trackIndex = -1
        var format: MediaFormat? = null
        for (i in 0 until extractor.trackCount) {
            val f = extractor.getTrackFormat(i)
            val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith("audio/")) {
                trackIndex = i
                format = f
                break
            }
        }
        if (trackIndex < 0 || format == null) {
            extractor.release()
            return null
        }

        extractor.selectTrack(trackIndex)
        val mime = format.getString(MediaFormat.KEY_MIME)!!
        val srcRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        val srcChannels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        val codec = MediaCodec.createDecoderByType(mime)
        codec.configure(format, null, null, 0)
        codec.start()

        val maxOutSamples = ((maxSeconds * srcRate).toInt() + srcRate) * srcChannels
        val rawShorts = ArrayList<Short>(min(maxOutSamples, 44100 * 2 * 15))
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var outputDone = false
        var actualRate = srcRate
        var actualChannels = srcChannels

        try {
            while (!outputDone && rawShorts.size < maxOutSamples) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        val buf = codec.getInputBuffer(inIdx)!!
                        val read = extractor.readSampleData(buf, 0)
                        if (read < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, read, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val outIdx = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    outIdx >= 0 -> {
                        if (info.size > 0) {
                            val outBuf = codec.getOutputBuffer(outIdx)!!
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            val sb = outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                            val chunk = ShortArray(sb.remaining())
                            sb.get(chunk)
                            for (s in chunk) {
                                if (rawShorts.size < maxOutSamples) rawShorts.add(s) else break
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true
                    }
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val of = codec.outputFormat
                        if (of.containsKey(MediaFormat.KEY_SAMPLE_RATE)) actualRate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        if (of.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) actualChannels = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    }
                }
            }
        } finally {
            runCatching { codec.stop() }
            runCatching { codec.release() }
            runCatching { extractor.release() }
        }

        val srcFrames = rawShorts.size / max(1, actualChannels)
        if (srcFrames <= 0) return null

        // Convert to stereo 44.1 kHz via linear interpolation
        val dstFrames = ((srcFrames.toLong() * OUT_RATE) / max(1, actualRate)).toInt().coerceAtLeast(1)
        val out = ShortArray(dstFrames * OUT_CHANNELS)
        val ratio = actualRate.toDouble() / OUT_RATE.toDouble()
        for (i in 0 until dstFrames) {
            val srcPos = i * ratio
            val idx0 = srcPos.toInt().coerceIn(0, srcFrames - 1)
            val idx1 = min(idx0 + 1, srcFrames - 1)
            val frac = (srcPos - idx0).toFloat()
            val base0 = idx0 * actualChannels
            val base1 = idx1 * actualChannels
            val l0 = rawShorts[base0].toFloat()
            val l1 = rawShorts[base1].toFloat()
            val r0 = rawShorts[base0 + min(1, actualChannels - 1)].toFloat()
            val r1 = rawShorts[base1 + min(1, actualChannels - 1)].toFloat()
            out[i * 2] = (l0 + (l1 - l0) * frac).toInt().coerceIn(-32767, 32767).toShort()
            out[i * 2 + 1] = (r0 + (r1 - r0) * frac).toInt().coerceIn(-32767, 32767).toShort()
        }
        return PcmData(out, OUT_RATE, OUT_CHANNELS)
    }

    private fun encodePcmToAac(pcm: ShortArray, outFile: File, onProgress: (Float) -> Unit) {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, OUT_RATE, OUT_CHANNELS).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, OUT_BITRATE)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
        }
        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        encoder.start()

        val muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var trackIndex = -1
        var muxerStarted = false
        val info = MediaCodec.BufferInfo()
        val totalShorts = pcm.size
        var offset = 0
        var inputDone = false
        var outputDone = false

        try {
            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = encoder.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        val buf = encoder.getInputBuffer(inIdx)!!
                        buf.clear()
                        val remaining = totalShorts - offset
                        if (remaining <= 0) {
                            encoder.queueInputBuffer(inIdx, 0, 0, (offset.toLong() / OUT_CHANNELS) * 1_000_000L / OUT_RATE, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            val maxShorts = min(remaining, buf.capacity() / 2)
                            val bb = ByteBuffer.allocate(maxShorts * 2).order(ByteOrder.LITTLE_ENDIAN)
                            for (i in 0 until maxShorts) bb.putShort(pcm[offset + i])
                            buf.put(bb.array())
                            val ptsUs = (offset.toLong() / OUT_CHANNELS) * 1_000_000L / OUT_RATE
                            encoder.queueInputBuffer(inIdx, 0, maxShorts * 2, ptsUs, 0)
                            offset += maxShorts
                            onProgress((offset.toFloat() / max(1, totalShorts)).coerceIn(0f, 1f))
                        }
                    }
                }
                val outIdx = encoder.dequeueOutputBuffer(info, 10_000)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        trackIndex = muxer.addTrack(encoder.outputFormat)
                        muxer.start()
                        muxerStarted = true
                    }
                    outIdx >= 0 -> {
                        val outBuf = encoder.getOutputBuffer(outIdx)!!
                        if ((info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && info.size > 0 && muxerStarted) {
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            muxer.writeSampleData(trackIndex, outBuf, info)
                        }
                        encoder.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true
                    }
                }
            }
        } finally {
            runCatching { encoder.stop() }
            runCatching { encoder.release() }
            if (muxerStarted) runCatching { muxer.stop() }
            runCatching { muxer.release() }
        }
    }

    private fun muxVideoAndAudio(videoFile: File, audioFile: File, output: File, maxDurUs: Long) {
        val vExt = MediaExtractor().apply { setDataSource(videoFile.absolutePath) }
        val aExt = MediaExtractor().apply { setDataSource(audioFile.absolutePath) }
        val muxer = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var started = false
        try {
            var vTrackIn = -1
            var vFormat: MediaFormat? = null
            for (i in 0 until vExt.trackCount) {
                val f = vExt.getTrackFormat(i)
                if ((f.getString(MediaFormat.KEY_MIME) ?: "").startsWith("video/")) {
                    vTrackIn = i; vFormat = f; break
                }
            }
            if (vTrackIn < 0 || vFormat == null) error("No video track")
            if (vFormat.containsKey(MediaFormat.KEY_ROTATION)) {
                muxer.setOrientationHint(vFormat.getInteger(MediaFormat.KEY_ROTATION))
            }

            var aTrackIn = -1
            var aFormat: MediaFormat? = null
            for (i in 0 until aExt.trackCount) {
                val f = aExt.getTrackFormat(i)
                if ((f.getString(MediaFormat.KEY_MIME) ?: "").startsWith("audio/")) {
                    aTrackIn = i; aFormat = f; break
                }
            }

            vExt.selectTrack(vTrackIn)
            val vTrackOut = muxer.addTrack(vFormat)
            val aTrackOut = if (aTrackIn >= 0 && aFormat != null) {
                aExt.selectTrack(aTrackIn)
                muxer.addTrack(aFormat)
            } else -1

            muxer.start()
            started = true

            val buf = ByteBuffer.allocate(512 * 1024)
            val info = MediaCodec.BufferInfo()

            // Copy video samples losslessly
            while (true) {
                val sz = vExt.readSampleData(buf, 0)
                if (sz < 0) break
                info.offset = 0
                info.size = sz
                info.presentationTimeUs = vExt.sampleTime
                info.flags = if ((vExt.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                muxer.writeSampleData(vTrackOut, buf, info)
                vExt.advance()
            }

            // Copy mixed AAC audio samples up to video duration
            if (aTrackOut >= 0) {
                while (true) {
                    val sz = aExt.readSampleData(buf, 0)
                    if (sz < 0) break
                    val pts = aExt.sampleTime
                    if (pts > maxDurUs + 50_000L) break
                    info.offset = 0
                    info.size = sz
                    info.presentationTimeUs = pts
                    info.flags = 0
                    muxer.writeSampleData(aTrackOut, buf, info)
                    aExt.advance()
                }
            }
        } finally {
            if (started) runCatching { muxer.stop() }
            runCatching { muxer.release() }
            runCatching { vExt.release() }
            runCatching { aExt.release() }
        }
    }
}
