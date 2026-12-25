package cc.yapcam.yaptrim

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

@Composable
fun TrimPage(activity: MainActivity, job: TrimJob) {
    val p = job.project
    val s = p.settings
    val rendering = job.phase is TrimJob.Phase.Rendering
    val (startSec, endSec) = job.range
    val totalSec = p.seconds.coerceAtLeast(0.5)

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
                    stringResource(if (s.mode == TrimMode.CutMiddle) R.string.cut_middle else R.string.trim_badge),
                    Modifier.clip(RoundedCornerShape(14.dp)).background(Accent).padding(horizontal = 10.dp, vertical = 5.dp),
                    color = OnAccent, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                )
                Text(
                    TrimModel.formatTime(job.outputDuration),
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
                Modifier.fillMaxWidth().height(210.dp).padding(horizontal = 14.dp)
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

            // Summary bar
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)
                    .clip(RoundedCornerShape(16.dp)).background(Card).border(1.dp, Edge, RoundedCornerShape(16.dp))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(stringResource(R.string.source_label), color = Quiet, fontSize = 11.sp)
                    Text(TrimModel.formatTime(p.seconds), fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
                Text("->", color = Accent, fontWeight = FontWeight.Bold)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(if (job.hasRendered) R.string.ready_label else R.string.output_label), color = Quiet, fontSize = 11.sp)
                    Text(TrimModel.formatTime(job.outputDuration), color = Accent, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(stringResource(R.string.removed_label), color = Quiet, fontSize = 11.sp)
                    Text(TrimModel.formatTime(job.removedDuration), fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
            }

            // Scrollable controls
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Range card
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Card)
                        .border(1.dp, Edge, RoundedCornerShape(18.dp)).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(stringResource(R.string.timeline_range), fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Text("${TrimModel.formatTime(startSec)} - ${TrimModel.formatTime(endSec)}", color = Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.start_label), color = Quiet, fontSize = 12.sp)
                        Slider(
                            value = startSec.toFloat(),
                            onValueChange = { job.setStart(it.toDouble()) },
                            valueRange = 0f..totalSec.toFloat(),
                            modifier = Modifier.weight(1f),
                            colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent),
                        )
                        NudgeChip("-0.5s") { job.nudgeStart(-0.5) }
                        NudgeChip("+0.5s") { job.nudgeStart(0.5) }
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.end_label), color = Quiet, fontSize = 12.sp)
                        Slider(
                            value = endSec.toFloat(),
                            onValueChange = { job.setEnd(it.toDouble()) },
                            valueRange = 0f..totalSec.toFloat(),
                            modifier = Modifier.weight(1f),
                            colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent),
                        )
                        NudgeChip("-0.5s") { job.nudgeEnd(-0.5) }
                        NudgeChip("+0.5s") { job.nudgeEnd(0.5) }
                    }
                }

                // Mode & mute card
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Card)
                        .border(1.dp, Edge, RoundedCornerShape(18.dp)).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(stringResource(R.string.trim_mode), fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Text(
                            stringResource(R.string.reset_action),
                            Modifier.clickable { job.resetTrim() }.testTag("reset"),
                            color = Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ModeTile(stringResource(R.string.keep_selection), s.mode == TrimMode.Keep, "mode-keep", Modifier.weight(1f)) {
                            job.setMode(TrimMode.Keep)
                        }
                        ModeTile(stringResource(R.string.cut_middle), s.mode == TrimMode.CutMiddle, "mode-cutMiddle", Modifier.weight(1f)) {
                            job.setMode(TrimMode.CutMiddle)
                        }
                        ModeTile(stringResource(R.string.mute_audio), s.muteAudio, "mute", Modifier.weight(0.75f)) {
                            job.toggleMute()
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }

        // Rendering overlay
        (job.phase as? TrimJob.Phase.Rendering)?.let { r ->
            Box(Modifier.fillMaxSize().background(Color(0x99000000)), contentAlignment = Alignment.Center) {
                Column(
                    Modifier.clip(RoundedCornerShape(20.dp)).background(Card).border(1.dp, Edge, RoundedCornerShape(20.dp)).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    LinearProgressIndicator(progress = { r.done.toFloat() }, color = Accent, trackColor = Color.White.copy(alpha = 0.14f))
                    Text(stringResource(R.string.trimming_video), fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }

    job.saved?.let { saved ->
        AlertDialog(
            modifier = Tagged,
            onDismissRequest = { job.saved = null; activity.afterSaved(job) },
            title = { Text(stringResource(R.string.saved)) },
            text = {
                Text(
                    if (job.usedFreeOne) stringResource(R.string.free_used_note)
                    else TrimModel.formatTime(job.outputDuration),
                )
            },
            confirmButton = {
                TextButton(
                    modifier = Modifier.testTag("saved-done"),
                    onClick = { job.saved = null; activity.afterSaved(job) },
                ) {
                    Text(stringResource(R.string.done), color = Accent)
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = saved.mime
                        putExtra(Intent.EXTRA_STREAM, saved.uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    activity.share(shareIntent)
                }) {
                    Text(stringResource(R.string.share))
                }
            },
        )
    }

    job.trouble?.let { msg ->
        AlertDialog(
            modifier = Tagged,
            onDismissRequest = { job.trouble = null },
            title = { Text(stringResource(R.string.export_failed_title)) },
            text = { Text(msg) },
            confirmButton = {
                TextButton(onClick = { job.trouble = null }) {
                    Text(stringResource(R.string.ok), color = Accent)
                }
            },
        )
    }
}

@Composable
private fun NudgeChip(label: String, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = 0.10f))
            .clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 5.dp),
    ) {
        Text(label, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun ModeTile(label: String, active: Boolean, tag: String, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.clip(RoundedCornerShape(12.dp))
            .background(if (active) Accent else Color.White.copy(alpha = 0.08f))
            .clickable(onClick = onClick)
            .testTag(tag)
            .padding(vertical = 11.dp, horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (active) OnAccent else Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}
