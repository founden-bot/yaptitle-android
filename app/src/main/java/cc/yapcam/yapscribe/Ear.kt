package cc.yapcam.yapscribe

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaFormat
import android.net.Uri
import androidx.media3.datasource.FileDataSource
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.inspector.MediaExtractorCompat
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import java.io.File
import java.nio.ByteOrder

/** Hears what is said in a video, on the phone itself: every word, and when it is said. No sound and no words leave the phone. */
object Ear {
    enum class Trouble { UNREADABLE, SILENT, NO_WORDS }
    class Failed(val why: Trouble) : Exception(why.name)

    /** Recognition says a word this much after it began: read against the sound of recorded speech (README). */
    private const val LATE = 0.15
    /** Quiet put before the sound: a video that begins in the middle of a word keeps its first one. */
    private const val LEAD = 0.4
    /** A word that ends before a pause is over about this long after its last letters were heard. */
    private const val TAIL = 0.34

    /** @param tell how far it is (0 to 1) and the words so far, a few times a second; false from it ends the hearing with an empty answer. */
    fun hear(files: File, video: File, language: String, tell: (Double, String) -> Boolean): List<Word> {
        val recognizer = recognizer(files)
        try {
            val stream = recognizer.createStream("")
            try {
                var from = 0.0
                var rate = 0
                var told = 0L
                val whole = Sound.play(video) { samples, count, hertz, at, length ->
                    if (rate == 0) { rate = hertz; from = at; stream.acceptWaveform(FloatArray((hertz * LEAD).toInt()), hertz) }
                    stream.acceptWaveform(if (count == samples.size) samples else samples.copyOf(count), hertz)
                    while (recognizer.isReady(stream)) recognizer.decode(stream)
                    val now = System.nanoTime()
                    if (now - told < 250_000_000) true else { told = now; tell(if (length > 0) (at / length).coerceIn(0.0, 1.0) else 0.0, shown(recognizer.getResult(stream).text, language)) }
                }
                if (!whole) return emptyList()
                if (rate == 0) throw Failed(Trouble.SILENT)
                stream.acceptWaveform(FloatArray((rate * 0.8).toInt()), rate)
                stream.inputFinished()
                while (recognizer.isReady(stream)) recognizer.decode(stream)
                val result = recognizer.getResult(stream)
                return words(result.tokens.toList(), result.timestamps.map { it - LEAD + from }, language).ifEmpty { throw Failed(Trouble.NO_WORDS) }
            } finally { stream.release() }
        } finally { recognizer.release() }
    }

    /** The pieces of words recognition gives, each with the moment it was sure of it, made into words. */
    fun words(tokens: List<String>, times: List<Double>, language: String): List<Word> {
        val kept = tokens.indices.filter { !NOTE.matches(tokens[it].trim()) }
        val loud = tokens.any { t -> t.any { it.isLetter() } } && kept.none { i -> tokens[i].any { it.isLowerCase() } } && kept.any { i -> tokens[i].any { it.isUpperCase() } }
        val heard = kept.mapIndexed { n, i ->
            val start = maxOf(0.0, times[i] - LATE)
            // A mark takes no time of its own: the word before it is over at its last letters.
            val next = kept.drop(n + 1).take(4).firstOrNull { k -> tokens[k].any { it.isLetterOrDigit() } }?.let { times[it] - LATE } ?: Double.POSITIVE_INFINITY
            var text = tokens[i]
            // One of the files writes in capitals only.
            if (loud) text = text.lowercase()
            Captions.Heard(text, start, minOf(next, start + LATE + TAIL).coerceAtLeast(start))
        }
        val words = Captions.words(heard)
        return if (language == "zh-Hant") words.map { it.copy(text = traditional(it.text)) } else words
    }

    private val NOTE = Regex("<[^>]*>")
    private fun shown(text: String, language: String): String {
        val end = text.replace(Regex("<[^>]*>"), "").trim().takeLast(160)
        val calm = if (end.none { it.isLowerCase() }) end.lowercase() else end
        return if (language == "zh-Hant") traditional(calm) else calm
    }

    /** Chinese is heard in simplified characters. Only Android knows the table. */
    var traditional: (String) -> String = { it }

    private fun recognizer(dir: File): OnlineRecognizer {
        fun part(name: String) = File(dir, name).path
        val config = OnlineRecognizerConfig()
        config.modelConfig = OnlineModelConfig().apply {
            transducer = OnlineTransducerModelConfig().apply { encoder = part("encoder.onnx"); decoder = part("decoder.onnx"); joiner = part("joiner.onnx") }
            tokens = part("tokens.txt")
            numThreads = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 4)
            provider = "cpu"
            debug = false
        }
        config.enableEndpoint = false
        config.decodingMethod = "greedy_search"
        return OnlineRecognizer(null, config)
    }
}

/** The sound of a video, as one line of samples from -1 to 1. */
object Sound {
    fun interface Taker { /** [at] and [length] in seconds; false ends it. */ fun take(samples: FloatArray, count: Int, rate: Int, at: Double, length: Double): Boolean }

    fun has(video: File): Boolean = runCatching { open(video) { track(it) != null } }.getOrDefault(false)

    private fun track(from: MediaExtractorCompat): Int? = (0 until from.trackCount).firstOrNull { from.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
    /** The player's own reader, not Android's: on Android 10 that one forgets that a video's sound may begin later than its picture, and every caption would come early. */
    private inline fun <T> open(video: File, what: (MediaExtractorCompat) -> T): T =
        MediaExtractorCompat(DefaultExtractorsFactory(), FileDataSource.Factory()).run { try { setDataSource(Uri.fromFile(video), 0); what(this) } finally { release() } }

    /** True once all of it was taken, false when the taker ended it. */
    fun play(video: File, taker: Taker): Boolean = open(video) { extractor ->
        val track = track(extractor) ?: throw Ear.Failed(Ear.Trouble.SILENT)
        extractor.selectTrack(track)
        val format = extractor.getTrackFormat(track)
        val length = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) / 1e6 else 0.0
        val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
        try {
            codec.configure(format, null, null, 0)
            codec.start()
            var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var floats = false
            var out = FloatArray(0)
            val info = MediaCodec.BufferInfo()
            var fed = false
            var first = -1
            while (true) {
                if (!fed) {
                    val slot = codec.dequeueInputBuffer(5_000)
                    if (slot >= 0) {
                        val n = extractor.readSampleData(codec.getInputBuffer(slot)!!, 0)
                        if (n < 0) { codec.queueInputBuffer(slot, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); fed = true }
                        else { codec.queueInputBuffer(slot, 0, n, extractor.sampleTime, 0); extractor.advance() }
                    }
                }
                val slot = codec.dequeueOutputBuffer(info, 5_000)
                if (slot == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val now = codec.outputFormat
                    rate = now.getInteger(MediaFormat.KEY_SAMPLE_RATE); channels = now.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    floats = now.containsKey(MediaFormat.KEY_PCM_ENCODING) && now.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                }
                if (slot < 0) continue
                if (info.size > 0) {
                    // One stream has one rate; a video that changes it halfway is very rare, and its later sound is left out rather than misheard.
                    if (first < 0) first = rate
                    val raw = codec.getOutputBuffer(slot)!!.order(ByteOrder.nativeOrder())
                    raw.position(info.offset); raw.limit(info.offset + info.size)
                    val count = info.size / (if (floats) 4 else 2) / channels
                    if (out.size != count) out = FloatArray(count)
                    if (floats) { val b = raw.asFloatBuffer(); for (i in 0 until count) { var sum = 0f; repeat(channels) { sum += b.get() }; out[i] = sum / channels } }
                    else { val b = raw.asShortBuffer(); for (i in 0 until count) { var sum = 0; repeat(channels) { sum += b.get() }; out[i] = sum / (32768f * channels) } }
                    if (rate == first && count > 0 && !taker.take(out, count, rate, info.presentationTimeUs / 1e6, length)) return@open false
                }
                codec.releaseOutputBuffer(slot, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
            true
        } finally { runCatching { codec.stop() }; codec.release() }
    }
}
