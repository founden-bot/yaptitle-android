package cc.yapcam.yapboost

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
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.FileInputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class BoostJob(private val context: Context, initial: Project) {
    sealed interface Phase {
        data object Analyzing : Phase
        data object Idle : Phase
        class Exporting(val progress: Double) : Phase
        data object Ready : Phase
    }

    private val library = Library.of(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    var project by mutableStateOf(initial)
        private set
    var analysis by mutableStateOf(AudioAnalysis.EMPTY)
        private set
    var previewBitmap by mutableStateOf<Bitmap?>(null)
        private set
    var phase by mutableStateOf<Phase>(
        if (library.output(initial).exists() && initial.outputBytes > 0L) Phase.Ready else Phase.Analyzing
    )
        private set
    var savedUri by mutableStateOf<Uri?>(null)
        private set
    var trouble by mutableStateOf<String?>(null)

    init {
        val thumbFile = library.thumb(initial)
        if (thumbFile.exists()) {
            previewBitmap = BitmapFactory.decodeFile(thumbFile.absolutePath)
        }
        scope.launch {
            val res = BoostEngine.analyze(library.original(project))
            analysis = res
            if (phase is Phase.Analyzing) phase = Phase.Idle
        }
    }

    fun applyAutoLevel() = updateSettings(
        project.settings.copy(gainDB = analysis.autoGainDB, muted = false, limiterOn = true)
    )

    fun setGainDB(db: Double) = updateSettings(
        project.settings.copy(gainDB = BoostModel.clampGain(db), muted = false)
    )

    fun setMuted() = updateSettings(project.settings.copy(muted = true))

    fun toggleLimiter() = updateSettings(project.settings.copy(limiterOn = !project.settings.limiterOn))

    fun toggleVoiceClarity() = updateSettings(project.settings.copy(voiceClarity = !project.settings.voiceClarity))

    private fun updateSettings(next: BoostSettings) {
        project = project.copy(settings = next, outputBytes = 0L)
        if (phase is Phase.Ready) phase = Phase.Idle
        savedUri = null
        library.keep(project)
    }

    fun renderBoost() {
        if (phase is Phase.Exporting) return
        trouble = null
        phase = Phase.Exporting(0.05)
        val source = library.original(project)
        val dest = library.output(project)
        val cur = project.settings
        scope.launch {
            try {
                val bytes = BoostEngine.export(source, dest, cur) { pct ->
                    scope.launch { phase = Phase.Exporting(pct) }
                }
                project = project.copy(outputBytes = bytes, savedCount = project.savedCount + 1)
                library.keep(project)
                library.recordSaved(project)
                phase = Phase.Ready
            } catch (t: Throwable) {
                android.util.Log.e("Yapboost", "Export failed", t)
                trouble = context.getString(R.string.export_failed)
                phase = Phase.Idle
            }
        }
    }

    fun saveToGallery(onSaved: () -> Unit) {
        val out = library.output(project)
        if (!out.exists()) return
        scope.launch {
            try {
                val uri = withContext(Dispatchers.IO) {
                    val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                    val values = ContentValues().apply {
                        put(MediaStore.Video.Media.DISPLAY_NAME, "Yapboost_$stamp.mp4")
                        put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                        put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Yapboost")
                        put(MediaStore.Video.Media.IS_PENDING, 1)
                    }
                    val resolver = context.contentResolver
                    val target = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                        ?: throw IllegalStateException("MediaStore insert failed")
                    resolver.openOutputStream(target)?.use { os ->
                        FileInputStream(out).use { fis -> fis.copyTo(os) }
                    }
                    values.clear()
                    values.put(MediaStore.Video.Media.IS_PENDING, 0)
                    resolver.update(target, values, null, null)
                    target
                }
                savedUri = uri
                onSaved()
            } catch (t: Throwable) {
                android.util.Log.e("Yapboost", "Save to gallery failed", t)
                trouble = context.getString(R.string.export_failed)
            }
        }
    }

    fun shareIntent(): Intent? {
        val out = library.output(project)
        if (!out.exists()) return null
        val uri = FileProvider.getUriForFile(context, "${BuildConfig.APPLICATION_ID}.files", out)
        return Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun leave() {
        scope.cancel()
    }
}
