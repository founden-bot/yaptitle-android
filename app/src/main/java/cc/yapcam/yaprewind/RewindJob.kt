package cc.yapcam.yaprewind

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream

class RewindJob(private val context: Context, initial: Project) {
    sealed interface Phase {
        data object Idle : Phase
        data class Exporting(val progress: Float) : Phase
        data object Ready : Phase
        data class Failed(val message: String) : Phase
    }

    private val library = Library.of(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var activeTask: Job? = null

    var project by mutableStateOf(initial)
        private set
    var phase by mutableStateOf<Phase>(if (library.output(initial).exists()) Phase.Ready else Phase.Idle)
        private set
    var filmstrip by mutableStateOf<List<Bitmap>>(emptyList())
        private set
    var saved by mutableStateOf(false)
        private set
    var videoRevision by mutableStateOf(0)
        private set

    init {
        loadFilmstrip()
    }

    fun activeVideoFile(): File {
        val out = library.output(project)
        return if (phase is Phase.Ready && out.exists()) out else library.original(project)
    }

    private fun loadFilmstrip() {
        val src = library.original(project)
        val dur = project.seconds
        scope.launch {
            val frames = withContext(Dispatchers.IO) { RewindEngine.extractFilmstrip(src, dur, count = 8) }
            filmstrip = frames
        }
    }

    fun updateSettings(transform: (RewindSettings) -> RewindSettings) {
        val nextSettings = transform(project.settings)
        if (nextSettings == project.settings) return
        val next = project.copy(settings = nextSettings, outputBytes = 0L)
        library.output(next).delete()
        project = next
        library.keep(next)
        phase = Phase.Idle
        saved = false
        videoRevision++
    }

    fun renderReverse(onReady: () -> Unit = {}) {
        if (phase is Phase.Exporting) return
        activeTask?.cancel()
        saved = false
        phase = Phase.Exporting(0.05f)
        val current = project
        val src = library.original(current)
        val dst = library.output(current)
        activeTask = scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    RewindEngine.render(
                        source = src,
                        output = dst,
                        sourceSeconds = current.seconds,
                        sourceWidth = current.width,
                        sourceHeight = current.height,
                        settings = current.settings,
                    ) { p ->
                        scope.launch {
                            if (phase is Phase.Exporting) phase = Phase.Exporting(p)
                        }
                    }
                }
                val updated = current.copy(outputBytes = dst.length())
                project = updated
                library.keep(updated)
                library.recordSaved(updated)
                phase = Phase.Ready
                videoRevision++
                onReady()
            } catch (t: Throwable) {
                android.util.Log.e("Yaprewind", "Reverse export failed", t)
                phase = Phase.Failed(t.localizedMessage ?: context.getString(R.string.export_failed))
            }
        }
    }

    fun saveToGallery(onSaved: () -> Unit = {}) {
        val file = library.output(project)
        if (!file.exists()) {
            renderReverse { saveToGallery(onSaved) }
            return
        }
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val values = ContentValues().apply {
                        put(MediaStore.Video.Media.DISPLAY_NAME, "${project.title}_yaprewind.mp4")
                        put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                        put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Yaprewind")
                    }
                    val resolver = context.contentResolver
                    val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return@runCatching false
                    resolver.openOutputStream(uri)?.use { out ->
                        FileInputStream(file).use { it.copyTo(out) }
                    }
                    true
                }.getOrDefault(false)
            }
            if (ok) {
                saved = true
                val updated = project.copy(savedCount = project.savedCount + 1)
                project = updated
                library.keep(updated)
                onSaved()
            } else {
                phase = Phase.Failed(context.getString(R.string.export_failed))
            }
        }
    }

    fun shareIntent(): Intent? {
        val file = library.output(project)
        if (!file.exists()) return null
        val uri = FileProvider.getUriForFile(context, "${BuildConfig.APPLICATION_ID}.files", file)
        return Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun leave() {
        activeTask?.cancel()
        scope.cancel()
        filmstrip.forEach { runCatching { it.recycle() } }
        filmstrip = emptyList()
    }
}
