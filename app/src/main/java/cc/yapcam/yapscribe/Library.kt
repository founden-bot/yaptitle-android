package cc.yapcam.yapscribe

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
    val mediaName: String,
    val isAudioOnly: Boolean,
    val isSample: Boolean,
    val seconds: Double,
    val language: String,
    val segments: List<TranscriptSegment>,
    val createdAt: Long,
) {
    val wordCount: Int get() = ScribeModel.wordCount(segments)
    val previewText: String get() = segments.joinToString(" ") { it.text }.trim().ifEmpty { title }
}

class Library private constructor(private val context: Context) {
    private val root = File(context.filesDir, "projects").apply { mkdirs() }
    private val prefs = context.getSharedPreferences("yapscribe", Context.MODE_PRIVATE)

    var projects by mutableStateOf(loadAll())
        private set
    private var purchased by mutableStateOf(prefs.getBoolean("pro", false))
    private var reviewUnlocked by mutableStateOf(ReviewAccess.isUnlocked(context))
    val pro: Boolean get() = purchased || reviewUnlocked

    fun own(yes: Boolean) {
        purchased = yes
        prefs.edit().putBoolean("pro", yes).apply()
    }

    fun grantReviewAccess() {
        ReviewAccess.setUnlocked(context, true)
        reviewUnlocked = true
    }

    private fun weekKey(): String {
        val now = LocalDate.now()
        val wf = WeekFields.ISO
        return "${now.get(wf.weekBasedYear())}-W${now.get(wf.weekOfWeekBasedYear())}"
    }

    fun mayExport(project: Project): Boolean {
        if (pro || project.isSample) return true
        val wk = prefs.getString("free_week", "")
        if (wk != weekKey()) return true
        val used = prefs.getStringSet("free_ids", emptySet()).orEmpty()
        return project.id in used || used.isEmpty()
    }

    fun recordExport(project: Project) {
        if (pro || project.isSample) return
        val wk = weekKey()
        val current = if (prefs.getString("free_week", "") == wk) prefs.getStringSet("free_ids", emptySet()).orEmpty().toMutableSet() else mutableSetOf()
        current += project.id
        prefs.edit().putString("free_week", wk).putStringSet("free_ids", current).apply()
    }

    fun resetWeekForTest(used: Boolean) {
        if (used) prefs.edit().putString("free_week", weekKey()).putStringSet("free_ids", setOf("other-project")).apply()
        else prefs.edit().remove("free_week").remove("free_ids").apply()
    }

    fun clearAll() {
        root.listFiles()?.forEach { it.deleteRecursively() }
        projects = emptyList()
    }

    fun folder(project: Project) = File(root, project.id).apply { mkdirs() }
    fun mediaFile(project: Project) = File(folder(project), project.mediaName)
    fun thumbFile(project: Project) = File(folder(project), "thumb.jpg")

    fun save(project: Project) {
        val dir = folder(project)
        val obj = JSONObject().apply {
            put("id", project.id)
            put("title", project.title)
            put("mediaName", project.mediaName)
            put("isAudioOnly", project.isAudioOnly)
            put("isSample", project.isSample)
            put("seconds", project.seconds)
            put("language", project.language)
            put("createdAt", project.createdAt)
            put("segments", JSONArray().apply {
                for (s in project.segments) {
                    put(JSONObject().apply {
                        put("id", s.id)
                        put("start", s.start)
                        put("end", s.end)
                        put("text", s.text)
                    })
                }
            })
        }
        File(dir, "project.json").writeText(obj.toString())
        projects = (listOf(project) + projects.filterNot { it.id == project.id }).sortedByDescending { it.createdAt }
    }

    fun remove(project: Project) {
        folder(project).deleteRecursively()
        projects = projects.filterNot { it.id == project.id }
    }

    fun addSample(): Project {
        val id = UUID.randomUUID().toString()
        val dir = File(root, id).apply { mkdirs() }
        val file = File(dir, "media.mp4")
        context.resources.openRawResource(R.raw.sample).use { input ->
            FileOutputStream(file).use { out -> input.copyTo(out) }
        }
        return finishImport(id, dir, file, context.getString(R.string.sample), isSample = true)
    }

    fun addFromUri(uri: Uri): Project {
        val id = UUID.randomUUID().toString()
        val dir = File(root, id).apply { mkdirs() }
        val displayName = queryName(uri)
        val ext = displayName?.substringAfterLast('.', "")?.lowercase(Locale.ROOT)?.takeIf { it.length in 2..5 } ?: "mp4"
        val file = File(dir, "media.$ext")
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(file).use { out -> input.copyTo(out) }
        } ?: error("unreadable")
        val title = displayName?.substringBeforeLast('.')?.takeIf { it.isNotBlank() } ?: context.getString(R.string.recording_default)
        return finishImport(id, dir, file, title, isSample = false)
    }

    private fun queryName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    private fun finishImport(id: String, dir: File, file: File, title: String, isSample: Boolean): Project {
        var seconds = 0.0
        var isAudioOnly = false
        val mmr = MediaMetadataRetriever()
        runCatching {
            mmr.setDataSource(file.absolutePath)
            seconds = (mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) / 1000.0
            val hasVideo = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == "yes"
            isAudioOnly = !hasVideo
            if (hasVideo) {
                mmr.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { bmp ->
                    FileOutputStream(File(dir, "thumb.jpg")).use { bmp.compress(Bitmap.CompressFormat.JPEG, 82, it) }
                    bmp.recycle()
                }
            }
        }
        runCatching { mmr.release() }
        val lang = prefs.getString("language", null) ?: Speech.usual(context)
        val project = Project(
            id = id,
            title = title,
            mediaName = file.name,
            isAudioOnly = isAudioOnly,
            isSample = isSample,
            seconds = seconds,
            language = lang,
            segments = emptyList(),
            createdAt = System.currentTimeMillis(),
        )
        save(project)
        return project
    }

    private fun loadAll(): List<Project> = root.listFiles().orEmpty().mapNotNull { dir ->
        val meta = File(dir, "project.json")
        if (!meta.isFile) return@mapNotNull null
        runCatching {
            val o = JSONObject(meta.readText())
            val arr = o.optJSONArray("segments") ?: JSONArray()
            val segs = (0 until arr.length()).map { i ->
                val s = arr.getJSONObject(i)
                TranscriptSegment(s.getString("id"), s.getDouble("start"), s.getDouble("end"), s.getString("text"))
            }
            Project(
                id = o.getString("id"),
                title = o.getString("title"),
                mediaName = o.getString("mediaName"),
                isAudioOnly = o.optBoolean("isAudioOnly", false),
                isSample = o.optBoolean("isSample", false),
                seconds = o.optDouble("seconds", 0.0),
                language = o.optString("language", "en"),
                segments = segs,
                createdAt = o.optLong("createdAt", 0L),
            )
        }.getOrNull()
    }.sortedByDescending { it.createdAt }

    companion object {
        @Volatile private var one: Library? = null
        fun of(context: Context): Library = one ?: synchronized(this) { one ?: Library(context.applicationContext).also { one = it } }
    }
}
