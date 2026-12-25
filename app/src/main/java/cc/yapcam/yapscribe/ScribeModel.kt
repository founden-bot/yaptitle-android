package cc.yapcam.yapscribe

import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/** A single timestamped spoken segment of a transcript. */
data class TranscriptSegment(
    val id: String,
    val start: Double,
    val end: Double,
    val text: String,
)

enum class ExportFormat(val ext: String, val mime: String, val suffix: String = "") {
    PLAIN_TEXT("txt", "text/plain"),
    TIMESTAMPED_TEXT("txt", "text/plain", "-timestamps"),
    MARKDOWN("md", "text/markdown"),
    SRT("srt", "application/x-subrip"),
    VTT("vtt", "text/vtt"),
}

/** Pure segmentation, search, time-formatting, and export rules for Yapscribe Android. */
object ScribeModel {
    fun segments(words: List<Word>): List<TranscriptSegment> {
        if (words.isEmpty()) return emptyList()
        val out = ArrayList<TranscriptSegment>()
        val bucket = ArrayList<Word>()
        var idx = 0

        fun flush() {
            if (bucket.isEmpty()) return
            val first = bucket.first()
            val last = bucket.last()
            val text = Captions.join(bucket).trim()
            if (text.isNotEmpty()) {
                idx++
                out += TranscriptSegment(
                    id = "seg-$idx",
                    start = max(0.0, first.start),
                    end = max(first.start, last.end),
                    text = text,
                )
            }
            bucket.clear()
        }

        for (w in words) {
            if (bucket.isNotEmpty()) {
                val prev = bucket.last()
                val pause = w.start - prev.end
                val endedSentence = prev.text.lastOrNull()?.let { it in ".!?。！？" } == true
                val span = w.end - bucket.first().start
                if (pause >= 1.1 || (endedSentence && bucket.size >= 6) || bucket.size >= 20 || span >= 12.0) {
                    flush()
                }
            }
            bucket += w
        }
        flush()
        return out
    }

    fun wordCount(segments: List<TranscriptSegment>): Int = segments.sumOf { seg ->
        val trimmed = seg.text.trim()
        if (trimmed.isEmpty()) 0
        else {
            val parts = trimmed.split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (parts.size == 1 && Captions.dense(trimmed)) trimmed.length else parts.size
        }
    }

    fun activeSegmentId(time: Double, segments: List<TranscriptSegment>): String? =
        segments.firstOrNull { time >= it.start - 0.05 && time <= it.end + 0.15 }?.id
            ?: segments.lastOrNull { it.start <= time }?.id
            ?: segments.firstOrNull()?.id

    fun matchingIds(query: String, segments: List<TranscriptSegment>): List<String> {
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) return emptyList()
        return segments.filter { it.text.lowercase(Locale.ROOT).contains(q) }.map { it.id }
    }

    fun formatClock(seconds: Double): String {
        val total = max(0, seconds.toInt())
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.US, "%d:%02d", m, s)
    }

    fun formatSrtTime(seconds: Double): String {
        val ms = max(0, (seconds * 1000.0).roundToInt())
        val h = ms / 3_600_000
        val m = (ms % 3_600_000) / 60_000
        val s = (ms % 60_000) / 1000
        val rem = ms % 1000
        return String.format(Locale.US, "%02d:%02d:%02d,%03d", h, m, s, rem)
    }

    fun formatVttTime(seconds: Double): String = formatSrtTime(seconds).replace(',', '.')

    fun render(format: ExportFormat, title: String, languageName: String, segments: List<TranscriptSegment>): String = when (format) {
        ExportFormat.PLAIN_TEXT -> segments.joinToString("\n\n") { it.text }
        ExportFormat.TIMESTAMPED_TEXT -> segments.joinToString("\n\n") { "[${formatClock(it.start)}] ${it.text}" }
        ExportFormat.MARKDOWN -> buildString {
            append("# ").append(title).append("\n\n")
            append("- Language: ").append(languageName).append("\n")
            append("- Words: ").append(wordCount(segments)).append("\n\n")
            for (seg in segments) {
                append("**[").append(formatClock(seg.start)).append("]** ").append(seg.text).append("\n\n")
            }
        }.trimEnd() + "\n"
        ExportFormat.SRT -> segments.mapIndexed { i, seg ->
            val end = max(seg.start + 0.4, seg.end)
            "${i + 1}\n${formatSrtTime(seg.start)} --> ${formatSrtTime(end)}\n${seg.text}"
        }.joinToString("\n\n") + "\n"
        ExportFormat.VTT -> buildString {
            append("WEBVTT\n\n")
            append(segments.joinToString("\n\n") { seg ->
                val end = max(seg.start + 0.4, seg.end)
                "${formatVttTime(seg.start)} --> ${formatVttTime(end)}\n${seg.text}"
            })
            append("\n")
        }
    }
}
