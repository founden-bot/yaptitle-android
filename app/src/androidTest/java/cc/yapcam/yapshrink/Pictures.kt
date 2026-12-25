package cc.yapcam.yapshrink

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
        val pkg = "cc.yapcam.yapshrink"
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
        assertNotNull(device.wait(Until.findObject(By.res("compress")), 20_000))
        Thread.sleep(1200)
        device.takeScreenshot(File(out, "hero.png"))

        device.wait(Until.findObject(By.res("preset-target")), 5_000)?.click()
        Thread.sleep(800)
        device.takeScreenshot(File(out, "target.png"))

        device.wait(Until.findObject(By.res("preset-sharp")), 5_000)?.click()
        Thread.sleep(800)
        device.takeScreenshot(File(out, "controls.png"))

        device.wait(Until.findObject(By.res("preset-tiny")), 5_000)?.click()
        device.wait(Until.findObject(By.res("compress")), 5_000)?.click()
        assertNotNull(device.wait(Until.findObject(By.res("save")), 90_000))
        Thread.sleep(1200)
        device.takeScreenshot(File(out, "result.png"))
    }
}
