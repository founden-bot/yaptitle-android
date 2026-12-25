package cc.yapcam.yaptitle

import android.content.ClipData
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import java.util.Locale

/** One window: the videos, the one at work, and what opens over them. */
class MainActivity : ComponentActivity() {
    sealed interface Page { object Home : Page; class Language(val video: Uri, val sample: Boolean) : Page; class Edit(val job: CaptionJob) : Page; class Pro(val why: Why, val back: Page) : Page }
    enum class Why { BROWSING, LIMIT }

    var page by mutableStateOf<Page>(Page.Home)
        private set
    /** A video is being copied in. */
    var bringing by mutableStateOf(false)
        private set

    @OptIn(ExperimentalComposeUiApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runCatching { android.icu.text.Transliterator.getInstance("Simplified-Traditional") }.getOrNull()?.let { t -> Ear.traditional = { t.transliterate(it) } }
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        if (savedInstanceState == null) take(intent) else savedInstanceState.getString("open")?.let { id -> Library.of(this).projects.firstOrNull { it.id == id }?.let(::open) }
        // On a connection that costs nothing by the megabyte, the phone's own language is ready by the time a video is chosen.
        Speech.of(this).run { if (unmetered()) pack(Library.of(this@MainActivity).language ?: Speech.usual(this@MainActivity))?.let { fetch(it) } }
        setContent {
            AppTheme {
                Box(Modifier.fillMaxSize().background(Ground).semantics { testTagsAsResourceId = true }) {
                    when (val p = page) {
                        is Page.Home -> Home(this@MainActivity)
                        is Page.Language -> { BackHandler { go(Page.Home) }; LanguagePage(this@MainActivity, p) }
                        is Page.Edit -> key(p.job) { Editor(this@MainActivity, p.job) }
                        is Page.Pro -> { BackHandler { closePro() }; ProPage(this@MainActivity, p.why) }
                    }
                }
            }
        }
    }

    override fun onResume() { super.onResume(); Shop.of(this).open() }
    override fun onStop() { super.onStop(); job?.pause(); Library.of(this).flush() }
    override fun onDestroy() { super.onDestroy(); if (isFinishing) job?.leave() }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); take(intent) }
    override fun onSaveInstanceState(outState: Bundle) { super.onSaveInstanceState(outState); outState.putString("open", job?.project?.id) }

    /** The video at work, also while the plans are shown over it. */
    val job: CaptionJob? get() = when (val p = page) { is Page.Edit -> p.job; is Page.Pro -> (p.back as? Page.Edit)?.job; else -> null }

    fun go(to: Page) {
        val before = job
        page = to
        if (before != null && before !== job) before.leave()
    }

    fun open(project: Project) = go(Page.Edit(CaptionJob(applicationContext, project)))
    fun showPro(why: Why) { job?.pause(); page = Page.Pro(why, page) }
    fun closePro() {
        val from = page as? Page.Pro ?: return
        page = from.back
        // Pro bought where saving stopped: the save goes on.
        if (from.why == Why.LIMIT && Library.of(this).pro) (from.back as? Page.Edit)?.job?.let { save(it) }
    }

    /** A video another app shares or opens here. */
    private fun take(intent: Intent?) {
        val i = intent ?: return
        @Suppress("DEPRECATION") val video = if (i.action == Intent.ACTION_SEND) i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM) else if (i.action == Intent.ACTION_VIEW) i.data else null
        if (video != null && (job?.phase !is CaptionJob.Phase.Saving)) go(Page.Language(video, sample = false))
    }

    /** Takes the chosen video in and begins to write its captions. The words of the app's own video come with it, so it can be tried at once. */
    fun begin(video: Uri, language: String, sample: Boolean) {
        if (bringing) return
        bringing = true
        lifecycleScope.launch {
            try {
                val words = if (sample) Library.words(org.json.JSONArray(assets.open("sample.json").use { it.readBytes().decodeToString() })) else emptyList()
                open(Library.of(this@MainActivity).add(video, language, sample, words))
            } catch (e: Library.No) {
                Toast.makeText(this@MainActivity, when (e.why) { Library.Refused.SILENT -> R.string.silent; Library.Refused.NO_ROOM -> R.string.no_room; Library.Refused.UNREADABLE -> R.string.unreadable }, Toast.LENGTH_LONG).show()
                if (page is Page.Language) go(Page.Home)
            } finally { bringing = false }
        }
    }

    fun trySample() = begin(Uri.parse("android.resource://$packageName/${R.raw.sample}"), "en", sample = true)

    fun save(job: CaptionJob) {
        if (!Library.of(this).maySave(job.project)) { showPro(Why.LIMIT); return }
        job.save()
    }

    /** The first video of one's own is saved and looked at: the moment to ask what they think of it, by Google Play's own question. */
    fun afterSaved(job: CaptionJob) {
        val library = Library.of(this)
        if (job.project.sample || library.asked) return
        library.markAsked()
        Rating.ask(this)
    }

    fun web(address: String) { runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(address))) } }
    /** Hands something to another app of the person's choice; this one, which takes videos too, is not among them. */
    fun share(what: Intent) {
        // As clip data the phone may read it as well, and shows a picture of the video beside its name.
        @Suppress("DEPRECATION") what.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)?.let { what.clipData = ClipData.newUri(contentResolver, null, it) }
        runCatching { startActivity(Intent.createChooser(what, null).putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(this, MainActivity::class.java)))) }
    }
}
