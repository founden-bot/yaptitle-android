package cc.yapcam.yapcrop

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

data class Project(
    val id: String = UUID.randomUUID().toString(),
    val made: Long = System.currentTimeMillis(),
    val name: String? = null,
    val settings: CropSettings = CropSettings(),
    val seconds: Double = 0.0,
    val width: Int = 0,
    val height: Int = 0,
    val sourceBytes: Long = 0L,
    val outputBytes: Long = 0L,
    val outputWidth: Int = 0,
    val outputHeight: Int = 0,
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
    fun rendered(project: Project) = File(folder(project.id), "cropped.mp4")
    fun cover(project: Project) = File(folder(project.id), "cover.jpg")

    enum class Refused { UNREADABLE, NO_ROOM }
    class No(val why: Refused) : Exception(why.name)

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
            val bytes = copy.length()
            val facts = MediaMetadataRetriever()
            val project = try {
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
                Project(id = id, name = name, seconds = seconds, width = w, height = h, sourceBytes = bytes, sample = sample)
            } finally {
                facts.release()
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

    fun delete(project: Project) {
        pending.remove(project.id)
        projects = projects.filterNot { it.id == project.id }
        folder(project.id).deleteRecursively()
    }

    fun flush() {
        main.removeCallbacks(writing)
        pending.values.toList().forEach { write(it) }
        pending.clear()
        save()
    }

    fun own(yes: Boolean) { purchased = yes; save() }
    fun grantReviewAccess() { ReviewAccess.setUnlocked(context, true); reviewUnlocked = true }
    fun markAsked() { asked = true; save() }

    private fun currentWeek(): String =
        LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toString()

    fun maySave(project: Project): Boolean {
        if (pro || project.sample) return true
        val now = currentWeek()
        if (week != now) return true
        return project.id in counted || counted.size < FREE_PER_WEEK
    }

    fun countSaved(project: Project) {
        if (pro || project.sample) return
        val now = currentWeek()
        if (week != now) { week = now; counted = emptySet() }
        counted = counted + project.id
        save()
    }

    fun resetForTest() {
        flush()
        root.listFiles().orEmpty().forEach { it.deleteRecursively() }
        projects = emptyList()
        purchased = false
        week = ""
        counted = emptySet()
        asked = false
        save()
    }

    private val main = Handler(Looper.getMainLooper())
    private val pending = LinkedHashMap<String, Project>()
    private val writing = Runnable { flush() }

    private fun save() {
        val o = JSONObject()
            .put("pro", purchased)
            .put("week", week)
            .put("asked", asked)
            .put("counted", JSONArray(counted.toList()))
        runCatching { file.writeText(o.toString()) }
    }

    private fun write(p: Project) {
        val o = JSONObject()
            .put("id", p.id)
            .put("made", p.made)
            .put("name", p.name)
            .put("seconds", p.seconds)
            .put("width", p.width)
            .put("height", p.height)
            .put("sourceBytes", p.sourceBytes)
            .put("outputBytes", p.outputBytes)
            .put("outputWidth", p.outputWidth)
            .put("outputHeight", p.outputHeight)
            .put("saved", p.saved)
            .put("sample", p.sample)
            .put("aspect", p.settings.aspect.key)
            .put("rotationDegrees", p.settings.rotationDegrees)
            .put("flipHorizontal", p.settings.flipHorizontal)
            .put("flipVertical", p.settings.flipVertical)
            .put("zoom", p.settings.zoom.toDouble())
            .put("panX", p.settings.panX.toDouble())
            .put("panY", p.settings.panY.toDouble())
            .put("muteAudio", p.settings.muteAudio)
        runCatching { File(folder(p.id), "project.json").writeText(o.toString()) }
    }

    private fun read(folder: File): Project {
        val o = JSONObject(File(folder, "project.json").readText())
        val settings = CropSettings(
            aspect = CropAspect.fromKey(o.optString("aspect", "square1x1")),
            rotationDegrees = CropModel.normalizedRotation(o.optInt("rotationDegrees", 0)),
            flipHorizontal = o.optBoolean("flipHorizontal", false),
            flipVertical = o.optBoolean("flipVertical", false),
            zoom = o.optDouble("zoom", 1.0).toFloat().coerceIn(1f, 2.5f),
            panX = o.optDouble("panX", 0.0).toFloat().coerceIn(-1f, 1f),
            panY = o.optDouble("panY", 0.0).toFloat().coerceIn(-1f, 1f),
            muteAudio = o.optBoolean("muteAudio", false),
        )
        return Project(
            id = o.getString("id"),
            made = o.optLong("made", System.currentTimeMillis()),
            name = o.optString("name").takeIf { it.isNotEmpty() && it != "null" },
            settings = settings,
            seconds = o.optDouble("seconds", 0.0),
            width = o.optInt("width", 0),
            height = o.optInt("height", 0),
            sourceBytes = o.optLong("sourceBytes", 0L),
            outputBytes = o.optLong("outputBytes", 0L),
            outputWidth = o.optInt("outputWidth", 0),
            outputHeight = o.optInt("outputHeight", 0),
            saved = o.optBoolean("saved", false),
            sample = o.optBoolean("sample", false),
        )
    }

    private fun JSONArray?.strings(): List<String> =
        if (this == null) emptyList() else (0 until length()).map { optString(it) }

    companion object {
        private const val ORIGINAL = "original.mp4"
        const val FREE_PER_WEEK = 1
        @Volatile private var one: Library? = null
        fun of(context: Context): Library = one ?: synchronized(this) { one ?: Library(context.applicationContext).also { one = it } }
    }
}
