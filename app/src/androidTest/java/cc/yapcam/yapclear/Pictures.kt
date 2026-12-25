package cc.yapcam.yapclear

import android.net.Uri
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Captures the 5 localized app screens for Google Play screenshots. */
@RunWith(AndroidJUnit4::class)
class Pictures {
    @Test fun shoot() {
        val args = InstrumentationRegistry.getArguments()
        val lang = args.getString("lang") ?: "en-US"
        val recName = args.getString("rec") ?: "Interview"
        val out = Phone.context.getExternalFilesDir(null)!!
        MainActivity.holdFrame = true
        Phone.main { Phone.library.resetForTest(proOn = true) }

        fun snap(name: String) {
            SystemClock.sleep(800)
            Phone.shell("screencap -p ${File(out, "$lang-$name.png").path}")
        }

        // 1. hero (sample cleaned, After)
        Phone.start()
        Phone.find("sample").click()
        Phone.find("save", 90_000)
        Phone.main {
            Phone.activity().job?.let { j ->
                j.pause()
                j.go(4.5)
                j.selectBefore(false)
            }
        }
        SystemClock.sleep(1000)
        snap("hero")

        // 2. compare (Before selected)
        Phone.main { Phone.activity().job?.selectBefore(true) }
        snap("compare")

        // 3. amount (Noise removed 70%, After)
        Phone.main {
            Phone.activity().job?.let { j ->
                j.setMix(Mix(removed = 0.7, even = true))
                j.selectBefore(false)
            }
        }
        snap("amount")

        // 4. sound (audio recording waveform)
        Phone.find("back").click()
        val rec = Phone.asset("noisy-sea.flac")
        Phone.main { Phone.activity().begin(Uri.fromFile(rec), name = recName) }
        Phone.find("save", 90_000)
        Phone.main {
            Phone.activity().job?.let { j ->
                j.pause()
                j.go(6.0)
                j.selectBefore(false)
            }
        }
        snap("sound")

        // 5. home (projects grid)
        Phone.find("back").click()
        Phone.find("project", 10_000)
        snap("home")
        MainActivity.holdFrame = false
    }
}
