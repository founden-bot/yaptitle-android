package cc.yapcam.yapblur

import android.content.Intent
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Captures the 5 localized Android screens for Google Play screenshots. */
@RunWith(AndroidJUnit4::class)
class Pictures {
    @Test fun shoot() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val device = UiDevice.getInstance(inst)
        val lang = InstrumentationRegistry.getArguments().getString("lang") ?: "en-US"
        val ctx = inst.targetContext
        val out = ctx.getExternalFilesDir(null)!!
        Library.of(ctx).resetForTest(proOn = true)

        fun snap(name: String) {
            SystemClock.sleep(900)
            device.executeShellCommand("screencap -p ${File(out, "$lang-$name.png").path}")
        }

        val intent = ctx.packageManager.getLaunchIntentForPackage("cc.yapcam.yapblur")!!.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }
        ctx.startActivity(intent)
        device.wait(Until.findObject(By.res("sample")), 20_000)!!.click()
        device.wait(Until.findObject(By.res("save")), 90_000)!!
        device.wait(Until.findObject(By.res("play")), 5_000)?.click()

        // 1. hero: face 2 kept clear, face 1 blurred
        device.wait(Until.findObject(By.res("face-2")), 5_000)?.click()
        snap("hero")

        // 2. choose: toggle face 1 clear, face 2 blurred
        device.wait(Until.findObject(By.res("face-1")), 5_000)?.click()
        device.wait(Until.findObject(By.res("face-2")), 5_000)?.click()
        snap("choose")

        // 3. style: both blurred in Mosaic
        device.wait(Until.findObject(By.res("face-1")), 5_000)?.click()
        device.wait(Until.findObject(By.res("style-pixelate")), 5_000)?.click()
        snap("style")

        // 4. area: custom blur box added
        device.wait(Until.findObject(By.res("style-gaussian")), 5_000)?.click()
        device.wait(Until.findObject(By.res("face-1")), 5_000)?.click()
        device.wait(Until.findObject(By.res("add-area")), 5_000)?.click()
        snap("area")

        // 5. home: back to project gallery
        device.wait(Until.findObject(By.res("back")), 5_000)?.click()
        device.wait(Until.findObject(By.res("project")), 10_000)
        snap("home")
    }
}
