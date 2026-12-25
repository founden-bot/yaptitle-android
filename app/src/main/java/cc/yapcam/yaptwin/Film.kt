package cc.yapcam.yaptwin

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread

const val TAG = "Yaptwin"

/** One MP4 being written. It keeps the first samples until every one of its tracks has said what it is. */
class Clip(val file: File, private val tracks: Int) {
    private class Sample(val track: Int, val data: ByteBuffer, val info: MediaCodec.BufferInfo)
    private val muxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    private val waiting = ArrayList<Sample>()
    private var known = 0
    private var written = false
    private var closed = false

    @Synchronized fun track(format: MediaFormat): Int {
        val i = muxer.addTrack(format)
        if (++known == tracks) { muxer.start(); written = true; waiting.forEach { muxer.writeSampleData(it.track, it.data, it.info) }; waiting.clear() }
        return i
    }
    @Synchronized fun add(track: Int, data: ByteBuffer, info: MediaCodec.BufferInfo) {
        if (closed) return
        if (known == tracks) { muxer.writeSampleData(track, data, info); return }
        val copy = ByteBuffer.allocate(info.size); data.position(info.offset); data.limit(info.offset + info.size); copy.put(data); copy.flip()
        waiting += Sample(track, copy, MediaCodec.BufferInfo().apply { set(0, info.size, info.presentationTimeUs, info.flags) })
    }
    /** False when nothing whole was written. */
    @Synchronized fun close(): Boolean { if (closed) return false; closed = true; val whole = written && runCatching { muxer.stop() }.isSuccess; runCatching { muxer.release() }; return whole }
}

/** The pictures of a clip: what is drawn on `pane` is encoded and written. */
class Strip(glass: Glass, private val clip: Clip, width: Int, height: Int, bitrate: Int) {
    private val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
    val width: Int
    val height: Int
    private val pane: Glass.Pane
    private val input: android.view.Surface
    private val drains: Thread
    @Volatile var broken: Exception? = null
        private set
    @Volatile private var stop = false
    var last = -1L
        private set

    init {
        // A phone that cannot write this many pixels gets fewer.
        var found: Pair<Int, Int>? = null
        for (share in listOf(1f, 0.75f, 0.5f)) {
            val w = (width * share / 8).toInt() * 8; val h = (height * share / 8).toInt() * 8
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface); setInteger(MediaFormat.KEY_BIT_RATE, (bitrate * share * share).toInt()); setInteger(MediaFormat.KEY_FRAME_RATE, 30); setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709); setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED); setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
            }
            try { codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); found = w to h; break } catch (e: Exception) { Log.w(TAG, "no encoder for $w x $h: $e"); runCatching { codec.reset() } }
        }
        val (w, h) = found ?: run { codec.release(); error("no video encoder") }
        this.width = w; this.height = h
        input = codec.createInputSurface(); codec.start()
        pane = try { glass.Pane(input, w, h, screen = false) } catch (e: Exception) { codec.release(); input.release(); throw e }
        drains = thread(name = "strip") { drain() }
    }

    fun draw(micros: Long, paint: () -> Unit) { last = micros; pane.draw(micros * 1000, paint) }

    private fun drain() {
        val info = MediaCodec.BufferInfo(); var track = -1
        try {
            while (true) {
                val i = codec.dequeueOutputBuffer(info, 10_000)
                if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) track = clip.track(codec.outputFormat)
                else if (i >= 0) {
                    if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) clip.add(track, codec.getOutputBuffer(i)!!, info)
                    codec.releaseOutputBuffer(i, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                } else if (stop) return
            }
        } catch (e: Exception) { if (!stop) { broken = e; Log.w(TAG, "encoder", e) } }
    }

    /** Ends the pictures and waits until the last of them is written. */
    fun close() {
        runCatching { codec.signalEndOfInputStream() }
        drains.join(6000); stop = true; drains.join(500)
        runCatching { pane.close() }; runCatching { codec.stop() }; codec.release(); input.release()
    }
}

/** The microphone, written to every clip of a take from the same moment on. `under` is an earlier film's sound, which goes under it. */
@SuppressLint("MissingPermission")
class Ear(private val clips: List<Clip>, private val under: File?, private val ready: () -> Unit) {
    private val recorder = AudioRecord(MediaRecorder.AudioSource.CAMCORDER, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT) * 2, 16384))
    /** The moments the film began and ended, by the phone's clock; 0 while they are to come. */
    @Volatile var from = 0L
    @Volatile var to = 0L
    private var said = false
    private val works: Thread

    init {
        if (recorder.state != AudioRecord.STATE_INITIALIZED) { recorder.release(); error("no microphone") }
        works = thread(name = "ear") { try { listen() } catch (e: Exception) { Log.w(TAG, "sound", e); if (!said) ready() } finally { runCatching { recorder.stop() }; recorder.release() } }
    }

    private fun listen() {
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO)
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        codec.configure(MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, RATE, 1).apply { setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC); setInteger(MediaFormat.KEY_BIT_RATE, 128_000); setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384) }, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        val tune = under?.let { runCatching { Tune(it) }.getOrNull() }
        val info = MediaCodec.BufferInfo(); val chunk = ShortArray(1024); var tracks: List<Int>? = null
        /** Writes what the encoder has finished; `all` of it once the sound has ended. */
        fun drain(all: Boolean) {
            val until = SystemClock.elapsedRealtime() + 2000
            while (true) {
                val i = codec.dequeueOutputBuffer(info, if (all) 20_000 else 0)
                if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) tracks = clips.map { it.track(codec.outputFormat) }
                else if (i >= 0) {
                    if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) { val data = codec.getOutputBuffer(i)!!; clips.forEachIndexed { c, clip -> clip.add(tracks!![c], data.duplicate(), info) } }
                    codec.releaseOutputBuffer(i, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                } else if (!all || SystemClock.elapsedRealtime() > until) return
            }
        }
        var count = 0L; var start = 0L
        try {
            recorder.startRecording()
            while (true) {
                var n = recorder.read(chunk, 0, chunk.size)
                // A microphone another app took gives silence, so that sound and picture stay together.
                if (n <= 0) { n = chunk.size; chunk.fill(0); Thread.sleep(n * 1000L / RATE) }
                if (!said) { said = true; ready() }
                val at = System.nanoTime() - n * 1_000_000_000L / RATE
                if (from == 0L || at < from) continue
                if (count == 0L) start = (at - from) / 1000
                val ending = to != 0L && at >= to
                tune?.under(chunk, n)
                val i = codec.dequeueInputBuffer(500_000)
                if (i >= 0) {
                    val room = codec.getInputBuffer(i)!!; room.clear(); room.order(ByteOrder.nativeOrder()).asShortBuffer().put(chunk, 0, n)
                    codec.queueInputBuffer(i, 0, n * 2, start + count * 1_000_000 / RATE, if (ending) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                }
                count += n
                drain(ending)
                if (ending) return
            }
        } finally { runCatching { codec.stop() }; codec.release(); tune?.close() }
    }

    fun close() { if (to == 0L) to = System.nanoTime(); if (from == 0L) from = to; works.join(3000) }

    companion object { const val RATE = 48000 }
}

/** The sound of a film made by this app, read piece by piece. */
class Tune(file: File) {
    private val extractor = MediaExtractor().apply { setDataSource(file.path) }
    private val codec: MediaCodec
    private val info = MediaCodec.BufferInfo()
    private var held = ShortArray(0)
    private var used = 0
    private var fed = false
    private var ended = false

    init {
        val track = (0 until extractor.trackCount).firstOrNull { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("audio/") } ?: run { extractor.release(); error("silent") }
        extractor.selectTrack(track); val format = extractor.getTrackFormat(track)
        codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!); codec.configure(format, null, null, 0); codec.start()
    }

    private fun more(): Boolean {
        var turns = 0
        while (!ended && turns++ < 200) {
            if (!fed) { val i = codec.dequeueInputBuffer(1000); if (i >= 0) { val size = extractor.readSampleData(codec.getInputBuffer(i)!!, 0); if (size < 0) { codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); fed = true } else { codec.queueInputBuffer(i, 0, size, extractor.sampleTime, 0); extractor.advance() } } }
            val i = codec.dequeueOutputBuffer(info, 1000)
            if (i < 0) continue
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) ended = true
            val data = codec.getOutputBuffer(i)!!.order(ByteOrder.nativeOrder()).asShortBuffer(); held = ShortArray(info.size / 2).also { data.get(it) }; used = 0
            codec.releaseOutputBuffer(i, false)
            if (held.isNotEmpty()) return true
        }
        return false
    }

    /** Adds the next `count` samples to those given. */
    fun under(chunk: ShortArray, count: Int) { for (i in 0 until count) { if (used >= held.size && !more()) return; chunk[i] = (chunk[i] + held[used++]).coerceIn(-32768, 32767).toShort() } }
    fun close() { runCatching { codec.stop() }; codec.release(); extractor.release() }
}
