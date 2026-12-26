package cc.yapcam.yapframe

import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

@Composable
fun FramePage(activity: MainActivity, job: FrameJob) {
    val p = job.project
    val s = p.settings
    val exporting = job.phase is FrameJob.Phase.Exporting
    val ready = job.phase is FrameJob.Phase.Ready
    val (outW, outH) = FrameModel.outputDimensions(p.width, p.height, s.crop)

    Box(Modifier.fillMaxSize().background(Ground).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Column(Modifier.fillMaxSize()) {
            // Top bar
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                RoundIcon(R.drawable.ic_back, stringResource(R.string.back), Modifier.testTag("back")) {
                    if (!exporting) activity.go(MainActivity.Page.Home)
                }
                Text(
                    s.format.label,
                    Modifier.clip(RoundedCornerShape(14.dp)).background(Accent).padding(horizontal = 10.dp, vertical = 5.dp),
                    color = OnAccent, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                )
                Text(
                    FrameModel.formatPreciseTime(s.timeSeconds),
                    Modifier.clip(RoundedCornerShape(14.dp)).background(Card).padding(horizontal = 10.dp, vertical = 5.dp),
                    color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.weight(1f))
                val actionText = if (ready) stringResource(R.string.save) else stringResource(R.string.extract_action)
                val actionTag = if (ready) "save-btn" else "extract-btn"
                Box(
                    Modifier.clip(RoundedCornerShape(20.dp))
                        .background(Accent.copy(alpha = if (exporting) 0.45f else 1f))
                        .clickable(enabled = !exporting) { activity.extractOrSave(job) }
                        .testTag(actionTag)
                        .padding(horizontal = 16.dp, vertical = 9.dp),
                ) {
                    Text(actionText, color = OnAccent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }

            // Still frame preview
            Box(
                Modifier.fillMaxWidth().height(216.dp).padding(horizontal = 14.dp)
                    .clip(RoundedCornerShape(20.dp)).background(Color.Black),
                contentAlignment = Alignment.Center,
            ) {
                val bmp = job.previewBitmap
                if (bmp != null) {
                    Image(bmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                } else {
                    CircularProgressIndicator(color = Accent)
                }
                Row(
                    Modifier.align(Alignment.TopStart).fillMaxWidth().padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        "${outW}×${outH}",
                        Modifier.clip(RoundedCornerShape(12.dp)).background(Color(0x99000000)).padding(horizontal = 9.dp, vertical = 4.dp),
                        color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                    )
                    Text(
                        stringResource(R.string.frame_number_fmt, FrameModel.frameNumber(s.timeSeconds, p.fps)),
                        Modifier.clip(RoundedCornerShape(12.dp)).background(Color(0x99000000)).padding(horizontal = 9.dp, vertical = 4.dp),
                        color = Accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            // Metrics strip
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)
                    .clip(RoundedCornerShape(16.dp)).background(Card).border(1.dp, Edge, RoundedCornerShape(16.dp))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(stringResource(R.string.resolution_label), color = Quiet, fontSize = 11.sp)
                    Text("${outW}×${outH}", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(R.string.timestamp_label), color = Quiet, fontSize = 11.sp)
                    Text(FrameModel.formatPreciseTime(s.timeSeconds), color = Accent, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(stringResource(R.string.format_label), color = Quiet, fontSize = 11.sp)
                    Text(s.format.label, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
            }

            // Scrollable controls
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Scrubber card
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Card)
                        .border(1.dp, Edge, RoundedCornerShape(18.dp)).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(stringResource(R.string.frame_scrubber), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text("${p.fps.roundToInt()} fps", color = Quiet, fontSize = 12.sp)
                    }
                    Slider(
                        value = s.timeSeconds.toFloat(),
                        onValueChange = { job.updateTime(it.toDouble()) },
                        valueRange = 0f..max(0.1f, (p.seconds - 0.02).toFloat()),
                        colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent),
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        StepPill("-0.5s", Modifier.weight(1f).testTag("step-back-half")) { job.updateTime(s.timeSeconds - 0.5) }
                        StepPill(stringResource(R.string.step_back_1f), Modifier.weight(1f).testTag("step-back-1f")) { job.stepFrames(-1) }
                        StepPill(stringResource(R.string.step_fwd_1f), Modifier.weight(1f).testTag("step-fwd-1f")) { job.stepFrames(1) }
                        StepPill("+0.5s", Modifier.weight(1f).testTag("step-fwd-half")) { job.updateTime(s.timeSeconds + 0.5) }
                    }
                }

                // Sharpest frames card
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Card)
                        .border(1.dp, Edge, RoundedCornerShape(18.dp)).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.sharpest_frames), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Box(
                            Modifier.clip(RoundedCornerShape(14.dp))
                                .background(Accent.copy(alpha = if (job.scanning) 0.5f else 1f))
                                .clickable(enabled = !job.scanning) { job.scanSharpest() }
                                .testTag("find-sharpest")
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text(
                                stringResource(if (job.scanning) R.string.scanning else R.string.find_sharpest),
                                color = OnAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                            )
                        }
                    }

                    if (job.sharpPicks.isNotEmpty()) {
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            job.sharpPicks.forEach { pick ->
                                val selected = abs(pick.timeSeconds - s.timeSeconds) < 0.08
                                Column(
                                    Modifier.clickable { job.updateTime(pick.timeSeconds) }.testTag("sharp-pick-${pick.id}"),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Box(
                                        Modifier.size(width = 74.dp, height = 54.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .border(if (selected) 2.dp else 1.dp, if (selected) Accent else Edge, RoundedCornerShape(10.dp))
                                            .background(Color.Black),
                                    ) {
                                        pick.thumb?.let {
                                            Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                        }
                                        Text(
                                            "${pick.score}",
                                            Modifier.align(Alignment.TopEnd).padding(3.dp).clip(RoundedCornerShape(8.dp)).background(Accent).padding(horizontal = 5.dp, vertical = 1.dp),
                                            color = OnAccent, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                                        )
                                    }
                                    Text(
                                        FrameModel.formatPreciseTime(pick.timeSeconds),
                                        color = if (selected) Accent else Quiet, fontSize = 10.sp,
                                    )
                                }
                            }
                        }
                    }
                }

                // Format & crop card
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Card)
                        .border(1.dp, Edge, RoundedCornerShape(18.dp)).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.format_label), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            PhotoFormat.entries.forEach { fmt ->
                                val active = s.format == fmt
                                Box(
                                    Modifier.clip(RoundedCornerShape(14.dp))
                                        .background(if (active) Accent else Color(0x1FFFFFFF))
                                        .clickable { job.setFormat(fmt) }
                                        .testTag("format-${fmt.key}")
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                ) {
                                    Text(fmt.label, color = if (active) OnAccent else Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.crop_label), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            FrameCrop.entries.forEach { crop ->
                                val active = s.crop == crop
                                val label = if (crop == FrameCrop.Original) stringResource(R.string.original_label) else crop.key.replace('x', ':')
                                Box(
                                    Modifier.clip(RoundedCornerShape(14.dp))
                                        .background(if (active) Accent else Color(0x1FFFFFFF))
                                        .clickable { job.setCrop(crop) }
                                        .testTag("crop-${crop.key}")
                                        .padding(horizontal = 9.dp, vertical = 6.dp),
                                ) {
                                    Text(label, color = if (active) OnAccent else Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))
            }

            if (ready) {
                Row(
                    Modifier.fillMaxWidth().background(Color(0xCC000000)).padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.photo_ready), color = Accent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Text("${p.exportedWidth}×${p.exportedHeight} · ${s.format.label}", color = Quiet, fontSize = 12.sp)
                    }
                    WideButton(stringResource(R.string.share), Modifier.testTag("share-btn")) {
                        val dest = Library.of(activity).exported(p)
                        if (dest != null && dest.exists()) {
                            val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.files", dest)
                            activity.share(
                                Intent(Intent.ACTION_SEND).setType(s.format.mime)
                                    .putExtra(Intent.EXTRA_STREAM, uri)
                                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            )
                        }
                    }
                }
            }
        }

        if (exporting) {
            Box(Modifier.fillMaxSize().background(Color(0xAA000000)), contentAlignment = Alignment.Center) {
                Column(
                    Modifier.clip(RoundedCornerShape(20.dp)).background(Card).border(1.dp, Edge, RoundedCornerShape(20.dp)).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator(color = Accent)
                    Text(stringResource(R.string.extracting_photo), fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }

    job.saved?.let { saved ->
        AlertDialog(
            onDismissRequest = { job.saved = null },
            title = { Text(stringResource(R.string.saved)) },
            text = { Text(stringResource(R.string.photo_ready)) },
            confirmButton = {
                TextButton(onClick = {
                    val uri = saved.uri
                    job.saved = null
                    activity.share(
                        Intent(Intent.ACTION_SEND).setType(saved.mime)
                            .putExtra(Intent.EXTRA_STREAM, uri)
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    )
                }) { Text(stringResource(R.string.share), color = Accent) }
            },
            dismissButton = {
                TextButton(onClick = { job.saved = null }) { Text(stringResource(R.string.done)) }
            },
        )
    }

    job.trouble?.let { msg ->
        AlertDialog(
            onDismissRequest = { job.trouble = null },
            title = { Text(stringResource(R.string.export_failed_title)) },
            text = { Text(msg) },
            confirmButton = { TextButton(onClick = { job.trouble = null }) { Text(stringResource(R.string.ok), color = Accent) } },
        )
    }
}

@Composable
private fun StepPill(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.clip(RoundedCornerShape(14.dp)).background(Color(0x1FFFFFFF))
            .clickable(onClick = onClick).padding(vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
    }
}
