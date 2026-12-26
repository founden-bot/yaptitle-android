package cc.yapcam.yaptone

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

object ToneEngine {
    data class Output(val file: File, val bytes: Long, val seconds: Double)

    fun buildColorMatrix(settings: ToneSettings): ColorMatrix {
        val expGain = 2.0.pow(ToneModel.clampExposure(settings.exposure) * 0.55).toFloat()
        val con = ToneModel.clampContrast(settings.contrast).toFloat()
        val sat = ToneModel.clampSaturation(settings.saturation).toFloat()
        val warm = ToneModel.clampWarmth(settings.warmth).toFloat()

        val satMatrix = ColorMatrix().apply { setSaturation(sat) }
        val rWarm = 1f + warm * 0.14f
        val bWarm = 1f - warm * 0.14f
        val offset = (-0.5f * con + 0.5f) * 255f

        val grade = ColorMatrix(floatArrayOf(
            con * expGain * rWarm, 0f, 0f, 0f, offset,
            0f, con * expGain, 0f, 0f, offset,
            0f, 0f, con * expGain * bWarm, 0f, offset,
            0f, 0f, 0f, 1f, 0f,
        ))
        grade.preConcat(satMatrix)
        return grade
    }

    fun applyPreview(source: Bitmap, settings: ToneSettings): Bitmap {
        val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(buildColorMatrix(settings))
        }
        canvas.drawBitmap(source, 0f, 0f, paint)
        drawVignette(canvas, source.width, source.height, settings.vignette)
        return out
    }

    private fun drawVignette(canvas: Canvas, w: Int, h: Int, vignette: Double) {
        val v = ToneModel.clampVignette(vignette).toFloat()
        if (v <= 0.01f) return
        val rad = max(w, h) * 0.72f
        val alpha = (v * 165f).toInt().coerceIn(0, 210)
        val shader = RadialGradient(
            w / 2f, h / 2f, rad,
            intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, Color.argb(alpha, 0, 0, 0)),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP,
        )
        val vp = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.shader = shader }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), vp)
    }

    fun export(
        videoFile: File,
        settings: ToneSettings,
        destination: File,
        onProgress: (Float) -> Unit,
    ): Output {
        val mmr = MediaMetadataRetriever()
        mmr.setDataSource(videoFile.absolutePath)
        val durMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 4000L
        val rawW = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 544
        val rawH = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 960
        val rot = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
        val srcW = if (rot == 90 || rot == 270) rawH else rawW
        val srcH = if (rot == 90 || rot == 270) rawW else rawH

        val maxDim = 720.0
        val scale = min(1.0, maxDim / max(srcW, srcH).toDouble())
        val width = max(16, ((srcW * scale).toInt() / 16) * 16)
        val height = max(16, ((srcH * scale).toInt() / 16) * 16)
        val fps = 20
        val totalSec = (durMs / 1000.0).coerceAtLeast(0.5)
        val totalFrames = max(1, (totalSec * fps).toInt())

        val videoOnly = File(destination.parentFile, "graded_${System.currentTimeMillis()}.mp4")
        if (videoOnly.exists()) videoOnly.delete()
        if (destination.exists()) destination.delete()

        try {
            encodeGradedVideo(mmr, width, height, fps, totalFrames, settings, videoOnly) { p ->
                onProgress(p * 0.88f)
            }
            val muxed = runCatching { muxOriginalAudio(videoOnly, videoFile, destination) }.isSuccess
            if (!muxed || !destination.exists() || destination.length() == 0L) {
                videoOnly.copyTo(destination, overwrite = true)
            }
        } finally {
            runCatching { mmr.release() }
            videoOnly.delete()
        }

        onProgress(1f)
        return Output(destination, destination.length(), totalSec)
    }

    private fun encodeGradedVideo(
        mmr: MediaMetadataRetriever,
        width: Int,
        height: Int,
        fps: Int,
        totalFrames: Int,
        settings: ToneSettings,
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
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(buildColorMatrix(settings))
        }
        val dstRect = Rect(0, 0, width, height)
        val info = MediaCodec.BufferInfo()
        var lastFrame: Bitmap? = null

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
                            val timeUs = frameIdx * 1_000_000L / fps
                            val sampled = mmr.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                            if (sampled != null) {
                                lastFrame?.recycle()
                                lastFrame = sampled
                            }
                            canvas.drawColor(Color.BLACK)
                            lastFrame?.let { bmp ->
                                canvas.drawBitmap(bmp, Rect(0, 0, bmp.width, bmp.height), dstRect, paint)
                            }
                            drawVignette(canvas, width, height, settings.vignette)
                            frameBitmap.getPixels(pixels, 0, width, 0, 0, width, height)

                            val image = codec.getInputImage(inIdx)
                            val size = if (image != null) {
                                fillYuvImage(image, pixels, width, height)
                                width * height * 3 / 2
                            } else {
                                fillYuvBuffer(codec.getInputBuffer(inIdx)!!, pixels, width, height)
                            }
                            codec.queueInputBuffer(inIdx, 0, size, timeUs, 0)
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
            lastFrame?.recycle()
            frameBitmap.recycle()
            runCatching { codec.stop() }
            runCatching { codec.release() }
            if (muxerStarted) runCatching { muxer.stop() }
            runCatching { muxer.release() }
        }
    }

    private fun muxOriginalAudio(videoFile: File, originalFile: File, destination: File) {
        val vExt = MediaExtractor().apply { setDataSource(videoFile.absolutePath) }
        val aExt = MediaExtractor().apply { setDataSource(originalFile.absolutePath) }
        var muxer: MediaMuxer? = null
        try {
            val vTrack = (0 until vExt.trackCount).first { vExt.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }
            val aTrack = (0 until aExt.trackCount).firstOrNull { aExt.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
            if (aTrack == null) {
                videoFile.copyTo(destination, overwrite = true)
                return
            }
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
                info.offset = 0; info.size = n; info.presentationTimeUs = vExt.sampleTime
                info.flags = if ((vExt.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                muxer.writeSampleData(mv, buf, info)
                vExt.advance()
            }
            while (true) {
                val n = aExt.readSampleData(buf, 0)
                if (n < 0) break
                info.offset = 0; info.size = n; info.presentationTimeUs = aExt.sampleTime; info.flags = 0
                muxer.writeSampleData(ma, buf, info)
                aExt.advance()
            }
        } finally {
            runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { vExt.release() }
            runCatching { aExt.release() }
        }
    }

    private fun fillYuvImage(image: Image, argb: IntArray, width: Int, height: Int) {
        val planes = image.planes
        val yBuf = planes[0].buffer; val uBuf = planes[1].buffer; val vBuf = planes[2].buffer
        val yRow = planes[0].rowStride; val yPix = planes[0].pixelStride
        val uRow = planes[1].rowStride; val uPix = planes[1].pixelStride
        val vRow = planes[2].rowStride; val vPix = planes[2].pixelStride
        for (j in 0 until height) {
            val rowOff = j * width
            val yBase = j * yRow
            val uvBase = j ushr 1
            for (i in 0 until width) {
                val c = argb[rowOff + i]
                val r = (c ushr 16) and 0xFF; val g = (c ushr 8) and 0xFF; val b = c and 0xFF
                val y = ((66 * r + 129 * g + 25 * b + 128) shr 8) + 16
                yBuf.put(yBase + i * yPix, y.coerceIn(0, 255).toByte())
                if ((j and 1) == 0 && (i and 1) == 0) {
                    val u = ((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128
                    val v = ((112 * r - 94 * g - 18 * b + 128) shr 8) + 128
                    uBuf.put(uvBase * uRow + (i ushr 1) * uPix, u.coerceIn(0, 255).toByte())
                    vBuf.put(uvBase * vRow + (i ushr 1) * vPix, v.coerceIn(0, 255).toByte())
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
                val r = (c ushr 16) and 0xFF; val g = (c ushr 8) and 0xFF; val b = c and 0xFF
                out[yIndex++] = (((66 * r + 129 * g + 25 * b + 128) shr 8) + 16).coerceIn(0, 255).toByte()
                if ((j and 1) == 0 && (i and 1) == 0 && uvIndex + 1 < out.size) {
                    out[uvIndex++] = (((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128).coerceIn(0, 255).toByte()
                    out[uvIndex++] = (((112 * r - 94 * g - 18 * b + 128) shr 8) + 128).coerceIn(0, 255).toByte()
                }
            }
        }
        buf.put(out)
        return out.size
    }
}
