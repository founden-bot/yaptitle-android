package cc.yapcam.yapsteady

import android.graphics.Bitmap
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Pure-Kotlin on-device video stabilization engine:
 * 1. Decodes upright downsampled luma frames (via MediaCodec Y-plane, with MediaMetadataRetriever fallback).
 * 2. Tracks frame-to-frame camera translation with 2-level pyramidal block matching and parabolic subpixel refinement.
 * 3. Solves a Gaussian-smoothed (or Tripod-locked) camera path with exact zero-black-border auto-zoom in <1 ms.
 */
object SteadyEngine {

    private const val MAX_ANALYSIS_SIDE = 160

    suspend fun analyze(
        file: File,
        durationSeconds: Double,
        onProgress: (Float) -> Unit,
    ): MotionTrack = withContext(Dispatchers.Default) {
        val meta = readVideoMeta(file, durationSeconds)
        val scale = min(1.0, MAX_ANALYSIS_SIDE.toDouble() / max(meta.dispW, meta.dispH).coerceAtLeast(1))
        val workW = max(32, ((meta.dispW * scale) / 2.0).roundToInt() * 2)
        val workH = max(32, ((meta.dispH * scale) / 2.0).roundToInt() * 2)

        val codecTrack = runCatching {
            analyzeWithMediaCodec(file, meta, workW, workH, onProgress)
        }.getOrNull()

        if (codecTrack != null && codecTrack.times.size >= 4) {
            onProgress(1f)
            return@withContext codecTrack
        }

        val fallback = analyzeWithRetriever(file, meta, workW, workH, onProgress)
        onProgress(1f)
        fallback
    }

    private data class VideoMeta(
        val dispW: Int,
        val dispH: Int,
        val rotation: Int,
        val durationSec: Double,
        val fps: Double,
    )

    private fun readVideoMeta(file: File, hintDuration: Double): VideoMeta {
        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(file.path)
            val dur = (mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) / 1000.0
            val w = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val h = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rot = ((mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0) % 360 + 360) % 360
            val turned = rot == 90 || rot == 270
            val dispW = (if (turned) h else w).coerceAtLeast(1)
            val dispH = (if (turned) w else h).coerceAtLeast(1)
            val fps = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)?.toDoubleOrNull()
                ?.takeIf { it > 1.0 && it <= 240.0 } ?: 30.0
            return VideoMeta(dispW, dispH, rot, max(dur, hintDuration).coerceAtLeast(0.1), fps)
        } finally {
            mmr.release()
        }
    }

    private suspend fun analyzeWithMediaCodec(
        file: File,
        meta: VideoMeta,
        workW: Int,
        workH: Int,
        onProgress: (Float) -> Unit,
    ): MotionTrack {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(file.path)
            var trackIndex = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("video/")) {
                    trackIndex = i
                    format = f
                    break
                }
            }
            require(trackIndex >= 0 && format != null) { "No video track" }
            extractor.selectTrack(trackIndex)
            val mime = format.getString(MediaFormat.KEY_MIME)!!
            val fps = runCatching { format.getInteger(MediaFormat.KEY_FRAME_RATE).toDouble() }
                .getOrNull()?.takeIf { it > 1.0 } ?: meta.fps
            format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val times = ArrayList<Double>(256)
            val rawX = ArrayList<Double>(256)
            val rawY = ArrayList<Double>(256)
            var cumX = 0.0
            var cumY = 0.0
            var prevLuma: ByteArray? = null
            var prevCoarse: ByteArray? = null
            val coarseW = workW / 2
            val coarseH = workH / 2

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var frameIndex = 0
            var stallCount = 0

            while (!outputDone && stallCount < 80) {
                coroutineContext.ensureActive()
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        val buf = codec.getInputBuffer(inIdx)!!
                        val sampleSize = extractor.readSampleData(buf, 0)
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(info, 15_000)
                if (outIdx >= 0) {
                    stallCount = 0
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        outputDone = true
                    }
                    if (info.size > 0) {
                        val image = codec.getOutputImage(outIdx)
                        if (image != null) {
                            val luma = downsampleUprightLuma(image, meta.rotation, workW, workH)
                            image.close()
                            val coarse = downsampleHalf(luma, workW, workH)
                            val prev = prevLuma
                            val prevC = prevCoarse
                            if (prev != null && prevC != null) {
                                val (ox, oy) = estimateShift(prev, prevC, luma, coarse, workW, workH, coarseW, coarseH)
                                val dx = ox / workW.toDouble()
                                // Image Y is top-down; GL texture UV Y is bottom-up.
                                val dy = -oy / workH.toDouble()
                                if (abs(dx) < 0.12 && abs(dy) < 0.12) {
                                    cumX += dx
                                    cumY += dy
                                }
                            }
                            val sec = info.presentationTimeUs / 1_000_000.0
                            times.add(sec)
                            rawX.add(cumX)
                            rawY.add(cumY)
                            prevLuma = luma
                            prevCoarse = coarse
                            frameIndex++
                            if (frameIndex % 4 == 0) {
                                onProgress((sec / meta.durationSec).toFloat().coerceIn(0f, 0.98f))
                            }
                        } else {
                            codec.releaseOutputBuffer(outIdx, false)
                            throw IllegalStateException("Decoder did not expose output Image")
                        }
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                } else if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER) {
                    stallCount++
                }
            }

            require(times.size >= 2) { "Too few frames decoded" }
            val actualFps = if (times.last() > times.first() + 0.05) {
                ((times.size - 1) / (times.last() - times.first())).coerceIn(5.0, 120.0)
            } else fps

            return MotionTrack(
                fps = actualFps,
                width = meta.dispW,
                height = meta.dispH,
                times = times.toDoubleArray(),
                rawX = rawX.toDoubleArray(),
                rawY = rawY.toDoubleArray(),
            )
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private suspend fun analyzeWithRetriever(
        file: File,
        meta: VideoMeta,
        workW: Int,
        workH: Int,
        onProgress: (Float) -> Unit,
    ): MotionTrack {
        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(file.path)
            val targetFps = 15.0
            val count = max(8, min(360, (meta.durationSec * targetFps).roundToInt()))
            val stepSec = meta.durationSec / count
            val coarseW = workW / 2
            val coarseH = workH / 2

            val times = ArrayList<Double>(count)
            val rawX = ArrayList<Double>(count)
            val rawY = ArrayList<Double>(count)
            var cumX = 0.0
            var cumY = 0.0
            var prevLuma: ByteArray? = null
            var prevCoarse: ByteArray? = null

            for (i in 0 until count) {
                coroutineContext.ensureActive()
                val sec = i * stepSec
                val bmp = mmr.getScaledFrameAtTime(
                    (sec * 1_000_000.0).toLong(),
                    MediaMetadataRetriever.OPTION_CLOSEST,
                    workW,
                    workH,
                ) ?: continue
                val luma = bitmapToLuma(bmp, workW, workH)
                bmp.recycle()
                val coarse = downsampleHalf(luma, workW, workH)
                val prev = prevLuma
                val prevC = prevCoarse
                if (prev != null && prevC != null) {
                    val (ox, oy) = estimateShift(prev, prevC, luma, coarse, workW, workH, coarseW, coarseH)
                    val dx = ox / workW.toDouble()
                    val dy = -oy / workH.toDouble()
                    if (abs(dx) < 0.12 && abs(dy) < 0.12) {
                        cumX += dx
                        cumY += dy
                    }
                }
                times.add(sec)
                rawX.add(cumX)
                rawY.add(cumY)
                prevLuma = luma
                prevCoarse = coarse
                if (i % 3 == 0) onProgress((i.toFloat() / count).coerceIn(0f, 0.98f))
            }

            require(times.size >= 2) { "Could not read video frames" }
            return MotionTrack(
                fps = targetFps,
                width = meta.dispW,
                height = meta.dispH,
                times = times.toDoubleArray(),
                rawX = rawX.toDoubleArray(),
                rawY = rawY.toDoubleArray(),
            )
        } finally {
            mmr.release()
        }
    }

    /** Extracts the Y plane from a decoded YUV Image, rotates to upright display coordinates, and downsamples. */
    private fun downsampleUprightLuma(image: Image, rotation: Int, dstW: Int, dstH: Int): ByteArray {
        val crop = image.cropRect
        val srcW = crop.width().coerceAtLeast(1)
        val srcH = crop.height().coerceAtLeast(1)
        val plane = image.planes[0]
        val buf = plane.buffer
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        val left = crop.left
        val top = crop.top
        val out = ByteArray(dstW * dstH)

        for (dy in 0 until dstH) {
            val v = (dy + 0.5) / dstH
            val rowOff = dy * dstW
            for (dx in 0 until dstW) {
                val u = (dx + 0.5) / dstW
                val (su, sv) = when (rotation) {
                    90 -> v to (1.0 - u)
                    180 -> (1.0 - u) to (1.0 - v)
                    270 -> (1.0 - v) to u
                    else -> u to v
                }
                val sx = (left + (su * srcW).toInt().coerceIn(0, srcW - 1))
                val sy = (top + (sv * srcH).toInt().coerceIn(0, srcH - 1))
                out[rowOff + dx] = buf.get(sy * rowStride + sx * pixelStride)
            }
        }
        return out
    }

    private fun bitmapToLuma(bmp: Bitmap, dstW: Int, dstH: Int): ByteArray {
        val scaled = if (bmp.width == dstW && bmp.height == dstH) bmp else Bitmap.createScaledBitmap(bmp, dstW, dstH, true)
        val pixels = IntArray(dstW * dstH)
        scaled.getPixels(pixels, 0, dstW, 0, 0, dstW, dstH)
        if (scaled !== bmp) scaled.recycle()
        val out = ByteArray(dstW * dstH)
        for (i in pixels.indices) {
            val c = pixels[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            out[i] = ((77 * r + 150 * g + 29 * b) shr 8).toByte()
        }
        return out
    }

    internal fun downsampleHalf(src: ByteArray, w: Int, h: Int): ByteArray {
        val hw = w / 2
        val hh = h / 2
        val out = ByteArray(hw * hh)
        for (y in 0 until hh) {
            val sy = y * 2
            val r0 = sy * w
            val r1 = (sy + 1) * w
            val dstRow = y * hw
            for (x in 0 until hw) {
                val sx = x * 2
                val sum = (src[r0 + sx].toInt() and 0xFF) +
                    (src[r0 + sx + 1].toInt() and 0xFF) +
                    (src[r1 + sx].toInt() and 0xFF) +
                    (src[r1 + sx + 1].toInt() and 0xFF)
                out[dstRow + x] = (sum shr 2).toByte()
            }
        }
        return out
    }

    /**
     * 2-level pyramidal block matching: finds (ox, oy) in pixels such that cur[y + oy, x + ox] best matches prev[y, x],
     * refined to subpixel precision via 3-point parabolic fit.
     */
    internal fun estimateShift(
        prev: ByteArray,
        prevCoarse: ByteArray,
        cur: ByteArray,
        curCoarse: ByteArray,
        w: Int,
        h: Int,
        cw: Int,
        ch: Int,
    ): Pair<Double, Double> {
        // Level 1 (half-res): search +/- 6 px (= +/- 12 px at full-res, ~7.5% of frame)
        val coarseRange = min(6, min(cw, ch) / 6).coerceAtLeast(2)
        var bestCx = 0
        var bestCy = 0
        var bestCSad = Long.MAX_VALUE
        for (oy in -coarseRange..coarseRange) {
            for (ox in -coarseRange..coarseRange) {
                val sad = blockSad(prevCoarse, curCoarse, cw, ch, ox, oy, coarseRange)
                if (sad < bestCSad) {
                    bestCSad = sad
                    bestCx = ox
                    bestCy = oy
                }
            }
        }

        // Level 0 (full-res): refine +/- 2 px around 2 * coarse estimate
        val cx0 = bestCx * 2
        val cy0 = bestCy * 2
        val margin = (coarseRange * 2 + 3).coerceAtMost(min(w, h) / 4)
        var bestFx = cx0
        var bestFy = cy0
        var bestFSad = Long.MAX_VALUE
        for (oy in (cy0 - 2)..(cy0 + 2)) {
            for (ox in (cx0 - 2)..(cx0 + 2)) {
                val sad = blockSad(prev, cur, w, h, ox, oy, margin)
                if (sad < bestFSad) {
                    bestFSad = sad
                    bestFx = ox
                    bestFy = oy
                }
            }
        }

        // Parabolic subpixel refinement along X and Y independently.
        val left = blockSad(prev, cur, w, h, bestFx - 1, bestFy, margin).toDouble()
        val right = blockSad(prev, cur, w, h, bestFx + 1, bestFy, margin).toDouble()
        val up = blockSad(prev, cur, w, h, bestFx, bestFy - 1, margin).toDouble()
        val down = blockSad(prev, cur, w, h, bestFx, bestFy + 1, margin).toDouble()
        val center = bestFSad.toDouble()

        val subX = parabolicOffset(left, center, right)
        val subY = parabolicOffset(up, center, down)
        return (bestFx + subX) to (bestFy + subY)
    }

    private fun parabolicOffset(m1: Double, c: Double, p1: Double): Double {
        val denom = 2.0 * (m1 - 2.0 * c + p1)
        if (denom <= 1e-6) return 0.0
        return ((m1 - p1) / denom).coerceIn(-0.5, 0.5)
    }

    private fun blockSad(prev: ByteArray, cur: ByteArray, w: Int, h: Int, ox: Int, oy: Int, margin: Int): Long {
        val x0 = max(margin, (w * 0.15).toInt())
        val x1 = min(w - margin, (w * 0.85).toInt())
        val y0 = max(margin, (h * 0.15).toInt())
        val y1 = min(h - margin, (h * 0.85).toInt())
        if (x1 <= x0 || y1 <= y0) return Long.MAX_VALUE
        var sad = 0L
        var y = y0
        while (y < y1) {
            val pRow = y * w
            val cRow = (y + oy) * w + ox
            var x = x0
            while (x < x1) {
                val d = (cur[cRow + x].toInt() and 0xFF) - (prev[pRow + x].toInt() and 0xFF)
                sad += if (d < 0) -d else d
                x += 2
            }
            y += 2
        }
        return sad
    }

    /**
     * Solves smoothed trajectory, zero-black-border soft-clamped shifts, exact zoom,
     * measured shake reduction %, and 48-point waveform arrays in under 1 ms.
     */
    fun solve(track: MotionTrack, settings: SteadySettings): StabilizationPlan {
        val n = track.times.size
        if (n < 2) return StabilizationPlan.IDENTITY

        val s = settings.smoothness.toDouble().coerceIn(0.05, 1.0)
        val maxZoom = settings.maxZoom.toDouble().coerceIn(1.04, 1.40)
        val radius = max(2, (3.0 + s * 36.0).roundToInt())
        val sigma = max(1.2, radius * 0.48)

        val gaussX = gaussianSmooth(track.rawX, radius, sigma)
        val gaussY = gaussianSmooth(track.rawY, radius, sigma)

        val targetX = DoubleArray(n)
        val targetY = DoubleArray(n)
        if (settings.lockFrame) {
            var sumX = 0.0
            var sumY = 0.0
            for (i in 0 until n) {
                sumX += track.rawX[i]
                sumY += track.rawY[i]
            }
            val meanX = sumX / n
            val meanY = sumY / n
            val lockBlend = 0.88
            for (i in 0 until n) {
                targetX[i] = meanX * lockBlend + gaussX[i] * (1.0 - lockBlend)
                targetY[i] = meanY * lockBlend + gaussY[i] * (1.0 - lockBlend)
            }
        } else {
            System.arraycopy(gaussX, 0, targetX, 0, n)
            System.arraycopy(gaussY, 0, targetY, 0, n)
        }

        val safety = 1.02
        val maxShift = max(0.005, (maxZoom - 1.0) / (2.0 * safety))

        val shiftX = DoubleArray(n)
        val shiftY = DoubleArray(n)
        var peakShift = 0.0

        for (i in 0 until n) {
            val rawCorrX = targetX[i] - track.rawX[i]
            val rawCorrY = targetY[i] - track.rawY[i]
            val cx = if (abs(rawCorrX) > maxShift * 0.85) maxShift * tanh(rawCorrX / maxShift) else rawCorrX
            val cy = if (abs(rawCorrY) > maxShift * 0.85) maxShift * tanh(rawCorrY / maxShift) else rawCorrY
            shiftX[i] = cx
            shiftY[i] = cy
            peakShift = max(peakShift, max(abs(cx), abs(cy)))
        }

        val requiredZoom = 1.0 + 2.0 * peakShift * safety
        val finalZoom = min(maxZoom, max(1.02, requiredZoom)).toFloat()

        val stabX = DoubleArray(n) { track.rawX[it] + shiftX[it] }
        val stabY = DoubleArray(n) { track.rawY[it] + shiftY[it] }
        val rawJitter = secondDiffRMS(track.rawX, track.rawY)
        val stabJitter = secondDiffRMS(stabX, stabY)
        val reduction = if (rawJitter > 1e-6) {
            ((1.0 - stabJitter / rawJitter).coerceIn(0.0, 0.98) * 100.0).roundToInt()
        } else 0

        val (rawWave, smoothWave) = makeWaves(track.rawX, track.rawY, stabX, stabY, 48)
        return StabilizationPlan(
            times = track.times,
            shiftX = shiftX,
            shiftY = shiftY,
            zoom = finalZoom,
            shakeReductionPercent = reduction,
            rawWave = rawWave,
            smoothWave = smoothWave,
        )
    }

    private fun gaussianSmooth(values: DoubleArray, radius: Int, sigma: Double): DoubleArray {
        val n = values.size
        val weights = DoubleArray(radius + 1) { k -> exp(-(k * k) / (2.0 * sigma * sigma)) }
        val out = DoubleArray(n)
        for (i in 0 until n) {
            var acc = values[i] * weights[0]
            var wSum = weights[0]
            for (k in 1..radius) {
                val w = weights[k]
                val lo = max(0, i - k)
                val hi = min(n - 1, i + k)
                acc += (values[lo] + values[hi]) * w
                wSum += 2.0 * w
            }
            out[i] = acc / wSum
        }
        return out
    }

    private fun secondDiffRMS(x: DoubleArray, y: DoubleArray): Double {
        val n = x.size
        if (n < 3) return 0.0
        var sumSq = 0.0
        for (i in 1 until n - 1) {
            val ddx = x[i + 1] - 2.0 * x[i] + x[i - 1]
            val ddy = y[i + 1] - 2.0 * y[i] + y[i - 1]
            sumSq += ddx * ddx + ddy * ddy
        }
        return sqrt(sumSq / (n - 2))
    }

    private fun makeWaves(
        rawX: DoubleArray,
        rawY: DoubleArray,
        stabX: DoubleArray,
        stabY: DoubleArray,
        count: Int,
    ): Pair<FloatArray, FloatArray> {
        val n = rawX.size
        if (n < 2) return FloatArray(count) to FloatArray(count)
        val rawCombined = DoubleArray(n) { (rawY[it] + 0.5 * rawX[it]) }
        val stabCombined = DoubleArray(n) { (stabY[it] + 0.5 * stabX[it]) }
        val first = rawCombined[0]
        val last = rawCombined[n - 1]
        var maxAbs = 1e-4
        val rawDet = DoubleArray(n)
        val stabDet = DoubleArray(n)
        for (i in 0 until n) {
            val trend = first + (last - first) * (i.toDouble() / (n - 1))
            rawDet[i] = rawCombined[i] - trend
            stabDet[i] = stabCombined[i] - trend
            maxAbs = max(maxAbs, max(abs(rawDet[i]), abs(stabDet[i])))
        }
        val rawOut = FloatArray(count)
        val stabOut = FloatArray(count)
        for (k in 0 until count) {
            val pos = k.toDouble() * (n - 1) / (count - 1)
            val idx = pos.toInt().coerceIn(0, n - 2)
            val frac = pos - idx
            val rv = rawDet[idx] + (rawDet[idx + 1] - rawDet[idx]) * frac
            val sv = stabDet[idx] + (stabDet[idx + 1] - stabDet[idx]) * frac
            rawOut[k] = (rv / maxAbs).toFloat().coerceIn(-1f, 1f)
            stabOut[k] = (sv / maxAbs).toFloat().coerceIn(-1f, 1f)
        }
        return rawOut to stabOut
    }
}
