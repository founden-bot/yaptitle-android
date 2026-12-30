package cc.yapcam.yaptitle

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import java.util.UUID

/** One video with its captions, kept until it is deleted: leaving the app, or an empty battery, loses nothing.
 *  @param corrected lines corrected by hand keep their text when the look changes.
 *  @param saved it was saved with captions once, which is what a free week counts.
 *  @param sample the app's own video: a try-out, which never counts. */
data class Project(
    val id: String = UUID.randomUUID().toString(), val made: Long = System.currentTimeMillis(), val language: String, val words: List<Word> = emptyList(), val lines: List<Line> = emptyList(),
    val corrected: Boolean = false, val style: Style, val seconds: Double, val width: Int, val height: Int, val saved: Boolean = false, val sample: Boolean = false,
)

/** Everything the app keeps, on this phone. Nothing here leaves it. */
class Library private constructor(private val context: Context) {
    private val root = File(context.filesDir, "projects").apply { mkdirs() }
    private val file = File(context.filesDir, "library.json")
    /** Newest first. */
    var projects by mutableStateOf(listOf<Project>())
        private set
    private var purchased by mutableStateOf(false)
    private var reviewUnlocked by mutableStateOf(ReviewAccess.isUnlocked(context))
    val pro: Boolean get() = purchased || reviewUnlocked
    private var week by mutableStateOf("")
    private var counted by mutableStateOf(setOf<String>())
    /** The look and the language chosen last: where the next video starts. */
    var style = Style()
        private set
    var language: String? = null
        private set
    var asked = false
        private set

    init {
        runCatching { JSONObject(file.readText()) }.getOrNull()?.let { o ->
            purchased = o.optBoolean("pro"); week = o.optString("week"); asked = o.optBoolean("asked"); language = o.optString("language").ifEmpty { null }; style = Style.of(o.optJSONObject("style"))
            counted = o.optJSONArray("counted").strings().toSet()
        }
        projects = root.listFiles().orEmpty().mapNotNull { folder ->
            // What a copy cut off halfway leaves behind is removed.
            val one = if (File(folder, VIDEO).exists()) runCatching { read(folder) }.getOrNull() else null
            if (one == null) folder.deleteRecursively()
            one
        }.sortedByDescending { it.made }
    }

    fun folder(id: String) = File(root, id)
    fun video(project: Project) = File(folder(project.id), VIDEO)
    fun cover(project: Project) = File(folder(project.id), "cover.jpg")

    enum class Refused { UNREADABLE, SILENT, NO_ROOM }
    class No(val why: Refused) : Exception(why.name)

    /** Takes a video in. It is copied, so the original may go. */
    suspend fun add(from: Uri, language: String, sample: Boolean = false, made: List<Word> = emptyList()): Project = withContext(Dispatchers.IO) {
        val id = UUID.randomUUID().toString()
        val folder = folder(id).apply { mkdirs() }
        try {
            val file = File(folder, VIDEO)
            val size = runCatching { context.contentResolver.openAssetFileDescriptor(from, "r")?.use { it.length } }.getOrNull() ?: 0L
            // Room for the copy, and for the captioned video after it.
            if (size > 0 && context.filesDir.usableSpace < size * 2 + 50_000_000) throw No(Refused.NO_ROOM)
            (context.contentResolver.openInputStream(from) ?: throw No(Refused.UNREADABLE)).use { input -> file.outputStream().use { input.copyTo(it, 1 shl 18) } }
            val facts = MediaMetadataRetriever()
            val project = try {
                facts.setDataSource(file.path)
                fun fact(key: Int) = facts.extractMetadata(key)
                val wide = fact(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: throw No(Refused.UNREADABLE)
                val high = fact(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: throw No(Refused.UNREADABLE)
                val seconds = (fact(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0) / 1000.0
                val turned = (fact(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0) % 180 != 0
                if (!Sound.has(file)) throw No(Refused.SILENT)
                val share = 600.0 / maxOf(wide, high)
                (facts.getScaledFrameAtTime((minOf(1.0, seconds / 2) * 1e6).toLong(), MediaMetadataRetriever.OPTION_CLOSEST_SYNC, (wide * share).toInt().coerceAtLeast(1), (high * share).toInt().coerceAtLeast(1)))
                    ?.let { picture -> File(folder, "cover.jpg").outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 82, it) } }
                Project(id = id, language = language, style = style, seconds = seconds, width = if (turned) high else wide, height = if (turned) wide else high, sample = sample, words = made)
            } finally { facts.release() }
            val whole = if (made.isEmpty()) project else project.copy(lines = Captions.lines(made, project.style.room(project.width, project.height)))
            write(whole)
            withContext(Dispatchers.Main) { if (!sample) this@Library.language = language; projects = listOf(whole) + projects; save() }
            whole
        } catch (e: Throwable) {
            folder.deleteRecursively()
            throw if (e is No || e is kotlinx.coroutines.CancellationException) e else No(Refused.UNREADABLE)
        }
    }

    fun keep(project: Project) {
        projects = projects.map { if (it.id == project.id) project else it }
        style = project.style
        if (!project.sample) language = project.language
        // Written a moment later, once for a whole drag of a slider or a word being typed.
        pending[project.id] = project
        main.removeCallbacks(writing); main.postDelayed(writing, 400)
    }

    private val main = Handler(Looper.getMainLooper())
    private val pending = LinkedHashMap<String, Project>()
    private val writing = Runnable { flush() }
    /** Writes what waits, now: the app is being left. */
    fun flush() {
        main.removeCallbacks(writing)
        if (pending.isEmpty()) return
        pending.values.forEach(::write); pending.clear()
        save()
    }

    fun delete(project: Project) { pending.remove(project.id); projects = projects.filter { it.id != project.id }; folder(project.id).deleteRecursively() }

    fun own(isPro: Boolean) { if (purchased != isPro) { purchased = isPro; save() } }
    fun grantReviewAccess() { ReviewAccess.setUnlocked(context, true); reviewUnlocked = true }
    fun markAsked() { asked = true; save() }

    // One saved video a week is free. It is counted when it is saved, and saving that same video again after a change is not a second one.

    private fun monday() = LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toString()
    private val thisWeek get() = if (week == monday()) counted else emptySet()
    fun maySave(project: Project) = pro || project.sample || project.id in thisWeek || thisWeek.size < FREE
    val weekUsed get() = !pro && thisWeek.size >= FREE
    fun countSaved(project: Project) {
        if (pro || project.sample) return
        counted = thisWeek + project.id; week = monday()
        save()
    }

    private fun save() {
        val out = JSONObject().put("pro", purchased).put("week", week).put("counted", JSONArray(counted.toList())).put("asked", asked).put("language", language ?: "").put("style", style.json())
        replace(file, out.toString())
    }

    private fun write(p: Project) {
        fun words(all: List<Word>) = JSONArray(all.map { JSONArray().put(it.text).put(it.start).put(it.end).put(it.spaced) })
        replace(File(folder(p.id), "project.json"), JSONObject().put("made", p.made).put("language", p.language).put("words", words(p.words))
            .put("lines", JSONArray(p.lines.map { JSONObject().put("id", it.id).put("start", it.start).put("end", it.end).put("words", words(it.words)) }))
            .put("corrected", p.corrected).put("style", p.style.json()).put("seconds", p.seconds).put("width", p.width).put("height", p.height).put("saved", p.saved).put("sample", p.sample).toString())
    }

    private fun read(folder: File): Project {
        val o = JSONObject(File(folder, "project.json").readText())
        val lines = o.getJSONArray("lines")
        return Project(folder.name, o.getLong("made"), o.getString("language"), words(o.getJSONArray("words")),
            (0 until lines.length()).map { lines.getJSONObject(it).run { Line(getInt("id"), words(getJSONArray("words")), getDouble("start"), getDouble("end")) } },
            o.optBoolean("corrected"), Style.of(o.optJSONObject("style")), o.getDouble("seconds"), o.getInt("width"), o.getInt("height"), o.optBoolean("saved"), o.optBoolean("sample"))
    }

    private fun replace(file: File, text: String) { val next = File(file.path + ".next"); next.writeText(text); next.renameTo(file) }

    companion object {
        const val FREE = 1
        private const val VIDEO = "video"
        fun words(a: JSONArray): List<Word> = (0 until a.length()).map { i -> a.getJSONArray(i).run { Word(getString(0), getDouble(1), getDouble(2), getBoolean(3)) } }
        private fun JSONArray?.strings(): List<String> = if (this == null) emptyList() else (0 until length()).map { getString(it) }
        @Volatile private var one: Library? = null
        fun of(context: Context): Library = one ?: synchronized(this) { one ?: Library(context.applicationContext).also { one = it } }
    }
}
