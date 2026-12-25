package cc.yapcam.yapclear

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

/** One window: Home, the active video/recording at work, and Pro plans. */
class MainActivity : ComponentActivity() {
    sealed interface Page {
        data object Home : Page
        class Clean(val job: SoundJob) : Page
        class Pro(val why: Why, val back: Page) : Page
    }
    enum class Why { BROWSING, LIMIT }

    var page by mutableStateOf<Page>(Page.Home)
        private set
    var bringing by mutableStateOf(false)
        private set

    @OptIn(ExperimentalComposeUiApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        if (savedInstanceState == null) take(intent)
        else savedInstanceState.getString("open")?.let { id -> Library.of(this).projects.firstOrNull { it.id == id }?.let(::open) }
        setContent {
            AppTheme {
                Box(Modifier.fillMaxSize().background(Ground).semantics { testTagsAsResourceId = true }) {
                    when (val p = page) {
                        is Page.Home -> Home(this@MainActivity)
                        is Page.Clean -> {
                            BackHandler(enabled = p.job.phase !is SoundJob.Phase.Saving) { go(Page.Home) }
                            key(p.job) { CleanPage(this@MainActivity, p.job) }
                        }
                        is Page.Pro -> {
                            BackHandler { closePro() }
                            ProPage(this@MainActivity, p.why)
                        }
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

    val job: SoundJob? get() = when (val p = page) {
        is Page.Clean -> p.job
        is Page.Pro -> (p.back as? Page.Clean)?.job
        else -> null
    }

    fun go(to: Page) {
        val before = job
        page = to
        if (before != null && before !== job) before.leave()
    }

    fun open(project: Project) = go(Page.Clean(SoundJob(applicationContext, project)))
    fun showPro(why: Why) { job?.pause(); page = Page.Pro(why, page) }
    fun closePro() {
        val from = page as? Page.Pro ?: return
        page = from.back
        if (from.why == Why.LIMIT && Library.of(this).pro) (from.back as? Page.Clean)?.job?.let { save(it) }
    }

    private fun take(intent: Intent?) {
        val i = intent ?: return
        @Suppress("DEPRECATION") val uri = when (i.action) {
            Intent.ACTION_SEND -> i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
            Intent.ACTION_VIEW -> i.data
            else -> null
        }
        if (uri != null && job?.phase !is SoundJob.Phase.Saving) begin(uri)
    }

    fun begin(uri: Uri, name: String? = null, sample: Boolean = false) {
        if (bringing) return
        bringing = true
        lifecycleScope.launch {
            try {
                open(Library.of(this@MainActivity).add(uri, name = name, sample = sample))
            } catch (e: Library.No) {
                Toast.makeText(
                    this@MainActivity,
                    when (e.why) {
                        Library.Refused.SILENT -> R.string.silent
                        Library.Refused.NO_ROOM -> R.string.no_room
                        Library.Refused.UNREADABLE -> R.string.unreadable
                    },
                    Toast.LENGTH_LONG,
                ).show()
            } finally { bringing = false }
        }
    }

    fun trySample() = begin(Uri.parse("android.resource://$packageName/${R.raw.sample}"), sample = true)

    fun save(job: SoundJob) {
        if (!Library.of(this).maySave(job.project)) { showPro(Why.LIMIT); return }
        job.save()
    }

    fun afterSaved(job: SoundJob) {
        val library = Library.of(this)
        if (job.project.sample || library.asked) return
        library.markAsked()
        Rating.ask(this)
    }

    fun web(address: String) { runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(address))) } }

    fun share(what: Intent) {
        @Suppress("DEPRECATION") what.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)?.let { what.clipData = ClipData.newUri(contentResolver, null, it) }
        runCatching { startActivity(Intent.createChooser(what, null).putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(this, MainActivity::class.java)))) }
    }

    companion object {
        /** Set true by instrumented screenshot tests to hide the play button overlay on held frames. */
        @Volatile var holdFrame = false
    }
}
