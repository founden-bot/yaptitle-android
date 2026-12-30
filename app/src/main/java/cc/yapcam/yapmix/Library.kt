package cc.yapcam.yapmix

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
    val videoName: String,
    val seconds: Double,
    val outputBytes: Long = 0L,
    val savedCount: Int = 0,
    val sample: Boolean = false,
    val settings: MixSettings = MixSettings(),
)

class Library private constructor(private val context: Context) {
    enum class Refused { NO_ROOM, UNREADABLE }
    class No(val why: Refused) : Exception(why.name)

    private val root = File(context.filesDir, "yapmix").apply { mkdirs() }
    private val tracksDir = File(root, "tracks").apply { mkdirs() }
    private val indexFile = File(root, "projects.json")
    private val prefs = context.getSharedPreferences("yapmix_state", Context.MODE_PRIVATE)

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
    fun videoFile(project: Project): File = File(folder(project), project.videoName)
    fun output(project: Project): File = File(folder(project), "mixed.mp4")
    fun thumb(project: Project): File = File(folder(project), "thumb.jpg")

    fun musicFile(project: Project): File {
        val custom = project.settings.customAudioName
        if (custom != null) {
            val f = File(folder(project), custom)
            if (f.exists()) return f
        }
        return builtInTrackFile(project.settings.track)
    }

    fun builtInTrackFile(track: BuiltInTrack): File {
        val out = File(tracksDir, "${track.key}.m4a")
        if (out.exists() && out.length() > 1024) return out
        val rawId = when (track) {
            BuiltInTrack.LOFI -> R.raw.track_lofi
            BuiltInTrack.PULSE -> R.raw.track_pulse
            BuiltInTrack.AMBIENT -> R.raw.track_ambient
            BuiltInTrack.GROOVE -> R.raw.track_groove
        }
        context.resources.openRawResource(rawId).use { input ->
            FileOutputStream(out).use { fos -> input.copyTo(fos) }
        }
        return out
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

    suspend fun addVideo(uri: Uri, name: String? = null, sample: Boolean = false): Project = withContext(Dispatchers.IO) {
        val stat = StatFs(root.absolutePath)
        if (stat.availableBytes < 40L * 1024L * 1024L) throw No(Refused.NO_ROOM)

        val id = UUID.randomUUID().toString()
        val dir = File(root, id).apply { mkdirs() }
        val videoName = "source.mp4"
        val dst = File(dir, videoName)
        var seconds = 4.0

        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(dst).use { out -> input.copyTo(out) }
            } ?: throw No(Refused.UNREADABLE)

            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(dst.absolutePath)
                val durMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 4000L
                seconds = (durMs / 1000.0).coerceAtLeast(0.4)
                val bmp = retriever.getFrameAtTime(minOf(800_000L, (seconds * 200_000.0).toLong()), MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                if (bmp != null) {
                    val scaled = Bitmap.createScaledBitmap(bmp, 320, 320, true)
                    FileOutputStream(File(dir, "thumb.jpg")).use { fos -> scaled.compress(Bitmap.CompressFormat.JPEG, 82, fos) }
                    if (scaled !== bmp) scaled.recycle()
                    bmp.recycle()
                }
            } finally {
                runCatching { retriever.release() }
            }
        } catch (e: No) {
            dir.deleteRecursively()
            throw e
        } catch (_: Throwable) {
            dir.deleteRecursively()
            throw No(Refused.UNREADABLE)
        }

        val resolvedName = name ?: if (sample) context.getString(R.string.sample) else context.getString(R.string.video_default)
        val project = Project(
            id = id,
            title = resolvedName,
            createdMs = System.currentTimeMillis(),
            videoName = videoName,
            seconds = seconds,
            sample = sample,
        )
        withContext(Dispatchers.Main) {
            projects = listOf(project) + projects
            flush()
        }
        project
    }

    suspend fun attachAudio(project: Project, uri: Uri, displayName: String): Project = withContext(Dispatchers.IO) {
        val dir = folder(project)
        val name = "audio-${UUID.randomUUID().toString().take(6)}.m4a"
        val dst = File(dir, name)
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(dst).use { out -> input.copyTo(out) }
        } ?: throw No(Refused.UNREADABLE)

        val retriever = MediaMetadataRetriever()
        val sec = try {
            retriever.setDataSource(dst.absolutePath)
            val durMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 10_000L
            (durMs / 1000.0).coerceAtLeast(1.0)
        } finally {
            runCatching { retriever.release() }
        }

        val updated = project.copy(
            outputBytes = 0L,
            settings = project.settings.copy(
                customAudioName = name,
                customAudioTitle = displayName.substringBeforeLast(".").ifBlank { "Custom audio" },
                customAudioSeconds = sec,
                startSeconds = 0f,
            ),
        )
        output(updated).delete()
        withContext(Dispatchers.Main) { keep(updated) }
        updated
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
        root.listFiles()?.filter { it.name != "tracks" }?.forEach { it.deleteRecursively() }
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
                put("videoName", p.videoName)
                put("seconds", p.seconds)
                put("outputBytes", p.outputBytes)
                put("savedCount", p.savedCount)
                put("sample", p.sample)
                put("track", p.settings.track.key)
                if (p.settings.customAudioName != null) put("customAudioName", p.settings.customAudioName)
                if (p.settings.customAudioTitle != null) put("customAudioTitle", p.settings.customAudioTitle)
                put("customAudioSeconds", p.settings.customAudioSeconds)
                put("originalVolume", p.settings.originalVolume.toDouble())
                put("musicVolume", p.settings.musicVolume.toDouble())
                put("startSeconds", p.settings.startSeconds.toDouble())
                put("fadeEdges", p.settings.fadeEdges)
                put("loopMusic", p.settings.loopMusic)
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
                    title = o.optString("title", "Music video"),
                    createdMs = o.optLong("createdMs", 0L),
                    videoName = o.optString("videoName", "source.mp4"),
                    seconds = o.optDouble("seconds", 4.0),
                    outputBytes = o.optLong("outputBytes", 0L),
                    savedCount = o.optInt("savedCount", 0),
                    sample = o.optBoolean("sample", false),
                    settings = MixSettings(
                        track = BuiltInTrack.fromKey(o.optString("track", "lofi")),
                        customAudioName = o.optString("customAudioName", "").ifBlank { null },
                        customAudioTitle = o.optString("customAudioTitle", "").ifBlank { null },
                        customAudioSeconds = o.optDouble("customAudioSeconds", 10.0),
                        originalVolume = o.optDouble("originalVolume", 0.70).toFloat(),
                        musicVolume = o.optDouble("musicVolume", 0.65).toFloat(),
                        startSeconds = o.optDouble("startSeconds", 0.0).toFloat(),
                        fadeEdges = o.optBoolean("fadeEdges", true),
                        loopMusic = o.optBoolean("loopMusic", true),
                    ),
                )
                if (videoFile(p).exists()) out.add(p)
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
