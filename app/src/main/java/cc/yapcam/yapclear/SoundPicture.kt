package cc.yapcam.yapclear

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Waveform bars: faint original noise behind, bright accent voice in front. */
@Composable
fun SoundPicture(
    bars: List<Levels.Bar>,
    before: Boolean,
    played: Double,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier) {
        if (bars.isEmpty()) return@Canvas
        val step = size.width / bars.size
        val wide = max(3f, step * 0.62f)
        val radius = CornerRadius(wide / 2f, wide / 2f)
        for ((n, one) in bars.withIndex()) {
            val heard = n.toDouble() / bars.size <= played
            val x = step * n + (step - wide) / 2f
            val beforeH = max(wide, size.height * one.before)
            drawRoundRect(
                color = Color.White.copy(alpha = if (before) (if (heard) 0.85f else 0.4f) else 0.13f),
                topLeft = Offset(x, (size.height - beforeH) / 2f),
                size = Size(wide, beforeH),
                cornerRadius = radius,
            )
            if (!before) {
                val afterH = max(wide, size.height * one.after)
                drawRoundRect(
                    color = Accent.copy(alpha = if (heard) 1f else 0.55f),
                    topLeft = Offset(x, (size.height - afterH) / 2f),
                    size = Size(wide, afterH),
                    cornerRadius = radius,
                )
            }
        }
    }
}

/** Welcome & cleaning animation: noisy waveform sweeping clean left-to-right. */
@Composable
fun ClearShow(modifier: Modifier = Modifier, still: Boolean = false) {
    val count = 41
    val voice = remember {
        DoubleArray(count) { n ->
            val x = n.toDouble()
            max(0.05, abs(sin(x * 0.55) * cos(x * 0.21 + 0.6)) * 0.95 * if (sin(x * 0.17) > -0.75) 1.0 else 0.1)
        }
    }
    var t by remember { mutableDoubleStateOf(2.6) }
    LaunchedEffect(still) {
        if (still) { t = 2.6; return@LaunchedEffect }
        val began = withFrameNanos { it }
        while (true) {
            val elapsed = (withFrameNanos { it } - began) / 1e9
            t = elapsed % 5.2
        }
    }
    Canvas(modifier.padding(horizontal = 22.dp, vertical = 26.dp)) {
        val step = size.width / count
        val wide = max(3f, step * 0.6f)
        val radius = CornerRadius(wide / 2f, wide / 2f)
        val sweep = min(1.15, t / 3.0) * size.width
        for (n in 0 until count) {
            val cx = step * (n + 0.5)
            val v = voice[n]
            val noise = 0.34 + 0.2 * abs(sin(n * 7.3 + t * 9.0)) + 0.12 * abs(sin(n * 3.1 - t * 13.0))
            val left = min(1.0, max(0.0, (cx - sweep) / (size.width * 0.14) + 1.0))
            val x = (cx - wide / 2.0).toFloat()
            if (left > 0.01) {
                val h = max(wide, (size.height * min(1.0, max(noise, v + 0.12)) * left).toFloat())
                drawRoundRect(
                    color = Color.White.copy(alpha = (0.24 * left).toFloat()),
                    topLeft = Offset(x, (size.height - h) / 2f),
                    size = Size(wide, h),
                    cornerRadius = radius,
                )
            }
            val vh = max(wide, (size.height * v).toFloat())
            drawRoundRect(
                color = Accent.copy(alpha = (1.0 - left * 0.45).toFloat()),
                topLeft = Offset(x, (size.height - vh) / 2f),
                size = Size(wide, vh),
                cornerRadius = radius,
            )
        }
    }
}
