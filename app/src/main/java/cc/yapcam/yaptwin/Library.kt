package cc.yapcam.yaptwin

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/** Everything filmed with the app and what was chosen last, on this phone. Nothing here leaves it. */
class Library private constructor(private val context: Context) {
    private val root = File(context.filesDir, "takes").apply { mkdirs() }
    private val file = File(context.filesDir, "library.json")
    /** Newest first. */
    var takes by mutableStateOf(listOf<Take>())
        private set
    /** Raised when a cover is drawn anew, for the pictures that show it. */
    var covers by mutableIntStateOf(0)
        private set
    private var purchased by mutableStateOf(false)
    private var reviewUnlocked by mutableStateOf(ReviewAccess.isUnlocked(context))
    val pro: Boolean get() = purchased || reviewUnlocked
    /** Videos and photos of one's own that were saved. */
    var saves = 0
        private set
    var asked = false
        private set
    /** The arrangement chosen last is where the next one begins; its shape and mirror belong to the video it was made for. */
    var layout: Layout get() = chosen; set(value) { if (chosen != value) { chosen = value; later() } }
    private var chosen = Layout()

    init {
        runCatching { JSONObject(file.readText()) }.getOrNull()?.let { o ->
            purchased = o.optBoolean("pro"); saves = o.optInt("saves"); asked = o.optBoolean("asked"); chosen = Layout.of(o.optJSONObject("layout")).copy(shape = Layout.Shape.UPRIGHT, mirrored = true)
        }
        takes = root.listFiles().orEmpty().mapNotNull { folder ->
            // What a take cut off by the phone leaves behind is removed.
            val one = runCatching { Take.of(folder.name, JSONObject(File(folder, "take.json").readText())) }.getOrNull()?.takeIf { t -> Side.entries.all { file(t, it).exists() } }
            if (one == null) folder.deleteRecursively()
            one
        }.sortedByDescending { it.made }
    }

    fun folder(take: Take) = File(root, take.id)
    fun file(take: Take, side: Side) = File(folder(take), side.file + if (take.photo) ".jpg" else ".mp4")
    fun cover(take: Take) = File(folder(take), "cover.jpg")

    /** Takes in what the cameras wrote, already in the take's folder. */
    fun add(take: Take) { write(take); takes = listOf(take) + takes }
    fun drawn() { covers++ }

    fun keep(take: Take) {
        if (takes.none { it.id == take.id }) return
        takes = takes.map { if (it.id == take.id) take else it }
        pending[take.id] = take; later()
    }

    fun delete(take: Take) { pending.remove(take.id); takes = takes.filter { it.id != take.id }; folder(take).deleteRecursively() }

    /** The sample, made once: two clips that come with the app. */
    suspend fun sample(): Take {
        takes.firstOrNull { it.sample }?.let { return it }
        val take = Take(seconds = SAMPLE_SECONDS, switches = listOf(3.2, 6.1), sample = true)
        withContext(Dispatchers.IO) {
            folder(take).mkdirs()
            for (side in Side.entries) context.assets.open("sample-${side.file}.mp4").use { from -> file(take, side).outputStream().use { from.copyTo(it, 1 shl 18) } }
        }
        add(take)
        return take
    }

    fun own(isPro: Boolean) { if (purchased != isPro) { purchased = isPro; save() } }
    fun grantReviewAccess() { ReviewAccess.setUnlocked(context, true); reviewUnlocked = true }
    fun markAsked() { asked = true; save() }
    fun countSaved(take: Take) { if (!take.sample) { saves++; save() } }

    private val main = Handler(Looper.getMainLooper())
    private val pending = LinkedHashMap<String, Take>()
    private val writing = Runnable { flush() }
    // Written a moment later, once for a whole drag of the small picture.
    private fun later() { main.removeCallbacks(writing); main.postDelayed(writing, 400) }
    /** Writes what waits, now: the app is being left. */
    fun flush() { main.removeCallbacks(writing); pending.values.forEach(::write); pending.clear(); save() }
    private fun save() = replace(file, JSONObject().put("pro", purchased).put("saves", saves).put("asked", asked).put("layout", layout.json()).toString())
    private fun write(take: Take) { folder(take).mkdirs(); replace(File(folder(take), "take.json"), take.json().toString()) }
    private fun replace(file: File, text: String) { val next = File(file.path + ".next"); next.writeText(text); next.renameTo(file) }

    companion object {
        /** How long a video may be to be saved without Pro. */
        const val FREE_SECONDS = 30.0
        const val SAMPLE_SECONDS = 8.9
        @Volatile private var one: Library? = null
        fun of(context: Context): Library = one ?: synchronized(this) { one ?: Library(context.applicationContext).also { one = it } }
    }
}
