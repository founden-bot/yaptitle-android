package cc.yapcam.yaprewind

import android.net.Uri
import android.widget.VideoView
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.math.abs

@Composable
fun RewindPage(activity: MainActivity, job: RewindJob) {
    val project = job.project
    val settings = project.settings
    val phase = job.phase
    val busy = phase is RewindJob.Phase.Exporting
    var playing by remember(job.videoRevision) { mutableStateOf(false) }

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
                text = if (phase is RewindJob.Phase.Ready) stringResource(R.string.save) else stringResource(R.string.reverse_action),
                modifier = Modifier.testTag("reverse-btn"),
                enabled = !busy,
            ) {
                activity.reverseOrSave(job)
            }
        }

        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Video preview surface (always muted for simulator/emulator silence and clean preview)
            Box(
                Modifier.fillMaxWidth().height(230.dp).clip(RoundedCornerShape(20.dp)).background(Color.Black),
                contentAlignment = Alignment.Center,
            ) {
                val activeFile = job.activeVideoFile()
                key(job.videoRevision, activeFile.absolutePath) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            VideoView(ctx).apply {
                                setVideoURI(Uri.fromFile(activeFile))
                                setOnPreparedListener { mp ->
                                    mp.isLooping = true
                                    mp.setVolume(0f, 0f)
                                    seekTo(100)
                                }
                            }
                        },
                        update = { vv ->
                            if (playing && !vv.isPlaying) vv.start()
                            else if (!playing && vv.isPlaying) vv.pause()
                        },
                    )
                }
                RoundIcon(
                    icon = if (playing) R.drawable.ic_pause else R.drawable.ic_play,
                    label = stringResource(if (playing) R.string.pause else R.string.play),
                    modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp).testTag("play-btn"),
                ) { playing = !playing }
            }

            // Status / ready card
            when (phase) {
                is RewindJob.Phase.Exporting -> {
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Card).padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(stringResource(R.string.reversing_frames), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        LinearProgressIndicator(
                            progress = { phase.progress.coerceIn(0.05f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                            color = Accent,
                            trackColor = Edge,
                        )
                    }
                }
                is RewindJob.Phase.Ready -> {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Card).border(1.dp, Accent.copy(alpha = 0.5f), RoundedCornerShape(16.dp)).padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            if (job.saved) stringResource(R.string.saved) else stringResource(R.string.reverse_ready),
                            color = AccentSoft,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                            modifier = Modifier.weight(1f),
                        )
                        WideButton(stringResource(R.string.save), Modifier.testTag("save-btn"), filled = false) {
                            activity.reverseOrSave(job)
                        }
                        WideButton(stringResource(R.string.share), Modifier.testTag("share-btn")) {
                            job.shareIntent()?.let { activity.share(it) }
                        }
                    }
                }
                is RewindJob.Phase.Failed -> {
                    Text(phase.message, color = Color(0xFFFF7A90), fontSize = 13.sp)
                }
                RewindJob.Phase.Idle -> Unit
            }

            // Metrics bar
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Card).padding(14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                MetricItem(stringResource(R.string.clip_range), RewindModel.formatDuration(RewindModel.clipDuration(project.seconds, settings)))
                MetricItem(stringResource(R.string.output_label), RewindModel.formatDuration(RewindModel.outputDuration(project.seconds, settings)), accent = true)
                MetricItem(stringResource(R.string.speed_label), RewindModel.formatSpeed(settings.speed))
            }

            // Filmstrip + trim range
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Card).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(stringResource(R.string.reverse_timeline), fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = Quiet)
                if (job.filmstrip.isNotEmpty()) {
                    Row(
                        Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(10.dp)),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        for (bmp in job.filmstrip) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            )
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.start_label), fontSize = 12.sp, color = Quiet, modifier = Modifier.width(44.dp))
                    Slider(
                        value = settings.startFraction.toFloat(),
                        onValueChange = { v ->
                            val (s, e) = RewindModel.clampRange(v.toDouble(), settings.endFraction)
                            job.updateSettings { it.copy(startFraction = s, endFraction = e) }
                        },
                        valueRange = 0f..0.85f,
                        enabled = !busy,
                        colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent),
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.end_label), fontSize = 12.sp, color = Quiet, modifier = Modifier.width(44.dp))
                    Slider(
                        value = settings.endFraction.toFloat(),
                        onValueChange = { v ->
                            val (s, e) = RewindModel.clampRange(settings.startFraction, v.toDouble())
                            job.updateSettings { it.copy(startFraction = s, endFraction = e) }
                        },
                        valueRange = 0.15f..1f,
                        enabled = !busy,
                        colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent),
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // Direction picker
            ControlCard(stringResource(R.string.direction_label)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChoiceChip(stringResource(R.string.mode_reverse), settings.direction == RewindDirection.REVERSE, Modifier.weight(1f).testTag("dir-reverse")) {
                        job.updateSettings { it.copy(direction = RewindDirection.REVERSE) }
                    }
                    ChoiceChip(stringResource(R.string.mode_boomerang), settings.direction == RewindDirection.BOOMERANG, Modifier.weight(1f).testTag("dir-boomerang")) {
                        job.updateSettings { it.copy(direction = RewindDirection.BOOMERANG) }
                    }
                    ChoiceChip(stringResource(R.string.mode_rewind_play), settings.direction == RewindDirection.REWIND_PLAY, Modifier.weight(1f).testTag("dir-rewind-play")) {
                        job.updateSettings { it.copy(direction = RewindDirection.REWIND_PLAY) }
                    }
                }
            }

            // Audio picker
            ControlCard(stringResource(R.string.audio_label)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChoiceChip(stringResource(R.string.audio_reverse), settings.audio == RewindAudioMode.REVERSE, Modifier.weight(1f).testTag("audio-reverse")) {
                        job.updateSettings { it.copy(audio = RewindAudioMode.REVERSE) }
                    }
                    ChoiceChip(stringResource(R.string.audio_original), settings.audio == RewindAudioMode.ORIGINAL, Modifier.weight(1f).testTag("audio-original")) {
                        job.updateSettings { it.copy(audio = RewindAudioMode.ORIGINAL) }
                    }
                    ChoiceChip(stringResource(R.string.mute_label), settings.audio == RewindAudioMode.MUTE, Modifier.weight(1f).testTag("audio-mute")) {
                        job.updateSettings { it.copy(audio = RewindAudioMode.MUTE) }
                    }
                }
            }

            // Speed picker
            ControlCard(stringResource(R.string.speed_label)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (sp in RewindModel.speeds) {
                        val tag = "speed-${RewindModel.formatSpeed(sp)}"
                        ChoiceChip(RewindModel.formatSpeed(sp), abs(settings.speed - sp) < 0.01, Modifier.weight(1f).testTag(tag)) {
                            job.updateSettings { it.copy(speed = sp) }
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun MetricItem(label: String, value: String, accent: Boolean = false) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, color = Quiet, fontSize = 11.sp)
        Text(value, color = if (accent) AccentSoft else Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
    }
}

@Composable
private fun ControlCard(title: String, content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Card).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(title, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = Quiet)
        content()
    }
}

@Composable
private fun ChoiceChip(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) Accent else Color(0xFF1D2242))
            .border(1.dp, if (selected) Accent else Edge, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = if (selected) OnAccent else Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
