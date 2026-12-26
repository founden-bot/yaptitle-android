package cc.yapcam.yapslide

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun SlidePage(activity: MainActivity, job: SlideJob) {
    val library = Library.of(activity)
    val project = job.project
    val settings = project.settings
    val files = remember(project.photoFileNames) { library.photoFiles(project) }
    var selected by remember { mutableIntStateOf(0) }
    val safeIdx = selected.coerceIn(0, (files.size - 1).coerceAtLeast(0))

    val addPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20)) { uris ->
        if (uris.isNotEmpty()) job.appendPhotos(uris)
    }
    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) job.importAudio(uri, uri.lastPathSegment?.substringAfterLast('/') ?: "Audio")
    }

    val currentBitmap = remember(files, safeIdx) {
        files.getOrNull(safeIdx)?.let { BitmapFactory.decodeFile(it.absolutePath)?.asImageBitmap() }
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
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Chip(settings.aspect.label, active = true) {}
                Chip(SlideModel.formatDuration(project.durationSeconds), active = false) {}
            }
            WideButton(
                text = stringResource(if (job.phase is SlideJob.Phase.Ready) R.string.save else R.string.export_action),
                modifier = Modifier.testTag("export-btn"),
                enabled = job.phase !is SlideJob.Phase.Exporting,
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
                if (currentBitmap != null) {
                    val ratio = settings.aspect.width.toFloat() / settings.aspect.height.toFloat()
                    Image(
                        bitmap = currentBitmap,
                        contentDescription = null,
                        contentScale = if (settings.fit == SlideFit.FILL) ContentScale.Crop else ContentScale.Fit,
                        modifier = Modifier
                            .padding(10.dp)
                            .aspectRatio(ratio)
                            .clip(RoundedCornerShape(14.dp)),
                    )
                }
            }

            // Storyboard strip
            CardBox {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.photo_count, files.size), fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = Quiet)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Chip("+ " + stringResource(R.string.add_label), active = false) {
                            addPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }
                    }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    files.forEachIndexed { idx, file ->
                        val bmp = remember(file.absolutePath) { BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap() }
                        Box(
                            Modifier
                                .size(56.dp, 68.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .border(if (idx == safeIdx) 2.dp else 1.dp, if (idx == safeIdx) Accent else Edge, RoundedCornerShape(12.dp))
                                .clickable { selected = idx },
                        ) {
                            if (bmp != null) {
                                Image(bmp, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            }
                        }
                    }
                }
            }

            // Aspect ratio & motion
            CardBox {
                Text(stringResource(R.string.aspect_label), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Quiet)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SlideAspect.entries.forEach { aspect ->
                        Chip(aspect.label, settings.aspect == aspect, Modifier.weight(1f).testTag("aspect-${aspect.key}")) {
                            job.updateSettings { it.copy(aspect = aspect) }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SlideMotion.entries.forEach { motion ->
                        val label = when (motion) {
                            SlideMotion.ZOOM_IN -> stringResource(R.string.motion_zoom)
                            SlideMotion.PAN -> stringResource(R.string.motion_pan)
                            SlideMotion.STILL -> stringResource(R.string.motion_still)
                        }
                        Chip(label, settings.motion == motion, Modifier.weight(1f).testTag("motion-${motion.key}")) {
                            job.updateSettings { it.copy(motion = motion) }
                        }
                    }
                }
            }

            // Transition & duration
            CardBox {
                Text(stringResource(R.string.transition_label), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Quiet)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SlideTransition.entries.forEach { tr ->
                        val label = when (tr) {
                            SlideTransition.CROSSFADE -> stringResource(R.string.trans_crossfade)
                            SlideTransition.SLIDE -> stringResource(R.string.trans_slide)
                            SlideTransition.FADE -> stringResource(R.string.trans_fade)
                            SlideTransition.CUT -> stringResource(R.string.trans_cut)
                        }
                        Chip(label, settings.transition == tr, Modifier.weight(1f).testTag("transition-${tr.key}")) {
                            job.updateSettings { it.copy(transition = tr) }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(stringResource(R.string.photo_duration), fontSize = 13.sp, color = Quiet)
                    Text(String.format("%.1fs", settings.secondsPerSlide), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Accent)
                }
                Slider(
                    value = settings.secondsPerSlide.toFloat(),
                    onValueChange = { v -> job.updateSettings { it.copy(secondsPerSlide = SlideModel.clampSeconds(v.toDouble())) } },
                    valueRange = 1f..5f,
                    colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent),
                )
            }

            // Music
            CardBox {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.track_label), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Quiet)
                    Text(
                        stringResource(R.string.import_audio),
                        color = Accent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clickable { audioPicker.launch(arrayOf("audio/*")) },
                    )
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BuiltInTrack.entries.forEach { tr ->
                        val label = when (tr) {
                            BuiltInTrack.NONE -> stringResource(R.string.track_none)
                            BuiltInTrack.LOFI -> stringResource(R.string.track_lofi)
                            BuiltInTrack.PULSE -> stringResource(R.string.track_pulse)
                            BuiltInTrack.AMBIENT -> stringResource(R.string.track_ambient)
                            BuiltInTrack.GROOVE -> stringResource(R.string.track_groove)
                        }
                        val active = settings.customAudioFileName == null && settings.builtInTrack == tr
                        Chip(label, active, Modifier.testTag("track-${tr.key}")) {
                            job.updateSettings { it.copy(builtInTrack = tr, customAudioFileName = null, customAudioTitle = null) }
                        }
                    }
                }
            }
        }

        when (val ph = job.phase) {
            is SlideJob.Phase.Exporting -> {
                Column(Modifier.fillMaxWidth().background(Card).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.rendering_video), fontWeight = FontWeight.SemiBold)
                    LinearProgressIndicator(progress = { ph.progress }, Modifier.fillMaxWidth(), color = Accent)
                }
            }
            is SlideJob.Phase.Ready -> {
                Row(
                    Modifier.fillMaxWidth().background(Card).padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.video_ready), fontWeight = FontWeight.Bold)
                        Text(SlideModel.formatDuration(ph.seconds), color = Quiet, fontSize = 13.sp)
                    }
                    WideButton(stringResource(if (job.saved) R.string.saved else R.string.save), filled = false) {
                        activity.exportOrSave(job)
                    }
                    WideButton(stringResource(R.string.share), Modifier.testTag("share-btn")) {
                        activity.share(library.shareIntent(ph.file))
                    }
                }
            }
            is SlideJob.Phase.Failed -> {
                Text(ph.message, color = AccentSoft, modifier = Modifier.padding(16.dp))
            }
            SlideJob.Phase.Idle -> Unit
        }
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
