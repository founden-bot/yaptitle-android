package cc.yapcam.yapjoin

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

class MainActivity : ComponentActivity() {
    sealed interface Page {
        data object Home : Page
        class Edit(val job: JoinJob) : Page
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
                        is Page.Edit -> {
                            BackHandler(enabled = p.job.phase !is JoinJob.Phase.Merging) { go(Page.Home) }
                            key(p.job) { JoinPage(this@MainActivity, p.job) }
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

    val job: JoinJob? get() = when (val p = page) {
        is Page.Edit -> p.job
        is Page.Pro -> (p.back as? Page.Edit)?.job
        else -> null
    }

    fun go(to: Page) {
        val before = job
        page = to
        if (before != null && before !== job) before.leave()
    }

    fun open(project: Project) = go(Page.Edit(JoinJob(applicationContext, project)))
    fun showPro(why: Why) { job?.pause(); page = Page.Pro(why, page) }
    fun closePro() {
        val from = page as? Page.Pro ?: return
        page = from.back
        if (from.why == Why.LIMIT && Library.of(this).pro) (from.back as? Page.Edit)?.job?.let { save(it) }
    }

    private fun take(intent: Intent?) {
        val i = intent ?: return
        @Suppress("DEPRECATION")
        val uris: List<Uri> = when (i.action) {
            Intent.ACTION_SEND -> listOfNotNull(i.getParcelableExtra(Intent.EXTRA_STREAM))
            Intent.ACTION_SEND_MULTIPLE -> i.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
            Intent.ACTION_VIEW -> listOfNotNull(i.data)
            else -> emptyList()
        }
        if (uris.isNotEmpty() && job?.phase !is JoinJob.Phase.Merging) begin(uris)
    }

    fun begin(uris: List<Uri>, name: String? = null, clipTitles: List<String>? = null, sample: Boolean = false) {
        if (bringing || uris.isEmpty()) return
        bringing = true
        lifecycleScope.launch {
            try {
                open(Library.of(this@MainActivity).add(uris, name = name, clipTitles = clipTitles, sample = sample))
            } catch (e: Library.No) {
                Toast.makeText(
                    this@MainActivity,
                    when (e.why) {
                        Library.Refused.NO_ROOM -> R.string.no_room
                        Library.Refused.UNREADABLE -> R.string.unreadable
                    },
                    Toast.LENGTH_LONG,
                ).show()
            } finally { bringing = false }
        }
    }

    fun trySample() = begin(
        listOf(
            Uri.parse("android.resource://$packageName/${R.raw.sample1}"),
            Uri.parse("android.resource://$packageName/${R.raw.sample2}"),
        ),
        name = getString(R.string.sample_merge),
        clipTitles = listOf(getString(R.string.opening_clip), getString(R.string.main_take)),
        sample = true,
    )

    fun save(job: JoinJob) {
        if (!Library.of(this).maySave(job.project)) { showPro(Why.LIMIT); return }
        job.saveToGallery()
    }

    fun afterSaved(job: JoinJob) {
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
}
