package cc.yapcam.yapmark

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.StatFs
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDate
import java.time.temporal.WeekFields
import java.util.Locale
import java.util.UUID

data class Project(
    val id: String,
    val title: String,
    val seconds: Double,
    val width: Int,
    val height: Int,
    val sourceBytes: Long,
    val renderedBytes: Long? = null,
    val hasLogo: Boolean = false,
    val sample: Boolean = false,
    val settings: MarkSettings = MarkSettings(),
)

class Library private constructor(private val context: Context) {
    enum class Refused { NO_ROOM, UNREADABLE }
    class No(val why: Refused) : Exception(why.name)

    private val root = File(context.filesDir, "projects").apply { mkdirs() }
    private val prefs = context.getSharedPreferences("yapmark", Context.MODE_PRIVATE)
    val projects = mutableStateListOf<Project>()
    private var purchased by mutableStateOf(prefs.getBoolean("pro", false))
    private var reviewUnlocked by mutableStateOf(ReviewAccess.isUnlocked(context))
    val pro: Boolean get() = purchased || reviewUnlocked
    var asked by mutableStateOf(prefs.getBoolean("asked", false))
        private set

    init { load() }

    fun folder(project: Project): File = File(root, project.id).apply { mkdirs() }
    fun sourceFile(project: Project): File = File(folder(project), "source.mp4")
    fun renderedFile(project: Project): File = File(folder(project), "marked.mp4")
    fun logoFile(project: Project): File = File(folder(project), "logo.png")
    fun thumbFile(project: Project): File = File(folder(project), "thumb.jpg")

    fun logoBitmap(project: Project): Bitmap? {
        val f = logoFile(project)
        return if (f.exists()) BitmapFactory.decodeFile(f.absolutePath) else null
    }

    fun saveLogo(project: Project, bitmap: Bitmap): Project {
        FileOutputStream(logoFile(project)).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val updated = project.copy(hasLogo = true, settings = project.settings.copy(kind = MarkKind.LOGO))
        update(updated)
        return updated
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
        prefs.edit().putBoolean("asked", true).apply()
    }

    private fun weekKey(): String {
        val now = LocalDate.now()
        val wf = WeekFields.of(Locale.getDefault())
        return "%04d-W%02d".format(now.get(wf.weekBasedYear()), now.get(wf.weekOfWeekBasedYear()))
    }

    fun maySave(project: Project): Boolean {
        if (pro || project.sample) return true
        val wk = weekKey()
        if (prefs.getString("week", "") != wk) return true
        val saved = prefs.getStringSet("week_ids", emptySet()).orEmpty()
        return project.id in saved || saved.isEmpty()
    }

    fun recordSave(project: Project) {
        if (pro || project.sample) return
        val wk = weekKey()
        val cur = if (prefs.getString("week", "") == wk) prefs.getStringSet("week_ids", emptySet()).orEmpty().toMutableSet() else mutableSetOf()
        cur += project.id
        prefs.edit().putString("week", wk).putStringSet("week_ids", cur).apply()
    }

    fun markWeekUsedForTest() {
        prefs.edit().putString("week", weekKey()).putStringSet("week_ids", setOf("test-used-id")).apply()
    }

    fun resetForTest() {
        purchased = false
        asked = false
        prefs.edit().clear().commit()
        projects.clear()
        root.listFiles()?.forEach { it.deleteRecursively() }
    }

    suspend fun add(uri: Uri, name: String? = null, sample: Boolean = false): Project = withContext(Dispatchers.IO) {
        if (StatFs(root.absolutePath).availableBytes < 40L * 1024L * 1024L) throw No(Refused.NO_ROOM)
        val id = UUID.randomUUID().toString()
        val dir = File(root, id).apply { mkdirs() }
        val src = File(dir, "source.mp4")
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(src).use { input.copyTo(it) }
            } ?: throw No(Refused.UNREADABLE)

            val mmr = MediaMetadataRetriever()
            var durationSec = 4.0
            var w = 1080
            var h = 1920
            try {
                mmr.setDataSource(src.absolutePath)
                durationSec = maxOf(0.5, (mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 4000L) / 1000.0)
                val rw = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 1080
                val rh = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 1920
                val rot = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                if (rot == 90 || rot == 270) { w = rh; h = rw } else { w = rw; h = rh }
                mmr.getFrameAtTime(300_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { bmp ->
                    FileOutputStream(File(dir, "thumb.jpg")).use { bmp.compress(Bitmap.CompressFormat.JPEG, 80, it) }
                    bmp.recycle()
                }
            } finally {
                runCatching { mmr.release() }
            }

            val resolvedTitle = name ?: queryDisplayName(uri)?.substringBeforeLast('.') ?: context.getString(if (sample) R.string.sample else R.string.video_default)
            val project = Project(
                id = id,
                title = resolvedTitle,
                seconds = durationSec,
                width = w,
                height = h,
                sourceBytes = src.length(),
                sample = sample,
            )
            withContext(Dispatchers.Main) {
                projects.add(0, project)
                flush()
            }
            project
        } catch (e: No) {
            dir.deleteRecursively()
            throw e
        } catch (_: Throwable) {
            dir.deleteRecursively()
            throw No(Refused.UNREADABLE)
        }
    }

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    fun update(project: Project) {
        val i = projects.indexOfFirst { it.id == project.id }
        if (i >= 0) projects[i] = project else projects.add(0, project)
        flush()
    }

    fun remove(project: Project) {
        projects.removeAll { it.id == project.id }
        folder(project).deleteRecursively()
        flush()
    }

    fun flush() {
        val arr = JSONArray()
        for (p in projects) {
            arr.put(JSONObject().apply {
                put("id", p.id)
                put("title", p.title)
                put("seconds", p.seconds)
                put("width", p.width)
                put("height", p.height)
                put("sourceBytes", p.sourceBytes)
                p.renderedBytes?.let { put("renderedBytes", it) }
                put("hasLogo", p.hasLogo)
                put("sample", p.sample)
                put("kind", p.settings.kind.id)
                put("text", p.settings.text)
                put("style", p.settings.style.id)
                put("position", p.settings.position.id)
                put("color", p.settings.color.id)
                put("opacity", p.settings.opacity.toDouble())
                put("scale", p.settings.scale.toDouble())
            })
        }
        File(root, "index.json").writeText(arr.toString())
    }

    private fun load() {
        val f = File(root, "index.json")
        if (!f.exists()) return
        runCatching {
            val arr = JSONArray(f.readText())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val p = Project(
                    id = o.getString("id"),
                    title = o.optString("title", "Video"),
                    seconds = o.optDouble("seconds", 4.0),
                    width = o.optInt("width", 1080),
                    height = o.optInt("height", 1920),
                    sourceBytes = o.optLong("sourceBytes", 0L),
                    renderedBytes = if (o.has("renderedBytes")) o.optLong("renderedBytes") else null,
                    hasLogo = o.optBoolean("hasLogo", false),
                    sample = o.optBoolean("sample", false),
                    settings = MarkSettings(
                        kind = MarkKind.of(o.optString("kind")),
                        text = o.optString("text", "@yapcam"),
                        style = MarkStyle.of(o.optString("style")),
                        position = MarkPosition.of(o.optString("position")),
                        color = MarkColor.of(o.optString("color")),
                        opacity = MarkModel.clampOpacity(o.optDouble("opacity", 0.80).toFloat()),
                        scale = MarkModel.clampScale(o.optDouble("scale", 0.50).toFloat()),
                    ),
                )
                if (sourceFile(p).exists()) projects += p
            }
        }
    }

    companion object {
        @Volatile private var one: Library? = null
        fun of(context: Context): Library = one ?: synchronized(this) { one ?: Library(context.applicationContext).also { one = it } }
    }
}
