package cc.yapcam.yaptitle

import android.app.job.JobScheduler
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.Until
import cc.yapcam.yaptitle.Phone.activity
import cc.yapcam.yaptitle.Phone.device
import cc.yapcam.yaptitle.Phone.find
import cc.yapcam.yaptitle.Phone.library
import cc.yapcam.yaptitle.Phone.main
import cc.yapcam.yaptitle.Phone.say
import cc.yapcam.yaptitle.Phone.shot
import cc.yapcam.yaptitle.Phone.until
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The app used the way a person uses it. */
@RunWith(AndroidJUnit4::class)
class Walk {
    @Before fun fresh() { Phone.shell("mkdir -p /sdcard/Download"); main { library.projects.forEach(library::delete); library.own(false) }; Phone.start() }

    /** The language page needs its files first where the connection costs by the megabyte: a test machine's does not. */
    private fun videoFrom(name: String): Uri = Save.publish(Phone.context, Phone.video(name).copyTo(java.io.File(Phone.context.cacheDir, "copy-$name"), overwrite = true), "Yaptitle walk $name")
    private fun openIn(video: Uri) = Phone.context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(video, "video/mp4").setClass(Phone.context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION))
    private val job get() = activity().job!!

    /** The bottom row is below the fold on shorter screens. A swipe can stop between the two rows. */
    private fun chooseAdjustment(label: Int) {
        val text = Phone.context.getString(label)
        repeat(4) { step ->
            val option = device.wait(Until.findObject(By.text(text)), 1_500)
            if (option != null && !option.visibleBounds.isEmpty) {
                option.click()
                return
            }
            if (step < 3) {
                val bar = find("tab-ADJUST").visibleBounds
                device.swipe(bar.centerX(), bar.top - 40, bar.centerX(), bar.top - device.displayHeight / 5, 24)
            }
        }
        shot("adjust-missing")
        error("Cannot reach adjustment: $text")
    }

    @Test fun theSampleIsCaptionedChangedAndSaved() {
        SystemClock.sleep(1200); shot("1-home")
        val began = SystemClock.elapsedRealtime()
        find("sample").click(); find("save")
        say("sample open after ${SystemClock.elapsedRealtime() - began} ms")
        until("it plays", 20) { main { job.playing && job.time > 1.0 } }
        shot("2-editor")
        find("video").click(); until("it pauses", 5) { main { !job.playing } }
        SystemClock.sleep(400); shot("3-paused")
        find("look-hype").click(); SystemClock.sleep(500)
        assertEquals("hype", main { job.style.look }); shot("4-look")
        find("tab-ADJUST").click(); find("size"); SystemClock.sleep(400); shot("5-adjust")
        chooseAdjustment(R.string.one_word); until("one word at a time", 5) { main { job.lines.all { it.words.size == 1 } } }
        chooseAdjustment(R.string.top); until("the captions stand at the top", 5) { main { job.style.height > 0.8 } }
        SystemClock.sleep(400); shot("6-one-word-top")
        chooseAdjustment(R.string.a_line)
        // Dragged down again by hand.
        find("video").visibleBounds.let { device.swipe(it.centerX(), it.top + it.height() / 5, it.centerX(), it.top + it.height() * 7 / 10, 30) }
        until("dragged down", 5) { main { job.style.height < 0.6 } }
        find("tab-TEXT").click(); find("lines"); SystemClock.sleep(500); shot("7-text")
        val first = main { job.lines.first().id }
        find("line-$first").click(); SystemClock.sleep(1800); shot("8-typing")
        find("line-$first").text = "Hello from the woods"
        until("the correction shows", 5) { main { job.lines.first().text == "Hello from the woods" } }
        device.pressBack(); SystemClock.sleep(700)
        if (device.findObject(By.res("tab-TEXT")) == null) device.pressBack()
        SystemClock.sleep(600); shot("9-corrected")
        val saving = SystemClock.elapsedRealtime()
        find("save").click(); SystemClock.sleep(900); shot("10-saving")
        find("saved", 180_000); SystemClock.sleep(600); shot("11-saved")
        say("sample saved in ${SystemClock.elapsedRealtime() - saving} ms")
        val saved = main { job.saved!! }
        Phone.keep(Phone.frame(saved.video, 0.9), "12-in-the-video")
        assertTrue(saved.subtitles.readText().contains("Hello from the woods"))
        assertTrue("the sample is never counted", main { !library.weekUsed })
        find("share").click(); SystemClock.sleep(2500); shot("13-share"); device.pressBack(); find("subtitles").click(); SystemClock.sleep(2500); shot("14-subtitles"); device.pressBack()
        find("saved-done").click(); SystemClock.sleep(500)
        find("back").click(); find("project"); SystemClock.sleep(600); shot("15-home-with-one")
        // Opened again, everything is as it was left, also after the app was closed.
        main { library.flush() }
        find("project").click(); find("save"); assertEquals("Hello from the woods", main { job.lines.first().text })
    }

    @Test fun ownVideosAreHeardAndTheSecondOfAWeekAsksForPro() {
        openIn(videoFrom("wide.mp4"))
        find("begin"); SystemClock.sleep(500); shot("20-language")
        find("language-en").click(); find("begin").click()
        SystemClock.sleep(1500); shot("21-hearing")
        val began = SystemClock.elapsedRealtime()
        find("save", 240_000); say("own video ready after ${SystemClock.elapsedRealtime() - began} ms: ${main { job.lines.joinToString(" / ") { it.text } }}")
        SystemClock.sleep(1500); shot("22-own")
        assertTrue(main { job.lines.joinToString(" ") { it.text } }.contains("woods"))
        // On its side: the tools beside the video.
        device.setOrientationLeft(); SystemClock.sleep(2500); shot("23-sideways")
        find("tab-TEXT").click(); SystemClock.sleep(900); shot("24-sideways-text")
        device.setOrientationNatural(); SystemClock.sleep(2000)
        find("save").click(); find("saved", 240_000); SystemClock.sleep(600); shot("25-first-of-the-week")
        assertTrue("the first is counted", main { library.weekUsed })
        find("saved-done").click()
        // The same one again is not a second.
        SystemClock.sleep(1500); device.pressBack(); if (device.wait(Until.hasObject(By.res("save")), 3000) != true) find("project").click()
        main { job.set(job.style.take(Look.named("paper"))) }
        find("save").click(); find("saved", 240_000); find("saved-done").click(); SystemClock.sleep(800)
        openIn(videoFrom("turned.mp4"))
        find("begin").click(); find("save", 240_000).click()
        find("buy"); SystemClock.sleep(1500); shot("26-limit")
        find("pro-close").click(); find("save")
        // With Pro there is no limit, and the save that was asked for goes on by itself.
        find("save").click(); find("buy"); main { library.own(true) }
        find("saved", 240_000); assertTrue(main { job.project.saved })
        main { library.own(false) }
    }

    @Test fun plansShowWhatTheyCost() {
        val scheduler = checkNotNull(Phone.context.getSystemService(JobScheduler::class.java))
        repeat(2) { assertTrue(PlayRecovery.arm(Phone.context)) }
        val recovery = scheduler.allPendingJobs.single { it.service.className == PlayRecovery::class.java.name }
        try {
            assertTrue(recovery.isPersisted && recovery.requiredNetwork != null)
            assertEquals(setOf("until"), recovery.extras.keySet())
        } finally {
            scheduler.cancel(recovery.id)
        }
        find("home-pro").click(); find("buy"); SystemClock.sleep(6000); shot("30-pro-without-store")
        val plans = listOf(Shop.Plan(Shop.Period.YEAR, "$29.99", 29_990_000, "USD", 7), Shop.Plan(Shop.Period.MONTH, "$6.99", 6_990_000, "USD", 0), Shop.Plan(Shop.Period.ONCE, "$59.99", 59_990_000, "USD", 0))
        main { Shop.of(Phone.context).plans = plans }
        SystemClock.sleep(900); shot("31-pro")
        find("plan-ONCE").click(); SystemClock.sleep(500); assertTrue(find("buy").findObject(By.textContains("59.99")) != null || find("buy").text?.contains("59.99") == true); shot("32-pro-once")
        device.setOrientationLeft(); SystemClock.sleep(2500); shot("33-pro-sideways"); device.setOrientationNatural(); SystemClock.sleep(1500)
        find("pro-close").click(); find("more").click(); SystemClock.sleep(800); shot("34-menu"); device.pressBack()
    }

    @Test fun whatCannotBeCaptionedIsSaid() {
        openIn(videoFrom("mute.mp4")); find("begin").click(); find("choose"); SystemClock.sleep(600); shot("40-no-sound")
        openIn(videoFrom("quiet.mp4")); find("begin").click(); find("failed", 240_000); SystemClock.sleep(500); shot("41-no-words")
        find("back").click(); find("project-delete").click(); find("delete").click(); until("deleted", 5) { main { library.projects.isEmpty() } }
        assertTrue("nothing stays behind", java.io.File(Phone.context.filesDir, "projects").list()!!.isEmpty())
    }
}
