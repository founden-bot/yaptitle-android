package cc.yapcam.yapgrid

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.os.Build
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Renders 2 to 4 videos into a synchronized split-screen or grid video collage MP4 completely on device.
 * Uses single-pass MediaMetadataRetriever decoding per unique clip + Canvas rounded-tile compositing +
 * MediaCodec H.264 (Surface with automatic YUV ByteBuffer fallback) + native AAC audio muxing across API 29-36.
 */
object GridEngine {

    fun render(
        clipFiles: List<File>,
        output: File,
        durationSeconds: Double,
        settings: GridSettings,
        onProgress: (Float) -> Unit,
    ) {
        if (clipFiles.isEmpty()) error("No clips selected")
        if (output.exists()) output.delete()
        onProgress(0.05f)

        val maxSide = if (Build.VERSION.SDK_INT < 30) 480 else 640
        val (outW, outH) = GridModel.exportDimensions(settings.aspect, maxSide)
        val fps = if (Build.VERSION.SDK_INT < 30) 12 else 18
        val frameDurationUs = 1_000_000L / fps
        val outDuration = max(0.5, durationSeconds)
        val maxFrames = if (Build.VERSION.SDK_INT < 30) 36 else 72
        val totalFrames = (outDuration * fps).roundToInt().coerceIn(8, maxFrames)

        val needed = settings.layout.slotCount
        val resolvedFiles = (0 until needed).map { clipFiles[it % clipFiles.size] }
        val uniqueFiles = resolvedFiles.distinctBy { it.absolutePath }

        val spacingScale = outW.toFloat() / 360f
        val spacing = settings.spacing * spacingScale
        val radius = settings.cornerRadius * spacingScale
        val rects = GridModel.slotRects(settings.layout, outW.toFloat(), outH.toFloat(), spacing)

        val videoTemp = File(output.parentFile, "collage_video_tmp.mp4")
        videoTemp.delete()

        val retrievers = HashMap<String, MediaMetadataRetriever>()
        val lastFrames = HashMap<String, Bitmap>()
        val composited = ArrayList<Bitmap>(totalFrames)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val pipStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = settings.frameColor.argb
            strokeWidth = max(3f, spacing * 0.6f)
        }

        try {
            for (f in uniqueFiles) {
                val r = MediaMetadataRetriever()
                r.setDataSource(f.absolutePath)
                retrievers[f.absolutePath] = r
            }

            val opt = if (Build.VERSION.SDK_INT < 30) MediaMetadataRetriever.OPTION_CLOSEST_SYNC else MediaMetadataRetriever.OPTION_CLOSEST
            for (i in 0 until totalFrames) {
                val tUs = if (totalFrames <= 1) 0L else ((outDuration * i / (totalFrames - 1)) * 1_000_000.0).toLong()

                // Decode each unique source file once per frame
                for (f in uniqueFiles) {
                    val key = f.absolutePath
                    val bmp = retrievers[key]?.getFrameAtTime(tUs, opt)
                        ?: retrievers[key]?.getFrameAtTime(tUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    if (bmp != null) {
                        val prev = lastFrames.put(key, bmp)
                        if (prev != null && prev !== bmp) prev.recycle()
                    }
                }

                // Composite all slots onto outW x outH frame
                val frame = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(frame)
                canvas.drawColor(settings.frameColor.argb)

                for ((slotIdx, rect) in rects.withIndex()) {
                    val srcBmp = lastFrames[resolvedFiles[slotIdx].absolutePath] ?: continue
                    val rClamp = min(radius, min(rect.width(), rect.height()) * 0.45f)
                    val path = Path().apply { addRoundRect(rect.toRectF(), rClamp, rClamp, Path.Direction.CW) }

                    canvas.save()
                    canvas.clipPath(path)
                    val scale = max(rect.width() / max(1, srcBmp.width), rect.height() / max(1, srcBmp.height))
                    val drawW = srcBmp.width * scale
                    val drawH = srcBmp.height * scale
                    val drawRect = RectF(
                        rect.centerX() - drawW / 2f,
                        rect.centerY() - drawH / 2f,
                        rect.centerX() + drawW / 2f,
                        rect.centerY() + drawH / 2f,
                    )
                    canvas.drawBitmap(srcBmp, null, drawRect, paint)
                    canvas.restore()

                    if (settings.layout == GridLayout.PIP && slotIdx == 1) {
                        canvas.drawPath(path, pipStroke)
                    }
                }
                composited.add(frame)

                if (i % 4 == 0 || i == totalFrames - 1) {
                    onProgress(0.08f + 0.48f * (i + 1).toFloat() / totalFrames.toFloat())
                }
            }

            // Encode composited frames to H.264 MP4
            encodeVideoTrack(composited, videoTemp, outW, outH, fps, frameDurationUs) { p ->
                onProgress(0.56f + p * 0.34f)
            }

            // Mux selected audio track if requested
            val audioSource: File? = when (settings.audio) {
                GridAudioMix.MUTE -> null
                GridAudioMix.SECOND_ONLY -> resolvedFiles.getOrNull(1) ?: resolvedFiles.first()
                GridAudioMix.ALL, GridAudioMix.FIRST_ONLY -> resolvedFiles.first()
            }

            if (audioSource != null) {
                val muxed = runCatching { muxAudioTrack(videoTemp, audioSource, output) }.getOrDefault(false)
                if (!muxed || !output.exists() || output.length() == 0L) {
                    videoTemp.copyTo(output, overwrite = true)
                }
            } else {
                videoTemp.copyTo(output, overwrite = true)
            }

            if (!output.exists() || output.length() == 0L) error("Collage video output is empty")
            onProgress(1.0f)
        } finally {
            retrievers.values.forEach { runCatching { it.release() } }
            lastFrames.values.forEach { runCatching { it.recycle() } }
            composited.forEach { runCatching { it.recycle() } }
            videoTemp.delete()
        }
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
        val surfaceOk = runCatching {
            encodeVideoViaSurface(frames, videoOut, width, height, fps, frameDurationUs, onProgress)
        }.isSuccess
        if (surfaceOk && videoOut.exists() && videoOut.length() > 0L) return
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
                                val fixed = MediaCodec.BufferInfo().apply {
                                    offset = info.offset
                                    size = info.size
                                    flags = info.flags
                                    presentationTimeUs = encodedFrames * frameDurationUs
                                }
                                muxer!!.writeSampleData(trackIndex, buf, fixed)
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
                if (index % 4 == 0 || index == total - 1) onProgress((index + 1).toFloat() / total.toFloat())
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
                            frames[inIndex].getPixels(argb, 0, width, 0, 0, width, height)
                            argbToYuv420(argb, width, height, yuv, semiPlanar)
                            val buf = encoder.getInputBuffer(idx)!!
                            buf.clear()
                            buf.put(yuv)
                            encoder.queueInputBuffer(idx, 0, yuv.size, inIndex * frameDurationUs, 0)
                            inIndex++
                            if (inIndex % 4 == 0 || inIndex == frames.size) onProgress(inIndex.toFloat() / frames.size.toFloat())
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

    private fun muxAudioTrack(videoFile: File, audioSource: File, output: File): Boolean {
        val vExt = MediaExtractor()
        val aExt = MediaExtractor()
        var muxer: MediaMuxer? = null
        return try {
            vExt.setDataSource(videoFile.absolutePath)
            aExt.setDataSource(audioSource.absolutePath)
            var audioIdx = -1
            for (i in 0 until aExt.trackCount) {
                if (aExt.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                    audioIdx = i
                    break
                }
            }
            if (audioIdx < 0) return false

            vExt.selectTrack(0)
            aExt.selectTrack(audioIdx)
            muxer = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val vTrack = muxer.addTrack(vExt.getTrackFormat(0))
            val aTrack = muxer.addTrack(aExt.getTrackFormat(audioIdx))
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
            true
        } finally {
            runCatching { vExt.release() }
            runCatching { aExt.release() }
            runCatching { muxer?.release() }
        }
    }
}
