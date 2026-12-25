package cc.yapcam.yaptwin

import android.content.Intent
import android.graphics.BitmapFactory
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Everything filmed with the app, to open again and change. */
@Composable
fun TakesPage(activity: MainActivity) = Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
    val library = Library.of(activity)
    var leaving by remember { mutableStateOf<Take?>(null) }
    var menu by remember { mutableStateOf(false) }
    val app = stringResource(R.string.app_name)
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp).padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        RoundIcon(R.drawable.ic_close, stringResource(R.string.close), Modifier.testTag("takes-close")) { activity.go(MainActivity.Page.Camera) }
        Text(stringResource(R.string.takes), Modifier.weight(1f).padding(horizontal = 6.dp), fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Box {
            RoundIcon(R.drawable.ic_more, stringResource(R.string.more), Modifier.testTag("more")) { menu = true }
            DropdownMenu(menu, { menu = false }, Tagged, containerColor = Color(0xFF2A3330)) {
                @Composable fun line(text: String, icon: Int, act: () -> Unit) = DropdownMenuItem({ Text(text) }, { menu = false; act() }, leadingIcon = { Icon(painterResource(icon), null, Modifier.size(22.dp)) })
                line(stringResource(R.string.rate, app), R.drawable.ic_star) { activity.web(Store.IN_APP) }
                line(stringResource(R.string.share_app, app), R.drawable.ic_share) { activity.share(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, Store.PAGE)) }
                line(stringResource(R.string.help), R.drawable.ic_help) { activity.web(Store.HELP) }
                line(stringResource(R.string.privacy), R.drawable.ic_lock) { activity.web(Store.PRIVACY) }
            }
        }
    }
    LazyVerticalGrid(GridCells.Adaptive(108.dp), Modifier.weight(1f), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(library.takes, { it.id }) { take -> Tile(library, take, { activity.open(take) }) { leaving = take } }
        if (library.takes.none { it.sample }) item(span = { GridItemSpan(maxLineSpan) }) { Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), Alignment.Center) { WideButton(stringResource(R.string.sample_try), Modifier.testTag("sample"), filled = false) { activity.trySample() } } }
    }
    leaving?.let { DeleteQuestion({ leaving = null }) { library.delete(it); leaving = null } }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Tile(library: Library, take: Take, open: () -> Unit, leave: () -> Unit) {
    val cover by produceState<ImageBitmap?>(null, take.id, library.covers) { value = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(library.cover(take).path)?.asImageBitmap() } }
    val name = stringResource(if (take.photo) R.string.photo else R.string.video); val delete = stringResource(R.string.delete)
    Box(Modifier.aspectRatio(0.75f).clip(RoundedCornerShape(14.dp)).background(Card).combinedClickable(onLongClickLabel = delete, onLongClick = leave, onClick = open).semantics { contentDescription = name }.testTag("take")) {
        cover?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        Box(Modifier.align(Alignment.BottomStart).padding(6.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 8.dp, vertical = 3.dp)) {
            if (take.sample) Text(stringResource(R.string.sample), fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold)
            else if (take.photo) Icon(painterResource(R.drawable.ic_photo), name, Modifier.size(16.dp))
            else Text(clock(take.seconds), fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}
