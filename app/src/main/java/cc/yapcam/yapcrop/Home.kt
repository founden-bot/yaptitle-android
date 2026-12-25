package cc.yapcam.yapcrop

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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun Home(activity: MainActivity) {
    val library = Library.of(activity)
    var menu by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Project?>(null) }

    val pickVideo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) activity.begin(uri)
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
                    DropdownMenuItem(text = { Text(stringResource(R.string.files_short)) }, onClick = { menu = false; pickDoc.launch(arrayOf("video/*")) })
                    DropdownMenuItem(text = { Text(stringResource(R.string.sample_try)) }, onClick = { menu = false; activity.trySample() })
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
            ) {
                Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
                        .background(Brush.linearGradient(listOf(Color(0xFF3E200F), Ground)))
                        .border(1.dp, Edge, RoundedCornerShape(24.dp))
                        .padding(18.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                "9:16 · 1:1 · 4:5 · 16:9",
                                Modifier.clip(RoundedCornerShape(20.dp)).background(Accent.copy(alpha = 0.18f)).padding(horizontal = 10.dp, vertical = 5.dp),
                                color = Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                stringResource(R.string.on_device_tag),
                                Modifier.clip(RoundedCornerShape(20.dp)).background(Color.White.copy(alpha = 0.08f)).padding(horizontal = 10.dp, vertical = 5.dp),
                                color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp,
                            )
                        }
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = 0.06f)).padding(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            listOf("9:16", "1:1", "4:5", "16:9").forEach { label ->
                                val active = label == "1:1"
                                Box(
                                    Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                                        .background(if (active) Accent else Color.White.copy(alpha = 0.08f))
                                        .padding(vertical = 10.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(label, color = if (active) OnAccent else Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.welcome), fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold)
                    Text(stringResource(R.string.welcome_note), color = Quiet, fontSize = 15.sp, lineHeight = 22.sp)
                }
                WideButton(stringResource(R.string.sample_try), Modifier.testTag("sample"), filled = false) { activity.trySample() }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(156.dp),
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(library.projects, key = { it.id }) { project ->
                    ProjectTile(project, library, onOpen = { activity.open(project) }, onDelete = { deleting = project })
                }
            }
        }

        Row(
            Modifier.fillMaxWidth().widthIn(max = 520.dp).padding(horizontal = 18.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            WideButton(
                stringResource(R.string.choose),
                Modifier.weight(1f).testTag("choose"),
                icon = R.drawable.ic_add,
            ) {
                pickVideo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
            }
            WideButton(
                stringResource(R.string.files_short),
                Modifier.testTag("files"),
                filled = false,
                icon = R.drawable.ic_file,
            ) {
                pickDoc.launch(arrayOf("video/*"))
            }
        }
    }

    deleting?.let { target ->
        AlertDialog(
            modifier = Tagged,
            onDismissRequest = { deleting = null },
            containerColor = Card,
            title = { Text(stringResource(R.string.delete_ask, stringResource(R.string.app_name))) },
            text = { Text(stringResource(R.string.delete_note), color = Quiet) },
            confirmButton = {
                TextButton(onClick = { library.delete(target); deleting = null }) {
                    Text(stringResource(R.string.delete), color = Accent)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) {
                    Text(stringResource(R.string.cancel), color = Quiet)
                }
            },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ProjectTile(project: Project, library: Library, onOpen: () -> Unit, onDelete: () -> Unit) {
    val bmp = remember(project.id) {
        val f = library.cover(project)
        if (f.exists()) BitmapFactory.decodeFile(f.path) else null
    }
    val (ow, oh) = CropModel.outputSize(project.width, project.height, project.settings)
    Box(
        Modifier.fillMaxWidth().aspectRatio(0.82f).clip(RoundedCornerShape(18.dp)).background(Card)
            .border(1.dp, Edge, RoundedCornerShape(18.dp))
            .combinedClickable(onClick = onOpen, onLongClick = onDelete),
    ) {
        if (bmp != null) {
            Image(bmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC140B06)))))
        Row(
            Modifier.align(Alignment.TopStart).padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                when (project.settings.aspect) {
                    CropAspect.ORIGINAL -> stringResource(R.string.original_label)
                    CropAspect.SQUARE_1X1 -> "1:1"
                    CropAspect.PORTRAIT_4X5 -> "4:5"
                    CropAspect.VERTICAL_9X16 -> "9:16"
                    CropAspect.WIDESCREEN_16X9 -> "16:9"
                    CropAspect.CLASSIC_4X3 -> "4:3"
                },
                Modifier.clip(RoundedCornerShape(10.dp)).background(Accent).padding(horizontal = 8.dp, vertical = 3.dp),
                color = OnAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold,
            )
        }
        Column(Modifier.align(Alignment.BottomStart).padding(12.dp)) {
            Text(project.name ?: stringResource(R.string.video_default), fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1)
            Text("${ow}x${oh} · ${clock(project.seconds)}", color = Quiet, fontSize = 12.sp)
        }
    }
}
