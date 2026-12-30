package cc.yapcam.yaprewind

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
import java.io.FileOutputStream
import java.util.Calendar
import java.util.Locale
import java.util.UUID

data class Project(
    val id: String,
    val title: String,
    val createdMs: Long,
    val seconds: Double,
    val width: Int,
    val height: Int,
    val sourceBytes: Long,
    val outputBytes: Long = 0L,
    val savedCount: Int = 0,
    val sample: Boolean = false,
    val settings: RewindSettings = RewindSettings(),
)

class Library private constructor(private val context: Context) {
    enum class Refused { NO_ROOM, UNREADABLE }
    class No(val why: Refused) : Exception(why.name)

    private val root = File(context.filesDir, "yaprewind").apply { mkdirs() }
    private val indexFile = File(root, "projects.json")
    private val prefs = context.getSharedPreferences("yaprewind_state", Context.MODE_PRIVATE)

    var projects by mutableStateOf<List<Project>>(emptyList())
        private set
    private var purchased by mutableStateOf(prefs.getBoolean("pro", false))
    private var reviewUnlocked by mutableStateOf(ReviewAccess.isUnlocked(context))
    val pro: Boolean get() = purchased || reviewUnlocked
    var asked by mutableStateOf(prefs.getBoolean("asked_rating", false))
        private set

    init {
        load()
    }

    fun folder(project: Project): File = File(root, project.id).apply { mkdirs() }
    fun original(project: Project): File = File(folder(project), "source.mp4")
    fun output(project: Project): File = File(folder(project), "reversed.mp4")
    fun thumb(project: Project): File = File(folder(project), "thumb.jpg")

    fun own(yes: Boolean) {
        purchased = yes
        prefs.edit().putBoolean("pro", yes).apply()
    }

    fun grantReviewAccess() {
        ReviewAccess.setUnlocked(context, true)
        reviewUnlocked = true
    }

    fun markAsked() {
        asked = true
        prefs.edit().putBoolean("asked_rating", true).apply()
    }

    private fun weekKey(): String {
        val cal = Calendar.getInstance()
        return String.format(Locale.US, "%04d-W%02d", cal.get(Calendar.YEAR), cal.get(Calendar.WEEK_OF_YEAR))
    }

    fun maySave(project: Project): Boolean {
        if (pro || project.sample) return true
        val wk = weekKey()
        val storedWeek = prefs.getString("free_week", "")
        if (storedWeek != wk) return true
        val usedId = prefs.getString("free_video_id", "") ?: ""
        return usedId.isEmpty() || usedId == project.id
    }

    fun recordSaved(project: Project) {
        if (pro || project.sample) return
        prefs.edit()
            .putString("free_week", weekKey())
            .putString("free_video_id", project.id)
            .apply()
    }

    suspend fun add(uri: Uri, name: String? = null, sample: Boolean = false): Project = withContext(Dispatchers.IO) {
        val stat = StatFs(root.absolutePath)
        if (stat.availableBytes < 40L * 1024L * 1024L) throw No(Refused.NO_ROOM)

        val id = UUID.randomUUID().toString()
        val dir = File(root, id).apply { mkdirs() }
        val dst = File(dir, "source.mp4")
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(dst).use { out -> input.copyTo(out) }
            } ?: throw No(Refused.UNREADABLE)
        } catch (e: No) {
            dir.deleteRecursively()
            throw e
        } catch (_: Throwable) {
            dir.deleteRecursively()
            throw No(Refused.UNREADABLE)
        }

        val retriever = MediaMetadataRetriever()
        var durationSec = 0.0
        var width = 720
        var height = 1280
        try {
            retriever.setDataSource(dst.absolutePath)
            val durMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            durationSec = (durMs / 1000.0).coerceAtLeast(0.3)
            val rawW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 720
            val rawH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 1280
            val rot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (rot == 90 || rot == 270) {
                width = rawH; height = rawW
            } else {
                width = rawW; height = rawH
            }
            val bmp = retriever.getFrameAtTime(minOf(1_000_000L, (durationSec * 200_000.0).toLong()), MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            if (bmp != null) {
                FileOutputStream(File(dir, "thumb.jpg")).use { fos ->
                    bmp.compress(Bitmap.CompressFormat.JPEG, 82, fos)
                }
                bmp.recycle()
            }
        } catch (_: Throwable) {
            dir.deleteRecursively()
            throw No(Refused.UNREADABLE)
        } finally {
            runCatching { retriever.release() }
        }

        val resolvedName = name ?: resolveDisplayName(uri) ?: if (sample) context.getString(R.string.sample) else context.getString(R.string.video_default)
        val project = Project(
            id = id,
            title = resolvedName,
            createdMs = System.currentTimeMillis(),
            seconds = durationSec,
            width = width,
            height = height,
            sourceBytes = dst.length(),
            sample = sample,
            settings = RewindSettings(),
        )
        withContext(Dispatchers.Main) {
            projects = listOf(project) + projects
            flush()
        }
        project
    }

    private fun resolveDisplayName(uri: Uri): String? {
        if (uri.scheme != "content") return null
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0)?.substringBeforeLast('.') else null
            }
        }.getOrNull()
    }

    fun keep(project: Project) {
        val next = projects.toMutableList()
        val i = next.indexOfFirst { it.id == project.id }
        if (i >= 0) next[i] = project else next.add(0, project)
        projects = next
        flush()
    }

    fun remove(project: Project) {
        projects = projects.filterNot { it.id == project.id }
        folder(project).deleteRecursively()
        flush()
    }

    fun resetForTest() {
        projects = emptyList()
        root.listFiles()?.forEach { it.deleteRecursively() }
        prefs.edit().clear().apply()
        purchased = false
        asked = false
    }

    fun flush() {
        val arr = JSONArray()
        for (p in projects) {
            arr.put(JSONObject().apply {
                put("id", p.id)
                put("title", p.title)
                put("createdMs", p.createdMs)
                put("seconds", p.seconds)
                put("width", p.width)
                put("height", p.height)
                put("sourceBytes", p.sourceBytes)
                put("outputBytes", p.outputBytes)
                put("savedCount", p.savedCount)
                put("sample", p.sample)
                put("direction", p.settings.direction.key)
                put("audio", p.settings.audio.key)
                put("speed", p.settings.speed)
                put("startFraction", p.settings.startFraction)
                put("endFraction", p.settings.endFraction)
            })
        }
        runCatching { indexFile.writeText(arr.toString()) }
    }

    private fun load() {
        if (!indexFile.exists()) return
        runCatching {
            val arr = JSONArray(indexFile.readText())
            val out = ArrayList<Project>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val p = Project(
                    id = o.getString("id"),
                    title = o.optString("title", "Video clip"),
                    createdMs = o.optLong("createdMs", 0L),
                    seconds = o.optDouble("seconds", 1.0),
                    width = o.optInt("width", 720),
                    height = o.optInt("height", 1280),
                    sourceBytes = o.optLong("sourceBytes", 0L),
                    outputBytes = o.optLong("outputBytes", 0L),
                    savedCount = o.optInt("savedCount", 0),
                    sample = o.optBoolean("sample", false),
                    settings = RewindSettings(
                        direction = RewindDirection.fromKey(o.optString("direction", "reverse")),
                        audio = RewindAudioMode.fromKey(o.optString("audio", "reverse")),
                        speed = o.optDouble("speed", 1.0),
                        startFraction = o.optDouble("startFraction", 0.0),
                        endFraction = o.optDouble("endFraction", 1.0),
                    ),
                )
                if (original(p).exists()) out.add(p)
            }
            projects = out
        }
    }

    companion object {
        @Volatile private var instance: Library? = null
        fun of(context: Context): Library = instance ?: synchronized(this) {
            instance ?: Library(context.applicationContext).also { instance = it }
        }
    }
}
