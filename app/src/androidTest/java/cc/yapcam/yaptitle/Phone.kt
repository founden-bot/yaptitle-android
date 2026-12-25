package cc.yapcam.yaptitle

import android.content.Intent
import android.graphics.Bitmap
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
import org.junit.Assert.assertTrue
import java.io.File

/** A phone with the app on it, for the tests. */
object Phone {
    val test = InstrumentationRegistry.getInstrumentation()
    val context = test.targetContext
    val device: UiDevice = UiDevice.getInstance(test)
    val library get() = Library.of(context)

    fun say(what: String) { Log.i("WALK", what) }
    fun shell(command: String): String = device.executeShellCommand(command)
    fun shot(name: String) { shell("mkdir -p /sdcard/Download"); shell("screencap -p /sdcard/Download/$name.png") }
    fun find(tag: String, wait: Long = 15_000): UiObject2 = device.wait(Until.findObject(By.res(tag)), wait) ?: run { shot("missing-$tag"); error("no $tag on screen") }
    fun <T> main(what: () -> T): T { if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) return what(); var out: Result<T>? = null; test.runOnMainSync { out = runCatching(what) }; return out!!.getOrThrow() }
    fun until(what: String, seconds: Int, done: () -> Boolean) { val began = SystemClock.elapsedRealtime(); while (!done()) { if (SystemClock.elapsedRealtime() - began > seconds * 1000L) { shot("waiting"); error("$what: not after $seconds s") }; SystemClock.sleep(150) } }
    fun activity(): MainActivity = main { ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).filterIsInstance<MainActivity>().first() }
    fun start() { context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)); find("choose") }

    fun files(language: String): File {
        val speech = Speech.of(context); val pack = speech.pack(language)!!
        main { speech.fetch(pack) }
        until("the $language files", 240) { assertTrue("fetching failed", main { speech.fetches[pack.id] } !is Speech.Fetch.Failed); speech.ready(pack) }
        return speech.folder(pack)
    }

    /** A video of the tests, as a file of the app's. */
    fun video(name: String): File = File(context.cacheDir, name).also { to -> if (!to.exists()) test.context.assets.open(name).use { from -> to.outputStream().use { from.copyTo(it) } } }

    class Facts(val wide: Int, val high: Int, val turned: Int, val seconds: Double, val sound: Boolean, val bitrate: Int)
    fun facts(at: Uri): Facts = MediaMetadataRetriever().run { try { setDataSource(context, at)
        fun n(key: Int) = extractMetadata(key)?.toIntOrNull() ?: 0
        Facts(n(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH), n(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT), n(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION), n(MediaMetadataRetriever.METADATA_KEY_DURATION) / 1000.0, extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes", n(MediaMetadataRetriever.METADATA_KEY_BITRATE)) } finally { release() } }
    fun frame(at: Uri, seconds: Double): Bitmap = MediaMetadataRetriever().run { try { setDataSource(context, at); getScaledFrameAtTime((seconds * 1e6).toLong(), MediaMetadataRetriever.OPTION_CLOSEST, 720, 720)!!.copy(Bitmap.Config.ARGB_8888, false) } finally { release() } }
    fun keep(picture: Bitmap, name: String) { val file = File(context.getExternalFilesDir(null), "$name.png"); file.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }; shell("cp ${file.path} /sdcard/Download/") }
}
