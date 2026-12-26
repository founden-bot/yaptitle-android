package cc.yapcam.yapgrid

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

@Composable
fun GridPage(activity: MainActivity, job: GridJob) {
    val project = job.project
    val settings = project.settings
    val phase = job.phase
    val busy = phase is GridJob.Phase.Exporting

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
                text = if (phase is GridJob.Phase.Ready) stringResource(R.string.save) else stringResource(R.string.export_action),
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
            // Live collage stage preview
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                BoxWithConstraints(
                    Modifier
                        .height(190.dp)
                        .aspectRatio(settings.aspect.ratio)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(settings.frameColor.argb))
                        .border(1.dp, Accent.copy(alpha = 0.5f), RoundedCornerShape(16.dp)),
                ) {
                    val density = LocalDensity.current
                    val wPx = with(density) { maxWidth.toPx() }
                    val hPx = with(density) { maxHeight.toPx() }
                    val padPx = with(density) { (settings.spacing * 0.6f).dp.toPx() }
                    val rects = GridModel.slotRects(settings.layout, wPx, hPx, padPx)
                    val radiusDp = (settings.cornerRadius * 0.65f).dp

                    for ((idx, r) in rects.withIndex()) {
                        val wDp = with(density) { r.width().toDp() }
                        val hDp = with(density) { r.height().toDp() }
                        val bmp = job.thumbnails.getOrNull(idx % maxOf(1, job.thumbnails.size))
                        Box(
                            Modifier
                                .offset { IntOffset(r.left.roundToInt(), r.top.roundToInt()) }
                                .size(wDp, hDp)
                                .clip(RoundedCornerShape(radiusDp))
                                .background(Color.Black),
                        ) {
                            if (bmp != null) {
                                Image(bmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            }
                        }
                    }
                }
            }

            // Status / ready card
            when (phase) {
                is GridJob.Phase.Exporting -> {
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Card).padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(stringResource(R.string.building_collage), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        LinearProgressIndicator(
                            progress = { phase.progress.coerceIn(0.05f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                            color = Accent,
                            trackColor = Edge,
                        )
                    }
                }
                is GridJob.Phase.Ready -> {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Card).border(1.dp, Accent.copy(alpha = 0.5f), RoundedCornerShape(16.dp)).padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            if (job.saved) stringResource(R.string.saved) else stringResource(R.string.collage_ready),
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
                is GridJob.Phase.Failed -> {
                    Text(phase.message, color = Color(0xFFFF7A90), fontSize = 13.sp)
                }
                GridJob.Phase.Idle -> Unit
            }

            // Layout picker (above fold!)
            ControlCard(stringResource(R.string.layout_label)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ChoiceChip(stringResource(R.string.layout_side), settings.layout == GridLayout.SIDE_BY_SIDE, Modifier.weight(1f).testTag("layout-sideBySide")) {
                        job.updateSettings { it.copy(layout = GridLayout.SIDE_BY_SIDE) }
                    }
                    ChoiceChip(stringResource(R.string.layout_top), settings.layout == GridLayout.TOP_BOTTOM, Modifier.weight(1f).testTag("layout-topBottom")) {
                        job.updateSettings { it.copy(layout = GridLayout.TOP_BOTTOM) }
                    }
                    ChoiceChip(stringResource(R.string.layout_quad), settings.layout == GridLayout.QUAD, Modifier.weight(1f).testTag("layout-quad")) {
                        job.updateSettings { it.copy(layout = GridLayout.QUAD) }
                    }
                    ChoiceChip(stringResource(R.string.layout_pip), settings.layout == GridLayout.PIP, Modifier.weight(1f).testTag("layout-pip")) {
                        job.updateSettings { it.copy(layout = GridLayout.PIP) }
                    }
                }
            }

            // Aspect ratio picker (above fold!)
            ControlCard(stringResource(R.string.ratio_label)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (asp in GridAspect.entries) {
                        ChoiceChip(asp.label, settings.aspect == asp, Modifier.weight(1f).testTag("aspect-${asp.key}")) {
                            job.updateSettings { it.copy(aspect = asp) }
                        }
                    }
                }
            }

            // Audio picker
            ControlCard(stringResource(R.string.audio_label)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ChoiceChip(stringResource(R.string.audio_all), settings.audio == GridAudioMix.ALL, Modifier.weight(1f).testTag("audio-all")) {
                        job.updateSettings { it.copy(audio = GridAudioMix.ALL) }
                    }
                    ChoiceChip(stringResource(R.string.audio_first), settings.audio == GridAudioMix.FIRST_ONLY, Modifier.weight(1f).testTag("audio-firstOnly")) {
                        job.updateSettings { it.copy(audio = GridAudioMix.FIRST_ONLY) }
                    }
                    ChoiceChip(stringResource(R.string.audio_second), settings.audio == GridAudioMix.SECOND_ONLY, Modifier.weight(1f).testTag("audio-secondOnly")) {
                        job.updateSettings { it.copy(audio = GridAudioMix.SECOND_ONLY) }
                    }
                    ChoiceChip(stringResource(R.string.mute_label), settings.audio == GridAudioMix.MUTE, Modifier.weight(1f).testTag("audio-mute")) {
                        job.updateSettings { it.copy(audio = GridAudioMix.MUTE) }
                    }
                }
            }

            // Frame style card
            ControlCard(stringResource(R.string.frame_label)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    for (fc in GridFrameColor.entries) {
                        val on = settings.frameColor == fc
                        Box(
                            Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(Color(fc.argb))
                                .border(if (on) 2.5.dp else 1.dp, if (on) Accent else Edge, CircleShape)
                                .clickable { job.updateSettings { it.copy(frameColor = fc) } },
                        )
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.border_label), fontSize = 12.sp, color = Quiet, modifier = Modifier.width(56.dp))
                    Slider(
                        value = settings.spacing,
                        onValueChange = { v -> job.updateSettings { it.copy(spacing = v) } },
                        valueRange = 0f..16f,
                        enabled = !busy,
                        colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent),
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.corners_label), fontSize = 12.sp, color = Quiet, modifier = Modifier.width(56.dp))
                    Slider(
                        value = settings.cornerRadius,
                        onValueChange = { v -> job.updateSettings { it.copy(cornerRadius = v) } },
                        valueRange = 0f..24f,
                        enabled = !busy,
                        colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent),
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
        }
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
            .background(if (selected) Accent else Color(0xFF132C47))
            .border(1.dp, if (selected) Accent else Edge, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = if (selected) OnAccent else Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
