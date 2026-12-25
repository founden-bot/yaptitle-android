package cc.yapcam.yapaudio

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
    fun sampleExtractsM4aAndWavOnDevice() {
        launch()
        val sample = device.wait(Until.findObject(By.res("sample")), 15_000)
        assertNotNull("sample button missing", sample)
        sample.click()

        val waveform = device.wait(Until.findObject(By.res("waveform-card")), 20_000)
        assertNotNull("waveform card missing", waveform)

        val extractBtn = device.wait(Until.findObject(By.res("extract")), 15_000)
        assertNotNull("extract button missing", extractBtn)
        extractBtn.click()

        val done = device.wait(Until.findObject(By.res("saved-done")), 40_000)
        assertNotNull("saved confirmation dialog missing for M4A", done)
        done.click()

        // Switch to lossless WAV and extract again
        val wavBtn = device.wait(Until.findObject(By.res("fmt-wav")), 10_000)
        assertNotNull("WAV format button missing", wavBtn)
        wavBtn.click()

        val extractBtn2 = device.wait(Until.findObject(By.res("extract")), 10_000)
        assertNotNull("extract button missing for WAV", extractBtn2)
        extractBtn2.click()

        val done2 = device.wait(Until.findObject(By.res("saved-done")), 40_000)
        assertNotNull("saved confirmation dialog missing for WAV", done2)
        done2.click()
    }

    @Test
    fun proScreenOpensFromHome() {
        launch("show_pro" to true)
        val close = device.wait(Until.findObject(By.textContains("Yapaudio Pro")), 15_000)
        assertNotNull("pro paywall title missing", close)
    }
}
