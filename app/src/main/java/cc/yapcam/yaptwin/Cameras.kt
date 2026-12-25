package cc.yapcam.yaptwin

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.MeteringRectangle
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import android.util.Range
import android.util.Size
import android.view.Surface
import java.util.concurrent.Executor
import kotlin.math.abs

/** The phone's cameras: both at once where the phone can, else one at a time. All of it happens on `desk`, a thread of its own.
 *
 *  Which phones can is told by Android (from version 11 on), but many that can do not say so: there both are opened to see, and the answer is kept. */
@SuppressLint("MissingPermission")
class Cameras(private val context: Context, private val heard: (News) -> Unit) {
    sealed interface News {
        /** They run. `sizes` are those of the pictures as they stand upright; `widest` is how far the one on the back zooms out. */
        class Open(val sizes: Map<Side, Size>, val widest: Float, val light: Boolean) : News
        /** Two at once is more than this phone can. */
        object OneAtATime : News
        /** Another app took the camera, or it stopped. `pair` when it was one of two that this phone never said it runs together, a moment after they started. */
        class Lost(val why: String, val pair: Boolean) : News
    }
    private class One(val side: Side, val id: String, val facts: CameraCharacteristics, val size: Size, val surface: Surface) { var device: CameraDevice? = null; var session: CameraCaptureSession? = null; var request: CaptureRequest.Builder? = null; var zoom = 1f }

    private val manager = context.getSystemService(CameraManager::class.java)
    private val notes = context.getSharedPreferences("cameras", Context.MODE_PRIVATE)
    private val desk = Handler(HandlerThread("cameras").apply { start() }.looper)
    private val executor = Executor { desk.post(it) }
    private val open = LinkedHashMap<Side, One>()
    /** Raised with every opening and closing: what an earlier one still says is not listened to. */
    private var turn = 0
    private var lit = false

    private fun facts(id: String) = manager.getCameraCharacteristics(id)
    private fun first(side: Side): String? = runCatching { manager.cameraIdList.firstOrNull { facts(it).get(CameraCharacteristics.LENS_FACING) == if (side == Side.BACK) CameraMetadata.LENS_FACING_BACK else CameraMetadata.LENS_FACING_FRONT } }.getOrNull()
    fun has(side: Side) = first(side) != null

    /** The pair this phone says it runs together. */
    private fun pair(): Map<Side, String>? {
        if (Build.VERSION.SDK_INT < 30) return null
        val usual = Side.entries.associateWith { first(it) }
        return runCatching { manager.concurrentCameraIds }.getOrNull().orEmpty().mapNotNull { set ->
            val back = set.sorted().sortedByDescending { it == usual[Side.BACK] }.firstOrNull { facts(it).get(CameraCharacteristics.LENS_FACING) == CameraMetadata.LENS_FACING_BACK }
            val front = set.sorted().sortedByDescending { it == usual[Side.FRONT] }.firstOrNull { facts(it).get(CameraCharacteristics.LENS_FACING) == CameraMetadata.LENS_FACING_FRONT }
            if (back != null && front != null) mapOf(Side.BACK to back, Side.FRONT to front) else null
        }.maxByOrNull { p -> p.count { usual[it.key] == it.value } }
    }

    // An update of the phone's software may change what it can.
    private val mark = "one:" + Build.FINGERPRINT
    /** Whether filming with both is worth trying here. */
    fun mayBeBoth(): Boolean = has(Side.BACK) && has(Side.FRONT) && !notes.getBoolean(mark, false)
    /** Both were open, and one of them gave no picture: remembered, unless the phone says that it can. */
    fun notBoth() = desk.post { if (open.size == 2) refuse("no picture") }

    private fun refuse(why: String) {
        Log.w(TAG, "both at once: $why")
        shut()
        if (pair() == null) notes.edit().putBoolean(mark, true).apply()
        heard(News.OneAtATime)
    }

    fun open(textures: Map<Side, SurfaceTexture>) = desk.post {
        shut()
        val now = turn; val both = textures.size == 2
        val ids = (if (both) pair() else null) ?: textures.keys.associateWith { first(it) ?: "" }
        Log.i(TAG, "opening $ids, declared pair ${pair()}")
        try {
            for ((side, texture) in textures) {
                val id = ids[side]!!; val facts = facts(id); val size = size(facts)
                texture.setDefaultBufferSize(size.width, size.height)
                val one = One(side, id, facts, size, Surface(texture)); open[side] = one
                manager.openCamera(id, executor, object : CameraDevice.StateCallback() {
                    override fun onOpened(camera: CameraDevice) {
                        if (now != turn) { camera.close(); return }
                        one.device = camera
                        // Phones want every camera open before the first of them starts.
                        if (open.values.all { it.device != null }) open.values.forEach { begin(it, now, both) }
                    }
                    override fun onDisconnected(camera: CameraDevice) { camera.close(); if (now == turn) trouble("disconnected ${side.name}", both) }
                    override fun onError(camera: CameraDevice, error: Int) { camera.close(); if (now == turn) trouble("error $error ${side.name}", both, broke = true) }
                })
            }
        } catch (e: Exception) { if (now == turn) trouble(e.toString(), both) }
    }

    private var running = false
    private var since = 0L
    private fun trouble(why: String, both: Boolean, broke: Boolean = false) {
        if (both && !running) { refuse(why); return }
        Log.w(TAG, "camera: $why")
        val couple = both && broke && SystemClock.elapsedRealtime() - since < 10_000 && pair() == null
        shut(); heard(News.Lost(why, couple))
    }

    private fun begin(one: One, now: Int, both: Boolean) {
        try {
            one.device!!.createCaptureSession(SessionConfiguration(SessionConfiguration.SESSION_REGULAR, listOf(OutputConfiguration(one.surface)), executor, object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(session: CameraCaptureSession) {
                    if (now != turn) return
                    one.session = session
                    one.request = one.device!!.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply {
                        addTarget(one.surface)
                        if (one.facts.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)?.contains(CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO) == true) set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
                        pace(one.facts)?.let { set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, it) }
                    }
                    if (!send(one)) { trouble("no pictures from ${one.side.name}", both); return }
                    if (open.values.all { it.session != null }) {
                        running = true; since = SystemClock.elapsedRealtime()
                        heard(News.Open(open.mapValues { (_, o) -> if (upright(o.facts) % 180 == 0) o.size else Size(o.size.height, o.size.width) }, open[Side.BACK]?.let { reach(it.facts).lower } ?: 1f, open[Side.BACK]?.facts?.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true))
                    }
                }
                override fun onConfigureFailed(session: CameraCaptureSession) { if (now == turn) trouble("not configured ${one.side.name}", both) }
            }))
        } catch (e: Exception) { if (now == turn) trouble(e.toString(), both) }
    }

    private fun send(one: One): Boolean = try { one.session!!.setRepeatingRequest(one.request!!.build(), null, desk); true } catch (e: Exception) { Log.w(TAG, "request ${one.side}: $e"); false }

    fun close() = desk.post { shut() }
    private fun shut() {
        turn++; running = false; lit = false
        for (one in open.values) { runCatching { one.session?.close() }; runCatching { one.device?.close() }; one.surface.release() }
        open.clear()
    }

    private fun upright(facts: CameraCharacteristics) = facts.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
    /** 4:3, which is all the sensor sees, at the size every phone with two cameras at once has to allow (1440 wide). */
    private fun size(facts: CameraCharacteristics): Size {
        val all = facts.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)!!.getOutputSizes(SurfaceTexture::class.java).filter { it.width <= 1920 && it.height <= 1440 }
        return all.filter { abs(it.width * 3 - it.height * 4) < 24 && it.width <= 1600 }.maxByOrNull { it.width * it.height }?.takeIf { it.width >= 960 } ?: all.filter { it.height <= 1088 }.maxByOrNull { it.width * it.height } ?: all.first()
    }
    /** 30 pictures a second, fewer in the dark, where each then gets more light. */
    private fun pace(facts: CameraCharacteristics): Range<Int>? = facts.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)?.filter { it.upper == 30 }?.let { all -> all.filter { it.lower in 15..24 }.maxByOrNull { it.lower } ?: all.maxByOrNull { it.lower } }

    private fun reach(facts: CameraCharacteristics): Range<Float> = (if (Build.VERSION.SDK_INT >= 30) facts.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE) else null) ?: Range(1f, facts.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 1f)

    fun zoom(side: Side, ratio: Float) = desk.post {
        val one = open[side] ?: return@post; val request = one.request ?: return@post
        one.zoom = reach(one.facts).clamp(ratio)
        if (Build.VERSION.SDK_INT >= 30) request.set(CaptureRequest.CONTROL_ZOOM_RATIO, one.zoom)
        else one.facts.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)?.let { a -> val w = (a.width() / one.zoom).toInt(); val h = (a.height() / one.zoom).toInt(); request.set(CaptureRequest.SCALER_CROP_REGION, Rect((a.width() - w) / 2, (a.height() - h) / 2, (a.width() + w) / 2, (a.height() + h) / 2)) }
        send(one)
    }

    fun light(on: Boolean) = desk.post { val one = open[Side.BACK] ?: return@post; lit = on; one.request?.set(CaptureRequest.FLASH_MODE, if (on) CameraMetadata.FLASH_MODE_TORCH else CameraMetadata.FLASH_MODE_OFF); if (one.request != null) send(one) }

    /** Sharpness and light are measured at this place of the picture (a share of it, as it stands upright and, in front, as in a mirror) for a while. */
    fun look(side: Side, x: Float, y: Float) = desk.post {
        val one = open[side] ?: return@post; val request = one.request ?: return@post
        val area = one.facts.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE) ?: return@post
        val across = if (side == Side.FRONT) 1 - x else x
        val (sx, sy) = when (upright(one.facts)) { 90 -> y to 1 - across; 180 -> 1 - across to 1 - y; 270 -> 1 - y to across; else -> across to y }
        val half = area.width() / 14
        val place = MeteringRectangle(Rect((sx * area.width()).toInt() - half, (sy * area.height()).toInt() - half, (sx * area.width()).toInt() + half, (sy * area.height()).toInt() + half).apply { if (!intersect(0, 0, area.width(), area.height())) set(0, 0, half, half) }, MeteringRectangle.METERING_WEIGHT_MAX - 1)
        if ((one.facts.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AE) ?: 0) > 0) request.set(CaptureRequest.CONTROL_AE_REGIONS, arrayOf(place))
        if ((one.facts.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF) ?: 0) > 0) {
            request.set(CaptureRequest.CONTROL_AF_REGIONS, arrayOf(place)); request.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_AUTO)
            request.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_START)
            runCatching { one.session?.capture(request.build(), null, desk) }
            request.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_IDLE)
        }
        send(one)
        desk.removeCallbacksAndMessages(one)
        desk.postAtTime({ if (open[side] === one) { request.set(CaptureRequest.CONTROL_AE_REGIONS, null); request.set(CaptureRequest.CONTROL_AF_REGIONS, null); if (one.facts.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)?.contains(CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO) == true) request.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO); send(one) } }, one, SystemClock.uptimeMillis() + 8000)
    }
}
