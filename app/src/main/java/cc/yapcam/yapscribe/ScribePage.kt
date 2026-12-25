package cc.yapcam.yapscribe

import android.net.Uri
import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay

@Composable
fun ScribePage(activity: MainActivity, initial: Project, onBack: () -> Unit) {
    val job = remember(initial.id) { ScribeJob(activity, initial) }
    val speech = remember { Speech.of(activity) }

    var playing by remember { mutableStateOf(false) }
    var time by remember { mutableDoubleStateOf(0.0) }
    var showSearch by remember { mutableStateOf(false) }
    var showExport by remember { mutableStateOf(false) }
    var showLanguages by remember { mutableStateOf(false) }
    var editingSegment by remember { mutableStateOf<TranscriptSegment?>(null) }
    var editDraft by remember { mutableStateOf("") }
    var savedUri by remember { mutableStateOf<Pair<Uri, ExportFormat>?>(null) }

    val player = remember(initial.id) {
        ExoPlayer.Builder(activity).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.fromFile(job.mediaFile)))
            volume = 0f // Keep muted by default during tests; user can listen with system volume on device
            prepare()
        }
    }

    DisposableEffect(initial.id) {
        job.startIfNeeded()
        onDispose {
            job.close()
            player.release()
        }
    }

    LaunchedEffect(player) {
        while (true) {
            playing = player.isPlaying
            time = player.currentPosition / 1000.0
            delay(150)
        }
    }

    val activeId = ScribeModel.activeSegmentId(time, job.project.segments)
    val matchingIds = remember(job.searchQuery, job.project.segments) {
        ScribeModel.matchingIds(job.searchQuery, job.project.segments).toSet()
    }

    Box(Modifier.fillMaxSize().background(SurfaceDark).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Column(Modifier.fillMaxSize()) {
            // Top bar
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    Modifier.size(40.dp).clip(CircleShape).background(Card).clickable { onBack() }.testTag("back"),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(painterResource(R.drawable.ic_back), stringResource(R.string.close), Modifier.size(20.dp), tint = Color.White)
                }

                Box(
                    Modifier
                        .clip(CircleShape)
                        .background(Card)
                        .border(1.dp, BorderSubtle, CircleShape)
                        .clickable { showLanguages = true }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .testTag("language-button"),
                ) {
                    Text(job.languageName, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }

                Spacer(Modifier.weight(1f))

                if (job.phase == ScribeJob.Phase.Ready) {
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .background(Card)
                            .border(1.dp, BorderSubtle, CircleShape)
                            .clickable {
                                if (!job.copyTranscript()) activity.showPro(MainActivity.Why.LIMIT)
                            }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                            .testTag("copy"),
                    ) {
                        Text(stringResource(R.string.copy_short), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                    }

                    Box(
                        Modifier
                            .clip(CircleShape)
                            .background(Accent)
                            .clickable {
                                if (job.mayExport()) showExport = true else activity.showPro(MainActivity.Why.LIMIT)
                            }
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                            .testTag("export"),
                    ) {
                        Text(stringResource(R.string.export), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.Black)
                    }
                }
            }

            // Player card
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Card)
                    .border(1.dp, BorderSubtle, RoundedCornerShape(18.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!job.project.isAudioOnly) {
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                this.player = player
                                useController = false
                                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                            }
                        },
                        modifier = Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(12.dp)).background(Color.Black),
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(Accent)
                            .clickable {
                                if (player.isPlaying) player.pause()
                                else {
                                    if (player.playbackState == androidx.media3.common.Player.STATE_ENDED) player.seekTo(0)
                                    player.play()
                                }
                            }
                            .testTag("play"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painterResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play),
                            null,
                            Modifier.size(16.dp),
                            tint = Color.Black,
                        )
                    }
                    Text(ScribeModel.formatClock(time), fontSize = 12.sp, color = Color.White)
                    Slider(
                        value = time.toFloat().coerceIn(0f, maxOf(0.1f, job.project.seconds.toFloat())),
                        onValueChange = { player.seekTo((it * 1000f).toLong()) },
                        valueRange = 0f..maxOf(0.1f, job.project.seconds.toFloat()),
                        modifier = Modifier.weight(1f),
                        colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent),
                    )
                    Text(ScribeModel.formatClock(job.project.seconds), fontSize = 12.sp, color = Quiet)
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.1f))
                            .clickable {
                                val next = job.cycleSpeed()
                                player.playbackParameters = PlaybackParameters(next)
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                            .testTag("speed"),
                    ) {
                        Text(if (job.speed == 1.0f) "1x" else if (job.speed == 1.5f) "1.5x" else "2x", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    }
                }
            }

            when (val phase = job.phase) {
                is ScribeJob.Phase.Downloading -> {
                    Column(Modifier.weight(1f).fillMaxWidth().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        LinearProgressIndicator(progress = { phase.percent / 100f }, color = Accent, modifier = Modifier.fillMaxWidth(0.75f))
                        Spacer(Modifier.height(14.dp))
                        Text(stringResource(R.string.downloading_model), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                        Spacer(Modifier.height(6.dp))
                        Text("${phase.percent}%", fontSize = 14.sp, color = Accent)
                    }
                }
                is ScribeJob.Phase.Transcribing -> {
                    Column(Modifier.weight(1f).fillMaxWidth().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        if (phase.progress > 0.01) LinearProgressIndicator(progress = { phase.progress.toFloat().coerceIn(0f, 1f) }, color = Accent, modifier = Modifier.fillMaxWidth(0.75f))
                        else CircularProgressIndicator(color = Accent)
                        Spacer(Modifier.height(14.dp))
                        Text(stringResource(R.string.transcribing_title), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                        if (phase.preview.isNotBlank()) {
                            Spacer(Modifier.height(10.dp))
                            Text(phase.preview, fontSize = 13.sp, color = Quiet, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                is ScribeJob.Phase.Failed -> {
                    Column(Modifier.weight(1f).fillMaxWidth().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Text(phase.message, fontSize = 15.sp, color = Color.White)
                        Spacer(Modifier.height(14.dp))
                        WideButton(stringResource(R.string.try_again)) { showLanguages = true }
                    }
                }
                ScribeJob.Phase.Ready -> {
                    // Toolbar
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            stringResource(R.string.words_count, job.project.wordCount),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Accent,
                            modifier = Modifier.clip(CircleShape).background(Accent.copy(alpha = 0.14f)).padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                        Spacer(Modifier.weight(1f))
                        Box(
                            Modifier
                                .clip(CircleShape)
                                .background(if (!job.showTimestamps) Accent.copy(alpha = 0.2f) else Card)
                                .clickable { job.showTimestamps = !job.showTimestamps }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                .testTag("mode-toggle"),
                        ) {
                            Text(stringResource(if (job.showTimestamps) R.string.timestamps_label else R.string.clean_text_label), fontSize = 12.sp, color = Color.White)
                        }
                        Box(
                            Modifier
                                .clip(CircleShape)
                                .background(if (showSearch) Accent else Card)
                                .clickable {
                                    showSearch = !showSearch
                                    if (!showSearch) job.searchQuery = ""
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                .testTag("search-toggle"),
                        ) {
                            Text(stringResource(R.string.search_short), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (showSearch) Color.Black else Color.White)
                        }
                    }

                    if (showSearch) {
                        OutlinedTextField(
                            value = job.searchQuery,
                            onValueChange = { job.searchQuery = it },
                            placeholder = { Text(stringResource(R.string.search_hint)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).testTag("search-input"),
                        )
                    }

                    LazyColumn(
                        Modifier.weight(1f).padding(horizontal = 16.dp).testTag("transcript-list"),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(job.project.segments, key = { it.id }) { seg ->
                            val active = seg.id == activeId
                            val matched = seg.id in matchingIds
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(if (matched) Accent.copy(alpha = 0.2f) else if (active) Accent.copy(alpha = 0.1f) else Card)
                                    .border(1.dp, if (matched || active) Accent.copy(alpha = 0.7f) else BorderSubtle, RoundedCornerShape(16.dp))
                                    .clickable { player.seekTo((seg.start * 1000.0).toLong()) }
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (job.showTimestamps) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            ScribeModel.formatClock(seg.start),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (active) Color.Black else Accent,
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .background(if (active) Accent else Accent.copy(alpha = 0.16f))
                                                .padding(horizontal = 8.dp, vertical = 2.dp),
                                        )
                                        Spacer(Modifier.weight(1f))
                                        Text(
                                            stringResource(R.string.edit_short),
                                            fontSize = 12.sp,
                                            color = Quiet,
                                            modifier = Modifier.clickable { editDraft = seg.text; editingSegment = seg }.padding(4.dp),
                                        )
                                    }
                                }
                                Text(seg.text, fontSize = 15.sp, lineHeight = 22.sp, color = Color.White)
                            }
                        }
                    }
                }
            }
        }

        job.banner?.let { msg ->
            Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp)) {
                Text(
                    msg,
                    color = Color.Black,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(CircleShape).background(Accent).padding(horizontal = 16.dp, vertical = 10.dp),
                )
            }
        }
    }

    if (showExport) {
        AlertDialog(
            onDismissRequest = { showExport = false },
            modifier = Tagged,
            title = { Text(stringResource(R.string.export_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        ExportFormat.PLAIN_TEXT to R.string.fmt_plain,
                        ExportFormat.TIMESTAMPED_TEXT to R.string.fmt_timestamped,
                        ExportFormat.MARKDOWN to R.string.fmt_markdown,
                        ExportFormat.SRT to R.string.fmt_srt,
                        ExportFormat.VTT to R.string.fmt_vtt,
                    ).forEach { (fmt, labelId) ->
                        WideButton(stringResource(labelId), Modifier.fillMaxWidth().testTag("export-${fmt.name.lowercase()}"), filled = fmt == ExportFormat.PLAIN_TEXT) {
                            showExport = false
                            job.saveExport(fmt).onSuccess { uri -> savedUri = uri to fmt }
                                .onFailure { if (it.message == "limit") activity.showPro(MainActivity.Why.LIMIT) }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showExport = false }) { Text(stringResource(R.string.done)) } },
        )
    }

    savedUri?.let { (uri, fmt) ->
        AlertDialog(
            onDismissRequest = { savedUri = null },
            modifier = Tagged,
            title = { Text(stringResource(R.string.saved_title)) },
            text = { Text(job.exportedPath ?: "") },
            confirmButton = {
                TextButton(onClick = { savedUri = null }, modifier = Modifier.testTag("saved-done")) {
                    Text(stringResource(R.string.done))
                }
            },
            dismissButton = {
                TextButton(onClick = { activity.shareFile(uri, fmt.mime); savedUri = null }, modifier = Modifier.testTag("saved")) {
                    Text(stringResource(R.string.share))
                }
            },
        )
    }

    if (showLanguages) {
        AlertDialog(
            onDismissRequest = { showLanguages = false },
            modifier = Tagged,
            title = { Text(stringResource(R.string.spoken_language)) },
            text = {
                LazyColumn(Modifier.height(300.dp)) {
                    items(speech.languages) { code ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showLanguages = false
                                    if (code != job.project.language) job.retranscribe(code)
                                }
                                .padding(vertical = 10.dp, horizontal = 6.dp)
                                .testTag("language-$code"),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(Speech.nameOf(code), color = Color.White, modifier = Modifier.weight(1f))
                            if (code == job.project.language) Text("✓", color = Accent, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showLanguages = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    editingSegment?.let { seg ->
        AlertDialog(
            onDismissRequest = { editingSegment = null },
            title = { Text(stringResource(R.string.edit_title)) },
            text = {
                OutlinedTextField(value = editDraft, onValueChange = { editDraft = it }, modifier = Modifier.fillMaxWidth())
            },
            confirmButton = {
                TextButton(onClick = { job.updateSegment(seg.id, editDraft); editingSegment = null }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = { TextButton(onClick = { editingSegment = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
