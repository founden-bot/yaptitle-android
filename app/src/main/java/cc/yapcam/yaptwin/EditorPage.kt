package cc.yapcam.yaptwin

import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.NumberFormat

/** A take after filming: the layout, the shape and the moments the cameras change places are all chosen here. */
@Composable
fun EditorPage(activity: MainActivity, job: TakeJob) {
    var asked by remember { mutableStateOf(false) }
    val busy = job.phase is TakeJob.Phase.Saving
    LaunchedEffect(busy) { activity.keepOn(busy) }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(bottom = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
            Head(activity, job) { asked = true }
            Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp), Alignment.Center) { Picture(job) }
            Column(Modifier.widthIn(max = 560.dp).padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp)) {
                if (!job.take.photo) Timeline(job)
                Tools(job)
            }
        }
        (job.phase as? TakeJob.Phase.Saving)?.let { Saving(it.share) }
        job.saved?.let { SavedPanel(activity, job, it) }
    }
    if (asked) DeleteQuestion({ asked = false }) { asked = false; activity.go((activity.page as? MainActivity.Page.Edit)?.back ?: MainActivity.Page.Camera); Library.of(activity).delete(job.take) }
}

@Composable
fun DeleteQuestion(leave: () -> Unit, delete: () -> Unit) = AlertDialog(leave, { TextButton(delete, Modifier.testTag("delete")) { Text(stringResource(R.string.delete), color = Color(0xFFFF6961)) } }, Tagged, { TextButton(leave) { Text(stringResource(R.string.cancel)) } }, title = { Text(stringResource(R.string.delete_ask)) }, text = { Text(stringResource(R.string.saved_stay)) }, containerColor = Card)

@Composable
private fun Head(activity: MainActivity, job: TakeJob, ask: () -> Unit) = Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp).padding(top = 4.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
    RoundIcon(R.drawable.ic_close, stringResource(R.string.close), Modifier.testTag("editor-close")) { (activity.page as? MainActivity.Page.Edit)?.let { activity.go(it.back) } }
    Spacer(Modifier.weight(1f))
    var open by remember { mutableStateOf(false) }
    Box {
        RoundIcon(R.drawable.ic_more, stringResource(R.string.more), Modifier.testTag("editor-more")) { open = true }
        DropdownMenu(open, { open = false }, Tagged, containerColor = Color(0xFF2A3330)) {
            DropdownMenuItem({ Text(stringResource(R.string.apart)) }, { open = false; activity.saveApart(job) }, Modifier.testTag("apart"), leadingIcon = { Icon(painterResource(R.drawable.ic_apart), null, Modifier.size(22.dp)) })
            DropdownMenuItem({ Text(stringResource(R.string.mirror)) }, { job.set(job.take.layout.copy(mirrored = !job.take.layout.mirrored)) }, Modifier.testTag("mirror"), leadingIcon = { Icon(painterResource(R.drawable.ic_face), null, Modifier.size(22.dp)) },
                trailingIcon = { if (job.take.layout.mirrored) Icon(painterResource(R.drawable.ic_check), null, Modifier.size(20.dp), tint = Mint) })
            DropdownMenuItem({ Text(stringResource(R.string.delete), color = Color(0xFFFF6961)) }, { open = false; ask() }, Modifier.testTag("delete-this"), leadingIcon = { Icon(painterResource(R.drawable.ic_delete), null, Modifier.size(22.dp), tint = Color(0xFFFF6961)) })
        }
    }
    WideButton(stringResource(R.string.save), Modifier.testTag("save"), enabled = job.phase == TakeJob.Phase.Ready) { activity.save(job) }
}

@Composable
private fun Picture(job: TakeJob) = BoxWithConstraints(contentAlignment = Alignment.Center) {
    val shape = job.take.layout.shape; val share = minOf(maxWidth / shape.width, maxHeight / shape.height); val wide = share * shape.width; val high = share * shape.height
    val density = LocalDensity.current; val w = with(density) { wide.toPx() }; val h = with(density) { high.toPx() }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(Modifier.size(wide, high).clip(RoundedCornerShape(16.dp)).background(Color.Black).testTag("stage"), Alignment.Center) {
            Screen(Modifier.fillMaxSize(), job::show, job::hide)
            when (job.phase) { TakeJob.Phase.Failed -> Text(stringResource(R.string.not_opened), Modifier.padding(20.dp), color = Quiet, textAlign = TextAlign.Center); TakeJob.Phase.Opening -> CircularProgressIndicator(); else -> Unit }
            Box(Modifier.fillMaxSize().pointerInput(job) { detectTransformGestures { _, _, by, _ -> if (by != 1f && job.take.layout.style == Layout.Style.WINDOW) job.set(job.take.layout.run { copy(size = (size * by).coerceIn(Layout.SMALLEST, Layout.LARGEST)) }) } })
            var held by remember { mutableStateOf<Offset?>(null) }
            job.take.layout.pieces(w, h).other?.let { box ->
                val name = stringResource(R.string.swap)
                Box(Modifier.align(Alignment.TopStart).absoluteOffset(with(density) { box.x.toDp() }, with(density) { box.y.toDp() }).size(with(density) { box.width.toDp() }, with(density) { box.height.toDp() }).semantics { contentDescription = name }.testTag("small")
                    .pointerInput(job) { detectTapGestures { job.change() } }
                    .pointerInput(job, w, h) {
                        detectDragGestures(onDragStart = { job.take.layout.pieces(w, h).other?.let { held = Offset(it.middleX, it.middleY) } }, onDragEnd = { held = null }, onDragCancel = { held = null }) { _, by ->
                            val from = held ?: return@detectDragGestures
                            if (job.take.layout.style != Layout.Style.WINDOW) return@detectDragGestures
                            val to = from + by; held = to; job.set(job.take.layout.copy(x = (to.x / w).coerceIn(0f, 1f), y = (to.y / h).coerceIn(0f, 1f)))
                        }
                    })
            }
        }
    }
}

/** The video as a band: which camera leads from when to when. Tapping or dragging goes there. */
@Composable
private fun Timeline(job: TakeJob) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
    RoundIcon(if (job.playing) R.drawable.ic_pause else R.drawable.ic_play, stringResource(if (job.playing) R.string.pause else R.string.play), Modifier.testTag("play")) { if (job.playing) job.pause() else job.play() }
    val back = painterResource(R.drawable.ic_camera); val face = painterResource(R.drawable.ic_face); val take = job.take; val long = take.seconds.coerceAtLeast(0.1)
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Canvas(Modifier.weight(1f).height(44.dp).semantics { stateDescription = "${take.switches.size}" }.testTag("timeline").pointerInput(job) {
            awaitEachGesture {
                val down = awaitFirstDown(); job.pause()
                fun go(x: Float) = job.go((x / size.width).toDouble() * job.take.seconds)
                go(down.position.x); down.consume(); drag(down.id) { go(it.position.x); it.consume() }
            }
        }) {
            val marks = listOf(0.0) + take.switches + long; val top = 7.dp.toPx(); val high = size.height - top * 2; val icon = 15.dp.toPx()
            for (i in 0 until marks.size - 1) {
                val x = (marks[i] / long * size.width).toFloat(); val w = ((marks[i + 1] - marks[i]) / long * size.width).toFloat() - 2.dp.toPx(); val leads = take.leadAt(marks[i])
                drawRoundRect(if (leads == Side.BACK) Mint else Color.White, Offset(x + 1.dp.toPx(), top), Size(w.coerceAtLeast(2f), high), CornerRadius(7.dp.toPx()))
                if (w > icon * 1.7f) translate(x + (w - icon) / 2 + 1.dp.toPx(), (size.height - icon) / 2) { with(if (leads == Side.BACK) back else face) { draw(Size(icon, icon), colorFilter = ColorFilter.tint(OnMint)) } }
            }
            val at = ((job.time / long).coerceIn(0.0, 1.0) * size.width).toFloat(); val line = 4.dp.toPx()
            drawRoundRect(Color.Black.copy(alpha = 0.55f), Offset(at - line, 0f), Size(line * 2, size.height), CornerRadius(line))
            drawRoundRect(Color.White, Offset(at - line / 2, 1.dp.toPx()), Size(line, size.height - 2.dp.toPx()), CornerRadius(line / 2))
        }
    }
}

@Composable
private fun Tools(job: TakeJob) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
    val layout = job.take.layout
    if (!job.take.photo && (layout.style != Layout.Style.SINGLE || job.take.switches.isNotEmpty())) WideButton(stringResource(R.string.swap_here), Modifier.fillMaxWidth().testTag("change"), filled = false, icon = R.drawable.ic_swap) { job.change() }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) { for (style in Layout.Style.entries) Choice(layout.style == style, "layout-$style", stringResource(style.label), { job.set(layout.copy(style = style)) }) { LayoutIcon(style, layout.style == style) } }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) { for (shape in Layout.Shape.entries) Choice(layout.shape == shape, "shape-$shape", shape.label, { job.set(layout.copy(shape = shape)) }) { Text(shape.label, color = if (layout.shape == shape) Mint else Color.White, fontWeight = FontWeight.SemiBold) } }
    val window = layout.style == Layout.Style.WINDOW; val size = stringResource(R.string.size); val round = stringResource(R.string.round)
    Row(Modifier.fillMaxWidth().alpha(if (window) 1f else 0.3f), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Box(Modifier.size(12.dp, 16.dp).border(1.8.dp, Quiet, RoundedCornerShape(3.dp)))
        Slider(layout.size, { job.set(job.take.layout.copy(size = it)) }, Modifier.weight(1f).semantics { contentDescription = size }.testTag("size"), enabled = window, valueRange = Layout.SMALLEST..Layout.LARGEST, colors = SliderDefaults.colors(inactiveTrackColor = Card, activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent))
        Box(Modifier.size(18.dp, 24.dp).border(1.8.dp, Quiet, RoundedCornerShape(4.dp)))
        Box(Modifier.size(54.dp, 46.dp).clip(RoundedCornerShape(14.dp)).background(if (layout.round) Mint.copy(alpha = 0.16f) else Card).clickable(enabled = window, role = Role.Switch) { job.set(layout.copy(round = !layout.round)) }.semantics { contentDescription = round; selected = layout.round }.testTag("round"), Alignment.Center) {
            Box(Modifier.size(20.dp).border(2.dp, if (layout.round) Mint else Color.White, CircleShape))
        }
    }
    if (job.trouble) Text(stringResource(R.string.not_saved), Modifier.fillMaxWidth().testTag("trouble"), color = Quiet, fontSize = 14.sp, lineHeight = 19.sp, textAlign = TextAlign.Center)
}

@Composable
private fun RowScope.Choice(on: Boolean, tag: String, name: String, choose: () -> Unit, inside: @Composable () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Box(Modifier.weight(1f).height(46.dp).clip(shape).background(if (on) Mint.copy(alpha = 0.16f) else Card).border(1.dp, if (on) Mint.copy(alpha = 0.6f) else Color.Transparent, shape).clickable(role = Role.RadioButton, onClick = choose).semantics { contentDescription = name; selected = on }.testTag(tag), Alignment.Center) { inside() }
}

/** Nothing under it can be touched meanwhile. */
@Composable
private fun Veil(inside: @Composable () -> Unit) = Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.66f)).pointerInput(Unit) { detectTapGestures { } }, Alignment.Center) { inside() }

@Composable
private fun Saving(share: Float) = Veil {
    Column(Modifier.clip(RoundedCornerShape(22.dp)).background(Card).padding(26.dp), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
        LinearProgressIndicator({ share }, Modifier.widthIn(max = 180.dp), trackColor = Color(0xFF36413D))
        Text(stringResource(R.string.saving, NumberFormat.getPercentInstance().format(share.toDouble())), Modifier.testTag("saving"), fontWeight = FontWeight.SemiBold)
    }
}

/** After saving: it is among the phone's own videos, and from here it goes to any app. */
@Composable
private fun SavedPanel(activity: MainActivity, job: TakeJob, saved: TakeJob.Saved) {
    fun done() { job.saved = null; if (!job.take.sample) activity.afterSaved() }
    androidx.activity.compose.BackHandler { done() }
    Veil {
        Column(Modifier.padding(20.dp).widthIn(max = 420.dp).fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Card).padding(24.dp), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
            Box(Modifier.size(54.dp).clip(CircleShape).background(Mint), Alignment.Center) { Icon(painterResource(R.drawable.ic_check), null, Modifier.size(32.dp), tint = OnMint) }
            Text(stringResource(R.string.saved), Modifier.testTag("saved"), fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Text(stringResource(R.string.come_back), color = Quiet, textAlign = TextAlign.Center)
            WideButton(stringResource(R.string.share), Modifier.fillMaxWidth().testTag("share"), icon = R.drawable.ic_share) { activity.share(Intent(Intent.ACTION_SEND).setType(if (saved.photo) "image/jpeg" else "video/mp4").putExtra(Intent.EXTRA_STREAM, saved.at).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
            WideButton(stringResource(R.string.done), Modifier.fillMaxWidth().testTag("saved-done"), filled = false) { done() }
        }
    }
}
