package cc.yapcam.yapclear

import android.app.Activity
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** End-to-end walks through Yapclear on real Android emulators. */
@RunWith(AndroidJUnit4::class)
class Walk {
    private class PreviewShop : Shop(Phone.context) {
        override fun open() {
            plans = listOf(
                Plan(Period.YEAR, "$29.99", 29_990_000, "USD", 7),
                Plan(Period.MONTH, "$5.99", 5_990_000, "USD", 0),
                Plan(Period.ONCE, "$49.99", 49_990_000, "USD", 0),
            )
        }
        override fun owned(ask: Boolean) { if (ask) news = News.NOTHING_FOUND }
        override fun buy(activity: Activity, plan: Plan) { library.own(true); news = News.BOUGHT }
    }

    @Before fun cleanSlate() {
        Phone.main {
            Shop.installForTest(PreviewShop())
            Phone.library.resetForTest()
        }
    }

    @Test fun sampleFromStartToSavedAndReopened() {
        Phone.start()
        Phone.shot("01-home")
        Phone.find("sample").click()
        Phone.find("save", 90_000)
        Phone.shot("02-clean")

        // Compare Before/After
        Phone.find("after")
        assertFalse("After should be active by default", Phone.main { Phone.activity().job!!.before })
        Phone.find("before").click()
        Phone.until("before selected", 5) { Phone.main { Phone.activity().job!!.before } }
        Phone.shot("03-before")
        Phone.find("after").click()
        Phone.until("after selected", 5) { Phone.main { !Phone.activity().job!!.before } }

        // Save sample — must succeed and NOT consume weekly free save
        Phone.find("save").click()
        Phone.find("saved", 90_000)
        assertNotNull(Phone.find("sound-file", 5_000))
        assertFalse("sample must not count as free weekly save", Phone.main { Phone.library.weekUsed })
        Phone.shot("04-saved")
        Phone.find("saved-done").click()

        // Back to home and reopen project — must open instantly from cached voice/rest PCM
        Phone.find("back").click()
        Phone.find("project").click()
        Phone.find("after", 10_000)
    }

    @Test fun videoVariantsKeepPictureAndCleanSound() {
        Phone.start()
        for (name in listOf("turned.mp4", "wide.mp4", "late.mp4", "fast.mp4", "web.webm")) {
            val file = Phone.asset(name)
            val before = Phone.facts(Uri.fromFile(file))
            Phone.main { Phone.library.resetForTest(proOn = true) }
            val act = Phone.activity()
            Phone.main { act.begin(Uri.fromFile(file), name = name.substringBefore('.')) }
            Phone.find("save", 120_000)
            Phone.find("save").click()
            Phone.find("saved", 120_000)
            val saved = Phone.main { act.job?.saved }!!
            val out = Phone.facts(saved.shareUri)
            Phone.say("$name -> ${out.wide}x${out.high} rot=${out.turned} dur=${out.seconds} sound=${out.sound}")
            assertTrue("$name output must have video", out.video)
            assertTrue("$name output must have audio", out.sound)
            // On Android 10/13 MediaMetadataRetriever under-reports late.mp4's 3s silent intro, while our output keeps the true 17.2s duration.
            val expectedDuration = if (name == "late.mp4") 17.2 else before.seconds
            assertTrue("$name duration ${out.seconds} vs $expectedDuration", kotlin.math.abs(out.seconds - expectedDuration) < 1.5)
            Phone.find("saved-done").click()
            Phone.find("back").click()
        }
    }

    @Test fun recordingOnlySavesCleanAudioAndCountsFreeWeek() {
        val rec = Phone.asset("noisy-sea.flac")
        Phone.start()
        val act = Phone.activity()
        Phone.main { act.begin(Uri.fromFile(rec), name = "Interview") }
        Phone.find("save", 90_000)
        Phone.shot("05-recording")
        Phone.find("save").click()
        Phone.find("saved", 90_000)
        val saved = Phone.main { act.job?.saved }!!
        val facts = Phone.facts(saved.shareUri)
        assertTrue("recording output must have audio", facts.sound)
        assertFalse("recording output must not have video", facts.video)
        assertTrue("first own file must consume weekly free save", Phone.main { Phone.library.weekUsed })
        Phone.find("saved-done").click()
    }

    @Test fun limitOpensProPaywallAndBuyingContinuesSave() {
        Phone.main { Phone.library.resetForTest(usedWeek = true, proOn = false) }
        val clip = Phone.asset("plain.mp4")
        Phone.start()
        val act = Phone.activity()
        Phone.main { act.begin(Uri.fromFile(clip), name = "Clip") }
        Phone.find("save", 90_000)
        Phone.find("save").click()
        Phone.find("plan-YEAR", 15_000)
        Phone.find("plan-MONTH", 5_000)
        Phone.shell("input swipe 270 950 270 350 300")
        Phone.find("plan-ONCE", 5_000)
        Phone.shot("06-pro")
        Phone.find("pro-close").click()
        Phone.find("save", 5_000)
        // Now open again and buy
        Phone.find("save").click()
        Phone.find("buy", 10_000).click()
        Phone.find("saved", 90_000)
        assertTrue(Phone.main { Phone.library.pro })
    }
}
