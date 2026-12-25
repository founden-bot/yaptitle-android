package cc.yapcam.yaptwin

import android.Manifest
import android.content.ClipData
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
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

/** One window: the camera, what was filmed, the take at work, and the plans over them. */
class MainActivity : ComponentActivity() {
    sealed interface Page { object Camera : Page; object Takes : Page; class Edit(val job: TakeJob, val back: Page) : Page; class Pro(val why: Why, val back: Page) : Page }
    enum class Why { BROWSING, LIMIT, APART }

    var page by mutableStateOf<Page>(Page.Camera)
        private set
    lateinit var stage: Stage
        private set
    private var asking = false
    private var shown = false
    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { asking = false; if (shown && page is Page.Camera) stage.start() }

    @OptIn(ExperimentalComposeUiApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        stage = Stage(applicationContext) { take -> if (page is Page.Camera) go(Page.Edit(TakeJob(applicationContext, take), Page.Camera)) }
        savedInstanceState?.getString("open")?.let { id -> Library.of(this).takes.firstOrNull { it.id == id }?.let { page = Page.Edit(TakeJob(applicationContext, it), Page.Camera) } }
        setContent {
            AppTheme {
                Box(Modifier.fillMaxSize().background(Ground).semantics { testTagsAsResourceId = true }) {
                    when (val p = page) {
                        is Page.Camera -> CameraPage(this@MainActivity, stage)
                        is Page.Takes -> { BackHandler { go(Page.Camera) }; TakesPage(this@MainActivity) }
                        is Page.Edit -> key(p.job) { BackHandler { if (p.job.phase !is TakeJob.Phase.Saving) go(p.back) }; EditorPage(this@MainActivity, p.job) }
                        is Page.Pro -> { BackHandler { closePro() }; ProPage(this@MainActivity, p.why) }
                    }
                }
            }
        }
    }

    override fun onStart() { super.onStart(); shown = true; if (page is Page.Camera) film() }
    override fun onResume() { super.onResume(); Shop.of(this).open() }
    override fun onStop() { super.onStop(); shown = false; stage.rest(); job?.pause(); Library.of(this).flush() }
    override fun onDestroy() { super.onDestroy(); job?.leave(); stage.close() }
    override fun onSaveInstanceState(outState: Bundle) { super.onSaveInstanceState(outState); outState.putString("open", job?.take?.id) }

    /** The cameras start, once the person was asked for them. */
    private fun film() {
        @Suppress("DEPRECATION") run { stage.screenTurn = windowManager.defaultDisplay.rotation * 90 }
        val asked = getPreferences(MODE_PRIVATE)
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED && !asked.getBoolean("asked", false) && Stage.clips == null) {
            if (asking) return
            asking = true; asked.edit().putBoolean("asked", true).apply()
            permissions.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
        } else stage.start()
    }
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) { super.onConfigurationChanged(newConfig); @Suppress("DEPRECATION") run { stage.screenTurn = windowManager.defaultDisplay.rotation * 90 } }

    /** The take at work, also while the plans are shown over it. */
    val job: TakeJob? get() = when (val p = page) { is Page.Edit -> p.job; is Page.Pro -> (p.back as? Page.Edit)?.job; else -> null }

    fun go(to: Page) {
        val before = job; val filmed = page is Page.Camera
        if (filmed && to !is Page.Camera) stage.rest()
        page = to
        if (before != null && before !== job) before.leave()
        if (!filmed && to is Page.Camera && shown) film()
    }

    fun open(take: Take) = go(Page.Edit(TakeJob(applicationContext, take), if (page is Page.Takes) Page.Takes else Page.Camera))
    fun trySample() { val from = page; lifecycleScope.launch { val take = Library.of(this@MainActivity).sample(); if (page === from) open(take) } }

    fun showPro(why: Why) { job?.pause(); go(Page.Pro(why, page)) }
    fun closePro() {
        val from = page as? Page.Pro ?: return
        go(from.back)
        // Pro bought where saving stopped: the save goes on.
        if (Library.of(this).pro && from.why != Why.BROWSING) (from.back as? Page.Edit)?.job?.save(apart = from.why == Why.APART)
    }
    fun saveFirst() { val from = page as? Page.Pro ?: return; go(from.back); job?.save(seconds = Library.FREE_SECONDS) }

    fun save(job: TakeJob) { if (job.isLong && !Library.of(this).pro) showPro(Why.LIMIT) else job.save() }
    /** Each camera's own video as well: with Pro, and free to try on photos and the sample. */
    fun saveApart(job: TakeJob) { if (Library.of(this).pro || job.take.photo || job.take.sample) job.save(apart = true) else showPro(Why.APART) }

    /** A second video of one's own is saved and looked at: the moment to ask what they think of the app, by Google Play's own question. */
    fun afterSaved() { val library = Library.of(this); if (library.saves >= 2 && !library.asked) { library.markAsked(); Rating.ask(this) } }

    fun keepOn(on: Boolean) { if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    fun settings() { runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))) } }
    fun web(address: String) { runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(address))) } }
    fun share(what: Intent) {
        // As clip data the phone may read it as well, and shows a picture of the video beside its name.
        @Suppress("DEPRECATION") what.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)?.let { what.clipData = ClipData.newUri(contentResolver, null, it) }
        runCatching { startActivity(Intent.createChooser(what, null).putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(this, MainActivity::class.java)))) }
    }
}
