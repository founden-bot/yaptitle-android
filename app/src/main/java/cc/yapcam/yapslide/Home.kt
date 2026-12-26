package cc.yapcam.yapslide

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun Home(activity: MainActivity) {
    val library = Library.of(activity)
    var menu by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(60)) { uris ->
        if (uris.isNotEmpty()) activity.beginPhotos(uris)
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Ground)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 20.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(stringResource(R.string.app_name), fontSize = 30.sp, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RoundIcon(R.drawable.ic_crown, stringResource(R.string.pro_name), Modifier.testTag("pro-btn"), tint = Accent) {
                    activity.showPro(MainActivity.Why.BROWSING)
                }
                Box {
                    RoundIcon(R.drawable.ic_more, stringResource(R.string.more)) { menu = true }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.sample_try)) }, onClick = { menu = false; activity.trySample() })
                        DropdownMenuItem(text = { Text(stringResource(R.string.privacy)) }, onClick = { menu = false; activity.web(Store.PRIVACY) })
                        DropdownMenuItem(text = { Text(stringResource(R.string.help)) }, onClick = { menu = false; activity.web(Store.HELP) })
                    }
                }
            }
        }

        if (library.projects.isEmpty()) {
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .background(Card)
                        .border(1.dp, Edge, RoundedCornerShape(22.dp))
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        PillTag("9:16", active = true)
                        PillTag(stringResource(R.string.trans_crossfade), active = false)
                        PillTag(stringResource(R.string.motion_zoom), active = false)
                    }
                    Text(stringResource(R.string.welcome), fontSize = 22.sp, fontWeight = FontWeight.Bold, lineHeight = 28.sp)
                    Text(stringResource(R.string.welcome_note), color = Quiet, fontSize = 14.sp, lineHeight = 20.sp)
                }

                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Card)
                        .border(1.dp, Edge, RoundedCornerShape(16.dp))
                        .clickable { activity.trySample() }
                        .testTag("try-sample")
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(painterResource(R.drawable.ic_star), null, Modifier.size(18.dp), tint = Accent)
                        Text(stringResource(R.string.sample_try), fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    }
                }
            }
        } else {
            LazyColumn(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(library.projects, key = { it.id }) { p ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(Card)
                            .border(1.dp, Edge, RoundedCornerShape(18.dp))
                            .clickable { activity.open(p) }
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).background(Accent.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(painterResource(R.drawable.ic_photo), null, Modifier.size(22.dp), tint = Accent)
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(p.title, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                            Text(
                                "${p.settings.aspect.label} · ${SlideModel.formatDuration(p.durationSeconds)} · ${stringResource(R.string.photo_count, p.photoFileNames.size)}",
                                color = Quiet,
                                fontSize = 13.sp,
                            )
                        }
                        RoundIcon(R.drawable.ic_delete, stringResource(R.string.delete)) { library.remove(p) }
                    }
                }
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WideButton(stringResource(R.string.choose), Modifier.weight(1f).testTag("choose-btn")) {
                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
            Spacer(Modifier.size(0.dp))
            Box(
                Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(Card)
                    .border(1.dp, Edge, CircleShape)
                    .clickable { activity.trySample() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(R.drawable.ic_star), stringResource(R.string.sample_try), Modifier.size(20.dp), tint = Accent)
            }
        }
    }
}

@Composable
private fun PillTag(text: String, active: Boolean) {
    Box(
        Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (active) Accent else Color.White.copy(alpha = 0.10f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(text, color = if (active) OnAccent else Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}
