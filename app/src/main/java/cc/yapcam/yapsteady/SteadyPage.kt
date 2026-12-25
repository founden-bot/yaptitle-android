package cc.yapcam.yapsteady

import android.content.Intent
import androidx.annotation.OptIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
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
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(UnstableApi::class)
@Composable
fun SteadyPage(activity: MainActivity, job: SteadyJob) {
    val phase = job.phase
    val plan = job.plan
    val settings = job.project.settings

    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        Column(Modifier.fillMaxSize()) {
            // Top bar
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                RoundIcon(R.drawable.ic_back, stringResource(R.string.close), Modifier.testTag("back"), enabled = phase !is SteadyJob.Phase.Saving) {
                    activity.go(MainActivity.Page.Home)
                }
                if (phase is SteadyJob.Phase.Ready) {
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
                                .testTag("shake-badge"),
                        ) {
                            Text(
                                stringResource(R.string.shake_badge, plan.shakeReductionPercent),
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
                                .testTag("zoom-badge"),
                        ) {
                            Text(
                                String.format(Locale.US, "%.2f\u00D7", plan.zoom),
                                color = Quiet,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                } else {
                    Spacer(Modifier.weight(1f))
                }
                Box(
                    Modifier
                        .clip(RoundedCornerShape(18.dp))
                        .background(if (phase is SteadyJob.Phase.Ready) Accent else Accent.copy(alpha = 0.4f))
                        .clickable(enabled = phase is SteadyJob.Phase.Ready, role = Role.Button) { activity.save(job) }
                        .testTag("save")
                        .padding(horizontal = 16.dp, vertical = 9.dp),
                ) {
                    Text(stringResource(R.string.save), color = OnAccent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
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

                if (phase is SteadyJob.Phase.Ready && job.splitCompare && !job.compareOriginal) {
                    Box(Modifier.fillMaxSize()) {
                        Box(Modifier.align(Alignment.Center).width(2.dp).fillMaxHeight().background(Accent))
                        Row(
                            Modifier.fillMaxWidth().align(Alignment.TopCenter).padding(horizontal = 14.dp, vertical = 12.dp),
                            Arrangement.SpaceBetween,
                        ) {
                            Box(Modifier.clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = 0.65f)).padding(horizontal = 10.dp, vertical = 4.dp)) {
                                Text(stringResource(R.string.before), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                            Box(Modifier.clip(RoundedCornerShape(12.dp)).background(Accent).padding(horizontal = 10.dp, vertical = 4.dp)) {
                                Text(stringResource(R.string.after), color = OnAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                if (phase is SteadyJob.Phase.Ready) {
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

                        Box(
                            Modifier
                                .clip(RoundedCornerShape(18.dp))
                                .background(if (job.splitCompare) Accent else Color.Black.copy(alpha = 0.62f))
                                .clickable(role = Role.Button) { job.toggleSplitCompare() }
                                .semantics { selected = job.splitCompare }
                                .testTag("split-compare")
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            Text(
                                stringResource(R.string.split),
                                color = if (job.splitCompare) OnAccent else Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }

                        Box(
                            Modifier
                                .clip(RoundedCornerShape(18.dp))
                                .background(if (job.compareOriginal) Accent else Color.Black.copy(alpha = 0.62f))
                                .pointerInput(Unit) {
                                    detectTapGestures(
                                        onPress = {
                                            job.setCompareOriginalHeld(true)
                                            tryAwaitRelease()
                                            job.setCompareOriginalHeld(false)
                                        },
                                    )
                                }
                                .testTag("compare")
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            Text(
                                stringResource(if (job.compareOriginal) R.string.original else R.string.compare),
                                color = if (job.compareOriginal) OnAccent else Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }

                if (phase is SteadyJob.Phase.Analyzing) {
                    Column(
                        Modifier.clip(RoundedCornerShape(22.dp)).background(Card.copy(alpha = 0.94f)).border(1.dp, Edge, RoundedCornerShape(22.dp)).padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(stringResource(R.string.analyzing), fontWeight = FontWeight.SemiBold)
                        LinearProgressIndicator(
                            progress = { phase.done.toFloat().coerceIn(0f, 1f) },
                            modifier = Modifier.width(180.dp),
                            color = Accent,
                            trackColor = Color.White.copy(alpha = 0.14f),
                        )
                        Text("${(phase.done * 100).roundToInt()}%", color = Quiet, fontSize = 13.sp)
                    }
                }

                if (phase is SteadyJob.Phase.Failed) {
                    Column(
                        Modifier.padding(24.dp).clip(RoundedCornerShape(22.dp)).background(Card).border(1.dp, Edge, RoundedCornerShape(22.dp)).padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(phase.reason, textAlign = TextAlign.Center)
                        WideButton(stringResource(R.string.try_again), filled = false) { job.again() }
                    }
                }
            }

            // Motion graph + controls
            if (phase is SteadyJob.Phase.Ready) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.width(92.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(stringResource(R.string.motion_path), fontSize = 11.sp, color = Quiet, fontWeight = FontWeight.SemiBold)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(width = 8.dp, height = 2.dp).background(Color.White.copy(alpha = 0.4f)))
                            Text(stringResource(R.string.before), fontSize = 10.sp, color = Quiet)
                            Box(Modifier.size(width = 8.dp, height = 2.dp).background(Accent))
                            Text(stringResource(R.string.steady), fontSize = 10.sp, color = Color.White)
                        }
                    }
                    MotionGraph(plan.rawWave, plan.smoothWave, Modifier.weight(1f).height(34.dp))
                }

                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                        .background(Card)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    // Presets + Tripod lock
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PresetChip(
                            label = stringResource(R.string.preset_light),
                            active = settings.preset == SmoothPreset.LIGHT && !settings.lockFrame,
                            tag = "preset-light",
                            modifier = Modifier.weight(1f),
                        ) { job.selectPreset(SmoothPreset.LIGHT) }
                        PresetChip(
                            label = stringResource(R.string.preset_balanced),
                            active = settings.preset == SmoothPreset.BALANCED && !settings.lockFrame,
                            tag = "preset-balanced",
                            modifier = Modifier.weight(1f),
                        ) { job.selectPreset(SmoothPreset.BALANCED) }
                        PresetChip(
                            label = stringResource(R.string.preset_cinema),
                            active = settings.preset == SmoothPreset.CINEMA && !settings.lockFrame,
                            tag = "preset-cinema",
                            modifier = Modifier.weight(1f),
                        ) { job.selectPreset(SmoothPreset.CINEMA) }
                        PresetChip(
                            label = stringResource(R.string.tripod),
                            active = settings.lockFrame,
                            tag = "lock-frame",
                            modifier = Modifier.weight(1f),
                        ) { job.toggleLockFrame() }
                    }

                    // Smoothness slider
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(stringResource(R.string.smoothness), fontSize = 12.sp, color = Quiet, modifier = Modifier.width(84.dp))
                        Slider(
                            value = settings.smoothness,
                            onValueChange = { job.updateSmoothness(it) },
                            valueRange = 0.10f..1.0f,
                            modifier = Modifier.weight(1f).testTag("smoothness-slider"),
                            colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent),
                        )
                        Text("${(settings.smoothness * 100).roundToInt()}%", fontSize = 12.sp, color = Quiet, modifier = Modifier.width(40.dp), textAlign = TextAlign.End)
                    }

                    // Max crop slider
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(stringResource(R.string.max_crop), fontSize = 12.sp, color = Quiet, modifier = Modifier.width(84.dp))
                        Slider(
                            value = settings.maxZoom,
                            onValueChange = { job.updateMaxZoom(it) },
                            valueRange = 1.06f..1.35f,
                            modifier = Modifier.weight(1f).testTag("max-crop-slider"),
                            colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent),
                        )
                        Text(String.format(Locale.US, "%.2f\u00D7", settings.maxZoom), fontSize = 12.sp, color = Quiet, modifier = Modifier.width(40.dp), textAlign = TextAlign.End)
                    }
                }
            }
        }

        // Export progress overlay
        if (phase is SteadyJob.Phase.Saving) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.72f)), contentAlignment = Alignment.Center) {
                Column(
                    Modifier.clip(RoundedCornerShape(24.dp)).background(Card).border(1.dp, Edge, RoundedCornerShape(24.dp)).padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Text(stringResource(R.string.saving, "${(phase.done * 100).roundToInt()}%"), fontWeight = FontWeight.SemiBold)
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
                    Text(stringResource(R.string.saved_detail, plan.shakeReductionPercent), color = Quiet)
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
        Text(
            label,
            color = if (active) OnAccent else Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
private fun MotionGraph(raw: FloatArray, smooth: FloatArray, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        if (raw.size < 2 || smooth.size != raw.size) return@Canvas
        val midY = size.height * 0.5f
        val amp = size.height * 0.42f
        val stepX = size.width / (raw.size - 1)
        drawLine(Color.White.copy(alpha = 0.10f), Offset(0f, midY), Offset(size.width, midY), strokeWidth = 2f)

        fun build(vals: FloatArray): Path = Path().apply {
            for (i in vals.indices) {
                val x = i * stepX
                val y = midY - vals[i] * amp
                if (i == 0) moveTo(x, y) else lineTo(x, y)
            }
        }
        drawPath(build(raw), Color.White.copy(alpha = 0.35f), style = Stroke(width = 3f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 4f))))
        drawPath(build(smooth), Accent, style = Stroke(width = 5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}
