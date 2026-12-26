package cc.yapcam.yapslide

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

object SlideEngine {
    data class Output(val file: File, val bytes: Long, val seconds: Double)

    fun export(
        photoFiles: List<File>,
        audioFile: File?,
        settings: SlideSettings,
        destination: File,
        onProgress: (Float) -> Unit,
    ): Output {
        require(photoFiles.isNotEmpty()) { "At least one photo is required." }
        val width = settings.aspect.width
        val height = settings.aspect.height
        val fps = 24
        val perSlide = SlideModel.clampSeconds(settings.secondsPerSlide)
        val overlap = if (settings.transition == SlideTransition.CUT) 0.0 else min(settings.transition.overlapSec, perSlide * 0.35)
        val totalSec = SlideModel.totalDuration(photoFiles.size, perSlide, settings.transition)
        val totalFrames = max(1, (totalSec * fps).toInt())

        val bitmaps = photoFiles.mapNotNull { decodeScaled(it, max(width, height)) }
        require(bitmaps.isNotEmpty()) { "Could not decode photos." }

        val videoOnly = File(destination.parentFile, "video_${System.currentTimeMillis()}.mp4")
        if (videoOnly.exists()) videoOnly.delete()
        if (destination.exists()) destination.delete()

        try {
            encodeVideoTrack(bitmaps, width, height, fps, perSlide, overlap, totalFrames, settings, videoOnly) { p ->
                onProgress(p * (if (audioFile != null) 0.85f else 0.98f))
            }
            if (audioFile != null && audioFile.exists() && settings.musicVolume > 0.01) {
                val muxed = runCatching { muxAudioTrack(videoOnly, audioFile, (totalSec * 1_000_000.0).toLong(), destination) }.isSuccess
                if (!muxed || !destination.exists() || destination.length() == 0L) {
                    videoOnly.copyTo(destination, overwrite = true)
                }
            } else {
                videoOnly.copyTo(destination, overwrite = true)
            }
        } finally {
            bitmaps.forEach { it.recycle() }
            videoOnly.delete()
        }

        onProgress(1f)
        return Output(destination, destination.length(), totalSec)
    }

    private fun encodeVideoTrack(
        bitmaps: List<Bitmap>,
        width: Int,
        height: Int,
        fps: Int,
        perSlide: Double,
        overlap: Double,
        totalFrames: Int,
        settings: SlideSettings,
        outputFile: File,
        onProgress: (Float) -> Unit,
    ) {
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, 3_500_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()

        val muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var trackIndex = -1
        var muxerStarted = false

        val frameBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(frameBitmap)
        val pixels = IntArray(width * height)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val info = MediaCodec.BufferInfo()

        val step = perSlide - overlap
        val count = bitmaps.size

        try {
            var inputDone = false
            var outputDone = false
            var frameIdx = 0

            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        if (frameIdx >= totalFrames) {
                            codec.queueInputBuffer(inIdx, 0, 0, frameIdx * 1_000_000L / fps, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            renderFrame(canvas, paint, bitmaps, width, height, frameIdx, fps, perSlide, overlap, step, count, settings)
                            frameBitmap.getPixels(pixels, 0, width, 0, 0, width, height)
                            val image = codec.getInputImage(inIdx)
                            val size = if (image != null) {
                                fillYuvImage(image, pixels, width, height)
                                width * height * 3 / 2
                            } else {
                                val buf = codec.getInputBuffer(inIdx)!!
                                fillYuvBuffer(buf, pixels, width, height)
                            }
                            val ptsUs = frameIdx * 1_000_000L / fps
                            codec.queueInputBuffer(inIdx, 0, size, ptsUs, 0)
                            frameIdx++
                            if (frameIdx % 4 == 0) onProgress(frameIdx.toFloat() / totalFrames.toFloat())
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        if (!muxerStarted) {
                            trackIndex = muxer.addTrack(codec.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        }
                    }
                    outIdx >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && muxerStarted) {
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            muxer.writeSampleData(trackIndex, outBuf, info)
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true
                    }
                }
            }
        } finally {
            frameBitmap.recycle()
            runCatching { codec.stop() }
            runCatching { codec.release() }
            if (muxerStarted) runCatching { muxer.stop() }
            runCatching { muxer.release() }
        }
    }

    private fun renderFrame(
        canvas: Canvas,
        paint: Paint,
        bitmaps: List<Bitmap>,
        width: Int,
        height: Int,
        frameIdx: Int,
        fps: Int,
        perSlide: Double,
        overlap: Double,
        step: Double,
        count: Int,
        settings: SlideSettings,
    ) {
        canvas.drawColor(Color.rgb(18, 12, 6))
        val t = frameIdx.toDouble() / fps.toDouble()
        var slideIdx = if (step > 0.0) floor(t / step).toInt() else 0
        slideIdx = min(count - 1, max(0, slideIdx))
        val localT = t - slideIdx * step
        val localP = min(1.0, max(0.0, localT / perSlide))

        val hasNext = overlap > 0.0 && slideIdx + 1 < count && localT >= (perSlide - overlap)
        if (hasNext) {
            val nextIdx = slideIdx + 1
            val transP = min(1.0, max(0.0, (localT - (perSlide - overlap)) / overlap))
            val eased = transP * transP * (3.0 - 2.0 * transP)
            val nextP = min(1.0, max(0.0, (t - nextIdx * step) / perSlide))
            when (settings.transition) {
                SlideTransition.CROSSFADE -> {
                    drawPhoto(canvas, paint, bitmaps[slideIdx], width, height, localP, slideIdx, settings, 1f, 0f)
                    drawPhoto(canvas, paint, bitmaps[nextIdx], width, height, nextP, nextIdx, settings, eased.toFloat(), 0f)
                }
                SlideTransition.SLIDE -> {
                    val shift = (eased * width).toFloat()
                    drawPhoto(canvas, paint, bitmaps[slideIdx], width, height, localP, slideIdx, settings, 1f, -shift)
                    drawPhoto(canvas, paint, bitmaps[nextIdx], width, height, nextP, nextIdx, settings, 1f, width - shift)
                }
                SlideTransition.FADE -> {
                    if (eased < 0.5) {
                        drawPhoto(canvas, paint, bitmaps[slideIdx], width, height, localP, slideIdx, settings, (1.0 - eased * 2.0).toFloat(), 0f)
                    } else {
                        drawPhoto(canvas, paint, bitmaps[nextIdx], width, height, nextP, nextIdx, settings, ((eased - 0.5) * 2.0).toFloat(), 0f)
                    }
                }
                SlideTransition.CUT -> {
                    drawPhoto(canvas, paint, bitmaps[slideIdx], width, height, localP, slideIdx, settings, 1f, 0f)
                }
            }
        } else {
            drawPhoto(canvas, paint, bitmaps[slideIdx], width, height, localP, slideIdx, settings, 1f, 0f)
        }
    }

    private fun drawPhoto(
        canvas: Canvas,
        paint: Paint,
        bmp: Bitmap,
        cw: Int,
        ch: Int,
        progress: Double,
        index: Int,
        settings: SlideSettings,
        alpha: Float,
        offsetX: Float,
    ) {
        val a = (min(1f, max(0f, alpha)) * 255f).toInt()
        if (a <= 0) return
        canvas.save()
        canvas.translate(offsetX, 0f)
        canvas.clipRect(0, 0, cw, ch)

        val bw = bmp.width.toFloat()
        val bh = bmp.height.toFloat()
        val scale = if (settings.fit == SlideFit.FILL) max(cw / bw, ch / bh) else min(cw / bw, ch / bh)
        val baseW = bw * scale
        val baseH = bh * scale

        val motionScale = when (settings.motion) {
            SlideMotion.STILL -> 1f
            SlideMotion.ZOOM_IN -> (1.0 + 0.08 * progress).toFloat()
            SlideMotion.PAN -> 1.10f
        }
        val drawW = baseW * motionScale
        val drawH = baseH * motionScale
        val panShift = if (settings.motion == SlideMotion.PAN) {
            val dir = if (index % 2 == 0) 1f else -1f
            dir * (progress - 0.5).toFloat() * max(0f, drawW - cw) * 0.45f
        } else 0f

        val left = (cw - drawW) / 2f + panShift
        val top = (ch - drawH) / 2f
        val dst = RectF(left, top, left + drawW, top + drawH)
        val src = Rect(0, 0, bmp.width, bmp.height)

        if (settings.fit == SlideFit.BLUR) {
            val fillScale = max(cw / bw, ch / bh)
            val fw = bw * fillScale
            val fh = bh * fillScale
            val bgDst = RectF((cw - fw) / 2f, (ch - fh) / 2f, (cw + fw) / 2f, (ch + fh) / 2f)
            paint.alpha = (a * 0.35f).toInt()
            canvas.drawBitmap(bmp, src, bgDst, paint)
        }

        paint.alpha = a
        canvas.drawBitmap(bmp, src, dst, paint)
        canvas.restore()
    }

    private fun fillYuvImage(image: Image, argb: IntArray, width: Int, height: Int) {
        val planes = image.planes
        val yBuf = planes[0].buffer
        val uBuf = planes[1].buffer
        val vBuf = planes[2].buffer
        val yRow = planes[0].rowStride
        val yPix = planes[0].pixelStride
        val uRow = planes[1].rowStride
        val uPix = planes[1].pixelStride
        val vRow = planes[2].rowStride
        val vPix = planes[2].pixelStride

        for (j in 0 until height) {
            val rowOff = j * width
            val yBase = j * yRow
            val uvBase = (j ushr 1)
            for (i in 0 until width) {
                val c = argb[rowOff + i]
                val r = (c ushr 16) and 0xFF
                val g = (c ushr 8) and 0xFF
                val b = c and 0xFF
                val y = ((66 * r + 129 * g + 25 * b + 128) shr 8) + 16
                yBuf.put(yBase + i * yPix, y.coerceIn(0, 255).toByte())
                if ((j and 1) == 0 && (i and 1) == 0) {
                    val u = ((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128
                    val v = ((112 * r - 94 * g - 18 * b + 128) shr 8) + 128
                    val ui = uvBase * uRow + (i ushr 1) * uPix
                    val vi = uvBase * vRow + (i ushr 1) * vPix
                    uBuf.put(ui, u.coerceIn(0, 255).toByte())
                    vBuf.put(vi, v.coerceIn(0, 255).toByte())
                }
            }
        }
    }

    private fun fillYuvBuffer(buf: ByteBuffer, argb: IntArray, width: Int, height: Int): Int {
        buf.clear()
        var yIndex = 0
        var uvIndex = width * height
        val out = ByteArray(width * height * 3 / 2)
        for (j in 0 until height) {
            val rowOff = j * width
            for (i in 0 until width) {
                val c = argb[rowOff + i]
                val r = (c ushr 16) and 0xFF
                val g = (c ushr 8) and 0xFF
                val b = c and 0xFF
                out[yIndex++] = (((66 * r + 129 * g + 25 * b + 128) shr 8) + 16).coerceIn(0, 255).toByte()
                if ((j and 1) == 0 && (i and 1) == 0 && uvIndex + 1 < out.size) {
                    val u = ((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128
                    val v = ((112 * r - 94 * g - 18 * b + 128) shr 8) + 128
                    out[uvIndex++] = u.coerceIn(0, 255).toByte()
                    out[uvIndex++] = v.coerceIn(0, 255).toByte()
                }
            }
        }
        buf.put(out)
        return out.size
    }

    private fun muxAudioTrack(videoFile: File, audioFile: File, durationUs: Long, destination: File) {
        val vExt = MediaExtractor().apply { setDataSource(videoFile.absolutePath) }
        val aExt = MediaExtractor().apply { setDataSource(audioFile.absolutePath) }
        var muxer: MediaMuxer? = null
        try {
            val vTrack = (0 until vExt.trackCount).first { vExt.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }
            val aTrack = (0 until aExt.trackCount).first { aExt.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
            vExt.selectTrack(vTrack)
            aExt.selectTrack(aTrack)

            muxer = MediaMuxer(destination.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val mv = muxer.addTrack(vExt.getTrackFormat(vTrack))
            val ma = muxer.addTrack(aExt.getTrackFormat(aTrack))
            muxer.start()

            val buf = ByteBuffer.allocate(512 * 1024)
            val info = MediaCodec.BufferInfo()

            while (true) {
                val n = vExt.readSampleData(buf, 0)
                if (n < 0) break
                info.offset = 0
                info.size = n
                info.presentationTimeUs = vExt.sampleTime
                info.flags = if ((vExt.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                muxer.writeSampleData(mv, buf, info)
                vExt.advance()
            }

            var loopOffset = 0L
            while (loopOffset < durationUs) {
                aExt.seekTo(0, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                var lastPts = 0L
                while (true) {
                    val n = aExt.readSampleData(buf, 0)
                    if (n < 0) break
                    val pts = loopOffset + aExt.sampleTime
                    if (pts >= durationUs) { loopOffset = durationUs; break }
                    info.offset = 0
                    info.size = n
                    info.presentationTimeUs = pts
                    info.flags = 0
                    muxer.writeSampleData(ma, buf, info)
                    lastPts = max(lastPts, aExt.sampleTime)
                    aExt.advance()
                }
                if (lastPts <= 0L) break
                loopOffset += lastPts + 23_220L
            }
        } finally {
            runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { vExt.release() }
            runCatching { aExt.release() }
        }
    }

    private fun decodeScaled(file: File, maxEdge: Int): Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, opts)
        if (opts.outWidth <= 0 || opts.outHeight <= 0) return null
        var sample = 1
        while (opts.outWidth / sample > maxEdge * 2 || opts.outHeight / sample > maxEdge * 2) sample *= 2
        return BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
    }
}
