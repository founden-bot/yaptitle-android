package cc.yapcam.yaptitle

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
/** One project at work: hearing the video, showing its captions, changing them, saving the video. */
class CaptionJob(private val context: Context, project: Project) {
    sealed interface Phase {
        class Fetching(val percent: Int, val megabytes: Int) : Phase
        class Listening(val done: Double, val words: String) : Phase
        object Ready : Phase
        class Saving(val done: Double) : Phase
        /** @param text what went wrong, in the person's language. */
        class Failed(val text: Int) : Phase
    }
    class Saved(val video: Uri, val subtitles: File)

    private val library = Library.of(context)
    private val speech = Speech.of(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var work: Job? = null
    val artist = Artist(faces(context))

    var project by mutableStateOf(project)
        private set
    var phase by mutableStateOf<Phase>(if (project.lines.isEmpty()) Phase.Listening(0.0, "") else Phase.Ready)
        private set
    var player by mutableStateOf<ExoPlayer?>(null)
        private set
    var playing by mutableStateOf(false)
        private set
    /** Where the picture is, in seconds. Read from the player at every frame it shows. */
    var time by mutableDoubleStateOf(0.0)
    /** What went wrong while saving; the captions stay as they are. */
    var trouble by mutableStateOf<Int?>(null)
    var saved by mutableStateOf<Saved?>(null)

    val lines get() = project.lines
    val style get() = project.style

    // Hearing

    fun open() {
        if (work != null || player != null) return
        work = scope.launch { if (lines.isEmpty()) hear() else show(play = project.sample && !project.saved); work = null }
    }

    /** Hears the video again, in another language when one is given. */
    fun hearAgain(language: String = project.language) {
        val before = work
        stop()
        project = project.copy(language = language, lines = emptyList(), words = emptyList(), corrected = false)
        library.keep(project)
        phase = Phase.Listening(0.0, "")
        work = scope.launch { before?.cancel(); before?.join(); hear(); work = null }
    }

    /** The screen is left, which it cannot be while a video is saved (Editor.kt). */
    fun leave() { stop(); scope.cancel() }

    private suspend fun hear() {
        val pack = speech.pack(project.language) ?: return
        while (!speech.ready(pack)) {
            speech.fetch(pack)
            val now = speech.fetches[pack.id]
            if (now is Speech.Fetch.Failed) { speech.fetches.remove(pack.id); phase = Phase.Failed(R.string.files_failed); return }
            phase = Phase.Fetching((now as? Speech.Fetch.Going)?.percent ?: 0, pack.megabytes)
            delay(200)
        }
        phase = Phase.Listening(0.0, "")
        val video = library.video(project); val language = project.language
        try {
            val began = System.nanoTime()
            val words = withContext(Dispatchers.Default) {
                val me = coroutineContext
                Ear.hear(speech.folder(pack), video, language) { done, text ->
                    scope.launch { if (phase is Phase.Listening) phase = Phase.Listening(done, text) }
                    me[Job]?.isActive != false
                }.also { ensureActive() }
            }
            Log.i(TAG, "heard ${project.seconds} s in ${(System.nanoTime() - began) / 1_000_000} ms: ${words.size} words")
            project = project.copy(words = words, lines = Captions.lines(words, style.room(project.width, project.height)))
            library.keep(project)
            show(play = true)
        } catch (e: CancellationException) { throw e } catch (e: Ear.Failed) {
            phase = Phase.Failed(when (e.why) { Ear.Trouble.UNREADABLE -> R.string.unreadable; Ear.Trouble.SILENT -> R.string.silent; Ear.Trouble.NO_WORDS -> R.string.no_words })
        } catch (e: Throwable) { Log.e(TAG, "hearing", e); phase = Phase.Failed(R.string.unreadable) }
    }

    // Showing

    private fun show(play: Boolean) {
        artist.show(lines, style, project.language)
        phase = Phase.Ready
        player = ExoPlayer.Builder(context, DefaultRenderersFactory(context).setEnableDecoderFallback(true)).setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true).setHandleAudioBecomingNoisy(true).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.fromFile(library.video(project))))
            addListener(object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
                override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED) { pause(); ended = true; rest() } }
            })
            setSeekParameters(androidx.media3.exoplayer.SeekParameters.EXACT)
            prepare()
            playWhenReady = play
        }
        if (!play) rest()
    }

    /** Played to its end: play begins again from the start, wherever the picture rests. */
    private var ended = false

    private fun stop() { player?.release(); player = null; playing = false; ended = false; time = 0.0 }

    fun pause() { player?.pause() }

    fun playOrPause() {
        val p = player ?: return
        if (p.isPlaying) { p.pause(); return }
        if (ended || p.currentPosition >= p.duration - 100) p.seekTo(0)
        ended = false
        p.play()
    }

    fun go(seconds: Double) { ended = false; time = seconds; player?.seekTo((seconds * 1000).toLong()) }

    /** A paused video may rest where nobody speaks, such as its end: a change is shown on a caption. */
    fun rest() { if (player?.isPlaying == true) return; Captions.rest(time, lines)?.let { go(it) } }

    /** Shows a caption on the video while it is corrected. */
    fun reveal(line: Line) { player?.pause(); go(minOf(line.end - 0.05, line.start + 0.2)) }

    // Changing

    fun set(new: Style) {
        val old = style
        if (new == old) return
        val room = new.room(project.width, project.height)
        // Bigger letters hold fewer words, so the lines are cut again; a correction made by hand is worth more than the ideal cut.
        val cut = if (room != old.room(project.width, project.height) && !project.corrected) Captions.lines(project.words, room) else lines
        change(project.copy(style = new, lines = cut))
        rest()
    }

    fun correct(id: Int, text: String) {
        val line = lines.firstOrNull { it.id == id } ?: return
        if (line.text == text) return
        change(project.copy(lines = lines.map { if (it.id == id) Captions.rewritten(it, text) else it }, corrected = true))
    }

    private fun change(new: Project) {
        project = new
        saved = null
        artist.show(lines, style, new.language)
        library.keep(new)
    }

    // Saving

    fun save() {
        if (phase !is Phase.Ready) return
        pause()
        trouble = null
        phase = Phase.Saving(0.0)
        // Another hand than the screen's: what is written does not change with what is shown.
        val writer = Artist(faces(context)).apply { show(lines, style, project.language) }
        scope.launch {
            val folder = File(context.cacheDir, "saved").apply { deleteRecursively(); mkdirs() }
            val file = File(folder, "video.mp4")
            try {
                Save.write(context, library.video(project), writer, project.width, project.height, file) { phase = Phase.Saving(it) }
                val name = context.getString(R.string.app_name) + java.text.SimpleDateFormat(" yyyy-MM-dd HH.mm.ss", java.util.Locale.ROOT).format(java.util.Date())
                val at = withContext(Dispatchers.IO) {
                    val at = Save.publish(context, file, "$name.mp4")
                    file.delete()
                    at
                }
                val text = File(folder, "$name.srt").apply { writeText(Captions.srt(lines)) }
                library.countSaved(project)
                project = project.copy(saved = true)
                library.keep(project)
                phase = Phase.Ready
                saved = Saved(at, text)
            } catch (e: CancellationException) { throw e } catch (e: Throwable) {
                Log.e(TAG, "saving", e)
                file.delete()
                phase = Phase.Ready
                trouble = R.string.not_saved
            }
        }
    }

    companion object {
        const val TAG = "Yaptitle"
        @Volatile private var made: Faces? = null
        fun faces(context: Context): Faces = made ?: synchronized(this) { made ?: Faces(context.applicationContext).also { made = it } }
    }
}
