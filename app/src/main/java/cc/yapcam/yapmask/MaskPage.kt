package cc.yapcam.yapmask

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlin.math.roundToInt

@OptIn(UnstableApi::class)
@Composable
fun MaskPage(activity: MainActivity, job: MaskJob) {
    val phase = job.phase
    val pickBackdrop = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) job.setBackgroundPhoto(uri)
    }

    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        // Top bar
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            RoundIcon(R.drawable.ic_back, stringResource(R.string.close), Modifier.testTag("back"), enabled = phase !is MaskJob.Phase.Saving) {
                activity.go(MainActivity.Page.Home)
            }
            if (phase is MaskJob.Phase.Ready) {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(if (job.before) Accent else Card)
                        .border(1.dp, Edge, RoundedCornerShape(20.dp))
                        .clickable { job.toggleCompare() }
                        .testTag("compare")
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(painterResource(R.drawable.ic_eye), null, Modifier.size(16.dp), tint = if (job.before) OnAccent else Color.White)
                    Text(
                        stringResource(if (job.before) R.string.original else R.string.compare),
                        color = if (job.before) OnAccent else Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Box(
                    Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(Accent)
                        .clickable { activity.save(job) }
                        .testTag("save")
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                ) {
                    Text(stringResource(R.string.save), color = OnAccent, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                }
            }
        }

        // Stage
        Box(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            when (phase) {
                is MaskJob.Phase.Scanning -> {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        CircularProgressIndicator(color = Accent)
                        Text(stringResource(R.string.scanning), fontWeight = FontWeight.SemiBold)
                        LinearProgressIndicator(
                            progress = { phase.done.toFloat().coerceIn(0f, 1f) },
                            modifier = Modifier.widthIn(max = 220.dp).fillMaxWidth(),
                            color = Accent,
                            trackColor = Card,
                        )
                    }
                }
                is MaskJob.Phase.Failed -> {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(24.dp)) {
                        Text(phase.reason, color = Quiet, textAlign = TextAlign.Center)
                        WideButton(stringResource(R.string.try_again)) { job.again() }
                    }
                }
                is MaskJob.Phase.Ready, is MaskJob.Phase.Saving -> {
                    if (job.project.isVideo) {
                        job.player?.let { exo ->
                            AndroidView(
                                factory = { ctx ->
                                    PlayerView(ctx).apply {
                                        useController = false
                                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                                        player = exo
                                    }
                                },
                                update = { it.player = exo },
                                modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(20.dp)).clickable { job.playOrPause() },
                            )
                        }
                        if (phase is MaskJob.Phase.Ready) {
                            RoundIcon(
                                icon = if (job.playing) R.drawable.ic_pause else R.drawable.ic_play,
                                label = stringResource(if (job.playing) R.string.pause else R.string.play),
                                modifier = Modifier.align(Alignment.BottomStart).padding(12.dp).testTag("play-pause"),
                                size = 44.dp,
                                ground = Color.Black.copy(alpha = 0.55f),
                            ) { job.playOrPause() }
                        }
                    } else {
                        job.photoPreview?.let { bmp ->
                            Image(
                                bmp.asImageBitmap(),
                                null,
                                Modifier.fillMaxSize().clip(RoundedCornerShape(20.dp)),
                                contentScale = ContentScale.Fit,
                            )
                        }
                    }
                    if (phase is MaskJob.Phase.Saving) {
                        Box(Modifier.fillMaxSize().clip(RoundedCornerShape(20.dp)).background(Color.Black.copy(alpha = 0.65f)), contentAlignment = Alignment.Center) {
                            Column(
                                Modifier.clip(RoundedCornerShape(22.dp)).background(Card).padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Text(stringResource(R.string.saving, "${(phase.done * 100).roundToInt()}%"), fontWeight = FontWeight.SemiBold)
                                LinearProgressIndicator(
                                    progress = { phase.done.toFloat().coerceIn(0f, 1f) },
                                    modifier = Modifier.widthIn(max = 200.dp).fillMaxWidth(),
                                    color = Accent,
                                    trackColor = Ground,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Studio control sheet
        if (phase is MaskJob.Phase.Ready) {
            val s = job.project.settings
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp))
                    .background(Card)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // 4 background modes
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (mode in BackgroundMode.entries) {
                        val active = s.mode == mode
                        val label = when (mode) {
                            BackgroundMode.BLUR -> R.string.mode_blur
                            BackgroundMode.COLOR -> R.string.mode_color
                            BackgroundMode.PHOTO -> R.string.mode_photo
                            BackgroundMode.TRANSPARENT -> R.string.mode_cutout
                        }
                        Box(
                            Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (active) Accent else Color.White.copy(alpha = 0.08f))
                                .clickable { job.updateMode(mode) }
                                .testTag("mode-${mode.wire}")
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                stringResource(label),
                                color = if (active) OnAccent else Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                            )
                        }
                    }
                }

                // Mode-specific controls
                when (s.mode) {
                    BackgroundMode.BLUR -> {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(stringResource(R.string.blur_strength), color = Quiet, fontSize = 13.sp, modifier = Modifier.widthIn(min = 84.dp))
                            Slider(
                                value = s.blurStrength,
                                onValueChange = { job.updateBlurStrength(it) },
                                valueRange = 0.05f..1.0f,
                                modifier = Modifier.weight(1f),
                                colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent),
                            )
                            Text("${(s.blurStrength * 100).roundToInt()}%", color = Quiet, fontSize = 12.sp)
                        }
                    }
                    BackgroundMode.COLOR -> {
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            for (preset in StudioBackdrop.entries) {
                                val selected = s.backdrop == preset
                                val swatchMod = if (preset.secondaryArgb != null) {
                                    Modifier.background(Brush.linearGradient(listOf(Color(preset.primaryArgb), Color(preset.secondaryArgb))))
                                } else {
                                    Modifier.background(Color(preset.primaryArgb))
                                }
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                    modifier = Modifier
                                        .clickable { job.updateBackdrop(preset) }
                                        .testTag("backdrop-${preset.wire}"),
                                ) {
                                    Box(
                                        Modifier
                                            .size(36.dp)
                                            .clip(CircleShape)
                                            .then(swatchMod)
                                            .border(if (selected) 2.5.dp else 1.dp, if (selected) Accent else Edge, CircleShape),
                                    )
                                    Text(
                                        stringResource(backdropLabel(preset)),
                                        fontSize = 11.sp,
                                        color = if (selected) Color.White else Quiet,
                                    )
                                }
                            }
                        }
                    }
                    BackgroundMode.PHOTO -> {
                        WideButton(
                            stringResource(if (s.photoFile == null) R.string.pick_bg_photo else R.string.change_bg_photo),
                            Modifier.fillMaxWidth().testTag("pick-bg-photo"),
                            filled = false,
                            icon = R.drawable.ic_photo,
                        ) {
                            pickBackdrop.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }
                    }
                    BackgroundMode.TRANSPARENT -> {
                        Text(
                            stringResource(if (job.project.isVideo) R.string.cutout_video_note else R.string.cutout_photo_note),
                            color = Quiet,
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                        )
                    }
                }

                // Edge softness slider
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.edge_softness), color = Quiet, fontSize = 13.sp, modifier = Modifier.widthIn(min = 84.dp))
                    Slider(
                        value = s.edgeSoftness,
                        onValueChange = { job.updateEdgeSoftness(it) },
                        valueRange = 0.0f..1.0f,
                        modifier = Modifier.weight(1f),
                        colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent),
                    )
                    Text("${(s.edgeSoftness * 100).roundToInt()}%", color = Quiet, fontSize = 12.sp)
                }
            }
        }
    }

    job.saved?.let { out ->
        AlertDialog(
            modifier = Tagged,
            onDismissRequest = { job.saved = null; activity.afterSaved(job) },
            containerColor = Card,
            title = { Text(stringResource(R.string.saved), Modifier.testTag("saved")) },
            text = {
                Text(
                    stringResource(
                        if (!Library.of(activity).pro && !job.project.sample) R.string.saved_free else R.string.done_on_device,
                        stringResource(R.string.pro_name),
                    ),
                    color = Quiet,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = { job.saved = null; activity.afterSaved(job) },
                    modifier = Modifier.testTag("saved-done"),
                ) { Text(stringResource(R.string.done), color = Accent) }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        activity.share(Intent(Intent.ACTION_SEND).setType(out.mime).putExtra(Intent.EXTRA_STREAM, out.uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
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

private fun backdropLabel(preset: StudioBackdrop): Int = when (preset) {
    StudioBackdrop.STUDIO_WHITE -> R.string.bg_white
    StudioBackdrop.MATTE_DARK -> R.string.bg_dark
    StudioBackdrop.WARM_SAND -> R.string.bg_sand
    StudioBackdrop.STUDIO_NAVY -> R.string.bg_navy
    StudioBackdrop.CHROMA_GREEN -> R.string.bg_green
    StudioBackdrop.EMERALD_STUDIO -> R.string.bg_emerald
    StudioBackdrop.DUSK_STUDIO -> R.string.bg_dusk
}
