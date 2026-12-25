package cc.yapcam.yapscribe

import android.content.Context
import android.net.ConnectivityManager
import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale

/**
 * The speech files that let the phone itself hear a language: which one a language needs, whether it is here, and
 * fetching it once. The list is assets/speech.json, written by tools/speech.py from the release the files are in.
 */
class Speech private constructor(private val context: Context) {
    class Part(val name: String, val size: Long, val sha256: String)
    class Pack(val id: String, val parts: List<Part>) { val bytes = parts.sumOf { it.size }; val megabytes get() = ((bytes + 999_999) / 1_000_000).toInt() }
    sealed interface Fetch { class Going(val percent: Int) : Fetch; object Failed : Fetch }

    private val base: String
    private val packs: Map<String, Pack>
    /** Language code to pack, as "pt" to "pt" or "ja" to "asia". */
    private val packOf: Map<String, String>
    val fetches = mutableStateMapOf<String, Fetch>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = HashMap<String, Job>()

    init {
        val list = JSONObject(context.assets.open("speech.json").use { it.readBytes().decodeToString() })
        base = list.getString("base")
        packs = list.getJSONObject("packs").let { all -> all.keys().asSequence().associateWith { id -> Pack(id, all.getJSONArray(id).let { a -> (0 until a.length()).map { i -> a.getJSONObject(i).run { Part(getString("name"), getLong("size"), getString("sha256")) } } }) } }
        packOf = list.getJSONObject("languages").let { all -> all.keys().asSequence().associateWith { all.getString(it) } }
    }

    /** What a video may be spoken in, by its name on this phone. Chinese is heard once and written in either script. */
    val languages: List<String> = packOf.keys.flatMap { if (it == "zh") listOf("zh-Hans", "zh-Hant") else listOf(it) }
    /** How many languages that is, however many ways they are written. */
    val heard get() = packOf.size
    fun pack(language: String): Pack? = packs[packOf[code(language)]]
    fun folder(pack: Pack) = File(context.filesDir, "speech/${pack.id}")
    fun ready(pack: Pack) = pack.parts.all { File(folder(pack), it.name).length() == it.size }

    /** On a connection that costs nothing by the megabyte, the files for the phone's own language come by themselves. */
    fun unmetered() = !context.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered

    fun fetch(pack: Pack) {
        if (ready(pack) || jobs[pack.id]?.isActive == true) return
        fetches[pack.id] = Fetch.Going(0)
        jobs[pack.id] = scope.launch {
            val good = runCatching { fetchAll(pack) }.getOrDefault(false)
            withContext(Dispatchers.Main) { if (good) fetches.remove(pack.id) else fetches[pack.id] = Fetch.Failed }
        }
    }

    private suspend fun fetchAll(pack: Pack): Boolean {
        val dir = folder(pack).apply { mkdirs() }
        var done = 0L
        for (part in pack.parts) {
            val file = File(dir, part.name)
            if (file.length() == part.size) { done += part.size; continue }
            val next = File(dir, part.name + ".part")
            val hash = MessageDigest.getInstance("SHA-256")
            var tries = 0
            while (next.length() < part.size) {
                if (++tries > 5) return false
                runCatching {
                    val c = URL("$base/${pack.id}-${part.name}").openConnection() as HttpURLConnection
                    c.connectTimeout = 15_000; c.readTimeout = 30_000
                    val have = next.length()
                    if (have > 0) c.setRequestProperty("Range", "bytes=$have-")
                    val more = c.responseCode == 206
                    if (!more && c.responseCode != 200) error("HTTP ${c.responseCode}")
                    java.io.FileOutputStream(next, more).use { out ->
                        c.inputStream.use { input ->
                            val b = ByteArray(65536)
                            while (true) {
                                if (!scope.isActive) return false
                                val n = input.read(b)
                                if (n < 0) break
                                out.write(b, 0, n)
                                val percent = (100 * (done + next.length()) / pack.bytes).toInt().coerceAtMost(99)
                                if ((fetches[pack.id] as? Fetch.Going)?.percent != percent) withContext(Dispatchers.Main) { fetches[pack.id] = Fetch.Going(percent) }
                            }
                        }
                    }
                }
                if (next.length() > part.size) next.delete()
            }
            next.inputStream().use { input -> val b = ByteArray(1 shl 18); while (true) { val n = input.read(b); if (n < 0) break; hash.update(b, 0, n) } }
            if (hash.digest().joinToString("") { "%02x".format(it) } != part.sha256) { next.delete(); return false }
            if (!next.renameTo(file)) return false
            done += part.size
        }
        return true
    }

    companion object {
        /** One code per language: Android still says "iw" and "in" in places, and Norwegian has three names. */
        fun code(tag: String): String = when (val l = tag.substringBefore('-').substringBefore('_').lowercase(Locale.ROOT)) { "iw" -> "he"; "in" -> "id"; "no", "nn" -> "nb"; "cmn" -> "zh"; else -> l }
        /** What to offer someone first: the phone's own language where the app hears it, else English. */
        fun usual(context: Context): String = Locale.getDefault().let { l -> when (val c = code(l.toLanguageTag())) {
            "zh" -> if (l.script == "Hant" || l.country in setOf("TW", "HK", "MO")) "zh-Hant" else "zh-Hans"
            in of(context).packOf -> c
            else -> "en"
        } }
        /** "Simplified Chinese" where a language is written in two ways, its name alone everywhere else. */
        fun nameOf(code: String): String = (if ('-' in code) android.icu.text.LocaleDisplayNames.getInstance(android.icu.util.ULocale.getDefault(), android.icu.text.LocaleDisplayNames.DialectHandling.DIALECT_NAMES).localeDisplayName(Locale.forLanguageTag(code)) else Locale.forLanguageTag(code).getDisplayLanguage(Locale.getDefault())).replaceFirstChar { it.titlecase(Locale.getDefault()) }
        @Volatile private var one: Speech? = null
        fun of(context: Context): Speech = one ?: synchronized(this) { one ?: Speech(context.applicationContext).also { one = it } }
    }
}
