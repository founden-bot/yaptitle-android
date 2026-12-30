package cc.yapcam.yapjoin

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
    val clips: List<ClipItem> = emptyList(),
    val settings: JoinSettings = JoinSettings(),
    val outputBytes: Long = 0L,
    val outputDuration: Double = 0.0,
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
            val one = runCatching { read(folder) }.getOrNull()?.takeIf { it.clips.isNotEmpty() && File(folder, it.clips.first().fileName).exists() }
            if (one == null) folder.deleteRecursively()
            one
        }.sortedByDescending { it.made }
    }

    fun folder(id: String) = File(root, id)
    fun clipFile(project: Project, clip: ClipItem) = File(folder(project.id), clip.fileName)
    fun clipThumb(project: Project, clip: ClipItem) = File(folder(project.id), clip.thumbName)
    fun merged(project: Project) = File(folder(project.id), "merged.mp4")
    fun cover(project: Project): File = project.clips.firstOrNull()?.let { clipThumb(project, it) } ?: File(folder(project.id), "cover.jpg")

    enum class Refused { UNREADABLE, NO_ROOM }
    class No(val why: Refused) : Exception(why.name)

    private fun importOne(from: Uri, folder: File, titleOverride: String?): ClipItem {
        val clipId = UUID.randomUUID().toString()
        val fileName = "clip-$clipId.mp4"
        val thumbName = "thumb-$clipId.jpg"
        val copy = File(folder, fileName)
        val size = runCatching { context.contentResolver.openAssetFileDescriptor(from, "r")?.use { it.length } }.getOrNull() ?: 0L
        if (size > 0 && context.filesDir.usableSpace < size * 2 + 50_000_000) throw No(Refused.NO_ROOM)
        (context.contentResolver.openInputStream(from) ?: throw No(Refused.UNREADABLE)).use { input ->
            copy.outputStream().use { input.copyTo(it, 1 shl 18) }
        }
        val bytes = copy.length()
        val facts = MediaMetadataRetriever()
        return try {
            facts.setDataSource(copy.path)
            val seconds = (facts.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) / 1000.0
            val wide = facts.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val high = facts.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val turned = (facts.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0) % 180 != 0
            val w = if (turned) high else wide
            val h = if (turned) wide else high
            if (seconds <= 0.05 || w <= 0 || h <= 0) throw No(Refused.UNREADABLE)
            val share = 480.0 / maxOf(wide, high)
            facts.getScaledFrameAtTime(
                (minOf(0.8, seconds / 3.0) * 1e6).toLong(),
                MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                (wide * share).toInt().coerceAtLeast(1),
                (high * share).toInt().coerceAtLeast(1),
            )?.let { bmp ->
                File(folder, thumbName).outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 82, it) }
                bmp.recycle()
            }
            ClipItem(
                id = clipId,
                title = titleOverride ?: context.getString(R.string.video_default),
                fileName = fileName,
                thumbName = thumbName,
                seconds = seconds,
                width = w,
                height = h,
                bytes = bytes,
            )
        } finally {
            facts.release()
        }
    }

    suspend fun add(
        from: List<Uri>,
        name: String? = null,
        clipTitles: List<String>? = null,
        sample: Boolean = false,
    ): Project = withContext(Dispatchers.IO) {
        val id = UUID.randomUUID().toString()
        val folder = folder(id).apply { mkdirs() }
        try {
            val clips = from.mapIndexed { idx, uri ->
                val t = clipTitles?.getOrNull(idx) ?: "${context.getString(R.string.clip_word)} ${idx + 1}"
                importOne(uri, folder, t)
            }
            if (clips.isEmpty()) throw No(Refused.UNREADABLE)
            val project = Project(id = id, name = name, clips = clips, sample = sample)
            write(project)
            withContext(Dispatchers.Main) { projects = listOf(project) + projects; save() }
            project
        } catch (e: Throwable) {
            folder.deleteRecursively()
            throw if (e is No || e is kotlinx.coroutines.CancellationException) e else No(Refused.UNREADABLE)
        }
    }

    suspend fun append(project: Project, from: List<Uri>): Project = withContext(Dispatchers.IO) {
        val folder = folder(project.id).apply { mkdirs() }
        val startIdx = project.clips.size
        val added = from.mapIndexed { idx, uri ->
            importOne(uri, folder, "${context.getString(R.string.clip_word)} ${startIdx + idx + 1}")
        }
        val updated = project.copy(clips = project.clips + added, outputBytes = 0L, outputDuration = 0.0)
        write(updated)
        withContext(Dispatchers.Main) { keep(updated) }
        updated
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
        val arr = JSONArray()
        p.clips.forEach { c ->
            arr.put(
                JSONObject()
                    .put("id", c.id)
                    .put("title", c.title)
                    .put("fileName", c.fileName)
                    .put("thumbName", c.thumbName)
                    .put("seconds", c.seconds)
                    .put("width", c.width)
                    .put("height", c.height)
                    .put("bytes", c.bytes)
                    .put("muted", c.muted),
            )
        }
        val o = JSONObject()
            .put("id", p.id)
            .put("made", p.made)
            .put("name", p.name)
            .put("clips", arr)
            .put("aspect", p.settings.aspect.key)
            .put("transition", p.settings.transition.key)
            .put("outputBytes", p.outputBytes)
            .put("outputDuration", p.outputDuration)
            .put("saved", p.saved)
            .put("sample", p.sample)
        runCatching { File(folder(p.id), "project.json").writeText(o.toString()) }
    }

    private fun read(folder: File): Project {
        val o = JSONObject(File(folder, "project.json").readText())
        val arr = o.optJSONArray("clips") ?: JSONArray()
        val clips = (0 until arr.length()).map { i ->
            val c = arr.getJSONObject(i)
            ClipItem(
                id = c.getString("id"),
                title = c.optString("title", "Clip"),
                fileName = c.getString("fileName"),
                thumbName = c.optString("thumbName", "cover.jpg"),
                seconds = c.optDouble("seconds", 0.0),
                width = c.optInt("width", 1080),
                height = c.optInt("height", 1920),
                bytes = c.optLong("bytes", 0L),
                muted = c.optBoolean("muted", false),
            )
        }
        val settings = JoinSettings(
            aspect = JoinAspect.fromKey(o.optString("aspect", "matchFirst")),
            transition = JoinTransition.fromKey(o.optString("transition", "cut")),
        )
        return Project(
            id = o.getString("id"),
            made = o.optLong("made", System.currentTimeMillis()),
            name = o.optString("name").takeIf { it.isNotEmpty() && it != "null" },
            clips = clips,
            settings = settings,
            outputBytes = o.optLong("outputBytes", 0L),
            outputDuration = o.optDouble("outputDuration", 0.0),
            saved = o.optBoolean("saved", false),
            sample = o.optBoolean("sample", false),
        )
    }

    private fun JSONArray?.strings(): List<String> =
        if (this == null) emptyList() else (0 until length()).map { optString(it) }

    companion object {
        const val FREE_PER_WEEK = 1
        @Volatile private var one: Library? = null
        fun of(context: Context): Library = one ?: synchronized(this) { one ?: Library(context.applicationContext).also { one = it } }
    }
}
