package cc.yapcam.yapmix

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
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
import java.io.FileInputStream

class MixJob(private val context: Context, initial: Project) {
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
    var thumbnail by mutableStateOf<Bitmap?>(null)
        private set
    var saved by mutableStateOf(false)
        private set

    init {
        loadThumbnail()
    }

    private fun loadThumbnail() {
        val current = project
        scope.launch {
            thumbnail = withContext(Dispatchers.IO) {
                val f = library.thumb(current)
                if (f.exists()) BitmapFactory.decodeFile(f.absolutePath) else null
            }
        }
    }

    fun updateSettings(transform: (MixSettings) -> MixSettings) {
        val nextSettings = transform(project.settings)
        if (nextSettings == project.settings) return
        val next = project.copy(settings = nextSettings, outputBytes = 0L)
        library.output(next).delete()
        project = next
        library.keep(next)
        phase = Phase.Idle
        saved = false
    }

    fun attachCustomAudio(uri: Uri, displayName: String) {
        scope.launch {
            runCatching { library.attachAudio(project, uri, displayName) }
                .onSuccess {
                    project = it
                    phase = Phase.Idle
                    saved = false
                }
                .onFailure {
                    phase = Phase.Failed(context.getString(R.string.export_failed))
                }
        }
    }

    fun renderMix(onReady: () -> Unit = {}) {
        if (phase is Phase.Exporting) return
        activeTask?.cancel()
        saved = false
        phase = Phase.Exporting(0.06f)
        val current = project
        val videoFile = library.videoFile(current)
        val dst = library.output(current)
        activeTask = scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val musicFile = library.musicFile(current)
                    MixEngine.render(
                        videoFile = videoFile,
                        musicFile = musicFile,
                        output = dst,
                        durationSeconds = current.seconds,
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
                onReady()
            } catch (t: Throwable) {
                android.util.Log.e("Yapmix", "Mix export failed", t)
                phase = Phase.Failed(t.localizedMessage ?: context.getString(R.string.export_failed))
            }
        }
    }

    fun saveToGallery(onSaved: () -> Unit = {}) {
        val file = library.output(project)
        if (!file.exists()) {
            renderMix { saveToGallery(onSaved) }
            return
        }
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val values = ContentValues().apply {
                        put(MediaStore.Video.Media.DISPLAY_NAME, "${project.title}_yapmix.mp4")
                        put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                        put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Yapmix")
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
        thumbnail?.let { runCatching { it.recycle() } }
        thumbnail = null
    }
}
