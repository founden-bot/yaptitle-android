package cc.yapcam.yaptwin

import android.net.Uri
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import cc.yapcam.yaptwin.Phone.activity
import cc.yapcam.yaptwin.Phone.apart
import cc.yapcam.yaptwin.Phone.device
import cc.yapcam.yaptwin.Phone.facts
import cc.yapcam.yaptwin.Phone.find
import cc.yapcam.yaptwin.Phone.frame
import cc.yapcam.yaptwin.Phone.job
import cc.yapcam.yaptwin.Phone.library
import cc.yapcam.yaptwin.Phone.main
import cc.yapcam.yaptwin.Phone.part
import cc.yapcam.yaptwin.Phone.say
import cc.yapcam.yaptwin.Phone.shot
import cc.yapcam.yaptwin.Phone.stage
import cc.yapcam.yaptwin.Phone.until
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.regex.Pattern
import kotlin.math.abs

/** The app used the way a person uses it. */
@RunWith(AndroidJUnit4::class)
class Walk {
    @Before fun fresh() { Phone.shell("mkdir -p /sdcard/Download"); Stage.clips = null; Stage.alone = null; main { library.takes.forEach(library::delete); library.own(false); library.layout = Layout() } }

    private fun ready() = until("the cameras run", 30) { main { stage.phase == Stage.Phase.READY } }
    private fun save(): Uri { find("save").click(); find("saved", 300_000); SystemClock.sleep(400); return main { job.saved!!.at } }

    /** With the cameras this phone has, whatever they can. */
    @Test fun filmsWithItsOwnCameras() {
        Phone.allow(); Phone.start(); ready(); SystemClock.sleep(6000)
        val both = main { stage.together }; say("both cameras at once: $both; wide to ${main { stage.widest }}, light ${main { stage.hasLight }}"); shot("1-camera")
        find("shutter").click(); until("it films", 10) { main { stage.filming } }; SystemClock.sleep(3000); shot("2-filming")
        if (both) { find("change").click(); SystemClock.sleep(2500); find("shutter").click() }
        else {
            find("shutter").click(); until("the first side is kept", 20) { main { stage.first == Side.BACK } }; ready(); SystemClock.sleep(2500); shot("3-other-side")
            find("shutter").click(); until("it films again", 10) { main { stage.filming } }; SystemClock.sleep(1200); shot("4-other-side-filming")
        }
        find("save", 30_000); until("it can be saved", 20) { main { job.phase == TakeJob.Phase.Ready } }; SystemClock.sleep(1200); shot("5-editor")
        val take = main { job.take }; say("take: $take")
        for (side in Side.entries) say("${side.file}: ${facts(Uri.fromFile(library.file(take, side)))}")
        if (both) assertEquals(1, take.switches.size)
        find("play").click(); until("it plays", 10) { main { job.time > 1.0 } }; shot("6-playing")
        val at = save(); shot("7-saved"); say("saved: ${facts(at)}"); Phone.keep(frame(at, 1.0), "8-in-the-video")
        facts(at).let { assertEquals(1080, it.wide); assertEquals(1920, it.high); assertEquals(take.seconds, it.seconds, 0.25); assertTrue("sound", it.sound || take.sound == null) }
        // Each file holds the whole take; a slow machine lets its sound run on a little.
        for (side in Side.entries) facts(Uri.fromFile(library.file(take, side))).seconds.let { assertTrue("${side.file}: $it s of ${take.seconds} s", it > take.seconds - 0.3 && it < take.seconds + 1.0) }
        find("saved-done").click(); find("editor-close").click(); ready(); SystemClock.sleep(1500)
        // And a photo.
        find("mode").findObject(By.text("Photo")).click(); SystemClock.sleep(400); find("shutter").click()
        if (!both) { until("the first photo is kept", 20) { main { stage.first != null } }; ready(); SystemClock.sleep(1500); shot("9-photo-other-side"); find("shutter").click() }
        find("save", 30_000); until("it can be saved", 20) { main { job.phase == TakeJob.Phase.Ready } }; SystemClock.sleep(800); shot("10-photo")
        val photo = save(); val picture = Phone.context.contentResolver.openInputStream(photo)!!.use { android.graphics.BitmapFactory.decodeStream(it) }; assertEquals(1440, picture.width); assertEquals(1920, picture.height); Phone.keep(picture, "11-the-photo")
        find("saved-done").click(); find("editor-close").click(); find("takes").click(); find("take"); SystemClock.sleep(900); shot("12-takes")
    }

    /** What is filmed with known pictures is what is saved. */
    @Test fun whatIsFilmedIsWhatIsSaved() {
        Phone.allow(); val clips = Phone.clips(); Stage.clips = clips
        Phone.start(); ready(); SystemClock.sleep(1500); shot("20-camera")
        // The small picture goes where it is dragged.
        find("small").visibleBounds.let { device.swipe(it.centerX(), it.centerY(), it.centerX() - 180, it.centerY() + 420, 25) }; SystemClock.sleep(500)
        assertTrue("dragged: ${main { stage.layout }}", main { stage.layout.x < 0.6f && stage.layout.y > 0.4f }); shot("21-dragged")
        for (style in Layout.Style.entries) { find("layout-$style").click(); SystemClock.sleep(450); shot("22-$style") }
        main { stage.set(Layout()) }
        find("shutter").click(); until("it films", 15) { main { stage.filming } }; SystemClock.sleep(3000); find("change").click(); SystemClock.sleep(3000); shot("23-filming"); find("shutter").click()
        find("save", 30_000); until("it can be saved", 20) { main { job.phase == TakeJob.Phase.Ready } }
        val take = main { job.take }; assertEquals(1, take.switches.size); val turn = take.switches[0]
        val back = Uri.fromFile(library.file(take, Side.BACK)); val front = Uri.fromFile(library.file(take, Side.FRONT)); say("back ${facts(back)}; front ${facts(front)}; $take")
        val at = save(); val before = frame(at, turn - 1); val after = frame(at, turn + 1); Phone.keep(before, "24-before"); Phone.keep(after, "25-after")
        // The lower half is the leading camera's alone. In front it is a mirror. A slow machine films few pictures a second: the one beside counts too.
        fun low(p: android.graphics.Bitmap) = part(p, 0.05, 0.55, 0.9, 0.4)
        fun from(saved: android.graphics.Bitmap, file: Uri, at: Double, mirror: Boolean): Double { val f = facts(file); val step = f.seconds / maxOf(1, f.frames); return (-2..2).minOf { apart(low(saved), low(frame(file, at + it * step)), mirror) } }
        val lead = from(before, back, turn - 1, false); val wrong = from(before, front, turn - 1, true); say("before: $lead against $wrong"); assertTrue("the back leads first", lead < wrong / 2 && lead < 14)
        val second = from(after, front, turn + 1, true); val not = from(after, back, turn + 1, false); say("after: $second against $not"); assertTrue("the front leads then", second < not / 2 && second < 14)
        find("saved-done").click()
    }

    /** Android takes the decoder away, as it does for an app in front: the next moment comes from a new one, exactly when it has to be exact. */
    @Test fun aLostDecoderIsReplaced() {
        val clip = java.io.File(Phone.context.cacheDir, "lost.mp4").also { to -> Phone.test.context.assets.open("hill-back.mp4").use { from -> to.outputStream().use { from.copyTo(it) } } }
        val desk = android.os.HandlerThread("lost").apply { start() }; val done = java.util.concurrent.CountDownLatch(1); var said = ""; var wrong: Throwable? = null
        android.os.Handler(desk.looper).post {
            try {
                val glass = Glass(); val picture = glass.Picture(moving = true); val texture = android.graphics.SurfaceTexture(picture.texture); val reel = Reel(clip, android.view.Surface(texture))
                fun at(micros: Long, wait: Boolean): Long { var n = 0; while (true) { if (reel.show(micros, wait) { SystemClock.sleep(120); texture.updateTexImage() }) return texture.timestamp; if (wait || ++n > 200) return -1; SystemClock.sleep(20) } }
                val first = at(1_000_000, true); reel.codec.release()
                val exact = at(2_000_000, true); reel.codec.release()
                val live = at(3_000_000, false)
                said = "first $first, exact $exact, live $live"; reel.close(); texture.release(); picture.close(); glass.close()
                check(first > 0 && exact > first && live > exact) { said }
            } catch (e: Throwable) { wrong = e }
            done.countDown()
        }
        assertTrue("in time", done.await(60, java.util.concurrent.TimeUnit.SECONDS)); say("a lost decoder: $said"); wrong?.let { throw it }
    }

    /** After a jump, forward or back, the editor shows that very moment and not one on the way there. */
    @Test fun showsTheMomentAskedFor() {
        Phone.allow(); Stage.clips = Phone.clips()
        val clip = java.io.File(Phone.context.cacheDir, "walker.mp4").also { to -> Phone.test.context.assets.open("hill-back.mp4").use { from -> to.outputStream().use { from.copyTo(it) } } }
        val take = Take(seconds = 5.9, layout = Layout(style = Layout.Style.SINGLE, mirrored = false)); library.folder(take).mkdirs(); for (side in Side.entries) clip.copyTo(library.file(take, side))
        Phone.start(); main { library.add(take); Phone.activity().open(take) }; find("save"); until("it can be saved", 40) { main { job.phase == TakeJob.Phase.Ready } }
        val moments = (0..23).map { it / 4.0 }; val shown = moments.map { part(frame(Uri.fromFile(clip), it), 0.1, 0.1, 0.8, 0.8) }
        for (time in listOf(4.5, 1.5, 3.0, 0.5, 5.5, 2.0)) {
            main { job.go(time) }; SystemClock.sleep(5000)
            val at = find("stage").visibleBounds; val screen = Phone.test.uiAutomation.takeScreenshot().copy(android.graphics.Bitmap.Config.ARGB_8888, false)
            val seen = part(android.graphics.Bitmap.createBitmap(screen, at.left, at.top, at.width(), at.height()), 0.1, 0.1, 0.8, 0.8)
            val far = shown.map { apart(seen, it) }; val best = moments[far.indexOf(far.min())]; say("asked for $time, shown $best (${far.min()})")
            assertEquals("the moment shown", time, best, 0.26)
        }
    }

    /** A phone that films with one camera at a time. */
    @Test fun oneSideAfterTheOther() {
        Phone.allow(); Stage.clips = Phone.clips(); Stage.alone = true
        Phone.start(); ready(); SystemClock.sleep(1200); shot("30-one-at-a-time")
        find("shutter").click(); until("it films", 15) { main { stage.filming } }; SystemClock.sleep(3500); find("shutter").click()
        until("the first side is kept", 20) { main { stage.first == Side.BACK } }; ready(); until("the other camera is seen", 15) { stage.sees(Side.FRONT) }; SystemClock.sleep(400); shot("31-now-the-other")
        // Begun anew, and filmed again.
        find("start-over").click(); until("nothing is kept", 10) { main { stage.first == null } }; assertTrue(java.io.File(Phone.context.filesDir, "takes").list()!!.isEmpty()); ready(); SystemClock.sleep(1000)
        find("shutter").click(); until("it films", 15) { main { stage.filming } }; SystemClock.sleep(4000); find("shutter").click()
        until("the first side is kept", 20) { main { stage.first == Side.BACK } }; ready(); SystemClock.sleep(1000)
        find("shutter").click(); until("it films again", 15) { main { stage.filming } }; SystemClock.sleep(1500); shot("32-both-seen")
        // It ends by itself where the first one did.
        find("save", 40_000); until("it can be saved", 20) { main { job.phase == TakeJob.Phase.Ready } }; SystemClock.sleep(700); shot("33-together")
        val take = main { job.take }; say("one after the other: $take"); for (side in Side.entries) say("${side.file}: ${facts(Uri.fromFile(library.file(take, side)))}")
        val at = save(); say("saved: ${facts(at)}"); assertEquals(take.seconds, facts(at).seconds, 0.25); Phone.keep(frame(at, 2.0), "34-saved")
        find("saved-done").click(); find("editor-close").click(); ready(); SystemClock.sleep(800)
        find("mode").findObject(By.text("Photo")).click(); find("shutter").click(); until("the first photo is kept", 20) { main { stage.first == Side.BACK } }; ready(); until("the other camera is seen", 15) { stage.sees(Side.FRONT) }; SystemClock.sleep(400); shot("35-photo-other"); find("shutter").click()
        find("save", 30_000); SystemClock.sleep(900); shot("36-photo"); assertEquals(Layout.Shape.CLASSIC, main { job.take.layout.shape })
    }

    @Test fun theSampleIsChangedAndSaved() {
        Phone.allow(); Stage.clips = Phone.clips(); Phone.start(); find("takes").click(); find("sample").click(); find("save")
        until("it can be saved", 30) { main { job.phase == TakeJob.Phase.Ready } }; SystemClock.sleep(900); shot("40-sample")
        find("play").click(); until("it plays", 10) { main { job.time > 1.5 } }; shot("41-playing"); find("play").click()
        assertEquals("2", find("timeline").let { main { job.take.switches.size.toString() } })
        for (style in Layout.Style.entries.reversed()) { find("layout-$style").click(); SystemClock.sleep(500); shot("42-$style") }
        for (shape in Layout.Shape.entries.reversed()) { find("shape-$shape").click(); SystemClock.sleep(900); shot("43-$shape") }
        find("round").click(); find("size").visibleBounds.let { device.click(it.left + it.width() * 8 / 10, it.centerY()) }; SystemClock.sleep(600); shot("44-round"); assertTrue(main { job.take.layout.size > 0.45f }); find("round").click()
        // A swap where the band is touched, and taken back.
        find("timeline").visibleBounds.let { device.click(it.left + it.width() / 6, it.centerY()) }; SystemClock.sleep(900); val time = main { job.time }; assertEquals(1.5, time, 0.35)
        find("change").click(); SystemClock.sleep(400); assertEquals(3, main { job.take.switches.size }); shot("45-swapped"); find("change").click(); SystemClock.sleep(300); assertEquals(2, main { job.take.switches.size })
        find("editor-more").click(); SystemClock.sleep(700); shot("46-menu"); device.pressBack()
        // Every shape comes out at its size.
        for (shape in listOf(Layout.Shape.WIDE, Layout.Shape.SQUARE, Layout.Shape.UPRIGHT)) {
            find("shape-$shape").click(); SystemClock.sleep(300); val began = SystemClock.elapsedRealtime(); val at = save(); val f = facts(at); say("$shape saved in ${SystemClock.elapsedRealtime() - began} ms: $f")
            assertEquals(shape.width, f.wide); assertEquals(shape.height, f.high); assertEquals(Library.SAMPLE_SECONDS, f.seconds, 0.2); assertTrue("${f.frames} frames", f.frames >= 260); Phone.keep(frame(at, 4.0), "47-$shape"); shot("48-saved"); find("saved-done").click()
        }
        find("editor-close").click(); find("take"); SystemClock.sleep(900); shot("49-takes")
        // Opened again it is as it was left. Then it is deleted.
        find("take").click(); find("save"); assertEquals(Layout.Shape.UPRIGHT, main { job.take.layout.shape }); assertTrue(main { job.take.layout.size > 0.45f })
        find("editor-more").click(); find("delete-this").click(); SystemClock.sleep(500); shot("50-delete"); find("delete").click(); until("deleted", 5) { main { library.takes.isEmpty() } }
    }

    @Test fun aLongVideoAsksForPro() {
        Phone.allow(); val clips = Phone.clips(); Stage.clips = clips
        val long = Take(seconds = 41.0, layout = Layout()); library.folder(long).mkdirs(); for (side in Side.entries) clips[side]!!.copyTo(library.file(long, side)); main { library.add(long) }
        Phone.start(); find("pro").click(); find("buy"); SystemClock.sleep(6000); shot("60-pro-without-store")
        main { Shop.of(Phone.context).plans = PLANS }; SystemClock.sleep(900); shot("61-pro"); find("plan-ONCE").click(); SystemClock.sleep(500); shot("62-once"); find("pro-close").click()
        find("takes").click(); find("take").click(); until("it can be saved", 30) { main { job.phase == TakeJob.Phase.Ready } }
        find("save").click(); find("save-first"); SystemClock.sleep(700); shot("63-limit"); find("save-first").click(); find("saved", 400_000); val at = main { job.saved!!.at }; say("first part: ${facts(at)}"); assertEquals(30.0, facts(at).seconds, 0.3); find("saved-done").click()
        // Each camera on its own comes with Pro, and what was asked for goes on by itself.
        find("editor-more").click(); find("apart").click(); find("buy"); main { library.own(true) }
        find("saved", 600_000); assertEquals(41.0, facts(main { job.saved!!.at }).seconds, 0.3); shot("64-all-of-it")
        say("saved: " + Phone.shell("ls /sdcard/Movies/Yaptwin").replace("\n", " | ")); assertTrue(Phone.shell("ls /sdcard/Movies/Yaptwin").contains("front")); main { library.own(false) }
    }

    /** Nobody is let down by a no: the sample still opens. */
    @Test fun withoutTheCamera() {
        Phone.context.startActivity(android.content.Intent(Phone.context, MainActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK))
        val no = Pattern.compile("(?i)don.t allow|deny")
        repeat(2) { device.wait(Until.findObject(By.text(no)), 10_000)?.let { b -> if (it == 0) shot("70-asked"); b.click(); SystemClock.sleep(1500) } }
        find("message"); SystemClock.sleep(600); shot("71-no-camera"); find("sample").click(); find("save"); SystemClock.sleep(1500); shot("72-sample")
        assertTrue(abs(main { job.take.seconds } - Library.SAMPLE_SECONDS) < 0.01)
    }

    companion object { val PLANS = listOf(Shop.Plan(Shop.Period.YEAR, "$24.99", 24_990_000, "USD", 7), Shop.Plan(Shop.Period.MONTH, "$4.99", 4_990_000, "USD", 0), Shop.Plan(Shop.Period.ONCE, "$39.99", 39_990_000, "USD", 0)) }
}
