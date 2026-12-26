package cc.yapcam.yapgif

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun Home(activity: MainActivity) {
    val library = remember { Library.of(activity) }
    var showMenu by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<Project?>(null) }

    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) activity.begin(uri)
    }
    val pickDoc = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) activity.begin(uri)
    }

    Column(Modifier.fillMaxSize().background(Ground).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.app_name), fontSize = 30.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            RoundIcon(R.drawable.ic_crown, stringResource(R.string.pro_name), Modifier.testTag("pro"), tint = Accent) {
                activity.showPro(MainActivity.Why.BROWSING)
            }
            Box {
                RoundIcon(R.drawable.ic_more, stringResource(R.string.more), Modifier.testTag("more")) { showMenu = true }
                DropdownMenu(showMenu, { showMenu = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.sample_try)) }, onClick = { showMenu = false; activity.trySample() })
                    DropdownMenuItem(text = { Text(stringResource(R.string.privacy)) }, onClick = { showMenu = false; activity.web("https://yapcam.cc/legal/privacy#video-to-gif-app") })
                    DropdownMenuItem(text = { Text(stringResource(R.string.help)) }, onClick = { showMenu = false; activity.web("https://yapcam.cc/support") })
                }
            }
        }

        if (library.projects.isEmpty()) {
            Column(
                Modifier.weight(1f).padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Card)
                        .border(1.dp, Edge, RoundedCornerShape(22.dp)).padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "${stringResource(R.string.loop_label)} · ${stringResource(R.string.bounce_label)} · ${stringResource(R.string.reverse_label)}",
                            Modifier.clip(RoundedCornerShape(14.dp)).background(Accent.copy(alpha = 0.18f)).padding(horizontal = 10.dp, vertical = 4.dp),
                            color = Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            stringResource(R.string.on_device_tag),
                            Modifier.clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = 0.08f)).padding(horizontal = 10.dp, vertical = 4.dp),
                            color = Color.White, fontSize = 12.sp,
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(Accent).padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                            Text("15 FPS", color = OnAccent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                        Box(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = 0.08f)).padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                            Text(stringResource(R.string.bounce_label), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                        Box(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = 0.08f)).padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                            Text("720p HD", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                    }
                }

                Text(stringResource(R.string.welcome), fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.welcome_note), color = Quiet, fontSize = 14.sp, lineHeight = 20.sp)

                Box(
                    Modifier.clip(RoundedCornerShape(22.dp)).background(Card).border(1.dp, Edge, RoundedCornerShape(22.dp))
                        .clickable { activity.trySample() }.testTag("sample").padding(horizontal = 16.dp, vertical = 11.dp),
                ) {
                    Text(stringResource(R.string.sample_try), color = Accent, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                }
            }
        } else {
            LazyColumn(
                Modifier.weight(1f).padding(horizontal = 18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(library.projects, key = { it.id }) { p ->
                    val thumbBmp = remember(p.id) {
                        val f = library.thumb(p)
                        if (f.exists()) BitmapFactory.decodeFile(f.path)?.asImageBitmap() else null
                    }
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Card)
                            .border(1.dp, Edge, RoundedCornerShape(18.dp))
                            .clickable { activity.open(p) }.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(60.dp).clip(RoundedCornerShape(12.dp)).background(Color.Black)) {
                            if (thumbBmp != null) {
                                Image(thumbBmp, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            }
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(p.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    loopModeLabel(p.settings.loopMode),
                                    Modifier.clip(RoundedCornerShape(10.dp)).background(Accent).padding(horizontal = 7.dp, vertical = 2.dp),
                                    color = OnAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                                )
                                Text("${p.settings.fps} FPS", color = Quiet, fontSize = 12.sp)
                            }
                        }
                        RoundIcon(R.drawable.ic_delete, stringResource(R.string.delete), size = 38.dp, tint = Quiet) {
                            deleteTarget = p
                        }
                    }
                }
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            WideButton(stringResource(R.string.choose), Modifier.weight(1f).testTag("choose"), icon = R.drawable.ic_add) {
                pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
            }
            WideButton(stringResource(R.string.files_short), Modifier.testTag("files"), filled = false) {
                pickDoc.launch(arrayOf("video/*"))
            }
        }
    }

    deleteTarget?.let { target ->
        AlertDialog(
            modifier = Tagged,
            onDismissRequest = { deleteTarget = null },
            title = { Text(stringResource(R.string.delete_ask)) },
            text = { Text(stringResource(R.string.delete_note)) },
            confirmButton = {
                TextButton(onClick = { library.remove(target); deleteTarget = null }) {
                    Text(stringResource(R.string.delete), color = Accent)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

@Composable
fun loopModeLabel(mode: GifLoopMode): String = when (mode) {
    GifLoopMode.Forward -> stringResource(R.string.loop_label)
    GifLoopMode.Bounce -> stringResource(R.string.bounce_label)
    GifLoopMode.Reverse -> stringResource(R.string.reverse_label)
}
