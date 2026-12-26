package cc.yapcam.yapgrid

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
import androidx.compose.foundation.layout.fillMaxHeight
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
    val library = Library.of(activity)
    var menu by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Project?>(null) }

    val pickVideos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(4)) { uris ->
        if (uris.isNotEmpty()) activity.begin(uris)
    }
    val pickFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) activity.begin(uris)
    }

    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.app_name), fontSize = 30.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            RoundIcon(R.drawable.ic_crown, stringResource(R.string.pro_name), Modifier.testTag("pro-btn"), tint = Accent) {
                activity.showPro(MainActivity.Why.BROWSING)
            }
            Spacer(Modifier.width(8.dp))
            Box {
                RoundIcon(R.drawable.ic_more, stringResource(R.string.more)) { menu = true }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.sample_try)) }, onClick = { menu = false; activity.trySample() })
                    DropdownMenuItem(text = { Text(stringResource(R.string.privacy)) }, onClick = { menu = false; activity.web(Store.PRIVACY) })
                    DropdownMenuItem(text = { Text(stringResource(R.string.help)) }, onClick = { menu = false; activity.web(Store.HELP) })
                }
            }
        }

        if (library.projects.isEmpty()) {
            Column(
                Modifier.weight(1f).padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Card).border(1.dp, Edge, RoundedCornerShape(22.dp)).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            stringResource(R.string.grid_tag),
                            Modifier.clip(RoundedCornerShape(12.dp)).background(Accent.copy(alpha = 0.18f)).padding(horizontal = 10.dp, vertical = 4.dp),
                            color = Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Text(stringResource(R.string.welcome), fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Text(stringResource(R.string.welcome_note), color = Quiet, fontSize = 14.sp, lineHeight = 20.sp)
                    WideButton(stringResource(R.string.sample_try), Modifier.testTag("try-sample"), filled = false) { activity.trySample() }
                }
            }
        } else {
            LazyColumn(
                Modifier.weight(1f).padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(library.projects, key = { it.id }) { p ->
                    val t0 = remember(p.id) {
                        val f = library.thumb(p, 0)
                        if (f.exists()) BitmapFactory.decodeFile(f.absolutePath)?.asImageBitmap() else null
                    }
                    val t1 = remember(p.id) {
                        val f = library.thumb(p, 1)
                        if (f.exists()) BitmapFactory.decodeFile(f.absolutePath)?.asImageBitmap() else null
                    }
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Card).border(1.dp, Edge, RoundedCornerShape(18.dp))
                            .clickable { activity.open(p) }.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(Modifier.size(60.dp).clip(RoundedCornerShape(12.dp)).background(Color.Black), horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                            Box(Modifier.weight(1f).fillMaxHeight()) {
                                if (t0 != null) Image(t0, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            }
                            Box(Modifier.weight(1f).fillMaxHeight()) {
                                if (t1 != null) Image(t1, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(p.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    p.settings.badgeSummary(),
                                    Modifier.clip(RoundedCornerShape(8.dp)).background(Accent).padding(horizontal = 7.dp, vertical = 2.dp),
                                    color = OnAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                                )
                                Text(GridModel.formatDuration(p.seconds), color = Quiet, fontSize = 12.sp)
                            }
                        }
                        RoundIcon(R.drawable.ic_delete, stringResource(R.string.delete)) { deleting = p }
                    }
                }
                item { Spacer(Modifier.height(12.dp)) }
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            WideButton(stringResource(R.string.choose), Modifier.weight(1f).testTag("choose-video")) {
                pickVideos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
            }
            WideButton(stringResource(R.string.files_short), filled = false) {
                pickFiles.launch(arrayOf("video/*"))
            }
        }
    }

    deleting?.let { target ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            modifier = Modifier.testTag("delete-dialog"),
            title = { Text(stringResource(R.string.delete_ask)) },
            text = { Text(stringResource(R.string.delete_note)) },
            confirmButton = {
                TextButton(onClick = { library.remove(target); deleting = null }) {
                    Text(stringResource(R.string.delete), color = Accent)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}
