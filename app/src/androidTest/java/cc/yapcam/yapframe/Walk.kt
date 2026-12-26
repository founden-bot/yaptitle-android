package cc.yapcam.yapframe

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
    fun sampleFrameExtractSharpestAndProPaywallWorkOnDevice() {
        launch()

        // 1. Open Pro paywall and verify plans
        val proBtn = device.wait(Until.findObject(By.res("pro-btn")), 8_000)
        assertNotNull("pro-btn should appear", proBtn)
        proBtn.click()
        assertNotNull("Yearly plan should appear", device.wait(Until.findObject(By.res("plan-YEAR")), 8_000))
        device.wait(Until.findObject(By.res("pro-close")), 5_000)?.click()

        // 2. Open sample video, scan sharpest frames, pick PNG, and extract photo on device
        val sampleBtn = device.wait(Until.findObject(By.res("try-sample")), 8_000)
        assertNotNull("try-sample should appear", sampleBtn)
        sampleBtn.click()

        val sharpBtn = device.wait(Until.findObject(By.res("find-sharpest")), 15_000)
        assertNotNull("find-sharpest should appear", sharpBtn)
        sharpBtn.click()
        assertNotNull("sharp-pick-0 should appear after local sharpness scan", device.wait(Until.findObject(By.res("sharp-pick-0")), 45_000))

        val pngBtn = device.wait(Until.findObject(By.res("format-png")), 8_000)
        assertNotNull("format-png should appear", pngBtn)
        pngBtn.click()

        val extractBtn = device.wait(Until.findObject(By.res("extract-btn")), 8_000)
        assertNotNull("extract-btn should appear", extractBtn)
        extractBtn.click()

        val shareBtn = device.wait(Until.findObject(By.res("share-btn")), 30_000)
        assertNotNull("share-btn should appear after frame extraction", shareBtn)
    }
}
