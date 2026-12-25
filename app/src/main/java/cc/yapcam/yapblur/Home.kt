package cc.yapcam.yapblur

import android.content.Intent
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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

@Composable
fun Home(activity: MainActivity) {
    val library = Library.of(activity)
    var menu by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Project?>(null) }

    val pickVideo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) activity.begin(uri, isPhoto = false)
    }
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) activity.begin(uri, isPhoto = true)
    }
    val pickDoc = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) activity.begin(uri)
    }

    Column(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.app_name), fontSize = 26.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (!library.pro) {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(Card)
                        .border(1.dp, Edge, RoundedCornerShape(20.dp))
                        .clickable { activity.showPro(MainActivity.Why.BROWSING) }
                        .testTag("home-pro")
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(painterResource(R.drawable.ic_crown), null, Modifier.size(16.dp), tint = Accent)
                    Text(stringResource(R.string.pro_name), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            Box {
                RoundIcon(R.drawable.ic_more, stringResource(R.string.more), Modifier.testTag("more")) { menu = true }
                DropdownMenu(menu, { menu = false }, containerColor = Card) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.choose_file)) }, onClick = { menu = false; pickDoc.launch(arrayOf("video/*", "image/*")) })
                    DropdownMenuItem(text = { Text(stringResource(R.string.sample)) }, onClick = { menu = false; activity.trySample() })
                    DropdownMenuItem(text = { Text(stringResource(R.string.rate, stringResource(R.string.app_name))) }, onClick = { menu = false; activity.web(Store.PAGE) })
                    DropdownMenuItem(text = { Text(stringResource(R.string.share_app, stringResource(R.string.app_name))) }, onClick = {
                        menu = false
                        activity.share(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, Store.PAGE))
                    })
                    DropdownMenuItem(text = { Text(stringResource(R.string.help)) }, onClick = { menu = false; activity.web(Store.HELP) })
                    DropdownMenuItem(text = { Text(stringResource(R.string.privacy)) }, onClick = { menu = false; activity.web(Store.PRIVACY) })
                    if (library.pro) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.manage)) }, onClick = { menu = false; activity.showPro(MainActivity.Why.BROWSING) })
                    }
                }
            }
        }

        if (library.projects.isEmpty()) {
            Column(
                Modifier.weight(1f).widthIn(max = 520.dp).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Card).border(1.dp, Edge, RoundedCornerShape(26.dp)).padding(vertical = 26.dp),
                    horizontalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterHorizontally),
                ) {
                    PortraitBadge(blurred = false)
                    PortraitBadge(blurred = true)
                }
                Text(stringResource(R.string.welcome), fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Text(stringResource(R.string.welcome_note), color = Quiet, textAlign = TextAlign.Center)
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Card).border(1.dp, Edge, RoundedCornerShape(22.dp)).padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    FactRow(R.drawable.ic_face, stringResource(R.string.fact_tap))
                    FactRow(R.drawable.ic_area, stringResource(R.string.fact_area))
                    FactRow(R.drawable.ic_lock, stringResource(R.string.private_note))
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(155.dp),
                modifier = Modifier.weight(1f).widthIn(max = 700.dp).fillMaxWidth(),
                contentPadding = PaddingValues(18.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(library.projects, key = { it.id }) { project ->
                    ProjectCard(activity, project, onOpen = { activity.open(project) }, onDelete = { deleting = project })
                }
            }
        }

        Column(
            Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            WideButton(
                stringResource(R.string.choose),
                Modifier.fillMaxWidth().testTag("choose-video"),
                enabled = !activity.bringing,
                icon = R.drawable.ic_add,
            ) { pickVideo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) }
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                TextButton(
                    onClick = { pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    enabled = !activity.bringing,
                    modifier = Modifier.testTag("choose-photo"),
                ) { Text(stringResource(R.string.choose_photo), color = Accent, fontWeight = FontWeight.SemiBold) }
                if (library.projects.isEmpty()) {
                    TextButton(
                        onClick = { activity.trySample() },
                        enabled = !activity.bringing,
                        modifier = Modifier.testTag("sample"),
                    ) { Text(stringResource(R.string.sample_try), color = Accent, fontWeight = FontWeight.SemiBold) }
                }
            }
        }
    }

    deleting?.let { project ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            containerColor = Card,
            title = { Text(stringResource(R.string.delete_ask, stringResource(R.string.app_name))) },
            text = { Text(stringResource(R.string.delete_note), color = Quiet) },
            confirmButton = {
                TextButton(onClick = { library.delete(project); deleting = null }) { Text(stringResource(R.string.delete), color = Color(0xFFFF6B6B)) }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

@Composable
private fun PortraitBadge(blurred: Boolean) {
    Column(
        Modifier
            .size(width = 104.dp, height = 124.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(Color.White.copy(alpha = if (blurred) 0.10f else 0.05f))
            .border(if (blurred) 2.dp else 1.dp, if (blurred) Accent else Edge, RoundedCornerShape(22.dp))
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Box(
            Modifier.size(54.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(R.drawable.ic_face), null, Modifier.size(30.dp), tint = if (blurred) Accent.copy(alpha = 0.55f) else Color.White)
        }
        Icon(
            painterResource(if (blurred) R.drawable.ic_eye_off else R.drawable.ic_eye),
            null,
            Modifier.size(18.dp),
            tint = if (blurred) Accent else Quiet,
        )
    }
}

@Composable
private fun FactRow(icon: Int, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(icon), null, Modifier.size(22.dp), tint = Accent)
        Text(text, fontSize = 15.sp)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ProjectCard(activity: MainActivity, project: Project, onOpen: () -> Unit, onDelete: () -> Unit) {
    val cover = remember(project.id) {
        val f = Library.of(activity).cover(project)
        if (f.exists()) BitmapFactory.decodeFile(f.path)?.asImageBitmap() else null
    }
    Box(
        Modifier
            .aspectRatio(0.75f)
            .clip(RoundedCornerShape(20.dp))
            .background(Card)
            .combinedClickable(onClick = onOpen, onLongClick = onDelete)
            .testTag("project"),
    ) {
        if (cover != null) {
            Image(cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Box(
            Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f)))),
        )
        Row(
            Modifier.align(Alignment.BottomStart).padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (project.isVideo) {
                Text(clock(project.seconds), fontSize = 12.sp, fontWeight = FontWeight.Medium)
            } else {
                Icon(painterResource(R.drawable.ic_photo), null, Modifier.size(14.dp))
                Text(stringResource(R.string.photo), fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
            if (project.saved) {
                Icon(painterResource(R.drawable.ic_check), null, Modifier.size(15.dp), tint = Accent)
            }
        }
    }
}
