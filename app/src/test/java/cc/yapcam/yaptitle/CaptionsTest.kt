package cc.yapcam.yaptitle

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rules of the iPhone app's captions (apps/app/ios/Tests/CaptionChecks.swift), checked with the same sentences. What needs Android's own word table is in DenseTest. */
class CaptionsTest {
    /** Words said one after another, [pace] seconds each, as recognition runs. */
    private fun said(text: String, from: Double = 0.0, pace: Double = 0.4) = text.split(" ").mapIndexed { i, w -> Captions.Heard((if (i == 0) "" else " ") + w, from + i * pace, from + i * pace + pace * 0.8) }
    private fun marked(text: String) = Captions.pieces(text).map { it.text.replace('\u00A0', '_') }
    private fun lines(text: String, letters: Int = 26) = Captions.lines(Captions.words(said(text)), Captions.Room(letters))
    private fun broken(text: String, letters: Int = 26) = lines(text, letters).map { it.text }
    private val talk = "Hi, I'm Yuki from Kaizenly. Today we launch our new app, and it's free for everyone."

    @Test fun marksGoWithTheWordTheyTouch() {
        assertEquals(listOf("She", "said,", "“go", "now!”"), marked("She said, “go now!”"))
        assertEquals(listOf("Big", "news", "today"), marked("**Big** news • today"))
        assertEquals(listOf("Prêt_?", "C'est", "parti_!"), marked("Prêt ? C'est parti !"))
        assertEquals(listOf("Il", "dit_:", "«_oui,", "enfin_»", "et", "part"), marked("Il dit : « oui, enfin » et part"))
        assertEquals(listOf("Es", "kostet", "20_€", "im", "Monat,", "5_%", "weniger"), marked("Es kostet 20 € im Monat, 5 % weniger"))
        assertEquals(listOf("Tom_&", "Co"), marked("Tom & Co"))
        assertEquals(listOf("First", "second", "third", "fourth", "fifth", "(_sixth_)"), marked("First - second\n- third\n> fourth 👋 fifth\n( sixth )"))
        assertEquals(listOf("3.", "5", "million,", "$20"), marked("3.5 million, $20"))
        assertEquals("it costs 3.5 million", Captions.join(Captions.words(said("it costs 3.5 million"))))
        assertTrue(Captions.pieces("").isEmpty() && Captions.pieces("…").isEmpty())
    }

    @Test fun everyWordKeepsItsTime() {
        val words = Captions.words(said("hi i'm you key from kaisen lee today we launch"))
        words.zipWithNext { a, b -> assertTrue("$a $b", a.start <= b.start && a.end <= b.end + 0.001) }
        assertEquals(0.0, words.first().start, 0.0)
        assertEquals(9 * 0.4 + 0.32, words.last().end, 0.01)
        val one = Captions.words(listOf(Captions.Heard("one two three", 1.0, 2.3)))
        assertTrue(one.size == 3 && one[0].start == 1.0 && one[2].end == 2.3 && one[1].start > one[0].start)
        // Recognition gives a word in pieces, each with a time of its own.
        val pieces = Captions.words(listOf(Captions.Heard(" w", 0.5, 0.6), Captions.Heard("ent", 0.6, 0.9), Captions.Heard(" home", 1.0, 1.3), Captions.Heard(".", 1.4, 1.5)))
        assertEquals(listOf("went", "home."), pieces.map { it.text }); assertEquals(0.5, pieces[0].start, 0.001); assertEquals(1.0, pieces[1].start, 0.001)
    }

    @Test fun recognitionIsReadAsItIsGiven() {
        val words = Ear.words(listOf(" I", " w", "ent", " to", " the", " w", "o", "o", "d", "s", ",", " because"), listOf(0.48, 0.72, 0.76, 0.96, 1.08, 1.2, 1.28, 1.36, 1.4, 1.48, 1.5, 3.0), "en")
        assertEquals(listOf("I", "went", "to", "the", "woods,", "because"), words.map { it.text })
        assertEquals(0.33, words[0].start, 0.001); assertTrue("a word before a pause ends with its sound: ${words[4]}", words[4].end < 2.1)
        assertEquals(listOf("selamat", "pagi"), Ear.words(listOf(" SELAMAT", " PAGI", "<noise>"), listOf(0.5, 1.0, 1.4), "id").map { it.text })
        assertEquals(listOf("NASA", "is"), Ear.words(listOf(" NASA", " is"), listOf(0.5, 1.0), "en").map { it.text })
    }

    @Test fun arabicAndHindiStayWhole() {
        assertEquals(listOf("مرحبا،", "اليوم", "نطلق", "تطبيقنا", "الجديد."), marked("مرحبا، اليوم نطلق تطبيقنا الجديد."))
        assertEquals(listOf("नमस्ते,", "आज", "हम", "नया", "ऐप", "दिखाएंगे।"), marked("नमस्ते, आज हम नया ऐप दिखाएंगे।"))
    }

    @Test fun linesAreShortAndBreakWhereTheSentenceBreaks() {
        val lines = lines(talk)
        assertEquals(talk, lines.joinToString(" ") { it.text })
        assertTrue(lines.all { it.text.length <= 33 })
        assertTrue("$lines", lines.any { it.text.endsWith("Kaizenly.") })
        lines.zipWithNext { a, b -> assertTrue(a.end <= b.start + 0.001) }
        assertTrue(lines.none { it.words.size == 1 && it.text.length < 9 })
        assertEquals(listOf("And honestly, this took", "us two whole years."), broken("And honestly, this took us two whole years."))
        assertEquals("We tested it every day,", broken("We tested it every day, on every phone we have.").first())
        assertEquals(listOf("Try it free this week.", "It is really good."), broken("Try it free this week. It is really good."))
        val paused = Captions.lines(Captions.words(said("wait for it") + said(" now", from = 5.0)), Captions.Room(40))
        assertTrue("$paused", paused.size == 2 && paused[0].end < 2 && paused[1].start > 4.9)
        assertEquals(1, broken("version 3.5 is out", 40).size)
        assertTrue(Captions.lines(emptyList(), Captions.Room(26)).isEmpty())
        assertEquals(1, lines[0].spoken(lines[0].words[1].start)); assertNull(lines[0].spoken(-1.0))
    }

    @Test fun oneWordAndAFewAtATime() {
        assertTrue(Captions.lines(Captions.words(said(talk)), Captions.Room(1, seconds = 2.0)).all { it.words.size == 1 })
        assertTrue(Captions.lines(Captions.words(said(talk)), Captions.Room(12, seconds = 2.2)).let { few -> few.size > 5 && few.all { it.text.length <= 16 } })
    }

    @Test fun aPausedVideoRestsOnACaption() {
        val lines = lines(talk)
        assertNull(Captions.rest(lines[0].start + 0.1, lines))
        assertEquals((lines.last().start + lines.last().end) / 2, Captions.rest(999.0, lines)!!, 0.0)
        assertEquals((lines[0].start + lines[0].end) / 2, Captions.rest(-1.0, lines)!!, 0.0)
        assertNull(Captions.rest(1.0, emptyList()))
    }

    @Test fun correctionsByHand() {
        val line = lines(talk)[0]
        val fixed = Captions.rewritten(line, "Hey, I'm Yuki")
        assertTrue(fixed.text == "Hey, I'm Yuki" && fixed.start == line.start && fixed.end == line.end)
        assertEquals(line.words.map { it.start }, Captions.rewritten(line, line.text.uppercase()).words.map { it.start })
        assertTrue(Captions.rewritten(line, "  ").words.isEmpty())
        assertEquals("🎉", Captions.rewritten(line, "🎉").text)
    }

    @Test fun rowsBreakBetweenWordsAndAreEven() {
        fun rows(vararg w: Float, spaced: Boolean = true, widest: Float = 10f) = Captions.rows(w.toList(), w.map { spaced }, 1f, widest)
        assertEquals(emptySet<Int>(), rows(4f, 5f))
        assertEquals(setOf(2), rows(3f, 3f, 3f, 3f))
        // Two rows of eight rather than one of ten and one of six.
        assertEquals(setOf(2), rows(4f, 4f, 2f, 6f, spaced = false))
        assertEquals(setOf(1, 2), rows(3f, 14f, 3f))
        assertEquals(emptySet<Int>(), rows(14f))
    }

    @Test fun theSubtitleFileIsSrt() {
        val srt = Captions.srt(lines(talk))
        assertTrue(srt.startsWith("1\n00:00:00,000 --> 00:00:0") && srt.contains("\n\n2\n"))
        assertTrue(Captions.srt(listOf(Line(0, listOf(Word("Hi", 3661.5, 3662.0, true)), 3661.5, 3662.0))).contains("01:01:01,500 --> 01:01:02,000"))
        assertTrue(!Captions.srt(listOf(Captions.rewritten(lines(talk)[0], ""))).contains("-->"))
    }

    @Test fun anHourIsCutAtOnce() {
        val began = System.nanoTime()
        val words = Captions.words(said((0 until 9000).joinToString(" ") { "word${it * 7919 % 900}" + if (it % 13 == 0) "." else "" }))
        assertTrue(words.size == 9000 && Captions.lines(words, Captions.Room(26)).isNotEmpty())
        assertTrue((System.nanoTime() - began) / 1e9 < 5)
    }
}
