package cc.yapcam.yaptitle

import android.content.Intent
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Where a video is chosen, and where the ones already captioned are. */
@Composable
fun Home(activity: MainActivity) {
    val library = Library.of(activity)
    val projects = library.projects
    var deleting by remember { mutableStateOf<Project?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { if (it != null) activity.go(MainActivity.Page.Language(it, sample = false)) }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { if (it != null) activity.go(MainActivity.Page.Language(it, sample = false)) }
    Column(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Yellow.copy(alpha = 0.10f), Color.Transparent), center = androidx.compose.ui.geometry.Offset(500f, -100f), radius = 1300f)).windowInsetsPadding(WindowInsets.safeDrawing), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.app_name), Modifier.weight(1f), fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold)
            if (!library.pro) Row(Modifier.clip(CircleShape).background(Card).clickable(role = Role.Button) { activity.showPro(MainActivity.Why.BROWSING) }.testTag("home-pro").padding(horizontal = 14.dp, vertical = 10.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ic_crown), null, Modifier.size(18.dp), tint = Yellow)
                Text(stringResource(R.string.pro_name), fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold)
            }
            Menu(activity) { files.launch(arrayOf("video/*")) }
        }
        if (projects.isEmpty()) Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).widthIn(max = 640.dp).padding(horizontal = 18.dp, vertical = 8.dp), Arrangement.spacedBy(18.dp)) { Welcome() }
        else LazyVerticalGrid(GridCells.Adaptive(150.dp), Modifier.weight(1f).widthIn(max = 900.dp), contentPadding = PaddingValues(18.dp, 8.dp, 18.dp, 18.dp), verticalArrangement = Arrangement.spacedBy(14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(projects, key = { it.id }) { Cover(library, it, { activity.open(it) }) { deleting = it } }
        }
        Column(Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
            WideButton(stringResource(R.string.choose), Modifier.fillMaxWidth().testTag("choose"), icon = R.drawable.ic_add) { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) }
            if (projects.isEmpty()) Box(Modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { activity.trySample() }.testTag("sample").padding(horizontal = 14.dp, vertical = 13.dp)) {
                if (activity.bringing) CircularProgressIndicator(Modifier.size(20.dp), color = Yellow, strokeWidth = 2.dp) else Text(stringResource(R.string.sample_try), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            }
        }
    }
    deleting?.let { project ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text(stringResource(R.string.delete_ask), fontSize = 20.sp, lineHeight = 26.sp) }, text = { Text(stringResource(R.string.saved_stay), color = Quiet) },
            confirmButton = { TextButton({ library.delete(project); deleting = null }, Modifier.testTag("delete")) { Text(stringResource(R.string.delete), color = Color(0xFFFF6B61)) } },
            dismissButton = { TextButton({ deleting = null }) { Text(stringResource(R.string.cancel), color = Color.White) } })
    }
}

@Composable
private fun Menu(activity: MainActivity, choose: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    val name = stringResource(R.string.app_name)
    Box {
        RoundIcon(R.drawable.ic_more, stringResource(R.string.more), Modifier.testTag("more")) { open = true }
        DropdownMenu(open, { open = false }) {
            @Composable fun line(text: String, icon: Int, tag: String, act: () -> Unit) = DropdownMenuItem({ Text(text) }, { open = false; act() }, Modifier.testTag(tag), leadingIcon = { Icon(painterResource(icon), null, Modifier.size(20.dp)) })
            line(stringResource(R.string.from_phone), R.drawable.ic_file, "menu-file", choose)
            line(stringResource(R.string.sample), R.drawable.ic_play, "menu-sample") { activity.trySample() }
            line(stringResource(R.string.rate, name), R.drawable.ic_star, "menu-rate") { activity.web(Store.IN_APP) }
            line(stringResource(R.string.share_app, name), R.drawable.ic_share, "menu-share") { activity.share(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, Store.PAGE)) }
            line(stringResource(R.string.help), R.drawable.ic_help, "menu-help") { activity.web(Store.HELP) }
            line(stringResource(R.string.privacy), R.drawable.ic_lock, "menu-privacy") { activity.web(Store.PRIVACY) }
            line(stringResource(if (Library.of(activity).pro) R.string.manage else R.string.restore), R.drawable.ic_crown, "menu-pro") { activity.showPro(MainActivity.Why.BROWSING) }
        }
    }
}

/** What the app does, shown by a caption in each look instead of told. */
@Composable
private fun ColumnScope.Welcome() {
    LookShow(Modifier.fillMaxWidth().height(230.dp).clip(RoundedCornerShape(26.dp)))
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
        Text(stringResource(R.string.welcome), fontSize = 27.sp, lineHeight = 33.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text(stringResource(R.string.welcome_note), color = Quiet, textAlign = TextAlign.Center)
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Card).padding(18.dp), Arrangement.spacedBy(14.dp)) {
        for ((icon, text) in listOf(R.drawable.ic_lock to stringResource(R.string.private_note), R.drawable.ic_globe to stringResource(R.string.hears, Speech.of(LocalContext.current).heard), R.drawable.ic_captions to stringResource(R.string.no_watermark)))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Icon(painterResource(icon), null, Modifier.size(22.dp), tint = Yellow); Text(text, fontSize = 15.sp, lineHeight = 21.sp) }
    }
}

/** Draws a caption where [Artist] puts it on a picture as large as this drawing. */
fun DrawScope.caption(p: Artist.Placed) {
    translate(p.x - p.bitmap.width / 2f, p.y - p.bitmap.height / 2f) {
        scale(p.scale, androidx.compose.ui.geometry.Offset(p.bitmap.width / 2f, p.bitmap.height / 2f)) { drawImage(p.bitmap.asImageBitmap(), alpha = p.alpha) }
    }
}

@Composable
private fun LookShow(modifier: Modifier) {
    val context = LocalContext.current
    val example = stringResource(R.string.example)
    val artist = remember { Artist(CaptionJob.faces(context)) }
    val shown = remember { listOf("marker", "spotlight", "neon", "hype", "paper", "novel").map { Look.named(it) } }
    val words = remember(example) { var at = 0.1; Captions.pieces(example).map { p -> val long = 0.2 + 0.03 * p.text.length; Word(p.text, at, at + long, p.spaced).also { at += long } } }
    val length = (words.lastOrNull()?.end ?: 1.0) + 1.1
    var time by remember { mutableDoubleStateOf(0.0) }
    var turn by remember { mutableStateOf(-1) }
    LaunchedEffect(example) {
        val began = withFrameNanos { it }
        while (true) {
            val now = (withFrameNanos { it } - began) / 1e9
            val next = (now / length).toInt() % shown.size
            if (next != turn) {
                val style = Style(size = 1.75, height = 0.5).take(shown[next])
                val lines = Captions.lines(words, style.copy(size = 1.2).room(360, 640))
                artist.show(if (lines.isEmpty()) lines else lines.dropLast(1) + lines.last().let { it.copy(end = length) }, style, java.util.Locale.getDefault().toLanguageTag())
                turn = next
            }
            time = now % length
        }
    }
    Box(modifier.clearAndSetSemantics { }) {
        Image(painterResource(R.drawable.stage), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.28f)))
        Canvas(Modifier.fillMaxSize()) { artist.at(time, size.width.toInt(), size.height.toInt())?.let { caption(it) } }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Cover(library: Library, project: Project, open: () -> Unit, delete: () -> Unit) {
    val picture by produceState<android.graphics.Bitmap?>(null, project.id) { value = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(library.cover(project).path) } }
    Box(Modifier.aspectRatio(3f / 4f).clip(RoundedCornerShape(18.dp)).background(Card).combinedClickable(onLongClick = delete, onClick = open).testTag("project")) {
        picture?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.8f))))
        Column(Modifier.align(Alignment.BottomStart).padding(12.dp), Arrangement.spacedBy(3.dp)) {
            Text(project.lines.firstOrNull { it.words.isNotEmpty() }?.text ?: "", fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(clock(project.seconds), fontSize = 12.sp, lineHeight = 16.sp)
                if (project.saved) Icon(painterResource(R.drawable.ic_check), null, Modifier.size(14.dp), tint = Yellow)
            }
        }
        RoundIcon(R.drawable.ic_delete, stringResource(R.string.delete), Modifier.align(Alignment.TopEnd).testTag("project-delete"), size = 48.dp, ground = Color.Transparent, tint = Color.White.copy(alpha = 0.9f), onClick = delete)
    }
}

/** Which language is spoken, asked before a video is heard: heard in the wrong one, every word would be wrong. */
@Composable
fun LanguagePage(activity: MainActivity, page: MainActivity.Page.Language) {
    val library = Library.of(activity)
    var chosen by remember { mutableStateOf(library.language ?: Speech.usual(activity)) }
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().padding(8.dp)) { RoundIcon(R.drawable.ic_close, stringResource(R.string.close), Modifier.testTag("back")) { activity.go(MainActivity.Page.Home) } }
        Text(stringResource(R.string.which_language), Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(horizontal = 22.dp), fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold)
        Languages(chosen, Modifier.weight(1f).widthIn(max = 520.dp)) { chosen = it }
        val speech = Speech.of(activity)
        Column(Modifier.widthIn(max = 520.dp).padding(horizontal = 22.dp, vertical = 12.dp), Arrangement.spacedBy(10.dp)) {
            speech.pack(chosen)?.takeIf { !speech.ready(it) }?.let { Text(stringResource(R.string.needs_files, it.megabytes), color = Quiet, fontSize = 14.sp, lineHeight = 20.sp) }
            WideButton(stringResource(R.string.write), Modifier.fillMaxWidth().testTag("begin"), enabled = !activity.bringing) { activity.begin(page.video, chosen, page.sample) }
        }
    }
}

/** Every language the app hears, the phone's own first. */
@Composable
fun Languages(chosen: String, modifier: Modifier = Modifier, choose: (String) -> Unit) {
    val context = LocalContext.current
    val speech = Speech.of(context)
    val all = remember { val own = Speech.usual(context); speech.languages.sortedWith(compareBy({ it != chosen && it != own }, { it != own }, { Speech.nameOf(it) })) }
    LazyColumn(modifier.fillMaxWidth(), rememberLazyListState(), contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)) {
        items(all) { language ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (language == chosen) Yellow.copy(alpha = 0.16f) else Color.Transparent).clickable(role = Role.RadioButton) { choose(language) }.testTag("language-$language").padding(horizontal = 12.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(Speech.nameOf(language), Modifier.weight(1f), fontWeight = if (language == chosen) FontWeight.SemiBold else FontWeight.Normal)
                if (language == chosen) Icon(painterResource(R.drawable.ic_check), null, Modifier.size(20.dp), tint = Yellow)
            }
        }
    }
}
