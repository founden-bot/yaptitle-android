package cc.yapcam.yaptitle

import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cc.yapcam.yaptitle.Phone.activity
import cc.yapcam.yaptitle.Phone.find
import cc.yapcam.yaptitle.Phone.library
import cc.yapcam.yaptitle.Phone.main
import cc.yapcam.yaptitle.Phone.until
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** The five screens for the store pictures in one language of Google Play: -e lang de-DE. store/pictures.mjs puts the line above each. */
@RunWith(AndroidJUnit4::class)
class Pictures {
    private val lang = InstrumentationRegistry.getArguments().getString("lang", "en-US")

    @Test fun all() {
        val said = JSONObject(Phone.test.context.assets.open("words.json").use { it.readBytes().decodeToString() }).getString(lang)
        val spoken = mapOf("iw-IL" to "he", "zh-CN" to "zh-Hans", "zh-TW" to "zh-Hant", "zh-HK" to "zh-Hant")[lang] ?: lang.substringBefore('-')
        var at = 0.0
        val timed = Captions.pieces(said).map { p -> val long = 0.12 + (if (Captions.dense(p.text)) 0.13 else 0.045) * p.text.count { it.isLetterOrDigit() }; Word(p.text, at, at + long, p.spaced).also { at += long + if (p.text.last() in ".,،。，") 0.2 else 0.03 } }
        // The presenter blinks now and then: the pictured word is said where her eyes stay open for a while (2.6 to 3.4 s).
        val later = 2.65 - timed[2].start
        val words = timed.map { it.copy(start = it.start + later, end = it.end + later) }
        main { library.projects.forEach(library::delete) }
        val video = Uri.fromFile(Phone.video("presenter.mp4"))
        val project = runBlocking { library.add(video, spoken, sample = false, made = words) }
        Phone.start(); SystemClock.sleep(1500)

        fun show(style: Style) { main { activity().job!!.set(style) }; SystemClock.sleep(500) }
        /** Pictured while it plays, with the second or third word lit. */
        fun playing(name: String, onlyVideo: Boolean = false) {
            main { activity().job!!.run { pause(); go(0.0) } }; SystemClock.sleep(500)
            find("play").click(); until("it plays", 20) { main { activity().job!!.run { playing && time > words[2].start } } }
            val screen = shot()
            save(if (onlyVideo) find("video").visibleBounds.let { Bitmap.createBitmap(screen, it.left, it.top, it.width(), it.height()) } else screen, name)
            main { activity().job!!.pause() }
        }
        find("project").click(); find("save"); SystemClock.sleep(1500)
        show(Style(size = 1.35, height = 0.2, fill = Look.Fill.LINE).copy(look = "hype")); playing("hero", onlyVideo = true)
        show(Style(height = 0.24).take(Look.named("marker"))); playing("looks")
        show(Style(height = 0.24).take(Look.named("sunny"))); find("tab-ADJUST").click(); SystemClock.sleep(600); playing("adjust")
        show(Style(height = 0.24).take(Look.named("spotlight"))); find("tab-TEXT").click(); find("lines"); SystemClock.sleep(800); main { activity().job!!.reveal(activity().job!!.lines[0]) }; SystemClock.sleep(700)
        save(shot(), "words")
        main { activity().go(MainActivity.Page.Home); library.delete(project) }; SystemClock.sleep(1700)
        save(shot(), "home")
    }

    private fun shot(): Bitmap = Phone.test.uiAutomation.takeScreenshot().copy(Bitmap.Config.ARGB_8888, false)
    private fun save(picture: Bitmap, name: String) = File(Phone.context.getExternalFilesDir(null), "$lang-$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
}
