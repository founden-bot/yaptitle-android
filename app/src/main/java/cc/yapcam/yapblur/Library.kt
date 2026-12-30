package cc.yapcam.yapblur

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

data class Project(
    val id: String = UUID.randomUUID().toString(),
    val made: Long = System.currentTimeMillis(),
    val name: String? = null,
    val isVideo: Boolean = true,
    val settings: BlurSettings = BlurSettings(),
    val seconds: Double = 0.0,
    val width: Int = 0,
    val height: Int = 0,
    val analyzed: Boolean = false,
    val saved: Boolean = false,
    val sample: Boolean = false,
)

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
    fun cover(project: Project) = File(folder(project.id), "cover.jpg")
    fun tracksFile(project: Project) = File(folder(project.id), "tracks.json")
    fun thumbnail(project: Project, name: String) = File(folder(project.id), name)

    fun tracks(project: Project): List<BlurTrack>? {
        if (!project.analyzed || !tracksFile(project).exists()) return null
        return runCatching {
            val arr = JSONArray(tracksFile(project).readText())
            (0 until arr.length()).map { BlurTrack.of(arr.getJSONObject(it)) }
        }.getOrNull()
    }

    fun keepTracks(project: Project, tracks: List<BlurTrack>) {
        val arr = JSONArray().apply { tracks.forEach { put(it.json()) } }
        replace(tracksFile(project), arr.toString())
    }

    enum class Refused { UNREADABLE, NO_ROOM }
    class No(val why: Refused) : Exception(why.name)

    suspend fun add(from: Uri, isPhoto: Boolean = false, name: String? = null, sample: Boolean = false): Project = withContext(Dispatchers.IO) {
        val id = UUID.randomUUID().toString()
        val folder = folder(id).apply { mkdirs() }
        try {
            val copy = File(folder, ORIGINAL)
            val size = runCatching { context.contentResolver.openAssetFileDescriptor(from, "r")?.use { it.length } }.getOrNull() ?: 0L
            if (size > 0 && context.filesDir.usableSpace < size * 2 + 50_000_000) throw No(Refused.NO_ROOM)
            (context.contentResolver.openInputStream(from) ?: throw No(Refused.UNREADABLE)).use { input ->
                copy.outputStream().use { input.copyTo(it, 1 shl 18) }
            }
            val mime = context.contentResolver.getType(from) ?: ""
            val photo = isPhoto || mime.startsWith("image/")
            val project = if (photo) {
                val bmp = BlurEngine.loadOrientedPhoto(copy, maxDimension = 600) ?: throw No(Refused.UNREADABLE)
                val full = BlurEngine.loadOrientedPhoto(copy, maxDimension = 0)
                val w = full?.width ?: bmp.width
                val h = full?.height ?: bmp.height
                full?.recycle()
                File(folder, "cover.jpg").outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 82, it) }
                bmp.recycle()
                Project(id = id, name = name, isVideo = false, seconds = 0.0, width = w, height = h, sample = sample)
            } else {
                val facts = MediaMetadataRetriever()
                try {
                    facts.setDataSource(copy.path)
                    val seconds = (facts.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) / 1000.0
                    val wide = facts.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                    val high = facts.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                    val turned = (facts.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0) % 180 != 0
                    val w = if (turned) high else wide
                    val h = if (turned) wide else high
                    if (seconds <= 0.05 || w <= 0 || h <= 0) throw No(Refused.UNREADABLE)
                    val share = 600.0 / maxOf(wide, high)
                    facts.getScaledFrameAtTime(
                        (minOf(1.0, seconds / 2.0) * 1e6).toLong(),
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                        (wide * share).toInt().coerceAtLeast(1),
                        (high * share).toInt().coerceAtLeast(1),
                    )?.let { bmp ->
                        File(folder, "cover.jpg").outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 82, it) }
                        bmp.recycle()
                    }
                    Project(id = id, name = name, isVideo = true, seconds = seconds, width = w, height = h, sample = sample)
                } finally {
                    facts.release()
                }
            }
            write(project)
            withContext(Dispatchers.Main) { projects = listOf(project) + projects; save() }
            project
        } catch (e: Throwable) {
            folder.deleteRecursively()
            throw if (e is No || e is kotlinx.coroutines.CancellationException) e else No(Refused.UNREADABLE)
        }
    }

    fun keep(project: Project) {
        projects = projects.map { if (it.id == project.id) project else it }
        pending[project.id] = project
        main.removeCallbacks(writing); main.postDelayed(writing, 300)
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

    private fun monday() = LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toString()
    private val thisWeek get() = if (week == monday()) counted else emptySet()
    fun maySave(project: Project) = pro || project.sample || project.id in thisWeek || thisWeek.size < FREE
    val weekUsed get() = !pro && thisWeek.size >= FREE
    fun countSaved(project: Project) {
        if (pro || project.sample) return
        counted = thisWeek + project.id; week = monday()
        save()
    }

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
                .put("settings", p.settings.json())
                .put("seconds", p.seconds)
                .put("width", p.width)
                .put("height", p.height)
                .put("analyzed", p.analyzed)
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
            settings = BlurSettings.of(o.optJSONObject("settings")),
            seconds = o.getDouble("seconds"),
            width = o.optInt("width", 0),
            height = o.optInt("height", 0),
            analyzed = o.optBoolean("analyzed", false),
            saved = o.optBoolean("saved", false),
            sample = o.optBoolean("sample", false),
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
