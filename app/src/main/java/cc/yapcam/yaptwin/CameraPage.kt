package cc.yapcam.yaptwin

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** The app opens here: both cameras in the layout the video will have. */
@Composable
fun CameraPage(activity: MainActivity, stage: Stage) {
    val touch = LocalHapticFeedback.current
    LaunchedEffect(stage.filming) { activity.keepOn(stage.filming); if (stage.filming) touch.performHapticFeedback(HapticFeedbackType.LongPress) }
    DisposableEffect(Unit) { onDispose { activity.keepOn(false) } }
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(bottom = 6.dp), Arrangement.spacedBy(10.dp)) {
        TopBar(activity, stage)
        Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) { Picture(activity, stage) }
        BottomBar(activity, stage)
    }
}

@Composable
private fun TopBar(activity: MainActivity, stage: Stage) = Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp).padding(top = 6.dp).height(48.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
    if (stage.filming) {
        Spacer(Modifier)
        Row(Modifier.clip(CircleShape).background(Card).padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Box(Modifier.size(9.dp).clip(CircleShape).background(Color(0xFFFF453A)))
            Text(clock(stage.seconds), Modifier.testTag("clock"), fontWeight = FontWeight.SemiBold)
            if (!Library.of(activity).pro && stage.seconds > Library.FREE_SECONDS) Text(stringResource(R.string.free_saves), color = Quiet, fontSize = 13.sp, lineHeight = 17.sp)
        }
        Spacer(Modifier)
    } else {
        if (stage.first != null) RoundIcon(R.drawable.ic_close, stringResource(R.string.start_over), Modifier.testTag("start-over"), ground = Card) { stage.startOver() }
        else RoundIcon(if (stage.lit) R.drawable.ic_flash_on else R.drawable.ic_flash_off, stringResource(R.string.light), Modifier.testTag("light").alpha(if (stage.hasLight) 1f else 0f), ground = Card, tint = if (stage.lit) Mint else Color.White, enabled = stage.hasLight) { stage.light() }
        Row(Modifier.clip(CircleShape).background(Card).padding(horizontal = 6.dp)) {
            for (style in Layout.Style.entries) {
                val on = stage.layout.style == style; val name = stringResource(style.label)
                Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.RadioButton) { stage.set(stage.layout.copy(style = style)) }.semantics { contentDescription = name; selected = on }.testTag("layout-$style"), Alignment.Center) { LayoutIcon(style, on) }
            }
        }
        RoundIcon(R.drawable.ic_crown, stringResource(R.string.any_length), Modifier.testTag("pro"), ground = Card) { activity.showPro(MainActivity.Why.BROWSING) }
    }
}

@Composable
private fun BottomBar(activity: MainActivity, stage: Stage) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
    val library = Library.of(activity)
    val touch = LocalHapticFeedback.current
    Row(Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(horizontal = 26.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        val last = library.takes.firstOrNull { !it.sample }
        val cover = remember(last?.id, library.covers) { last?.let { BitmapFactory.decodeFile(library.cover(it).path)?.asImageBitmap() } }
        val name = stringResource(R.string.takes)
        Box(Modifier.size(52.dp).alpha(if (stage.filming) 0f else 1f).clip(RoundedCornerShape(14.dp)).background(Card).clickable(enabled = !stage.filming && !stage.busy, role = Role.Button) { activity.go(MainActivity.Page.Takes) }.semantics { contentDescription = name }.testTag("takes"), Alignment.Center) {
            if (cover != null) Image(cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else Icon(painterResource(R.drawable.ic_photos), null, Modifier.size(24.dp))
        }
        val ready = stage.phase == Stage.Phase.READY; val shutter = stringResource(when { stage.photo -> R.string.take_photo; stage.filming -> R.string.stop_filming; else -> R.string.start_filming })
        Box(Modifier.size(78.dp).alpha(if (ready) 1f else 0.4f).border(4.dp, Color.White, CircleShape).clip(CircleShape).clickable(enabled = ready && !stage.busy, role = Role.Button) { stage.shutter() }.semantics { contentDescription = shutter }.testTag("shutter"), Alignment.Center) {
            Box(if (stage.filming) Modifier.size(30.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFFFF453A)) else Modifier.size(62.dp).clip(CircleShape).background(if (stage.photo) Color.White else Color(0xFFFF453A)))
        }
        RoundIcon(R.drawable.ic_swap, stringResource(R.string.swap), Modifier.testTag("change").alpha(if (stage.first != null) 0f else 1f), size = 52.dp, ground = Card, enabled = stage.first == null) { touch.performHapticFeedback(HapticFeedbackType.TextHandleMove); stage.change() }
    }
    val fixed = stage.filming || stage.first != null
    val video = stringResource(R.string.video); val photo = stringResource(R.string.photo)
    Choices("$video / $photo", listOf(false to video, true to photo), stage.photo, Modifier.widthIn(max = 230.dp).alpha(if (fixed) 0f else 1f).testTag("mode")) { if (!fixed) stage.photo = it }
}

@Composable
private fun Picture(activity: MainActivity, stage: Stage) = BoxWithConstraints {
    val wide = minOf(maxWidth, maxHeight * 9f / 16f); val high = wide * 16f / 9f; val density = LocalDensity.current
    val w = with(density) { wide.toPx() }; val h = with(density) { high.toPx() }
    // Left is left in the picture, in Arabic and Hebrew too: it is what the saved video shows.
    val direction = LocalLayoutDirection.current
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(Modifier.size(wide, high).clip(RoundedCornerShape(24.dp)).background(Color.Black).testTag("stage")) {
            Screen(Modifier.fillMaxSize(), stage::show, stage::hide)
            if (stage.phase == Stage.Phase.READY || stage.phase == Stage.Phase.STARTING) {
                val pieces = stage.layout.pieces(w, h)
                Box(Modifier.fillMaxSize()
                    .pointerInput(w, h) { detectTapGestures { at -> look(stage, at, w, h) } }
                    .pointerInput(Unit) { detectTransformGestures { _, _, by, _ -> if (by != 1f) stage.live.let { stage.zoom(it, (stage.zoom[it] ?: 1f) * by) } } })
                pieces.other?.let { Small(stage, it, pieces.corner, w, h) }
                CompositionLocalProvider(LocalLayoutDirection provides direction) { Notes(stage) }
            } else CompositionLocalProvider(LocalLayoutDirection provides direction) {
                when (stage.phase) {
                    Stage.Phase.DENIED -> Message(R.string.camera_denied, R.string.open_settings, activity) { activity.settings() }
                    Stage.Phase.NO_CAMERA -> Message(R.string.no_two, null, activity) { }
                    else -> Message(R.string.camera_failed, R.string.try_again, activity) { stage.rest(); stage.start() }
                }
            }
            val dark = remember { mutableStateOf(false) }
            val before = remember { stage.flash }
            LaunchedEffect(stage.flash) { if (stage.flash != before) { dark.value = true; delay(110); dark.value = false } }
            if (dark.value) Box(Modifier.fillMaxSize().background(Color.Black))
        }
    }
}

/** Sharpness and light where the leading picture was tapped. */
private fun look(stage: Stage, at: Offset, w: Float, h: Float) {
    val box = stage.layout.pieces(w, h).lead
    if (at.x > box.x + box.width || at.y > box.y + box.height) return
    // The picture is 3:4 and fills its box from the middle.
    val a = 0.75f; val b = box.width / box.height; val cw = if (a > b) b / a else 1f; val ch = if (a > b) 1f else a / b
    stage.look(stage.lead, (1 - cw) / 2 + (at.x - box.x) / box.width * cw, (1 - ch) / 2 + (at.y - box.y) / box.height * ch)
}

/** The other camera. A tap lets the two change places, and as a window it goes wherever it is dragged. */
@Composable
private fun Small(stage: Stage, box: Place, corner: Float, w: Float, h: Float) {
    val density = LocalDensity.current; val name = stringResource(R.string.swap)
    var held by remember { mutableStateOf<Offset?>(null) }
    with(density) {
        Box(Modifier.absoluteOffset(box.x.toDp(), box.y.toDp()).size(box.width.toDp(), box.height.toDp()).semantics { contentDescription = name }.testTag("small")
            .pointerInput(Unit) { detectTapGestures { stage.change() } }
            .pointerInput(w, h) {
                detectDragGestures(onDragStart = { stage.layout.pieces(w, h).other?.let { held = Offset(it.middleX, it.middleY) } }, onDragEnd = { held = null }, onDragCancel = { held = null }) { _, by ->
                    val from = held ?: return@detectDragGestures
                    if (stage.layout.style != Layout.Style.WINDOW) return@detectDragGestures
                    val to = from + by; held = to; stage.set(stage.layout.copy(x = (to.x / w).coerceIn(0f, 1f), y = (to.y / h).coerceIn(0f, 1f)))
                }
            }, Alignment.Center) {
            // A side that is still to come has no picture yet.
            if (!stage.together && stage.first == null) Icon(painterResource(if (stage.lead == Side.BACK) R.drawable.ic_face else R.drawable.ic_camera), null, Modifier.size(minOf(box.width, box.height).toDp() * 0.34f), tint = Quiet)
        }
    }
}

@Composable
private fun Notes(stage: Stage) = Column(Modifier.fillMaxSize().padding(14.dp), Arrangement.spacedBy(10.dp, Alignment.Bottom), Alignment.CenterHorizontally) {
    val said = when (stage.trouble) { Stage.Trouble.NOT_STARTED -> R.string.not_started; Stage.Trouble.NOT_KEPT -> R.string.not_kept; Stage.Trouble.NO_PHOTO -> R.string.no_photo; Stage.Trouble.NO_ROOM -> R.string.no_room; null -> null }
    if (said != null) Note(stringResource(said), "trouble") { stage.trouble = null }
    else if (!stage.together && !stage.filming && stage.phase == Stage.Phase.READY) Note(stringResource(if (stage.first == null) R.string.one_by_one else R.string.now_other), "note", strong = stage.first != null) { }
    if (stage.widest < 0.95f && stage.live == Side.BACK && !stage.filming && stage.phase == Stage.Phase.READY) Row(Modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.35f)).padding(4.dp), Arrangement.spacedBy(4.dp)) {
        val now = stage.zoom[Side.BACK] ?: 1f
        for ((to, name) in listOf(stage.widest to "%.1f×".format(stage.widest), 1f to "1×")) {
            val on = if (to < 1f) now < 0.95f else now >= 0.95f
            Box(Modifier.clip(CircleShape).background(Color.Black.copy(alpha = if (on) 0.4f else 0f)).clickable(role = Role.RadioButton) { stage.zoom(Side.BACK, to) }.semantics { selected = on }.testTag(if (to < 1f) "lens-wide" else "lens-1").padding(horizontal = 12.dp, vertical = 9.dp)) { Text(name, color = if (on) Mint else Color.White, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold) }
        }
    }
}

@Composable
private fun Note(text: String, tag: String, strong: Boolean = false, tap: () -> Unit) = Text(text, Modifier.clip(RoundedCornerShape(14.dp)).background(if (strong) Mint else Ground.copy(alpha = 0.78f)).clickable(onClick = tap).padding(horizontal = 14.dp, vertical = 10.dp).testTag(tag), color = if (strong) OnMint else Color.White, fontSize = 14.sp, lineHeight = 19.sp, textAlign = TextAlign.Center, fontWeight = if (strong) FontWeight.SemiBold else null)

@Composable
private fun Message(text: Int, button: Int?, activity: MainActivity, act: () -> Unit) = Column(Modifier.fillMaxSize().padding(26.dp), Arrangement.spacedBy(16.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
    Mark(Modifier.size(54.dp, 73.dp))
    Text(stringResource(text), Modifier.testTag("message"), fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    if (button != null) WideButton(stringResource(button), Modifier.fillMaxWidth(), onClick = act)
    WideButton(stringResource(R.string.sample_try), Modifier.fillMaxWidth().testTag("sample"), filled = button == null) { activity.trySample() }
}
