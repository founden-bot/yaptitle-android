package cc.yapcam.yaptitle

import android.net.Uri
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.json.JSONArray
import kotlin.math.abs

/** Hearing videos and writing captions into them, on a phone, with videos of every kind a person has. */
@RunWith(AndroidJUnit4::class)
class EngineTest {
    private val context = Phone.context
    private val shipped get() = Library.words(JSONArray(context.assets.open("sample.json").use { it.readBytes().decodeToString() }))

    private fun hear(name: String, files: java.io.File): List<Word> {
        val began = SystemClock.elapsedRealtime()
        val words = Ear.hear(files, Phone.video(name), "en") { _, _ -> true }
        Phone.say("$name heard in ${SystemClock.elapsedRealtime() - began} ms: ${Captions.join(words)}")
        return words
    }

    @Test fun hearsTheSampleAsShipped() {
        val files = Phone.files("en")
        val words = hear("plain.mp4", files)
        // The smallest difference in how a phone unpacks the sound tips one word ("wish" or "wished"): one may differ, none may be missing.
        assertEquals(Captions.join(words), shipped.size, words.size)
        assertTrue(Captions.join(words), words.zip(shipped).count { (a, b) -> a.text != b.text } <= 1)
        words.zip(shipped).forEach { (a, b) -> assertTrue("$a is not $b", abs(a.start - b.start) < 0.15 && abs(a.end - b.end) < 0.3) }
        // The same speech in another container, another kind of sound, or stereo, and with a pause before it.
        for (name in listOf("web.webm", "wide.mp4", "late.mp4")) {
            val other = hear(name, files)
            val same = other.map { it.text.lowercase().filter(Char::isLetter) }.toSet().intersect(shipped.map { it.text.lowercase().filter(Char::isLetter) }.toSet()).size
            assertTrue("$name: ${Captions.join(other)}", same >= 20)
            if (name == "late.mp4") assertTrue("sound that begins later keeps its place: ${other[0]}", abs(other[0].start - shipped[0].start - 3.0) < 0.3)
        }
        assertEquals(Ear.Trouble.NO_WORDS, runCatching { hear("quiet.mp4", files) }.exceptionOrNull().let { (it as Ear.Failed).why })
        assertTrue("ended when asked", Ear.hear(files, Phone.video("plain.mp4"), "en") { _, _ -> false }.isEmpty())
    }

    /** Every kind of video keeps its shape, length and sound, and carries the caption where the app shows it. */
    @Test fun writesCaptionsIntoEveryKindOfVideo() {
        for (name in listOf("plain.mp4", "turned.mp4", "wide.mp4", "web.webm", "fast.mp4", "large.mp4")) {
            val video = Phone.video(name)
            val source = Uri.fromFile(video)
            val was = Phone.facts(source)
            val turned = was.turned % 180 != 0
            val wide = if (turned) was.high else was.wide; val high = if (turned) was.wide else was.high
            val look = Look.all[(name.length * 3) % Look.all.size]
            val style = Style(size = 1.2, height = 0.4).take(look)
            val lines = Captions.lines(shipped, style.room(wide, high))
            val artist = Artist(CaptionJob.faces(context)).apply { show(lines, style, "en") }
            val began = SystemClock.elapsedRealtime()
            val to = java.io.File(context.cacheDir, "out-$name.mp4")
            var told = 0.0
            runBlocking { Save.write(context, video, artist, wide, high, to) { told = it } }
            val at = Save.publish(context, to, "Yaptitle test $name.mp4")
            val now = Phone.facts(at)
            Phone.say("$name ${was.wide}x${was.high} turned ${was.turned}, ${was.bitrate / 1000} kbit/s: ${now.wide}x${now.high} turned ${now.turned}, ${now.bitrate / 1000} kbit/s in ${SystemClock.elapsedRealtime() - began} ms, told $told")
            assertEquals("length of $name", was.seconds, now.seconds, 0.35)
            assertTrue("sound of $name", now.sound)
            val nowWide = if (now.turned % 180 != 0) now.high else now.wide; val nowHigh = if (now.turned % 180 != 0) now.wide else now.high
            assertEquals("shape of $name", wide.toDouble() / high, nowWide.toDouble() / nowHigh, 0.03)
            // While the last word of the second caption is said: soon after its start, before the next caption takes over.
            val time = lines[1].run { words.last().start + minOf(0.12, (end - words.last().start) / 2) }
            // The web video shows the same footage as the plain one, whose frame is read more truly.
            if (name == "web.webm") Phone.keep(Phone.frame(source, time), "before-web")
            val before = Phone.frame(if (name == "web.webm") Uri.fromFile(Phone.video("plain.mp4")) else source, time); val after = Phone.frame(at, time)
            Phone.keep(after, "saved-${name.substringBefore('.')}-${look.id}")
            // The caption's place differs from the original; the corner far from it does not.
            val there = difference(before, after, 0.3f, 0.52f, 0.7f, 0.68f); val elsewhere = difference(before, after, 0.1f, 0.05f, 0.9f, 0.2f)
            Phone.say("$name differs by $there where its caption is, by $elsewhere elsewhere")
            assertTrue("$name shows no caption: $there against $elsewhere", there > elsewhere + 4)
            assertTrue("$name changed where no caption is: $elsewhere", elsewhere < 12)
            context.contentResolver.delete(at, null, null)
        }
    }

    private fun difference(a: android.graphics.Bitmap, b: android.graphics.Bitmap, left: Float, top: Float, right: Float, bottom: Float): Double {
        var sum = 0L; var count = 0
        for (y in 0 until 40) for (x in 0 until 40) {
            val fx = left + (right - left) * x / 40; val fy = top + (bottom - top) * y / 40
            val p = a.getPixel((fx * a.width).toInt(), (fy * a.height).toInt()); val q = b.getPixel((fx * b.width).toInt(), (fy * b.height).toInt())
            sum += abs(android.graphics.Color.red(p) - android.graphics.Color.red(q)) + abs(android.graphics.Color.green(p) - android.graphics.Color.green(q)) + abs(android.graphics.Color.blue(p) - android.graphics.Color.blue(q)); count += 3
        }
        return sum.toDouble() / count
    }

    /** Writing without spaces is cut between words, which only Android's own word table knows. */
    @Test fun chineseAndKoreanAreCutBetweenWords() {
        fun dense(text: String) = Captions.lines(Captions.words(listOf(Captions.Heard(text, 0.0, text.length * 0.15))), Captions.Room(26)).map { it.text }
        val chinese = "今天我想分享三个让我的视频变得更好的小改变：更柔和的光线、稳定的画面。"
        assertEquals(chinese, dense(chinese).joinToString(""))
        assertTrue("${dense(chinese)}", dense(chinese).size > 1 && dense(chinese).none { l -> listOf("得", "的", "频", "变：").any { l.startsWith(it) } })
        val korean = "오늘은 제 영상이 더 좋아진 세 가지 작은 변화를 소개합니다."
        assertEquals(korean, dense(korean).joinToString(" "))
    }

    /** Every look in every script, drawn as on a video: looked at by eye. */
    @Test fun drawsEveryLook() {
        val texts = listOf("Your words, on your video" to "en", "كلماتك على الفيديو" to "ar", "המילים שלך על הסרטון" to "he", "你的话，写在视频上" to "zh-Hans", "영상 위에 당신의 말" to "ko", "Ваши слова на видео" to "ru", "Từng lời của bạn trên video" to "vi")
        val sheet = android.graphics.Bitmap.createBitmap(texts.size * 420, Look.all.size * 210, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(sheet).apply { drawColor(0xFF6B7280.toInt()) }
        val artist = Artist(CaptionJob.faces(context))
        for ((row, look) in Look.all.withIndex()) for ((column, text) in texts.withIndex()) {
            val words = Captions.pieces(text.first).mapIndexed { i, p -> Word(p.text, i.toDouble(), i + 1.0, p.spaced) }
            val picture = artist.draw(Line(0, words, 0.0, words.size.toDouble()), 1, Style().take(look), 760f * look.scale.toFloat() * 0.72f, 380f, java.util.Locale.forLanguageTag(text.second))!!
            assertTrue("${look.id} ${text.second}", picture.width > 40 && picture.height > 20)
            val share = minOf(1f, 410f / picture.width, 205f / picture.height)
            canvas.drawBitmap(picture, null, android.graphics.RectF(0f, 0f, picture.width * share, picture.height * share).apply { offset(column * 420 + 210 - width() / 2, row * 210 + 105 - height() / 2) }, android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
        }
        Phone.keep(sheet, "looks")
    }
}
