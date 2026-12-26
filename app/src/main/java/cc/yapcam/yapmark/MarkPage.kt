package cc.yapcam.yapmark

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.ui.PlayerView

@Composable
fun MarkPage(activity: MainActivity, job: MarkJob) {
    val p = job.project
    val settings = p.settings
    val phase = job.phase
    val aspect = (p.width.toFloat() / maxOf(1, p.height)).coerceIn(0.45f, 2.2f)

    val pickLogo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            runCatching {
                activity.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
            }.getOrNull()?.let { job.setLogo(it) }
        }
    }

    val overlayBmp = remember(p.id, settings, job.previewVersion) {
        val maxSide = 480f
        val factor = minOf(maxSide / maxOf(1, p.width), maxSide / maxOf(1, p.height), 1f)
        job.renderOverlayBitmap(maxOf(2, (p.width * factor).toInt()), maxOf(2, (p.height * factor).toInt())).asImageBitmap()
    }

    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                RoundIcon(R.drawable.ic_back, stringResource(R.string.back), Modifier.testTag("back-btn")) {
                    if (phase !is MarkJob.Phase.Rendering) activity.go(MainActivity.Page.Home)
                }
                Text(
                    "${MarkModel.opacityPercent(settings.opacity)}%",
                    Modifier.clip(RoundedCornerShape(12.dp)).background(Card).padding(horizontal = 10.dp, vertical = 5.dp),
                    color = Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.weight(1f))
                WideButton(
                    text = when {
                        phase is MarkJob.Phase.Ready && job.saved -> stringResource(R.string.saved)
                        phase is MarkJob.Phase.Ready -> stringResource(R.string.save)
                        else -> stringResource(R.string.apply_mark)
                    },
                    modifier = Modifier.testTag(if (phase is MarkJob.Phase.Ready) "save-btn" else "apply-btn"),
                    enabled = phase !is MarkJob.Phase.Rendering,
                ) { activity.applyOrSave(job) }
            }

            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    Modifier.fillMaxWidth().height(210.dp).clip(RoundedCornerShape(18.dp)).background(Color.Black)
                        .border(1.5.dp, if (phase is MarkJob.Phase.Ready) Accent else Edge, RoundedCornerShape(18.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.aspectRatio(aspect, matchHeightConstraintsFirst = true)) {
                        AndroidView(
                            factory = { ctx ->
                                PlayerView(ctx).apply {
                                    useController = false
                                    player = job.player
                                }
                            },
                            update = { it.player = job.player },
                            modifier = Modifier.fillMaxSize(),
                        )
                        if (!job.showOriginal) {
                            Image(overlayBmp, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                        }
                    }
                    Row(
                        Modifier.align(Alignment.BottomStart).padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RoundIcon(
                            if (job.playing) R.drawable.ic_pause else R.drawable.ic_play,
                            stringResource(if (job.playing) R.string.pause else R.string.play),
                            tint = Accent,
                        ) { job.togglePlay() }
                    }
                    if (phase is MarkJob.Phase.Ready) {
                        Row(
                            Modifier.align(Alignment.TopStart).padding(10.dp).clip(RoundedCornerShape(14.dp)).background(Color.Black.copy(alpha = 0.65f)).padding(3.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Pill(stringResource(R.string.watermarked_label), !job.showOriginal) { job.compareOriginal(false) }
                            Pill(stringResource(R.string.original_label), job.showOriginal) { job.compareOriginal(true) }
                        }
                    }
                }

                // Content card: Text vs Logo
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Card).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.watermark_label), fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Pill(stringResource(R.string.text_kind), settings.kind == MarkKind.TEXT, Modifier.testTag("kind-text")) {
                                job.updateSettings { it.copy(kind = MarkKind.TEXT) }
                            }
                            Pill(stringResource(R.string.logo_kind), settings.kind == MarkKind.LOGO, Modifier.testTag("kind-logo")) {
                                job.updateSettings { it.copy(kind = MarkKind.LOGO) }
                            }
                        }
                    }
                    if (settings.kind == MarkKind.TEXT) {
                        OutlinedTextField(
                            value = settings.text,
                            onValueChange = { v -> job.updateSettings { it.copy(text = v.take(48)) } },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("mark-text-input"),
                            placeholder = { Text(stringResource(R.string.handle_hint), color = Dim) },
                        )
                    } else {
                        WideButton(stringResource(R.string.pick_logo), Modifier.fillMaxWidth().testTag("pick-logo-btn")) {
                            pickLogo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }
                    }
                }

                // Style & position
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Card).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.style_position), fontWeight = FontWeight.SemiBold)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val styles = listOf(
                            MarkStyle.CLEAN to R.string.style_clean,
                            MarkStyle.BADGE to R.string.style_badge,
                            MarkStyle.OUTLINE to R.string.style_outline,
                            MarkStyle.TILED to R.string.style_tiled,
                        )
                        for ((st, res) in styles) {
                            Pill(stringResource(res), settings.style == st, Modifier.weight(1f).testTag("style-${st.id}")) {
                                job.updateSettings { it.copy(style = st) }
                            }
                        }
                    }
                    if (settings.style != MarkStyle.TILED) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            val positions = listOf(
                                MarkPosition.TOP_LEFT to R.string.pos_tl,
                                MarkPosition.TOP_RIGHT to R.string.pos_tr,
                                MarkPosition.CENTER to R.string.pos_center,
                                MarkPosition.BOTTOM_LEFT to R.string.pos_bl,
                                MarkPosition.BOTTOM_RIGHT to R.string.pos_br,
                            )
                            for ((pos, res) in positions) {
                                Pill(stringResource(res), settings.position == pos, Modifier.weight(1f).testTag("pos-${pos.id}")) {
                                    job.updateSettings { it.copy(position = pos) }
                                }
                            }
                        }
                    }
                }

                // Color, opacity & size
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Card).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.appearance_label), fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        if (settings.kind == MarkKind.TEXT) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                for (c in MarkColor.entries) {
                                    Box(
                                        Modifier.size(22.dp).clip(CircleShape).background(Color(c.argb))
                                            .border(if (settings.color == c) 2.5.dp else 1.dp, if (settings.color == c) Accent else Edge, CircleShape)
                                            .clickable { job.updateSettings { it.copy(color = c) } },
                                    )
                                }
                            }
                        }
                    }
                    Text("${stringResource(R.string.opacity_label)}: ${MarkModel.opacityPercent(settings.opacity)}%", color = Quiet, fontSize = 12.sp)
                    Slider(
                        value = settings.opacity,
                        onValueChange = { v -> job.updateSettings { it.copy(opacity = MarkModel.clampOpacity(v)) } },
                        valueRange = 0.20f..1.0f,
                        colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent),
                    )
                    Text("${stringResource(R.string.size_label)}: ${MarkModel.scalePercent(settings.scale)}%", color = Quiet, fontSize = 12.sp)
                    Slider(
                        value = settings.scale,
                        onValueChange = { v -> job.updateSettings { it.copy(scale = MarkModel.clampScale(v)) } },
                        valueRange = 0.20f..1.0f,
                        colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent),
                    )
                }
                Spacer(Modifier.height(10.dp))
            }

            if (phase is MarkJob.Phase.Ready) {
                Row(
                    Modifier.fillMaxWidth().background(Card).padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.mark_ready), fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    WideButton(stringResource(R.string.share), Modifier.testTag("share-btn"), filled = false) {
                        job.shareIntent()?.let { activity.share(it) }
                    }
                }
            }
        }

        if (phase is MarkJob.Phase.Rendering) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.72f)), contentAlignment = Alignment.Center) {
                Column(
                    Modifier.clip(RoundedCornerShape(20.dp)).background(Card).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    LinearProgressIndicator(progress = { phase.progress }, color = Accent, modifier = Modifier.width(200.dp))
                    Text("${stringResource(R.string.applying_mark)} ${(phase.progress * 100).toInt()}%", fontWeight = FontWeight.SemiBold)
                }
            }
        }

        if (phase is MarkJob.Phase.Failed) {
            AlertDialog(
                onDismissRequest = { job.updateSettings { it } },
                modifier = Modifier.testTag("error-dialog"),
                title = { Text(stringResource(R.string.export_failed_title)) },
                text = { Text(phase.message) },
                confirmButton = { TextButton(onClick = { job.updateSettings { it } }) { Text(stringResource(R.string.ok), color = Accent) } },
            )
        }
    }
}

@Composable
private fun Pill(label: String, active: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (active) Accent else Color.White.copy(alpha = 0.08f))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (active) OnAccent else Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}
