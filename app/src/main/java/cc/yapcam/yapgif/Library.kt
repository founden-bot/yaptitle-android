package cc.yapcam.yapgif

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.StatFs
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class Project(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "Video clip",
    val videoName: String = "source.mp4",
    val thumbName: String = "thumb.jpg",
    val seconds: Double = 0.0,
    val width: Int = 720,
    val height: Int = 1280,
    val sourceBytes: Long = 0L,
    val sample: Boolean = false,
    val settings: GifSettings = GifSettings(),
    val outputBytes: Long = 0L,
    val outputFrames: Int = 0,
    val saved: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
)

class Library private constructor(private val context: Context) {
    enum class Refused { NO_ROOM, UNREADABLE }
    class No(val why: Refused) : Exception(why.name)

    private val prefs = context.getSharedPreferences("yapgif", Context.MODE_PRIVATE)
    private val root = File(context.filesDir, "projects").apply { mkdirs() }
    private val indexFile = File(context.filesDir, "projects.json")

    var projects by mutableStateOf<List<Project>>(emptyList())
        private set
    private var purchased by mutableStateOf(prefs.getBoolean("pro", false))
    private var reviewUnlocked by mutableStateOf(ReviewAccess.isUnlocked(context))
    val pro: Boolean get() = purchased || reviewUnlocked
    var asked by mutableStateOf(prefs.getBoolean("asked", false))
        private set

    init { load() }

    fun own(value: Boolean) { purchased = value; prefs.edit().putBoolean("pro", value).apply() }
    fun grantReviewAccess() { ReviewAccess.setUnlocked(context, true); reviewUnlocked = true }
    fun markAsked() { asked = true; prefs.edit().putBoolean("asked", true).apply() }

    fun resetForTest() {
        root.deleteRecursively(); root.mkdirs()
        indexFile.delete()
        prefs.edit().clear().apply()
        projects = emptyList()
        purchased = false
        asked = false
    }

    fun folder(p: Project) = File(root, p.id).apply { mkdirs() }
    fun original(p: Project) = File(folder(p), p.videoName)
    fun rendered(p: Project) = File(folder(p), "output.gif")
    fun thumb(p: Project) = File(folder(p), p.thumbName)

    fun maySave(p: Project): Boolean {
        if (pro || p.sample || p.saved) return true
        val weekAgo = System.currentTimeMillis() - 7L * 24L * 3600L * 1000L
        val last = prefs.getLong("free_saved_at", 0L)
        return last < weekAgo
    }

    fun countSaved(p: Project) {
        if (!pro && !p.sample) {
            prefs.edit().putLong("free_saved_at", System.currentTimeMillis()).apply()
        }
    }

    fun keep(p: Project) {
        val list = projects.toMutableList()
        val idx = list.indexOfFirst { it.id == p.id }
        if (idx >= 0) list[idx] = p else list.add(0, p)
        projects = list
        flush()
    }

    fun remove(p: Project) {
        folder(p).deleteRecursively()
        projects = projects.filterNot { it.id == p.id }
        flush()
    }

    fun flush() {
        val arr = JSONArray()
        projects.forEach { p ->
            arr.put(JSONObject().apply {
                put("id", p.id); put("title", p.title); put("videoName", p.videoName); put("thumbName", p.thumbName)
                put("seconds", p.seconds); put("width", p.width); put("height", p.height); put("sourceBytes", p.sourceBytes)
                put("sample", p.sample)
                put("startSeconds", p.settings.startSeconds); put("endSeconds", p.settings.endSeconds)
                put("fps", p.settings.fps); put("maxDimension", p.settings.maxDimension)
                put("speed", p.settings.speed); put("loopMode", p.settings.loopMode.key)
                put("outputBytes", p.outputBytes); put("outputFrames", p.outputFrames)
                put("saved", p.saved); put("createdAt", p.createdAt)
            })
        }
        runCatching { indexFile.writeText(arr.toString()) }
    }

    private fun load() {
        if (!indexFile.exists()) return
        runCatching {
            val arr = JSONArray(indexFile.readText())
            projects = (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                Project(
                    id = o.getString("id"),
                    title = o.optString("title", "Video clip"),
                    videoName = o.optString("videoName", "source.mp4"),
                    thumbName = o.optString("thumbName", "thumb.jpg"),
                    seconds = o.optDouble("seconds", 0.0),
                    width = o.optInt("width", 720),
                    height = o.optInt("height", 1280),
                    sourceBytes = o.optLong("sourceBytes", 0L),
                    sample = o.optBoolean("sample", false),
                    settings = GifSettings(
                        startSeconds = o.optDouble("startSeconds", 0.0),
                        endSeconds = o.optDouble("endSeconds", 0.0),
                        fps = o.optInt("fps", 15),
                        maxDimension = o.optInt("maxDimension", 480),
                        speed = o.optDouble("speed", 1.0),
                        loopMode = GifLoopMode.of(o.optString("loopMode", "forward")),
                    ),
                    outputBytes = o.optLong("outputBytes", 0L),
                    outputFrames = o.optInt("outputFrames", 0),
                    saved = o.optBoolean("saved", false),
                    createdAt = o.optLong("createdAt", 0L),
                )
            }.filter { original(it).exists() }
        }
    }

    suspend fun add(uri: Uri, name: String? = null, sample: Boolean = false): Project = withContext(Dispatchers.IO) {
        val freeBytes = runCatching { StatFs(context.filesDir.path).availableBytes }.getOrDefault(Long.MAX_VALUE)
        if (freeBytes < 60L * 1024L * 1024L) throw No(Refused.NO_ROOM)

        val id = UUID.randomUUID().toString()
        val dir = File(root, id).apply { mkdirs() }
        val dest = File(dir, "source.mp4")
        val copied = runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                dest.outputStream().use { output -> input.copyTo(output) }
            } ?: return@runCatching false
            dest.length() > 0L
        }.getOrDefault(false)
        if (!copied) { dir.deleteRecursively(); throw No(Refused.UNREADABLE) }

        val retriever = MediaMetadataRetriever()
        var sec = 0.0; var w = 720; var h = 1280
        try {
            retriever.setDataSource(dest.path)
            sec = (retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) / 1000.0
            val rawW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 720
            val rawH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 1280
            val rot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (rot % 180 != 0) { w = rawH; h = rawW } else { w = rawW; h = rawH }
            val bmp = retriever.getFrameAtTime((minOf(0.8, sec * 0.25) * 1_000_000.0).toLong())
            if (bmp != null) {
                File(dir, "thumb.jpg").outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 82, it) }
                bmp.recycle()
            }
        } catch (_: Throwable) {
            dir.deleteRecursively(); throw No(Refused.UNREADABLE)
        } finally {
            runCatching { retriever.release() }
        }
        if (sec <= 0.05) { dir.deleteRecursively(); throw No(Refused.UNREADABLE) }

        val displayTitle = name ?: queryName(uri) ?: if (sample) context.getString(R.string.sample) else context.getString(R.string.video_default)
        val defaultStart = if (sample) minOf(0.6, sec * 0.12) else 0.0
        val defaultEnd = minOf(sec, defaultStart + 2.4)
        val project = Project(
            id = id,
            title = displayTitle.substringBeforeLast('.'),
            seconds = sec,
            width = w,
            height = h,
            sourceBytes = dest.length(),
            sample = sample,
            settings = GifSettings(startSeconds = defaultStart, endSeconds = defaultEnd, fps = 15, maxDimension = 480, speed = 1.0, loopMode = GifLoopMode.Forward),
        )
        withContext(Dispatchers.Main) { keep(project) }
        project
    }

    private fun queryName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    companion object {
        @Volatile private var instance: Library? = null
        fun of(context: Context): Library = instance ?: synchronized(this) {
            instance ?: Library(context.applicationContext).also { instance = it }
        }
    }
}
