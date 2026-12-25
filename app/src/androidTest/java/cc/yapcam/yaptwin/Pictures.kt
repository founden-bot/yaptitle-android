package cc.yapcam.yaptwin

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cc.yapcam.yaptwin.Phone.activity
import cc.yapcam.yaptwin.Phone.find
import cc.yapcam.yaptwin.Phone.job
import cc.yapcam.yaptwin.Phone.library
import cc.yapcam.yaptwin.Phone.main
import cc.yapcam.yaptwin.Phone.stage
import cc.yapcam.yaptwin.Phone.until
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** The five screens for the store pictures in one language of Google Play: -e lang de-DE. store/pictures.mjs puts the line above each. */
@RunWith(AndroidJUnit4::class)
class Pictures {
    private val lang = InstrumentationRegistry.getArguments().getString("lang", "en-US")

    /** A pair of clips of this test, filmed by both cameras of somebody's phone at once. */
    private fun pair(name: String): Map<Side, File> = Side.entries.associateWith { side ->
        File(Phone.context.cacheDir, "$name-${side.file}.mp4").also { to -> if (!to.exists()) Phone.test.context.assets.open(to.name).use { from -> to.outputStream().use { from.copyTo(it) } } }
    }

    @Test fun all() {
        Phone.allow(); main { library.takes.forEach(library::delete); library.own(false) }
        camera("camera", "cook", Layout(x = 0.76f, y = 0.2f, size = 0.42f))
        editor("layout", "hill", Layout(shape = Layout.Shape.CLASSIC, x = 0.72f, y = 0.72f, size = 0.46f, round = true), 1.5)
        editor("swap", "cook", Layout(x = 0.76f, y = 0.2f, size = 0.4f), 4.3)
        editor("wide", "beach", Layout(Layout.Style.SIDES, Layout.Shape.WIDE), 2.0)
        camera("stacked", "snow", Layout(Layout.Style.STACKED))
    }

    private fun camera(name: String, clips: String, layout: Layout) {
        Stage.clips = pair(clips); main { library.layout = layout }
        Phone.start(); main { stage.set(layout) }; until("the cameras run", 40) { main { stage.phase == Stage.Phase.READY } }; SystemClock.sleep(2500)
        save(name)
    }

    private fun editor(name: String, clips: String, layout: Layout, time: Double) {
        Stage.clips = pair(clips)
        val take = Take(seconds = 5.9, switches = listOf(2.4), layout = layout.copy(mirrored = false)); library.folder(take).mkdirs()
        for ((side, clip) in pair(clips)) clip.copyTo(library.file(take, side))
        Phone.start(); main { library.add(take); activity().open(take) }; find("save"); until("it can be saved", 40) { main { job.phase == TakeJob.Phase.Ready } }
        main { job.go(time) }; SystemClock.sleep(2500); save(name)
        main { activity().go(MainActivity.Page.Camera); library.delete(take) }; SystemClock.sleep(600)
    }

    private fun save(name: String) = File(Phone.context.getExternalFilesDir(null), "$lang-$name.png").outputStream().use { Phone.test.uiAutomation.takeScreenshot().copy(Bitmap.Config.ARGB_8888, false).compress(Bitmap.CompressFormat.PNG, 100, it) }
}
