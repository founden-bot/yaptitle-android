package cc.yapcam.yapslide

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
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
    val photoFileNames: List<String>,
    val settings: SlideSettings = SlideSettings(),
    val exportedName: String? = null,
    val exportedBytes: Long = 0L,
    val exportedSeconds: Double = 0.0,
    val sample: Boolean = false,
) {
    val durationSeconds: Double
        get() = SlideModel.totalDuration(photoFileNames.size, settings.secondsPerSlide, settings.transition)
}

class Library private constructor(private val context: Context) {
    enum class Refused { NO_ROOM, UNREADABLE }
    class No(val why: Refused) : Exception(why.name)

    private val root = File(context.filesDir, "projects").apply { mkdirs() }
    private val index = File(root, "index.json")
    private val prefs = context.getSharedPreferences("yapslide", Context.MODE_PRIVATE)

    val projects = mutableStateListOf<Project>()
    private var purchased by mutableStateOf(prefs.getBoolean("pro", false))
    private var reviewUnlocked by mutableStateOf(ReviewAccess.isUnlocked(context))
    val pro: Boolean get() = purchased || reviewUnlocked
    val asked: Boolean get() = prefs.getBoolean("asked", false)

    init { load() }

    fun folder(project: Project): File = File(root, project.id).apply { mkdirs() }

    fun photoFiles(project: Project): List<File> =
        project.photoFileNames.map { File(folder(project), it) }.filter { it.exists() }

    fun exportedFile(project: Project): File? =
        project.exportedName?.let { File(folder(project), it) }?.takeIf { it.exists() }

    fun audioSourceFile(project: Project): File? {
        val custom = project.settings.customAudioFileName
        if (custom != null) {
            val f = File(folder(project), custom)
            if (f.exists()) return f
        }
        val rawId = when (project.settings.builtInTrack) {
            BuiltInTrack.NONE -> return null
            BuiltInTrack.LOFI -> R.raw.track_lofi
            BuiltInTrack.PULSE -> R.raw.track_pulse
            BuiltInTrack.AMBIENT -> R.raw.track_ambient
            BuiltInTrack.GROOVE -> R.raw.track_groove
        }
        val cache = File(context.cacheDir, "track_${project.settings.builtInTrack.key}.m4a")
        if (!cache.exists() || cache.length() == 0L) {
            context.resources.openRawResource(rawId).use { input ->
                FileOutputStream(cache).use { out -> input.copyTo(out) }
            }
        }
        return cache
    }

    fun own(yes: Boolean) {
        purchased = yes
        prefs.edit().putBoolean("pro", yes).apply()
    }

    fun grantReviewAccess() {
        ReviewAccess.setUnlocked(context, true)
        reviewUnlocked = true
    }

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

    suspend fun addSample(title: String): Project = withContext(Dispatchers.IO) {
        val id = UUID.randomUUID().toString()
        val dir = File(root, id).apply { mkdirs() }
        val raws = listOf(R.raw.sample_1, R.raw.sample_2, R.raw.sample_3, R.raw.sample_4)
        val names = ArrayList<String>()
        raws.forEachIndexed { idx, resId ->
            val name = "photo_${idx + 1}.jpg"
            val dst = File(dir, name)
            context.resources.openRawResource(resId).use { input ->
                FileOutputStream(dst).use { out -> input.copyTo(out) }
            }
            names.add(name)
        }
        val project = Project(id = id, title = title, photoFileNames = names, sample = true)
        withContext(Dispatchers.Main) {
            projects.add(0, project)
            flush()
        }
        project
    }

    suspend fun addPhotos(uris: List<Uri>, title: String): Project = withContext(Dispatchers.IO) {
        if (root.usableSpace < 32L * 1024L * 1024L) throw No(Refused.NO_ROOM)
        val id = UUID.randomUUID().toString()
        val dir = File(root, id).apply { mkdirs() }
        val names = ArrayList<String>()
        uris.forEachIndexed { idx, uri ->
            val bmp = decodeBoundedBitmap(uri, 1440) ?: return@forEachIndexed
            val name = "photo_${idx + 1}_${UUID.randomUUID().toString().take(4)}.jpg"
            FileOutputStream(File(dir, name)).use { out -> bmp.compress(Bitmap.CompressFormat.JPEG, 88, out) }
            bmp.recycle()
            names.add(name)
        }
        if (names.isEmpty()) {
            dir.deleteRecursively()
            throw No(Refused.UNREADABLE)
        }
        val project = Project(id = id, title = title, photoFileNames = names, sample = false)
        withContext(Dispatchers.Main) {
            projects.add(0, project)
            flush()
        }
        project
    }

    suspend fun appendPhotos(project: Project, uris: List<Uri>): Project = withContext(Dispatchers.IO) {
        val dir = folder(project)
        val extra = ArrayList<String>()
        uris.forEach { uri ->
            val bmp = decodeBoundedBitmap(uri, 1440) ?: return@forEach
            val name = "photo_${UUID.randomUUID().toString().take(8)}.jpg"
            FileOutputStream(File(dir, name)).use { out -> bmp.compress(Bitmap.CompressFormat.JPEG, 88, out) }
            bmp.recycle()
            extra.add(name)
        }
        val updated = project.copy(photoFileNames = project.photoFileNames + extra, exportedName = null, exportedBytes = 0L)
        withContext(Dispatchers.Main) { update(updated) }
        updated
    }

    suspend fun attachAudio(project: Project, uri: Uri, displayName: String): Project = withContext(Dispatchers.IO) {
        val dir = folder(project)
        val name = "audio_${UUID.randomUUID().toString().take(6)}.m4a"
        val dst = File(dir, name)
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(dst).use { out -> input.copyTo(out) }
        } ?: throw No(Refused.UNREADABLE)
        val updated = project.copy(
            settings = project.settings.copy(customAudioFileName = name, customAudioTitle = displayName),
            exportedName = null,
            exportedBytes = 0L,
        )
        withContext(Dispatchers.Main) { update(updated) }
        updated
    }

    private fun decodeBoundedBitmap(uri: Uri, maxEdge: Int): Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        if (opts.outWidth <= 0 || opts.outHeight <= 0) return null
        var sample = 1
        while (opts.outWidth / sample > maxEdge * 2 || opts.outHeight / sample > maxEdge * 2) sample *= 2
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        return context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, decodeOpts) }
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
            put(MediaStore.Video.Media.DISPLAY_NAME, "Yapslide_${System.currentTimeMillis()}.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Yapslide")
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
                put("aspect", p.settings.aspect.key)
                put("transition", p.settings.transition.key)
                put("motion", p.settings.motion.key)
                put("fit", p.settings.fit.key)
                put("secondsPerSlide", p.settings.secondsPerSlide)
                put("builtInTrack", p.settings.builtInTrack.key)
                put("customAudioFileName", p.settings.customAudioFileName)
                put("customAudioTitle", p.settings.customAudioTitle)
                put("musicVolume", p.settings.musicVolume)
            }
            val photos = JSONArray().apply { p.photoFileNames.forEach { put(it) } }
            arr.put(JSONObject().apply {
                put("id", p.id)
                put("title", p.title)
                put("createdAt", p.createdAt)
                put("photos", photos)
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
                val photosArr = o.getJSONArray("photos")
                val names = (0 until photosArr.length()).map { photosArr.getString(it) }
                val sObj = o.optJSONObject("settings") ?: JSONObject()
                val settings = SlideSettings(
                    aspect = SlideAspect.fromKey(sObj.optString("aspect")),
                    transition = SlideTransition.fromKey(sObj.optString("transition")),
                    motion = SlideMotion.fromKey(sObj.optString("motion")),
                    fit = SlideFit.fromKey(sObj.optString("fit")),
                    secondsPerSlide = sObj.optDouble("secondsPerSlide", 2.0),
                    builtInTrack = BuiltInTrack.fromKey(sObj.optString("builtInTrack")),
                    customAudioFileName = sObj.optString("customAudioFileName").ifEmpty { null },
                    customAudioTitle = sObj.optString("customAudioTitle").ifEmpty { null },
                    musicVolume = sObj.optDouble("musicVolume", 0.75),
                )
                projects.add(Project(
                    id = o.getString("id"),
                    title = o.getString("title"),
                    createdAt = o.optLong("createdAt", System.currentTimeMillis()),
                    photoFileNames = names,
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
