package cc.yapcam.yapaudio

import android.net.Uri
import android.view.ViewGroup
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ExtractPage(activity: MainActivity, initial: Project, onBack: () -> Unit) {
    val library = Library.of(activity)
    val scope = rememberCoroutineScope()
    var project by remember(initial.id) { mutableStateOf(initial) }
    var format by remember(initial.id) { mutableStateOf(initial.format) }
    var bitrate by remember(initial.id) { mutableIntStateOf(initial.bitrateKbps) }
    var trimStart by remember(initial.id) { mutableStateOf(initial.trimStart) }
    var trimEnd by remember(initial.id) { mutableStateOf(initial.trimEnd.coerceAtLeast(0.5)) }
    var fadeEnabled by remember(initial.id) { mutableStateOf(initial.fadeEnabled) }
    var normalizeEnabled by remember(initial.id) { mutableStateOf(initial.normalizeEnabled) }

    var playing by remember { mutableStateOf(false) }
    var playheadSec by remember { mutableStateOf(initial.trimStart) }
    var extracting by remember { mutableStateOf(false) }
    var extractProgress by remember { mutableFloatStateOf(0f) }
    var result by remember { mutableStateOf<ExtractionResult?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val mediaFile = remember(project.id) { library.mediaFile(project) }
    val player = remember(project.id) {
        ExoPlayer.Builder(activity).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.fromFile(mediaFile)))
            volume = 0f
            prepare()
        }
    }

    DisposableEffect(player) {
        onDispose {
            runCatching { player.release() }
        }
    }

    LaunchedEffect(playing, trimStart, trimEnd) {
        while (playing) {
            val pos = player.currentPosition / 1000.0
            playheadSec = pos
            if (pos >= trimEnd - 0.05) {
                player.seekTo((trimStart * 1000.0).toLong())
                player.pause()
                playing = false
                playheadSec = trimStart
                break
            }
            delay(80)
        }
    }

    val trimDuration = (trimEnd - trimStart).coerceAtLeast(0.0)
    val estBytes = AudioModel.estimateBytes(trimDuration, format, bitrate, project.sampleRate, project.channels)

    fun persistSettings() {
        val updated = project.copy(
            format = format,
            bitrateKbps = bitrate,
            trimStart = trimStart,
            trimEnd = trimEnd,
            fadeEnabled = fadeEnabled,
            normalizeEnabled = normalizeEnabled,
        )
        project = updated
        library.save(updated)
    }

    fun startExtraction() {
        if (!library.mayExport(project)) {
            activity.showPro(MainActivity.Why.LIMIT)
            return
        }
        persistSettings()
        extracting = true
        extractProgress = 0.05f
        scope.launch {
            val outcome = runCatching {
                withContext(Dispatchers.IO) {
                    AudioEngine.extract(
                        context = activity,
                        sourceFile = mediaFile,
                        title = project.title,
                        format = format,
                        bitrateKbps = bitrate,
                        trimStartSec = trimStart,
                        trimEndSec = trimEnd,
                        fadeEnabled = fadeEnabled,
                        normalizeEnabled = normalizeEnabled,
                        onProgress = { p -> extractProgress = p },
                    )
                }
            }
            extracting = false
            outcome.onSuccess { res ->
                library.recordExport(project)
                val updated = project.copy(lastOutputName = res.fileName, lastOutputBytes = res.bytes)
                project = updated
                library.save(updated)
                result = res
            }.onFailure { err ->
                errorMsg = if (err is NoAudioTrackException) activity.getString(R.string.no_sound)
                else activity.getString(R.string.extract_failed)
            }
        }
    }

    Box(Modifier.fillMaxSize().background(SurfaceDark).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Column(Modifier.fillMaxSize()) {
            // Top bar
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RoundIcon(R.drawable.ic_back, stringResource(R.string.back), Modifier.testTag("back")) { onBack() }
                Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                    Text(project.title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${AudioModel.formatPreciseClock(trimDuration)} · ~${AudioModel.formatSize(estBytes)}",
                        fontSize = 12.sp,
                        color = Accent,
                        fontWeight = FontWeight.Medium,
                    )
                }
                RoundIcon(
                    if (playing) R.drawable.ic_pause else R.drawable.ic_play,
                    if (playing) stringResource(R.string.pause) else stringResource(R.string.play),
                    Modifier.testTag("play-toggle"),
                    ground = Card,
                ) {
                    if (playing) {
                        player.pause()
                        playing = false
                    } else {
                        if (player.currentPosition / 1000.0 < trimStart || player.currentPosition / 1000.0 >= trimEnd) {
                            player.seekTo((trimStart * 1000.0).toLong())
                        }
                        player.play()
                        playing = true
                    }
                }
            }

            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Compact video preview
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(172.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color.Black)
                        .border(1.dp, BorderSubtle, RoundedCornerShape(20.dp)),
                ) {
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                useController = false
                                this.player = player
                                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                    Row(
                        Modifier
                            .align(Alignment.BottomStart)
                            .padding(10.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.65f))
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(format.label, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Accent)
                        Text(
                            if (format.lossless) "PCM" else stringResource(R.string.kbps_format, bitrate),
                            fontSize = 12.sp,
                            color = Color.White.copy(alpha = 0.85f),
                        )
                    }
                }

                // Live waveform + trim range card
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(Card)
                        .border(1.dp, BorderSubtle, RoundedCornerShape(20.dp))
                        .padding(16.dp)
                        .testTag("waveform-card"),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.trim_range), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color.White, modifier = Modifier.weight(1f))
                        if (trimStart > 0.05 || trimEnd < project.seconds - 0.05) {
                            Text(
                                stringResource(R.string.reset),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Accent,
                                modifier = Modifier.clickable {
                                    trimStart = 0.0
                                    trimEnd = project.seconds
                                    playheadSec = 0.0
                                    player.seekTo(0L)
                                },
                            )
                        }
                    }

                    WaveformStrip(
                        bars = project.waveform,
                        totalSec = project.seconds,
                        startSec = trimStart,
                        endSec = trimEnd,
                        playheadSec = playheadSec,
                        modifier = Modifier.fillMaxWidth().height(74.dp),
                    )

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("${stringResource(R.string.start_label)}: ${AudioModel.formatPreciseClock(trimStart)}", fontSize = 12.sp, color = Quiet)
                        Text("${stringResource(R.string.duration_label)}: ${AudioModel.formatPreciseClock(trimDuration)}", fontSize = 12.sp, color = Accent, fontWeight = FontWeight.SemiBold)
                        Text("${stringResource(R.string.end_label)}: ${AudioModel.formatPreciseClock(trimEnd)}", fontSize = 12.sp, color = Quiet)
                    }

                    val totalF = project.seconds.toFloat().coerceAtLeast(0.5f)
                    Slider(
                        value = trimStart.toFloat().coerceIn(0f, (totalF - 0.5f).coerceAtLeast(0f)),
                        onValueChange = { v ->
                            val r = AudioModel.clampTrim(v.toDouble(), trimEnd, project.seconds)
                            trimStart = r.startSec
                            trimEnd = r.endSec
                            playheadSec = r.startSec
                            player.seekTo((r.startSec * 1000.0).toLong())
                        },
                        valueRange = 0f..totalF,
                        colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent, inactiveTrackColor = Edge),
                        modifier = Modifier.testTag("trim-start"),
                    )
                    Slider(
                        value = trimEnd.toFloat().coerceIn(0.5f.coerceAtMost(totalF), totalF),
                        onValueChange = { v ->
                            val r = AudioModel.clampTrim(trimStart, v.toDouble(), project.seconds)
                            trimStart = r.startSec
                            trimEnd = r.endSec
                        },
                        valueRange = 0f..totalF,
                        colors = SliderDefaults.colors(thumbColor = AccentLight, activeTrackColor = AccentLight, inactiveTrackColor = Edge),
                        modifier = Modifier.testTag("trim-end"),
                    )
                }

                // Format & bitrate card
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(Card)
                        .border(1.dp, BorderSubtle, RoundedCornerShape(20.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(stringResource(R.string.format_label), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        for (fmt in AudioFormat.entries) {
                            val selected = fmt == format
                            val shape = RoundedCornerShape(14.dp)
                            Box(
                                Modifier
                                    .weight(1f)
                                    .clip(shape)
                                    .background(if (selected) Accent else SurfaceDark)
                                    .border(1.dp, if (selected) Accent else Edge, shape)
                                    .clickable { format = fmt }
                                    .padding(vertical = 12.dp)
                                    .testTag("fmt-${fmt.id}"),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    fmt.label,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (selected) OnAccent else Color.White,
                                )
                            }
                        }
                    }

                    if (!format.lossless) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (kbps in AudioModel.BITRATES) {
                                val selected = kbps == bitrate
                                val shape = RoundedCornerShape(12.dp)
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .clip(shape)
                                        .background(if (selected) Accent.copy(alpha = 0.2f) else SurfaceDark)
                                        .border(1.dp, if (selected) Accent else Edge, shape)
                                        .clickable { bitrate = kbps }
                                        .padding(vertical = 8.dp)
                                        .testTag("kbps-$kbps"),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        "$kbps",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (selected) Accent else Quiet,
                                    )
                                }
                            }
                        }
                    } else {
                        Text(stringResource(R.string.lossless_note), fontSize = 13.sp, color = Quiet)
                    }
                }

                // Audio polish switches
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(Card)
                        .border(1.dp, BorderSubtle, RoundedCornerShape(20.dp))
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.fade_label), fontSize = 15.sp, color = Color.White, modifier = Modifier.weight(1f))
                        Switch(
                            checked = fadeEnabled,
                            onCheckedChange = { fadeEnabled = it },
                            colors = SwitchDefaults.colors(checkedThumbColor = OnAccent, checkedTrackColor = Accent),
                            modifier = Modifier.testTag("toggle-fade"),
                        )
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.normalize_label), fontSize = 15.sp, color = Color.White, modifier = Modifier.weight(1f))
                        Switch(
                            checked = normalizeEnabled,
                            onCheckedChange = { normalizeEnabled = it },
                            colors = SwitchDefaults.colors(checkedThumbColor = OnAccent, checkedTrackColor = Accent),
                            modifier = Modifier.testTag("toggle-normalize"),
                        )
                    }
                }

                Spacer(Modifier.height(4.dp))
            }

            // Bottom extract bar
            Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (extracting) {
                    LinearProgressIndicator(
                        progress = { extractProgress },
                        color = Accent,
                        trackColor = Card,
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                    )
                    Text(stringResource(R.string.extracting), fontSize = 13.sp, color = Quiet)
                }
                WideButton(
                    text = if (extracting) stringResource(R.string.extracting) else stringResource(R.string.extract_action),
                    modifier = Modifier.fillMaxWidth().testTag("extract"),
                    enabled = !extracting,
                ) { startExtraction() }
            }
        }
    }

    result?.let { res ->
        AlertDialog(
            modifier = Tagged,
            onDismissRequest = { result = null },
            title = { Text(stringResource(R.string.audio_ready)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(res.fileName, fontWeight = FontWeight.SemiBold, color = Color.White)
                    Text(
                        "${AudioModel.formatPreciseClock(res.durationSec)} · ${AudioModel.formatSize(res.bytes)}",
                        color = Accent,
                        fontSize = 14.sp,
                    )
                    Text(stringResource(R.string.saved), color = Quiet, fontSize = 13.sp)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { activity.shareFile(res.shareUri, res.mime) },
                    modifier = Modifier.testTag("saved-share"),
                ) { Text(stringResource(R.string.share), color = Accent) }
            },
            dismissButton = {
                TextButton(
                    onClick = { result = null },
                    modifier = Modifier.testTag("saved-done"),
                ) { Text(stringResource(R.string.done)) }
            },
        )
    }

    errorMsg?.let { msg ->
        AlertDialog(
            modifier = Tagged,
            onDismissRequest = { errorMsg = null },
            title = { Text(stringResource(R.string.extract_failed_title)) },
            text = { Text(msg) },
            confirmButton = { TextButton(onClick = { errorMsg = null }) { Text(stringResource(R.string.ok)) } },
        )
    }
}

@Composable
private fun WaveformStrip(
    bars: List<Float>,
    totalSec: Double,
    startSec: Double,
    endSec: Double,
    playheadSec: Double,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier.clip(RoundedCornerShape(12.dp)).background(SurfaceDark).padding(horizontal = 8.dp, vertical = 8.dp)) {
        val count = bars.size.coerceAtLeast(1)
        val total = totalSec.coerceAtLeast(0.01)
        val startFrac = (startSec / total).toFloat().coerceIn(0f, 1f)
        val endFrac = (endSec / total).toFloat().coerceIn(startFrac, 1f)
        val playFrac = (playheadSec / total).toFloat().coerceIn(0f, 1f)

        val step = size.width / count
        val barWidth = (step * 0.58f).coerceAtLeast(2f)
        val centerY = size.height / 2f

        // Selection window tint
        val selX = startFrac * size.width
        val selW = ((endFrac - startFrac) * size.width).coerceAtLeast(2f)
        drawRoundRect(
            color = Accent.copy(alpha = 0.12f),
            topLeft = Offset(selX, 0f),
            size = Size(selW, size.height),
            cornerRadius = CornerRadius(8f, 8f),
        )

        for (i in 0 until count) {
            val frac = (i + 0.5f) / count
            val amp = bars[i].coerceIn(0.08f, 1f)
            val barH = (size.height * 0.86f * amp).coerceAtLeast(4f)
            val x = i * step + (step - barWidth) / 2f
            val inRange = frac in startFrac..endFrac
            drawRoundRect(
                color = if (inRange) Accent else Quiet.copy(alpha = 0.28f),
                topLeft = Offset(x, centerY - barH / 2f),
                size = Size(barWidth, barH),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f),
            )
        }

        // Playhead line
        val px = playFrac * size.width
        drawLine(
            color = Color.White,
            start = Offset(px, 0f),
            end = Offset(px, size.height),
            strokeWidth = 3f,
        )
    }
}
