package cc.yapcam.yaprewind

import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class Walk {
    private lateinit var device: UiDevice
    private lateinit var context: Context

    private class FakeShop(context: Context) : Shop(context) {
        init {
            plans = listOf(
                Plan(Period.YEAR, "$29.99", 29_990_000L, "USD", 7),
                Plan(Period.MONTH, "$5.99", 5_990_000L, "USD", 0),
                Plan(Period.ONCE, "$49.99", 49_990_000L, "USD", 0),
            )
        }
        override fun open() = Unit
        override fun owned(ask: Boolean) { if (ask) news = News.NOTHING_FOUND }
        override fun buy(activity: Activity, plan: Plan) { library.own(true); news = News.BOUGHT }
    }

    @Before
    fun setup() {
        val inst = InstrumentationRegistry.getInstrumentation()
        device = UiDevice.getInstance(inst)
        context = inst.targetContext
        Library.of(context).resetForTest()
        Shop.installForTest(FakeShop(context))
    }

    private fun launch() {
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)!!.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }
        context.startActivity(intent)
        device.wait(Until.hasObject(By.pkg(context.packageName).depth(0)), 10_000)
    }

    @Test
    fun sampleReverseBoomerangAndProPaywallWorkOnDevice() {
        launch()

        // 1. Open Pro paywall and verify plans
        val proBtn = device.wait(Until.findObject(By.res("pro-btn")), 8_000)
        assertNotNull("pro-btn should appear", proBtn)
        proBtn.click()
        assertNotNull("Yearly plan should appear", device.wait(Until.findObject(By.res("plan-YEAR")), 8_000))
        device.wait(Until.findObject(By.res("pro-close")), 5_000)?.click()

        // 2. Open sample video, pick Boomerang + 1.5x speed, and export reversed MP4 on device
        val sampleBtn = device.wait(Until.findObject(By.res("try-sample")), 8_000)
        assertNotNull("try-sample should appear", sampleBtn)
        sampleBtn.click()

        val boomerangBtn = device.wait(Until.findObject(By.res("dir-boomerang")), 20_000)
        assertNotNull("dir-boomerang should appear", boomerangBtn)
        boomerangBtn.click()

        var swiped = false
        var speedBtn = device.wait(Until.findObject(By.res("speed-1.5x")), 4_000)
        if (speedBtn == null) {
            val w = device.displayWidth
            val h = device.displayHeight
            device.swipe(w / 2, (h * 0.78).toInt(), w / 2, (h * 0.30).toInt(), 20)
            swiped = true
            speedBtn = device.wait(Until.findObject(By.res("speed-1.5x")), 8_000)
        }
        assertNotNull("speed-1.5x should appear", speedBtn)
        speedBtn.click()

        val reverseBtn = device.wait(Until.findObject(By.res("reverse-btn")), 15_000)
        assertNotNull("reverse-btn should appear", reverseBtn)
        reverseBtn.click()

        if (swiped) {
            val w = device.displayWidth
            val h = device.displayHeight
            device.swipe(w / 2, (h * 0.30).toInt(), w / 2, (h * 0.80).toInt(), 20)
        }
        val shareBtn = device.wait(Until.findObject(By.res("share-btn")), 60_000)
        assertNotNull("share-btn should appear after reversed MP4 export", shareBtn)
    }
}
