package cc.yapcam.yapjoin

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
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
fun JoinPage(activity: MainActivity, job: JoinJob) {
    val p = job.project
    val s = p.settings
    val merging = job.phase is JoinJob.Phase.Merging
    val (cw, ch) = JoinModel.targetCanvas(p.clips, s.aspect)

    val addMore = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10)) { uris ->
        if (uris.isNotEmpty()) job.addClips(uris)
    }

    Box(Modifier.fillMaxSize().background(Ground).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Column(Modifier.fillMaxSize()) {
            // Top bar
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                RoundIcon(R.drawable.ic_back, stringResource(R.string.back), Modifier.testTag("back")) {
                    if (!merging) activity.go(MainActivity.Page.Home)
                }
                Text(
                    stringResource(R.string.clips_count, p.clips.size),
                    Modifier.clip(RoundedCornerShape(14.dp)).background(Accent).padding(horizontal = 10.dp, vertical = 5.dp),
                    color = OnAccent, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                )
                Text(
                    clock(job.displayedDuration),
                    Modifier.clip(RoundedCornerShape(14.dp)).background(Card).padding(horizontal = 10.dp, vertical = 5.dp),
                    color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.weight(1f))
                val actionText = if (job.hasMerged) stringResource(R.string.save) else stringResource(R.string.merge_action)
                val actionTag = if (job.hasMerged) "save" else "merge"
                Box(
                    Modifier.clip(RoundedCornerShape(20.dp))
                        .background(Accent.copy(alpha = if (merging) 0.45f else 1f))
                        .clickable(enabled = !merging) {
                            if (job.hasMerged) activity.save(job) else job.merge()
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
                    Text(stringResource(R.string.clips_label), color = Quiet, fontSize = 11.sp)
                    Text("${p.clips.size}", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(if (job.hasMerged) R.string.ready_label else R.string.combined_label), color = Quiet, fontSize = 11.sp)
                    Text(clock(job.displayedDuration), color = Accent, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(stringResource(R.string.canvas_label), color = Quiet, fontSize = 11.sp)
                    Text("${cw}x${ch}", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                }
            }

            // Scrollable controls
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Clip order list
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Card).border(1.dp, Edge, RoundedCornerShape(18.dp)).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.clip_order), fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Box(
                            Modifier.clip(RoundedCornerShape(14.dp)).background(Accent)
                                .clickable { addMore.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) }
                                .testTag("add-clip")
                                .padding(horizontal = 11.dp, vertical = 6.dp),
                        ) {
                            Text("+ ${stringResource(R.string.add_clip)}", color = OnAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    p.clips.forEachIndexed { idx, clip ->
                        val selected = !job.hasMerged && idx == job.selectedIndex
                        Row(
                            Modifier.fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (selected) Accent.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.05f))
                                .clickable { job.selectClip(idx) }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                Modifier.clip(CircleShape).background(if (selected) Accent else Color.White.copy(alpha = 0.14f)).padding(horizontal = 8.dp, vertical = 3.dp),
                            ) {
                                Text("${idx + 1}", color = if (selected) OnAccent else Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                            Column(Modifier.weight(1f)) {
                                Text(clip.title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1)
                                Text("${clock(clip.seconds)} · ${clip.width}x${clip.height}", color = Quiet, fontSize = 11.sp)
                            }
                            Box(
                                Modifier.clip(RoundedCornerShape(10.dp)).background(if (clip.muted) Accent else Color.White.copy(alpha = 0.08f))
                                    .clickable { job.toggleMute(idx) }
                                    .testTag("mute-$idx")
                                    .padding(horizontal = 8.dp, vertical = 5.dp),
                            ) {
                                Text(
                                    stringResource(if (clip.muted) R.string.muted_short else R.string.sound_short),
                                    color = if (clip.muted) OnAccent else Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            if (idx > 0) {
                                Box(
                                    Modifier.clip(CircleShape).background(Color.White.copy(alpha = 0.08f))
                                        .clickable { job.moveClip(idx, -1) }
                                        .testTag("move-up-$idx")
                                        .padding(horizontal = 8.dp, vertical = 5.dp),
                                ) { Text("↑", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                            }
                            if (idx < p.clips.lastIndex) {
                                Box(
                                    Modifier.clip(CircleShape).background(Color.White.copy(alpha = 0.08f))
                                        .clickable { job.moveClip(idx, 1) }
                                        .testTag("move-down-$idx")
                                        .padding(horizontal = 8.dp, vertical = 5.dp),
                                ) { Text("↓", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                            }
                        }
                    }
                }

                // Aspect ratio
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Card).border(1.dp, Edge, RoundedCornerShape(18.dp)).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(stringResource(R.string.aspect_ratio), fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Text("${cw}x${ch}", color = Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            JoinAspect.MATCH_FIRST to stringResource(R.string.aspect_auto),
                            JoinAspect.PORTRAIT_9X16 to "9:16",
                            JoinAspect.LANDSCAPE_16X9 to "16:9",
                            JoinAspect.SQUARE_1X1 to "1:1",
                        ).forEach { (aspect, label) ->
                            val chosen = s.aspect == aspect
                            Box(
                                Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                                    .background(if (chosen) Accent else Color.White.copy(alpha = 0.08f))
                                    .clickable { job.setAspect(aspect) }
                                    .testTag("aspect-${aspect.key}")
                                    .padding(vertical = 10.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(label, color = if (chosen) OnAccent else Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                // Transition
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Card).border(1.dp, Edge, RoundedCornerShape(18.dp)).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(stringResource(R.string.transition_label), fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            JoinTransition.CUT to R.string.clean_cut,
                            JoinTransition.FADE to R.string.smooth_fade,
                        ).forEach { (mode, labelId) ->
                            val chosen = s.transition == mode
                            Box(
                                Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                                    .background(if (chosen) Accent else Color.White.copy(alpha = 0.08f))
                                    .clickable { job.setTransition(mode) }
                                    .testTag("transition-${mode.key}")
                                    .padding(vertical = 10.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(stringResource(labelId), color = if (chosen) OnAccent else Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }

        // Merging overlay
        (job.phase as? JoinJob.Phase.Merging)?.let { r ->
            Box(Modifier.fillMaxSize().background(Color(0x99000000)), contentAlignment = Alignment.Center) {
                Column(
                    Modifier.clip(RoundedCornerShape(20.dp)).background(Card).border(1.dp, Edge, RoundedCornerShape(20.dp)).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    LinearProgressIndicator(progress = { r.done.toFloat() }, color = Accent, trackColor = Color.White.copy(alpha = 0.14f))
                    Text(stringResource(R.string.merging_clips), fontWeight = FontWeight.SemiBold)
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
                    Text(stringResource(R.string.clips_merged_summary, p.clips.size, clock(job.displayedDuration)), color = Accent, fontWeight = FontWeight.SemiBold)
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
            title = { Text(stringResource(R.string.merge_failed_title)) },
            text = { Text(msg, color = Quiet) },
            confirmButton = { TextButton(onClick = { job.trouble = null }) { Text(stringResource(R.string.ok), color = Accent) } },
        )
    }
}
