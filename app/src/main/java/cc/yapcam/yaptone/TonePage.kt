package cc.yapcam.yaptone

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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

@Composable
fun TonePage(activity: MainActivity, job: ToneJob) {
    val library = Library.of(activity)
    val project = job.project
    val settings = project.settings
    val rawBitmap = remember(project.id) {
        library.frameFile(project).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.absolutePath) }
    }
    val gradedBitmap = remember(rawBitmap, settings) {
        rawBitmap?.let { ToneEngine.applyPreview(it, settings).asImageBitmap() }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Ground)
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            RoundIcon(R.drawable.ic_back, stringResource(R.string.back)) { activity.go(MainActivity.Page.Home) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip(lookLabel(settings.look), active = true) {}
                Chip(ToneModel.formatDuration(project.durationSeconds), active = false) {}
            }
            WideButton(
                text = stringResource(if (job.phase is ToneJob.Phase.Ready) R.string.save else R.string.export_action),
                modifier = Modifier.testTag("export-btn"),
                enabled = job.phase !is ToneJob.Phase.Exporting,
            ) { activity.exportOrSave(job) }
        }

        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(210.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color.Black.copy(alpha = 0.45f)),
                contentAlignment = Alignment.Center,
            ) {
                if (gradedBitmap != null) {
                    Image(
                        bitmap = gradedBitmap,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().padding(8.dp).clip(RoundedCornerShape(14.dp)),
                    )
                }
            }

            CardBox {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.looks_label), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Quiet)
                    Text(
                        stringResource(R.string.reset_label),
                        color = Accent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clickable { job.updateSettings { ColorLook.ORIGINAL.preset() } },
                    )
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ColorLook.entries.forEach { look ->
                        Chip(lookLabel(look), settings.look == look, Modifier.testTag("look-${look.key}")) {
                            job.updateSettings { look.preset() }
                        }
                    }
                }
            }

            CardBox {
                Text(stringResource(R.string.adjustments_label), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Quiet)
                ToneSlider(stringResource(R.string.exposure_label), ToneModel.formatExposure(settings.exposure), settings.exposure.toFloat(), -1.5f..1.5f) { v ->
                    job.updateSettings { it.copy(exposure = ToneModel.clampExposure(v.toDouble())) }
                }
                ToneSlider(stringResource(R.string.contrast_label), ToneModel.formatPercent(settings.contrast), settings.contrast.toFloat(), 0.6f..1.5f) { v ->
                    job.updateSettings { it.copy(contrast = ToneModel.clampContrast(v.toDouble())) }
                }
                ToneSlider(stringResource(R.string.saturation_label), ToneModel.formatPercent(settings.saturation), settings.saturation.toFloat(), 0f..1.8f) { v ->
                    job.updateSettings { it.copy(saturation = ToneModel.clampSaturation(v.toDouble())) }
                }
                ToneSlider(stringResource(R.string.warmth_label), String.format("%+.0f", settings.warmth * 100), settings.warmth.toFloat(), -1f..1f) { v ->
                    job.updateSettings { it.copy(warmth = ToneModel.clampWarmth(v.toDouble())) }
                }
                ToneSlider(stringResource(R.string.vignette_label), "${(settings.vignette * 100).toInt()}%", settings.vignette.toFloat(), 0f..1f) { v ->
                    job.updateSettings { it.copy(vignette = ToneModel.clampVignette(v.toDouble())) }
                }
            }
        }

        when (val ph = job.phase) {
            is ToneJob.Phase.Exporting -> {
                Column(Modifier.fillMaxWidth().background(Card).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.grading_video), fontWeight = FontWeight.SemiBold)
                    LinearProgressIndicator(progress = { ph.progress }, Modifier.fillMaxWidth(), color = Accent)
                }
            }
            is ToneJob.Phase.Ready -> {
                Row(
                    Modifier.fillMaxWidth().background(Card).padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.video_ready), fontWeight = FontWeight.Bold)
                        Text(ToneModel.formatDuration(ph.seconds), color = Quiet, fontSize = 13.sp)
                    }
                    WideButton(stringResource(if (job.saved) R.string.saved else R.string.save), filled = false) {
                        activity.exportOrSave(job)
                    }
                    WideButton(stringResource(R.string.share), Modifier.testTag("share-btn")) {
                        activity.share(library.shareIntent(ph.file))
                    }
                }
            }
            is ToneJob.Phase.Failed -> {
                Text(ph.message, color = AccentSoft, modifier = Modifier.padding(16.dp))
            }
            ToneJob.Phase.Idle -> Unit
        }
    }
}

@Composable
private fun lookLabel(look: ColorLook): String = when (look) {
    ColorLook.ORIGINAL -> stringResource(R.string.look_original)
    ColorLook.BRIGHTEN -> stringResource(R.string.look_brighten)
    ColorLook.CINEMA -> stringResource(R.string.look_cinema)
    ColorLook.GOLDEN -> stringResource(R.string.look_golden)
    ColorLook.TEAL -> stringResource(R.string.look_teal)
    ColorLook.VIVID -> stringResource(R.string.look_vivid)
    ColorLook.MOODY -> stringResource(R.string.look_moody)
    ColorLook.NOIR -> stringResource(R.string.look_noir)
}

@Composable
private fun ToneSlider(title: String, valueText: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(title, fontSize = 13.sp, color = Quiet)
            Text(valueText, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Accent)
        }
        Slider(value = value, onValueChange = onChange, valueRange = range, colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent))
    }
}

@Composable
private fun CardBox(content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Card)
            .border(1.dp, Edge, RoundedCornerShape(18.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) { content() }
}

@Composable
private fun Chip(text: String, active: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(if (active) Accent else Color.White.copy(alpha = 0.08f))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (active) OnAccent else Color.White, fontSize = 12.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium)
    }
}
