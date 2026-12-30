package cc.yapcam.yaptone

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.Calendar
import java.util.UUID

data class Project(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val createdAt: Long = System.currentTimeMillis(),
    val videoFileName: String,
    val durationSeconds: Double,
    val settings: ToneSettings = ToneSettings(),
    val exportedName: String? = null,
    val exportedBytes: Long = 0L,
    val exportedSeconds: Double = 0.0,
    val sample: Boolean = false,
)

class Library private constructor(private val context: Context) {
    enum class Refused { NO_ROOM, UNREADABLE }
    class No(val why: Refused) : Exception(why.name)

    private val root = File(context.filesDir, "projects").apply { mkdirs() }
    private val index = File(root, "index.json")
    private val prefs = context.getSharedPreferences("yaptone", Context.MODE_PRIVATE)

    val projects = mutableStateListOf<Project>()
    private var purchased by mutableStateOf(prefs.getBoolean("pro", false))
    private var reviewUnlocked by mutableStateOf(ReviewAccess.isUnlocked(context))
    val pro: Boolean get() = purchased || reviewUnlocked
    val asked: Boolean get() = prefs.getBoolean("asked", false)

    init { load() }

    fun folder(project: Project): File = File(root, project.id).apply { mkdirs() }
    fun videoFile(project: Project): File = File(folder(project), project.videoFileName)
    fun frameFile(project: Project): File = File(folder(project), "frame.jpg")
    fun exportedFile(project: Project): File? = project.exportedName?.let { File(folder(project), it) }?.takeIf { it.exists() }

    fun own(yes: Boolean) { purchased = yes; prefs.edit().putBoolean("pro", yes).apply() }
    fun grantReviewAccess() { ReviewAccess.setUnlocked(context, true); reviewUnlocked = true }
    fun markAsked() { prefs.edit().putBoolean("asked", true).apply() }

    private fun currentWeekKey(): String {
        val cal = Calendar.getInstance()
        return String.format("%04d-W%02d", cal.get(Calendar.YEAR), cal.get(Calendar.WEEK_OF_YEAR))
    }

    fun maySave(project: Project): Boolean {
        if (pro || project.sample) return true
        val week = prefs.getString("week", "") ?: ""
        if (week != currentWeekKey()) return true
        val savedIds = prefs.getStringSet("week_ids", emptySet()) ?: emptySet()
        return savedIds.contains(project.id) || savedIds.isEmpty()
    }

    fun recordSaved(project: Project) {
        if (pro || project.sample) return
        val wk = currentWeekKey()
        val prevWk = prefs.getString("week", "") ?: ""
        val set = if (prevWk == wk) (prefs.getStringSet("week_ids", emptySet()) ?: emptySet()).toMutableSet() else mutableSetOf()
        set.add(project.id)
        prefs.edit().putString("week", wk).putStringSet("week_ids", set).apply()
    }

    suspend fun addVideo(uri: Uri, name: String? = null, sample: Boolean = false): Project = withContext(Dispatchers.IO) {
        if (root.usableSpace < 32L * 1024L * 1024L) throw No(Refused.NO_ROOM)
        val id = UUID.randomUUID().toString()
        val dir = File(root, id).apply { mkdirs() }
        val dst = File(dir, "source.mp4")
        val copied = runCatching {
            if (uri.scheme == "android.resource") {
                context.resources.openRawResource(R.raw.sample).use { input ->
                    FileOutputStream(dst).use { out -> input.copyTo(out) }
                }
            } else {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(dst).use { out -> input.copyTo(out) }
                } ?: error("no stream")
            }
        }.isSuccess
        if (!copied || !dst.exists() || dst.length() == 0L) {
            dir.deleteRecursively()
            throw No(Refused.UNREADABLE)
        }

        val mmr = MediaMetadataRetriever()
        var durSec = 4.0
        try {
            mmr.setDataSource(dst.absolutePath)
            val durMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 4000L
            durSec = (durMs / 1000.0).coerceAtLeast(0.5)
            val frame = mmr.getFrameAtTime(minOf(1_000_000L, durMs * 300L), MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            if (frame != null) {
                FileOutputStream(File(dir, "frame.jpg")).use { out -> frame.compress(Bitmap.CompressFormat.JPEG, 86, out) }
                frame.recycle()
            }
        } catch (_: Throwable) {
            dir.deleteRecursively()
            throw No(Refused.UNREADABLE)
        } finally {
            runCatching { mmr.release() }
        }

        val project = Project(
            id = id,
            title = name ?: context.getString(R.string.video_default),
            videoFileName = "source.mp4",
            durationSeconds = durSec,
            sample = sample,
        )
        withContext(Dispatchers.Main) {
            projects.add(0, project)
            flush()
        }
        project
    }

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

    fun shareIntent(file: File): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        return Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    suspend fun saveToGallery(file: File): Boolean = withContext(Dispatchers.IO) {
        val cv = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "Yaptone_${System.currentTimeMillis()}.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Yaptone")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cv) ?: return@withContext false
        try {
            context.contentResolver.openOutputStream(uri)?.use { out ->
                file.inputStream().use { input -> input.copyTo(out) }
            }
            cv.clear()
            cv.put(MediaStore.Video.Media.IS_PENDING, 0)
            context.contentResolver.update(uri, cv, null, null)
            true
        } catch (_: Throwable) {
            context.contentResolver.delete(uri, null, null)
            false
        }
    }

    fun resetForTest() {
        projects.clear()
        root.deleteRecursively()
        root.mkdirs()
        prefs.edit().clear().apply()
        purchased = false
    }

    fun flush() {
        val arr = JSONArray()
        for (p in projects) {
            val s = JSONObject().apply {
                put("look", p.settings.look.key)
                put("exposure", p.settings.exposure)
                put("contrast", p.settings.contrast)
                put("saturation", p.settings.saturation)
                put("warmth", p.settings.warmth)
                put("vignette", p.settings.vignette)
                put("splitCompare", p.settings.splitCompare)
            }
            arr.put(JSONObject().apply {
                put("id", p.id)
                put("title", p.title)
                put("createdAt", p.createdAt)
                put("videoFileName", p.videoFileName)
                put("durationSeconds", p.durationSeconds)
                put("settings", s)
                put("exportedName", p.exportedName)
                put("exportedBytes", p.exportedBytes)
                put("exportedSeconds", p.exportedSeconds)
                put("sample", p.sample)
            })
        }
        runCatching { index.writeText(arr.toString()) }
    }

    private fun load() {
        if (!index.exists()) return
        runCatching {
            val arr = JSONArray(index.readText())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val sObj = o.optJSONObject("settings") ?: JSONObject()
                val settings = ToneSettings(
                    look = ColorLook.fromKey(sObj.optString("look")),
                    exposure = sObj.optDouble("exposure", 0.22),
                    contrast = sObj.optDouble("contrast", 1.10),
                    saturation = sObj.optDouble("saturation", 1.24),
                    warmth = sObj.optDouble("warmth", 0.52),
                    vignette = sObj.optDouble("vignette", 0.18),
                    splitCompare = sObj.optBoolean("splitCompare", true),
                )
                projects.add(Project(
                    id = o.getString("id"),
                    title = o.getString("title"),
                    createdAt = o.optLong("createdAt", System.currentTimeMillis()),
                    videoFileName = o.getString("videoFileName"),
                    durationSeconds = o.optDouble("durationSeconds", 4.0),
                    settings = settings,
                    exportedName = o.optString("exportedName").ifEmpty { null },
                    exportedBytes = o.optLong("exportedBytes", 0L),
                    exportedSeconds = o.optDouble("exportedSeconds", 0.0),
                    sample = o.optBoolean("sample", false),
                ))
            }
        }
    }

    companion object {
        @Volatile private var one: Library? = null
        fun of(context: Context): Library = one ?: synchronized(this) { one ?: Library(context.applicationContext).also { one = it } }
    }
}
