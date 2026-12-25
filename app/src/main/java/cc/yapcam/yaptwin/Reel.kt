package cc.yapcam.yaptwin

import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import java.io.File

/** Shows any moment of a video file on a surface: frame by frame for the saved video, as time runs for the player. */
class Reel(file: File, private val surface: Surface) {
    private val extractor = MediaExtractor()
    private val format: MediaFormat
    internal lateinit var codec: MediaCodec
        private set
    private val info = MediaCodec.BufferInfo()
    val width: Int
    val height: Int
    // A decoded frame that waits because its moment is still to come.
    private var next = -1
    private var nextAt = 0L
    /** The moment of the frame that is on the surface; -1 before the first one. */
    private var shown = -1L
    private var sought = 0L
    private var fed = false
    private var ended = false

    init {
        try {
            extractor.setDataSource(file.path)
            val track = (0 until extractor.trackCount).first { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("video/") }
            extractor.selectTrack(track)
            format = extractor.getTrackFormat(track)
            width = format.getInteger(MediaFormat.KEY_WIDTH); height = format.getInteger(MediaFormat.KEY_HEIGHT)
            decode()
        } catch (e: Exception) { extractor.release(); surface.release(); throw e }
    }

    private fun decode() {
        val new = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
        try { new.configure(format, surface, null, 0); new.start() } catch (e: Exception) { new.release(); throw e }
        codec = new
    }

    private fun feed() {
        while (!fed) {
            val i = codec.dequeueInputBuffer(0)
            if (i < 0) return
            val size = extractor.readSampleData(codec.getInputBuffer(i)!!, 0)
            if (size < 0) { codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); fed = true } else { codec.queueInputBuffer(i, 0, size, extractor.sampleTime, 0); extractor.advance() }
        }
    }

    private fun seek(at: Long) {
        next = -1; shown = -1; fed = false; ended = false; sought = at
        codec.flush(); extractor.seekTo(at.coerceAtLeast(0), MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
    }

    /** Puts the frame of this moment (in microseconds) on the surface: with `wait` exactly that one, else the nearest one that is ready. True when another one went there.
     *  @param taken called for every frame that goes there, which is more than one when the decoder is slow; it has to take it, or the surface is full before long. */
    fun show(at: Long, wait: Boolean, taken: () -> Unit = {}): Boolean {
        // Android takes decoders away from an app that others are used over, and the phone has only so many: then there is a new one, as soon as one is free.
        var tries = if (wait) 5 else 1
        while (true) {
            if (!lost) try { return go(at, wait, taken) } catch (e: IllegalStateException) { Log.w(TAG, "decoder lost: $e"); lost = true; codec.release() }
            if (tries-- == 0) { if (wait) error("no decoder") else return false }
            if (!wait && SystemClock.elapsedRealtime() < again) return false
            try { decode(); extractor.seekTo(at.coerceAtLeast(0), MediaExtractor.SEEK_TO_PREVIOUS_SYNC); next = -1; shown = -1; fed = false; ended = false; sought = at; lost = false }
            catch (e: Exception) { Log.w(TAG, "no decoder: $e"); again = SystemClock.elapsedRealtime() + 700; if (wait) SystemClock.sleep(500) }
        }
    }
    private var lost = false
    private var again = 0L

    private fun go(at: Long, wait: Boolean, taken: () -> Unit): Boolean {
        if (shown >= 0 && next >= 0 && at in shown until nextAt) return false
        // Back, or far ahead: from the nearest whole frame before it.
        val here = if (shown >= 0) shown else sought
        if (at < here || (at > here + 1_500_000 && !ended)) seek(at)
        var until = SystemClock.elapsedRealtime() + 2500
        var ready = -1; var readyAt = 0L; var idle = 0; var given = false
        fun give() { codec.releaseOutputBuffer(ready, System.nanoTime()); shown = readyAt; ready = -1; given = true; taken() }
        while (true) {
            if (next >= 0) {
                if (nextAt > at) break
                if (ready >= 0) codec.releaseOutputBuffer(ready, false)
                ready = next; readyAt = nextAt; next = -1; idle = 0
            }
            if (ended) break
            feed()
            val i = codec.dequeueOutputBuffer(info, if (wait) 10_000 else 0)
            if (i >= 0) {
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) ended = true
                if (info.size > 0 || !ended) { next = i; nextAt = info.presentationTimeUs } else codec.releaseOutputBuffer(i, false)
                until = SystemClock.elapsedRealtime() + 2500
            } else if (i == MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (!wait || SystemClock.elapsedRealtime() > until) break
                // Some decoders (Android 10's in the emulator) give no other frame while this one is held. Close to the moment it is most likely the right one already.
                if (ready >= 0 && ++idle >= 2) { give(); until = SystemClock.elapsedRealtime() + if (at - shown > 100_000) 2500 else 250 }
            }
        }
        // Nothing lies before this moment: the first frame there is stands for it.
        if (ready < 0 && shown < 0 && next >= 0) { ready = next; readyAt = at; next = -1 }
        if (ready >= 0) give()
        return given
    }

    fun close() { if (!lost) { runCatching { codec.stop() }; codec.release() }; extractor.release(); surface.release() }
}

/** A side of a stored take as a texture: its video, shown moment by moment, or its photo. Used on the thread of its `glass`. */
class Eye(glass: Glass, file: File, photo: Boolean) {
    val picture = glass.Picture(moving = !photo)
    private val texture = if (photo) null else SurfaceTexture(picture.texture)
    private val gate = Object()
    private var arrived = 0
    private val reel: Reel?

    init {
        texture?.setOnFrameAvailableListener({ synchronized(gate) { arrived++; gate.notifyAll() } }, arrivals)
        try {
            reel = texture?.let { Reel(file, Surface(it)) }
            if (reel != null) { picture.width = reel.width; picture.height = reel.height } else picture.set(android.graphics.BitmapFactory.decodeFile(file.path) ?: error("no photo"))
        } catch (e: Exception) { texture?.release(); picture.close(); throw e }
    }

    /** True when another frame is seen than before. */
    fun show(at: Long, wait: Boolean): Boolean {
        var seen = false
        reel?.show(at, wait) { if (take()) seen = true }
        if (seen) texture!!.getTransformMatrix(picture.matrix)
        return seen
    }
    private fun take(): Boolean {
        synchronized(gate) {
            val until = SystemClock.elapsedRealtime() + 1500
            while (arrived == 0) { val left = until - SystemClock.elapsedRealtime(); if (left <= 0) return false; gate.wait(left) }
            arrived = 0
        }
        texture!!.updateTexImage()
        return true
    }

    fun close() { reel?.close(); texture?.release(); picture.close() }

    private companion object { val arrivals = Handler(HandlerThread("arrivals").apply { start() }.looper) }
}
