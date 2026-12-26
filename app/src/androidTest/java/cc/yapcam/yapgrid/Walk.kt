package cc.yapcam.yapgrid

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
    fun sampleCollageQuadSquareAndProPaywallWorkOnDevice() {
        launch()

        // 1. Open Pro paywall and verify plans
        val proBtn = device.wait(Until.findObject(By.res("pro-btn")), 8_000)
        assertNotNull("pro-btn should appear", proBtn)
        proBtn.click()
        assertNotNull("Yearly plan should appear", device.wait(Until.findObject(By.res("plan-YEAR")), 8_000))
        device.wait(Until.findObject(By.res("pro-close")), 5_000)?.click()

        // 2. Open sample collage, pick 2x2 grid + 1:1 square, and export MP4 on device
        val sampleBtn = device.wait(Until.findObject(By.res("try-sample")), 8_000)
        assertNotNull("try-sample should appear", sampleBtn)
        sampleBtn.click()

        val quadBtn = device.wait(Until.findObject(By.res("layout-quad")), 20_000)
        assertNotNull("layout-quad should appear", quadBtn)
        quadBtn.click()

        val squareBtn = device.wait(Until.findObject(By.res("aspect-square")), 8_000)
        assertNotNull("aspect-square should appear", squareBtn)
        squareBtn.click()

        val exportBtn = device.wait(Until.findObject(By.res("export-btn")), 15_000)
        assertNotNull("export-btn should appear", exportBtn)
        exportBtn.click()

        val shareBtn = device.wait(Until.findObject(By.res("share-btn")), 90_000)
        assertNotNull("share-btn should appear after collage MP4 export", shareBtn)
    }
}
