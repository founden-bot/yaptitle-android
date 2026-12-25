package cc.yapcam.yapmask

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Captures 5 clean Android screens (hero, color, green, cutout, home) for Google Play framing. */
@RunWith(AndroidJUnit4::class)
class Pictures {
    private val pkg = "cc.yapcam.yapmask"

    @Test
    fun shoot() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val device = UiDevice.getInstance(inst)
        val ctx = inst.targetContext
        Library.of(ctx).resetForTest()
        val out = File("/sdcard/Pictures/YapmaskShots").apply { mkdirs() }

        val intent = ctx.packageManager.getLaunchIntentForPackage(pkg)!!.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }
        ctx.startActivity(intent)
        assertTrue(device.wait(Until.hasObject(By.pkg(pkg)), 15_000))
        Thread.sleep(1500)
        device.takeScreenshot(File(out, "home.png"))

        val sample = device.wait(Until.findObject(By.res("sample")), 15_000)
        assertNotNull(sample)
        sample.click()
        assertNotNull(device.wait(Until.findObject(By.res("save")), 90_000))
        Thread.sleep(1500)
        device.takeScreenshot(File(out, "hero.png"))

        device.wait(Until.findObject(By.res("mode-color")), 5_000)?.click()
        device.wait(Until.findObject(By.res("backdrop-studioNavy")), 5_000)?.click()
        Thread.sleep(1200)
        device.takeScreenshot(File(out, "color.png"))

        device.wait(Until.findObject(By.res("backdrop-chromaGreen")), 5_000)?.click()
        Thread.sleep(1200)
        device.takeScreenshot(File(out, "green.png"))

        device.wait(Until.findObject(By.res("mode-transparent")), 5_000)?.click()
        Thread.sleep(1200)
        device.takeScreenshot(File(out, "cutout.png"))
    }
}
