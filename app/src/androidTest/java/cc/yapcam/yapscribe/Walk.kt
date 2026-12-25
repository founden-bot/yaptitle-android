package cc.yapcam.yapscribe

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class Walk {
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun launch(vararg extras: Pair<String, Boolean>) {
        val intent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            putExtra("fresh", true)
            for ((k, v) in extras) putExtra(k, v)
        }
        context.startActivity(intent)
        device.wait(Until.hasObject(By.pkg(context.packageName).depth(0)), 15_000)
    }

    @Test
    fun sampleTranscribesAndExportsOnDevice() {
        launch()
        val sample = device.wait(Until.findObject(By.res("sample")), 15_000)
        assertNotNull("sample button missing", sample)
        sample.click()

        // Waits for English model download + real sherpa-onnx on-device transcription
        val exportBtn = device.wait(Until.findObject(By.res("export")), 180_000)
        assertNotNull("export button missing after transcription", exportBtn)

        // Open search and verify transcript list exists
        val list = device.wait(Until.findObject(By.res("transcript-list")), 5_000)
        assertNotNull("transcript list missing", list)

        // Export Plain Text (.txt)
        exportBtn.click()
        val plain = device.wait(Until.findObject(By.res("export-plain_text")), 10_000)
        assertNotNull("plain text export option missing", plain)
        plain.click()

        val done = device.wait(Until.findObject(By.res("saved-done")), 20_000)
        assertNotNull("saved confirmation dialog missing", done)
        done.click()
    }

    @Test
    fun proScreenOpensFromHome() {
        launch("show_pro" to true)
        val close = device.wait(Until.findObject(By.textContains("Yapscribe Pro")), 15_000)
        assertNotNull("pro paywall title missing", close)
    }
}
