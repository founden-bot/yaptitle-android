package cc.yapcam.yapsteady

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class Pictures {
    @Test
    fun shoot() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val device = UiDevice.getInstance(inst)
        val args = InstrumentationRegistry.getArguments()
        val lang = args.getString("lang") ?: "en-US"
        val pkg = "cc.yapcam.yapsteady"
        val out = File(inst.targetContext.getExternalFilesDir(null), lang).apply { mkdirs() }

        Library.of(inst.targetContext).resetForTest()
        val intent = inst.targetContext.packageManager.getLaunchIntentForPackage(pkg)!!.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }
        inst.targetContext.startActivity(intent)
        device.wait(Until.hasObject(By.pkg(pkg)), 15_000)
        Thread.sleep(1500)
        device.takeScreenshot(File(out, "home.png"))

        val sample = device.wait(Until.findObject(By.res("sample")), 15_000)
        assertNotNull(sample)
        sample.click()
        assertNotNull(device.wait(Until.findObject(By.res("shake-badge")), 90_000))
        Thread.sleep(1800)
        device.takeScreenshot(File(out, "hero.png"))

        device.wait(Until.findObject(By.res("split-compare")), 5_000)?.click()
        Thread.sleep(1200)
        device.takeScreenshot(File(out, "compare.png"))

        device.wait(Until.findObject(By.res("split-compare")), 5_000)?.click()
        device.wait(Until.findObject(By.res("lock-frame")), 5_000)?.click()
        Thread.sleep(1200)
        device.takeScreenshot(File(out, "cinema.png"))

        device.wait(Until.findObject(By.res("preset-light")), 5_000)?.click()
        Thread.sleep(1200)
        device.takeScreenshot(File(out, "controls.png"))
    }
}
