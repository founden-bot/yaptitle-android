package cc.yapcam.yaptitle

import android.content.Intent
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import java.text.NumberFormat
import java.util.Locale

private enum class Tool { LOOK, ADJUST, TEXT }

/** A video with its captions: watch them, choose how they look, correct them, save the video. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Editor(activity: MainActivity, job: CaptionJob) {
    val phase = job.phase
    val saving = phase is CaptionJob.Phase.Saving
    val ready = phase is CaptionJob.Phase.Ready
    var tool by rememberSaveable { mutableStateOf(Tool.LOOK) }
    var languages by remember { mutableStateOf(false) }
    val typing = WindowInsets.isImeVisible && tool == Tool.TEXT
    val screen = LocalView.current
    SideEffect { screen.keepScreenOn = !ready || job.playing }
    LaunchedEffect(job) { job.open() }
    LaunchedEffect(job.playing) { while (job.playing) { withFrameNanos { }; job.player?.let { if (it.isPlaying) job.time = it.currentPosition / 1000.0 } } }
    fun closeSaved() { job.saved = null; activity.afterSaved(job) }
    // A video being saved is finished first: leaving would throw away what was written.
    BackHandler { when { saving -> Unit; job.saved != null -> closeSaved(); ready && tool == Tool.TEXT -> tool = Tool.LOOK; else -> activity.go(MainActivity.Page.Home) } }

    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        if (!typing) Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!saving) RoundIcon(R.drawable.ic_back, stringResource(R.string.close), Modifier.testTag("back")) { activity.go(MainActivity.Page.Home) }
            Spacer(Modifier.weight(1f))
            if (ready) Box(Modifier.clip(CircleShape).background(Yellow).clickable(role = Role.Button) { activity.save(job) }.testTag("save").padding(horizontal = 24.dp, vertical = 12.dp)) { Text(stringResource(R.string.save), color = OnYellow, fontWeight = FontWeight.SemiBold) }
        }
        when (phase) {
            is CaptionJob.Phase.Fetching, is CaptionJob.Phase.Listening -> Working(phase, Modifier.weight(1f))
            is CaptionJob.Phase.Failed -> Failed(job, phase, Modifier.weight(1f)) { languages = true }
            else -> {
                val panel: @Composable (Modifier, Boolean) -> Unit = { modifier, tall ->
                    Box(modifier, Alignment.Center) {
                        when {
                            saving -> Saving((phase as CaptionJob.Phase.Saving).done)
                            tool == Tool.LOOK -> Looks(job, tall)
                            tool == Tool.ADJUST -> Adjust(job)
                            else -> Words(job, activity.job === job) { languages = true }
                        }
                    }
                }
                // A phone or tablet on its side has the tools beside the video.
                if (LocalConfiguration.current.run { screenWidthDp > screenHeightDp }) Row(Modifier.weight(1f)) {
                    Column(Modifier.weight(1.1f).fillMaxHeight()) { Stage(job, saving, Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp)); if (!typing) Bar(job, saving) }
                    Column(Modifier.weight(1f).fillMaxHeight()) { panel(Modifier.weight(1f).fillMaxWidth(), true); if (!saving && !typing) Tabs(tool) { tool = it } }
                } else Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Stage(job, saving, Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp))
                    if (!typing) Bar(job, saving)
                    if (tool == Tool.TEXT && !saving) panel(Modifier.weight(1.15f).widthIn(max = 640.dp).fillMaxWidth(), false) else panel(Modifier.height(if (tool == Tool.ADJUST && LocalConfiguration.current.screenHeightDp > 700) 236.dp else 172.dp).widthIn(max = 720.dp).fillMaxWidth(), false)
                    if (!saving && !typing) Tabs(tool) { tool = it }
                }
            }
        }
    }
    if (languages) Dialog({ languages = false }, DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Tagged.padding(20.dp).widthIn(max = 480.dp).heightIn(max = 640.dp).clip(RoundedCornerShape(24.dp)).background(Card).padding(vertical = 14.dp)) {
            Text(stringResource(R.string.spoken_language), Modifier.padding(horizontal = 24.dp, vertical = 8.dp), fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Languages(job.project.language, Modifier.weight(1f, fill = false)) { languages = false; if (it != job.project.language || phase is CaptionJob.Phase.Failed) { tool = Tool.LOOK; job.hearAgain(it) } }
        }
    }
    job.saved?.let { SavedSheet(activity, job, it, ::closeSaved) }
    job.trouble?.let { AlertDialog(onDismissRequest = { job.trouble = null }, modifier = Tagged, text = { Text(stringResource(it)) }, confirmButton = { TextButton({ job.trouble = null }) { Text(stringResource(R.string.close)) } }) }
}

// Hearing the video

@Composable
private fun Working(phase: CaptionJob.Phase, modifier: Modifier) {
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(30.dp).testTag("working"), Arrangement.spacedBy(18.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        val done = when (phase) { is CaptionJob.Phase.Fetching -> phase.percent / 100f; is CaptionJob.Phase.Listening -> phase.done.toFloat(); else -> 0f }
        if (done > 0f) LinearProgressIndicator({ done }, Modifier.widthIn(max = 260.dp).fillMaxWidth(), color = Yellow, trackColor = Card) else CircularProgressIndicator(color = Yellow)
        Text(if (phase is CaptionJob.Phase.Fetching) stringResource(R.string.fetching, phase.percent, phase.megabytes) else stringResource(R.string.writing), fontWeight = FontWeight.SemiBold, fontSize = 18.sp, lineHeight = 24.sp, textAlign = TextAlign.Center)
        // The words appear as they are heard, which says better than a bar that it works.
        if (phase is CaptionJob.Phase.Listening && phase.words.isNotEmpty()) Text(phase.words.takeLast(110), Modifier.widthIn(max = 420.dp).heightIn(min = 66.dp), textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.StartEllipsis)
        Text(stringResource(if (phase is CaptionJob.Phase.Fetching) R.string.offline else R.string.private_note), Modifier.widthIn(max = 420.dp), color = Quiet, fontSize = 15.sp, lineHeight = 21.sp, textAlign = TextAlign.Center)
    }
}

@Composable
private fun Failed(job: CaptionJob, phase: CaptionJob.Phase.Failed, modifier: Modifier, choose: () -> Unit) {
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(30.dp).testTag("failed"), Arrangement.spacedBy(18.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        Icon(painterResource(R.drawable.ic_captions), null, Modifier.size(44.dp), tint = Quiet)
        Text(stringResource(phase.text), Modifier.widthIn(max = 420.dp), textAlign = TextAlign.Center)
        WideButton(stringResource(R.string.spoken_language) + ": " + Speech.nameOf(job.project.language), filled = false, onClick = choose)
        WideButton(stringResource(R.string.try_again), Modifier.testTag("again")) { job.hearAgain() }
    }
}

// The video

/** The video with its captions. A tap plays or pauses; the captions are dragged to where they should stand. */
@Composable
private fun Stage(job: CaptionJob, saving: Boolean, modifier: Modifier) {
    var dragging by remember { mutableStateOf(false) }
    val share = job.project.width.toFloat() / job.project.height
    BoxWithConstraints(modifier, Alignment.Center) {
        val wide = min(maxWidth, maxHeight * share)
        val now = job.lines.lastOrNull { it.start <= job.time && job.time < it.end }?.text?.ifEmpty { null } ?: stringResource(R.string.your_video)
        val play = stringResource(if (job.playing) R.string.pause else R.string.play)
        Box(
            Modifier.size(wide, wide / share).clip(RoundedCornerShape(18.dp)).background(Color.Black).testTag("video")
                .semantics { contentDescription = now; role = Role.Button; onClick(play) { if (!saving) job.playOrPause(); true } }
                .pointerInput(job, saving) { if (!saving) detectTapGestures { job.playOrPause() } }
                .pointerInput(job, saving) {
                    if (!saving) detectVerticalDragGestures({ dragging = true; job.rest() }, { dragging = false }, { dragging = false }) { change, by ->
                        change.consume()
                        job.set(job.style.copy(height = (job.style.height - by / size.height).coerceIn(0.05, 0.95)))
                    }
                },
            Alignment.Center,
        ) {
            AndroidView({ TextureView(it) }, Modifier.fillMaxSize(), onRelease = { job.player?.clearVideoTextureView(it) }) { job.player?.setVideoTextureView(it) }
            Canvas(Modifier.fillMaxSize()) {
                job.project
                job.artist.at(job.time, size.width.toInt(), size.height.toInt())?.let { caption(it) }
            }
            if (!job.playing && !dragging && !saving) Box(Modifier.size(64.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.45f)), Alignment.Center) { Icon(painterResource(R.drawable.ic_play), null, Modifier.size(34.dp)) }
            if (dragging) Box(Modifier.align(Alignment.TopCenter).offset(y = wide / share * (1 - job.style.height).toFloat()).fillMaxWidth().height(1.5.dp).background(Yellow))
        }
    }
}

@Composable
private fun Bar(job: CaptionJob, saving: Boolean) {
    // A video's time runs from left to right in every language.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) { Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 18.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        RoundIcon(if (job.playing) R.drawable.ic_pause else R.drawable.ic_play, stringResource(if (job.playing) R.string.pause else R.string.play), Modifier.testTag("play"), enabled = !saving) { job.playOrPause() }
        val label = stringResource(R.string.place)
        val length = job.project.seconds.toFloat().coerceAtLeast(0.1f)
        Slider(job.time.toFloat().coerceIn(0f, length), { job.go(it.toDouble()) }, Modifier.weight(1f).semantics { contentDescription = label }, enabled = !saving, valueRange = 0f..length)
        Text(clock(job.time), color = Quiet, fontSize = 13.sp)
    } }
}

// The tools

@Composable
private fun Tabs(tool: Tool, choose: (Tool) -> Unit) {
    Row(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp)) {
        for ((one, icon, name) in listOf(Triple(Tool.LOOK, R.drawable.ic_looks, R.string.looks), Triple(Tool.ADJUST, R.drawable.ic_adjust, R.string.adjust), Triple(Tool.TEXT, R.drawable.ic_edit, R.string.edit_text))) {
            val color = if (one == tool) Yellow else Color.White
            Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).clickable(role = Role.Tab) { choose(one) }.semantics { selected = one == tool }.testTag("tab-$one").padding(horizontal = 4.dp, vertical = 8.dp), Arrangement.spacedBy(3.dp), Alignment.CenterHorizontally) {
                Icon(painterResource(icon), null, Modifier.size(24.dp), tint = color)
                Text(stringResource(name), color = color, fontSize = 12.sp, lineHeight = 16.sp, textAlign = TextAlign.Center, maxLines = 2)
            }
        }
    }
}

/** The looks, each button written in its own, with words of this video. */
@Composable
private fun Looks(job: CaptionJob, tall: Boolean) {
    val words = job.lines.firstOrNull { it.words.isNotEmpty() }?.words.orEmpty()
    val state = rememberLazyGridState((Look.all.indexOfFirst { it.id == job.style.look } - 2).coerceAtLeast(0))
    val gap = Arrangement.spacedBy(10.dp)
    if (tall) LazyVerticalGrid(GridCells.Adaptive(104.dp), Modifier.fillMaxSize(), state, PaddingValues(12.dp), verticalArrangement = gap, horizontalArrangement = gap) { items(Look.all, key = { it.id }) { LookButton(job, it, words) } }
    else LazyHorizontalGrid(GridCells.Fixed(2), Modifier.height(154.dp).fillMaxWidth(), state, PaddingValues(horizontal = 16.dp), horizontalArrangement = gap, verticalArrangement = gap) { items(Look.all, key = { it.id }) { LookButton(job, it, words) } }
}

@Composable
private fun LookButton(job: CaptionJob, look: Look, words: List<Word>) {
    val chosen = job.style.look == look.id
    val style = if (chosen) job.style.copy(size = 1.0) else Style().take(look)
    val shape = RoundedCornerShape(16.dp)
    val context = LocalContext.current
    val density = LocalDensity.current
    val picture = remember(look.id, words, style.tint, style.ink) {
        val dense = words.firstOrNull()?.let { Captions.dense(it.text) } == true
        val some = words.take(if (look.fill == Look.Fill.ONE) 1 else if (dense) 4 else 3).mapIndexed { i, w -> w.copy(start = i.toDouble(), end = i + 1.0) }
        with(density) { Artist(CaptionJob.faces(context)).draw(Line(0, some, 0.0, some.size.toDouble()), 0, style, (if (look.fill == Look.Fill.ONE) 24.dp else 17.dp).toPx(), 90.dp.toPx(), Locale.forLanguageTag(job.project.language))?.asImageBitmap() }
    }
    Box(Modifier.size(104.dp, 72.dp).clip(shape).background(Color(0xFF2A2C31)).border(if (chosen) 2.5.dp else 1.dp, if (chosen) Yellow else Edge, shape)
        .clickable(role = Role.RadioButton) { if (!chosen) job.set(job.style.take(look)) }.semantics { contentDescription = look.id.replaceFirstChar { it.uppercase() }; selected = chosen }.testTag("look-${look.id}").padding(5.dp), Alignment.Center) {
        picture?.let { Image(it, null) }
    }
}

private val COLORS = listOf(0xFFFFFFFF, 0xFFFFD60A, 0xFFFF9F0A, 0xFFFF3B30, 0xFFFF7AC6, 0xFFB35CFF, 0xFF7C5CFF, 0xFF2F7BFF, 0xFF21E6FF, 0xFF35F06B, 0xFF0A0A0D).map { it.toInt() }

/** What is most often changed comes first; the place, which a finger on the video changes too, last. */
@Composable
private fun Adjust(job: CaptionJob) {
    val style = job.style
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 4.dp), Arrangement.spacedBy(12.dp)) {
        val size = stringResource(R.string.text_size)
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Text("A", color = Quiet, fontSize = 14.sp)
            Slider(style.size.toFloat(), { job.set(job.style.copy(size = it.toDouble())) }, Modifier.weight(1f).heightIn(max = 40.dp).semantics { contentDescription = size }.testTag("size"), valueRange = 0.6f..1.7f)
            Text("A", color = Quiet, fontSize = 24.sp)
        }
        if (style.chosen.usesTint) Colors(stringResource(R.string.highlight_color), style.chosen.tint, style.tintColor) { job.set(job.style.copy(tint = it)) }
        Colors(stringResource(R.string.text_color), style.chosen.ink, style.inkColor) { job.set(job.style.copy(ink = it)) }
        Choices(stringResource(R.string.words_at_once), listOf(Look.Fill.ONE to stringResource(R.string.one_word), Look.Fill.FEW to stringResource(R.string.a_few), Look.Fill.LINE to stringResource(R.string.a_line)), style.filling, Modifier.fillMaxWidth()) { job.set(job.style.copy(fill = it)) }
        Choices(stringResource(R.string.position), listOf(0.84 to stringResource(R.string.top), 0.5 to stringResource(R.string.middle), 0.27 to stringResource(R.string.bottom)), if (style.height > 0.66) 0.84 else if (style.height > 0.4) 0.5 else 0.27, Modifier.fillMaxWidth()) { job.set(job.style.copy(height = it)) }
    }
}

/** The look's own color first, then others that read on any video. */
@Composable
private fun Colors(label: String, own: Int, chosen: Int, choose: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp)) {
        Text(label, color = Quiet, fontSize = 13.sp, lineHeight = 17.sp)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
            for (color in (listOf(own) + COLORS).distinct()) Box(Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.RadioButton) { choose(color) }.semantics { contentDescription = "$label #%06X".format(color and 0xFFFFFF); selected = color == chosen }.padding(6.dp), Alignment.Center) {
                Box(Modifier.fillMaxSize().clip(CircleShape).background(Color(color)).border(if (color == chosen) 3.dp else 1.dp, if (color == chosen) (if (color == own && color == Look.YELLOW) Color.White else Yellow) else Edge, CircleShape))
            }
        }
    }
}

/** Every caption as a line of text. A correction shows on the video at once. */
@Composable
private fun Words(job: CaptionJob, shown: Boolean, choose: () -> Unit) {
    var again by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    if (shown) LazyColumn(Modifier.fillMaxSize().testTag("lines"), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item { Text(stringResource(R.string.add_line_hint) + " " + stringResource(R.string.empty_line), Modifier.padding(horizontal = 4.dp), color = Quiet, fontSize = 13.sp, lineHeight = 18.sp) }
        items(job.lines, key = { it.id }) { line -> LineField(job, line) }
        item {
            Column(Modifier.padding(top = 10.dp), Arrangement.spacedBy(10.dp)) {
                WideButton(stringResource(R.string.spoken_language) + ": " + Speech.nameOf(job.project.language), Modifier.fillMaxWidth().testTag("spoken"), filled = false) { focus.clearFocus(); choose() }
                WideButton(stringResource(R.string.write_again), Modifier.fillMaxWidth(), filled = false) { focus.clearFocus(); if (job.project.corrected) again = true else job.hearAgain() }
            }
        }
    }
    if (again) AlertDialog(onDismissRequest = { again = false }, modifier = Tagged, title = { Text(stringResource(R.string.write_again), fontSize = 20.sp, lineHeight = 26.sp) }, text = { Text(stringResource(R.string.writes_anew), color = Quiet) },
        confirmButton = { TextButton({ again = false; job.hearAgain() }) { Text(stringResource(R.string.write_again)) } }, dismissButton = { TextButton({ again = false }) { Text(stringResource(R.string.cancel), color = Color.White) } })
}

@Composable
private fun LineField(job: CaptionJob, line: Line) {
    val text = rememberTextFieldState(line.text)
    var writing by remember { mutableStateOf(false) }
    LaunchedEffect(text) { var before = text.text.toString(); snapshotFlow { text.text.toString() }.collect { if (it != before) { before = it; job.correct(line.id, it) } } }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (writing) Color(0xFF2A2D33) else Card).padding(horizontal = 14.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Text(clock(line.start), color = Quiet, fontSize = 13.sp)
        BasicTextField(text, Modifier.weight(1f).onFocusChanged { writing = it.isFocused; if (it.isFocused) job.reveal(line) }.testTag("line-${line.id}").padding(vertical = 14.dp), textStyle = LocalTextStyle.current.copy(color = Color.White), cursorBrush = SolidColor(Yellow))
    }
}

// Saving

@Composable
private fun Saving(done: Double) {
    Column(Modifier.fillMaxWidth().padding(24.dp).testTag("saving"), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
        LinearProgressIndicator({ done.toFloat() }, Modifier.widthIn(max = 280.dp).fillMaxWidth(), color = Yellow, trackColor = Card)
        Text(stringResource(R.string.saving, NumberFormat.getPercentInstance().format(done)), color = Quiet, textAlign = TextAlign.Center)
    }
}

/** The video is on the phone: share it, or take its subtitle file. */
@Composable
private fun SavedSheet(activity: MainActivity, job: CaptionJob, saved: CaptionJob.Saved, close: () -> Unit) {
    val pro = stringResource(R.string.pro_name)
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)).pointerInput(Unit) { detectTapGestures { close() } }, Alignment.BottomCenter) {
        Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(Color(0xFF15171B)).pointerInput(Unit) { detectTapGestures { } }
            .windowInsetsPadding(WindowInsets.safeDrawing).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 22.dp), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
            Box(Modifier.size(56.dp).clip(CircleShape).background(Yellow), Alignment.Center) { Icon(painterResource(R.drawable.ic_check), null, Modifier.size(32.dp), tint = OnYellow) }
            Text(stringResource(R.string.saved), Modifier.testTag("saved"), fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            if (Library.of(activity).weekUsed && !job.project.sample) Row(Modifier.clip(RoundedCornerShape(16.dp)).background(Card).clickable(role = Role.Button) { job.saved = null; activity.showPro(MainActivity.Why.BROWSING) }.testTag("saved-pro").padding(14.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ic_crown), null, Modifier.size(22.dp), tint = Yellow)
                Text(stringResource(R.string.that_was, pro), Modifier.weight(1f), fontSize = 15.sp, lineHeight = 20.sp)
            }
            WideButton(stringResource(R.string.share), Modifier.fillMaxWidth().testTag("share"), icon = R.drawable.ic_share) { activity.share(Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, saved.video).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
            WideButton(stringResource(R.string.subtitle_file), Modifier.fillMaxWidth().testTag("subtitles"), filled = false) {
                val file = FileProvider.getUriForFile(activity, "${activity.packageName}.files", saved.subtitles)
                activity.share(Intent(Intent.ACTION_SEND).setType("application/x-subrip").putExtra(Intent.EXTRA_STREAM, file).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            }
            TextButton(close, Modifier.testTag("saved-done")) { Text(stringResource(R.string.done), color = Color.White, fontWeight = FontWeight.SemiBold) }
        }
    }
}
