package cc.yapcam.yapmask

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * On-device ML Kit Selfie Segmentation engine for Yapmask.
 * Produces compact 128x128 alpha mattes for videos (at ~8 fps) and high-res mattes for photos.
 */
object MaskEngine {
    const val MASK_SIZE = 128

    suspend fun analyzeVideo(
        file: File,
        durationSec: Double,
        onProgress: (Float) -> Unit,
    ): MaskTimeline = withContext(Dispatchers.IO) {
        val options = SelfieSegmenterOptions.Builder()
            .setDetectorMode(SelfieSegmenterOptions.STREAM_MODE)
            .build()
        val segmenter = Segmentation.getClient(options)
        val retriever = MediaMetadataRetriever()
        val samples = ArrayList<MaskSample>()
        try {
            retriever.setDataSource(file.path)
            val total = max(durationSec, 0.2)
            // Cap sample count cleanly for long clips while keeping ~8 fps on short talking-head videos.
            val step = max(0.125, total / 180.0)
            val times = ArrayList<Double>()
            var t = 0.0
            while (t < total) {
                times += t
                t += step
            }
            if (times.isEmpty()) times += 0.0

            val rawW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 480
            val rawH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 640
            val scale = min(1.0, 384.0 / max(rawW, rawH).toDouble())
            val sw = max(64, (rawW * scale).roundToInt())
            val sh = max(64, (rawH * scale).roundToInt())

            for ((idx, sec) in times.withIndex()) {
                coroutineContext.ensureActive()
                val frame = retriever.getScaledFrameAtTime(
                    (sec * 1_000_000.0).toLong(),
                    MediaMetadataRetriever.OPTION_CLOSEST,
                    sw,
                    sh,
                ) ?: retriever.getFrameAtTime((sec * 1_000_000.0).toLong(), MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                if (frame != null) {
                    val sample = segmentFrame(segmenter, frame, sec)
                    frame.recycle()
                    if (sample != null) samples += sample
                }
                onProgress(((idx + 1).toFloat() / times.size.toFloat()).coerceIn(0f, 1f))
            }
        } finally {
            retriever.release()
            segmenter.close()
        }
        MaskTimeline(samples)
    }

    suspend fun analyzePhoto(file: File): MaskTimeline = withContext(Dispatchers.IO) {
        val options = SelfieSegmenterOptions.Builder()
            .setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE)
            .build()
        val segmenter = Segmentation.getClient(options)
        try {
            val bmp = loadOrientedPhoto(file, maxDimension = 768) ?: return@withContext MaskTimeline(emptyList())
            val sample = segmentFrame(segmenter, bmp, 0.0)
            bmp.recycle()
            MaskTimeline(listOfNotNull(sample))
        } finally {
            segmenter.close()
        }
    }

    private fun segmentFrame(
        segmenter: com.google.mlkit.vision.segmentation.Segmenter,
        bitmap: Bitmap,
        timeSec: Double,
    ): MaskSample? {
        val input = InputImage.fromBitmap(bitmap, 0)
        val result = runCatching { Tasks.await(segmenter.process(input), 20, TimeUnit.SECONDS) }.getOrNull() ?: return null
        val mw = result.width
        val mh = result.height
        val buf = result.buffer
        buf.rewind()
        val outW = MASK_SIZE
        val outH = MASK_SIZE
        val bytes = ByteArray(outW * outH)
        // Downsample or resample float confidence buffer [0..1] into compact 128x128 U8 alpha grid.
        val floats = FloatArray(mw * mh)
        buf.asFloatBuffer().get(floats)
        for (y in 0 until outH) {
            val sy = ((y + 0.5f) * mh / outH).toInt().coerceIn(0, mh - 1)
            val rowOff = sy * mw
            val dstOff = y * outW
            for (x in 0 until outW) {
                val sx = ((x + 0.5f) * mw / outW).toInt().coerceIn(0, mw - 1)
                val v = floats[rowOff + sx].coerceIn(0f, 1f)
                bytes[dstOff + x] = (v * 255f).roundToInt().toByte()
            }
        }
        return MaskSample(timeSec, outW, outH, bytes)
    }

    fun loadOrientedPhoto(file: File, maxDimension: Int): Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, opts)
        if (opts.outWidth <= 0 || opts.outHeight <= 0) return null
        var inSample = 1
        if (maxDimension > 0) {
            val longest = max(opts.outWidth, opts.outHeight)
            while (longest / (inSample * 2) >= maxDimension) inSample *= 2
        }
        val dec = BitmapFactory.Options().apply { inSampleSize = inSample }
        var bmp = BitmapFactory.decodeFile(file.path, dec) ?: return null
        val rot = runCatching {
            when (ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        }.getOrDefault(0f)
        if (rot != 0f) {
            val m = Matrix().apply { postRotate(rot) }
            val rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
            if (rotated !== bmp) bmp.recycle()
            bmp = rotated
        }
        if (maxDimension > 0 && max(bmp.width, bmp.height) > maxDimension) {
            val ratio = maxDimension.toFloat() / max(bmp.width, bmp.height).toFloat()
            val scaled = Bitmap.createScaledBitmap(bmp, max(1, (bmp.width * ratio).roundToInt()), max(1, (bmp.height * ratio).roundToInt()), true)
            if (scaled !== bmp) bmp.recycle()
            bmp = scaled
        }
        return bmp
    }
}
