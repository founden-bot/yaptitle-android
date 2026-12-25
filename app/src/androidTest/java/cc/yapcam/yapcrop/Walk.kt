package cc.yapcam.yapcrop

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class Walk {
    private lateinit var device: UiDevice
    private val pkg = "cc.yapcam.yapcrop"

    @Before
    fun start() {
        val inst = InstrumentationRegistry.getInstrumentation()
        device = UiDevice.getInstance(inst)
        Library.of(inst.targetContext).resetForTest()
    }

    private fun launch() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val intent = ctx.packageManager.getLaunchIntentForPackage(pkg)!!.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }
        ctx.startActivity(intent)
        assertTrue(device.wait(Until.hasObject(By.pkg(pkg)), 15_000))
    }

    @Test
    fun sampleCropsRotatesAndSaves() {
        launch()
        val sample = device.wait(Until.findObject(By.res("sample")), 15_000)
        assertNotNull("sample button missing", sample)
        sample.click()

        val export = device.wait(Until.findObject(By.res("export")), 20_000)
        assertNotNull("export button missing", export)

        device.wait(Until.findObject(By.res("aspect-square1x1")), 5_000)?.click()
        device.wait(Until.findObject(By.res("rotate")), 5_000)?.click()
        device.wait(Until.findObject(By.res("flip-h")), 5_000)?.click()

        device.wait(Until.findObject(By.res("export")), 5_000)!!.click()
        val save = device.wait(Until.findObject(By.res("save")), 90_000)
        assertNotNull("crop export did not finish", save)

        device.wait(Until.findObject(By.res("compare")), 5_000)?.click()
        device.wait(Until.findObject(By.res("compare")), 5_000)?.click()

        device.wait(Until.findObject(By.res("save")), 5_000)!!.click()
        val saved = device.wait(Until.findObject(By.res("saved")), 30_000)
        assertNotNull("gallery save did not finish", saved)
        device.wait(Until.findObject(By.res("saved-done")), 5_000)?.click()
    }
}
