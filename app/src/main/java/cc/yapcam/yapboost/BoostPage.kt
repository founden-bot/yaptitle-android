package cc.yapcam.yapboost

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
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
fun BoostPage(activity: MainActivity, job: BoostJob) {
    val p = job.project
    val s = p.settings
    val analysis = job.analysis
    val boostedDB = BoostModel.projectedLoudnessDB(analysis.rmsDB, s)
    val exporting = job.phase is BoostJob.Phase.Exporting

    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        // Top bar
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            RoundIcon(R.drawable.ic_back, stringResource(R.string.back)) {
                if (!exporting) activity.go(MainActivity.Page.Home)
            }
            Text(
                s.badgeSummary(),
                Modifier.clip(RoundedCornerShape(14.dp)).background(Accent).padding(horizontal = 10.dp, vertical = 5.dp),
                color = OnAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold,
            )
            Text(
                s.percentLabel(),
                Modifier.clip(RoundedCornerShape(14.dp)).background(Card).padding(horizontal = 10.dp, vertical = 5.dp),
                color = Quiet, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.weight(1f))
            WideButton(
                text = if (job.phase is BoostJob.Phase.Ready) stringResource(R.string.save) else stringResource(R.string.boost_action),
                modifier = Modifier.testTag(if (job.phase is BoostJob.Phase.Ready) "save-btn" else "boost-btn"),
                enabled = !exporting && job.phase !is BoostJob.Phase.Analyzing,
            ) {
                activity.boostOrSave(job)
            }
        }

        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Video preview frame card
            Box(
                Modifier.fillMaxWidth().height(176.dp).clip(RoundedCornerShape(18.dp))
                    .background(Color.Black).border(1.dp, Accent.copy(alpha = 0.35f), RoundedCornerShape(18.dp)),
                contentAlignment = Alignment.Center,
            ) {
                val bmp = job.previewBitmap
                if (bmp != null) {
                    Image(bmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }
                if (s.limiterOn && !s.muted) {
                    Text(
                        stringResource(R.string.zero_clip),
                        Modifier.align(Alignment.BottomEnd).padding(10.dp)
                            .clip(RoundedCornerShape(12.dp)).background(Color(0xAA000000))
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        color = Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                    )
                }
            }

            // Loudness metrics row
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Card).border(1.dp, Edge, RoundedCornerShape(16.dp)).padding(14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                MetricCol(stringResource(R.string.original_label), BoostModel.formatDB(analysis.rmsDB), Color.White)
                MetricCol(stringResource(R.string.boosted_label), BoostModel.formatDB(boostedDB), Accent)
                MetricCol(stringResource(R.string.gain_label), s.badgeSummary(), Color.White)
            }

            // Before/after visual waveform
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Card).border(1.dp, Edge, RoundedCornerShape(16.dp)).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(stringResource(R.string.audio_level), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Text(
                        when {
                            job.phase is BoostJob.Phase.Analyzing -> stringResource(R.string.analyzing)
                            s.limiterOn -> stringResource(R.string.limiter_active)
                            else -> stringResource(R.string.direct_gain)
                        },
                        color = Accent, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                    )
                }
                val gainScale = min(4.0, s.linearGain).toFloat()
                Row(
                    Modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(10.dp))
                        .background(Color(0x55000000)).padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    for (bar in analysis.bars) {
                        val origFrac = bar.coerceIn(0.08f, 1f)
                        val rawBoost = bar * gainScale
                        val limBoost = if (s.limiterOn) BoostModel.softLimit(rawBoost, 0.96f) else rawBoost.coerceAtMost(1f)
                        val boostFrac = if (s.muted) 0.05f else limBoost.coerceIn(0.08f, 1f)
                        Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.BottomCenter) {
                            Box(Modifier.fillMaxWidth().fillMaxHeight(boostFrac).clip(RoundedCornerShape(2.dp)).background(Accent.copy(alpha = if (s.muted) 0.25f else 0.9f)))
                            Box(Modifier.fillMaxWidth().fillMaxHeight(origFrac).clip(RoundedCornerShape(2.dp)).background(Color(0x55FFFFFF)))
                        }
                    }
                }
            }

            // Presets + slider + toggles
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Card).border(1.dp, Edge, RoundedCornerShape(16.dp)).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PresetPill(stringResource(R.string.auto_14), !s.muted && abs(s.gainDB - analysis.autoGainDB) < 0.6, "preset-auto") { job.applyAutoLevel() }
                    PresetPill(stringResource(R.string.plus_6), !s.muted && abs(s.gainDB - 6.0) < 0.4, "preset-6") { job.setGainDB(6.0) }
                    PresetPill(stringResource(R.string.plus_12), !s.muted && abs(s.gainDB - 12.0) < 0.4, "preset-12") { job.setGainDB(12.0) }
                    PresetPill(stringResource(R.string.plus_20), !s.muted && abs(s.gainDB - 20.0) < 0.4, "preset-20") { job.setGainDB(20.0) }
                    PresetPill(stringResource(R.string.mute_label), s.muted, "preset-mute") { job.setMuted() }
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(stringResource(R.string.volume_boost), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text("${s.badgeSummary()} · ${s.percentLabel()}", color = Accent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                    Slider(
                        value = if (s.muted) BoostModel.MIN_GAIN_DB.toFloat() else s.gainDB.toFloat(),
                        onValueChange = { v -> job.setGainDB((v * 2f).roundToInt() / 2.0) },
                        valueRange = BoostModel.MIN_GAIN_DB.toFloat()..BoostModel.MAX_GAIN_DB.toFloat(),
                        colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent),
                        modifier = Modifier.testTag("gain-slider"),
                    )
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ToggleChip(stringResource(R.string.soft_limiter), s.limiterOn, Modifier.weight(1f).testTag("toggle-limiter")) { job.toggleLimiter() }
                    ToggleChip(stringResource(R.string.voice_clarity), s.voiceClarity, Modifier.weight(1f).testTag("toggle-voice")) { job.toggleVoiceClarity() }
                }
            }

            if (job.phase is BoostJob.Phase.Exporting) {
                val pct = (job.phase as BoostJob.Phase.Exporting).progress.toFloat().coerceIn(0f, 1f)
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Card).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(stringResource(R.string.boosting_audio), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    LinearProgressIndicator(progress = { pct }, modifier = Modifier.fillMaxWidth(), color = Accent)
                }
            }

            Spacer(Modifier.height(8.dp))
        }

        if (job.phase is BoostJob.Phase.Ready) {
            Row(
                Modifier.fillMaxWidth().background(Color(0xCC0D0509)).padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.boost_ready), color = Accent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Text("${s.badgeSummary()} · ${BoostModel.formatBytes(p.outputBytes)}", color = Quiet, fontSize = 12.sp)
                }
                WideButton(
                    text = if (job.savedUri != null) stringResource(R.string.saved) else stringResource(R.string.save),
                    modifier = Modifier.testTag("gallery-save-btn"),
                    filled = false,
                ) {
                    activity.boostOrSave(job)
                }
                WideButton(
                    text = stringResource(R.string.share),
                    modifier = Modifier.testTag("share-btn"),
                ) {
                    job.shareIntent()?.let { activity.share(it) }
                }
            }
        }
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
private fun MetricCol(label: String, value: String, valueColor: Color) = Column {
    Text(label, color = Dim, fontSize = 11.sp)
    Text(value, color = valueColor, fontSize = 15.sp, fontWeight = FontWeight.Bold)
}

@Composable
private fun PresetPill(label: String, active: Boolean, tag: String, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(16.dp))
            .background(if (active) Accent else Color(0x1AFFFFFF))
            .clickable(onClick = onClick)
            .testTag(tag)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(label, color = if (active) OnAccent else Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun ToggleChip(label: String, active: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.clip(RoundedCornerShape(12.dp))
            .background(if (active) Accent else Color(0x16FFFFFF))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (active) OnAccent else Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}
