package cc.yapcam.yapclear

import android.content.Intent
import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.exoplayer.ExoPlayer
import kotlin.math.roundToInt

/** One video or recording: hear before and after, dial how much noise goes, toggle even voice, and save. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CleanPage(activity: MainActivity, job: SoundJob) {
    val phase = job.phase
    val isSaving = phase is SoundJob.Phase.Saving
    LaunchedEffect(job) { job.open() }

    Column(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(bottom = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Top bar
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (!isSaving) {
                RoundIcon(R.drawable.ic_back, stringResource(R.string.close), Modifier.testTag("back")) { activity.go(MainActivity.Page.Home) }
            } else {
                Box(Modifier.size(48.dp))
            }
            Text(
                job.project.name ?: "",
                Modifier.weight(1f),
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (phase is SoundJob.Phase.Ready) {
                Box(
                    Modifier.clip(CircleShape).background(Accent)
                        .clickable(role = Role.Button) { activity.save(job) }
                        .testTag("save")
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                ) {
                    Text(stringResource(R.string.save), color = OnAccent, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                }
            }
        }

        when (phase) {
            is SoundJob.Phase.Cleaning -> CleaningBody(phase.done, Modifier.weight(1f))
            is SoundJob.Phase.Failed -> FailedBody(phase.reason, { job.again() }, Modifier.weight(1f))
            is SoundJob.Phase.Ready, is SoundJob.Phase.Saving -> {
                Stage(job, isSaving, Modifier.weight(1f).fillMaxWidth().padding(horizontal = 18.dp))
                Column(
                    Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    if (phase is SoundJob.Phase.Saving) SavingBody(phase.done)
                    else Tools(job)
                }
            }
        }
    }

    job.trouble?.let { msg ->
        AlertDialog(
            onDismissRequest = { job.trouble = null },
            modifier = Tagged,
            text = { Text(msg) },
            confirmButton = { TextButton({ job.trouble = null }) { Text(stringResource(R.string.done), color = Accent) } },
        )
    }

    job.saved?.let { saved ->
        ModalBottomSheet(
            onDismissRequest = { job.dismissSaved(); activity.afterSaved(job) },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Card,
        ) {
            SavedSheet(activity, job, saved) {
                job.dismissSaved()
                activity.afterSaved(job)
            }
        }
    }
}

@Composable
private fun CleaningBody(done: Double, modifier: Modifier) {
    Column(
        modifier.fillMaxWidth().padding(24.dp).testTag("working"),
        Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
        Alignment.CenterHorizontally,
    ) {
        ClearShow(Modifier.fillMaxWidth().widthIn(max = 420.dp).height(170.dp))
        if (done > 0.0) {
            LinearProgressIndicator(progress = { done.toFloat() }, Modifier.widthIn(max = 220.dp).fillMaxWidth(), color = Accent, trackColor = Card)
        } else {
            LinearProgressIndicator(Modifier.widthIn(max = 220.dp).fillMaxWidth(), color = Accent, trackColor = Card)
        }
        Text(stringResource(R.string.cleaning), fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
        Text(stringResource(R.string.private_note), color = Quiet, fontSize = 14.sp, textAlign = TextAlign.Center)
    }
}

@Composable
private fun FailedBody(reasonRes: Int, retry: () -> Unit, modifier: Modifier) {
    Column(
        modifier.fillMaxWidth().padding(30.dp).testTag("failed"),
        Arrangement.spacedBy(18.dp, Alignment.CenterVertically),
        Alignment.CenterHorizontally,
    ) {
        Icon(painterResource(R.drawable.ic_wave), null, Modifier.size(44.dp), tint = Quiet)
        Text(stringResource(reasonRes), textAlign = TextAlign.Center)
        WideButton(stringResource(R.string.try_again), Modifier.widthIn(max = 260.dp).fillMaxWidth(), onClick = retry)
    }
}

@Composable
private fun Stage(job: SoundJob, isSaving: Boolean, modifier: Modifier) {
    val place = if (job.project.seconds > 0) (job.time / job.project.seconds).coerceIn(0.0, 1.0) else 0.0
    Box(modifier, contentAlignment = Alignment.Center) {
        if (job.project.isVideo) {
            val ratio = (job.project.width.toFloat() / job.project.height.coerceAtLeast(1).toFloat()).coerceIn(0.3f, 3.0f)
            Box(
                Modifier.aspectRatio(ratio).clip(RoundedCornerShape(18.dp)).background(Color.Black)
                    .clickable(enabled = !isSaving) { job.playOrPause() }
                    .testTag("stage"),
                contentAlignment = Alignment.Center,
            ) {
                job.player?.let { VideoSurface(it, Modifier.fillMaxSize()) }
                if (!job.isPlaying && !isSaving && !MainActivity.holdFrame) {
                    Box(Modifier.size(66.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.45f)), Alignment.Center) {
                        Icon(painterResource(R.drawable.ic_play), null, Modifier.size(30.dp), tint = Color.White)
                    }
                }
            }
        } else {
            val bars = remember(job.levels) { job.levels.bars(37) }
            Box(
                Modifier.fillMaxWidth().height(260.dp).clip(RoundedCornerShape(22.dp)).background(Card)
                    .clickable(enabled = !isSaving) { job.playOrPause() }
                    .testTag("stage"),
                contentAlignment = Alignment.Center,
            ) {
                SoundPicture(bars, before = job.before, played = place, Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 48.dp))
                if (!job.isPlaying && !isSaving && !MainActivity.holdFrame) {
                    Box(Modifier.size(66.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.45f)), Alignment.Center) {
                        Icon(painterResource(R.drawable.ic_play), null, Modifier.size(30.dp), tint = Color.White)
                    }
                }
            }
        }
    }
}

@Composable
private fun VideoSurface(player: ExoPlayer, modifier: Modifier) {
    var viewRef = remember { arrayOfNulls<TextureView>(1) }
    DisposableEffect(player) {
        onDispose { viewRef[0]?.let { player.clearVideoTextureView(it) } }
    }
    AndroidView(
        factory = { ctx -> TextureView(ctx).also { viewRef[0] = it; player.setVideoTextureView(it) } },
        update = { tv -> viewRef[0] = tv; player.setVideoTextureView(tv) },
        modifier = modifier,
    )
}

@Composable
private fun Tools(job: SoundJob) {
    // Before / After capsule toggle
    Row(Modifier.fillMaxWidth().clip(CircleShape).background(Color.White.copy(alpha = 0.09f)).padding(4.dp), Arrangement.spacedBy(4.dp)) {
        CompareSide(stringResource(R.string.before), job.before, "before", accent = false, Modifier.weight(1f)) { job.selectBefore(true) }
        CompareSide(stringResource(R.string.after), !job.before, "after", accent = true, Modifier.weight(1f)) { job.selectBefore(false) }
    }

    // Play/pause + scrubbable waveform + time
    val place = if (job.project.seconds > 0) (job.time / job.project.seconds).coerceIn(0.0, 1.0) else 0.0
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        RoundIcon(
            if (job.isPlaying || MainActivity.holdFrame) R.drawable.ic_pause else R.drawable.ic_play,
            stringResource(if (job.isPlaying) R.string.pause else R.string.play),
            Modifier.testTag("play"),
            size = 42.dp,
        ) { job.playOrPause() }

        BoxWithConstraints(
            Modifier.weight(1f).height(44.dp)
                .pointerInput(job.project.seconds) {
                    detectTapGestures { offset ->
                        val frac = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        job.go(frac * job.project.seconds)
                    }
                }
                .pointerInput(job.project.seconds) {
                    detectHorizontalDragGestures { change, _ ->
                        change.consume()
                        val frac = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        job.go(frac * job.project.seconds)
                    }
                },
        ) {
            val count = (maxWidth.value / 5f).toInt().coerceIn(16, 72)
            val bars = remember(job.levels, count) { job.levels.bars(count) }
            SoundPicture(bars, before = job.before, played = place, Modifier.fillMaxSize())
        }
        Text(clock(job.time), color = Quiet, fontSize = 13.sp)
    }

    if (job.isSilent) {
        Text(
            stringResource(R.string.no_voice, stringResource(R.string.app_name)),
            Modifier.testTag("silent"),
            color = Quiet,
            fontSize = 13.sp,
            lineHeight = 18.sp,
        )
    }

    // Noise removed slider + Even, louder voice toggle
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Card).padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Text(stringResource(R.string.removed), fontSize = 15.sp)
            Slider(
                value = job.project.mix.removed.toFloat(),
                onValueChange = { v ->
                    val stepped = (v * 20f).roundToInt() / 20.0
                    job.setMix(job.project.mix.copy(removed = stepped))
                },
                valueRange = 0f..1f,
                modifier = Modifier.weight(1f).testTag("removed"),
                colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent, inactiveTrackColor = Edge),
            )
            Text("${(job.project.mix.removed * 100).roundToInt()}%", color = Quiet, fontSize = 14.sp)
        }
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text(stringResource(R.string.even), fontSize = 15.sp)
            Switch(
                checked = job.project.mix.even,
                onCheckedChange = { job.setMix(job.project.mix.copy(even = it)) },
                modifier = Modifier.testTag("even"),
                colors = SwitchDefaults.colors(checkedThumbColor = OnAccent, checkedTrackColor = Accent),
            )
        }
    }
}

@Composable
private fun CompareSide(title: String, chosen: Boolean, tag: String, accent: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val bg = when {
        !chosen -> Color.Transparent
        accent -> Accent
        else -> Color.White.copy(alpha = 0.85f)
    }
    Box(
        modifier.height(44.dp).clip(CircleShape).background(bg)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { selected = chosen }
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Text(title, color = if (chosen) OnAccent else Color.White, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun SavingBody(done: Double) {
    Column(
        Modifier.fillMaxWidth().height(200.dp).testTag("saving"),
        Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
        Alignment.CenterHorizontally,
    ) {
        LinearProgressIndicator(progress = { done.toFloat() }, Modifier.widthIn(max = 260.dp).fillMaxWidth(), color = Accent, trackColor = Card)
        Text(stringResource(R.string.saving, "${(done * 100).roundToInt()}%"), color = Quiet, fontSize = 14.sp)
    }
}

@Composable
private fun SavedSheet(activity: MainActivity, job: SoundJob, saved: SoundJob.Saved, dismiss: () -> Unit) {
    val library = Library.of(activity)
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp).padding(bottom = 24.dp).then(Tagged),
        Arrangement.spacedBy(14.dp),
        Alignment.CenterHorizontally,
    ) {
        Icon(painterResource(R.drawable.ic_check), null, Modifier.size(48.dp), tint = Accent)
        Text(stringResource(R.string.saved), Modifier.testTag("saved"), fontSize = 22.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text(stringResource(R.string.saved_where, saved.folderLabel), color = Quiet, fontSize = 14.sp, textAlign = TextAlign.Center)
        if (library.weekUsed && !job.project.sample) {
            Text(stringResource(R.string.that_was, stringResource(R.string.pro_name)), color = Quiet, fontSize = 14.sp, textAlign = TextAlign.Center)
        }
        WideButton(stringResource(R.string.share), Modifier.fillMaxWidth().testTag("share"), icon = R.drawable.ic_share) {
            val mime = if (job.project.isVideo) "video/mp4" else "audio/mp4"
            activity.share(Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, saved.shareUri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
            saved.soundUri?.let { audioUri ->
                TextButton(
                    onClick = {
                        activity.share(Intent(Intent.ACTION_SEND).setType("audio/mp4").putExtra(Intent.EXTRA_STREAM, audioUri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                    },
                    Modifier.testTag("sound-file"),
                ) { Text(stringResource(R.string.sound_file), color = Accent, fontWeight = FontWeight.SemiBold) }
            }
            TextButton(onClick = dismiss, Modifier.testTag("saved-done")) {
                Text(stringResource(R.string.done), color = Color.White, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
