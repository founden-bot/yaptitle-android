package cc.yapcam.yapclear

import android.content.Intent
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Where a video or recording is chosen, and where cleaned projects live. */
@Composable
fun Home(activity: MainActivity) {
    val library = Library.of(activity)
    val projects = library.projects
    var deleting by remember { mutableStateOf<Project?>(null) }
    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { if (it != null) activity.begin(it) }
    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { if (it != null) activity.begin(it) }
    val anyFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { if (it != null) activity.begin(it) }

    Column(
        Modifier.fillMaxSize()
            .background(Brush.radialGradient(listOf(Accent.copy(alpha = 0.11f), Color.Transparent), center = Offset(500f, -100f), radius = 1300f))
            .windowInsetsPadding(WindowInsets.safeDrawing),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.app_name), Modifier.weight(1f), fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold)
            if (!library.pro) Row(
                Modifier.clip(CircleShape).background(Card)
                    .clickable(role = Role.Button) { activity.showPro(MainActivity.Why.BROWSING) }
                    .testTag("home-pro")
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                Arrangement.spacedBy(6.dp),
                Alignment.CenterVertically,
            ) {
                Icon(painterResource(R.drawable.ic_crown), null, Modifier.size(18.dp), tint = Accent)
                Text(stringResource(R.string.pro_name), fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold)
            }
            HomeMenu(activity) { anyFilePicker.launch(arrayOf("video/*", "audio/*")) }
        }

        if (projects.isEmpty()) {
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).widthIn(max = 640.dp).padding(horizontal = 18.dp, vertical = 8.dp),
                Arrangement.spacedBy(18.dp),
            ) { Welcome() }
        } else {
            LazyVerticalGrid(
                GridCells.Adaptive(150.dp),
                Modifier.weight(1f).widthIn(max = 900.dp),
                contentPadding = PaddingValues(18.dp, 8.dp, 18.dp, 18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(projects, key = { it.id }) { Cover(library, it, { activity.open(it) }) { deleting = it } }
            }
        }

        Column(
            Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
            Arrangement.spacedBy(4.dp),
            Alignment.CenterHorizontally,
        ) {
            WideButton(
                stringResource(R.string.choose),
                Modifier.fillMaxWidth().testTag("choose"),
                enabled = !activity.bringing,
                icon = R.drawable.ic_add,
            ) { videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) }

            Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.clip(RoundedCornerShape(12.dp))
                        .clickable(enabled = !activity.bringing, role = Role.Button) { audioPicker.launch(arrayOf("audio/*")) }
                        .testTag("choose-recording")
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                ) {
                    Text(stringResource(R.string.choose_recording), color = Accent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
                if (projects.isEmpty()) {
                    Box(
                        Modifier.clip(RoundedCornerShape(12.dp))
                            .clickable(enabled = !activity.bringing, role = Role.Button) { activity.trySample() }
                            .testTag("sample")
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                    ) {
                        if (activity.bringing) CircularProgressIndicator(Modifier.size(20.dp), color = Accent, strokeWidth = 2.dp)
                        else Text(stringResource(R.string.sample_try), color = Accent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }

    deleting?.let { project ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            modifier = Tagged,
            title = { Text(stringResource(R.string.delete_ask, stringResource(R.string.app_name)), fontSize = 20.sp, lineHeight = 26.sp) },
            text = { Text(stringResource(R.string.saved_stay), color = Quiet) },
            confirmButton = { TextButton({ library.delete(project); deleting = null }, Modifier.testTag("delete")) { Text(stringResource(R.string.delete), color = Color(0xFFFF6B61)) } },
            dismissButton = { TextButton({ deleting = null }) { Text(stringResource(R.string.cancel), color = Color.White) } },
        )
    }
}

@Composable
private fun HomeMenu(activity: MainActivity, chooseFile: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    val name = stringResource(R.string.app_name)
    Box {
        RoundIcon(R.drawable.ic_more, stringResource(R.string.more), Modifier.testTag("more")) { open = true }
        DropdownMenu(open, { open = false }, Tagged) {
            @Composable fun line(text: String, icon: Int, tag: String, act: () -> Unit) =
                DropdownMenuItem({ Text(text) }, { open = false; act() }, Modifier.testTag(tag), leadingIcon = { Icon(painterResource(icon), null, Modifier.size(20.dp)) })
            line(stringResource(R.string.from_phone), R.drawable.ic_file, "menu-file", chooseFile)
            line(stringResource(R.string.sample), R.drawable.ic_play, "menu-sample") { activity.trySample() }
            line(stringResource(R.string.rate, name), R.drawable.ic_star, "menu-rate") { activity.web(Store.IN_APP) }
            line(stringResource(R.string.share_app, name), R.drawable.ic_share, "menu-share") { activity.share(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, Store.PAGE)) }
            line(stringResource(R.string.help), R.drawable.ic_help, "menu-help") { activity.web(Store.HELP) }
            line(stringResource(R.string.privacy), R.drawable.ic_lock, "menu-privacy") { activity.web(Store.PRIVACY) }
            line(stringResource(if (Library.of(activity).pro) R.string.manage else R.string.restore), R.drawable.ic_crown, "menu-pro") { activity.showPro(MainActivity.Why.BROWSING) }
        }
    }
}

@Composable
private fun ColumnScope.Welcome() {
    Box(Modifier.fillMaxWidth().height(210.dp).clip(RoundedCornerShape(26.dp)).background(Card).clearAndSetSemantics { }) {
        ClearShow(Modifier.fillMaxSize())
    }
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
        Text(stringResource(R.string.welcome), fontSize = 27.sp, lineHeight = 33.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text(stringResource(R.string.welcome_note), color = Quiet, textAlign = TextAlign.Center)
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Card).padding(18.dp), Arrangement.spacedBy(14.dp)) {
        val items = listOf(
            R.drawable.ic_movie to stringResource(R.string.same_picture),
            R.drawable.ic_lock to stringResource(R.string.private_note),
            R.drawable.ic_infinity to stringResource(R.string.any_length),
        )
        for ((icon, text) in items) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(icon), null, Modifier.size(22.dp), tint = Accent)
                Text(text, fontSize = 15.sp, lineHeight = 21.sp)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Cover(library: Library, project: Project, open: () -> Unit, delete: () -> Unit) {
    val picture by produceState<android.graphics.Bitmap?>(null, project.id) {
        value = if (project.isVideo) withContext(Dispatchers.IO) { BitmapFactory.decodeFile(library.cover(project).path) } else null
    }
    val bars by produceState<List<Levels.Bar>>(emptyList(), project.id) {
        value = if (!project.isVideo) withContext(Dispatchers.IO) { library.heard(project)?.bars(15) ?: emptyList() } else emptyList()
    }
    Box(
        Modifier.aspectRatio(3f / 4f).clip(RoundedCornerShape(18.dp)).background(Card)
            .combinedClickable(onLongClick = delete, onClick = open)
            .testTag("project"),
    ) {
        if (picture != null) {
            Image(picture!!.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else if (bars.isNotEmpty()) {
            SoundPicture(bars, before = false, played = 1.0, Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 40.dp))
        } else {
            Icon(painterResource(R.drawable.ic_wave), null, Modifier.align(Alignment.Center).size(44.dp), tint = Quiet)
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.8f))))
        Column(Modifier.align(Alignment.BottomStart).padding(12.dp), Arrangement.spacedBy(3.dp)) {
            project.name?.let { Text(it, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(clock(project.seconds), fontSize = 12.sp, lineHeight = 16.sp)
                if (project.saved) Icon(painterResource(R.drawable.ic_check), null, Modifier.size(14.dp), tint = Accent)
            }
        }
        RoundIcon(R.drawable.ic_delete, stringResource(R.string.delete), Modifier.align(Alignment.TopEnd).testTag("project-delete"), size = 48.dp, tint = Color.White.copy(alpha = 0.9f), onClick = delete)
    }
}
