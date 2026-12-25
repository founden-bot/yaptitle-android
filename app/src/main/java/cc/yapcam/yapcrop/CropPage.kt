package cc.yapcam.yapcrop

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.ui.PlayerView
import java.util.Locale

@Composable
fun CropPage(activity: MainActivity, job: CropJob) {
    val p = job.project
    val s = p.settings
    val rendering = job.phase is CropJob.Phase.Rendering
    val (ow, oh) = job.outputSize

    Box(Modifier.fillMaxSize().background(Ground).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Column(Modifier.fillMaxSize()) {
            // Top bar
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                RoundIcon(R.drawable.ic_back, stringResource(R.string.back), Modifier.testTag("back")) {
                    if (!rendering) activity.go(MainActivity.Page.Home)
                }
                Text(
                    aspectLabel(s.aspect),
                    Modifier.clip(RoundedCornerShape(14.dp)).background(Accent).padding(horizontal = 10.dp, vertical = 5.dp),
                    color = OnAccent, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                )
                Text(
                    "${ow}x${oh}",
                    Modifier.clip(RoundedCornerShape(14.dp)).background(Card).padding(horizontal = 10.dp, vertical = 5.dp),
                    color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.weight(1f))
                val actionText = if (job.hasRendered) stringResource(R.string.save) else stringResource(R.string.export_action)
                val actionTag = if (job.hasRendered) "save" else "export"
                Box(
                    Modifier.clip(RoundedCornerShape(20.dp))
                        .background(Accent.copy(alpha = if (rendering) 0.45f else 1f))
                        .clickable(enabled = !rendering) {
                            if (job.hasRendered) activity.save(job) else job.render()
                        }
                        .testTag(actionTag)
                        .padding(horizontal = 16.dp, vertical = 9.dp),
                ) {
                    Text(actionText, color = OnAccent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }

            // Video preview
            Box(
                Modifier.fillMaxWidth().height(215.dp).padding(horizontal = 14.dp)
                    .clip(RoundedCornerShape(20.dp)).background(Color.Black),
            ) {
                job.player?.let { exo ->
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                useController = false
                                player = exo
                            }
                        },
                        update = { view -> if (view.player !== exo) view.player = exo },
                        modifier = Modifier.fillMaxSize().clickable { job.playOrPause() },
                    )
                }
                Row(
                    Modifier.align(Alignment.BottomStart).padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RoundIcon(
                        if (job.playing) R.drawable.ic_pause else R.drawable.ic_play,
                        stringResource(if (job.playing) R.string.pause else R.string.play),
                        Modifier.testTag("play"),
                        size = 40.dp,
                        ground = Accent,
                        tint = OnAccent,
                    ) { job.playOrPause() }

                    if (job.hasRendered) {
                        Box(
                            Modifier.clip(RoundedCornerShape(18.dp)).background(Color(0xB3000000))
                                .clickable { job.toggleCompareOriginal() }
                                .testTag("compare")
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            Text(
                                stringResource(if (job.showingOriginal) R.string.showing_original else R.string.compare_original),
                                color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }

            // Dimension summary bar
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)
                    .clip(RoundedCornerShape(16.dp)).background(Card).border(1.dp, Edge, RoundedCornerShape(16.dp))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(stringResource(R.string.source_label), color = Quiet, fontSize = 11.sp)
                    Text("${p.width}x${p.height}", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
                Text("->", color = Accent, fontWeight = FontWeight.Bold)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(if (job.hasRendered) R.string.ready_label else R.string.output_label), color = Quiet, fontSize = 11.sp)
                    Text("${ow}x${oh}", color = Accent, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(stringResource(R.string.zoom_label), color = Quiet, fontSize = 11.sp)
                    Text("%.1fx".format(Locale.US, s.zoom), fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
            }

            // Scrollable controls
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Aspect ratio presets (2 rows x 3)
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Card).border(1.dp, Edge, RoundedCornerShape(18.dp)).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(stringResource(R.string.crop_ratio), fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Text(aspectLabel(s.aspect), color = Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                    CropAspect.entries.chunked(3).forEach { rowItems ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            rowItems.forEach { asp ->
                                val chosen = s.aspect == asp
                                Box(
                                    Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                                        .background(if (chosen) Accent else Color.White.copy(alpha = 0.08f))
                                        .clickable { job.setAspect(asp) }
                                        .testTag("aspect-${asp.key}")
                                        .padding(vertical = 10.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(aspectLabel(asp), color = if (chosen) OnAccent else Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }

                // Rotate, flip & mute
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Card).border(1.dp, Edge, RoundedCornerShape(18.dp)).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(stringResource(R.string.rotate_flip), fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        if (s.rotationDegrees != 0 || s.flipHorizontal || s.flipVertical || s.zoom > 1.01f) {
                            Text(
                                stringResource(R.string.reset_action),
                                Modifier.clickable { job.resetTransform() }.testTag("reset"),
                                color = Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TransformTile(stringResource(R.string.rotate_90), s.rotationDegrees != 0, "rotate", Modifier.weight(1f)) { job.rotate90() }
                        TransformTile(stringResource(R.string.flip_h), s.flipHorizontal, "flip-h", Modifier.weight(1f)) { job.toggleFlipH() }
                        TransformTile(stringResource(R.string.flip_v), s.flipVertical, "flip-v", Modifier.weight(1f)) { job.toggleFlipV() }
                        TransformTile(stringResource(R.string.mute_audio), s.muteAudio, "mute", Modifier.weight(1f)) { job.toggleMute() }
                    }
                }

                // Zoom & pan
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Card).border(1.dp, Edge, RoundedCornerShape(18.dp)).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(stringResource(R.string.zoom_position), fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Text("%.1fx".format(Locale.US, s.zoom), color = Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Slider(
                        value = s.zoom,
                        onValueChange = { job.setZoom(it) },
                        valueRange = 1f..2.5f,
                        colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent),
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.horizontal_label), color = Quiet, fontSize = 11.sp)
                            Slider(value = s.panX, onValueChange = { job.setPanX(it) }, valueRange = -1f..1f, colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent))
                        }
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.vertical_label), color = Quiet, fontSize = 11.sp)
                            Slider(value = s.panY, onValueChange = { job.setPanY(it) }, valueRange = -1f..1f, colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent))
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }

        // Rendering overlay
        (job.phase as? CropJob.Phase.Rendering)?.let { r ->
            Box(Modifier.fillMaxSize().background(Color(0x99000000)), contentAlignment = Alignment.Center) {
                Column(
                    Modifier.clip(RoundedCornerShape(20.dp)).background(Card).border(1.dp, Edge, RoundedCornerShape(20.dp)).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    LinearProgressIndicator(progress = { r.done.toFloat() }, color = Accent, trackColor = Color.White.copy(alpha = 0.14f))
                    Text(stringResource(R.string.cropping_video), fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }

    job.saved?.let { saved ->
        AlertDialog(
            modifier = Tagged,
            onDismissRequest = { job.saved = null; activity.afterSaved(job) },
            containerColor = Card,
            title = { Text(stringResource(R.string.saved), Modifier.testTag("saved")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${ow}x${oh} (${aspectLabel(s.aspect)})", color = Accent, fontWeight = FontWeight.SemiBold)
                    if (job.usedFreeOne) Text(stringResource(R.string.free_used_note), color = Quiet, fontSize = 13.sp)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        activity.share(Intent(Intent.ACTION_SEND).setType(saved.mime).putExtra(Intent.EXTRA_STREAM, saved.uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                    },
                ) { Text(stringResource(R.string.share), color = Accent) }
            },
            dismissButton = {
                TextButton(
                    onClick = { job.saved = null; activity.afterSaved(job) },
                    modifier = Modifier.testTag("saved-done"),
                ) { Text(stringResource(R.string.done), color = Quiet) }
            },
        )
    }

    job.trouble?.let { msg ->
        AlertDialog(
            modifier = Tagged,
            onDismissRequest = { job.trouble = null },
            containerColor = Card,
            title = { Text(stringResource(R.string.export_failed_title)) },
            text = { Text(msg, color = Quiet) },
            confirmButton = { TextButton(onClick = { job.trouble = null }) { Text(stringResource(R.string.ok), color = Accent) } },
        )
    }
}

@Composable
private fun aspectLabel(aspect: CropAspect): String = when (aspect) {
    CropAspect.ORIGINAL -> stringResource(R.string.original_label)
    CropAspect.SQUARE_1X1 -> "1:1"
    CropAspect.PORTRAIT_4X5 -> "4:5"
    CropAspect.VERTICAL_9X16 -> "9:16"
    CropAspect.WIDESCREEN_16X9 -> "16:9"
    CropAspect.CLASSIC_4X3 -> "4:3"
}

@Composable
private fun TransformTile(label: String, active: Boolean, tag: String, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.clip(RoundedCornerShape(12.dp))
            .background(if (active) Accent else Color.White.copy(alpha = 0.08f))
            .clickable(onClick = onClick)
            .testTag(tag)
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (active) OnAccent else Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}
