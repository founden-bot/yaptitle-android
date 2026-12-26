package cc.yapcam.yapmix

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun MixPage(activity: MainActivity, job: MixJob) {
    val project = job.project
    val settings = project.settings
    val phase = job.phase
    val busy = phase is MixJob.Phase.Exporting

    val pickAudio = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            job.attachCustomAudio(uri, uri.lastPathSegment ?: "Audio track")
        }
    }

    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        // Top bar
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            RoundIcon(R.drawable.ic_back, stringResource(R.string.back)) {
                if (!busy) activity.go(MainActivity.Page.Home)
            }
            Text(
                project.title,
                fontWeight = FontWeight.SemiBold,
                fontSize = 16.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            WideButton(
                text = if (phase is MixJob.Phase.Ready) stringResource(R.string.save) else stringResource(R.string.export_action),
                modifier = Modifier.testTag("export-btn"),
                enabled = !busy,
            ) {
                activity.exportOrSave(job)
            }
        }

        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Compact video preview
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Box(
                    Modifier
                        .height(168.dp)
                        .aspectRatio(9f / 16f)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.Black)
                        .border(1.dp, Accent.copy(alpha = 0.5f), RoundedCornerShape(16.dp)),
                    contentAlignment = Alignment.BottomStart,
                ) {
                    job.thumbnail?.let { bmp ->
                        Image(bmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    }
                    Text(
                        MixModel.formatPercent(settings.musicVolume),
                        Modifier.padding(6.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xAA000000)).padding(horizontal = 8.dp, vertical = 3.dp),
                        color = AccentSoft,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            // Status / ready card
            when (phase) {
                is MixJob.Phase.Exporting -> {
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Card).padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(stringResource(R.string.mixing_audio), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        LinearProgressIndicator(
                            progress = { phase.progress.coerceIn(0.05f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                            color = Accent,
                            trackColor = Edge,
                        )
                    }
                }
                is MixJob.Phase.Ready -> {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Card).border(1.dp, Accent.copy(alpha = 0.5f), RoundedCornerShape(16.dp)).padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            if (job.saved) stringResource(R.string.saved) else stringResource(R.string.mixed_ready),
                            color = AccentSoft,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                            modifier = Modifier.weight(1f),
                        )
                        WideButton(stringResource(R.string.save), Modifier.testTag("save-btn"), filled = false) {
                            activity.exportOrSave(job)
                        }
                        WideButton(stringResource(R.string.share), Modifier.testTag("share-btn")) {
                            job.shareIntent()?.let { activity.share(it) }
                        }
                    }
                }
                is MixJob.Phase.Failed -> {
                    Text(phase.message, color = Color(0xFFFF7A90), fontSize = 13.sp)
                }
                MixJob.Phase.Idle -> Unit
            }

            // Built-in music tracks + Import button (above fold!)
            ControlCard(stringResource(R.string.track_label), actionText = stringResource(R.string.import_audio), onAction = {
                pickAudio.launch(arrayOf("audio/*"))
            }) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ChoiceChip(stringResource(R.string.track_lofi), settings.customAudioName == null && settings.track == BuiltInTrack.LOFI, Modifier.weight(1f).testTag("track-lofi")) {
                        job.updateSettings { it.copy(track = BuiltInTrack.LOFI, customAudioName = null, customAudioTitle = null) }
                    }
                    ChoiceChip(stringResource(R.string.track_pulse), settings.customAudioName == null && settings.track == BuiltInTrack.PULSE, Modifier.weight(1f).testTag("track-pulse")) {
                        job.updateSettings { it.copy(track = BuiltInTrack.PULSE, customAudioName = null, customAudioTitle = null) }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ChoiceChip(stringResource(R.string.track_ambient), settings.customAudioName == null && settings.track == BuiltInTrack.AMBIENT, Modifier.weight(1f).testTag("track-ambient")) {
                        job.updateSettings { it.copy(track = BuiltInTrack.AMBIENT, customAudioName = null, customAudioTitle = null) }
                    }
                    ChoiceChip(stringResource(R.string.track_groove), settings.customAudioName == null && settings.track == BuiltInTrack.GROOVE, Modifier.weight(1f).testTag("track-groove")) {
                        job.updateSettings { it.copy(track = BuiltInTrack.GROOVE, customAudioName = null, customAudioTitle = null) }
                    }
                }
            }

            // Mix / Replace / Duck presets + Volume sliders (above fold!)
            ControlCard(stringResource(R.string.preset_label)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val active = settings.activePreset()
                    ChoiceChip(stringResource(R.string.preset_mix), active == MixPreset.MIX, Modifier.weight(1f).testTag("preset-mix")) {
                        job.updateSettings { it.withPreset(MixPreset.MIX) }
                    }
                    ChoiceChip(stringResource(R.string.preset_replace), active == MixPreset.REPLACE, Modifier.weight(1f).testTag("preset-replace")) {
                        job.updateSettings { it.withPreset(MixPreset.REPLACE) }
                    }
                    ChoiceChip(stringResource(R.string.preset_duck), active == MixPreset.DUCK, Modifier.weight(1f).testTag("preset-duck")) {
                        job.updateSettings { it.withPreset(MixPreset.DUCK) }
                    }
                }

                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.orig_volume), fontSize = 12.sp, color = Quiet, modifier = Modifier.weight(1f))
                    Text(MixModel.formatPercent(settings.originalVolume), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                Slider(
                    value = settings.originalVolume,
                    onValueChange = { v -> job.updateSettings { it.copy(originalVolume = v) } },
                    valueRange = 0f..1f,
                    enabled = !busy,
                    colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent),
                )

                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.music_volume), fontSize = 12.sp, color = Quiet, modifier = Modifier.weight(1f))
                    Text(MixModel.formatPercent(settings.musicVolume), fontSize = 12.sp, color = Accent, fontWeight = FontWeight.Bold)
                }
                Slider(
                    value = settings.musicVolume,
                    onValueChange = { v -> job.updateSettings { it.copy(musicVolume = v) } },
                    valueRange = 0f..1f,
                    enabled = !busy,
                    colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent),
                )
            }

            // Start point trim & Fade/Loop toggles
            ControlCard("${stringResource(R.string.start_point)} · ${MixModel.formatClock(settings.startSeconds)}") {
                Slider(
                    value = settings.startSeconds,
                    onValueChange = { v -> job.updateSettings { it.copy(startSeconds = v) } },
                    valueRange = 0f..maxOf(0.5f, settings.maxStartOffset()),
                    enabled = !busy,
                    colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent),
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ChoiceChip(stringResource(R.string.fade_edges), settings.fadeEdges, Modifier.weight(1f).testTag("toggle-fade")) {
                        job.updateSettings { it.copy(fadeEdges = !it.fadeEdges) }
                    }
                    ChoiceChip(stringResource(R.string.loop_track), settings.loopMusic, Modifier.weight(1f).testTag("toggle-loop")) {
                        job.updateSettings { it.copy(loopMusic = !it.loopMusic) }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun ControlCard(
    title: String,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Card).border(1.dp, Edge, RoundedCornerShape(18.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Quiet, modifier = Modifier.weight(1f))
            if (actionText != null && onAction != null) {
                Text(actionText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Accent, modifier = Modifier.clickable(onClick = onAction))
            }
        }
        content()
    }
}

@Composable
private fun ChoiceChip(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) Accent else Color(0x16FFFFFF))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = if (selected) OnAccent else Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
