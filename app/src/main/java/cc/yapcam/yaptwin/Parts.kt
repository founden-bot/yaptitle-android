package cc.yapcam.yaptwin

import android.graphics.SurfaceTexture
import android.view.TextureView
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

/** The app's mark: a picture with a smaller one over it. */
@Composable
fun Mark(modifier: Modifier) = Canvas(modifier) {
    drawRoundRect(Mint, cornerRadius = CornerRadius(size.width * 0.224f))
    drawRoundRect(OnMint, Offset(size.width * 0.444f, size.height * 0.115f), Size(size.width * 0.4f, size.height * 0.394f), CornerRadius(size.width * 0.116f))
}

@get:StringRes val Layout.Style.label: Int get() = when (this) { Layout.Style.WINDOW -> R.string.window; Layout.Style.STACKED -> R.string.stacked; Layout.Style.SIDES -> R.string.sides; Layout.Style.SINGLE -> R.string.single }

/** A layout drawn as itself. */
@Composable
fun LayoutIcon(style: Layout.Style, chosen: Boolean) = Canvas(Modifier.size(17.dp, 23.dp)) {
    val paint = if (chosen) Mint else Color.White.copy(alpha = 0.85f); val line = 1.8.dp.toPx(); val gap = 1.dp.toPx(); val w = size.width; val h = size.height
    fun full(x: Float, y: Float, w: Float, h: Float, r: Float) = drawRoundRect(paint, Offset(x, y), Size(w, h), CornerRadius(r))
    fun edge(x: Float, y: Float, w: Float, h: Float, r: Float) = drawRoundRect(paint, Offset(x + line / 2, y + line / 2), Size(w - line, h - line), CornerRadius(r), Stroke(line))
    val r = 2.dp.toPx()
    when (style) {
        Layout.Style.WINDOW -> { edge(0f, 0f, w, h, r * 1.7f); full(w - 9.dp.toPx(), 3.dp.toPx(), 6.dp.toPx(), 8.dp.toPx(), r * 0.7f) }
        Layout.Style.STACKED -> { full(0f, 0f, w, h / 2 - gap, r); edge(0f, h / 2 + gap, w, h / 2 - gap, r) }
        Layout.Style.SIDES -> { full(0f, 0f, w / 2 - gap, h, r); edge(w / 2 + gap, 0f, w / 2 - gap, h, r) }
        Layout.Style.SINGLE -> full(0f, 0f, w, h, r * 1.7f)
    }
}

/** A place on the screen that one of the engines draws on. */
@Composable
fun Screen(modifier: Modifier, show: (SurfaceTexture, Int, Int) -> Unit, hide: () -> Unit) = AndroidView({ context ->
    TextureView(context).apply {
        surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) = show(surface, width, height)
            override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) = show(surface, width, height)
            override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean { hide(); return true }
            override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
        }
    }
}, modifier)
