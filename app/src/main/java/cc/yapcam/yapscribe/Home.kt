package cc.yapcam.yapscribe

import android.graphics.BitmapFactory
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun HomePage(activity: MainActivity, onOpen: (Project) -> Unit) {
    val library = Library.of(activity)
    var menuOpen by remember { mutableStateOf(false) }
    var deleteCandidate by remember { mutableStateOf<Project?>(null) }

    Box(Modifier.fillMaxSize().background(SurfaceDark).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Column(Modifier.fillMaxSize()) {
            // Header
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.app_name), fontSize = 30.sp, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.weight(1f))
                Row(
                    Modifier.clip(CircleShape).background(Card).border(1.dp, BorderSubtle, CircleShape).padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(36.dp).clip(CircleShape).clickable { activity.showPro(MainActivity.Why.BROWSE) }.testTag("pro-button"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(painterResource(R.drawable.ic_crown), stringResource(R.string.pro_name), Modifier.size(20.dp), tint = Accent)
                    }
                    Box {
                        Box(
                            Modifier.size(36.dp).clip(CircleShape).clickable { menuOpen = true }.testTag("more-button"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(painterResource(R.drawable.ic_more), stringResource(R.string.more), Modifier.size(20.dp), tint = Color.White)
                        }
                        DropdownMenu(menuOpen, { menuOpen = false }) {
                            DropdownMenuItem(text = { Text(stringResource(R.string.sample_try)) }, onClick = { menuOpen = false; activity.openSample() })
                            DropdownMenuItem(text = { Text(stringResource(R.string.privacy)) }, onClick = { menuOpen = false; activity.web(Store.PRIVACY) })
                            DropdownMenuItem(text = { Text(stringResource(R.string.help)) }, onClick = { menuOpen = false; activity.web(Store.HELP) })
                        }
                    }
                }
            }

            if (library.projects.isEmpty()) {
                Column(Modifier.weight(1f).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    Box(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Card).border(1.dp, BorderSubtle, RoundedCornerShape(22.dp)).padding(20.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                PillChip(stringResource(R.string.on_device_tag), highlighted = false)
                                PillChip(stringResource(R.string.offline_langs_tag), highlighted = true)
                            }
                            Text(stringResource(R.string.welcome), fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold, color = Color.White)
                            Text(stringResource(R.string.welcome_note), fontSize = 14.sp, lineHeight = 20.sp, color = Quiet)
                            Text(stringResource(R.string.private_note), fontSize = 13.sp, color = Accent)
                        }
                    }
                    WideButton(stringResource(R.string.sample_try), Modifier.testTag("sample"), filled = false) { activity.openSample() }
                }
            } else {
                LazyColumn(
                    Modifier.weight(1f).padding(horizontal = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(library.projects, key = { it.id }) { proj ->
                        ProjectRow(library, proj, onClick = { onOpen(proj) }, onDelete = { deleteCandidate = proj })
                    }
                }
            }

            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                WideButton(stringResource(R.string.choose), Modifier.weight(1f).testTag("choose-video")) { activity.chooseVideo() }
                WideButton(stringResource(R.string.files_short), Modifier.testTag("choose-file"), filled = false) { activity.chooseFile() }
            }
        }

        if (activity.busy) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Accent)
            }
        }
    }

    activity.errorMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = { activity.errorMessage = null },
            title = { Text(stringResource(R.string.app_name)) },
            text = { Text(msg) },
            confirmButton = { TextButton(onClick = { activity.errorMessage = null }) { Text(stringResource(R.string.ok)) } },
        )
    }

    deleteCandidate?.let { proj ->
        AlertDialog(
            onDismissRequest = { deleteCandidate = null },
            title = { Text(stringResource(R.string.delete_ask, stringResource(R.string.app_name))) },
            text = { Text(stringResource(R.string.delete_note)) },
            confirmButton = {
                TextButton(onClick = { library.remove(proj); deleteCandidate = null }) { Text(stringResource(R.string.delete), color = Accent) }
            },
            dismissButton = { TextButton(onClick = { deleteCandidate = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun PillChip(text: String, highlighted: Boolean) {
    Text(
        text = text,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        color = if (highlighted) Accent else Color.White.copy(alpha = 0.85f),
        modifier = Modifier
            .clip(CircleShape)
            .background(if (highlighted) Accent.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.08f))
            .padding(horizontal = 10.dp, vertical = 5.dp),
    )
}

@Composable
private fun ProjectRow(library: Library, proj: Project, onClick: () -> Unit, onDelete: () -> Unit) {
    val thumb = remember(proj.id) {
        val f = library.thumbFile(proj)
        if (!proj.isAudioOnly && f.isFile) BitmapFactory.decodeFile(f.absolutePath)?.asImageBitmap() else null
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Card)
            .border(1.dp, BorderSubtle, RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (thumb != null) {
            Image(thumb, null, Modifier.size(60.dp, 74.dp).clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Crop)
        } else {
            Box(Modifier.size(60.dp, 74.dp).clip(RoundedCornerShape(12.dp)).background(Accent.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ic_movie), null, Modifier.size(24.dp), tint = Accent)
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(proj.title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Text(ScribeModel.formatClock(proj.seconds), fontSize = 12.sp, color = Quiet)
            }
            Text(proj.previewText, fontSize = 13.sp, color = Color.White.copy(alpha = 0.78f), maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.words_count, proj.wordCount), fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Accent)
                Text(Speech.nameOf(proj.language), fontSize = 11.sp, color = Quiet)
            }
        }
        Box(Modifier.size(34.dp).clip(CircleShape).clickable(onClick = onDelete), contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.ic_delete), stringResource(R.string.delete), Modifier.size(18.dp), tint = Quiet)
        }
    }
}
