package cc.yapcam.yapaudio

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.FileProvider
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class NoAudioTrackException : Exception("No audio track found")

data class AudioInspection(
    val durationSec: Double,
    val sampleRate: Int,
    val channels: Int,
    val waveform: List<Float>,
)

data class ExtractionResult(
    val fileName: String,
    val shareUri: Uri,
    val mime: String,
    val bytes: Long,
    val durationSec: Double,
)

object AudioEngine {
    private const val TAG = "Yapaudio"
    private const val FADE_SECONDS = 0.6

    fun inspect(file: File, fallbackSeconds: Double = 0.0, bins: Int = 64): AudioInspection {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.absolutePath)
            val trackIndex = findAudioTrack(extractor)
            if (trackIndex < 0) throw NoAudioTrackException()
            val format = extractor.getTrackFormat(trackIndex)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: throw NoAudioTrackException()
            val sampleRate = format.getIntegerOrDefault(MediaFormat.KEY_SAMPLE_RATE, 44100)
            val channels = format.getIntegerOrDefault(MediaFormat.KEY_CHANNEL_COUNT, 2).coerceIn(1, 2)
            val durUs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else (fallbackSeconds * 1_000_000.0).toLong()
            val durationSec = max(durUs / 1_000_000.0, fallbackSeconds)

            val peaks = runCatching { decodeWaveformPeaks(file, trackIndex, format, mime, durUs, bins) }
                .getOrElse { List(bins) { i -> (0.22f + 0.55f * abs(kotlin.math.sin(i * 0.45)).toFloat()).coerceIn(0.12f, 0.92f) } }
            return AudioInspection(durationSec, sampleRate, channels, peaks)
        } finally {
            runCatching { extractor.release() }
        }
    }

    fun extract(
        context: Context,
        sourceFile: File,
        title: String,
        format: AudioFormat,
        bitrateKbps: Int,
        trimStartSec: Double,
        trimEndSec: Double,
        fadeEnabled: Boolean,
        normalizeEnabled: Boolean,
        onProgress: (Float) -> Unit = {},
    ): ExtractionResult {
        val tmpDir = File(context.cacheDir, "tmp").apply { mkdirs() }
        val pcmFile = File(tmpDir, "pcm-${System.currentTimeMillis()}.raw")
        val savedDir = File(context.cacheDir, "saved").apply { mkdirs() }
        val safeTitle = title.replace(Regex("[^A-Za-z0-9._-]+"), "_").trim('_').ifEmpty { "audio" }.take(40)
        val outName = "${safeTitle}_${System.currentTimeMillis() % 10000}.${format.ext}"
        val shareFile = File(savedDir, outName)

        try {
            onProgress(0.05f)
            val decoded = decodeTrimmedPcm(
                sourceFile = sourceFile,
                pcmOut = pcmFile,
                startSec = trimStartSec,
                endSec = trimEndSec,
                onProgress = { p -> onProgress(0.05f + 0.45f * p) },
            )
            if (decoded.totalFrames <= 0) error("empty audio")

            val gain = if (normalizeEnabled) AudioModel.computeNormalizeGain(decoded.peak) else 1.0f
            val fadeFrames = if (fadeEnabled) (FADE_SECONDS * decoded.sampleRate).roundToInt() else 0

            if (format == AudioFormat.WAV) {
                writeWav(pcmFile, shareFile, decoded, gain, fadeFrames) { p -> onProgress(0.50f + 0.45f * p) }
            } else {
                encodeM4a(pcmFile, shareFile, decoded, bitrateKbps, gain, fadeFrames) { p -> onProgress(0.50f + 0.45f * p) }
            }

            saveToMusicCollection(context, shareFile, outName, format.mime)
            onProgress(1.0f)

            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", shareFile)
            val dur = decoded.totalFrames.toDouble() / decoded.sampleRate.toDouble()
            Log.i(TAG, "extracted ${format.id} file=$outName bytes=${shareFile.length()} dur=${"%.2f".format(dur)} sr=${decoded.sampleRate} ch=${decoded.channels}")
            return ExtractionResult(
                fileName = outName,
                shareUri = uri,
                mime = format.mime,
                bytes = shareFile.length(),
                durationSec = dur,
            )
        } finally {
            runCatching { pcmFile.delete() }
        }
    }

    private data class DecodedPcm(
        val sampleRate: Int,
        val channels: Int,
        val totalFrames: Int,
        val peak: Float,
    )

    private fun decodeTrimmedPcm(
        sourceFile: File,
        pcmOut: File,
        startSec: Double,
        endSec: Double,
        onProgress: (Float) -> Unit,
    ): DecodedPcm {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        try {
            extractor.setDataSource(sourceFile.absolutePath)
            val trackIndex = findAudioTrack(extractor)
            if (trackIndex < 0) throw NoAudioTrackException()
            extractor.selectTrack(trackIndex)

            val trackFormat = extractor.getTrackFormat(trackIndex)
            val mime = trackFormat.getString(MediaFormat.KEY_MIME) ?: throw NoAudioTrackException()
            var sampleRate = trackFormat.getIntegerOrDefault(MediaFormat.KEY_SAMPLE_RATE, 44100)
            var channels = trackFormat.getIntegerOrDefault(MediaFormat.KEY_CHANNEL_COUNT, 2).coerceAtLeast(1)
            val startUs = (startSec.coerceAtLeast(0.0) * 1_000_000.0).toLong()
            val endUs = (endSec.coerceAtLeast(startSec + 0.1) * 1_000_000.0).toLong()
            val spanUs = max(1L, endUs - startUs)

            if (startUs > 0L) {
                extractor.seekTo(max(0L, startUs - 500_000L), MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            }

            decoder = MediaCodec.createDecoderByType(mime).apply {
                configure(trackFormat, null, null, 0)
                start()
            }

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var peak = 0f
            var totalFrames = 0
            val outChannels = min(channels, 2)

            BufferedOutputStream(FileOutputStream(pcmOut), 65536).use { out ->
                while (!outputDone) {
                    if (!inputDone) {
                        val inIndex = decoder.dequeueInputBuffer(10_000)
                        if (inIndex >= 0) {
                            val inBuf = decoder.getInputBuffer(inIndex)!!
                            val sampleSize = extractor.readSampleData(inBuf, 0)
                            val sampleTime = extractor.sampleTime
                            if (sampleSize < 0 || sampleTime > endUs + 250_000L) {
                                decoder.queueInputBuffer(inIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                decoder.queueInputBuffer(inIndex, 0, sampleSize, sampleTime, extractor.sampleFlags)
                                extractor.advance()
                            }
                        }
                    }

                    val outIndex = decoder.dequeueOutputBuffer(info, 10_000)
                    when {
                        outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val fmt = decoder.outputFormat
                            sampleRate = fmt.getIntegerOrDefault(MediaFormat.KEY_SAMPLE_RATE, sampleRate)
                            channels = fmt.getIntegerOrDefault(MediaFormat.KEY_CHANNEL_COUNT, channels).coerceAtLeast(1)
                        }
                        outIndex >= 0 -> {
                            val outBuf = decoder.getOutputBuffer(outIndex)
                            if (outBuf != null && info.size > 0) {
                                val bytesPerFrame = channels * 2
                                val frameCount = info.size / bytesPerFrame
                                val bufStartUs = info.presentationTimeUs
                                val bufDurUs = (frameCount * 1_000_000L) / max(1, sampleRate)
                                val bufEndUs = bufStartUs + bufDurUs

                                if (bufEndUs >= startUs && bufStartUs <= endUs) {
                                    outBuf.position(info.offset)
                                    outBuf.limit(info.offset + info.size)
                                    val chunk = ByteArray(info.size)
                                    outBuf.get(chunk)
                                    val shorts = ShortArray(chunk.size / 2)
                                    ByteBuffer.wrap(chunk).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shorts)

                                    val firstFrame = if (bufStartUs < startUs) {
                                        (((startUs - bufStartUs) * sampleRate) / 1_000_000L).toInt().coerceIn(0, frameCount)
                                    } else 0
                                    val lastFrame = if (bufEndUs > endUs) {
                                        (((endUs - bufStartUs) * sampleRate) / 1_000_000L).toInt().coerceIn(firstFrame, frameCount)
                                    } else frameCount

                                    if (lastFrame > firstFrame) {
                                        val keepFrames = lastFrame - firstFrame
                                        val outBytes = ByteArray(keepFrames * outChannels * 2)
                                        val bb = ByteBuffer.wrap(outBytes).order(ByteOrder.LITTLE_ENDIAN)
                                        for (f in firstFrame until lastFrame) {
                                            val base = f * channels
                                            for (c in 0 until outChannels) {
                                                val s = shorts[base + min(c, channels - 1)]
                                                val norm = abs(s.toInt()) / 32768.0f
                                                if (norm > peak) peak = norm
                                                bb.putShort(s)
                                            }
                                        }
                                        out.write(outBytes)
                                        totalFrames += keepFrames
                                    }
                                }
                                val progress = ((bufEndUs - startUs).toFloat() / spanUs.toFloat()).coerceIn(0f, 1f)
                                onProgress(progress)
                            }
                            decoder.releaseOutputBuffer(outIndex, false)
                            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                outputDone = true
                            }
                        }
                    }
                }
            }
            return DecodedPcm(sampleRate = sampleRate, channels = outChannels, totalFrames = totalFrames, peak = peak)
        } finally {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun decodeWaveformPeaks(
        file: File,
        trackIndex: Int,
        trackFormat: MediaFormat,
        mime: String,
        durUs: Long,
        bins: Int,
    ): List<Float> {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        try {
            extractor.setDataSource(file.absolutePath)
            extractor.selectTrack(trackIndex)
            val sampleRate = trackFormat.getIntegerOrDefault(MediaFormat.KEY_SAMPLE_RATE, 44100)
            var channels = trackFormat.getIntegerOrDefault(MediaFormat.KEY_CHANNEL_COUNT, 2).coerceAtLeast(1)
            val peakBins = FloatArray(bins)

            decoder = MediaCodec.createDecoderByType(mime).apply {
                configure(trackFormat, null, null, 0)
                start()
            }

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            val maxSamplesPerBin = max(1L, durUs / max(1, bins))
            var packetCount = 0

            while (!outputDone && packetCount < 4000) {
                if (!inputDone) {
                    val inIdx = decoder.dequeueInputBuffer(5_000)
                    if (inIdx >= 0) {
                        val buf = decoder.getInputBuffer(inIdx)!!
                        val sz = extractor.readSampleData(buf, 0)
                        if (sz < 0) {
                            decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(inIdx, 0, sz, extractor.sampleTime, extractor.sampleFlags)
                            extractor.advance()
                            packetCount++
                        }
                    }
                }
                val outIdx = decoder.dequeueOutputBuffer(info, 5_000)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        channels = decoder.outputFormat.getIntegerOrDefault(MediaFormat.KEY_CHANNEL_COUNT, channels).coerceAtLeast(1)
                    }
                    outIdx >= 0 -> {
                        val outBuf = decoder.getOutputBuffer(outIdx)
                        if (outBuf != null && info.size > 0) {
                            val binIdx = if (durUs > 0L) {
                                ((info.presentationTimeUs * bins) / durUs).toInt().coerceIn(0, bins - 1)
                            } else {
                                (packetCount * bins / max(1, 4000)).coerceIn(0, bins - 1)
                            }
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            val chunk = ByteArray(info.size)
                            outBuf.get(chunk)
                            val shorts = ShortArray(chunk.size / 2)
                            ByteBuffer.wrap(chunk).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shorts)
                            var p = peakBins[binIdx]
                            val stride = max(1, shorts.size / 64)
                            var i = 0
                            while (i < shorts.size) {
                                val v = abs(shorts[i].toInt()) / 32768.0f
                                if (v > p) p = v
                                i += stride
                            }
                            peakBins[binIdx] = p
                        }
                        decoder.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true
                    }
                }
            }
            return AudioModel.downsamplePeaks(peakBins, bins)
        } finally {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun writeWav(
        pcmFile: File,
        outFile: File,
        decoded: DecodedPcm,
        gain: Float,
        fadeFrames: Int,
        onProgress: (Float) -> Unit,
    ) {
        val dataBytes = decoded.totalFrames.toLong() * decoded.channels * 2L
        BufferedOutputStream(FileOutputStream(outFile), 65536).use { out ->
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
                put("RIFF".toByteArray(Charsets.US_ASCII))
                putInt((36L + dataBytes).toInt())
                put("WAVE".toByteArray(Charsets.US_ASCII))
                put("fmt ".toByteArray(Charsets.US_ASCII))
                putInt(16)
                putShort(1) // PCM
                putShort(decoded.channels.toShort())
                putInt(decoded.sampleRate)
                putInt(decoded.sampleRate * decoded.channels * 2)
                putShort((decoded.channels * 2).toShort())
                putShort(16)
                put("data".toByteArray(Charsets.US_ASCII))
                putInt(dataBytes.toInt())
            }.array()
            out.write(header)

            val frameSize = decoded.channels * 2
            val buf = ByteArray(frameSize * 2048)
            var frameCursor = 0
            FileInputStream(pcmFile).use { input ->
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    val frames = read / frameSize
                    processPcmInPlace(buf, frames, decoded.channels, frameCursor, decoded.totalFrames, gain, fadeFrames)
                    out.write(buf, 0, frames * frameSize)
                    frameCursor += frames
                    onProgress((frameCursor.toFloat() / max(1, decoded.totalFrames)).coerceIn(0f, 1f))
                }
            }
        }
        // Fix header if exact frame count differed slightly
        RandomAccessFile(outFile, "rw").use { raf ->
            val totalLen = raf.length()
            val pcmLen = (totalLen - 44L).coerceAtLeast(0L)
            val b4 = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN)
            raf.seek(4)
            b4.putInt((36L + pcmLen).toInt()); raf.write(b4.array())
            raf.seek(40)
            b4.clear(); b4.putInt(pcmLen.toInt()); raf.write(b4.array())
        }
    }

    private fun encodeM4a(
        pcmFile: File,
        outFile: File,
        decoded: DecodedPcm,
        bitrateKbps: Int,
        gain: Float,
        fadeFrames: Int,
        onProgress: (Float) -> Unit,
    ) {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, decoded.sampleRate, decoded.channels).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrateKbps * 1000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
        }
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        try {
            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
                configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                start()
            }
            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            val frameSize = decoded.channels * 2
            val readBuf = ByteArray(frameSize * 1024)
            val info = MediaCodec.BufferInfo()
            var trackIndex = -1
            var inputDone = false
            var outputDone = false
            var frameCursor = 0
            var lastPtsUs = -1L

            FileInputStream(pcmFile).use { input ->
                while (!outputDone) {
                    if (!inputDone) {
                        val inIdx = encoder.dequeueInputBuffer(10_000)
                        if (inIdx >= 0) {
                            val inBuf = encoder.getInputBuffer(inIdx)!!
                            val maxBytes = min(readBuf.size, (inBuf.capacity() / frameSize) * frameSize)
                            val read = input.read(readBuf, 0, maxBytes)
                            if (read <= 0) {
                                val ptsUs = (frameCursor.toLong() * 1_000_000L) / max(1, decoded.sampleRate)
                                encoder.queueInputBuffer(inIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                val frames = read / frameSize
                                processPcmInPlace(readBuf, frames, decoded.channels, frameCursor, decoded.totalFrames, gain, fadeFrames)
                                inBuf.clear()
                                inBuf.put(readBuf, 0, frames * frameSize)
                                val ptsUs = (frameCursor.toLong() * 1_000_000L) / max(1, decoded.sampleRate)
                                encoder.queueInputBuffer(inIdx, 0, frames * frameSize, ptsUs, 0)
                                frameCursor += frames
                                onProgress((frameCursor.toFloat() / max(1, decoded.totalFrames)).coerceIn(0f, 1f))
                            }
                        }
                    }

                    val outIdx = encoder.dequeueOutputBuffer(info, 10_000)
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
                            val isConfig = (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                            if (!isConfig && outBuf != null && info.size > 0 && muxerStarted) {
                                outBuf.position(info.offset)
                                outBuf.limit(info.offset + info.size)
                                if (info.presentationTimeUs <= lastPtsUs) {
                                    info.presentationTimeUs = lastPtsUs + 1L
                                }
                                lastPtsUs = info.presentationTimeUs
                                muxer.writeSampleData(trackIndex, outBuf, info)
                            }
                            encoder.releaseOutputBuffer(outIdx, false)
                            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                outputDone = true
                            }
                        }
                    }
                }
            }
        } finally {
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            if (muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
        }
    }

    private fun processPcmInPlace(
        bytes: ByteArray,
        frames: Int,
        channels: Int,
        startFrameIndex: Int,
        totalFrames: Int,
        gain: Float,
        fadeFrames: Int,
    ) {
        if (gain == 1.0f && fadeFrames <= 0) return
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        for (f in 0 until frames) {
            val env = gain * AudioModel.fadeMultiplier(startFrameIndex + f, totalFrames, fadeFrames)
            for (c in 0 until channels) {
                val bytePos = (f * channels + c) * 2
                val raw = bb.getShort(bytePos).toInt()
                val scaled = (raw * env).roundToInt().coerceIn(-32768, 32767).toShort()
                bb.putShort(bytePos, scaled)
            }
        }
    }

    private fun saveToMusicCollection(context: Context, file: File, fileName: String, mime: String) {
        runCatching {
            if (Build.VERSION.SDK_INT >= 29) {
                val values = ContentValues().apply {
                    put(MediaStore.Audio.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Audio.Media.MIME_TYPE, mime)
                    put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/Yapaudio")
                    put(MediaStore.Audio.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val item = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values) ?: return
                resolver.openOutputStream(item)?.use { out ->
                    FileInputStream(file).use { input -> input.copyTo(out) }
                }
                values.clear()
                values.put(MediaStore.Audio.Media.IS_PENDING, 0)
                resolver.update(item, values, null, null)
            } else {
                val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_MUSIC), "Yapaudio").apply { mkdirs() }
                file.copyTo(File(dir, fileName), overwrite = true)
            }
        }
    }

    private fun findAudioTrack(extractor: MediaExtractor): Int {
        for (i in 0 until extractor.trackCount) {
            val fmt = extractor.getTrackFormat(i)
            val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith("audio/")) return i
        }
        return -1
    }

    private fun MediaFormat.getIntegerOrDefault(key: String, default: Int): Int =
        if (containsKey(key)) getInteger(key) else default
}
