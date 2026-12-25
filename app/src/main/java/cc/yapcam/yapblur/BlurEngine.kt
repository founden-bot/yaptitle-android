package cc.yapcam.yapblur

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** On-device face detection (bundled ML Kit model) and multi-face tracking across video frames. */
object BlurEngine {

    private fun createDetector() = FaceDetection.getClient(
        FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setMinFaceSize(0.06f)
            .build(),
    )

    fun loadOrientedPhoto(file: File, maxDimension: Int = 0): Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, opts)
        if (opts.outWidth <= 0 || opts.outHeight <= 0) return null
        val sampleSize = if (maxDimension > 0) {
            var s = 1
            while (max(opts.outWidth / s, opts.outHeight / s) > maxDimension * 2) s *= 2
            s
        } else 1
        val raw = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sampleSize }) ?: return null
        val exif = runCatching { ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
            .getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        val matrix = Matrix()
        when (exif) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
        }
        val oriented = if (!matrix.isIdentity) {
            Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true).also { if (it !== raw) raw.recycle() }
        } else raw
        if (maxDimension > 0 && max(oriented.width, oriented.height) > maxDimension) {
            val scale = maxDimension.toFloat() / max(oriented.width, oriented.height).toFloat()
            val resized = Bitmap.createScaledBitmap(
                oriented,
                max(1, (oriented.width * scale).roundToInt()),
                max(1, (oriented.height * scale).roundToInt()),
                true,
            )
            if (resized !== oriented) oriented.recycle()
            return resized
        }
        return oriented
    }

    suspend fun analyzePhoto(file: File, folder: File): List<BlurTrack> = withContext(Dispatchers.IO) {
        val bmp = loadOrientedPhoto(file, maxDimension = 1280) ?: return@withContext emptyList()
        val detector = createDetector()
        try {
            val faces = detect(detector, bmp)
            val boxes = faces.map { f ->
                val b = f.boundingBox
                NormalizedRect(
                    x = b.left.toDouble() / bmp.width,
                    y = b.top.toDouble() / bmp.height,
                    width = b.width().toDouble() / bmp.width,
                    height = b.height().toDouble() / bmp.height,
                ).clamped()
            }.sortedBy { it.centerX }

            boxes.mapIndexed { idx, box ->
                val id = UUID.randomUUID().toString()
                val thumbName = "face-$id.jpg"
                saveThumbnail(bmp, box.expandedForFace(), File(folder, thumbName))
                BlurTrack(
                    id = id,
                    kind = BlurTrack.Kind.FACE,
                    number = idx + 1,
                    enabled = true,
                    shape = BlurShape.OVAL,
                    fixed = true,
                    samples = listOf(KeyRect(0.0, box)),
                    thumbnail = thumbName,
                )
            }
        } finally {
            detector.close()
            bmp.recycle()
        }
    }

    suspend fun analyzeVideo(
        file: File,
        folder: File,
        durationSec: Double,
        progress: (Double) -> Unit,
    ): List<BlurTrack> = withContext(Dispatchers.IO) {
        val detector = createDetector()
        val retriever = MediaMetadataRetriever()
        data class WorkingTrack(
            val id: String = UUID.randomUUID().toString(),
            val samples: MutableList<KeyRect> = mutableListOf(),
            var bestArea: Double = 0.0,
            var bestThumb: Bitmap? = null,
        )
        val working = mutableListOf<WorkingTrack>()
        try {
            retriever.setDataSource(file.path)
            val rawW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 720
            val rawH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 1280
            val rot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            val uprightW = if (rot % 180 != 0) rawH else rawW
            val uprightH = if (rot % 180 != 0) rawW else rawH
            val scale = min(1.0, 540.0 / max(uprightW, uprightH).coerceAtLeast(1))
            val dstW = max(16, (uprightW * scale).roundToInt())
            val dstH = max(16, (uprightH * scale).roundToInt())

            val interval = when {
                durationSec <= 25.0 -> 0.25
                durationSec <= 90.0 -> 0.35
                else -> 0.5
            }
            val totalSteps = max(1, (durationSec / interval).toInt() + 1)
            var t = 0.0
            var step = 0
            while (t <= durationSec + 0.02) {
                val us = (min(t, max(0.0, durationSec - 0.04)) * 1_000_000.0).toLong()
                val frame = retriever.getScaledFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST, dstW, dstH)
                    ?: retriever.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                if (frame != null) {
                    val detections = try {
                        detect(detector, frame).map { f ->
                            val b = f.boundingBox
                            NormalizedRect(
                                x = b.left.toDouble() / frame.width,
                                y = b.top.toDouble() / frame.height,
                                width = b.width().toDouble() / frame.width,
                                height = b.height().toDouble() / frame.height,
                            ).clamped()
                        }.filter { it.area >= 0.0008 }
                    } catch (e: CancellationException) {
                        frame.recycle(); throw e
                    } catch (_: Exception) {
                        emptyList()
                    }

                    val used = HashSet<Int>()
                    for (box in detections) {
                        var bestIdx = -1
                        var bestScore = 0.0
                        for (i in working.indices) {
                            if (i in used) continue
                            val prev = working[i].samples.lastOrNull() ?: continue
                            val dt = t - prev.time
                            if (dt > 2.0) continue
                            val iou = box.iou(prev.rect)
                            val dist = hypot(box.centerX - prev.rect.centerX, box.centerY - prev.rect.centerY)
                            val maxDist = min(0.32, max(0.14, max(box.width, prev.rect.width) * 1.6) * (1.0 + min(1.0, dt)))
                            if (iou > 0.05 || dist < maxDist) {
                                val score = iou * 2.0 + max(0.0, 1.0 - dist / maxDist)
                                if (score > bestScore) {
                                    bestScore = score
                                    bestIdx = i
                                }
                            }
                        }
                        if (bestIdx >= 0) {
                            used.add(bestIdx)
                            val tr = working[bestIdx]
                            tr.samples.add(KeyRect(t, box))
                            if (box.area > tr.bestArea || tr.bestThumb == null) {
                                tr.bestArea = box.area
                                tr.bestThumb?.recycle()
                                tr.bestThumb = cropThumb(frame, box.expandedForFace())
                            }
                        } else {
                            working.add(
                                WorkingTrack(
                                    samples = mutableListOf(KeyRect(t, box)),
                                    bestArea = box.area,
                                    bestThumb = cropThumb(frame, box.expandedForFace()),
                                ),
                            )
                            used.add(working.lastIndex)
                        }
                    }
                    frame.recycle()
                }
                step++
                progress(min(0.98, step.toDouble() / totalSteps))
                t += interval
            }

            val filtered = working.filter { step <= 3 || it.samples.size >= 2 }
            val kept = (filtered.ifEmpty { working }).sortedBy { it.samples.firstOrNull()?.rect?.centerX ?: 0.0 }
            val out = kept.mapIndexed { idx, tr ->
                var thumbName: String? = null
                tr.bestThumb?.let { bmp ->
                    val name = "face-${tr.id}.jpg"
                    runCatching { File(folder, name).outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) } }
                    thumbName = name
                }
                BlurTrack(
                    id = tr.id,
                    kind = BlurTrack.Kind.FACE,
                    number = idx + 1,
                    enabled = true,
                    shape = BlurShape.OVAL,
                    fixed = false,
                    samples = tr.samples.toList(),
                    thumbnail = thumbName,
                )
            }
            progress(1.0)
            out
        } finally {
            working.forEach { it.bestThumb?.recycle() }
            detector.close()
            retriever.release()
        }
    }

    private suspend fun detect(
        detector: com.google.mlkit.vision.face.FaceDetector,
        bitmap: Bitmap,
    ): List<com.google.mlkit.vision.face.Face> = suspendCancellableCoroutine { cont ->
        detector.process(InputImage.fromBitmap(bitmap, 0))
            .addOnSuccessListener { if (cont.isActive) cont.resume(it) }
            .addOnFailureListener { if (cont.isActive) cont.resumeWithException(it) }
    }

    private fun cropThumb(source: Bitmap, box: NormalizedRect): Bitmap? {
        val cx = (box.centerX * source.width).roundToInt()
        val cy = (box.centerY * source.height).roundToInt()
        val side = max(16, (max(box.width * source.width, box.height * source.height)).roundToInt())
        val left = (cx - side / 2).coerceIn(0, max(0, source.width - 1))
        val top = (cy - side / 2).coerceIn(0, max(0, source.height - 1))
        val w = min(side, source.width - left).coerceAtLeast(1)
        val h = min(side, source.height - top).coerceAtLeast(1)
        val crop = Bitmap.createBitmap(source, left, top, w, h)
        val scaled = Bitmap.createScaledBitmap(crop, 160, 160, true)
        if (scaled !== crop) crop.recycle()
        return scaled
    }

    private fun saveThumbnail(source: Bitmap, box: NormalizedRect, out: File) {
        val thumb = cropThumb(source, box) ?: return
        runCatching { out.outputStream().use { thumb.compress(Bitmap.CompressFormat.JPEG, 85, it) } }
        thumb.recycle()
    }
}
