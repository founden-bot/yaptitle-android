package cc.yapcam.yapscribe

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Drives on-device transcription, editing, clipboard copy, and MediaStore file export for one project. */
class ScribeJob(private val context: Context, initial: Project) {
    sealed interface Phase {
        data class Downloading(val percent: Int) : Phase
        data class Transcribing(val progress: Double, val preview: String) : Phase
        object Ready : Phase
        data class Failed(val message: String) : Phase
    }

    private val library = Library.of(context)
    private val speech = Speech.of(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var work: Job? = null

    var project by mutableStateOf(initial)
        private set
    var phase by mutableStateOf<Phase>(if (initial.segments.isEmpty()) Phase.Transcribing(0.0, "") else Phase.Ready)
        private set
    var showTimestamps by mutableStateOf(true)
    var searchQuery by mutableStateOf("")
    var speed by mutableFloatStateOf(1.0f)
    var banner by mutableStateOf<String?>(null)
    var exportedPath by mutableStateOf<String?>(null)

    val mediaFile: File get() = library.mediaFile(project)
    val languageName: String get() = Speech.nameOf(project.language)

    fun startIfNeeded() {
        if (project.segments.isNotEmpty()) {
            phase = Phase.Ready
            return
        }
        if (work?.isActive == true) return
        transcribe()
    }

    fun retranscribe(language: String) {
        work?.cancel()
        context.getSharedPreferences("yapscribe", Context.MODE_PRIVATE).edit().putString("language", language).apply()
        project = project.copy(language = language, segments = emptyList())
        library.save(project)
        transcribe()
    }

    fun close() {
        work?.cancel()
        work = null
    }

    private fun transcribe() {
        work?.cancel()
        work = scope.launch {
            val pack = speech.pack(project.language) ?: speech.pack("en")
            if (pack == null) {
                phase = Phase.Failed(context.getString(R.string.unreadable))
                return@launch
            }
            if (!speech.ready(pack)) {
                phase = Phase.Downloading(0)
                speech.fetch(pack)
                while (isActive && !speech.ready(pack)) {
                    when (val state = speech.fetches[pack.id]) {
                        is Speech.Fetch.Going -> phase = Phase.Downloading(state.percent)
                        is Speech.Fetch.Failed -> {
                            phase = Phase.Failed(context.getString(R.string.model_download_failed))
                            return@launch
                        }
                        null -> if (speech.ready(pack)) break else delay(150)
                    }
                    delay(200)
                }
            }
            if (!isActive) return@launch
            phase = Phase.Transcribing(0.0, "")
            val result = runCatching {
                withContext(Dispatchers.Default) {
                    Ear.hear(speech.folder(pack), mediaFile, project.language) { progress, partial ->
                        if (!isActive) return@hear false
                        scope.launch { phase = Phase.Transcribing(progress, partial) }
                        true
                    }
                }
            }
            if (!isActive) return@launch
            result.onSuccess { words ->
                val segs = ScribeModel.segments(words)
                Log.i("Yapscribe", "heard ${words.size} words in ${segs.size} segments")
                project = project.copy(segments = segs)
                library.save(project)
                phase = Phase.Ready
            }.onFailure { err ->
                Log.w("Yapscribe", "transcribe failed", err)
                val msg = when ((err as? Ear.Failed)?.why) {
                    Ear.Trouble.SILENT -> context.getString(R.string.no_sound)
                    Ear.Trouble.NO_WORDS -> context.getString(R.string.no_words)
                    else -> context.getString(R.string.unreadable)
                }
                phase = Phase.Failed(msg)
            }
        }
    }

    fun updateSegment(id: String, newText: String) {
        val cleaned = newText.trim()
        val updated = if (cleaned.isEmpty()) project.segments.filterNot { it.id == id }
        else project.segments.map { if (it.id == id) it.copy(text = cleaned) else it }
        project = project.copy(segments = updated)
        library.save(project)
    }

    fun cycleSpeed(): Float {
        speed = when (speed) {
            1.0f -> 1.5f
            1.5f -> 2.0f
            else -> 1.0f
        }
        return speed
    }

    fun mayExport(): Boolean = library.mayExport(project)

    fun copyTranscript(): Boolean {
        if (!mayExport()) return false
        val fmt = if (showTimestamps) ExportFormat.TIMESTAMPED_TEXT else ExportFormat.PLAIN_TEXT
        val text = ScribeModel.render(fmt, project.title, languageName, project.segments)
        val cm = context.getSystemService(ClipboardManager::class.java)
        cm.setPrimaryClip(ClipData.newPlainText(project.title, text))
        library.recordExport(project)
        banner = context.getString(R.string.copied_banner)
        scope.launch { delay(2200); banner = null }
        return true
    }

    fun saveExport(format: ExportFormat): Result<android.net.Uri> {
        if (!mayExport()) return Result.failure(IllegalStateException("limit"))
        return runCatching {
            val text = ScribeModel.render(format, project.title, languageName, project.segments)
            val slug = project.title.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifEmpty { "transcript" }.take(36)
            val fileName = "$slug${format.suffix}.${format.ext}"

            // Save to public Documents/Yapscribe via MediaStore (zero storage permission on API 29+)
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, format.mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOCUMENTS}/Yapscribe")
            }
            val uri = context.contentResolver.insert(MediaStore.Files.getContentUri("external"), values)
            if (uri != null) {
                context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
            }

            // Also keep a shareable local copy via FileProvider (matches res/xml/files.xml path="saved/")
            val shareDir = File(context.cacheDir, "saved").apply { mkdirs() }
            val localFile = File(shareDir, fileName)
            localFile.writeText(text, Charsets.UTF_8)
            library.recordExport(project)
            exportedPath = "${Environment.DIRECTORY_DOCUMENTS}/Yapscribe/$fileName"
            Log.i("Yapscribe", "saved $fileName (${text.length} chars)")
            FileProvider.getUriForFile(context, "${context.packageName}.files", localFile)
        }
    }
}
