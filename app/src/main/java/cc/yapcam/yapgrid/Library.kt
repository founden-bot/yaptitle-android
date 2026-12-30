package cc.yapcam.yapgrid

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.StatFs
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
    val clipNames: List<String>,
    val seconds: Double,
    val outputBytes: Long = 0L,
    val savedCount: Int = 0,
    val sample: Boolean = false,
    val settings: GridSettings = GridSettings(),
)

class Library private constructor(private val context: Context) {
    enum class Refused { NO_ROOM, UNREADABLE }
    class No(val why: Refused) : Exception(why.name)

    private val root = File(context.filesDir, "yapgrid").apply { mkdirs() }
    private val indexFile = File(root, "projects.json")
    private val prefs = context.getSharedPreferences("yapgrid_state", Context.MODE_PRIVATE)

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
    fun clipFiles(project: Project): List<File> = project.clipNames.map { File(folder(project), it) }.filter { it.exists() }
    fun output(project: Project): File = File(folder(project), "collage.mp4")
    fun thumb(project: Project, slot: Int = 0): File {
        val f = File(folder(project), "thumb-$slot.jpg")
        return if (f.exists()) f else File(folder(project), "thumb-0.jpg")
    }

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

    suspend fun addCollage(uris: List<Uri>, name: String? = null, sample: Boolean = false): Project = withContext(Dispatchers.IO) {
        if (uris.isEmpty()) throw No(Refused.UNREADABLE)
        val stat = StatFs(root.absolutePath)
        if (stat.availableBytes < 40L * 1024L * 1024L) throw No(Refused.NO_ROOM)

        val id = UUID.randomUUID().toString()
        val dir = File(root, id).apply { mkdirs() }
        val names = ArrayList<String>()
        var minDuration = Double.MAX_VALUE

        try {
            for ((idx, uri) in uris.take(4).withIndex()) {
                val clipName = "clip-$idx.mp4"
                val dst = File(dir, clipName)
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(dst).use { out -> input.copyTo(out) }
                } ?: throw No(Refused.UNREADABLE)

                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(dst.absolutePath)
                    val durMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 4000L
                    val sec = (durMs / 1000.0).coerceAtLeast(0.4)
                    if (sec < minDuration) minDuration = sec

                    val bmp = retriever.getFrameAtTime(minOf(800_000L, (sec * 200_000.0).toLong()), MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    if (bmp != null) {
                        val scaled = Bitmap.createScaledBitmap(bmp, 240, 240, true)
                        FileOutputStream(File(dir, "thumb-$idx.jpg")).use { fos ->
                            scaled.compress(Bitmap.CompressFormat.JPEG, 82, fos)
                        }
                        if (scaled !== bmp) scaled.recycle()
                        bmp.recycle()
                    }
                } finally {
                    runCatching { retriever.release() }
                }
                names.add(clipName)
            }
        } catch (e: No) {
            dir.deleteRecursively()
            throw e
        } catch (_: Throwable) {
            dir.deleteRecursively()
            throw No(Refused.UNREADABLE)
        }

        val defaultLayout = when {
            names.size >= 4 -> GridLayout.QUAD
            names.size == 3 -> GridLayout.TRIPLE
            else -> GridLayout.SIDE_BY_SIDE
        }
        val resolvedName = name ?: if (sample) context.getString(R.string.sample) else context.getString(R.string.video_default)
        val project = Project(
            id = id,
            title = resolvedName,
            createdMs = System.currentTimeMillis(),
            clipNames = names,
            seconds = if (minDuration == Double.MAX_VALUE) 4.0 else minDuration,
            sample = sample,
            settings = GridSettings(layout = defaultLayout),
        )
        withContext(Dispatchers.Main) {
            projects = listOf(project) + projects
            flush()
        }
        project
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
                put("clipNames", JSONArray(p.clipNames))
                put("seconds", p.seconds)
                put("outputBytes", p.outputBytes)
                put("savedCount", p.savedCount)
                put("sample", p.sample)
                put("layout", p.settings.layout.key)
                put("aspect", p.settings.aspect.key)
                put("audio", p.settings.audio.key)
                put("spacing", p.settings.spacing.toDouble())
                put("cornerRadius", p.settings.cornerRadius.toDouble())
                put("frameColor", p.settings.frameColor.key)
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
                val clipsArr = o.optJSONArray("clipNames") ?: JSONArray()
                val clips = ArrayList<String>(clipsArr.length())
                for (j in 0 until clipsArr.length()) clips.add(clipsArr.getString(j))
                val p = Project(
                    id = o.getString("id"),
                    title = o.optString("title", "Video collage"),
                    createdMs = o.optLong("createdMs", 0L),
                    clipNames = clips,
                    seconds = o.optDouble("seconds", 4.0),
                    outputBytes = o.optLong("outputBytes", 0L),
                    savedCount = o.optInt("savedCount", 0),
                    sample = o.optBoolean("sample", false),
                    settings = GridSettings(
                        layout = GridLayout.fromKey(o.optString("layout", "sideBySide")),
                        aspect = GridAspect.fromKey(o.optString("aspect", "portrait")),
                        audio = GridAudioMix.fromKey(o.optString("audio", "all")),
                        spacing = o.optDouble("spacing", 8.0).toFloat(),
                        cornerRadius = o.optDouble("cornerRadius", 14.0).toFloat(),
                        frameColor = GridFrameColor.fromKey(o.optString("frameColor", "dark")),
                    ),
                )
                if (clipFiles(p).isNotEmpty()) out.add(p)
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
