package cc.yapcam.yapslide

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

class SlideJob(private val context: Context, initial: Project) {
    sealed interface Phase {
        data object Idle : Phase
        data class Exporting(val progress: Float) : Phase
        data class Ready(val file: File, val bytes: Long, val seconds: Double) : Phase
        data class Failed(val message: String) : Phase
    }

    private val library = Library.of(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var renderJob: Job? = null

    var project by mutableStateOf(initial)
        private set
    var phase by mutableStateOf<Phase>(
        library.exportedFile(initial)?.let { Phase.Ready(it, initial.exportedBytes, initial.exportedSeconds) } ?: Phase.Idle
    )
        private set
    var saved by mutableStateOf(false)
        private set

    fun updateSettings(block: (SlideSettings) -> SlideSettings) {
        project = project.copy(settings = block(project.settings), exportedName = null, exportedBytes = 0L)
        saved = false
        phase = Phase.Idle
        library.update(project)
    }

    fun movePhoto(from: Int, to: Int) {
        if (from !in project.photoFileNames.indices || to !in project.photoFileNames.indices) return
        val list = project.photoFileNames.toMutableList()
        val item = list.removeAt(from)
        list.add(to, item)
        project = project.copy(photoFileNames = list, exportedName = null, exportedBytes = 0L)
        saved = false
        phase = Phase.Idle
        library.update(project)
    }

    fun removePhoto(index: Int) {
        if (project.photoFileNames.size <= 1 || index !in project.photoFileNames.indices) return
        val list = project.photoFileNames.toMutableList().apply { removeAt(index) }
        project = project.copy(photoFileNames = list, exportedName = null, exportedBytes = 0L)
        saved = false
        phase = Phase.Idle
        library.update(project)
    }

    fun appendPhotos(uris: List<Uri>) {
        if (uris.isEmpty()) return
        scope.launch {
            runCatching { library.appendPhotos(project, uris) }.onSuccess {
                project = it
                saved = false
                phase = Phase.Idle
            }
        }
    }

    fun importAudio(uri: Uri, name: String) {
        scope.launch {
            runCatching { library.attachAudio(project, uri, name) }.onSuccess {
                project = it
                saved = false
                phase = Phase.Idle
            }
        }
    }

    fun renderSlideshow() {
        if (phase is Phase.Exporting) return
        saved = false
        phase = Phase.Exporting(0.05f)
        val photos = library.photoFiles(project)
        val audio = library.audioSourceFile(project)
        val settings = project.settings
        val outName = "yapslide_${UUID.randomUUID().toString().take(6)}.mp4"
        val dst = File(library.folder(project), outName)

        renderJob = scope.launch {
            try {
                val out = withContext(Dispatchers.Default) {
                    SlideEngine.export(photos, audio, settings, dst) { p ->
                        scope.launch { phase = Phase.Exporting(p) }
                    }
                }
                project = project.copy(exportedName = outName, exportedBytes = out.bytes, exportedSeconds = out.seconds)
                library.update(project)
                library.recordSaved(project)
                phase = Phase.Ready(out.file, out.bytes, out.seconds)
            } catch (t: Throwable) {
                phase = Phase.Failed(t.message ?: context.getString(R.string.export_failed))
            }
        }
    }

    fun saveToGallery(onSaved: () -> Unit) {
        val ready = phase as? Phase.Ready ?: return
        scope.launch {
            if (library.saveToGallery(ready.file)) {
                saved = true
                onSaved()
            }
        }
    }

    fun leave() {
        renderJob?.cancel()
        scope.cancel()
    }
}
