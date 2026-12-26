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
import android.os.Build
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Reverses video frames and audio locally on device using MediaMetadataRetriever + MediaCodec + MediaMuxer.
 * Extracts the clip's frames once in forward order, scales to target dimensions, sequences Reverse / Boomerang /
 * Rewind + Play in memory, and encodes H.264 + reversed AAC into a clean MP4 across API 29-36.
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

        // Safe 16-aligned dimensions compatible with every hardware and software H.264 encoder from API 29 to 36
        val maxSide = if (Build.VERSION.SDK_INT < 30) 480 else 720
        val scale = min(1.0, maxSide.toDouble() / max(1, max(sourceWidth, sourceHeight)))
        val outW = max(160, ((sourceWidth * scale).toInt() / 16) * 16)
        val outH = max(160, ((sourceHeight * scale).toInt() / 16) * 16)

        val clipDur = RewindModel.clipDuration(sourceSeconds, settings)
        val fps = when {
            Build.VERSION.SDK_INT < 30 -> 12
            clipDur > 8.0 -> 15
            else -> 18
        }
        val frameDurationUs = 1_000_000L / fps

        // Extract unique forward frames ONCE (max 90 frames per pass so RAM stays small and API 29 stays fast)
        val (sFrac, eFrac) = RewindModel.clampRange(settings.startFraction, settings.endFraction)
        val startSec = sourceSeconds * sFrac
        val endSec = sourceSeconds * eFrac
        val span = max(0.2, endSec - startSec)
        val outSingleSec = max(0.15, span / RewindModel.clampSpeed(settings.speed))
        val maxFrames = if (Build.VERSION.SDK_INT < 30) 40 else 90
        val singleCount = (outSingleSec * fps).roundToInt().coerceIn(8, maxFrames)

        val uniqueTimestampsUs = (0 until singleCount).map { i ->
            val t = if (singleCount <= 1) startSec else startSec + span * (i.toDouble() / (singleCount - 1))
            (t * 1_000_000.0).toLong().coerceIn(0L, (sourceSeconds * 1_000_000.0).toLong())
        }

        // Prepare optional audio
        val decodedAudio: DecodedAudio? = if (settings.audio != RewindAudioMode.MUTE) {
            runCatching { decodeTrimmedAudio(source, sourceSeconds, settings) }.getOrNull()
        } else null
        val transformedPcm: ShortArray? = decodedAudio?.let {
            val out = RewindModel.transformPcm(it.pcm, it.channels, settings.direction, settings.audio, settings.speed)
            if (out.isEmpty()) null else out
        }

        val videoTemp = File(output.parentFile, "video_only_tmp.mp4")
        val audioTemp = File(output.parentFile, "audio_only_tmp.mp4")
        videoTemp.delete()
        audioTemp.delete()

        val extracted = ArrayList<Bitmap>(uniqueTimestampsUs.size)
        try {
            // 1. Decode forward frames once and pre-scale to outW x outH
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(source.absolutePath)
                var lastGood: Bitmap? = null
                val opt = if (Build.VERSION.SDK_INT < 30) MediaMetadataRetriever.OPTION_CLOSEST_SYNC else MediaMetadataRetriever.OPTION_CLOSEST
                for ((idx, tUs) in uniqueTimestampsUs.withIndex()) {
                    val raw = retriever.getFrameAtTime(tUs, opt)
                        ?: retriever.getFrameAtTime(tUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    if (raw != null) {
                        val fitted = fitToCanvas(raw, outW, outH)
                        raw.recycle()
                        extracted.add(fitted)
                        lastGood = fitted
                    } else if (lastGood != null) {
                        extracted.add(lastGood)
                    }
                    if (idx % 4 == 0 || idx == uniqueTimestampsUs.lastIndex) {
                        onProgress(0.08f + 0.42f * (idx + 1).toFloat() / uniqueTimestampsUs.size.toFloat())
                    }
                }
            } finally {
                runCatching { retriever.release() }
            }

            if (extracted.isEmpty()) error("No frames could be decoded from video")

            // 2. Build playback sequence from extracted frames
            val rev = extracted.asReversed()
            val sequence: List<Bitmap> = when (settings.direction) {
                RewindDirection.REVERSE -> rev
                RewindDirection.BOOMERANG -> extracted + rev.drop(1)
                RewindDirection.REWIND_PLAY -> rev + extracted.drop(1)
            }

            // 3. Encode H.264 track (tries Surface first, falls back to YUV ByteBuffer on API 29 OMX if needed)
            encodeVideoTrack(sequence, videoTemp, outW, outH, fps, frameDurationUs) { p ->
                val base = 0.50f
                val weight = if (transformedPcm != null) 0.36f else 0.46f
                onProgress(base + p * weight)
            }

            if (transformedPcm != null && decodedAudio != null) {
                val audioOk = runCatching {
                    encodeAudioTrack(transformedPcm, decodedAudio.sampleRate, decodedAudio.channels, audioTemp)
                }.isSuccess && audioTemp.exists() && audioTemp.length() > 0L

                if (audioOk) {
                    onProgress(0.92f)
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
            extracted.distinct().forEach { runCatching { it.recycle() } }
            videoTemp.delete()
            audioTemp.delete()
        }
    }

    private fun fitToCanvas(src: Bitmap, width: Int, height: Int): Bitmap {
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(out)
        canvas.drawColor(Color.BLACK)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val srcAspect = src.width.toFloat() / max(1, src.height)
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
        canvas.drawBitmap(src, null, drawRect, paint)
        return out
    }

    private fun encodeVideoTrack(
        frames: List<Bitmap>,
        videoOut: File,
        width: Int,
        height: Int,
        fps: Int,
        frameDurationUs: Long,
        onProgress: (Float) -> Unit,
    ) {
        val surfaceAttempt = runCatching {
            encodeVideoViaSurface(frames, videoOut, width, height, fps, frameDurationUs, onProgress)
        }
        if (surfaceAttempt.isSuccess && videoOut.exists() && videoOut.length() > 0L) return
        videoOut.delete()
        encodeVideoViaYuvBuffers(frames, videoOut, width, height, fps, frameDurationUs, onProgress)
    }

    private fun encodeVideoViaSurface(
        frames: List<Bitmap>,
        videoOut: File,
        width: Int,
        height: Int,
        fps: Int,
        frameDurationUs: Long,
        onProgress: (Float) -> Unit,
    ) {
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, max(800_000, width * height * 3))
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }

        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        var muxer: MediaMuxer? = null
        var inputSurface: android.view.Surface? = null

        try {
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            inputSurface = encoder.createInputSurface()
            encoder.start()

            muxer = MediaMuxer(videoOut.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var trackIndex = -1
            var muxerStarted = false
            var encodedFrames = 0L
            val info = MediaCodec.BufferInfo()

            fun drain(endOfStream: Boolean) {
                if (endOfStream) encoder.signalEndOfInputStream()
                var tries = 0
                while (tries < 400) {
                    val outIdx = encoder.dequeueOutputBuffer(info, if (endOfStream) 10_000L else 2_000L)
                    when {
                        outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (!endOfStream) break
                            tries++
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

            val total = frames.size
            for ((index, bmp) in frames.withIndex()) {
                val canvas = inputSurface.lockCanvas(null)
                try {
                    canvas.drawBitmap(bmp, 0f, 0f, null)
                } finally {
                    inputSurface.unlockCanvasAndPost(canvas)
                }
                drain(endOfStream = false)
                if (index % 4 == 0 || index == total - 1) {
                    onProgress((index + 1).toFloat() / total.toFloat())
                }
            }

            drain(endOfStream = true)
            if (muxerStarted) muxer.stop()
        } finally {
            runCatching { inputSurface?.release() }
            runCatching { encoder.stop() }
            runCatching { encoder.release() }
            runCatching { muxer?.release() }
        }
    }

    private fun encodeVideoViaYuvBuffers(
        frames: List<Bitmap>,
        videoOut: File,
        width: Int,
        height: Int,
        fps: Int,
        frameDurationUs: Long,
        onProgress: (Float) -> Unit,
    ) {
        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        val caps = encoder.codecInfo.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC)
        val colorFormat = when {
            caps.colorFormats.contains(MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar) ->
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar
            caps.colorFormats.contains(MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar) ->
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar
            else -> MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible
        }
        val semiPlanar = colorFormat != MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar

        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, colorFormat)
            setInteger(MediaFormat.KEY_BIT_RATE, max(800_000, width * height * 3))
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }

        var muxer: MediaMuxer? = null
        try {
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()
            muxer = MediaMuxer(videoOut.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            var trackIndex = -1
            var muxerStarted = false
            val info = MediaCodec.BufferInfo()
            val argb = IntArray(width * height)
            val yuv = ByteArray(width * height * 3 / 2)
            var inIndex = 0
            var inputDone = false
            var outputDone = false

            while (!outputDone) {
                if (!inputDone) {
                    val idx = encoder.dequeueInputBuffer(10_000L)
                    if (idx >= 0) {
                        if (inIndex >= frames.size) {
                            encoder.queueInputBuffer(idx, 0, 0, inIndex * frameDurationUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            val bmp = frames[inIndex]
                            bmp.getPixels(argb, 0, width, 0, 0, width, height)
                            argbToYuv420(argb, width, height, yuv, semiPlanar)
                            val buf = encoder.getInputBuffer(idx)!!
                            buf.clear()
                            buf.put(yuv)
                            encoder.queueInputBuffer(idx, 0, yuv.size, inIndex * frameDurationUs, 0)
                            inIndex++
                            if (inIndex % 4 == 0 || inIndex == frames.size) {
                                onProgress(inIndex.toFloat() / frames.size.toFloat())
                            }
                        }
                    }
                }
                val outIdx = encoder.dequeueOutputBuffer(info, 10_000L)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        if (!muxerStarted) {
                            trackIndex = muxer.addTrack(encoder.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        }
                    }
                    outIdx >= 0 -> {
                        val buf = encoder.getOutputBuffer(outIdx)
                        if (buf != null && info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && muxerStarted) {
                            buf.position(info.offset)
                            buf.limit(info.offset + info.size)
                            muxer.writeSampleData(trackIndex, buf, info)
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

    private fun argbToYuv420(argb: IntArray, width: Int, height: Int, out: ByteArray, semiPlanar: Boolean) {
        val frameSize = width * height
        var yIndex = 0
        var uvIndex = frameSize
        var uIndex = frameSize
        var vIndex = frameSize + frameSize / 4

        for (j in 0 until height) {
            for (i in 0 until width) {
                val p = argb[j * width + i]
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                val y = ((66 * r + 129 * g + 25 * b + 128) shr 8) + 16
                out[yIndex++] = y.coerceIn(0, 255).toByte()
                if ((j and 1) == 0 && (i and 1) == 0) {
                    val u = ((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128
                    val v = ((112 * r - 94 * g - 18 * b + 128) shr 8) + 128
                    if (semiPlanar) {
                        out[uvIndex++] = u.coerceIn(0, 255).toByte()
                        out[uvIndex++] = v.coerceIn(0, 255).toByte()
                    } else {
                        out[uIndex++] = u.coerceIn(0, 255).toByte()
                        out[vIndex++] = v.coerceIn(0, 255).toByte()
                    }
                }
            }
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
