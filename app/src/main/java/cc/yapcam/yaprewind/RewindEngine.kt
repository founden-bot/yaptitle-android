package cc.yapcam.yaprewind

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min

/**
 * Reverses video frames and audio locally on device using MediaMetadataRetriever + MediaCodec + MediaMuxer.
 * Uses MediaCodec's input Surface with standard Canvas drawing so it runs reliably across API 29-36 devices
 * and emulators without hardware-only OpenGL dependencies.
 */
object RewindEngine {

    private data class DecodedAudio(
        val pcm: ShortArray,
        val sampleRate: Int,
        val channels: Int,
    )

    fun extractFilmstrip(source: File, durationSeconds: Double, count: Int = 8): List<Bitmap> {
        val out = ArrayList<Bitmap>(count)
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(source.absolutePath)
            val span = max(0.2, durationSeconds)
            for (i in 0 until count) {
                val tUs = ((span * i / max(1, count - 1)) * 1_000_000.0).toLong()
                val frame = retriever.getFrameAtTime(tUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                if (frame != null) {
                    val scaled = Bitmap.createScaledBitmap(frame, 120, 120, true)
                    if (scaled !== frame) frame.recycle()
                    out.add(scaled)
                }
            }
        } catch (_: Throwable) {
            // Keep partial filmstrip if any frame fails
        } finally {
            runCatching { retriever.release() }
        }
        return out
    }

    fun render(
        source: File,
        output: File,
        sourceSeconds: Double,
        sourceWidth: Int,
        sourceHeight: Int,
        settings: RewindSettings,
        onProgress: (Float) -> Unit,
    ) {
        if (output.exists()) output.delete()
        onProgress(0.05f)

        // Choose safe, even-16-aligned dimensions capped at 720p long side for reliable fast encoding on all devices
        val maxSide = 720
        val scale = min(1.0, maxSide.toDouble() / max(1, max(sourceWidth, sourceHeight)))
        val outW = max(160, ((sourceWidth * scale).toInt() / 16) * 16)
        val outH = max(160, ((sourceHeight * scale).toInt() / 16) * 16)

        val clipDur = RewindModel.clipDuration(sourceSeconds, settings)
        val fps = if (clipDur > 8.0) 15 else 20
        val frameDurationUs = 1_000_000L / fps
        val timestampsUs = RewindModel.frameTimestampsUs(sourceSeconds, settings, fps)
        if (timestampsUs.isEmpty()) error("No frames to reverse")

        // Prepare optional audio
        val decodedAudio: DecodedAudio? = if (settings.audio != RewindAudioMode.MUTE) {
            runCatching { decodeTrimmedAudio(source, sourceSeconds, settings) }.getOrNull()
        } else null
        val transformedPcm: ShortArray? = decodedAudio?.let {
            val out = RewindModel.transformPcm(it.pcm, it.channels, settings.direction, settings.audio, settings.speed)
            if (out.isEmpty()) null else out
        }

        // Encode reversed video to temp track or directly with audio into MediaMuxer
        val videoTemp = File(output.parentFile, "video_only_tmp.mp4")
        val audioTemp = File(output.parentFile, "audio_only_tmp.mp4")
        videoTemp.delete()
        audioTemp.delete()

        try {
            encodeVideoTrack(source, videoTemp, outW, outH, fps, frameDurationUs, timestampsUs) { p ->
                val scaledP = if (transformedPcm != null) 0.08f + p * 0.72f else 0.08f + p * 0.88f
                onProgress(scaledP)
            }

            if (transformedPcm != null && decodedAudio != null) {
                val audioOk = runCatching {
                    encodeAudioTrack(transformedPcm, decodedAudio.sampleRate, decodedAudio.channels, audioTemp)
                }.isSuccess && audioTemp.exists() && audioTemp.length() > 0L

                if (audioOk) {
                    onProgress(0.90f)
                    muxTracks(videoTemp, audioTemp, output)
                } else {
                    videoTemp.copyTo(output, overwrite = true)
                }
            } else {
                videoTemp.copyTo(output, overwrite = true)
            }

            if (!output.exists() || output.length() == 0L) error("Reversed video output is empty")
            onProgress(1.0f)
        } finally {
            videoTemp.delete()
            audioTemp.delete()
        }
    }

    private fun encodeVideoTrack(
        source: File,
        videoOut: File,
        width: Int,
        height: Int,
        fps: Int,
        frameDurationUs: Long,
        timestampsUs: List<Long>,
        onProgress: (Float) -> Unit,
    ) {
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, max(1_200_000, width * height * 4))
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }

        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        val retriever = MediaMetadataRetriever()
        var muxer: MediaMuxer? = null
        var inputSurface: android.view.Surface? = null

        try {
            retriever.setDataSource(source.absolutePath)
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            inputSurface = encoder.createInputSurface()
            encoder.start()

            muxer = MediaMuxer(videoOut.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var trackIndex = -1
            var muxerStarted = false
            var encodedFrames = 0L
            val info = MediaCodec.BufferInfo()
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            val destRect = Rect(0, 0, width, height)

            fun drain(endOfStream: Boolean) {
                if (endOfStream) encoder.signalEndOfInputStream()
                while (true) {
                    val outIdx = encoder.dequeueOutputBuffer(info, if (endOfStream) 10_000L else 2_000L)
                    when {
                        outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (!endOfStream) break
                        }
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            if (!muxerStarted) {
                                trackIndex = muxer!!.addTrack(encoder.outputFormat)
                                muxer!!.start()
                                muxerStarted = true
                            }
                        }
                        outIdx >= 0 -> {
                            val buf = encoder.getOutputBuffer(outIdx)
                            if (buf != null && info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && muxerStarted) {
                                buf.position(info.offset)
                                buf.limit(info.offset + info.size)
                                val fixedInfo = MediaCodec.BufferInfo().apply {
                                    offset = info.offset
                                    size = info.size
                                    flags = info.flags
                                    presentationTimeUs = encodedFrames * frameDurationUs
                                }
                                muxer!!.writeSampleData(trackIndex, buf, fixedInfo)
                                encodedFrames++
                            }
                            encoder.releaseOutputBuffer(outIdx, false)
                            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                        }
                    }
                }
            }

            var lastGood: Bitmap? = null
            val total = timestampsUs.size
            for ((index, tUs) in timestampsUs.withIndex()) {
                val frame = retriever.getFrameAtTime(tUs, MediaMetadataRetriever.OPTION_CLOSEST)
                    ?: retriever.getFrameAtTime(tUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: lastGood
                if (frame != null && frame !== lastGood) {
                    lastGood?.recycle()
                    lastGood = frame
                }

                val canvas = inputSurface.lockCanvas(null)
                try {
                    canvas.drawColor(Color.BLACK)
                    lastGood?.let { bmp ->
                        val srcAspect = bmp.width.toFloat() / max(1, bmp.height)
                        val dstAspect = width.toFloat() / max(1, height)
                        val drawRect = if (srcAspect > dstAspect) {
                            val h = (width / srcAspect).toInt()
                            val top = (height - h) / 2
                            Rect(0, top, width, top + h)
                        } else {
                            val w = (height * srcAspect).toInt()
                            val left = (width - w) / 2
                            Rect(left, 0, left + w, height)
                        }
                        canvas.drawBitmap(bmp, null, drawRect, paint)
                    }
                } finally {
                    inputSurface.unlockCanvasAndPost(canvas)
                }

                drain(endOfStream = false)
                if (index % 4 == 0 || index == total - 1) {
                    onProgress((index + 1).toFloat() / total.toFloat())
                }
            }

            lastGood?.recycle()
            drain(endOfStream = true)
            if (muxerStarted) muxer.stop()
        } finally {
            runCatching { retriever.release() }
            runCatching { inputSurface?.release() }
            runCatching { encoder.stop() }
            runCatching { encoder.release() }
            runCatching { muxer?.release() }
        }
    }

    private fun decodeTrimmedAudio(source: File, sourceSeconds: Double, settings: RewindSettings): DecodedAudio? {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        try {
            extractor.setDataSource(source.absolutePath)
            var audioTrack = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                    audioTrack = i
                    format = f
                    break
                }
            }
            if (audioTrack < 0 || format == null) return null

            extractor.selectTrack(audioTrack)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
            var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)

            val (startFrac, endFrac) = RewindModel.clampRange(settings.startFraction, settings.endFraction)
            val startUs = (sourceSeconds * startFrac * 1_000_000.0).toLong()
            val endUs = (sourceSeconds * endFrac * 1_000_000.0).toLong()
            if (startUs > 0L) extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            decoder = MediaCodec.createDecoderByType(mime)
            decoder.configure(format, null, null, 0)
            decoder.start()

            val pcmBytes = ByteArrayOutputStream()
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false

            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = decoder.dequeueInputBuffer(5_000L)
                    if (inIdx >= 0) {
                        val inBuf = decoder.getInputBuffer(inIdx)!!
                        val sampleSize = extractor.readSampleData(inBuf, 0)
                        val pts = extractor.sampleTime
                        if (sampleSize < 0 || pts > endUs + 200_000L) {
                            decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(inIdx, 0, sampleSize, pts, 0)
                            extractor.advance()
                        }
                    }
                }
                val outIdx = decoder.dequeueOutputBuffer(info, 5_000L)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFmt = decoder.outputFormat
                        if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) sampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) channels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    }
                    outIdx >= 0 -> {
                        val outBuf = decoder.getOutputBuffer(outIdx)
                        if (outBuf != null && info.size > 0 && info.presentationTimeUs >= startUs - 50_000L && info.presentationTimeUs <= endUs + 50_000L) {
                            val chunk = ByteArray(info.size)
                            outBuf.position(info.offset)
                            outBuf.get(chunk)
                            pcmBytes.write(chunk)
                        }
                        decoder.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true
                    }
                }
            }

            val raw = pcmBytes.toByteArray()
            if (raw.size < 4) return null
            val shorts = ShortArray(raw.size / 2)
            ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shorts)
            return DecodedAudio(shorts, sampleRate, channels)
        } finally {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun encodeAudioTrack(pcm: ShortArray, sampleRate: Int, channels: Int, audioOut: File) {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, channels).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
        }
        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        var muxer: MediaMuxer? = null
        try {
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()
            muxer = MediaMuxer(audioOut.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            var trackIndex = -1
            var muxerStarted = false
            val info = MediaCodec.BufferInfo()
            var shortOffset = 0
            var inputDone = false
            var outputDone = false
            var framesFed = 0L

            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = encoder.dequeueInputBuffer(5_000L)
                    if (inIdx >= 0) {
                        val inBuf = encoder.getInputBuffer(inIdx)!!
                        inBuf.clear()
                        if (shortOffset >= pcm.size) {
                            encoder.queueInputBuffer(inIdx, 0, 0, (framesFed * 1_000_000L) / sampleRate, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            val maxShorts = min(pcm.size - shortOffset, inBuf.remaining() / 2)
                            val alignedShorts = (maxShorts / channels) * channels
                            val bb = ByteBuffer.allocate(alignedShorts * 2).order(ByteOrder.LITTLE_ENDIAN)
                            for (i in 0 until alignedShorts) bb.putShort(pcm[shortOffset + i])
                            inBuf.put(bb.array())
                            val ptsUs = (framesFed * 1_000_000L) / sampleRate
                            encoder.queueInputBuffer(inIdx, 0, alignedShorts * 2, ptsUs, 0)
                            shortOffset += alignedShorts
                            framesFed += alignedShorts / channels
                        }
                    }
                }
                val outIdx = encoder.dequeueOutputBuffer(info, 5_000L)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        if (!muxerStarted) {
                            trackIndex = muxer.addTrack(encoder.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        }
                    }
                    outIdx >= 0 -> {
                        val outBuf = encoder.getOutputBuffer(outIdx)
                        if (outBuf != null && info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && muxerStarted) {
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            muxer.writeSampleData(trackIndex, outBuf, info)
                        }
                        encoder.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true
                    }
                }
            }
            if (muxerStarted) muxer.stop()
        } finally {
            runCatching { encoder.stop() }
            runCatching { encoder.release() }
            runCatching { muxer?.release() }
        }
    }

    private fun muxTracks(videoFile: File, audioFile: File, output: File) {
        val vExt = MediaExtractor()
        val aExt = MediaExtractor()
        val muxer = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            vExt.setDataSource(videoFile.absolutePath)
            aExt.setDataSource(audioFile.absolutePath)
            vExt.selectTrack(0)
            aExt.selectTrack(0)
            val vTrack = muxer.addTrack(vExt.getTrackFormat(0))
            val aTrack = muxer.addTrack(aExt.getTrackFormat(0))
            muxer.start()

            val buf = ByteBuffer.allocate(512 * 1024)
            val info = MediaCodec.BufferInfo()
            var maxVideoPts = 0L

            while (true) {
                val sz = vExt.readSampleData(buf, 0)
                if (sz < 0) break
                info.offset = 0
                info.size = sz
                info.presentationTimeUs = vExt.sampleTime
                info.flags = vExt.sampleFlags
                maxVideoPts = max(maxVideoPts, info.presentationTimeUs)
                muxer.writeSampleData(vTrack, buf, info)
                vExt.advance()
            }

            while (true) {
                val sz = aExt.readSampleData(buf, 0)
                if (sz < 0) break
                val pts = aExt.sampleTime
                if (maxVideoPts > 0L && pts > maxVideoPts + 100_000L) break
                info.offset = 0
                info.size = sz
                info.presentationTimeUs = pts
                info.flags = aExt.sampleFlags
                muxer.writeSampleData(aTrack, buf, info)
                aExt.advance()
            }

            muxer.stop()
        } finally {
            runCatching { vExt.release() }
            runCatching { aExt.release() }
            runCatching { muxer.release() }
        }
    }
}
