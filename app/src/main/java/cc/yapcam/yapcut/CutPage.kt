package cc.yapcam.yapcut

import android.content.Intent
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.media3.ui.PlayerView
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
fun CutPage(activity: MainActivity, job: CutJob) {
    val p = job.project
    val s = p.settings
    val plan = job.plan
    val rendering = job.phase is CutJob.Phase.Rendering
    val analyzing = job.phase is CutJob.Phase.Analyzing
    val ready = job.phase is CutJob.Phase.Ready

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
                    stringResource(
                        when (s.preset) {
                            CutPreset.Tight -> R.string.preset_tight
                            CutPreset.Natural -> R.string.preset_natural
                            CutPreset.Gentle -> R.string.preset_gentle
                        }
                    ),
                    Modifier.clip(RoundedCornerShape(14.dp)).background(Accent).padding(horizontal = 10.dp, vertical = 5.dp),
                    color = OnAccent, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                )
                Text(
                    "-${CutModel.formatTime(plan.savedDuration)}",
                    Modifier.clip(RoundedCornerShape(14.dp)).background(Card).padding(horizontal = 10.dp, vertical = 5.dp),
                    color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.weight(1f))
                val actionText = if (ready) stringResource(R.string.save) else stringResource(R.string.cut_action)
                val actionTag = if (ready) "save-btn" else "cut-btn"
                Box(
                    Modifier.clip(RoundedCornerShape(20.dp))
                        .background(Accent.copy(alpha = if (rendering || analyzing) 0.45f else 1f))
                        .clickable(enabled = !rendering && !analyzing) { activity.cutOrSave(job) }
                        .testTag(actionTag)
                        .padding(horizontal = 16.dp, vertical = 9.dp),
                ) {
                    Text(actionText, color = OnAccent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }

            // Video preview
            Box(
                Modifier.fillMaxWidth().height(196.dp).padding(horizontal = 14.dp)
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
                        tint = Accent,
                    ) { job.playOrPause() }

                    if (ready) {
                        Box(
                            Modifier.clip(RoundedCornerShape(18.dp)).background(Color(0xB3000000))
                                .clickable { job.toggleCompareOriginal() }
                                .testTag("compare")
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            Text(
                                stringResource(if (job.showingOriginal) R.string.original_label else R.string.jump_cut_label),
                                color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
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
                    Text(stringResource(R.string.original_label), color = Quiet, fontSize = 11.sp)
                    Text(CutModel.formatTime(plan.originalDuration), fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(R.string.after_cut_label), color = Quiet, fontSize = 11.sp)
                    Text(CutModel.formatTime(plan.outputDuration), color = Accent, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(stringResource(R.string.saved_label), color = Quiet, fontSize = 11.sp)
                    Text("-${CutModel.formatTime(plan.savedDuration)} (${plan.savedPercent}%)", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
            }

            // Scrollable controls
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Waveform card
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Card)
                        .border(1.dp, Edge, RoundedCornerShape(18.dp)).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(stringResource(R.string.audio_waveform), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text(
                            if (analyzing) stringResource(R.string.analyzing)
                            else stringResource(R.string.pauses_cut_fmt, plan.cutPauseCount),
                            color = Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                        )
                    }
                    WaveformView(
                        envelope = job.envelope,
                        plan = plan,
                        thresholdDB = s.thresholdDB,
                        modifier = Modifier.fillMaxWidth().height(76.dp).clip(RoundedCornerShape(12.dp)),
                    )
                }

                // Preset & pause chips card
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Card)
                        .border(1.dp, Edge, RoundedCornerShape(18.dp)).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(stringResource(R.string.preset_label), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            CutPreset.entries.forEach { preset ->
                                val active = s.preset == preset
                                val label = stringResource(
                                    when (preset) {
                                        CutPreset.Tight -> R.string.preset_tight
                                        CutPreset.Natural -> R.string.preset_natural
                                        CutPreset.Gentle -> R.string.preset_gentle
                                    }
                                )
                                Box(
                                    Modifier.clip(RoundedCornerShape(14.dp))
                                        .background(if (active) Accent else Color(0x1FFFFFFF))
                                        .clickable { job.selectPreset(preset) }
                                        .testTag("preset-${preset.key}")
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                ) {
                                    Text(label, color = if (active) OnAccent else Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }

                    if (plan.pauses.isNotEmpty()) {
                        Text(stringResource(R.string.tap_pause_hint), color = Quiet, fontSize = 12.sp)
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            plan.pauses.forEach { pause ->
                                Box(
                                    Modifier.clip(RoundedCornerShape(14.dp))
                                        .background(if (pause.kept) Accent else Color(0x44EF4444))
                                        .border(1.dp, if (pause.kept) Accent else Color(0x88EF4444), RoundedCornerShape(14.dp))
                                        .clickable { job.toggleKeepPause(pause.id) }
                                        .testTag("pause-${pause.id}")
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                ) {
                                    Text(
                                        "${CutModel.formatTime(pause.start)} (-${CutModel.formatTime(pause.duration)})",
                                        color = if (pause.kept) OnAccent else Color.White,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }
                    }
                }

                // Sliders card
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Card)
                        .border(1.dp, Edge, RoundedCornerShape(18.dp)).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(stringResource(R.string.silence_level), color = Quiet, fontSize = 13.sp)
                        Text("${s.thresholdDB.roundToInt()} dB", color = Accent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                    Slider(
                        value = s.thresholdDB.toFloat(),
                        onValueChange = { job.setThresholdDB(it.toDouble()) },
                        valueRange = CutModel.MIN_THRESHOLD_DB.toFloat()..CutModel.MAX_THRESHOLD_DB.toFloat(),
                        colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent),
                    )

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(stringResource(R.string.min_pause), color = Quiet, fontSize = 13.sp)
                        Text(String.format(Locale.US, "%.2fs", s.minSilence), color = Accent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                    Slider(
                        value = s.minSilence.toFloat(),
                        onValueChange = { job.setMinSilence(it.toDouble()) },
                        valueRange = CutModel.MIN_PAUSE_FLOOR.toFloat()..CutModel.MAX_PAUSE_CEIL.toFloat(),
                        colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent),
                    )

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(stringResource(R.string.speech_padding), color = Quiet, fontSize = 13.sp)
                        Text("${(s.padding * 1000.0).roundToInt()} ms", color = Accent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                    Slider(
                        value = s.padding.toFloat(),
                        onValueChange = { job.setPadding(it.toDouble()) },
                        valueRange = CutModel.MIN_PADDING.toFloat()..CutModel.MAX_PADDING.toFloat(),
                        colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent),
                    )
                }

                Spacer(Modifier.height(12.dp))
            }

            // Bottom ready bar
            if (ready) {
                Row(
                    Modifier.fillMaxWidth().background(Color(0xCC000000)).padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.jump_cut_ready), color = Accent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Text(
                            "${CutModel.formatTime(plan.outputDuration)} · -${CutModel.formatTime(plan.savedDuration)}",
                            color = Quiet, fontSize = 12.sp,
                        )
                    }
                    WideButton(stringResource(R.string.share), Modifier.testTag("share-btn")) {
                        val dest = Library.of(activity).rendered(p)
                        if (dest.exists()) {
                            val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.files", dest)
                            activity.share(
                                Intent(Intent.ACTION_SEND).setType("video/mp4")
                                    .putExtra(Intent.EXTRA_STREAM, uri)
                                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            )
                        }
                    }
                }
            }
        }

        if (rendering) {
            val done = (job.phase as? CutJob.Phase.Rendering)?.done ?: 0.0
            Box(Modifier.fillMaxSize().background(Color(0xAA000000)), contentAlignment = Alignment.Center) {
                Column(
                    Modifier.clip(RoundedCornerShape(20.dp)).background(Card).border(1.dp, Edge, RoundedCornerShape(20.dp)).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("${stringResource(R.string.cutting_silences)} ${(done * 100).roundToInt()}%", fontWeight = FontWeight.SemiBold)
                    LinearProgressIndicator(
                        progress = { done.toFloat().coerceIn(0.05f, 1f) },
                        color = Accent,
                        trackColor = Color(0x28FFFFFF),
                    )
                }
            }
        }
    }

    job.saved?.let { saved ->
        AlertDialog(
            onDismissRequest = { job.saved = null },
            title = { Text(stringResource(R.string.saved)) },
            text = { Text(stringResource(R.string.jump_cut_ready)) },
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
private fun WaveformView(
    envelope: AudioEnvelope?,
    plan: CutPlan,
    thresholdDB: Double,
    modifier: Modifier = Modifier,
) {
    val bars = envelope?.displayBars(68) ?: FloatArray(68) { -46f }
    val total = max(0.1, plan.originalDuration)
    Canvas(modifier.background(Color(0x88000000))) {
        val w = size.width
        val h = size.height
        // Red cut silence bands
        for (pause in plan.pauses) {
            if (!pause.kept) {
                val x0 = (pause.start / total).toFloat() * w
                val x1 = (pause.end / total).toFloat() * w
                drawRect(Color(0x3DEF4444), Offset(x0, 0f), Size(max(2f, x1 - x0), h))
            }
        }
        val count = max(1, bars.size)
        val slot = w / count
        val barW = max(2f, slot * 0.62f)
        for (i in 0 until count) {
            val norm = ((bars[i].toDouble() + 60.0) / 60.0).coerceIn(0.06, 1.0).toFloat()
            val bh = norm * (h - 10f)
            val t = ((i + 0.5) / count) * total
            val isCut = plan.pauses.any { !it.kept && t >= it.start && t <= it.end }
            val x = i * slot + (slot - barW) / 2f
            drawRoundRect(
                color = if (isCut) Color(0xAAEF4444) else Accent,
                topLeft = Offset(x, h - 5f - bh),
                size = Size(barW, bh),
                cornerRadius = CornerRadius(barW / 2f, barW / 2f),
            )
        }
        val threshNorm = ((thresholdDB + 60.0) / 60.0).coerceIn(0.05, 0.95).toFloat()
        val ty = h - 5f - threshNorm * (h - 10f)
        drawLine(
            color = Color(0x73FFFFFF),
            start = Offset(0f, ty),
            end = Offset(w, ty),
            strokeWidth = 2f,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)),
        )
    }
}
