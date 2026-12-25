package cc.yapcam.yaptwin

import android.Manifest
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage as Moment
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import java.io.File
import kotlin.math.abs

/** A phone with the app on it, for the tests. */
object Phone {
    val test = InstrumentationRegistry.getInstrumentation()
    val context = test.targetContext
    val device: UiDevice = UiDevice.getInstance(test)
    val library get() = Library.of(context)

    fun say(what: String) { Log.i("WALK", what) }
    fun shell(command: String): String = device.executeShellCommand(command)
    fun shot(name: String) { shell("mkdir -p /sdcard/Download"); shell("screencap -p /sdcard/Download/$name.png") }
    fun find(tag: String, wait: Long = 20_000): UiObject2 = device.wait(Until.findObject(By.res(tag)), wait) ?: run { shot("missing-$tag"); error("no $tag on screen") }
    fun <T> main(what: () -> T): T { if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) return what(); var out: Result<T>? = null; test.runOnMainSync { out = runCatching(what) }; return out!!.getOrThrow() }
    fun until(what: String, seconds: Int, done: () -> Boolean) { val began = SystemClock.elapsedRealtime(); while (!done()) { if (SystemClock.elapsedRealtime() - began > seconds * 1000L) { shot("waiting"); error("$what: not after $seconds s") }; SystemClock.sleep(150) } }
    fun activity(): MainActivity = main { ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Moment.RESUMED).filterIsInstance<MainActivity>().first() }
    fun allow() { for (p in listOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)) test.uiAutomation.grantRuntimePermission(context.packageName, p) }
    private fun open(): MainActivity? = main { ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Moment.RESUMED).filterIsInstance<MainActivity>().firstOrNull() }
    /** Opens the app anew: the one that was open before is gone by then. */
    fun start() { val before = open(); context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)); until("the app is open", 30) { open().let { it != null && it !== before } }; find("shutter") }
    val stage get() = activity().stage
    val job get() = activity().job!!

    /** The app's own clips in place of the cameras. */
    fun clips(): Map<Side, File> = Side.entries.associateWith { side -> File(context.cacheDir, "${side.file}.mp4").also { to -> if (!to.exists()) context.assets.open("sample-${side.file}.mp4").use { from -> to.outputStream().use { from.copyTo(it) } } } }

    class Facts(val wide: Int, val high: Int, val seconds: Double, val sound: Boolean, val bitrate: Int, val frames: Int) { override fun toString() = "${wide}x$high, $seconds s, sound $sound, ${bitrate / 1000} kbit/s, $frames frames" }
    private fun <T> read(at: Uri, what: MediaMetadataRetriever.() -> T): T = MediaMetadataRetriever().run { try { setDataSource(context, at); what() } finally { release() } }
    fun facts(at: Uri): Facts = read(at) {
        fun n(key: Int) = extractMetadata(key)?.toIntOrNull() ?: 0
        Facts(n(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH), n(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT), n(MediaMetadataRetriever.METADATA_KEY_DURATION) / 1000.0, extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes", n(MediaMetadataRetriever.METADATA_KEY_BITRATE), n(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT))
    }
    /** Android 10 now and then hands out no frame of a file it reads a moment later. */
    fun frame(at: Uri, seconds: Double): Bitmap {
        repeat(4) { read(at) { getFrameAtTime((seconds * 1e6).toLong(), MediaMetadataRetriever.OPTION_CLOSEST) }?.let { return it.copy(Bitmap.Config.ARGB_8888, false) }; SystemClock.sleep(1500) }
        error("no frame at $seconds s of $at")
    }
    fun keep(picture: Bitmap, name: String) { val file = File(context.getExternalFilesDir(null), "$name.jpg"); picture.compressTo(file, 85); shell("mkdir -p /sdcard/Download"); shell("cp ${file.path} /sdcard/Download/") }

    /** How far two pictures lie apart, 0 to 255 per color, compared as small ones. */
    fun apart(a: Bitmap, b: Bitmap, mirror: Boolean = false): Double {
        val x = Bitmap.createScaledBitmap(a, 24, 24, true); val y = Bitmap.createScaledBitmap(b, 24, 24, true); var sum = 0.0
        for (i in 0 until 24) for (j in 0 until 24) { val p = x.getPixel(i, j); val q = y.getPixel(if (mirror) 23 - i else i, j); sum += abs(Color.red(p) - Color.red(q)) + abs(Color.green(p) - Color.green(q)) + abs(Color.blue(p) - Color.blue(q)) }
        return sum / (24 * 24 * 3)
    }
    fun part(a: Bitmap, x: Double, y: Double, w: Double, h: Double): Bitmap = Bitmap.createBitmap(a, (x * a.width).toInt(), (y * a.height).toInt(), (w * a.width).toInt(), (h * a.height).toInt())
}
