package cc.yapcam.yapshrink

import android.content.Intent
import androidx.annotation.OptIn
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@OptIn(UnstableApi::class)
@Composable
fun ShrinkPage(activity: MainActivity, job: ShrinkJob) {
    val phase = job.phase
    val plan = job.plan
    val settings = job.project.settings
    val outBytes = job.displayedOutputBytes
    val savedPct = job.displayedSavedPercent

    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        Column(Modifier.fillMaxSize()) {
            // Top bar
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                RoundIcon(R.drawable.ic_back, stringResource(R.string.close), Modifier.testTag("back"), enabled = phase is ShrinkJob.Phase.Ready) {
                    activity.go(MainActivity.Page.Home)
                }
                Row(
                    Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(Accent)
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                            .testTag("savings-badge"),
                    ) {
                        Text(
                            "-${savedPct}%",
                            color = OnAccent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(Card)
                            .border(1.dp, Edge, RoundedCornerShape(14.dp))
                            .padding(horizontal = 8.dp, vertical = 5.dp)
                            .testTag("resolution-badge"),
                    ) {
                        Text(
                            "${plan.outputWidth}\u00D7${plan.outputHeight}",
                            color = Quiet,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }

                val isSave = job.hasEncoded
                Box(
                    Modifier
                        .clip(RoundedCornerShape(18.dp))
                        .background(if (phase is ShrinkJob.Phase.Ready) Accent else Accent.copy(alpha = 0.4f))
                        .clickable(enabled = phase is ShrinkJob.Phase.Ready, role = Role.Button) {
                            if (isSave) activity.save(job) else job.compress()
                        }
                        .testTag(if (isSave) "save" else "compress")
                        .padding(horizontal = 16.dp, vertical = 9.dp),
                ) {
                    Text(
                        stringResource(if (isSave) R.string.save else R.string.compress),
                        color = OnAccent,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            // Video preview area
            Box(
                Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).clip(RoundedCornerShape(22.dp)).background(Color.Black),
                contentAlignment = Alignment.Center,
            ) {
                val exo = job.player
                if (exo != null) {
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                useController = false
                                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                                player = exo
                            }
                        },
                        update = { if (it.player !== exo) it.player = exo },
                        modifier = Modifier.fillMaxSize().clickable { job.playOrPause() },
                    )
                }

                if (job.hasEncoded) {
                    Box(
                        Modifier
                            .align(Alignment.TopStart)
                            .padding(14.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (job.showingOriginal) Color.Black.copy(alpha = 0.65f) else Accent)
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text(
                            stringResource(if (job.showingOriginal) R.string.original else R.string.compressed),
                            color = if (job.showingOriginal) Color.White else OnAccent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }

                Row(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RoundIcon(
                        if (job.playing) R.drawable.ic_pause else R.drawable.ic_play,
                        stringResource(if (job.playing) R.string.pause else R.string.play),
                        Modifier.testTag("play-pause"),
                        size = 40.dp,
                        ground = Color.Black.copy(alpha = 0.6f),
                    ) { job.playOrPause() }

                    Spacer(Modifier.weight(1f))

                    if (job.hasEncoded) {
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(18.dp))
                                .background(if (job.showingOriginal) Accent else Color.Black.copy(alpha = 0.62f))
                                .clickable(role = Role.Button) { job.toggleCompareOriginal() }
                                .testTag("compare")
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            Text(
                                stringResource(if (job.showingOriginal) R.string.showing_original else R.string.compare_original),
                                color = if (job.showingOriginal) OnAccent else Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }

            // Size summary bar
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(stringResource(R.string.original), fontSize = 11.sp, color = Quiet)
                    Text(ShrinkPlanner.formatBytes(job.project.sourceBytes), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
                Text("\u2192", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Accent)
                Column {
                    Text(
                        stringResource(if (job.hasEncoded) R.string.compressed else R.string.estimated),
                        fontSize = 11.sp,
                        color = if (job.hasEncoded) Accent else Quiet,
                    )
                    Text(ShrinkPlanner.formatBytes(outBytes), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Accent)
                }
                Spacer(Modifier.weight(1f))
                Column(horizontalAlignment = Alignment.End) {
                    Text(stringResource(R.string.saved_label), fontSize = 11.sp, color = Quiet)
                    Text(ShrinkPlanner.formatBytes((job.project.sourceBytes - outBytes).coerceAtLeast(0L)), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            // Controls panel
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                    .background(Card)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PresetChip(stringResource(R.string.preset_tiny), settings.preset == ShrinkPreset.TINY, "preset-tiny", Modifier.weight(1f)) { job.selectPreset(ShrinkPreset.TINY) }
                    PresetChip(stringResource(R.string.preset_balanced), settings.preset == ShrinkPreset.BALANCED, "preset-balanced", Modifier.weight(1f)) { job.selectPreset(ShrinkPreset.BALANCED) }
                    PresetChip(stringResource(R.string.preset_sharp), settings.preset == ShrinkPreset.SHARP, "preset-sharp", Modifier.weight(1f)) { job.selectPreset(ShrinkPreset.SHARP) }
                    PresetChip(stringResource(R.string.preset_target), settings.preset == ShrinkPreset.TARGET, "preset-target", Modifier.weight(1f)) { job.selectPreset(ShrinkPreset.TARGET) }
                }

                if (settings.preset == ShrinkPreset.TARGET) {
                    val srcMB = max(0.5f, job.project.sourceBytes / 1_000_000f)
                    val minMB = max(0.2f, min(0.5f, srcMB * 0.15f))
                    val maxMB = max(minMB + 0.5f, min(200f, srcMB * 0.90f))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(stringResource(R.string.target_label), fontSize = 12.sp, color = Quiet, modifier = Modifier.width(68.dp))
                        Slider(
                            value = settings.targetMB.coerceIn(minMB, maxMB),
                            onValueChange = { job.updateTargetMB(it) },
                            valueRange = minMB..maxMB,
                            modifier = Modifier.weight(1f).testTag("target-mb-slider"),
                            colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent),
                        )
                        Text(ShrinkPlanner.formatMB(settings.targetMB.coerceIn(minMB, maxMB)), fontSize = 12.sp, color = Accent, fontWeight = FontWeight.Bold, modifier = Modifier.width(56.dp), textAlign = TextAlign.End)
                    }
                } else {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(stringResource(R.string.quality_label), fontSize = 12.sp, color = Quiet, modifier = Modifier.width(68.dp))
                        Slider(
                            value = settings.quality,
                            onValueChange = { job.updateQuality(it) },
                            valueRange = 0.15f..0.95f,
                            modifier = Modifier.weight(1f).testTag("quality-slider"),
                            colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent),
                        )
                        Text("${(settings.quality * 100).roundToInt()}%", fontSize = 12.sp, color = Quiet, modifier = Modifier.width(44.dp), textAlign = TextAlign.End)
                    }
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    ResChip(stringResource(R.string.original), settings.resolution == ResolutionCap.ORIGINAL, "res-original") { job.selectResolution(ResolutionCap.ORIGINAL) }
                    ResChip("1080p", settings.resolution == ResolutionCap.P1080, "res-p1080") { job.selectResolution(ResolutionCap.P1080) }
                    ResChip("720p", settings.resolution == ResolutionCap.P720, "res-p720") { job.selectResolution(ResolutionCap.P720) }
                    ResChip("480p", settings.resolution == ResolutionCap.P480, "res-p480") { job.selectResolution(ResolutionCap.P480) }
                    Spacer(Modifier.weight(1f))
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.White.copy(alpha = 0.12f))
                            .clickable(role = Role.Button) { job.toggleCodec() }
                            .testTag("codec-toggle")
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                    ) {
                        Text(settings.codec.label, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        if (phase is ShrinkJob.Phase.Compressing) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.72f)), contentAlignment = Alignment.Center) {
                Column(
                    Modifier.clip(RoundedCornerShape(24.dp)).background(Card).border(1.dp, Edge, RoundedCornerShape(24.dp)).padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Text(stringResource(R.string.compressing, "${(phase.done * 100).roundToInt()}%"), fontWeight = FontWeight.SemiBold)
                    LinearProgressIndicator(
                        progress = { phase.done.toFloat().coerceIn(0f, 1f) },
                        modifier = Modifier.width(200.dp),
                        color = Accent,
                        trackColor = Color.White.copy(alpha = 0.14f),
                    )
                }
            }
        }
    }

    job.saved?.let { saved ->
        AlertDialog(
            modifier = Tagged,
            onDismissRequest = { job.saved = null; activity.afterSaved(job) },
            containerColor = Card,
            icon = { Icon(painterResource(R.drawable.ic_check), null, Modifier.size(36.dp), tint = Accent) },
            title = { Text(stringResource(R.string.saved), Modifier.testTag("saved")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        stringResource(
                            R.string.saved_detail,
                            ShrinkPlanner.formatBytes(job.project.sourceBytes),
                            ShrinkPlanner.formatBytes(outBytes),
                            savedPct,
                        ),
                        color = Quiet,
                    )
                    if (job.usedFreeOne) {
                        Text(stringResource(R.string.saved_free, stringResource(R.string.pro_name)), color = Quiet, fontSize = 13.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { job.saved = null; activity.afterSaved(job) },
                    modifier = Modifier.testTag("saved-done"),
                ) { Text(stringResource(R.string.done), color = Accent, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        activity.share(Intent(Intent.ACTION_SEND).setType(saved.mime).putExtra(Intent.EXTRA_STREAM, saved.uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                    },
                    modifier = Modifier.testTag("share"),
                ) { Text(stringResource(R.string.share)) }
            },
        )
    }

    job.trouble?.let { msg ->
        AlertDialog(
            modifier = Tagged,
            onDismissRequest = { job.trouble = null },
            containerColor = Card,
            text = { Text(msg) },
            confirmButton = { TextButton(onClick = { job.trouble = null }) { Text(stringResource(R.string.ok)) } },
        )
    }
}

@Composable
private fun PresetChip(label: String, active: Boolean, tag: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (active) Accent else Color.White.copy(alpha = 0.08f))
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { selected = active }
            .testTag(tag)
            .padding(vertical = 10.dp, horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (active) OnAccent else Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun ResChip(label: String, active: Boolean, tag: String, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (active) Accent else Color.White.copy(alpha = 0.08f))
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { selected = active }
            .testTag(tag)
            .padding(horizontal = 9.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (active) OnAccent else Quiet, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}
