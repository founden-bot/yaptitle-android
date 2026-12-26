package cc.yapcam.yapscribe

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    enum class Why { BROWSE, LIMIT }

    private var openProject by mutableStateOf<Project?>(null)
    private var proWhy by mutableStateOf<Why?>(null)
    var busy by mutableStateOf(false)
        private set
    var errorMessage by mutableStateOf<String?>(null)

    private val pickVideo = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) importUri(uri)
    }

    private val pickFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importUri(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= 29) {
            Ear.traditional = { text ->
                runCatching {
                    android.icu.text.Transliterator.getInstance("Simplified-Traditional").transliterate(text)
                }.getOrDefault(text)
            }
        }
        handleIntent(intent)
        setContent {
            YapscribeTheme {
                Box(Modifier.fillMaxSize().then(Tagged)) {
                    BackHandler(enabled = proWhy != null || openProject != null) {
                        when {
                            proWhy != null -> proWhy = null
                            openProject != null -> openProject = null
                        }
                    }
                    when {
                        proWhy != null -> ProPage(this@MainActivity, proWhy!!)
                        openProject != null -> ScribePage(this@MainActivity, openProject!!) { openProject = null }
                        else -> HomePage(this@MainActivity) { openProject = it }
                    }
                }
            }
        }
    }

    /** What was bought is read every time the app comes forward: a purchase on another device, or one that was still waiting. */
    override fun onResume() { super.onResume(); Shop.of(this).open() }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.getBooleanExtra("fresh", false)) Library.of(this).clearAll()
        if (intent.hasExtra("week_used")) Library.of(this).resetWeekForTest(intent.getBooleanExtra("week_used", false))
        if (intent.getBooleanExtra("show_pro", false)) {
            proWhy = Why.BROWSE
            return
        }
        val uri: Uri? = when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_STREAM)
            else -> null
        }
        if (uri != null) importUri(uri)
    }

    fun chooseVideo() {
        pickVideo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
    }

    fun chooseFile() {
        pickFile.launch(arrayOf("video/*", "audio/*"))
    }

    fun openSample() {
        busy = true
        lifecycleScope.launch {
            val result = runCatching { withContext(Dispatchers.IO) { Library.of(this@MainActivity).addSample() } }
            busy = false
            result.onSuccess { openProject = it }.onFailure { errorMessage = getString(R.string.unreadable) }
        }
    }

    fun importUri(uri: Uri) {
        busy = true
        lifecycleScope.launch {
            val result = runCatching { withContext(Dispatchers.IO) { Library.of(this@MainActivity).addFromUri(uri) } }
            busy = false
            result.onSuccess { openProject = it }.onFailure { errorMessage = getString(R.string.unreadable) }
        }
    }

    fun showPro(why: Why) {
        proWhy = why
    }

    fun closePro() {
        proWhy = null
    }

    fun web(url: String) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    }

    fun shareFile(uri: Uri, mime: String) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { startActivity(Intent.createChooser(send, getString(R.string.share))) }
    }
}
