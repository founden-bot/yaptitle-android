package cc.yapcam.yapscribe

import java.text.BreakIterator
import java.util.Locale
import java.util.regex.Matcher
import java.util.regex.Pattern

/** One spoken word as the caption shows it: with the punctuation written against it, and when it is said, in seconds.
 *  @param spaced a space follows it in the writing. Chinese has none. */
data class Word(val text: String, val start: Double, val end: Double, val spaced: Boolean)

/** The words on screen together, and when they show, which is a little wider than their sound. */
data class Line(val id: Int, val words: List<Word>, val start: Double, val end: Double) {
    val text: String get() = Captions.join(words)
    /** The word being said at [time]: the latest one that has begun. */
    fun spoken(time: Double): Int? = words.indexOfLast { it.start <= time + 0.04 }.takeIf { it >= 0 }
}

/**
 * Turns words heard in a video into captions a reader keeps up with. The same rules as on the iPhone
 * (captions-ios/Engine/Captions.swift), with the same checks (CaptionsTest.kt). Nothing here needs a phone.
 */
object Captions {
    /**
     * The words that begin a new row when words of these widths are set in rows no wider than [widest]: as few rows as it takes, as even in length as they can be.
     * A row wider than that holds one word alone.
     */
    fun rows(widths: List<Float>, spaced: List<Boolean>, gap: Float, widest: Float): Set<Int> {
        val n = widths.size
        fun long(from: Int, to: Int) = (from until to).sumOf { widths[it].toDouble() + if (spaced[it] && it < to - 1) gap else 0f }
        // For each end of a row: the fewest rows up to it, then the least unevenness, and where the last of them begins.
        val count = IntArray(n + 1); val uneven = DoubleArray(n + 1); val from = IntArray(n + 1)
        for (to in 1..n) {
            count[to] = Int.MAX_VALUE
            for (start in to - 1 downTo 0) {
                val wide = long(start, to)
                if (wide > widest && start < to - 1) break
                val c = count[start] + 1; val u = uneven[start] + (widest - wide) * (widest - wide)
                if (c < count[to] || c == count[to] && u < uneven[to]) { count[to] = c; uneven[to] = u; from[to] = start }
            }
        }
        return buildSet { var at = from[n]; while (at > 0) { add(at); at = from[at] } }
    }

    /** What recognition heard together, and when. */
    class Heard(val text: String, val start: Double, val end: Double)
    /** A word cut out of running text, as it is written there. */
    class Piece(val text: String, val range: IntRange, val spaced: Boolean)

    // Words

    private val WORD: Pattern = Pattern.compile("[\\p{L}\\p{N}][\\p{L}\\p{M}\\p{N}]*(?:[’'][\\p{L}\\p{N}][\\p{L}\\p{M}\\p{N}]*)*")
    /** Writing that puts no spaces between words. */
    private val UNSPACED = Regex("[\\p{IsHan}\\p{IsHiragana}\\p{IsKatakana}\\p{IsThai}\\p{IsLao}\\p{IsKhmer}\\p{IsMyanmar}]")
    /** Characters as wide as two letters. */
    fun dense(text: String) = text.any { it in '\u3040'..'\u30ff' || it in '\u3400'..'\u9fff' || it in '\uac00'..'\ud7af' || it in '\uf900'..'\ufaff' }

    fun wordRanges(text: String): List<IntRange> {
        val out = ArrayList<IntRange>()
        fun add(part: String, from: Int) { val m: Matcher = WORD.matcher(part); while (m.find()) out += (from + m.start()) until (from + m.end()) }
        if (!UNSPACED.containsMatchIn(text)) return out.also { add(text, 0) }
        val words = BreakIterator.getWordInstance(Locale.ROOT).apply { setText(text) }
        var from = words.first()
        var to = words.next()
        while (to != BreakIterator.DONE) {
            val part = text.substring(from, to)
            // A mark the word iterator hands over on its own is no word.
            if (UNSPACED.containsMatchIn(part)) out += from until to else add(part, from)
            from = to
            to = words.next()
        }
        return out
    }

    /** Marks that lay a text out and are never part of what is said. */
    private const val MARKS = "*_#•–\u2014|~`"
    private const val OPENING = "«„“‘([{¿¡"

    /** Cuts text into words that keep their punctuation. What stands between two words goes to the one it touches. */
    fun pieces(text: String): List<Piece> {
        val ranges = wordRanges(text)
        val leads = Array(ranges.size) { "" }
        val tails = Array(ranges.size) { "" }
        val spaced = BooleanArray(ranges.size)
        for (index in 0..ranges.size) {
            val from = if (index == 0) 0 else ranges[index - 1].last + 1
            val to = if (index == ranges.size) text.length else ranges[index].first
            if (to < from) continue
            val gap = text.substring(from, to)
            val raw = split(gap)
            val parts = raw.map { part -> part.filter { it !in MARKS } }
            if (index == 0) { if (ranges.isNotEmpty()) leads[0] = parts.last() }
            else {
                tails[index - 1] = parts.first()
                spaced[index - 1] = parts.size > 1
                if (index < ranges.size && parts.size > 1) leads[index] = parts.last()
            }
            // A mark standing alone goes with the word it belongs to, over a space that never breaks: French writes
            // "Prêt ?" and "« oui »", prices "20 €". A dash or an emoji standing alone is written with neither word.
            val broken = gap.any { it == '\n' }
            if (index > 0) {
                val after = split(gap.substringBefore('\n')).drop(1)
                for (mark in if (broken || index == ranges.size) after else after.dropLast(1)) if (alone(mark) && !opens(mark)) tails[index - 1] += "\u00A0" + mark
            }
            if (index < ranges.size) {
                val before = split(gap.substringAfterLast('\n')).dropLast(1)
                for (mark in (if (broken || index == 0) before else before.drop(1)).reversed()) if (alone(mark) && opens(mark)) leads[index] = mark + "\u00A0" + leads[index]
            }
        }
        return ranges.indices.map { Piece(leads[it] + text.substring(ranges[it]) + tails[it], ranges[it], spaced[it]) }
    }

    private fun split(gap: String): List<String> {
        val out = ArrayList<String>(); val one = StringBuilder()
        for (c in gap) if (c.isWhitespace()) { out += one.toString(); one.setLength(0) } else one.append(c)
        return out.also { it += one.toString() }
    }
    private fun alone(mark: String) = mark.isNotEmpty() && mark.all { it !in MARKS && it !in "-\\" && (punctuation(it) || Character.getType(it) == Character.CURRENCY_SYMBOL.toInt() || it in "+=") }
    private fun opens(mark: String) = mark.all { it in OPENING }
    private fun punctuation(c: Char) = when (Character.getType(c).toByte()) {
        Character.CONNECTOR_PUNCTUATION, Character.DASH_PUNCTUATION, Character.START_PUNCTUATION, Character.END_PUNCTUATION,
        Character.INITIAL_QUOTE_PUNCTUATION, Character.FINAL_QUOTE_PUNCTUATION, Character.OTHER_PUNCTUATION -> true
        else -> false
    }

    fun join(words: List<Word>): String = buildString { words.forEachIndexed { i, w -> append(w.text); if (w.spaced && i < words.size - 1) append(' ') } }

    /** What was heard, cut into words with a time each. A run of several words shares its time by their length. */
    fun words(heard: List<Heard>): List<Word> {
        val text = StringBuilder()
        val begins = IntArray(heard.size)
        heard.forEachIndexed { i, run -> begins[i] = text.length; text.append(run.text) }
        if (heard.isEmpty()) return emptyList()
        fun runAt(offset: Int): Int { var i = begins.binarySearch(offset); if (i < 0) i = -i - 2; while (i < begins.size - 1 && begins[i + 1] == begins[i]) i++; return i.coerceIn(0, begins.size - 1) }
        /** The sound of a word begins with its own letters, not with the space recognition writes before it. */
        fun time(offset: Int): Double {
            val i = runAt(offset); val run = heard[i]
            val blank = run.text.length - run.text.trimStart().length
            val length = run.text.length - blank
            val share = if (length > 0) (offset - begins[i] - blank).coerceIn(0, length).toDouble() / length else 0.0
            return run.start + share * (run.end - run.start)
        }
        var clock = 0.0
        return pieces(text.toString()).map { piece ->
            val start = maxOf(clock, time(piece.range.first))
            val last = piece.range.last
            val i = runAt(last)
            var end = if (last + 1 >= begins[i] + heard[i].text.trimEnd().length) heard[i].end else time(last + 1)
            end = maxOf(end, start + 0.06)
            clock = start
            Word(piece.text, start, end, piece.spaced)
        }
    }

    /** Lays words over a stretch of time by their length. */
    private fun spread(pieces: List<Piece>, start: Double, end: Double): List<Word> {
        val total = pieces.sumOf { maxOf(1, it.text.length) }.coerceAtLeast(1).toDouble()
        var said = 0.0
        return pieces.map {
            val from = start + (end - start) * said / total
            said += maxOf(1, it.text.length)
            Word(it.text, from, start + (end - start) * said / total, it.spaced)
        }
    }

    // Lines

    /** How much a caption holds before the next one takes over: letters (a Chinese or Korean character counts as two), seconds, and the silence that ends it. */
    data class Room(val letters: Int, val seconds: Double = 4.0, val pause: Double = 0.7)

    fun lines(words: List<Word>, room: Room): List<Line> {
        val groups = ArrayList<MutableList<List<Word>>>()
        /** The groups that begin only because the one before had no room left. */
        val overflows = ArrayList<Boolean>()
        var current = ArrayList<List<Word>>()
        var overflow = false
        fun close(full: Boolean = false) {
            if (current.isNotEmpty()) { groups += current; overflows += overflow; current = ArrayList() }
            overflow = full
        }
        for (unit in units(words, room)) {
            val word = unit.last()
            if (current.isNotEmpty()) {
                val full = width(current) + widthOf(unit) + 1 > room.letters
                val paused = unit[0].start - current.last().last().end > room.pause
                if (full || paused || word.end - current[0][0].start > room.seconds) close(full && !paused)
            }
            current += unit
            val mark = if (word.spaced || dense(word.text)) lastMark(listOf(word)) else null
            if (mark != null && (mark in SENTENCE_ENDS || (mark in CLAUSE_ENDS && width(current) * 10 >= room.letters * 6))) close()
        }
        close()
        // One short word left alone flashes by unread: it joins the caption before it when that is close in time and has the room to spare.
        for (index in groups.size - 1 downTo 1) {
            val previous = groups[index - 1].flatten(); val group = groups[index]
            val ends = lastMark(previous)
            if (group.size == 1 && group[0][0].start - previous.maxOf { it.end } <= room.pause && (ends == null || ends !in SENTENCE_ENDS) && width(groups[index - 1]) + width(group) + 1 <= room.letters * 5 / 4) {
                groups[index - 1].addAll(group); groups.removeAt(index); overflows.removeAt(index)
            }
        }
        // A sentence cut for room is cut near its middle: "this took / us two whole years.", not "this took us two / whole years."
        for (index in groups.size - 1 downTo 1) if (overflows[index]) while (groups[index - 1].size > 1) {
            val unit = groups[index - 1].last(); val mark = lastMark(unit) ?: break
            if (mark in SENTENCE_ENDS || mark in CLAUSE_ENDS) break
            val moved = widthOf(unit) + if (unit.last().spaced) 1 else 0
            if (width(groups[index]) + moved > width(groups[index - 1]) - moved || groups[index].last().last().end - unit[0].start > room.seconds) break
            groups[index].add(0, groups[index - 1].removeAt(groups[index - 1].size - 1))
        }
        val shown = groups.map { it.flatten() }
        return shown.mapIndexed { index, group ->
            val next = shown.getOrNull(index + 1)?.first()?.start ?: Double.POSITIVE_INFINITY
            val start = maxOf(0.0, group[0].start - 0.05)
            val said = group.last().end
            // It stays up through a short breath, so captions never blink between words.
            val end = if (next - said < 0.6) next - 0.05 else said + 0.4
            Line(index, group, start, maxOf(end, start + 0.2))
        }
    }

    /** What a caption never cuts in two: a word, and words tied by a mark and no space ("well-known", "est-ce", "3.5", "9:41"). */
    private fun units(words: List<Word>, room: Room): List<List<Word>> {
        val units = ArrayList<MutableList<Word>>()
        for (word in words) {
            val unit = units.lastOrNull(); val last = unit?.last()
            val mark = last?.text?.lastOrNull()
            val tied = last != null && !last.spaced && mark != null && !mark.isLetter() && !mark.isDigit() && Character.getType(mark) != Character.NON_SPACING_MARK.toInt() && !dense(last.text)
            // An ending leans on the word before it: 开了, never 开 | 了.
            val leaning = last != null && !last.spaced && word.text.length == 1 && word.text[0] in LEANING && dense(last.text)
            if ((tied || leaning) && word.start - last!!.end <= room.pause && widthOf(unit!!) + width(word.text) <= maxOf(room.letters, if (tied) 24 else 0)) unit += word
            else units += arrayListOf(word)
        }
        return units
    }

    private const val LEANING = "的地得了着著过過吗嗎呢吧啊们們"
    private const val SENTENCE_ENDS = ".!?…。！？؟।۔"
    private const val CLAUSE_ENDS = ",;:，、；：،"
    private const val CLOSERS = "\"'”’)]»」』）"

    /** The character the words end on, quotes and brackets aside. */
    private fun lastMark(words: List<Word>): Char? = words.lastOrNull()?.text?.lastOrNull { it !in CLOSERS && !it.isWhitespace() }
    private fun width(units: List<List<Word>>): Int = units.sumOf { u -> u.sumOf { width(it.text) + if (it.spaced) 1 else 0 } }
    /** Without the space behind it. */
    private fun widthOf(unit: List<Word>): Int = width(listOf(unit)) - if (unit.last().spaced) 1 else 0
    private fun width(text: String): Int = text.sumOf { c -> (if (dense(c.toString())) 2 else if (Character.getType(c) == Character.NON_SPACING_MARK.toInt()) 0 else 1) as Int }

    /** Where to rest a paused video so a caption is on it: inside the last one before [time], or the first when none came yet. Null when one is showing already. */
    fun rest(time: Double, lines: List<Line>): Double? {
        val worded = lines.filter { it.words.isNotEmpty() }
        if (worded.any { it.start <= time && time < it.end }) return null
        val line = worded.lastOrNull { it.end <= time } ?: worded.firstOrNull() ?: return null
        return (line.start + line.end) / 2
    }

    /** A caption with its text corrected by hand: the new words share its time, and as many words as before keep each their own. */
    fun rewritten(line: Line, text: String): Line {
        val clean = text.trim()
        val from = line.words.firstOrNull()?.start ?: line.start
        val to = line.words.lastOrNull()?.end ?: line.end
        var pieces = pieces(clean)
        // Only a symbol or an emoji: shown as it was typed.
        if (pieces.isEmpty() && clean.isNotEmpty()) pieces = listOf(Piece(clean, 0..0, true))
        return line.copy(words = if (pieces.size == line.words.size) pieces.mapIndexed { i, p -> line.words[i].copy(text = p.text, spaced = p.spaced) } else spread(pieces, from, to))
    }

    /** The captions as an SRT file, for editors and for uploads that take one. */
    fun srt(lines: List<Line>): String {
        fun stamp(seconds: Double): String { val ms = Math.round(maxOf(0.0, seconds) * 1000); return String.format(Locale.ROOT, "%02d:%02d:%02d,%03d", ms / 3_600_000, ms / 60_000 % 60, ms / 1000 % 60, ms % 1000) }
        return lines.filter { it.words.isNotEmpty() }.mapIndexed { i, l -> "${i + 1}\n${stamp(l.start)} --> ${stamp(l.end)}\n${l.text}\n" }.joinToString("\n")
    }
}
