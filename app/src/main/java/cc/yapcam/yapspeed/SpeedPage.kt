package cc.yapcam.yapspeed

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.ui.PlayerView
import kotlin.math.roundToInt

@Composable
fun SpeedPage(activity: MainActivity, job: SpeedJob) {
    val p = job.project
    val s = p.settings
    val rendering = job.phase is SpeedJob.Phase.Rendering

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
                    SpeedModel.formatRate(s.rate),
                    Modifier.clip(RoundedCornerShape(14.dp)).background(Accent).padding(horizontal = 10.dp, vertical = 5.dp),
                    color = OnAccent, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                )
                Text(
                    clock(job.displayedDuration),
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

            // Preview area
            Box(
                Modifier.fillMaxWidth().height(230.dp).padding(horizontal = 14.dp)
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

            // Duration summary bar
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)
                    .clip(RoundedCornerShape(16.dp)).background(Card).border(1.dp, Edge, RoundedCornerShape(16.dp))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(stringResource(R.string.original_label), color = Quiet, fontSize = 11.sp)
                    Text(clock(p.seconds), fontWeight = FontWeight.Bold, fontSize = 15.sp)
                }
                Text("->", color = Accent, fontWeight = FontWeight.Bold)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(if (job.hasRendered) R.string.ready_label else R.string.new_length_label), color = Quiet, fontSize = 11.sp)
                    Text(clock(job.displayedDuration), color = Accent, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(stringResource(R.string.speed_label), color = Quiet, fontSize = 11.sp)
                    Text(SpeedModel.formatRate(s.rate), fontWeight = FontWeight.Bold, fontSize = 15.sp)
                }
            }

            // Controls scroll
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Presets & fine slider
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Card).border(1.dp, Edge, RoundedCornerShape(18.dp)).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(stringResource(R.string.playback_speed), fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Text(
                            stringResource(when { s.rate < 1f -> R.string.slow_motion; s.rate > 1f -> R.string.fast_motion; else -> R.string.normal_speed }),
                            color = Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SpeedSettings.PRESETS.forEach { preset ->
                            val chosen = kotlin.math.abs(s.rate - preset) < 0.03f
                            Box(
                                Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                                    .background(if (chosen) Accent else Color.White.copy(alpha = 0.08f))
                                    .clickable { job.setRate(preset) }
                                    .testTag("preset-$preset")
                                    .padding(vertical = 9.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(SpeedModel.formatRate(preset), color = if (chosen) OnAccent else Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    Slider(
                        value = s.rate,
                        onValueChange = { job.setRate(((it * 20f).roundToInt() / 20f)) },
                        valueRange = 0.25f..8.0f,
                        colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent),
                    )
                }

                // Partial-clip range
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Card).border(1.dp, Edge, RoundedCornerShape(18.dp)).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.apply_range), fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                            Text(stringResource(R.string.apply_range_note), color = Quiet, fontSize = 12.sp)
                        }
                        Switch(
                            checked = s.useRange,
                            onCheckedChange = { job.setUseRange(it) },
                            modifier = Modifier.testTag("range-toggle"),
                            colors = SwitchDefaults.colors(checkedThumbColor = OnAccent, checkedTrackColor = Accent),
                        )
                    }
                    if (s.useRange) {
                        val (st, en) = SpeedModel.effectiveRange(p.seconds, s)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(stringResource(R.string.start_label), color = Quiet, fontSize = 12.sp)
                            Text(clock(st), color = Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Slider(value = s.rangeStart, onValueChange = { job.setRangeStart(it) }, valueRange = 0f..0.9f, colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(stringResource(R.string.end_label), color = Quiet, fontSize = 12.sp)
                            Text(clock(en), color = Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Slider(value = s.rangeEnd, onValueChange = { job.setRangeEnd(it) }, valueRange = 0.1f..1f, colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent))
                    }
                }

                // Audio mode
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Card).border(1.dp, Edge, RoundedCornerShape(18.dp)).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(stringResource(R.string.audio_label), fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            SpeedAudioMode.KEEP_PITCH to R.string.keep_pitch,
                            SpeedAudioMode.NATURAL_PITCH to R.string.shift_pitch,
                            SpeedAudioMode.MUTE to R.string.mute_audio,
                        ).forEach { (mode, labelId) ->
                            val chosen = s.audioMode == mode
                            Box(
                                Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                                    .background(if (chosen) Accent else Color.White.copy(alpha = 0.08f))
                                    .clickable { job.setAudioMode(mode) }
                                    .testTag("audio-${mode.key}")
                                    .padding(vertical = 10.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(stringResource(labelId), color = if (chosen) OnAccent else Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }

        // Rendering overlay
        (job.phase as? SpeedJob.Phase.Rendering)?.let { r ->
            Box(Modifier.fillMaxSize().background(Color(0x99000000)), contentAlignment = Alignment.Center) {
                Column(
                    Modifier.clip(RoundedCornerShape(20.dp)).background(Card).border(1.dp, Edge, RoundedCornerShape(20.dp)).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    LinearProgressIndicator(progress = { r.done.toFloat() }, color = Accent, trackColor = Color.White.copy(alpha = 0.14f))
                    Text(stringResource(R.string.adjusting_speed), fontWeight = FontWeight.SemiBold)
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
                    Text("${clock(p.seconds)} -> ${clock(job.displayedDuration)} (${SpeedModel.formatRate(s.rate)})", color = Accent, fontWeight = FontWeight.SemiBold)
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
