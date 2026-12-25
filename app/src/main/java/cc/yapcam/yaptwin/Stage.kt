package cc.yapcam.yaptwin

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.OrientationEventListener
import android.view.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File

/** The camera screen: what both cameras see, laid out as the video will be, and the filming of it.
 *
 *  Each camera is filmed to a file of its own, both from the same moment on, so that everything about the layout can be changed afterwards. A phone
 *  that cannot run two cameras at once films one side after the other: while the second is filmed, the first plays beside it.
 *
 *  What the screen shows is state of the main thread; drawing and filming happen on `gl`. */
class Stage(private val context: Context, private val made: (Take) -> Unit) {
    enum class Phase { STARTING, READY, DENIED, NO_CAMERA, FAILED }
    enum class Trouble { NOT_STARTED, NOT_KEPT, NO_PHOTO, NO_ROOM }

    var phase by mutableStateOf(Phase.STARTING)
        private set
    /** Both cameras at once; else one side after the other. */
    var together by mutableStateOf(true)
        private set
    /** The side that is filmed already, while the other is still to come. */
    var first by mutableStateOf<Side?>(null)
        private set
    var lead by mutableStateOf(Side.BACK)
        private set
    var photo by mutableStateOf(false)
    var filming by mutableStateOf(false)
        private set
    /** Between the tap and the first or the last picture of the film. */
    var busy by mutableStateOf(false)
        private set
    var seconds by mutableDoubleStateOf(0.0)
        private set
    var trouble by mutableStateOf<Trouble?>(null)
    var lit by mutableStateOf(false)
        private set
    var hasLight by mutableStateOf(false)
        private set
    /** How far the camera on the back zooms out: below 1 where it has a wider lens. */
    var widest by mutableStateOf(1f)
        private set
    var zoom by mutableStateOf(mapOf(Side.BACK to 1f, Side.FRONT to 1f))
        private set
    var flash by mutableIntStateOf(0)
        private set
    private val library = Library.of(context)
    var layout by mutableStateOf(library.layout)
        private set

    private val main = Handler(Looper.getMainLooper())
    private val gl = Handler(HandlerThread("stage", android.os.Process.THREAD_PRIORITY_DISPLAY).apply { start() }.looper)
    private val cameras = Cameras(context) { news -> main.post { hear(news) } }
    private var wanted = false

    // MARK: Drawing. Everything from here to the next line is used on `gl` alone.

    private inner class Live(val side: Side) {
        lateinit var picture: Glass.Picture
            private set
        lateinit var texture: SurfaceTexture
            private set
        @Volatile var seen = false
        /** The camera's own picture of the front is a mirror; a file's is not. */
        var mirrored = false
        /** From the camera's clock to the phone's. */
        var offset = 0L
        /** What was filmed or photographed of this side already: stands upright, and is no mirror. */
        var reel: Reel? = null
        var still: Glass.Picture? = null

        init { clear() }
        /** Begins anew, with a texture nothing else still writes to. */
        fun clear() {
            if (this::texture.isInitialized) { reel?.close(); still?.close(); texture.release(); picture.close() }
            reel = null; still = null; seen = false; mirrored = side == Side.FRONT; offset = Long.MAX_VALUE
            picture = glass.Picture(moving = true)
            texture = SurfaceTexture(picture.texture).also { it.setOnFrameAvailableListener({ from -> if (from === texture) arrived(this) }, gl) }
        }
        /** @param turn how far a live picture has to be turned to stand upright. @param mirror the front camera as in a mirror. */
        fun now(turn: Int, mirror: Boolean): Glass.Seen {
            val kept = still != null || (reel != null && clips == null)
            return Glass.Seen(still ?: if (seen) picture else dark, if (kept) 0 else turn, flip = side == Side.FRONT && (mirrored && still == null) != mirror)
        }
    }
    private lateinit var glass: Glass
    private lateinit var dark: Glass.Picture
    private lateinit var lives: Map<Side, Live>
    private var pane: Glass.Pane? = null
    private var film: Film? = null
    private var drawn = 0L
    private var shape = layout
    private var leads = lead
    private var one: Side? = null
    @Volatile private var upright = 0
    /** How the screen is turned, on tablets that are held on their side. */
    @Volatile var screenTurn = 0

    init {
        gl.post {
            glass = Glass()
            dark = glass.Picture(moving = false).set(Bitmap.createBitmap(3, 4, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF1A211F.toInt()) })
            lives = Side.entries.associateWith { Live(it) }
        }
    }

    private fun arrived(live: Live) {
        live.texture.updateTexImage(); live.texture.getTransformMatrix(live.picture.matrix)
        live.seen = true
        val now = System.nanoTime(); val at = live.texture.timestamp
        live.offset = minOf(live.offset, now - at)
        film?.take(live, at + live.offset)
        // Drawn with the leading camera's pictures, and without it when it gives none.
        if (live.side == leads || now - drawn > 60_000_000) draw()
    }

    private fun draw() {
        val pane = pane ?: return
        drawn = System.nanoTime()
        val turn = (360 - screenTurn) % 360
        // Before the first picture there is nothing to lay out.
        val shape = if (lives.values.none { it.seen || it.still != null }) shape.copy(style = Layout.Style.SINGLE) else shape
        try { pane.draw { glass.lay(pane.width, pane.height, lives[leads]!!.now(turn, true), lives[leads.other]!!.now(turn, true), shape) } } catch (e: Exception) { Log.w(TAG, "screen", e) }
    }

    /** One film: each side that is filmed now, in its own file, and the sound in both. */
    private inner class Film(val take: Take, val sides: List<Side>, val turn: Int, sound: Boolean, under: File?) {
        private val clips = sides.associateWith { Clip(library.file(take, it), if (sound) 2 else 1) }
        private val strips = HashMap<Side, Strip>()
        private var ear: Ear? = null
        private var closed = false
        var began = 0L

        init {
            try {
                for (side in sides) { val p = lives[side]!!.picture; val lying = turn % 180 != 0; val w = if (lying) p.height else p.width; val h = if (lying) p.width else p.height; strips[side] = Strip(glass, clips[side]!!, w, h, (w * h * 7).coerceIn(2_000_000, 16_000_000)) }
                if (sound) ear = Ear(clips.values.toList(), under) { gl.post { begin() } } else begin()
            } catch (e: Exception) { close(); throw e }
        }
        private fun begin() {
            if (closed) return
            began = System.nanoTime(); ear?.from = began
            for (side in sides) put(side, 0)
            for (live in lives.values) if (live.side !in sides) live.reel?.show(0, false)
            main.post { started() }
        }
        private fun put(side: Side, micros: Long) { val strip = strips[side]!!; val seen = lives[side]!!.now(turn, false); strip.draw(micros) { glass.lay(strip.width, strip.height, seen, seen, Layout(Layout.Style.SINGLE)) } }
        fun take(live: Live, at: Long) {
            if (began == 0L || live.side !in sides) return
            val micros = (at - began) / 1000
            for (other in lives.values) if (other.side !in sides) other.reel?.show(micros, false)
            val strip = strips[live.side]!!
            // Never two pictures at one moment.
            if (micros > strip.last + 4000) put(live.side, micros)
        }
        /** Both files end with the same moment. The length, or null when it could not be kept. */
        fun end(): Double? {
            if (began == 0L) { close(); return null }
            val to = System.nanoTime(); ear?.to = to
            val last = maxOf((to - began) / 1000, strips.values.maxOf { it.last } + 1000)
            for (side in sides) put(side, last)
            val whole = close()
            return if (whole) last / 1e6 else null
        }
        private fun close(): Boolean {
            closed = true
            val good = strips.values.map { it.close(); it.broken == null }.all { it }
            ear?.close()
            return clips.values.map { it.close() }.all { it } && good && strips.size == sides.size
        }
    }

    // MARK: Started, resting, shown

    fun show(surface: SurfaceTexture, width: Int, height: Int) { gl.post { pane?.close(); pane = try { glass.Pane(surface, width, height, screen = true) } catch (e: Exception) { Log.w(TAG, "screen", e); null }; draw() } }
    /** Waits until nothing is drawn there any more: the surface goes away after this. */
    fun hide() { val done = java.util.concurrent.CountDownLatch(1); gl.post { pane?.close(); pane = null; done.countDown() }; done.await(2, java.util.concurrent.TimeUnit.SECONDS) }

    private val level = object : OrientationEventListener(context) {
        override fun onOrientationChanged(degrees: Int) { if (degrees != ORIENTATION_UNKNOWN) { val near = ((degrees + 45) / 90 * 90) % 360; if (kotlin.math.abs(((degrees - near + 540) % 360) - 180) < 35) upright = near } }
    }

    private fun allowed(what: String) = context.checkSelfPermission(what) == PackageManager.PERMISSION_GRANTED

    fun start() {
        if (wanted) return
        if (clips == null) {
            if (!allowed(Manifest.permission.CAMERA)) { phase = Phase.DENIED; return }
            if (!cameras.has(Side.BACK) || !cameras.has(Side.FRONT)) { phase = Phase.NO_CAMERA; return }
        }
        wanted = true; trouble = null; phase = Phase.STARTING; level.enable()
        together = first == null && (alone?.not() ?: (clips != null || cameras.mayBeBoth()))
        open()
    }

    private fun open() {
        val sides = if (together) Side.entries.toList() else listOf(first?.other ?: lead)
        zoom = mapOf(Side.BACK to 1f, Side.FRONT to 1f); lit = false
        gl.post {
            for (side in sides) lives[side]!!.clear()
            if (!together && first == null) lives[sides[0].other]!!.clear()
            one = if (sides.size == 1) sides[0] else null
            val given = clips
            if (given != null) { for (side in sides) { val live = lives[side]!!; live.mirrored = false; live.reel = Reel(given[side]!!, Surface(live.texture)).also { live.picture.width = it.width; live.picture.height = it.height } }; gl.removeCallbacks(running); gl.post(running); main.post { hear(Cameras.News.Open(emptyMap(), 0.6f, true)) } }
            else cameras.open(sides.associateWith { lives[it]!!.texture })
        }
    }

    /** The camera that is needed now. When the app is away, the next start opens it. */
    private fun again() { if (wanted) { cameras.close(); phase = Phase.STARTING; open() } }

    private fun hear(news: Cameras.News) {
        if (!wanted) return
        when (news) {
            is Cameras.News.Open -> {
                phase = Phase.READY; widest = news.widest; hasLight = news.light
                val now = SystemClock.elapsedRealtime(); opened = now
                gl.post { for ((side, size) in news.sizes) lives[side]!!.picture.run { width = size.width; height = size.height } }
                // Some phones open both cameras and then give the pictures of one.
                if (together && clips == null) main.postDelayed({ if (wanted && together && opened == now && !filming) gl.post { if (lives.values.any { !it.seen }) cameras.notBoth() } }, 5000)
            }
            Cameras.News.OneAtATime -> { together = false; open() }
            is Cameras.News.Lost -> when {
                // A phone whose cameras start together and then break: one at a time from here on, once its camera service has come back.
                news.pair && !filming && !busy -> { together = false; phase = Phase.STARTING; main.postDelayed({ if (wanted && phase == Phase.STARTING) open() }, 1200) }
                else -> { if (filming) stop(); phase = Phase.FAILED; wanted = false }
            }
        }
    }
    private var opened = 0L

    /** The cameras rest while the app is away or another screen is in front. */
    fun rest() {
        if (filming) stop()
        if (!wanted) return
        wanted = false; lit = false; level.disable(); cameras.close()
        gl.post { gl.removeCallbacks(running); if (clips != null) for (live in lives.values) if (live.side != first) live.clear() }
        if (phase == Phase.READY) phase = Phase.STARTING
    }

    // MARK: The shutter

    fun shutter() {
        if (phase != Phase.READY || busy) return
        if (photo) photograph() else if (filming) stop() else film()
    }

    /** Whether this camera has given a picture since it was opened. */
    fun sees(side: Side) = this::lives.isInitialized && lives[side]!!.seen

    /** On `gl`, once each of these sides has given a picture: a tap in the first moment after opening counts too. */
    private fun whenSeen(sides: List<Side>, tries: Int = 150, then: () -> Unit) { gl.post { if (tries > 0 && sides.any { !lives[it]!!.seen }) gl.postDelayed({ whenSeen(sides, tries - 1, then) }, 40) else then() } }

    /** What the first half of a take made one side after the other is kept in. */
    private var half: Take? = null

    private fun film() {
        busy = true; seconds = 0.0; trouble = null
        val from = half ?: Take(lead = lead, layout = layout)
        val sound = allowed(Manifest.permission.RECORD_AUDIO)
        val now = if (together) Side.entries.toList() else listOf(first?.other ?: lead); val before = first
        whenSeen(now) {
            try {
                if (context.filesDir.usableSpace < 300_000_000) { main.post { busy = false; trouble = Trouble.NO_ROOM }; return@whenSeen }
                library.folder(from).mkdirs()
                if (now.any { !lives[it]!!.seen }) error("no picture yet")
                val turn = if (before == null) upright else halfTurn
                halfTurn = turn
                val take = from.copy(sound = if (sound) now.first() else from.sound)
                val picture = lives[now.first()]!!.picture
                val wide = (turn % 180 != 0) == (picture.height > picture.width)
                val made = if (before == null && wide) take.copy(layout = take.layout.copy(shape = Layout.Shape.WIDE)) else take
                film = Film(made, now, turn, sound, before?.takeIf { from.sound != null }?.let { library.file(from, it) })
            } catch (e: Exception) { Log.w(TAG, "film", e); film = null; main.post { busy = false; trouble = Trouble.NOT_STARTED; if (half == null) library.folder(from).deleteRecursively() } }
        }
    }
    private var halfTurn = 0

    private fun started() { if (!busy) return; busy = false; filming = true; if (!wanted) { stop(); return }; since = SystemClock.elapsedRealtime(); changes.clear(); main.post(clock) }
    private var since = 0L
    private val changes = ArrayList<Double>()
    private val clock = object : Runnable {
        override fun run() {
            if (!filming) return
            seconds = (SystemClock.elapsedRealtime() - since) / 1000.0
            // The second side ends where the first one did.
            half?.let { if (seconds >= it.seconds) { stop(); return } }
            main.postDelayed(this, 50)
        }
    }

    private fun stop() {
        if (!filming) return
        filming = false; busy = true
        val moments = changes.toList()
        gl.post {
            val it = film; film = null
            val long = it?.end()
            val take = it?.take
            main.post { finish(take, long, moments) }
        }
    }

    private fun finish(take: Take?, long: Double?, moments: List<Double>) {
        busy = false
        if (take == null || long == null || long < 0.4) {
            if (long == null) trouble = Trouble.NOT_KEPT
            if (take != null && half == null) library.folder(take).deleteRecursively()
            return
        }
        if (together) { var whole = take.copy(seconds = long); for (m in moments) if (m < long - 0.2) whole = whole.changedAt(m); keep(whole); return }
        val before = first
        if (before == null) {
            half = take.copy(seconds = long); first = lead
            val file = library.file(take, lead); val side = lead
            gl.post { val live = lives[side]!!; live.clear(); live.mirrored = false; try { live.reel = Reel(file, Surface(live.texture)).also { live.picture.width = it.width; live.picture.height = it.height; it.show(0, true) } } catch (e: Exception) { Log.w(TAG, "first side", e) } }
            again()
        } else { half = null; first = null; keep(take.copy(seconds = minOf(long, take.seconds))) }
    }

    private fun keep(take: Take) {
        val at = library.cover(take)
        gl.post {
            runCatching { cover(take).compressTo(at, 82) }
            main.post { library.add(take); library.drawn(); made(take) }
        }
    }
    private fun cover(take: Take): Bitmap { val s = take.layout.shape; val share = 480f / maxOf(s.width, s.height); return glass.photo((s.width * share).toInt(), (s.height * share).toInt(), lives[take.lead]!!.now(halfTurn, true), lives[take.lead.other]!!.now(halfTurn, true), take.layout) }

    private fun photograph() {
        busy = true; flash++; trouble = null
        val from = half ?: Take(photo = true, lead = lead, layout = layout)
        val sides = if (together) Side.entries.toList() else listOf(first?.other ?: lead); val before = first
        whenSeen(sides) {
            var taken: Take? = null
            try {
                library.folder(from).mkdirs(); if (sides.any { !lives[it]!!.seen }) error("no picture yet")
                val turn = if (before == null) upright else halfTurn; halfTurn = turn
                var lying = false
                for (side in sides) {
                    val seen = lives[side]!!.now(turn, false); lying = seen.wide > seen.high
                    val picture = glass.photo(seen.wide, seen.high, seen, seen, Layout(Layout.Style.SINGLE)); picture.compressTo(library.file(from, side), 94)
                    if (!together) { val live = lives[side]!!; live.still = glass.Picture(moving = false).set(picture) }
                }
                taken = if (before == null) from.copy(layout = from.layout.copy(shape = if (lying) Layout.Shape.WIDE else Layout.Shape.CLASSIC)) else from
            } catch (e: Exception) { Log.w(TAG, "photo", e); if (before == null) library.folder(from).deleteRecursively() }
            main.post {
                busy = false
                val take = taken
                if (take == null) trouble = Trouble.NO_PHOTO
                else if (together || before != null) { half = null; first = null; keep(take) }
                else { half = take; first = lead; again() }
            }
        }
    }

    /** Lets go of the side that was filmed already. */
    fun startOver() {
        val gone = half ?: return
        if (filming || busy) return
        half = null; first = null; library.folder(gone).deleteRecursively()
        again()
    }

    /** The app is closed. */
    fun close() { rest(); gl.post { film?.end(); film = null; pane?.close(); pane = null; lives.values.forEach { it.reel?.close() }; glass.close(); Looper.myLooper()?.quitSafely() } }

    // MARK: Controls

    fun set(to: Layout) { layout = to; library.layout = to; gl.post { shape = to; draw() } }

    /** The cameras change places, also in the middle of a video: the finished one does the same at that moment. */
    fun change() {
        if (!together && (first != null || filming || busy)) return
        lead = lead.other; val now = lead
        gl.post { leads = now; draw() }
        if (filming) changes += (SystemClock.elapsedRealtime() - since) / 1000.0
        if (!together) again()
    }

    fun zoom(side: Side, to: Float) { val ratio = to.coerceIn(if (side == Side.BACK) minOf(1f, widest) else 1f, 8f); zoom = zoom + (side to ratio); cameras.zoom(side, ratio) }
    fun light() { lit = !lit; cameras.light(lit) }
    fun look(side: Side, x: Float, y: Float) = cameras.look(side, x, y)
    /** The camera that is live now, where only one is. */
    val live: Side get() = if (together) lead else first?.other ?: lead

    // MARK: Clips in place of the cameras, for the tests and the store's pictures

    private val running = object : Runnable {
        private var from = 0L
        override fun run() {
            if (clips == null || !wanted) return
            if (from == 0L) from = System.nanoTime()
            val at = (System.nanoTime() - from) / 1000 % 8_800_000
            for (live in lives.values) if (one == null || live.side == one) live.reel?.show(at, false)
            gl.postDelayed(this, 25)
        }
    }

    companion object {
        /** Set by the tests alone. */
        var clips: Map<Side, File>? = null
        var alone: Boolean? = null
    }
}

fun Bitmap.compressTo(file: File, quality: Int) { file.outputStream().use { compress(Bitmap.CompressFormat.JPEG, quality, it) } }
