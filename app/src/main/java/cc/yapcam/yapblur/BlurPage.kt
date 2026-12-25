package cc.yapcam.yapblur

import android.content.Intent
import android.graphics.BitmapFactory
import androidx.annotation.OptIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlin.math.roundToInt

@OptIn(UnstableApi::class)
@Composable
fun BlurPage(activity: MainActivity, job: BlurJob) {
    val library = Library.of(activity)
    val saving = job.phase is BlurJob.Phase.Saving

    Column(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Top bar
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!saving) {
                RoundIcon(R.drawable.ic_back, stringResource(R.string.close), Modifier.testTag("back")) { activity.go(MainActivity.Page.Home) }
            }
            Spacer(Modifier.weight(1f))
            if (job.phase is BlurJob.Phase.Ready) {
                RoundIcon(
                    if (job.before) R.drawable.ic_eye else R.drawable.ic_eye_off,
                    stringResource(R.string.compare),
                    Modifier.testTag("compare"),
                    tint = if (job.before) Accent else Color.White,
                ) { job.toggleCompare() }
                Spacer(Modifier.width(6.dp))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(22.dp))
                        .background(Accent)
                        .clickable { activity.save(job) }
                        .testTag("save")
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                ) {
                    Text(stringResource(R.string.save), color = OnAccent, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        when (val phase = job.phase) {
            is BlurJob.Phase.Scanning -> {
                Column(
                    Modifier.weight(1f).padding(28.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (phase.done > 0.0) {
                        LinearProgressIndicator(progress = { phase.done.toFloat() }, modifier = Modifier.width(220.dp), color = Accent, trackColor = Card)
                    } else {
                        CircularProgressIndicator(color = Accent)
                    }
                    Text(stringResource(R.string.scanning), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    Text(stringResource(R.string.done_on_device), color = Quiet, textAlign = TextAlign.Center)
                }
            }

            is BlurJob.Phase.Failed -> {
                Column(
                    Modifier.weight(1f).padding(28.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(phase.reason, textAlign = TextAlign.Center)
                    WideButton(stringResource(R.string.try_again)) { job.again() }
                }
            }

            is BlurJob.Phase.Ready, is BlurJob.Phase.Saving -> {
                // Media Stage
                val ratio = (job.project.width.toFloat() / job.project.height.coerceAtLeast(1).toFloat()).coerceIn(0.45f, 2.2f)
                Box(
                    Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    BoxWithConstraints(
                        Modifier
                            .aspectRatio(ratio)
                            .clip(RoundedCornerShape(18.dp))
                            .background(Color.Black)
                            .testTag("stage"),
                    ) {
                        val stageW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
                        val stageH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
                        val density = LocalDensity.current

                        if (job.project.isVideo) {
                            val player = job.player
                            if (player != null) {
                                AndroidView(
                                    factory = { ctx ->
                                        PlayerView(ctx).apply {
                                            useController = false
                                            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                                            this.player = player
                                        }
                                    },
                                    update = { view -> if (view.player !== player) view.player = player },
                                    modifier = Modifier.fillMaxSize().clickable { if (!saving) job.playOrPause() },
                                )
                            }
                        } else {
                            job.photoPreview?.let { bmp ->
                                Image(bmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                            }
                        }

                        if (job.before) {
                            Text(
                                stringResource(R.string.original),
                                Modifier
                                    .align(Alignment.TopCenter)
                                    .padding(10.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color.Black.copy(alpha = 0.65f))
                                    .padding(horizontal = 12.dp, vertical = 4.dp),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }

                        val selected = job.selectedTrack
                        if (!saving && !job.before && selected != null && selected.kind == BlurTrack.Kind.AREA) {
                            val norm = selected.renderRectAt(job.time)
                            if (norm != null) {
                                val boxW = with(density) { (norm.width * stageW).toFloat().toDp() }
                                val boxH = with(density) { (norm.height * stageH).toFloat().toDp() }
                                val offX = (norm.x * stageW).roundToInt()
                                val offY = (norm.y * stageH).roundToInt()
                                val shape = if (selected.shape == BlurShape.OVAL) CircleShape else RoundedCornerShape(12.dp)
                                Box(
                                    Modifier
                                        .offset { IntOffset(offX, offY) }
                                        .size(boxW, boxH)
                                        .clip(shape)
                                        .background(Accent.copy(alpha = 0.10f))
                                        .border(2.dp, Accent, shape)
                                        .pointerInput(selected.id, stageW, stageH) {
                                            detectDragGestures(
                                                onDragEnd = { job.finishAreaEdit() },
                                                onDrag = { change, drag ->
                                                    change.consume()
                                                    val cur = job.selectedTrack?.renderRectAt(job.time) ?: return@detectDragGestures
                                                    job.updateAreaRect(
                                                        selected.id,
                                                        cur.copy(x = cur.x + drag.x / stageW, y = cur.y + drag.y / stageH),
                                                    )
                                                },
                                            )
                                        },
                                )
                            }
                        }
                    }
                }

                Column(
                    Modifier.widthIn(max = 620.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (phase is BlurJob.Phase.Saving) {
                        Column(
                            Modifier.fillMaxWidth().height(170.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            LinearProgressIndicator(progress = { phase.done.toFloat() }, modifier = Modifier.width(240.dp), color = Accent, trackColor = Card)
                            Text(stringResource(R.string.saving, "${(phase.done * 100).roundToInt()}%"), color = Quiet, fontSize = 14.sp)
                        }
                    } else {
                        if (job.project.isVideo) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                RoundIcon(
                                    if (job.playing) R.drawable.ic_pause else R.drawable.ic_play,
                                    stringResource(if (job.playing) R.string.pause else R.string.play),
                                    Modifier.testTag("play"),
                                    size = 40.dp,
                                ) { job.playOrPause() }
                                Slider(
                                    value = job.time.toFloat().coerceIn(0f, job.project.seconds.toFloat().coerceAtLeast(0.1f)),
                                    onValueChange = { job.seekTo(it.toDouble()) },
                                    valueRange = 0f..job.project.seconds.toFloat().coerceAtLeast(0.1f),
                                    modifier = Modifier.weight(1f),
                                    colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Accent, inactiveTrackColor = Card),
                                )
                                Text(clock(job.time), fontSize = 12.sp, color = Quiet)
                            }
                        }

                        // Faces & Areas Strip
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.testTag("tracks-strip")) {
                            items(job.faceTracks, key = { it.id }) { face ->
                                val thumb = remember(face.id, face.thumbnail) {
                                    face.thumbnail?.let { name ->
                                        val f = library.thumbnail(job.project, name)
                                        if (f.exists()) BitmapFactory.decodeFile(f.path)?.asImageBitmap() else null
                                    }
                                }
                                Column(
                                    Modifier
                                        .clickable { job.toggleTrack(face.id) }
                                        .semantics { selected = face.enabled }
                                        .testTag("face-${face.number}"),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Box(
                                        Modifier
                                            .size(48.dp)
                                            .clip(CircleShape)
                                            .background(Card)
                                            .border(if (face.enabled) 2.5.dp else 1.dp, if (face.enabled) Accent else Edge, CircleShape),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (thumb != null) {
                                            Image(thumb, null, Modifier.fillMaxSize().alpha(if (face.enabled) 1f else 0.45f), contentScale = ContentScale.Crop)
                                        } else {
                                            Icon(painterResource(R.drawable.ic_face), null, Modifier.size(24.dp))
                                        }
                                    }
                                    Text(
                                        stringResource(if (face.enabled) R.string.blurred else R.string.clear_state),
                                        fontSize = 11.sp,
                                        color = if (face.enabled) Accent else Quiet,
                                    )
                                }
                            }
                            items(job.areaTracks, key = { it.id }) { area ->
                                val chosen = job.selectedTrackId == area.id
                                Column(
                                    Modifier
                                        .clickable { job.selectTrack(if (chosen) null else area.id) }
                                        .semantics { selected = chosen }
                                        .testTag("area-${area.number}"),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Box(
                                        Modifier
                                            .size(48.dp)
                                            .clip(CircleShape)
                                            .background(if (chosen) Accent.copy(alpha = 0.25f) else Card)
                                            .border(if (chosen) 2.5.dp else 1.dp, if (chosen) Accent else Edge, CircleShape),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(painterResource(R.drawable.ic_area), null, Modifier.size(22.dp), tint = if (chosen) Accent else Color.White)
                                    }
                                    Text(stringResource(R.string.area_n, area.number), fontSize = 11.sp, color = if (chosen) Accent else Quiet)
                                }
                            }
                            item(key = "add-area") {
                                Column(
                                    Modifier.clickable { job.addArea() }.testTag("add-area"),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Box(Modifier.size(48.dp).clip(CircleShape).background(Card).border(1.dp, Edge, CircleShape), contentAlignment = Alignment.Center) {
                                        Icon(painterResource(R.drawable.ic_add), null, Modifier.size(22.dp), tint = Accent)
                                    }
                                    Text(stringResource(R.string.add_area), fontSize = 11.sp)
                                }
                            }
                        }

                        // Style Card or Area Card
                        val selectedArea = job.selectedTrack?.takeIf { it.kind == BlurTrack.Kind.AREA }
                        if (selectedArea != null) {
                            Column(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Card).border(1.dp, Edge, RoundedCornerShape(20.dp)).padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    ShapeChip(stringResource(R.string.rectangle), selectedArea.shape == BlurShape.RECTANGLE, "shape-rect") {
                                        job.setShape(selectedArea.id, BlurShape.RECTANGLE)
                                    }
                                    ShapeChip(stringResource(R.string.oval), selectedArea.shape == BlurShape.OVAL, "shape-oval") {
                                        job.setShape(selectedArea.id, BlurShape.OVAL)
                                    }
                                    Spacer(Modifier.weight(1f))
                                    RoundIcon(R.drawable.ic_delete, stringResource(R.string.delete), Modifier.testTag("area-delete"), size = 36.dp, tint = Color(0xFFFF6B6B)) {
                                        job.deleteTrack(selectedArea.id)
                                    }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(stringResource(R.string.drag_area), fontSize = 12.sp, color = Quiet, modifier = Modifier.weight(1f))
                                    TextButton(onClick = { job.selectTrack(null) }, modifier = Modifier.testTag("area-done")) {
                                        Text(stringResource(R.string.done), color = Accent, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        } else {
                            Column(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Card).border(1.dp, Edge, RoundedCornerShape(20.dp)).padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color.White.copy(alpha = 0.08f)).padding(3.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    StylePill(stringResource(R.string.style_blur), job.project.settings.style == BlurStyle.GAUSSIAN, "style-gaussian", Modifier.weight(1f)) {
                                        job.updateStyle(BlurStyle.GAUSSIAN)
                                    }
                                    StylePill(stringResource(R.string.style_mosaic), job.project.settings.style == BlurStyle.PIXELATE, "style-pixelate", Modifier.weight(1f)) {
                                        job.updateStyle(BlurStyle.PIXELATE)
                                    }
                                    StylePill(stringResource(R.string.style_solid), job.project.settings.style == BlurStyle.SOLID, "style-solid", Modifier.weight(1f)) {
                                        job.updateStyle(BlurStyle.SOLID)
                                    }
                                }
                                if (job.project.settings.style != BlurStyle.SOLID) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Text(stringResource(R.string.strength), fontSize = 14.sp)
                                        Slider(
                                            value = job.project.settings.strength,
                                            onValueChange = { job.updateStrength(it) },
                                            valueRange = 0.15f..1.0f,
                                            modifier = Modifier.weight(1f).testTag("strength"),
                                            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Accent, inactiveTrackColor = Color.White.copy(alpha = 0.15f)),
                                        )
                                        Text("${(job.project.settings.strength * 100).roundToInt()}%", fontSize = 13.sp, color = Quiet)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    job.saved?.let { done ->
        AlertDialog(
            onDismissRequest = { job.saved = null; activity.afterSaved(job) },
            modifier = Tagged,
            containerColor = Card,
            title = { Text(stringResource(R.string.saved), modifier = Modifier.testTag("saved")) },
            text = {
                if (library.weekUsed && !job.project.sample) {
                    Text(stringResource(R.string.that_was, stringResource(R.string.pro_name)), color = Quiet)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        activity.share(Intent(Intent.ACTION_SEND).setType(done.mime).putExtra(Intent.EXTRA_STREAM, done.uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                    },
                    modifier = Modifier.testTag("share"),
                ) { Text(stringResource(R.string.share), color = Accent, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                TextButton(
                    onClick = { job.saved = null; activity.afterSaved(job) },
                    modifier = Modifier.testTag("saved-done"),
                ) { Text(stringResource(R.string.done)) }
            },
        )
    }

    job.trouble?.let { msg ->
        AlertDialog(
            onDismissRequest = { job.trouble = null },
            modifier = Tagged,
            containerColor = Card,
            text = { Text(msg, modifier = Modifier.testTag("trouble")) },
            confirmButton = { TextButton(onClick = { job.trouble = null }) { Text("OK", color = Accent) } },
        )
    }
}

@Composable
private fun StylePill(label: String, chosen: Boolean, tag: String, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .clip(RoundedCornerShape(18.dp))
            .background(if (chosen) Accent else Color.Transparent)
            .clickable(onClick = onClick)
            .semantics { selected = chosen }
            .testTag(tag)
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (chosen) OnAccent else Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun ShapeChip(label: String, chosen: Boolean, tag: String, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(if (chosen) Accent else Color.White.copy(alpha = 0.09f))
            .clickable(onClick = onClick)
            .semantics { selected = chosen }
            .testTag(tag)
            .padding(horizontal = 12.dp, vertical = 7.dp),
    ) {
        Text(label, color = if (chosen) OnAccent else Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}
