package cc.yapcam.yapjoin

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Dark teal studio surface; bright studio teal accent matching Yapjoin on iPhone. */
val Accent = Color(0xFF2DD4BF)
val AccentLight = Color(0xFF99F6E4)
val OnAccent = Color(0xFF061312)
val Ground = Color(0xFF061312)
val SurfaceDark = Ground
val Card = Color(0xFF0E2321)
val Edge = Color(0x26FFFFFF)
val BorderSubtle = Edge
val Quiet = Color(0xFFA7C6C1)

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(darkColorScheme(
        primary = Accent, onPrimary = OnAccent, secondary = Accent, onSecondary = OnAccent,
        background = Ground, onBackground = Color.White, surface = Ground, onSurface = Color.White,
        surfaceVariant = Card, onSurfaceVariant = Quiet,
        surfaceContainerLow = Color(0xFF0A1A18), surfaceContainer = Card, surfaceContainerHigh = Card,
        surfaceContainerHighest = Color(0xFF15322F), outline = Edge,
    )) {
        CompositionLocalProvider(
            LocalContentColor provides Color.White,
            LocalTextStyle provides LocalTextStyle.current.copy(fontSize = 16.sp, lineHeight = 22.sp),
            content = content,
        )
    }
}

@Composable
fun RoundIcon(
    @DrawableRes icon: Int,
    label: String,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    ground: Color = Color.Transparent,
    tint: Color = Color.White,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Box(
        modifier.size(size).clip(CircleShape).background(ground)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), label, Modifier.size(size * 0.5f), tint = tint.copy(alpha = if (enabled) 1f else 0.4f))
    }
}

@Composable
fun WideButton(
    text: String,
    modifier: Modifier = Modifier,
    filled: Boolean = true,
    enabled: Boolean = true,
    @DrawableRes icon: Int? = null,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(27.dp)
    val ink = if (filled) OnAccent else Color.White
    Row(
        modifier.defaultMinSize(minHeight = 54.dp).clip(shape)
            .background(if (filled) Accent.copy(alpha = if (enabled) 1f else 0.4f) else Color.Transparent)
            .then(if (filled) Modifier else Modifier.border(1.dp, Edge, shape))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(painterResource(icon), null, Modifier.size(20.dp), tint = ink)
        Text(text, color = ink, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    }
}

fun clock(seconds: Double): String {
    val safe = if (seconds.isFinite() && seconds >= 0) seconds else 0.0
    if (safe < 10.0) return "0:%04.1f".format(java.util.Locale.US, safe)
    val total = Math.round(safe).toInt()
    return "%d:%02d".format(java.util.Locale.US, total / 60, total % 60)
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
val Tagged: Modifier = Modifier.semantics { testTagsAsResourceId = true }
