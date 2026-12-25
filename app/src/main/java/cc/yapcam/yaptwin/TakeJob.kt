package cc.yapcam.yaptwin

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import android.view.Choreographer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.ceil

/** A take at work: played in the layout it has now, changed, and saved. What the screen shows is state of the main thread; pictures are read and drawn on `gl`. */
class TakeJob(private val context: Context, given: Take) {
    sealed interface Phase { object Opening : Phase; object Ready : Phase; object Failed : Phase; class Saving(val share: Float) : Phase }
    class Saved(val at: Uri, val photo: Boolean)

    var take by mutableStateOf(given)
        private set
    var phase by mutableStateOf<Phase>(Phase.Opening)
        private set
    var time by mutableDoubleStateOf(0.0)
        private set
    var playing by mutableStateOf(false)
        private set
    var saved by mutableStateOf<Saved?>(null)
    /** Saving did not work. */
    var trouble by mutableStateOf(false)
        private set
    val isLong get() = !take.photo && !take.sample && take.seconds > Library.FREE_SECONDS + 0.5

    private val library = Library.of(context)
    private val main = Handler(Looper.getMainLooper())
    private val gl = Handler(HandlerThread("take", android.os.Process.THREAD_PRIORITY_DISPLAY).apply { start() }.looper)
    // Used on `gl` alone.
    private lateinit var glass: Glass
    private val eyes = HashMap<Side, Eye>()
    private var pane: Glass.Pane? = null
    private var covered = false

    @Volatile private var wanted = 0.0
    @Volatile private var exact = true
    @Volatile private var asked = false
    @Volatile private var now: Take = given

    private val sound: ExoPlayer? = given.sound?.takeIf { !given.photo }?.let { side ->
        ExoPlayer.Builder(context).build().apply {
            setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true); setHandleAudioBecomingNoisy(true)
            trackSelectionParameters = trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true).build()
            setMediaItem(MediaItem.fromUri(Uri.fromFile(library.file(given, side)))); prepare()
        }
    }
    /** The clock of a take without sound. */
    private var from = 0L

    init { gl.post { try { glass = Glass(); open(4) } catch (e: Exception) { Log.w(TAG, "open", e); main.post { phase = Phase.Failed } } } }

    /** The decoders of what was open before may still be on their way out, and a phone has only so many: asked again a moment later. */
    private fun open(tries: Int) {
        try {
            for (side in Side.entries) eyes[side] = Eye(glass, library.file(now, side), now.photo)
            draw()
            main.post { phase = Phase.Ready }
        } catch (e: Exception) {
            Log.w(TAG, "open", e)
            eyes.values.forEach { it.close() }; eyes.clear()
            if (tries > 1 && Side.entries.all { library.file(now, it).exists() }) gl.postDelayed({ open(tries - 1) }, 700) else main.post { phase = Phase.Failed }
        }
    }

    // MARK: Drawing

    fun show(surface: SurfaceTexture, width: Int, height: Int) { gl.post { if (!this::glass.isInitialized) return@post; pane?.close(); pane = try { glass.Pane(surface, width, height, screen = true) } catch (e: Exception) { Log.w(TAG, "screen", e); null }; draw() } }
    fun hide() { val done = java.util.concurrent.CountDownLatch(1); gl.post { pane?.close(); pane = null; done.countDown() }; done.await(2, java.util.concurrent.TimeUnit.SECONDS) }

    private fun ask() { if (!asked) { asked = true; gl.post { draw() } } }

    private fun draw() {
        asked = false
        if (eyes.size < 2) return
        val at = wanted; val whole = exact
        try {
            for (eye in eyes.values) eye.show((at * 1e6).toLong(), whole)
            val pane = pane ?: return
            pane.draw { lay(pane.width, pane.height, at) }
            // The sample, and a take whose picture was lost, get theirs here.
            if (!covered) { covered = true; if (!library.cover(now).exists()) cover() }
        } catch (e: Exception) { Log.w(TAG, "draw", e) }
    }
    private fun seen(side: Side) = Glass.Seen(eyes[side]!!.picture, flip = side == Side.FRONT && now.layout.mirrored)
    private fun lay(width: Int, height: Int, at: Double) { val lead = now.leadAt(at); glass.lay(width, height, seen(lead), seen(lead.other), now.layout) }
    private fun picture(most: Int, at: Double): Bitmap { val s = now.layout.shape; val share = most.toFloat() / maxOf(s.width, s.height); val lead = now.leadAt(at); return glass.photo((s.width * share).toInt(), (s.height * share).toInt(), seen(lead), seen(lead.other), now.layout) }
    private fun cover() { runCatching { picture(480, wanted).compressTo(library.cover(now), 82) }; main.post { library.drawn() } }

    // MARK: Changing it

    private fun set(to: Take) { take = to; now = to; library.keep(to); ask() }
    fun set(layout: Layout) { set(take.copy(layout = layout)); library.layout = layout }
    /** The cameras change places from the moment that is shown. */
    fun change() = set(if (take.photo) take.copy(lead = take.lead.other) else take.changedAt(time))

    // MARK: Time

    private val frames = object : Choreographer.FrameCallback {
        override fun doFrame(nanos: Long) {
            if (!playing) return
            val at = sound?.let { it.currentPosition / 1000.0 } ?: ((SystemClock.elapsedRealtime() - from) / 1000.0)
            if (at >= take.seconds || sound?.playbackState == ExoPlayer.STATE_ENDED) { pause(); time = take.seconds; return }
            time = at; wanted = at; exact = false; ask()
            Choreographer.getInstance().postFrameCallback(this)
        }
    }
    fun play() {
        if (phase != Phase.Ready || take.photo || playing) return
        if (time >= take.seconds - 0.1) go(0.0)
        playing = true; from = SystemClock.elapsedRealtime() - (time * 1000).toLong()
        sound?.let { it.seekTo((time * 1000).toLong()); it.play() }
        Choreographer.getInstance().postFrameCallback(frames)
    }
    fun pause() { if (!playing) return; playing = false; sound?.pause() }
    fun go(to: Double) { time = to.coerceIn(0.0, take.seconds); wanted = time; exact = true; ask() }

    // MARK: Saving

    /** @param seconds only this much of it. @param apart both cameras' own files as well. */
    fun save(seconds: Double? = null, apart: Boolean = false) {
        if (phase != Phase.Ready) return
        pause(); trouble = false; phase = Phase.Saving(0f)
        val it = take
        gl.post {
            val made = try {
                val name = "Yaptwin " + java.text.SimpleDateFormat("yyyy-MM-dd HH.mm.ss", java.util.Locale.US).format(java.util.Date(it.made))
                val file = File(File(context.cacheDir, "saved").apply { mkdirs() }, "take." + if (it.photo) "jpg" else "mp4")
                if (it.photo) picture(maxOf(it.layout.shape.width, it.layout.shape.height), 0.0).compressTo(file, 94) else {
                    val long = minOf(it.seconds, seconds ?: it.seconds)
                    // The encoder can be taken away too, by an app that is used over this one: once more from the start.
                    try { film(it, long, file) } catch (e: IllegalStateException) { Log.w(TAG, "again", e); SystemClock.sleep(600); film(it, long, file) }
                }
                val at = publish(file, name, it.photo); file.delete()
                if (apart) for (side in Side.entries) publish(library.file(it, side), "$name ${side.file}", it.photo)
                Saved(at, it.photo)
            } catch (e: Exception) { Log.w(TAG, "save", e); null }
            main.post { phase = Phase.Ready; if (made == null) trouble = true else { library.countSaved(it); set(take.copy(saved = true)); saved = made }; go(time) }
        }
    }

    /** Every frame of the video, read exactly, drawn as on the screen, and encoded anew. The sound is taken over as it is. */
    private fun film(it: Take, seconds: Double, to: File) {
        val ears = it.sound?.let { side -> Copy.of(library.file(it, side)) }
        val clip = Clip(to, if (ears != null) 2 else 1)
        var strip: Strip? = null
        try {
            val shape = it.layout.shape
            val drawn = Strip(glass, clip, shape.width, shape.height, shape.width * shape.height * 7); strip = drawn
            val track = ears?.let { e -> clip.track(e.format) } ?: 0
            val count = ceil(seconds * RATE).toInt().coerceAtLeast(1)
            for (i in 0 until count) {
                val at = i.toDouble() / RATE
                for (eye in eyes.values) eye.show((at * 1e6).toLong(), true)
                drawn.draw((at * 1e6).toLong()) { lay(drawn.width, drawn.height, at) }
                drawn.broken?.let { b -> throw b }
                ears?.write(clip, track, (minOf(at + 1.0 / RATE, seconds) * 1e6).toLong())
                if (i % 6 == 0) { val share = i.toFloat() / count; main.post { if (phase is Phase.Saving) phase = Phase.Saving(share) } }
            }
            strip = null; drawn.close(); drawn.broken?.let { b -> throw b }
            check(clip.close()) { "nothing written" }
        } finally { strip?.close(); clip.close(); ears?.close() }
    }

    /** Puts a finished file among the phone's own videos and photos, where every app finds it. */
    private fun publish(file: File, name: String, photo: Boolean): Uri {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name + if (photo) ".jpg" else ".mp4"); put(MediaStore.MediaColumns.MIME_TYPE, if (photo) "image/jpeg" else "video/mp4")
            put(MediaStore.MediaColumns.RELATIVE_PATH, (if (photo) Environment.DIRECTORY_PICTURES else Environment.DIRECTORY_MOVIES) + "/" + context.getString(R.string.app_name)); put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val at = resolver.insert(if (photo) MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) else MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values) ?: error("no place for it")
        try {
            resolver.openOutputStream(at)!!.use { out -> file.inputStream().use { it.copyTo(out, 1 shl 18) } }
            resolver.update(at, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) { resolver.delete(at, null, null); throw e }
        return at
    }

    /** The editor is left: the cover shows the take as it looks now. */
    fun leave() {
        pause(); sound?.release()
        gl.post { if (this::glass.isInitialized) { if (eyes.size == 2 && library.folder(now).exists()) cover(); eyes.values.forEach { it.close() }; eyes.clear(); pane?.close(); pane = null; glass.close() }; Looper.myLooper()?.quitSafely() }
    }

    private companion object { const val RATE = 30 }
}

/** The sound of a file, taken over piece by piece without changing it. */
private class Copy(private val extractor: MediaExtractor, val format: MediaFormat) {
    private val data = ByteBuffer.allocate(maxOf(65536, if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) else 0))
    private val info = MediaCodec.BufferInfo()
    /** Everything up to this moment, in microseconds. */
    fun write(clip: Clip, track: Int, until: Long) {
        while (extractor.sampleTime in 0 until until) { data.clear(); val size = extractor.readSampleData(data, 0); if (size < 0) return; info.set(0, size, extractor.sampleTime, MediaCodec.BUFFER_FLAG_KEY_FRAME); clip.add(track, data, info); extractor.advance() }
    }
    fun close() = extractor.release()
    companion object {
        /** Null where there is no sound. */
        fun of(file: File): Copy? {
            val e = MediaExtractor(); e.setDataSource(file.path)
            val i = (0 until e.trackCount).firstOrNull { e.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("audio/") } ?: run { e.release(); return null }
            e.selectTrack(i); return Copy(e, e.getTrackFormat(i))
        }
    }
}
