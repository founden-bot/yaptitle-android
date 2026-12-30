package cc.yapcam.yapclear

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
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

/** One video or sound recording kept on the phone until deleted. */
data class Project(
    val id: String = UUID.randomUUID().toString(),
    val made: Long = System.currentTimeMillis(),
    val name: String? = null,
    val isVideo: Boolean = true,
    val channels: Int = 1,
    val frames: Long = 0L,
    val mix: Mix = Mix(),
    val seconds: Double = 0.0,
    val width: Int = 0,
    val height: Int = 0,
    val saved: Boolean = false,
    val sample: Boolean = false,
)

/** Everything the app keeps, on this phone. Nothing here leaves it. */
class Library private constructor(private val context: Context) {
    private val root = File(context.filesDir, "projects").apply { mkdirs() }
    private val file = File(context.filesDir, "library.json")

    var projects by mutableStateOf(listOf<Project>())
        private set
    private var purchased by mutableStateOf(false)
    private var reviewUnlocked by mutableStateOf(ReviewAccess.isUnlocked(context))
    val pro: Boolean get() = purchased || reviewUnlocked
    private var week by mutableStateOf("")
    private var counted by mutableStateOf(setOf<String>())
    var asked = false
        private set

    init {
        runCatching { JSONObject(file.readText()) }.getOrNull()?.let { o ->
            purchased = o.optBoolean("pro")
            week = o.optString("week")
            asked = o.optBoolean("asked")
            counted = o.optJSONArray("counted").strings().toSet()
        }
        projects = root.listFiles().orEmpty().mapNotNull { folder ->
            val one = if (File(folder, ORIGINAL).exists()) runCatching { read(folder) }.getOrNull() else null
            if (one == null) folder.deleteRecursively()
            one
        }.sortedByDescending { it.made }
    }

    fun folder(id: String) = File(root, id)
    fun original(project: Project) = File(folder(project.id), ORIGINAL)
    fun voice(project: Project) = File(folder(project.id), "voice.pcm")
    fun rest(project: Project) = File(folder(project.id), "rest.pcm")
    fun levelsFile(project: Project) = File(folder(project.id), "levels.json")
    fun cover(project: Project) = File(folder(project.id), "cover.jpg")

    fun heard(project: Project): Levels? =
        if (voice(project).exists() && rest(project).exists() && levelsFile(project).exists())
            runCatching { Levels.of(JSONObject(levelsFile(project).readText())) }.getOrNull()
        else null

    fun keepLevels(project: Project, levels: Levels) {
        replace(levelsFile(project), levels.json().toString())
    }

    enum class Refused { UNREADABLE, SILENT, NO_ROOM }
    class No(val why: Refused) : Exception(why.name)

    /** Copies a chosen video or recording into the library and reads its dimensions, duration, and thumbnail. */
    suspend fun add(from: Uri, name: String? = null, sample: Boolean = false): Project = withContext(Dispatchers.IO) {
        val id = UUID.randomUUID().toString()
        val folder = folder(id).apply { mkdirs() }
        try {
            val copy = File(folder, ORIGINAL)
            val size = runCatching { context.contentResolver.openAssetFileDescriptor(from, "r")?.use { it.length } }.getOrNull() ?: 0L
            if (size > 0 && context.filesDir.usableSpace < size * 2 + 50_000_000) throw No(Refused.NO_ROOM)
            (context.contentResolver.openInputStream(from) ?: throw No(Refused.UNREADABLE)).use { input ->
                copy.outputStream().use { input.copyTo(it, 1 shl 18) }
            }
            if (!Cleaner.hasAudio(copy)) throw No(Refused.SILENT)
            val hasVideo = Cleaner.open(copy) { Cleaner.videoTrack(it) != null }
            val resolvedName = name ?: displayName(from)
            val facts = MediaMetadataRetriever()
            val project = try {
                facts.setDataSource(copy.path)
                fun fact(key: Int) = facts.extractMetadata(key)
                val seconds = (fact(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) / 1000.0
                if (seconds <= 0.05) throw No(Refused.UNREADABLE)
                var w = 0
                var h = 0
                if (hasVideo) {
                    val wide = fact(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                    val high = fact(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                    val turned = (fact(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0) % 180 != 0
                    w = if (turned) high else wide
                    h = if (turned) wide else high
                    if (wide > 0 && high > 0) {
                        val share = 600.0 / maxOf(wide, high)
                        facts.getScaledFrameAtTime(
                            (minOf(1.0, seconds / 2.0) * 1e6).toLong(),
                            MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                            (wide * share).toInt().coerceAtLeast(1),
                            (high * share).toInt().coerceAtLeast(1),
                        )?.let { bmp -> File(folder, "cover.jpg").outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 82, it) } }
                    }
                }
                Project(
                    id = id,
                    name = resolvedName?.takeIf { !hasVideo || name != null },
                    isVideo = hasVideo && w > 0 && h > 0,
                    seconds = seconds,
                    width = w,
                    height = h,
                    sample = sample,
                )
            } finally { facts.release() }
            write(project)
            withContext(Dispatchers.Main) { projects = listOf(project) + projects; save() }
            project
        } catch (e: Throwable) {
            folder.deleteRecursively()
            throw if (e is No || e is kotlinx.coroutines.CancellationException) e else No(Refused.UNREADABLE)
        }
    }

    private fun displayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0)?.substringBeforeLast('.') else null
        }
    }.getOrNull()?.takeIf { it.isNotBlank() }

    fun keep(project: Project) {
        projects = projects.map { if (it.id == project.id) project else it }
        pending[project.id] = project
        main.removeCallbacks(writing); main.postDelayed(writing, 400)
    }

    private val main = Handler(Looper.getMainLooper())
    private val pending = LinkedHashMap<String, Project>()
    private val writing = Runnable { flush() }

    fun flush() {
        main.removeCallbacks(writing)
        if (pending.isEmpty()) return
        pending.values.forEach(::write); pending.clear()
        save()
    }

    fun delete(project: Project) {
        pending.remove(project.id)
        projects = projects.filter { it.id != project.id }
        folder(project.id).deleteRecursively()
    }

    fun own(isPro: Boolean) { if (purchased != isPro) { purchased = isPro; save() } }
    fun grantReviewAccess() { ReviewAccess.setUnlocked(context, true); reviewUnlocked = true }
    fun markAsked() { asked = true; save() }

    // One saved video or recording a week is free. Re-saving the same project does not count again.
    private fun monday() = LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toString()
    private val thisWeek get() = if (week == monday()) counted else emptySet()
    fun maySave(project: Project) = pro || project.sample || project.id in thisWeek || thisWeek.size < FREE
    val weekUsed get() = !pro && thisWeek.size >= FREE
    fun countSaved(project: Project) {
        if (pro || project.sample) return
        counted = thisWeek + project.id; week = monday()
        save()
    }

    /** For instrumented tests only. */
    fun resetForTest(usedWeek: Boolean = false, proOn: Boolean = false) {
        projects.forEach { folder(it.id).deleteRecursively() }
        projects = emptyList()
        pending.clear()
        purchased = proOn
        week = if (usedWeek) monday() else ""
        counted = if (usedWeek) setOf("used-this-week") else emptySet()
        asked = false
        save()
    }

    private fun save() {
        val out = JSONObject()
            .put("pro", purchased)
            .put("week", week)
            .put("counted", JSONArray(counted.toList()))
            .put("asked", asked)
        replace(file, out.toString())
    }

    private fun write(p: Project) {
        replace(
            File(folder(p.id), "project.json"),
            JSONObject()
                .put("made", p.made)
                .put("name", p.name ?: JSONObject.NULL)
                .put("isVideo", p.isVideo)
                .put("channels", p.channels)
                .put("frames", p.frames)
                .put("mix", p.mix.json())
                .put("seconds", p.seconds)
                .put("width", p.width)
                .put("height", p.height)
                .put("saved", p.saved)
                .put("sample", p.sample)
                .toString(),
        )
    }

    private fun read(folder: File): Project {
        val o = JSONObject(File(folder, "project.json").readText())
        val name = if (o.isNull("name")) null else o.optString("name").ifEmpty { null }
        return Project(
            id = folder.name,
            made = o.getLong("made"),
            name = name,
            isVideo = o.optBoolean("isVideo", true),
            channels = o.optInt("channels", 1),
            frames = o.optLong("frames", 0L),
            mix = Mix.of(o.optJSONObject("mix")),
            seconds = o.getDouble("seconds"),
            width = o.optInt("width", 0),
            height = o.optInt("height", 0),
            saved = o.optBoolean("saved"),
            sample = o.optBoolean("sample"),
        )
    }

    private fun replace(file: File, text: String) {
        val next = File(file.path + ".next")
        next.writeText(text)
        next.renameTo(file)
    }

    companion object {
        const val FREE = 1
        private const val ORIGINAL = "original"
        private fun JSONArray?.strings(): List<String> = if (this == null) emptyList() else (0 until length()).map { getString(it) }
        @Volatile private var one: Library? = null
        fun of(context: Context): Library = one ?: synchronized(this) { one ?: Library(context.applicationContext).also { one = it } }
    }
}
