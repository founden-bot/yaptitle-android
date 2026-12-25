package cc.yapcam.yapclear

import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import java.io.File

/** A phone with the app on it, for instrumented tests. */
object Phone {
    val test = InstrumentationRegistry.getInstrumentation()
    val context = test.targetContext
    val device: UiDevice = UiDevice.getInstance(test)
    val library get() = Library.of(context)

    fun say(what: String) { Log.i("WALK", what) }
    fun shell(command: String): String = device.executeShellCommand(command)
    fun shot(name: String) { shell("mkdir -p /sdcard/Download"); shell("screencap -p /sdcard/Download/$name.png") }
    fun find(tag: String, wait: Long = 15_000): UiObject2 =
        device.wait(Until.findObject(By.res(tag)), wait) ?: run { shot("missing-$tag"); error("no $tag on screen") }

    fun <T> main(what: () -> T): T {
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) return what()
        var out: Result<T>? = null
        test.runOnMainSync { out = runCatching(what) }
        return out!!.getOrThrow()
    }

    fun until(what: String, seconds: Int, done: () -> Boolean) {
        val began = SystemClock.elapsedRealtime()
        while (!done()) {
            if (SystemClock.elapsedRealtime() - began > seconds * 1000L) {
                shot("waiting")
                error("$what: not after $seconds s")
            }
            SystemClock.sleep(150)
        }
    }

    fun activity(): MainActivity = main {
        ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
            .filterIsInstance<MainActivity>().first()
    }

    fun start() {
        context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        find("choose")
    }

    /** Copies a test asset into cacheDir so the app can read it as a regular file. */
    fun asset(name: String): File = File(context.cacheDir, name).also { to ->
        if (!to.exists()) test.context.assets.open(name).use { from -> to.outputStream().use { from.copyTo(it) } }
    }

    class Facts(val wide: Int, val high: Int, val turned: Int, val seconds: Double, val sound: Boolean, val video: Boolean)
    fun facts(at: Uri): Facts = MediaMetadataRetriever().run {
        try {
            setDataSource(context, at)
            fun n(key: Int) = extractMetadata(key)?.toIntOrNull() ?: 0
            Facts(
                n(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH),
                n(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT),
                n(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION),
                n(MediaMetadataRetriever.METADATA_KEY_DURATION) / 1000.0,
                extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes",
                extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == "yes",
            )
        } finally { release() }
    }
}
