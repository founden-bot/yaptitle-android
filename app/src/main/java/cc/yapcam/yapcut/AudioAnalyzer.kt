package cc.yapcam.yapcut

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteOrder
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Decodes the video's audio track to 16-bit PCM on-device and computes 20ms RMS dBFS buckets. */
object AudioAnalyzer {
    suspend fun analyze(file: File, fallbackDuration: Double, bucketDuration: Double = 0.02): AudioEnvelope =
        withContext(Dispatchers.Default) {
            val extractor = MediaExtractor()
            var codec: MediaCodec? = null
            try {
                extractor.setDataSource(file.absolutePath)
                var audioTrackIndex = -1
                var audioFormat: MediaFormat? = null
                for (i in 0 until extractor.trackCount) {
                    val fmt = extractor.getTrackFormat(i)
                    val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                    if (mime.startsWith("audio/")) {
                        audioTrackIndex = i
                        audioFormat = fmt
                        break
                    }
                }
                if (audioTrackIndex < 0 || audioFormat == null) {
                    return@withContext AudioEnvelope(bucketDuration, max(0.1, fallbackDuration), FloatArray(0))
                }
                extractor.selectTrack(audioTrackIndex)
                val mime = audioFormat.getString(MediaFormat.KEY_MIME)!!
                var sampleRate = if (audioFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                    audioFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                } else 44100
                var channels = if (audioFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                    audioFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                } else 1
                val durationUs = if (audioFormat.containsKey(MediaFormat.KEY_DURATION)) {
                    audioFormat.getLong(MediaFormat.KEY_DURATION)
                } else (fallbackDuration * 1_000_000.0).toLong()
                val durationSec = max(0.1, max(fallbackDuration, durationUs / 1_000_000.0))

                codec = MediaCodec.createDecoderByType(mime)
                codec.configure(audioFormat, null, null, 0)
                codec.start()

                val info = MediaCodec.BufferInfo()
                var inputDone = false
                var outputDone = false
                var eosTries = 0

                var framesPerBucket = max(1, (sampleRate * bucketDuration).toInt())
                val buckets = ArrayList<Float>((durationSec / bucketDuration).toInt() + 16)
                var sumSquares = 0.0
                var framesInBucket = 0

                while (!outputDone) {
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

                    val outIdx = codec.dequeueOutputBuffer(info, 10_000)
                    when {
                        outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (inputDone && ++eosTries > 150) {
                                outputDone = true
                            }
                        }
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            eosTries = 0
                            val outFmt = codec.outputFormat
                            if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                sampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                                framesPerBucket = max(1, (sampleRate * bucketDuration).toInt())
                            }
                            if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                                channels = max(1, outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT))
                            }
                        }
                        outIdx >= 0 -> {
                            eosTries = 0
                            val buf = codec.getOutputBuffer(outIdx)
                            if (buf != null && info.size > 0) {
                                buf.position(info.offset)
                                buf.limit(info.offset + info.size)
                                val shorts = buf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                                val totalShorts = shorts.remaining()
                                val frameCount = totalShorts / channels
                                var idx = 0
                                for (f in 0 until frameCount) {
                                    var frameSq = 0.0
                                    for (c in 0 until channels) {
                                        val s = shorts.get(idx++).toDouble() / 32768.0
                                        frameSq += s * s
                                    }
                                    sumSquares += frameSq / channels
                                    framesInBucket++
                                    if (framesInBucket >= framesPerBucket) {
                                        val rms = sqrt(sumSquares / framesInBucket)
                                        val db = if (rms > 1e-6) (20.0 * log10(rms)).toFloat() else -60f
                                        buckets.add(max(-60f, min(0f, db)))
                                        sumSquares = 0.0
                                        framesInBucket = 0
                                    }
                                }
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                outputDone = true
                            }
                        }
                    }
                }
                if (framesInBucket > 0) {
                    val rms = sqrt(sumSquares / framesInBucket)
                    val db = if (rms > 1e-6) (20.0 * log10(rms)).toFloat() else -60f
                    buckets.add(max(-60f, min(0f, db)))
                }
                android.util.Log.i("Yapcut", "Analyzed ${buckets.size} audio buckets (${durationSec}s)")
                AudioEnvelope(bucketDuration, durationSec, buckets.toFloatArray())
            } finally {
                runCatching { codec?.stop() }
                runCatching { codec?.release() }
                runCatching { extractor.release() }
            }
        }
}
